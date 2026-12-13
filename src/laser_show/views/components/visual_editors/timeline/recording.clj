(ns laser-show.views.components.visual-editors.timeline.recording
  "The timeline editor's Record controls and the overlay of a pass as it
   records (performance recording PR-R, 02-record.md §4 Views):
   record-controls, the ● button (timeline-record), Capture
   (timeline-record-capture, R2) and Record ▸ (timeline-record-menu:
   count-in, Overdub, Punch, Add performance tracks, and the Record and
   Capture controls' learn items); recording-overlay, a canvas over the
   lanes that draws the session's passes from the show clock's newest tick
   (show-time's snapshot :recording), each until app state has written it:
   in replace mode the quieted rows shaded, a red band over the open
   pass's rows to the playhead, and every item the pass will write drawn
   with the lanes' own drawing (timeline.draw), on the rows the lanes will
   draw it on once written, the open ones growing to the playhead
   (recording/draw-passes, pass-view-spans), and each parameter move
   Automation Arm records on its parameter's lane (a curve track's row, or
   the open envelope row) as it grows. The ●
   is red while a session records and orange while the tick's session
   counts in, lit on each beat's first half."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [laser-show.animation.show-time :as show-time]
            [laser-show.css.canvas :as cc]
            [laser-show.subs :as subs]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.trigger-bank :as trigger-bank]
            [laser-show.views.components.visual-editors.timeline.draw :as draw])
  (:import [javafx.css PseudoClass]
           [javafx.scene Node]
           [javafx.scene.canvas Canvas GraphicsContext]))

(defn- record-tooltip [status armed show-id arm?]
  (cond
    (= :stopping (:state status)) "Finishing the last take"
    (and status (not= show-id (:show-id status))) (str "Recording '" (:name status) "': Record stops it (F9)")
    status "Stop recording (F9)"
    (and (empty? armed) arm?) "Record parameter moves (F9)"
    (empty? armed) "Arm a track or turn on Automation Arm to record (Record ▸ Add performance tracks)"
    arm? "Record the armed tracks and parameter moves (F9)"
    :else "Record the armed tracks (F9)"))

(defn- capture-tooltip
  [status armed]
  (cond
    status "Capture keeps what you played without Record: stop recording first"
    (empty? armed) "Arm a track to capture into (Record ▸ Add performance tracks)"
    :else "Capture: keep the pads you just played on the armed tracks (the look and the faders only Record takes)"))

(defn- hint
  [id tip control]
  {:fx/type :label
   :id id
   :content-display :graphic-only
   :padding 0
   :tooltip {:fx/type :tooltip :text tip}
   :graphic control})

(def ^:private count-in-class (PseudoClass/getPseudoClass "count-in"))

(defn- redraw-record!
  [^Node node snapshot {:keys [session-id count-in-at]}]
  (let [rec (:recording snapshot)
        count-in? (recording/counting-in? snapshot session-id count-in-at)
        beats (when (and count-in? (= session-id (:session rec)) (clock-view/fresh-tick snapshot))
                (:global-beats rec))]
    (.pseudoClassStateChanged node count-in-class count-in?)
    (clock-view/blink! node (and (number? beats) (>= (- (double beats) (Math/floor (double beats))) 0.5)))))

