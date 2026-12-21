(ns laser-show.test-support.rig-shows
  "Six shows on one rig and how a test plays them: the fixture shows
   (test/laser_show/routing/rig_shows/<name>.edn) opened as File > Open does,
   each cue played alone at beats, its frames digested for rig-shows-test's
   golden. The rig: Lasers 1-4 (4 off) and Crowd (excluded from All)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.routing.compose :as compose]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.preview :as preview]))

(def show-names
  "The fixture shows, test/laser_show/routing/rig_shows/<name>.edn, each a
   project zip's files ({filename data})."
  ["destination" "item-zones" "selectors" "timeline" "preview" "starter"])

(def rig-projectors
  "The rig's projectors, as this machine's state holds them."
  {:p1 {:name "Laser 1" :host "10.0.0.1" :service-id 0 :enabled? true :zone-groups [] :exclude-from-all? false
        :stable-id [:host "10.0.0.1" 0]}
   :p2 {:name "Laser 2" :host "10.0.0.2" :service-id 0 :enabled? true :zone-groups [:graphics] :exclude-from-all? false
        :stable-id [:host "10.0.0.2" 0] :safety {:limit [-0.8 -0.6 0.8 0.9] :blocked []}}
   :p3 {:name "Laser 3" :host "10.0.0.3" :service-id 0 :enabled? true :zone-groups [:left] :exclude-from-all? false
        :stable-id [:host "10.0.0.3" 0]}
   :p4 {:name "Laser 4" :host "10.0.0.4" :service-id 0 :enabled? false :zone-groups [:graphics] :exclude-from-all? false
        :stable-id [:host "10.0.0.4" 0]}
   :p5 {:name "Crowd" :host "10.0.0.5" :service-id 0 :enabled? true :zone-groups [:crowd] :exclude-from-all? true
        :tags #{:crowd-scanning} :stable-id [:host "10.0.0.5" 0]}})

(def ^:private rig {:order [:p1 :p2 :p3 :p4 :p5] :middle :split :split-width 0.75})

(defn rig-state
  "This machine's state before a show is opened: a new one, on the rig."
  []
  (assoc (domains/build-initial-state) :projectors rig-projectors :virtual-projectors {} :rig rig))

(defn show-file
  "The fixture show's files; a hardware.edn without projectors gets the
   rig's, as a show saved on this rig has."
  [show-name]
  (-> (str "laser_show/routing/rig_shows/" show-name ".edn")
      io/resource
      slurp
      edn/read-string
      (update "hardware.edn" #(merge {:projectors rig-projectors :virtual-projectors {}} %))))

(defn open-show
  "The state after File > Open of the fixture show on the rig."
  [show-name]
  (persistent/apply-loaded-project (rig-state) (show-file show-name) (str show-name ".zip")))

(def beats
  "Where each cue is looked at: at 120 BPM, 0, 750 and 3,625 ms after it
   starts. The clock is ticked every quarter beat (125 ms) to get there: it
   skips a gap longer than a second (cue-timing)."
  [0.0 1.5 7.25])

(defn- tick-ns [beat]
  (long (* (double beat) 500.0 1e6)))

(def ^:private ticks
  (mapv #(* 0.25 %) (range (inc (long (* 4 (peek beats)))))))

(def ^:private steps-per-unit
  65536.0)

(defn- step [v]
  (Math/round (* steps-per-unit (double v))))

(defn digest
  "A frame as {:points :hash}: its point count and the hash of its points'
   numbers in steps of 1/65536 (two frames hash alike only when every number
   rounds to the same step). nil for no frame."
  [frame]
  (when frame
    {:points (frame/n frame)
     :hash (hash (mapv #(mapv step %) (frame/->vectors frame)))}))

(defn with-packed-presets
  "(f) with every preset's frame made a Frame (frame/from-vectors), as a
   packed producer draws it: the render, joins, fit guard and preview then
   run on Frames."
  [f]
  (let [with-params presets/generate-frame-with-params
        plain presets/generate-frame]
    (with-redefs [presets/generate-frame-with-params (fn [id params ctx] (frame/from-vectors (with-params id params ctx)))
                  presets/generate-frame (fn [id ctx] (frame/from-vectors (plain id ctx)))]
      (f))))

(defn- lasers
  [snapshot]
  (into (sorted-map)
        (map (fn [pid]
               [pid (some-> (compose/projector-frame (:cues snapshot) (:routing snapshot) pid)
                            (select-keys [:frame :regions]))]))
        (sort (keys (get-in snapshot [:routing :outputs])))))

(defn- preview-cells
  [state snapshot]
  (let [p (some-> (:preview snapshot) deref)]
    (mapv #(let [f (preview/cell-points p %)] (when (pos? (frame/n f)) f)) (get-in state [:config :preview :grid-cells]))))

(defn golden-frames
  "One tick as the golden holds it before digest: {:lasers {pid {:frame
   :regions}} :preview [points per cell]}, each frame routing.compose's, before
   calibration."
  [state snapshot]
  {:lasers (lasers snapshot)
   :preview (preview-cells state snapshot)})

(defn play-ticks
  "The cue at play key k played alone, ticked at each of tick-beats (a beat
   apart at most): {beat (of-tick state snapshot)} at each tick for which
   (keep? beat) holds."
  [opened k of-tick tick-beats keep?]
  (state/init-state! opened)
  (show-time/reset-runtime!)
  (try
    (with-redefs [events/dispatch! (fn [_])]
      (events/event-handler (if (shows/play-key? k)
                              {:event/type :shows/play :show-id (shows/key-show-id k)}
                              {:event/type :grid/trigger-cell :col (nth k 0) :row (nth k 1)}))
      (into (sorted-map)
            (keep (fn [b]
                    (let [s (show-clock/tick! (tick-ns b))]
                      (when (keep? b)
                        [b (of-tick (state/get-raw-state) s)]))))
            tick-beats))
    (finally
      (show-time/reset-runtime!))))

(defn play
  "The cue at play key k played alone, ticked every quarter beat: {beat
   (of-tick state snapshot)} at each of beats (of-tick golden-frames by default)."
  ([opened k] (play opened k golden-frames))
  ([opened k of-tick]
   (play-ticks opened k of-tick ticks (fn [b] (some #(== b %) beats)))))

(defn digests
  "play's frames as the golden holds them: each frame as its digest, each
   laser's with its :regions."
  [played]
  (into (sorted-map)
        (map (fn [[b {:keys [lasers preview]}]]
               [b {:lasers (into (sorted-map)
                                 (map (fn [[pid l]] [pid (when l (assoc (digest (:frame l)) :regions (:regions l)))]))
                                 lasers)
                   :preview (mapv digest preview)}]))
        played))
