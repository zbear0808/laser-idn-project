(ns laser-show.input.djlink
  "Owns the CDJ network (Pro DJ Link) connection through beat-link; app
   state holds only plain status and decks ([:backend :djlink]), sent as
   events at most 4 times a second. One worker thread (djlink) runs :start
   and :stop; beat-link's listeners write only !positions and a runtime
   snapshot. Every beat-link call goes through the seam tests stub."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.common.worker :as worker]
            [laser-show.djlink.decks :as decks])
  (:import [java.net BindException NetworkInterface]
           [java.util.concurrent Executors ScheduledExecutorService ScheduledFuture TimeUnit]
           [org.deepsymmetry.beatlink Beat BeatFinder BeatListener CdjStatus DeviceAnnouncement
            DeviceAnnouncementListener DeviceFinder DeviceUpdateListener LifecycleListener
            MixerStatus PrecisePosition PrecisePositionListener Util VirtualCdj]
           [org.deepsymmetry.beatlink.data BeatGridFinder CrateDigger DataReference MetadataFinder SearchableItem
            SignatureFinder SignatureListener SignatureUpdate TimeFinder TrackMetadata TrackMetadataListener
            TrackMetadataUpdate TrackPositionListener TrackPositionUpdate WaveformFinder]))

(def ^:private unknown-bpm 0xffff) ; Pro DJ Link CDJ Status Packets: BPM is ffff when no track or tempo is known

(def device-wait-ms
  "How long :start waits for a device on the network before it gives up."
  5000)

(def coalesce-ms
  "How often the worker sends what changed: at most 4 times a second."
  250)

(def players
  "The player numbers whose positions are followed."
  (range 1 7))

(def port-in-use
  "Another DJ app (rekordbox?) is using the CDJ network port on this computer.")

(def no-devices
  "No CDJs found. Use a wired connection on the players' switch.")

(def could-not-join
  "Couldn't join the CDJ network as a player. Check that only one network interface reaches the players.")

(def lost-network
  "Lost the CDJ network. Check the cable, then turn the CDJ network off and on again.")

(def simulation-running
  "Simulated decks are running. Stop them before connecting to the CDJ network.")

(defn error-sentence
  "What went wrong starting beat-link, as a sentence for Settings: a
   BindException anywhere in t's causes is another program holding the
   network's ports (rekordbox, or Beat Link Trigger)."
  [^Throwable t]
  (if (some #(instance? BindException %) (take-while some? (iterate #(.getCause ^Throwable %) t)))
    port-in-use
    (str "Couldn't connect to the CDJ network: " (u/error-text t) ".")))

(defn interfaces-warning
  "A warning when more than one network interface sees the players
   (VirtualCdj.getMatchingInterfaces), else nil."
  [interface-names]
  (when (> (count interface-names) 1)
    (str "More than one network interface sees the CDJs (" (str/join ", " interface-names)
         "). Use only one: with several, positions and tracks can be unreliable.")))

(defonce ^{:private true}
  !positions
  (atom {}))

(defonce ^{:private true}
  !snapshot
  (atom decks/empty-snapshot))

(defonce ^{:private true}
  !sent
  (atom nil))

(defonce ^{:private true}
  !runtime
  (atom worker/idle))

(defonce ^{:private true}
  !active
  (atom nil))

(defonce ^{:private true}
  !wanted
  (atom nil))

(defonce ^{:private true}
  !simulated
  (atom false))

(defonce ^:private lock (Object.))

(defn positions
  "{player {:ms :at-ns :pitch :playing? :reverse? :precise?}}: every
   player's latest position entry (decks/position-at reads one). For the
   show clock; never app state."
  []
  @!positions)

(defn put-position!
  "Set player's position entry: for the simulated decks and tests (the
   real ones come from the TrackPositionListener)."
  [player entry]
  (swap! !positions assoc player entry)
  nil)

