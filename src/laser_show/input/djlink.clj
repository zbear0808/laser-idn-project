(ns laser-show.input.djlink
  "Owns the connection to the CDJ network (Pro DJ Link) through beat-link
   (rekordbox plan R4, RK-1, RK-12), as input.devices owns the MIDI inputs
   and the OSC server. App state never holds a beat-link object, only plain
   status and decks ([:backend :djlink]), which come back as events.

   - One worker thread (djlink) runs the requests submit! queues, one at a
     time: :start brings beat-link's finders up (DeviceFinder, a wait of up
     to device-wait-ms for a device, VirtualCdj on a player number from 5
     up, then BeatFinder, MetadataFinder, CrateDigger, BeatGridFinder,
     WaveformFinder with details, SignatureFinder and TimeFinder, in Beat
     Link Trigger's order) and :stop takes them down in reverse. The
     djlink handlers (events/handlers/djlink.clj) make them with the
     :djlink/start and :djlink/stop effects, each with the :session the
     handler made for that connection.
   - What goes wrong is a sentence for Settings (error-sentence): rekordbox
     on this computer (a BindException on port 50000), no CDJs within
     device-wait-ms, VirtualCdj not joining. More than one network
     interface seeing the players is a warning.
   - beat-link's listeners run on its network threads or the AWT event
     thread. They never touch app state or JavaFX: the TrackPositionListener
     of each player 1-6 writes !positions (positions, read by the show clock
     in R5) and nothing else; the device, status, beat, metadata and
     signature listeners fold what they hear into a runtime snapshot
     (laser-show.djlink.decks). Every coalesce-ms the worker sends
     :djlink/decks and :djlink/status {:devices} from it, only when they
     changed: at most 4 times a second.
   - Every event carries the :session of the :start it answers, through the
     dispatch fn of the effect that asked, so a stopped app's is dropped and
     the handlers ignore a connection they turned off.
   - release! (app/stop!) stops everything, once, and drops requests until
     open! (app/start!, start-test!). Before the first release! the worker
     starts with the first request, so tests without an app can use it.
   - While the simulated decks run (laser-show.input.djlink-sim,
     set-simulated!) a :start is refused: only one of them feeds
     [:backend :djlink].

   Every beat-link class is touched in this namespace only, and every call
   into beat-link goes through the seam below (start-device-finder! …
   stop-finders!), which tests stub with with-redefs."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.djlink.decks :as decks])
  (:import [java.net BindException NetworkInterface]
           [java.util.concurrent Executors ScheduledExecutorService ScheduledFuture ThreadFactory TimeUnit]
           [org.deepsymmetry.beatlink Beat BeatFinder BeatListener CdjStatus DeviceAnnouncement
            DeviceAnnouncementListener DeviceFinder DeviceUpdate DeviceUpdateListener LifecycleListener
            MixerStatus PrecisePosition PrecisePositionListener VirtualCdj]
           [org.deepsymmetry.beatlink.data BeatGridFinder CrateDigger MetadataFinder SearchableItem
            SignatureFinder SignatureListener SignatureUpdate TimeFinder TrackMetadata TrackMetadataListener
            TrackMetadataUpdate TrackPositionListener TrackPositionUpdate WaveformFinder]))


(def device-wait-ms
  "How long :start waits for a device on the network before it gives up."
  5000)

(def coalesce-ms
  "How often the worker sends what changed: at most 4 times a second (RK-12)."
  250)

(def players
  "The player numbers whose positions are followed."
  (range 1 7))


;; Sentences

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
    (str "Couldn't connect to the CDJ network: " (or (ex-message t) (.getName (class t))) ".")))

(defn interfaces-warning
  "A warning when more than one network interface sees the players
   (VirtualCdj.getMatchingInterfaces), else nil."
  [interface-names]
  (when (> (count interface-names) 1)
    (str "More than one network interface sees the CDJs (" (str/join ", " interface-names)
         "). Use only one: with several, positions and tracks can be unreliable.")))


;; Runtime

