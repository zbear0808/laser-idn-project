(ns laser-show.output-watch
  "Watch what one projector sends, from the REPL (the app-repl skill's
   \"Watch what a projector is sent\"): a loopback fake DAC, bounded, only on an
   app start-test! mounted. It never scans or sends off loopback: every other
   projector is disabled meanwhile, and its writes add no undo step, leave the
   unsaved flag and rig file alone, and are put back after."
  (:require [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.app :as app]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.idn.stream :as stream]
            [laser-show.routing.rig :as rig]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]))

(def ^:private temporary-id
  :output-watch)

(def ^:private temporary-projector
  {:name "Output watch"
   :service-id 0
   :zone-groups []
   :exclude-from-all? false
   :tags #{}
   :scan-rate stream/DEFAULT_SCAN_RATE
   :output-config {:color-bit-depth 8 :xy-bit-depth 16}})

(defn- refusal
  [projector-id]
  (let [s (state/get-raw-state)
        projector (get-in s [:projectors projector-id])]
    (cond
      (not (app/running?))
      "No app is mounted. Call (laser-show.app/start-test!) first."

      (not (app/test-mode?))
      (str "This app wasn't mounted by start-test! (laser-show.app/test-mode? is false):"
           " watch! runs only on a test-mode app, in a REPL you started (the app-repl skill).")

      (or (get-in s [:backend :streaming :running?]) (seq (output-runtime/registry)))
      "The app is streaming. Stop it first: watch! streams only to its own loopback DAC."

      (and projector-id (nil? projector))
      (str "No projector " projector-id ". Leave out :projector-id to watch a temporary one.")

      (and projector (not (rig/idn? projector)))
      (str "watch! watches IDN output, and " projector-id " uses the " (:driver projector)
           " driver. Leave out :projector-id to watch a temporary IDN projector."))))

(defn- watched
  [projectors id port]
  (-> (update-vals projectors #(assoc % :enabled? false))
      (assoc id (-> (get projectors id temporary-projector)
                    (dissoc :driver :driver-config)
                    (assoc :host "127.0.0.1" :port port :enabled? true)))))

(defn- check-loopback-only!
  [projectors id port]
  (let [wanted (output-runtime/wanted projectors)]
    (when-not (and (= [id] (keys wanted))
                   (= "127.0.0.1" (get-in wanted [id :host]))
                   (= port (get-in wanted [id :port])))
      (throw (ex-info "watch!: something other than the loopback DAC would stream; not streaming"
                      {:wanted wanted})))))

(defn- status-of [id]
  (get-in (state/get-raw-state) (conj output-runtime/status-path :projectors id)))

(defn- stream-for!
  [id ms]
  (events/dispatch! {:event/type :idn/start-multi-streaming})
  (let [deadline (+ (System/nanoTime) (* (long ms) 1000000))]
    (loop [seen nil]
      (let [seen (or (status-of id) seen)
            now (System/nanoTime)]
        (if (< now deadline)
          (do (timing/park-until (min deadline (+ now 50000000)) (constantly true))
              (recur seen))
          seen)))))

(defn- stop-streaming!
  [id fake]
  (events/dispatch! {:event/type :idn/stop-multi-streaming})
  (dac/wait-for! #(not (contains? (output-runtime/registry) id)) 3000)
  (dac/wait-for! #(seq (dac/closed-senders fake)) 1000))

(defn- round1 [x]
  (/ (Math/round (* 10.0 (double x))) 10.0))

(defn- frame-stats
  [msgs]
  (let [frames (filterv :frame? msgs)
        points (mapv (comp count :samples) frames)
        secs (when (< 1 (count frames))
               (/ (- (long (:ns (peek frames))) (long (:ns (first frames)))) 1e9))]
    {:frames (count frames)
     :points (when (seq points) {:min (apply min points) :max (apply max points) :last (peek points)})
     :fps (when (and secs (pos? secs)) (round1 (/ (dec (count frames)) secs)))}))

(defn- summary
  [fake]
  (let [kept @(:received fake)
        dropped (- (long @(:arrived fake)) (count kept))
        msgs (vec (wire/decode-all kept))
        start (if (pos? dropped)
                (or (first (keep-indexed (fn [i m] (when (:has-config? m) i)) msgs)) (count msgs))
                0)
        kept (subvec kept start)]
    (merge (frame-stats (subvec msgs start))
           {:violations (wire/check kept :commands fake-dac/app-commands)
            :close-arrived? (boolean (seq (dac/closed-senders fake)))
            :dropped dropped})))

(defn watch!
  "Stream one projector (opts :projector-id, default a temporary one playing All)
   to a loopback fake DAC for :ms (2000), keeping the last :keep datagrams (600),
   and return what arrived; throws on any app but a start-test! one."
  ([] (watch! {}))
  ([{:keys [ms projector-id] keep-n :keep :or {ms 2000 keep-n 600}}]
   {:pre [(pos? ms) (int? keep-n) (<= 2 keep-n)]}
   (when-let [why (refusal projector-id)]
     (throw (ex-info why {:projector-id projector-id :test-mode? (app/test-mode?)})))
   (let [id (or projector-id temporary-id)
         fake (fake-dac/start! {:keep keep-n})]
     (try
       (let [before (:projectors (state/get-raw-state))
             projectors (watched before id (:port fake))
             _ (check-loopback-only! projectors id (:port fake))
             status (try
                      (events/write-state! assoc :projectors projectors)
                      (let [clock-started? (when-not (show-clock/running?)
                                             (show-clock/start!)
                                             true)]
                        (try
                          (stream-for! id ms)
                          (finally
                            (try
                              (stop-streaming! id fake)
                              (finally
                                (when clock-started?
                                  (show-clock/stop!)))))))
                      (finally
                        (events/write-state! assoc :projectors before)))]
         (merge {:projector-id id :ms ms}
                (summary fake)
                {:status status}))
       (finally
         (dac/stop! fake))))))