(defn remove-position!
  "Forget player's position entry."
  [player]
  (swap! !positions dissoc player)
  nil)

(defn reset-positions!
  "Forget every position entry (tests, and the simulated decks' stop)."
  []
  (reset! !positions {})
  nil)

(defn active?
  "Does beat-link run for a connection now?"
  []
  (some? @!active))

(defn set-simulated!
  "The simulated decks start (true) or stop (false) feeding
   [:backend :djlink]: while they do, a :start is refused. Throws when
   they would start while beat-link runs."
  [on?]
  (locking lock
    (when (and on? (or (active?) (some? @!wanted)))
      (throw (ex-info "The CDJ network is connected: turn it off before simulating decks" {})))
    (reset! !simulated (boolean on?))
    nil))

(defn start-device-finder!
  "Start beat-link's DeviceFinder (binds UDP 50000: a BindException when
   rekordbox runs here)."
  []
  (.start (DeviceFinder/getInstance)))

(defn device-count
  "How many devices DeviceFinder sees now."
  []
  (count (.getCurrentDevices (DeviceFinder/getInstance))))

(defn start-virtual-cdj!
  "Start the VirtualCdj on a player number from 5 up (not 1-4, which real
   players use): the number it took, or nil when it couldn't start."
  []
  (let [vcdj (VirtualCdj/getInstance)]
    (.setUseStandardPlayerNumber vcdj false)
    (when (.start vcdj)
      (long (.getDeviceNumber vcdj)))))

