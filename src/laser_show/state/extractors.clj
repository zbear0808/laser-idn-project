(ns laser-show.state.extractors
  "Pure reads of the raw state map, each taking state first: for backends
   with (state/get-raw-state), and for subs through fx/sub-val, e.g.
   (fx/sub-val context ex/bpm)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.output.fields :as fields]))

(defn- config [state]
  (:config state))

(defn window-config [state]
  (:window (config state)))

(defn- timing [state]
  (:timing state))

(defn bpm
  "The tempo: [:timing :bpm] when finite and positive, else
   cue-timing/default-bpm (AGENTS.md, Bad values); the one read of it."
  ^double [state]
  (or (cue-timing/tempo (:bpm (timing state))) cue-timing/default-bpm))

(defn computer-lead-ms
  "This computer's lead, for each laser without a :lead-ms of its own:
   [:config :output :lead-ms] kept in fields/lead-ms's range, else its :default."
  [state]
  (or (fields/clamp-lead-ms (get-in (config state) [:output :lead-ms]))
      (:default fields/lead-ms)))

(defn known-interfaces
  "The network interfaces (output.networks/interfaces' data) as the newest scan
   or address check read them, nil before either."
  [state]
  (let [{:keys [last-scan reach]} (:rig-ui state)]
    (->> (cons last-scan (vals reach))
         (filter #(seq (:networks %)))
         (sort-by :at-ms)
         last
         :networks)))

(defn- playback [state]
  (:playback state))

(defn playing? [state]
  (:playing? (playback state)))

(defn stopped?
  "Was Stop, BLACKOUT or E-STOP pressed, and has nothing started since? false when the last cue ended by itself."
  [state]
  (and (true? (:stopped? (playback state))) (not (playing? state))))

(defn estop?
  "Is E-STOP on ([:vibe-runtime :estop?])? Then nothing lights: the
   transport stays stopped and a start waits with the held cues."
  [state]
  (true? (get-in state [:vibe-runtime :estop?])))

(defn blackout?
  "Is BLACKOUT on ([:vibe-runtime :blackout?]): pressed, and nothing started
   since? Then the next start brings the held cues back with it."
  [state]
  (true? (get-in state [:vibe-runtime :blackout?])))

(defn start-opts
  "What E-STOP and BLACKOUT make of a cue start now (cue-timing/activate-cue's
   opts): {:dark? (E-STOP on) :resume? (BLACKOUT on)}."
  [state]
  {:dark? (estop? state) :resume? (blackout? state)})

(defn trigger-mode
  "How a press plays cue (its chain): the show's trigger mode, unless it is
   :default, then the cue's own (:toggle when it has none): :toggle,
   :retrigger or :held (it plays while the press is held)."
  [state cue]
  (let [global-mode (get-in state [:config :cue :trigger-mode])]
    (if (= global-mode :default)
      (get cue :trigger-mode :toggle)
      global-mode)))

(defn active-cues
  "Get the map of active cues: {key intent}, a key a grid cell [col row] or
   a show [:show id] (timeline.shows/play-key)."
  [state]
  (:active-cues (playback state)))

(defn resync-rate
  "Get the phase resync rate (beats to reach ~63% correction)."
  [state]
  (:resync-rate (playback state)))

(def grid-cols
  "The columns of the cue grid and the effects grid: 8."
  8)

(def ^:private min-rows 4)

(def max-cue-rows
  "The most rows the cue grid has: 26, A to Z."
  26)

(defn- rows-for
  [layout]
  (let [last-row (reduce (fn [m k]
                           (if (and (vector? k) (= 2 (count k)) (nat-int? (nth k 1)))
                             (max m (long (nth k 1)))
                             m))
                         -1 (keys layout))]
    (-> (+ 2 last-row) (max min-rows) (min max-cue-rows))))

(defn cue-grid-size
  "[cols rows] of a cue grid of layout ({[col row] cue-id}, [:grid :cues]): 8
   columns, and one row past the last with a cue, so the bottom row is empty,
   4 to max-cue-rows; a key that isn't [col row] counts for nothing."
  [layout]
  [grid-cols (rows-for layout)])

(defn grid-size
  "[cols rows] of the cue grid in state (cue-grid-size)."
  [state]
  (cue-grid-size (get-in state [:grid :cues])))

(def effects-grid-size
  "[cols rows] of the effects grid: always 8 × 4."
  [grid-cols min-rows])

(defn pinned-folders
  "The folders pinned in the file browser, [:config :places]: its texts, [] when
   settings.edn held something else."
  [state]
  (let [v (get-in state [:config :places])]
    (if (sequential? v) (filterv string? v) [])))

(defn project-folder
  "The folder the open show's file is in, or nil while the show has no file."
  [state]
  (let [file (get-in state [:project :current-file])]
    (when (string? file)
      (.getParent (.getAbsoluteFile (java.io.File. ^String file))))))

(defn browser-example
  "The entry of kind (:example-cue or :example-effect) at example-cell in the file
   browser's last listing of the example folder path, or nil."
  [state path kind example-cell]
  (some #(when (and (= kind (:kind %)) (= example-cell (:cell %))) %)
        (get-in state [:ui :browser :listings path :entries])))

(defn- ui [state]
  (:ui state))

(defn active-tab [state]
  (:active-tab (ui state)))

(defn clipboard [state]
  (:clipboard (ui state)))

(defn dialogs [state]
  (:dialogs (ui state)))

(defn- backend [state]
  (:backend state))

(defn link-data [state]
  (:link (backend state)))

(defn tempo-source
  "What sets the BPM now: the [:config :tempo-source] chosen, but :manual
   while that is Link and Link is off."
  [state]
  (case (get-in state [:config :tempo-source])
    :link (if (:link-enabled? (link-data state)) :link :manual)
    :midi-clock :midi-clock
    :manual))

(defn tempo-followed?
  "Does a device set the BPM (tempo-source: Link or MIDI Clock), so the BPM
   field and tap tempo do nothing?"
  [state]
  (not= :manual (tempo-source state)))

(defn project [state]
  (:project state))

(defn project-dirty? [state]
  (:dirty? (project state)))