(defonce ^{:private true
           :doc "{player {:ms :at-ns :pitch :playing? :reverse? :precise?}}: each
   player's latest track position, as beat-link's TrackPositionListener
   last reported it (or the simulated decks). :at-ns is System/nanoTime."}
  !positions
  (atom {}))

(defonce ^{:private true
           :doc "What the listeners heard (laser-show.djlink.decks's snapshot)."}
  !snapshot
  (atom decks/empty-snapshot))

(defonce ^{:private true
           :doc "What the coalescer sent last: {:decks :mixer? :devices}, or nil."}
  !sent
  (atom nil))

(defonce ^{:private true
           :doc "{:state :idle|:open|:closed :generation n :executor}: n counts the
   release!s, so a request made before one can't keep what it starts."}
  !runtime
  (atom {:state :idle :generation 0}))

(defonce ^{:private true
           :doc "The connection while beat-link runs: {:session :dispatch :listeners
   :coalescer}, or nil."}
  !active
  (atom nil))

(defonce ^{:private true
           :doc "The session the latest request wants online, or nil after a
   :stop: a :start still waiting for devices gives up when it changes."}
  !wanted
  (atom nil))

(defonce ^{:private true
           :doc "True while the simulated decks feed [:backend :djlink]."}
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

(defn simulated?
  "Do the simulated decks feed [:backend :djlink] now?"
  []
  @!simulated)


;; The beat-link seam: every call into beat-link. Tests stub these.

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
   MetadataFinder starts passive (metadata from CrateDigger's copy of the
   stick's export.pdb), then asks the players' dbservers too unless one of
   them takes only three clients, as Beat Link Trigger does."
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


;; What the listeners hear, as plain data

(defn- now-ms [] (System/currentTimeMillis))

(defn- status->map
  "A CdjStatus as decks/step-status takes it."
  [^CdjStatus s]
  {:player (.getDeviceNumber s)
   :model (.getDeviceName s)
   :loaded? (.isTrackLoaded s)
   :source [(.getTrackSourcePlayer s) (str (.getTrackSourceSlot s)) (.getRekordboxId s)]
   :playing? (.isPlaying s)
   :on-air? (.isOnAir s)
   :master? (.isTempoMaster s)})

(defn- label [^SearchableItem item]
  (some-> item .-label))

(defn- metadata->map
  "TrackMetadata as decks/step-metadata takes it. Its duration is whole
   seconds, its tempo BPM × 100."
  [^TrackMetadata md]
  (cond-> {:title (.getTitle md)
           :artist (label (.getArtist md))
           :duration-ms (* 1000 (.getDuration md))}
    (pos? (.getTempo md)) (assoc :bpm (/ (.getTempo md) 100.0))))

(defn- position->map
  "A TrackPositionUpdate as an !positions entry."
  [^TrackPositionUpdate u]
  {:ms (.-milliseconds u)
   :at-ns (.-timestamp u)
   :pitch (.-pitch u)
   :playing? (.-playing u)
   :reverse? (.-reverse u)
   :precise? (.-precise u)})

(defn- heard-status!
  "A player's status (decks/step-status's map), now."
  [status]
  (swap! !snapshot decks/step-status status (now-ms)))

(defn- heard-flag!
  "player sends beats (step decks/step-beat) or precise positions: noted
   once, as they come many times a second."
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
  "The beat-link listeners for session's connection. Each only folds what
   it hears into the snapshot or !positions; the VirtualCdj stopping by
   itself (the network went away) queues a :lost for the worker."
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


;; The coalescer

(defn changes
  "[events now]: the events to send, given what was sent last (sent,
   {:decks :mixer? :devices} or nil) and the snapshot and positions now:
   :djlink/status {:devices} when the devices changed, :djlink/decks
   {:decks :mixer?} when the decks or the mixer did; now is what to
   remember as sent. A position moving changes no deck."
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
  "Send what changed since the last tick, while session's connection runs."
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


;; Requests (worker thread)

(defn- current?
  "Is the runtime open, with no release! since a request of generation was
   made?"
  [generation]
  (let [{:keys [state] g :generation} @!runtime]
    (and (not= :closed state) (= generation g))))

(defn- wanted?
  [session generation]
  (and (current? generation) (= session @!wanted)))

(defn- status-event
  [session m]
  (merge {:event/type :djlink/status :session session} m))

(defn- forget-heard! []
  (reset! !snapshot decks/empty-snapshot)
  (reset! !positions {})
  (reset! !sent nil))

(defn- await-devices!
  "Wait until DeviceFinder sees a device: :found, :none after
   device-wait-ms, or :cancelled when session isn't wanted any more."
  [session generation]
  (let [deadline (+ (System/nanoTime) (* device-wait-ms 1000000))]
    (loop []
      (cond
        (not (wanted? session generation)) :cancelled
        (pos? (device-count)) :found
        (>= (System/nanoTime) deadline) :none
        :else (do (Thread/sleep 100) (recur))))))

(defn- go-online!
  "Start beat-link with listeners: {:player-number :warning}, {:error
   sentence} or {:cancelled? true}."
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
      {:cancelled? true})
    (catch Throwable t
      (let [sentence (error-sentence t)]
        (if (= port-in-use sentence)
          (log/warn "CDJ network: could not start:" (ex-message t))
          (log/warn t "CDJ network: could not start"))
        {:error sentence}))))

(defn- shut-down!
  "Take the connection active down: its coalescer, its listeners, the
   finders, and what was heard."
  [{:keys [^ScheduledFuture coalescer listeners]}]
  (some-> coalescer (.cancel false))
  (try (remove-listeners! listeners)
       (catch Throwable t (log/warn t "CDJ network: removing the listeners failed")))
  (stop-finders!)
  (forget-heard!)
  (log/info "CDJ network: stopped"))

(defn- take-active!
  "The connection, taken out (the caller shuts it down), or nil."
  []
  (first (reset-vals! !active nil)))

(defn- start-session!
  "The :start request: beat-link up for session, its status sent through
   dispatch. A start that release! or a :stop overtook undoes itself."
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
        ;; Failed, or overtaken by a :stop or release! (cancelled): undone
        (locking lock
          (when (= session @!wanted) (reset! !wanted nil)))
        (shut-down! {:listeners listeners})
        (when error
          (dispatch (status-event session {:connection :error :error error})))))))