(defn matching-interfaces
  "The names of the network interfaces on which the players were seen."
  []
  (mapv #(.getDisplayName ^NetworkInterface %) (.getMatchingInterfaces (VirtualCdj/getInstance))))

(defn start-finders!
  "Start the finders after the VirtualCdj, in Beat Link Trigger's order.
   MetadataFinder starts passive, then asks the players' dbservers too unless
   one takes only three clients."
  []
  (.start (BeatFinder/getInstance))
  (doto (MetadataFinder/getInstance) (.setPassive true) (.start))
  (.start (CrateDigger/getInstance))
  (.start (BeatGridFinder/getInstance))
  (doto (WaveformFinder/getInstance) (.setFindDetails true) (.start))
  (.start (SignatureFinder/getInstance))
  (.start (TimeFinder/getInstance))
  (when-not (.isAnyDeviceLimitedToThreeDatabaseClients (DeviceFinder/getInstance))
    (.setPassive (MetadataFinder/getInstance) false)))

(defn stop-finders!
  "Stop everything start-device-finder!, start-virtual-cdj! and
   start-finders! started, in reverse, each in its own try (stopping one
   that doesn't run does nothing)."
  []
  (doseq [[what stop!] [["TimeFinder" #(.stop (TimeFinder/getInstance))]
                        ["SignatureFinder" #(.stop (SignatureFinder/getInstance))]
                        ["WaveformFinder" #(.stop (WaveformFinder/getInstance))]
                        ["BeatGridFinder" #(.stop (BeatGridFinder/getInstance))]
                        ["CrateDigger" #(.stop (CrateDigger/getInstance))]
                        ["MetadataFinder" #(.stop (MetadataFinder/getInstance))]
                        ["BeatFinder" #(.stop (BeatFinder/getInstance))]
                        ["VirtualCdj" #(.stop (VirtualCdj/getInstance))]
                        ["DeviceFinder" #(.stop (DeviceFinder/getInstance))]]]
    (try
      (stop!)
      (catch Throwable t
        (log/warn t "CDJ network: stopping" what "failed")))))

(defn add-listeners!
  "Register listeners (make-listeners') with beat-link."
  [{:keys [device status beat precise metadata signature lifecycle positions]}]
  (.addDeviceAnnouncementListener (DeviceFinder/getInstance) device)
  (.addUpdateListener (VirtualCdj/getInstance) status)
  (.addLifecycleListener (VirtualCdj/getInstance) lifecycle)
  (.addBeatListener (BeatFinder/getInstance) beat)
  (.addPrecisePositionListener (BeatFinder/getInstance) precise)
  (.addTrackMetadataListener (MetadataFinder/getInstance) metadata)
  (.addSignatureListener (SignatureFinder/getInstance) signature)
  (doseq [[player listener] positions]
    (.addTrackPositionListener (TimeFinder/getInstance) (int player) listener)))

(defn remove-listeners!
  "Remove listeners (make-listeners') from beat-link."
  [{:keys [device status beat precise metadata signature lifecycle positions]}]
  (.removeLifecycleListener (VirtualCdj/getInstance) lifecycle)
  (.removeDeviceAnnouncementListener (DeviceFinder/getInstance) device)
  (.removeUpdateListener (VirtualCdj/getInstance) status)
  (.removeBeatListener (BeatFinder/getInstance) beat)
  (.removePrecisePositionListener (BeatFinder/getInstance) precise)
  (.removeTrackMetadataListener (MetadataFinder/getInstance) metadata)
  (.removeSignatureListener (SignatureFinder/getInstance) signature)
  (doseq [listener (vals positions)]
    (.removeTrackPositionListener (TimeFinder/getInstance) listener)))

(defn- now-ms [] (System/currentTimeMillis))

(defn- status->map
  [^CdjStatus s]
  {:player (.getDeviceNumber s)
   :model (.getDeviceName s)
   :loaded? (.isTrackLoaded s)
   :source [(.getTrackSourcePlayer s) (str (.getTrackSourceSlot s)) (.getRekordboxId s)]
   :bpm (when (not= unknown-bpm (.getBpm s)) (/ (.getBpm s) 100.0))
   :pitch (Util/pitchToMultiplier (.getPitch s))
   :playing? (.isPlaying s)
   :on-air? (.isOnAir s)
   :master? (.isTempoMaster s)})

(defn- label [^SearchableItem item]
  (some-> item .-label))

(defn- metadata->map
  [^TrackMetadata md]
  {:title (.getTitle md)
   :artist (label (.getArtist md))
   :duration-ms (* 1000 (.getDuration md))
   :source (let [^DataReference r (.-trackReference md)]
             [(.-player r) (str (.-slot r)) (.-rekordboxId r)])})

(defn- position->map
  [^TrackPositionUpdate u]
  {:ms (.-milliseconds u)
   :at-ns (.-timestamp u)
   :pitch (.-pitch u)
   :playing? (.-playing u)
   :reverse? (.-reverse u)
   :precise? (.-precise u)})

(defn- heard-status!
  [status]
  (swap! !snapshot decks/step-status status (now-ms)))

(defn- heard-flag!
  [player k step]
  (when-not (get-in @!snapshot [:players player k])
    (swap! !snapshot step player)))

(defn- heard-mixer! []
  (when-not (:mixer? @!snapshot)
    (swap! !snapshot decks/step-mixer)))

(defn- heard-metadata! [player metadata]
  (swap! !snapshot decks/step-metadata player metadata))

(defn- heard-signature! [player signature]
  (swap! !snapshot decks/step-signature player signature))

(defn- heard-device! [device]
  (swap! !snapshot decks/step-device-found device))

(defn- lost-device! [number]
  (swap! !snapshot decks/step-device-lost number)
  (remove-position! number))

(declare submit!)

(defn- make-listeners
  [session dispatch]
  {:device (reify DeviceAnnouncementListener
             (deviceFound [_ a]
               (heard-device! {:number (.getDeviceNumber ^DeviceAnnouncement a) :name (.getDeviceName ^DeviceAnnouncement a)}))
             (deviceLost [_ a]
               (lost-device! (.getDeviceNumber ^DeviceAnnouncement a))))
   :status (reify DeviceUpdateListener
             (received [_ u]
               (cond
                 (instance? CdjStatus u) (heard-status! (status->map u))
                 (instance? MixerStatus u) (heard-mixer!))))
   :beat (reify BeatListener
           (newBeat [_ b]
             (heard-flag! (.getDeviceNumber ^Beat b) :beats? decks/step-beat)))
   :precise (reify PrecisePositionListener
              (positionReported [_ p]
                (heard-flag! (.getDeviceNumber ^PrecisePosition p) :precise? decks/step-precise)))
   :metadata (reify TrackMetadataListener
               (metadataChanged [_ u]
                 (let [^TrackMetadataUpdate u u]
                   (heard-metadata! (.-player u) (some-> (.-metadata u) metadata->map)))))
   :signature (reify SignatureListener
                (signatureChanged [_ u]
                  (let [^SignatureUpdate u u]
                    (heard-signature! (.-player u) (.-signature u)))))
   :lifecycle (reify LifecycleListener
                (started [_ _])
                (stopped [_ _]
                  (log/warn "CDJ network: the VirtualCdj stopped by itself")
                  (submit! {:op :lost :session session} dispatch)))
   :positions (into {}
                    (map (fn [player]
                           [player (reify TrackPositionListener
                                     (movementChanged [_ u]
                                       (if u
                                         (put-position! player (position->map u))
                                         (remove-position! player))))]))
                    players)})

(defn changes
  "[events now]: the events to send given what was sent last and the
   snapshot and positions now (:djlink/status when the devices changed,
   :djlink/decks when decks or mixer did), and what to remember as sent."
  [sent snapshot positions]
  (let [now {:decks (decks/decks snapshot positions)
             :mixer? (boolean (:mixer? snapshot))
             :devices (decks/devices snapshot)}]
    [(cond-> []
       (not= (:devices sent) (:devices now))
       (conj {:event/type :djlink/status :devices (:devices now)})

       (or (not= (:decks sent) (:decks now)) (not= (:mixer? sent) (:mixer? now)))
       (conj {:event/type :djlink/decks :decks (:decks now) :mixer? (:mixer? now)}))
     now]))

(defn- tick!
  [session]
  (try
    (let [{:keys [dispatch] :as active} @!active]
      (when (= session (:session active))
        (let [[events now] (changes @!sent @!snapshot @!positions)]
          (reset! !sent now)
          (doseq [e events]
            (dispatch (assoc e :session session))))))
    (catch Throwable t
      (log/error t "CDJ network: sending the decks failed"))))

(defn- wanted?
  [session generation]
  (and (worker/current? !runtime generation) (= session @!wanted)))

(defn- status-event
  [session m]
  (merge {:event/type :djlink/status :session session} m))

(defn- forget-heard! []
  (reset! !snapshot decks/empty-snapshot)
  (reset! !positions {})
  (reset! !sent nil))

(defn- await-devices!
  [session generation]
  (let [deadline (+ (System/nanoTime) (timing/ms->nanos device-wait-ms))]
    (loop []
      (cond
        (not (wanted? session generation)) :cancelled
        (pos? (device-count)) :found
        (>= (System/nanoTime) deadline) :none
        :else (do (Thread/sleep 100) (recur))))))

(defn- go-online!
  [session listeners generation]
  (try
    (add-listeners! listeners)
    (start-device-finder!)
    (case (await-devices! session generation)
      :cancelled {:cancelled? true}
      :none {:error no-devices}
      :found (if-let [n (start-virtual-cdj!)]
               (do (start-finders!)
                   {:player-number n :warning (interfaces-warning (matching-interfaces))})
               {:error could-not-join}))
    (catch InterruptedException _
      (.interrupt (Thread/currentThread))
      {:cancelled? true})
    (catch Throwable t
      (let [sentence (error-sentence t)]
        (if (= port-in-use sentence)
          (log/warn "CDJ network: could not start:" (ex-message t))
          (log/warn t "CDJ network: could not start"))
        {:error sentence}))))

(defn- shut-down!
  [{:keys [^ScheduledFuture coalescer listeners]}]
  (some-> coalescer (.cancel false))
  (try (remove-listeners! listeners)
       (catch Throwable t (log/warn t "CDJ network: removing the listeners failed")))
  (stop-finders!)
  (forget-heard!)
  (log/info "CDJ network: stopped"))

(defn- take-active!
  []
  (first (reset-vals! !active nil)))

(defn- start-session!
  [{:keys [session]} dispatch generation executor]
  (some-> (take-active!) shut-down!)
  (forget-heard!)
  (let [listeners (make-listeners session dispatch)
        {:keys [player-number warning error]} (go-online! session listeners generation)
        active (when player-number
                 (locking lock
                   (when (wanted? session generation)
                     (reset! !active {:session session :dispatch dispatch :listeners listeners}))))]
    (if active
      (let [coalescer (.scheduleWithFixedDelay ^ScheduledExecutorService executor
                                               ^Runnable (bound-fn* #(tick! session))
                                               (long coalesce-ms) (long coalesce-ms) TimeUnit/MILLISECONDS)]
        (swap! !active #(if (= session (:session %)) (assoc % :coalescer coalescer) %))
        (log/info (cond-> (str "CDJ network: online as player " player-number) warning (str " - " warning)))
        (dispatch (status-event session {:connection :online :error nil :warning warning :player-number player-number})))
      (do
        (locking lock
          (when (= session @!wanted) (reset! !wanted nil)))
        (shut-down! {:listeners listeners})
        (when error
          (dispatch (status-event session {:connection :error :error error})))))))

(defn- perform
  [{:keys [op session] :as request} dispatch generation executor]
  (case op
    :start (start-session! request dispatch generation executor)
    :stop (do (some-> (take-active!) shut-down!)
              (dispatch (status-event session {:connection :offline :error nil})))
    :lost (when-let [active (locking lock
                              (when (= session (:session @!active))
                                (when (= session @!wanted) (reset! !wanted nil))
                                (take-active!)))]
            (shut-down! active)
            (dispatch (status-event session {:connection :error :error lost-network})))))

(defn- run-request!
  [request dispatch generation executor]
  (when (worker/current? !runtime generation)
    (try
      (perform request dispatch generation executor)
      (catch Throwable t
        (log/error t "CDJ network request failed:" (:op request))))))

(defn submit!
  "Queue request {:op :start|:stop :session s} for the djlink thread;
   dispatch gets its :djlink/status. A :start while the simulated decks run
   is refused. False (logged) after release!, until open!."
  [{:keys [op session] :as request} dispatch]
  (locking lock
    (cond
      (worker/closed? !runtime)
      (do (log/warn "CDJ network is released (the app stopped); dropping" op)
          false)

      (and (= :start op) @!simulated)
      (do (dispatch (status-event session {:connection :error :error simulation-running}))
          false)

      :else
      (do
        (case op
          :start (reset! !wanted session)
          :stop (reset! !wanted nil)
          nil)
        (worker/execute! !runtime
                         #(Executors/newSingleThreadScheduledExecutor (worker/daemon-factory "djlink"))
                         (fn [generation executor] (run-request! request dispatch generation executor)))))))

(defn open!
  "Take requests again after release! (app/start!, start-test!): the worker
   starts with the next one."
  []
  (locking lock
    (worker/open! !runtime)))

(defn release!
  "Stop beat-link, once, on this thread: queued requests drop, the running
   one gets timeout-ms (a start it makes then undoes itself), later ones
   drop until open!. Sends nothing. Idempotent; nil."
  [timeout-ms]
  (let [{:keys [executor]}
        (locking lock
          (let [old (worker/close! !runtime)]
            (reset! !wanted nil)
            old))]
    (worker/stop! executor timeout-ms
                  #(log/warn "CDJ network: the running request did not finish within" timeout-ms "ms"))
    (some-> (take-active!) shut-down!)
    nil))
