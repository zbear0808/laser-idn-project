(ns laser-show.djlink.decks
  "The CDJ network's decks as plain data (rekordbox plan R4, RK-9, RK-14).
   Pure: the owner (laser-show.input.djlink) and the simulated decks
   (laser-show.input.djlink-sim) turn what beat-link reports into maps and
   fold them into a snapshot here; nothing in this namespace touches
   beat-link, app state or JavaFX.

   The snapshot, a runtime value the owner keeps:

     {:players {2 {:status {:player 2 :model \"CDJ-3000\" :loaded? true
                            :source [2 :usb 41] :playing? true :on-air? true
                            :master? false}
                   :metadata {:title \"Strobe\" :artist \"deadmau5\"
                              :duration-ms 637000 :bpm 128.0}
                   :signature \"a3f…\"
                   :started-at 1764000000000   ; wall ms it last began playing
                   :beats? true                ; beat packets seen
                   :precise? true}}            ; absolute position packets seen
      :devices {2 {:number 2 :name \"CDJ-3000\"}}
      :mixer? false}                           ; a mixer's status seen

   :source (player, slot, rekordbox id) only tells a new track from the
   last one: it is never part of a track's identity (RK-4).

   A deck (decks, deck-from-status) is what the app keeps per player at
   [:backend :djlink :decks n]:

     {:player 2 :model \"CDJ-3000\" :loaded? true
      :track {:title \"Strobe\" :artist \"deadmau5\" :duration-ms 637000
              :signature \"a3f…\"}             ; nil: no track, or not identified
      :bpm 128.0 :playing? true :on-air? true :master? false
      :started-at 1764000000000
      :caps {:precise? true :metadata? true :beats? true}}

   Capabilities come from what a deck actually sends, never from its model
   name (RK-14): the deck rule, the follow and Settings read :caps only."
  (:require [laser-show.common.util :as u]))


;; Capabilities

(defn caps
  "What a deck can give, from what it has sent: :precise? (absolute position
   packets, a CDJ-3000's, seen; or its latest position entry is precise),
   :metadata? (its loaded track was identified through MetadataFinder or
   CrateDigger) and :beats? (beat packets seen). status is the player's
   status map with the owner's :beats? and :precise? observations, metadata
   its metadata map or nil, position its !positions entry or nil."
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


;; Decks

(defn track-identity
  "The identity of a loaded track (RK-3), from its metadata map and
   signature: {:title :artist :duration-ms :signature}, without the keys it
   lacks; nil with no metadata."
  [metadata signature]
  (when (some? (:title metadata))
    (u/filter-vals {:title (:title metadata)
                    :artist (:artist metadata)
                    :duration-ms (:duration-ms metadata)
                    :signature signature}
                   some?)))

(defn deck-from-status
  "One deck as the app keeps it (see the ns doc), from a player's status
   map (with the owner's :started-at, :beats? and :precise?), its metadata
   map, its signature and its !positions entry (each nil when unknown). A
   deck with no track loaded has no :track, whatever metadata is left."
  [status metadata signature position]
  (let [loaded? (boolean (:loaded? status))
        caps (caps status metadata position)]
    {:player (:player status)
     :model (:model status)
     :loaded? loaded?
     :track (when (and loaded? (:metadata? caps)) (track-identity metadata signature))
     :bpm (when loaded? (:bpm metadata))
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


;; The snapshot: what the listeners heard, folded in

(def empty-snapshot
  "The snapshot before anything was heard."
  {:players {} :devices {} :mixer? false})

(defn step-status
  "snapshot with a player's status map (:player :model :loaded? :source
   :playing? :on-air? :master?) at now-ms. A deck that starts playing gets
   :started-at now-ms; a new track (another :source, or none) drops the
   metadata and signature of the one before."
  [snapshot {:keys [player] :as status} now-ms]
  (update-in snapshot [:players player]
             (fn [{old :status :as raw}]
               (let [new-track? (not= (:source old) (:source status))
                     started? (and (:playing? status) (:loaded? status)
                                   (or new-track? (not (:playing? old))))]
                 (cond-> (assoc raw :status status)
                   new-track? (dissoc :metadata :signature)
                   started? (assoc :started-at now-ms))))))

(defn step-metadata
  "snapshot with player's metadata map, or without it for nil (unloaded,
   or not found)."
  [snapshot player metadata]
  (if metadata
    (assoc-in snapshot [:players player :metadata] metadata)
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


;; The deck rule (RK-9, Q-1 A)

(defn- can-drive?
  "A playing deck with an identified track and a show for it."
  [{:keys [playing? show-id caps]}]
  (and playing? (some? show-id) (:metadata? caps)))

(defn driving
  "The player whose show plays, or nil (Q-1 A): the tempo master if it can
   drive (playing, an identified track, a show); else of the decks that can,
   the one on air that started playing last. Without a mixer on the network
   (mixer? false) no deck reports on air, so on-air is ignored. Ties go to
   the lower player number."
  [decks mixer?]
  (let [candidates (filter can-drive? (vals decks))]
    (if-let [master (first (filter :master? candidates))]
      (:player master)
      (some->> candidates
               (filter #(or (not mixer?) (:on-air? %)))
               seq
               ;; Latest start first, then the lower player
               (sort-by (juxt #(or (:started-at %) Long/MIN_VALUE) #(- (long (:player %))))
                        #(compare %2 %1))
               first
               :player))))


;; Position

(defn position-at
  "A deck's track position in ms at now-ns, from its !positions entry
   {:ms :at-ns :pitch :playing? :reverse?}: while playing, ms plus the time
   since :at-ns at :pitch (a multiplier, 1.0 at 0 %), backwards while
   reversing, never below 0; held at ms while paused. nil without an entry."
  [{:keys [ms at-ns pitch playing? reverse?]} now-ns]
  (when ms
    (if (and playing? at-ns)
      (let [moved (* (/ (- (double now-ns) (double at-ns)) 1e6) (double (or pitch 1.0)))]
        (max 0.0 (if reverse? (- (double ms) moved) (+ (double ms) moved))))
      (double ms))))


;; Players beat-link doesn't support

(def ^:private unsupported-models
  "Device names of players known not to work with beat-link 8.0.0
   (01-research.md §2)."
  #{"XDJ-RX" "XDJ-RX2"})

(defn unsupported-warning
  "A sentence for Settings when model (a device name) is a player known not
   to work on the CDJ network, else nil. Shown, never branched on (RK-14)."
  [model]
  (when (contains? unsupported-models model)
    (str "The " model " isn't supported on the CDJ network: its deck may show wrong or no data.")))