(defn- perform
  "Do request on the worker thread."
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
  (when (current? generation)
    (try
      (perform request dispatch generation executor)
      (catch Throwable t
        (log/error t "CDJ network request failed:" (:op request))))))

(defn- daemon-factory [thread-name]
  (reify ThreadFactory
    (newThread [_ r]
      (doto (Thread. ^Runnable r ^String thread-name)
        (.setDaemon true)))))

(defn submit!
  "Queue request for the djlink thread: {:op :start|:stop :session s}.
   dispatch gets its :djlink/status (and, online, the coalescer's events).
   A :start while the simulated decks run is refused with a status. False
   (logged) after release!, until open!."
  [{:keys [op session] :as request} dispatch]
  (locking lock
    (cond
      (= :closed (:state @!runtime))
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
        (when (= :idle (:state @!runtime))
          (swap! !runtime assoc
                 :state :open
                 :executor (Executors/newSingleThreadScheduledExecutor (daemon-factory "djlink"))))
        (let [{:keys [generation ^ScheduledExecutorService executor]} @!runtime]
          (.execute executor ^Runnable (bound-fn* #(run-request! request dispatch generation executor)))
          true)))))


;; Open / release

(defn open!
  "Take requests again after release! (app/start!, start-test!): the worker
   starts with the next one."
  []
  (locking lock
    (when (= :closed (:state @!runtime))
      (swap! !runtime assoc :state :idle))))

(defn release!
  "Stop beat-link, once, on this thread, whatever app state says
   (app/stop!): the requests not yet run are dropped, the one running gets
   up to timeout-ms to finish (a start it makes then undoes itself), and
   later requests are dropped until open!. Sends nothing. Idempotent; nil."
  [timeout-ms]
  (let [{:keys [^ScheduledExecutorService executor]}
        (locking lock
          (let [old @!runtime]
            (reset! !runtime {:state :closed :generation (inc (:generation old))})
            (reset! !wanted nil)
            old))]
    (when executor
      (.shutdown executor)
      (when-not (.awaitTermination executor timeout-ms TimeUnit/MILLISECONDS)
        (log/warn "CDJ network: the running request did not finish within" timeout-ms "ms")
        (.shutdownNow executor)))
    (some-> (take-active!) shut-down!)
    nil))
