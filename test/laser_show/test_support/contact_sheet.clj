(ns laser-show.test-support.contact-sheet
  "Contact sheets (agent practices 06): frames over time as one PNG, a row
   per laser and a column per beat, drawn with Java2D as the preview draws
   a frame (views.components.preview), so no JavaFX is needed. A sheet is
   evidence to look at, not a test: nothing compares it with anything.

   sheet! draws rows of frames. cue-sheet! sheets a cue as the show clock
   plays it, from cue-ticks, which plays it without the clock: each laser
   as rendered and as it is sent, and after its calibration when asked
   (follow-up #11)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.pulses :as pulses]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.events.handlers.grid :as grid]
            [laser-show.input.store :as input-store]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.state.core :as state]
            [laser-show.state.extractors :as ex]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders])
  (:import [java.awt BasicStroke Color Font Graphics2D RenderingHints]
           [java.awt.geom Ellipse2D$Double Line2D$Double]
           [java.awt.image BufferedImage]
           [java.io File]
           [javax.imageio ImageIO]))


;; A frame in a cell: the preview's draw-lines! and draw-dots!
;; (views/components/preview.clj) on a Graphics2D

(defn- value
  "Point p's i-th value, or NaN if it isn't a number."
  ^double [p ^long i]
  (let [v (nth p i nil)]
    (if (number? v) (double v) Double/NaN)))

(defn- drawn?
  "Is point p drawn: its x and y finite, its channels finite and one of
   them lit? A point whose channels are all below 1e-6 is blanked (as
   t/blanked?)."
  [p]
  (let [r (value p 2) g (value p 3) b (value p 4)]
    (and (Double/isFinite (value p 0)) (Double/isFinite (value p 1))
         (Double/isFinite r) (Double/isFinite g) (Double/isFinite b)
         (or (>= r 1e-6) (>= g 1e-6) (>= b 1e-6)))))

(defn- clamp01 ^double [^double v]
  (Math/max 0.0 (Math/min 1.0 v)))

(defn- color-of ^Color [p]
  (Color. (float (clamp01 (value p 2))) (float (clamp01 (value p 3))) (float (clamp01 (value p 4)))))

(defn- px-x ^double [p ^double side]
  (* (+ (value p 0) 1.0) 0.5 side))

(defn- px-y ^double [p ^double side]
  (* (- 1.0 (value p 1)) 0.5 side))

(defn- draw-frame!
  "points in the side × side square at g's origin: each segment between
   two drawn points in the colour of the first, as the laser draws it, then
   a dot on each drawn point."
  [^Graphics2D g points ^double side]
  (let [width (max 1.5 (/ side 40.0))
        dot (* 1.5 width)]
    (.setStroke g (BasicStroke. (float width) BasicStroke/CAP_ROUND BasicStroke/JOIN_ROUND))
    (doseq [[p q] (partition 2 1 points)
            :when (and (drawn? p) (drawn? q))]
      (.setColor g (color-of p))
      (.draw g (Line2D$Double. (px-x p side) (px-y p side) (px-x q side) (px-y q side))))
    (doseq [p points
            :when (drawn? p)]
      (.setColor g (color-of p))
      (.fill g (Ellipse2D$Double. (- (px-x p side) (/ dot 2.0)) (- (px-y p side) (/ dot 2.0)) dot dot)))))


;; The sheet

(def ^:private header-height
  "The row of column labels, in px."
  18)

(def ^:private gap
  "The grid line between two cells, in px."
  1)

(def ^:private grid-color (Color. 64 64 64))

(def ^:private margin-color (Color. 24 24 24))

(def ^:private text-color (Color. 200 200 200))

(def ^:private line-height
  "A label's lines are this far apart, in px."
  13)

(defn- text
  "A label as drawn: a number (a beat) as 0, 0.25 or 1.5, nil as nothing."
  ^String [v]
  (cond
    (nil? v) ""
    (and (number? v) (== (double v) (Math/rint (double v)))) (str (long v))
    (number? v) (str (double v))
    :else (str v)))