(defn record-controls
  "The ● Record button, Capture and the Record ▸ menu for show show-id; ●
   and Capture in labels that say why they are disabled
   (timeline-record-hint, timeline-record-capture-hint). With Automation
   Arm on (header/automation-arm-toggle) ● records parameter moves, a
   track armed or not."
  [{:keys [fx/context show-id]}]
  (let [status (fx/sub-ctx context subs/recording-status)
        armed (fx/sub-ctx context subs/armed-tracks show-id)
        {:keys [count-in overdub? punch? automation-arm?]} (fx/sub-ctx context subs/recording-settings)
        learn-items (fn [id-prefix noun target clear]
                      (trigger-bank/learn-menu-items
                       context
                       {:id-prefix id-prefix :noun noun :target target
                        :bindings (fx/sub-ctx context trigger-bank/target-bindings target)
                        :clear clear}))
        recording-here? (= show-id (:show-id status))
        record-tip (record-tooltip status armed show-id automation-arm?)
        capture-tip (capture-tooltip status armed)]
    {:fx/type :h-box
     :alignment :center-left
     :spacing 2
     :children
     [(hint "timeline-record-hint" record-tip
            {:fx/type clock-view/ext-clock-redraw
             :redraw! #'redraw-record!
             :desc {:fx/type :button
                    :id "timeline-record"
                    :style-class (cond-> ["button" "tl-icon-button" "tl-record"]
                                   (= :recording (:state status)) (conj "tl-record-on"))
                    :focus-traversable false
                    :text "●"
                    :disable (or (= :stopping (:state status)) (and (nil? status) (empty? armed) (not automation-arm?)))
                    :tooltip {:fx/type :tooltip :text record-tip}
                    :user-data (select-keys status [:session-id :count-in-at])
                    :on-action {:event/type :recording/toggle :show-id show-id}}})
      (hint "timeline-record-capture-hint" capture-tip
            {:fx/type :button
             :id "timeline-record-capture"
             :style-class ["button" "tl-icon-button"]
             :focus-traversable false
             :graphic {:fx/type fa/icon :name :history :size 11}
             :disable (or (some? status) (empty? armed))
             :tooltip {:fx/type :tooltip :text capture-tip}
             :on-action {:event/type :recording/capture :show-id show-id}})
      {:fx/type :menu-button
       :id "timeline-record-menu"
       :style-class ["menu-button" "tl-icon-button"]
       :focus-traversable false
       :graphic {:fx/type fa/icon :name :sliders :size 11}
       :tooltip {:fx/type :tooltip :text "Record options"}
       :items (-> (mapv (fn [n]
                          {:fx/type :check-menu-item
                           :id (str "timeline-record-count-in-" n)
                           :text (case (long n) 0 "No count-in" 1 "Count in 1 bar" (str "Count in " n " bars"))
                           :selected (= n count-in)
                           :on-action {:event/type :recording/set-option :key :count-in :value n}})
                        recording/count-in-choices)
                  (into
                    [{:fx/type :separator-menu-item}
                     {:fx/type :check-menu-item
                      :id "timeline-record-overdub"
                      :text "Overdub (keep what the tracks have)"
                      :selected (boolean overdub?)
                      :on-action {:event/type :recording/set-option :key :overdub? :toggle? true}}
                     {:fx/type :check-menu-item
                      :id "timeline-record-punch"
                      :text "Punch in and out at the loop"
                      :selected (boolean punch?)
                      :on-action {:event/type :recording/set-option :key :punch? :toggle? true}}
                     {:fx/type :separator-menu-item}
                     {:fx/type :menu-item
                      :id "timeline-record-add-tracks"
                      :text "Add performance tracks"
                      :disable recording-here?
                      :on-action {:event/type :recording/add-performance-tracks :show-id show-id}}
                     {:fx/type :separator-menu-item}])
                  (into (learn-items "timeline-record" "Record Control" {:type :record}
                                     {:event/type :recording/clear-control}))
                  (into (learn-items "timeline-record-capture" "Capture Control" {:type :capture}
                                     {:event/type :recording/clear-control :action :capture})))}]}))

