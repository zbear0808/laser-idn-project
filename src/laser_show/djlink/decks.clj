(ns laser-show.djlink.decks
  "The CDJ network's decks as plain data, pure: the owner (input.djlink) and
   the simulator turn beat-link's reports into maps and fold them into a
   snapshot {:players :devices :mixer?}. A deck at [:backend :djlink :decks n]
   is {:player :model :loaded? :track :bpm (as it plays) :playing? :on-air?
   :master? :started-at :caps}; :caps comes from what it sends, not its model."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]))

(defn caps
  "{:precise? :metadata? :beats?}: what a deck can give, from its status (with
   the owner's observations), metadata and position entry."
  [status metadata position]
  {:precise? (boolean (or (:precise? status) (:precise? position)))
   :metadata? (boolean (and (:loaded? status) (some? (:title metadata))))
   :beats? (boolean (:beats? status))})

(defn quality
  "How exact a deck's position is: :exact (absolute position packets),
   :beat-estimated (beat packets and the beat grid) or nil (neither)."
  [{:keys [precise? beats?]}]
  (cond
    precise? :exact
    beats? :beat-estimated
    :else nil))

(defn- track-identity
  [metadata signature]
  (when (some? (:title metadata))
    (u/filter-vals {:title (:title metadata)
                    :artist (:artist metadata)
                    :duration-ms (:duration-ms metadata)
                    :signature signature}
                   some?)))

(defn- keyed-to?
  [status metadata]
  (and (some? (:source metadata)) (= (:source metadata) (:source status))))

(def ^:private max-pitch 2.0) ; Pro DJ Link CDJ Status Packets: a pitch of 00200000 is double speed, +100 %

(defn- playing-bpm
  [{:keys [bpm pitch]}]
  (let [track-bpm (cue-timing/tempo bpm)
        pitch (cue-timing/positive pitch)]
    (when (and track-bpm pitch (<= pitch max-pitch))
      (cue-timing/tempo (/ (Math/round (* 10.0 (double track-bpm) (double pitch))) 10.0)))))

(defn deck-from-status
  "One deck from a player's status, metadata, signature and position entry
   (each nil when unknown). :track: loaded, the metadata's :source the status's.
   :bpm: the track's x pitch, in 0.1 steps; nil when unknown or at pitch 0."
  [status metadata signature position]
  (let [loaded? (boolean (:loaded? status))
        metadata (when (keyed-to? status metadata) metadata)
        caps (caps status metadata position)]
    {:player (:player status)
     :model (:model status)
     :loaded? loaded?
     :track (when (and loaded? (:metadata? caps)) (track-identity metadata signature))
     :bpm (when loaded? (playing-bpm status))
     :playing? (boolean (and loaded? (:playing? status)))
     :on-air? (boolean (:on-air? status))
     :master? (boolean (:master? status))
     :started-at (:started-at status)
     :caps caps}))

(defn decks
  "{player deck} for every player in snapshot that has sent a status, its
   position from positions ({player entry}, djlink/!positions)."
  [{:keys [players]} positions]
  (into (sorted-map)
        (keep (fn [[player {:keys [status metadata signature] :as raw}]]
                (when status
                  [player (deck-from-status (merge status (select-keys raw [:started-at :beats? :precise?]))
                                            metadata signature (get positions player))])))
        players))

(def empty-snapshot
  "The snapshot before anything was heard."
  {:players {} :devices {} :mixer? false})

(defn step-status
  "snapshot with a player's status at now-ms: :started-at when it starts
   playing; a new track drops the metadata and signature, unless the metadata
   is keyed to it (:source, as beat-link can send it before the status)."
  [snapshot {:keys [player] :as status} now-ms]
  (update-in snapshot [:players player]
             (fn [{old :status :as raw}]
               (let [new-track? (not= (:source old) (:source status))
                     started? (and (:playing? status) (:loaded? status)
                                   (or new-track? (not (:playing? old))))]
                 (cond-> (assoc raw :status status)
                   (and new-track? (not (keyed-to? status (:metadata raw)))) (dissoc :metadata :signature)
                   started? (assoc :started-at now-ms))))))

(defn step-metadata
  "snapshot with player's metadata map, or without it for nil (unloaded,
   or not found); metadata for another :source than the last drops its signature."
  [snapshot player metadata]
  (if metadata
    (update-in snapshot [:players player]
               (fn [{old :metadata :as raw}]
                 (cond-> (assoc raw :metadata metadata)
                   (not= (:source old) (:source metadata)) (dissoc :signature))))
    (update-in snapshot [:players player] dissoc :metadata)))

(defn step-signature
  "snapshot with player's track signature, or without it for nil."
  [snapshot player signature]
  (if signature
    (assoc-in snapshot [:players player :signature] signature)
    (update-in snapshot [:players player] dissoc :signature)))

(defn step-beat
  "snapshot noting that player sends beat packets."
  [snapshot player]
  (assoc-in snapshot [:players player :beats?] true))

(defn step-precise
  "snapshot noting that player sends absolute position packets."
  [snapshot player]
  (assoc-in snapshot [:players player :precise?] true))

(defn step-mixer
  "snapshot noting that a mixer is on the network (its status was seen):
   on-air then counts (driving)."
  [snapshot]
  (assoc snapshot :mixer? true))

(defn step-device-found
  "snapshot with a device announced: {:number :name}."
  [snapshot {:keys [number] :as device}]
  (assoc-in snapshot [:devices number] device))

(defn step-device-lost
  "snapshot without device number: its deck goes too."
  [snapshot number]
  (-> snapshot
      (update :devices dissoc number)
      (update :players dissoc number)))

(defn devices
  "The devices announced, by number: [{:number :name}]."
  [snapshot]
  (vec (vals (into (sorted-map) (:devices snapshot)))))

(defn- can-drive?
  [{:keys [playing? show-id]}]
  (and playing? (some? show-id)))

(defn driving
  "The player whose show plays, or nil: the tempo master if it can drive, else of the decks
   that can drive, the one on air that started playing last (on-air ignored without a mixer);
   ties to the lower number."
  [decks mixer?]
  (let [candidates (filter can-drive? (vals decks))]
    (if-let [master (u/seek :master? candidates)]
      (:player master)
      (some->> candidates
               (filter #(or (not mixer?) (:on-air? %)))
               seq
               (sort-by (juxt #(or (:started-at %) Long/MIN_VALUE) #(- (long (:player %))))
                        #(compare %2 %1))
               first
               :player))))

(defn position-at
  "A deck's track position in ms at now-ns from its position entry: moving at
   :pitch while playing (backwards reversing, never below 0), held while
   paused; nil without an entry."
  [{:keys [ms at-ns pitch playing? reverse?]} now-ns]
  (when ms
    (if (and playing? at-ns)
      (let [moved (* (/ (- (double now-ns) (double at-ns)) 1e6) (double (or pitch 1.0)))]
        (max 0.0 (if reverse? (- (double ms) moved) (+ (double ms) moved))))
      (double ms))))

(def ^:private unsupported-models
  #{"XDJ-RX" "XDJ-RX2"})

(defn unsupported-warning
  "A sentence for Settings when model (a device name) is a player known not
   to work on the CDJ network, else nil. Shown, never branched on."
  [model]
  (when (contains? unsupported-models model)
    (str "The " model " isn't supported on the CDJ network: its deck may show wrong or no data.")))