(defn- label!
  "v (text) at the top left of the w × h box at x, y, cut off at its edge:
   a line for each \\n in it, or, in a box too short for them, all on one,
   joined by a middle dot (\"Laser 1 · sent\")."
  [^Graphics2D g x y w h v]
  (let [s (text v)]
    (when (seq s)
      (let [box ^Graphics2D (.create g (int x) (int y) (int w) (int h))]
        (try
          (.setColor box text-color)
          (let [lines (str/split-lines s)
                fit? (<= (+ (* line-height (count lines)) (.getDescent (.getFontMetrics box))) (long h))]
            (doseq [[i ^String line] (map-indexed vector (if fit? lines [(str/join " · " lines)]))]
              (.drawString box line (int 4) (int (* line-height (inc (long i)))))))
          (finally
            (.dispose box)))))))

(defn sheet!
  "Draw rows of frames to a PNG at path, making its folders, and return
   path. rows: [{:label \"Laser 1\" :frames [frame …]} …], usually the
   master view's row and then one per laser; a label's \\n starts a new
   line, or in a row too short for its lines (cells under about 29 px)
   joins them with a middle dot, \"Laser 1 · sent\". A frame is [[x y r g
   b] …], x and y in -1..1 (+y up), r, g and b in 0..1, and nil or [] is
   none.

   Each frame gets a black cell and is drawn as the preview draws it
   (views.components.preview/draw-preview): each segment between two drawn
   points in the colour of the first, a dot on each drawn point. A blanked
   point (every channel below 1e-6) draws nothing, nor does a segment to or
   from one, and nothing is drawn outside the cell.

   opts:
   - :columns, a label for each column (a number, a beat, is drawn as 0,
     0.25 or 1.5); :corner, the label above the row labels;
   - :cell, a cell's side in px (default 80); :label-width, the width of
     the row labels' column in px (default 96).

   The cells are :cell px square, 1 px apart on a grey grid, right of the
   row labels and below an 18 px row of column labels. There are as many
   columns as the longest row has frames, or as :columns has labels, if
   more; a shorter row's last cells are black."
  ([path rows] (sheet! path rows {}))
  ([path rows {:keys [columns corner cell label-width] :or {cell 80 label-width 96}}]
   (let [rows (mapv #(update % :frames vec) rows)
         columns (vec columns)
         cell (long cell)
         label-width (long label-width)
         n-cols (long (apply max (count columns) (map (comp count :frames) rows)))
         step (+ cell gap)
         width (+ label-width gap (* n-cols step))
         height (+ header-height gap (* (count rows) step))
         x-of (fn [c] (+ label-width gap (* (long c) step)))
         y-of (fn [r] (+ header-height gap (* (long r) step)))
         img (BufferedImage. (int width) (int height) BufferedImage/TYPE_INT_RGB)
         g (.createGraphics img)]
     (try
       (.setRenderingHint g RenderingHints/KEY_ANTIALIASING RenderingHints/VALUE_ANTIALIAS_ON)
       (.setRenderingHint g RenderingHints/KEY_STROKE_CONTROL RenderingHints/VALUE_STROKE_PURE)
       (.setRenderingHint g RenderingHints/KEY_TEXT_ANTIALIASING RenderingHints/VALUE_TEXT_ANTIALIAS_ON)
       (.setColor g margin-color)
       (.fillRect g 0 0 width height)
       (.setColor g grid-color)
       (.fillRect g label-width header-height (- width label-width) (- height header-height))
       (.setFont g (Font. Font/SANS_SERIF Font/PLAIN 11))
       (label! g 0 0 label-width header-height corner)
       (dotimes [c n-cols]
         (label! g (x-of c) 0 cell header-height (get columns c)))
       (doseq [[r {:keys [label frames]}] (map-indexed vector rows)]
         (label! g 0 (y-of r) label-width cell label)
         (dotimes [c n-cols]
           (let [box ^Graphics2D (.create g (int (x-of c)) (int (y-of r)) (int cell) (int cell))]
             (try
               (.setColor box Color/BLACK)
               (.fillRect box 0 0 cell cell)
               (draw-frame! box (get frames c) (double cell))
               (finally
                 (.dispose box))))))
       (finally
         (.dispose g)))
     (io/make-parents (io/file path))
     (ImageIO/write img "png" ^File (io/file path))
     path)))


;; A cue as the show clock plays it: show-clock/tick! worked out again from
;; its public parts, on a show time of its own, without the clock thread

(def ^:private default-beats
  "0, ¼ … 4 beats."
  (mapv #(* 0.25 %) (range 17)))

(defn- fresh-runtime
  "Show time as show-clock/start! starts it for state
   (show-time/reset-runtime!), as a value rather than in its atom: the
   requests already in state applied, its presses stamped."
  [state]
  (assoc show-time/initial-runtime
         :t0-ns 0
         :applied (show-time/request-ids state)
         :pulses (pulses/seed (get-in state [:playback :pulses]))))

(defn- played-alone
  "state with nothing playing but the cue at playback key k, started from
   its top as a new run: a grid cell's as a press starts it
   (grid/start-cue, with the :cue press tap reactions follow), a show's as
   the Shows tab's Play does. One that follows timecode or the CDJs is
   started as if it didn't: no timecode or deck plays here. No laser shows
   the test pattern or Identify, which would replace the cue on it."
  [state k]
  (let [state (-> state
                  (assoc-in [:playback :active-cues] {})
                  (update-in (shows/cue-path k) dissoc :timeline/chase)
                  (update :projector-ui dissoc :calibrating-projector-id :identify))
        run (random-uuid)]
    (if (shows/grid-cell? k)
      (grid/start-cue state (nth k 0) (nth k 1) {:run run})
      (update state :playback cue-timing/activate-cue k run {:timeline? true :start-beat 0.0}))))

(defn- tick-beats
  "Where the clock ticks, in the cue's beats, to reach each of beats: every
   quarter beat, so a beat on a quarter is reached exactly, as
   legacy-shows-test's play reaches it (finer while a quarter beat lasts
   more than a second, a gap the clock would skip:
   cue-timing/update-cue-timing), and at each of beats."
  [beats ms-per-beat]
  (let [step (loop [s 0.25] (if (> (* s (double ms-per-beat)) 1000.0) (recur (/ s 2.0)) s))
        n (long (Math/floor (/ (double (apply max beats)) step)))]
    (into (sorted-set) (concat (map #(* step (double %)) (range (inc n))) (map double beats)))))

(defn- cycle-map
  "The map the Map cycle that runs picks at this tick, as show-clock's
   cycle-step works it out (zone-patterns/cycle-pick at the global clock,
   with the tick's input values and presses), or nil when none runs."
  [state global input-values pulses beats]
  (when-let [{:keys [effect]} (zone-patterns/active-cycle state)]
    (let [ctx (assoc (cue-timing/get-global-timing-context global (double (or (ex/bpm state) 120.0)))
                     :input-values input-values
                     :pulses pulses)]
      (zone-patterns/cycle-pick (effects/resolve-effect-params effect ctx) pulses beats
                                (mapv :id (zone-maps/all-maps state))))))

(defn- render
  "show-clock's render of runs: each cue's frames by target
   (frame-service/generate-frames-by-zone) with what frame-service/
   cue-render gives it of the tick's one render context (its run's timing
   and tempo, a grid cell's column's default target, a show's replay), a
   show the editor shows with its audition
   (shows/audition-at), the show a recording pass records without what
   the pass quiets (recording/open-pass-quiet, rec the runtime's
   :recording); and the context the projector effects run at,
   the first run's timing at the global tempo with the tick's input values
   (nil with no run). {:cues [{:cell :run :zone-frames} …] :projector-ctx}"
  [state input-values global runs pulses zone-ctx rec]
  (let [bpm (double (or (ex/bpm state) 120.0))
        render-ctx (frame-service/render-context-with-inputs state input-values global pulses zone-ctx)
        pass (recording/open-pass-quiet state rec)]
    {:cues (mapv (fn [{:keys [cell run cue-chain] :as entry}]
                   (let [audition (shows/audition-at state cell)
                         {:keys [ctx] rc :render-ctx}
                         (frame-service/cue-render entry
                                                   (cond-> render-ctx
                                                     audition (assoc :audition audition)
                                                     (and pass (= cell (:key rec))) (assoc :pass pass))
                                                   bpm)]
                     {:cell cell
                      :run run
                      :zone-frames (frame-service/generate-frames-by-zone cue-chain ctx rc)}))
                 runs)
     :projector-ctx (when (seq runs)
                      (assoc (cue-timing/get-cue-timing-context (:cue-timing (first runs)) bpm)
                             :input-values (:input-values render-ctx)))}))

(defn- tick
  "What show-clock/tick! publishes of runtime's tick at now-ms that the
   preview and the engines draw from, {:cues :projector-ctx :routing
   :playing? :engine-inputs :preview}, worked out as tick! does: the zone
   map in use at the global beats (with the Map cycle's pick), its routing,
   what the zone stage reads, then every playing cue rendered, and what the
   engines take from state (multi-engine/engine-inputs, now-ms its wall
   clock)."
  [state runtime input-values now-ms]
  (let [pulses (show-time/pulse-view runtime)
        beats (show-time/global-beats runtime)
        global (:global runtime)
        map-id (zone-maps/effective-map-id state beats (cycle-map state global input-values pulses beats))
        routing (rig/routing (rig/routing-inputs state map-id))
        zone-ctx (frame-service/zone-ctx routing (zone-patterns/live-style state beats))
        {:keys [cues] :as rendered} (render state input-values global (show-time/active-runs state runtime) pulses zone-ctx
                                             (:recording runtime))
        composed (frame-service/laser-frames cues routing)]
    (assoc rendered
           :routing routing
           :playing? (boolean (get-in state [:playback :playing?]))
           :engine-inputs (multi-engine/engine-inputs state now-ms)
           :composed composed
           :preview (delay (frame-service/preview-data cues routing composed)))))

(defn- cue-key [k]
  (if (uuid? k) (shows/play-key k) k))

(defn cue-ticks
  "The cue at playback key k (cue-sheet!'s k) in state, played alone from
   its top as the show clock plays it, at each of beats (the cue's beats,
   at its tempo): {beat snapshot}, what show-clock/tick! publishes for the
   preview and the engines to draw from: the rendered cues (:cues), the
   routing, each laser's frame-service/laser-frames (:composed), which
   the engines and the preview share, frame-service/preview-data as a
   delay (:preview), and what the
   engines read (:playing?, :projector-ctx, :engine-inputs), so
   multi-engine's projector-frame makes each laser's frame from it as from
   the clock's. Show time is stepped as the clock steps it
   (show-time/step), every quarter beat from a fresh start; each tick is
   worked out as tick! works it out: the zone map and its Map cycle, the
   routing, the zone stage's context, the render. Pure: nothing is
   published, dispatched or written, and the step's reports are dropped. A
   render or Map cycle that throws throws here, where the clock would log
   it and draw nothing for it."
  [state k beats]
  (let [k (cue-key k)
        cue (or (shows/cue-at state k)
                (throw (ex-info (str "No cue at " (pr-str k)) {:key k})))
        _ (when-not (and (seq beats) (every? #(and (number? %) (<= 0 %)) beats))
            (throw (ex-info "beats: at least one, none negative" {:beats beats})))
        playing (played-alone state k)
        ms-per-beat (/ 60000.0 (double (playback/cue-bpm cue (double (or (ex/bpm state) 120.0)))))
        wanted (set (map double beats))
        input-values (:input-values (faders/tick-inputs (input-store/get-all-continuous-values)
                                                        (get-in state [:config :input :macro-map])))]
    (loop [runtime (fresh-runtime state)
           [b & more] (seq (tick-beats beats ms-per-beat))
           ticks (sorted-map)]
      (if (nil? b)
        ticks
        (let [now-ms (* (double b) ms-per-beat)
              runtime (:runtime (show-time/step runtime playing nil now-ms))]
          (recur runtime more (cond-> ticks
                                (contains? wanted b) (assoc b (tick playing runtime input-values now-ms)))))))))

(def ^:private all-stages
  "The stages of a laser's frame cue-sheet! can draw, in the engine's order."
  [:render :calibrated :sent])

(def ^:private default-stages
  "The stages cue-sheet! draws unless asked: what a laser's preview cell
   shows and what it is sent."
  [:render :sent])

(defn- stage-frame
  "The frame laser pid draws of tick (cue-ticks') at stage: :render, what
   its preview cell shows (composed and fitted, before its calibration);
   :sent, the frame its engine sends (multi-engine's projector-frame,
   through its calibration and then its safety zone); :calibrated, that
   frame with the laser's safety zone left out of the tick, which
   safety/apply-safety's default zone leaves as it is: what its safety
   stage is given. :calibrated keeps the tick's :composed, as
   frame-service/laser-frame reads no engine inputs."
  [tick pid stage]
  (case stage
    :render (some-> (:preview tick) deref (get-in [:projector-frames pid]) deref :frame)
    :calibrated (#'multi-engine/projector-frame
                 pid (update-in tick [:engine-inputs :projectors] #(cond-> % (contains? % pid) (update pid dissoc :safety))))
    :sent (#'multi-engine/projector-frame pid tick)))

(defn- cue-rows
  "The rows cue-sheet! draws of ticks (cue-ticks) at beats: the master
   view's, then for each laser that's on, in the rig's order, a row per
   stage of stages (stage-frame), labelled with its name and the stage."
  [state ticks beats stages]
  (let [at (mapv #(get ticks (double %)) beats)
        outputs (:outputs (:routing (val (first ticks))))]
    (into [{:label "Master" :frames (mapv #(some-> % :preview deref :points) at)}]
          (for [pid (rig/effective-order (get-in state [:rig :order]) (:projectors state))
                :when (contains? outputs pid)
                stage stages]
            {:label (str (rig/projector-name state pid) "\n" (name stage))
             :frames (mapv #(stage-frame % pid stage) at)}))))

(defn cue-sheet!
  "Sheet the cue at playback key k as the show clock plays it: write a PNG
   at path (sheet!) of what it draws at 0, ¼ … 4 beats after it starts, a
   column per beat, and return path. The first row is the master view
   (every zone, as the preview's Master cell shows it). Then come the
   lasers that are on, left to right, each with a row per stage of
   :stages, labelled with its name and the stage:
   - :render, what it draws, composed and fitted as its engine does it,
     before its calibration (as its preview cell shows it);
   - :calibrated, after its projector effects (its calibration): what its
     safety stage is given;
   - :sent, after its safety zone: what it is sent.
   The last two are its engine's own frames of the tick (multi-engine's
   projector-frame).

   k is a grid cell, [col row], or a show: [:show id] (shows/play-key), or
   just its id. The cue plays alone from its top, as a press or Play starts
   it; one that follows timecode or the CDJs as if started by hand, and no
   laser shows the test pattern or Identify instead. Show time starts
   fresh, as when the show clock starts, so a sheet doesn't depend on when
   it is made; the input store (the faders) is read as it is. The frames
   are cue-ticks'.

   opts: :state, the app state to play it in (default: the running app's,
   state/get-raw-state); :beats, the cue's beats to show (default 0, ¼ …
   4); :cell, a cell's side in px (default 80); :stages, each laser's rows,
   in that order (default [:render :sent]: what the preview shows and what
   reaches the laser, two rows a laser, which keeps a sheet short; when
   they differ, [:render :calibrated :sent] shows the stage where the
   difference starts, its calibration or its safety zone).

   Pure but for the PNG: it dispatches no event, writes neither app state
   nor show time, and publishes no tick, so no laser is sent anything. An
   effect or an engine stage that fails reports it as the clock's and the
   engines' do (backend.output-errors). In a running app a sheet runs the
   engines' real safety stage, and its calibrated row runs it without the
   laser's zone: a laser whose zone is failing has its error cleared for a
   moment and reported again, with a \"recovered\" line in the log.

   Before and after: when a change can alter what a laser draws
   (animation/, routing/, services/frame_service.clj, an effect), sheet
   the cues it touches from the same state on master (a worktree of it, or
   before you edit) and on your branch, into debug-output/ (gitignored).
   Read both PNGs, and name them and what changed in the as-built note. In
   the app's REPL (the app-repl skill; the :dev alias puts test/ on the
   classpath):

     (require '[laser-show.test-support.contact-sheet :as sheet])
     (sheet/cue-sheet! \"debug-output/chase-before.png\" [0 0]) ; on master
     (sheet/cue-sheet! \"debug-output/chase-after.png\" [0 0])  ; on the branch
     (sheet/cue-sheet! \"debug-output/intro.png\" [:show id] {:beats [0 1 2 3 4]})
     (sheet/cue-sheet! \"debug-output/stages.png\" [0 0] {:stages [:render :calibrated :sent]})

   Without the app, pass a state, e.g. a fixture show on its rig:
   {:state (laser-show.routing.legacy-shows-test/open-show \"item-zones\")}.
   A script run with clojure.main ends with (System/exit 0): this namespace
   loads cljfx (through state.core), which starts JavaFX, and its thread
   keeps the JVM alive after the PNG is written."
  ([path k] (cue-sheet! path k {}))
  ([path k {:keys [beats cell stages] :or {beats default-beats cell 80 stages default-stages} :as opts}]
   (when-not (and (sequential? stages) (every? (set all-stages) stages))
     (throw (ex-info "stages: any of :render, :calibrated and :sent" {:stages stages})))
   (let [state (or (:state opts)
                   (state/get-raw-state)
                   (throw (ex-info "No app state: pass :state, or run it where the app runs" {})))
         ticks (cue-ticks state k beats)]
     (sheet! path (cue-rows state ticks beats stages) {:columns beats :corner "beat" :cell cell}))))