(defn- row-targets
  [rows routes tracks audition]
  (let [track-roles (reduce-kv (fn [m role ids] (reduce #(update %1 %2 (fnil conj #{}) role) m ids)) {} routes)
        colors (layout/track-colors tracks)
        auditioned (takes/audible (model/takes-by-track tracks) audition)]
    (into []
          (keep (fn [r]
                  (case (:kind r)
                    :track (when-let [roles (get track-roles (:id r))]
                             {:row r :roles roles
                              :opts {:color (:color r)
                                     :dimmed? (boolean (or (:muted? r) (contains? auditioned (:id r))))}})
                    :folder (let [inside (into #{} (map :id) (tree-seq model/track-group? #(:items % []) (:track r)))
                                  bars (reduce-kv (fn [m t roles]
                                                    (if (contains? inside t)
                                                      (reduce #(update %1 %2 (fnil conj []) (draw/summary-color (get colors t))) m roles)
                                                      m))
                                                  {} track-roles)]
                              (when (seq bars) {:row r :bars bars}))
                    nil)))
          rows)))

(defn- fill-span!
  [^GraphicsContext gc view r a b width]
  (let [x0 (max 0.0 (double (layout/beat->x view a)))
        x1 (min (double width) (double (layout/beat->x view b)))]
    (when (< x0 x1)
      (.fillRect gc x0 (layout/row-y view r) (- x1 x0) (double (:h r))))))

(defn- draw-target!
  [^GraphicsContext gc view {:keys [row roles opts bars]} spans height]
  (let [y (double (layout/row-y view row))]
    (when (and (< y (double height)) (> (+ y (double (:h row))) (double (:ruler-h layout/metrics))))
      (if bars
        (doseq [span spans
                bar (get bars (:role span))]
          (draw/draw-summary-bar! gc view row span bar))
        (let [mine (filterv #(contains? roles (:role %)) spans)]
          (doseq [span mine]
            (case (:type span)
              :press (draw/draw-mark! gc view row span opts)
              :blackout (draw/draw-blackout! gc view row span opts)
              (draw/draw-clip! gc view row span opts)))
          (draw/draw-overlaps! gc view row mine))))))

(defn- draw-run!
  [^GraphicsContext gc view row points width]
  (let [n (count points)
        xs (double-array n)
        ys (double-array n)
        y (layout/row-y view row)
        h (double (:h row))
        [ls le] (when (= :envelope (:kind row)) (:lit row))
        c0 (if ls (max 0.0 (double (layout/beat->x view ls))) 0.0)
        c1 (if le (min (double width) (double (layout/beat->x view le))) (double width))]
    (dotimes [i n]
      (let [p (nth points i)]
        (aset xs i (double (layout/beat->x view (nth p 0))))
        (aset ys i (layout/value-y view row (nth p 1)))))
    (when (< c0 c1)
      (.save gc)
      (.beginPath gc)
      (.rect gc c0 y (- c1 c0) h)
      (.clip gc)
      (let [x0 (aget xs 0)
            x1 (aget xs (dec n))]
        (.setFill gc cc/tl-record-cover)
        (.fillRect gc x0 y (- x1 x0) h)
        (.setFill gc cc/tl-record-band)
        (.fillRect gc x0 y (- x1 x0) h))
      (if (= 1 n)
        (do (.setFill gc cc/tl-record-run)
            (.fillOval gc (- (aget xs 0) 3.0) (- (aget ys 0) 3.0) 6.0 6.0))
        (do (.setStroke gc cc/tl-record-run)
            (.setLineWidth gc 1.5)
            (.strokePolyline gc xs ys n)))
      (.restore gc))
    {:lane (:id row) :n n :clip [c0 c1]
     :from [(aget xs 0) (aget ys 0)] :to [(aget xs (dec n)) (aget ys (dec n))]}))

(defn- draw-runs!
  [^GraphicsContext gc view lanes runs width]
  (into []
        (for [[ek rs] runs
              :let [row (get lanes ek)]
              :when row
              {:keys [points]} rs
              :when (seq points)]
          (assoc (draw-run! gc view row points width) :param ek))))

(defn- draw-passes!
  [^Canvas canvas {:keys [view targets mode session lanes]} passes samples runs]
  (let [gc (.getGraphicsContext2D canvas)
        width (.getWidth canvas)
        height (.getHeight canvas)
        ruler-h (double (:ruler-h layout/metrics))
        [b0 b1] (layout/visible-beat-range view)
        half-mark (/ (/ (double (:mark-px layout/metrics)) 2.0) (double (:zoom view)))
        rows (into [] (comp (filter :roles) (map :row)) targets)]
    (.clearRect gc 0 0 width height)
    (.save gc)
    (.beginPath gc)
    (.rect gc 0 ruler-h width (- height ruler-h))
    (.clip gc)
    (try
     (let [shown (mapv (fn [{:keys [pass start end open? acc]}]
                         (when (= :replace mode)
                           (.setFill gc cc/tl-record-quiet)
                           (doseq [r rows] (fill-span! gc view r start end width)))
                         (when open?
                           (.setFill gc cc/tl-record-band)
                           (doseq [r rows] (fill-span! gc view r start end width)))
                         (let [spans (sort-by :timeline/start
                                              (into (recording/pass-view-spans acc (- (double b0) half-mark) (+ (double b1) half-mark) end)
                                                    (map #(assoc % :open? open?))
                                                    (recording/fader-spans (get samples pass) (:routes session) start end
                                                                           b0 b1 (:zoom view))))]
                           (doseq [t targets] (draw-target! gc view t spans height))
                           {:pass pass :spans spans :runs (draw-runs! gc view lanes (get runs pass) width)}))
                       passes)]
       (.put (.getProperties canvas) ::shown shown))
     (finally (.restore gc)))))

(defn- pass-values
  [rec passes known open k]
  (into {}
        (map (fn [{:keys [pass]}]
               [pass (or (if (= pass (:current rec)) (open rec) (get-in rec [:passes pass k]))
                         (get-in rec [:reports pass k])
                         (get known pass))]))
        passes))

(defn- redraw-pass!
  [^Canvas canvas snapshot {:keys [show-id session] :as data}]
  (let [rec (:recording snapshot)
        playhead (show-time/cue-beats snapshot (shows/play-key show-id))
        props (.getProperties canvas)
        drawn [playhead (:session rec) (:stamped-to rec) (:current rec) (count (:passes rec)) (count (:reports rec))
               (get-in rec [:passes (:current rec) :samples]) (get-in rec [:param :runs]) data]]
    (when (not= drawn (.get props ::drawn))
      (.put props ::drawn drawn)
      (let [[cache passes] (if session
                             (recording/draw-passes (.get props ::cache) data rec playhead)
                             [nil []])
            mine (when (= (:id session) (:session rec)) rec)
            samples (pass-values mine passes (.get props ::samples) #(get-in % [:passes (:current %) :samples]) :samples)
            runs (pass-values mine passes (.get props ::runs) #(get-in % [:param :runs]) :param-runs)]
        (.put props ::cache cache)
        (.put props ::samples samples)
        (.put props ::runs runs)
        (if (seq passes)
          (draw-passes! canvas data passes samples runs)
          (do (.clearRect (.getGraphicsContext2D canvas) 0 0 (.getWidth canvas) (.getHeight canvas))
              (.put props ::shown [])))))))

(defn- run-lanes
  [rows]
  (into {} (keep (fn [r] (when-let [ek (layout/row-param r)] [ek r]))) rows))

(defn recording-overlay
  "The canvas over the lanes that draws the passes of show-id as they
   record (timeline-record-overlay); nothing while no session records it."
  [{:keys [fx/context show-id view rows]}]
  (let [sess (fx/sub-val context get-in [:recording :session])
        here? (= show-id (:show-id sess))
        tracks (when here? (fx/sub-val context get-in (conj (shows/show-path show-id) :tracks)))]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-pass!
     :desc {:fx/type :canvas
            :id "timeline-record-overlay"
            :managed false
            :mouse-transparent true
            :visible here?
            :width (if here? (:width view) 0.0)
            :height (if here? (:height view) 0.0)
            :user-data (if here?
                         {:show-id show-id :session sess :view view :mode (:mode sess)
                          :log (fx/sub-val context get-in [:recording :log])
                          :written (fx/sub-val context get-in [:recording :written])
                          :targets (row-targets rows (:routes sess) tracks
                                                (fx/sub-val context get-in [:ui :timeline-editor show-id :audition]))
                          :lanes (run-lanes rows)}
                         {:show-id show-id})}}))
