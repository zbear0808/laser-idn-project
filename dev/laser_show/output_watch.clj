(ns laser-show.output-watch
  "Watch what one projector sends, from the REPL (the app-repl skill;
   plans/2026-12-01-agent-practices-review/10 §5.3).

   watch! points one projector, or a temporary one, at a loopback fake DAC
   that keeps only the last datagrams (idn.fake-dac, in test/, on the :dev
   classpath), streams for a set time through the app's own Stream and Stop
   events, and says what arrived.

   It is for a start-test! app in a REPL an agent started for itself. No
   flag in the app says a REPL is an agent's, so the caller says so with
   :agent-repl? true. watch! refuses an app that start! started (its input
   mapper is registered, or its gamepad poller runs), no app at all, and an
   app that is streaming already.

   It never scans, and never sends off loopback: while it watches, every
   other projector is disabled and the one it watches is an IDN projector
   at 127.0.0.1, checked against output-runtime/wanted before Stream. Its
   writes to app state (events/write-state!) add no undo step and leave the
   unsaved flag and the rig file alone; finally puts the projectors back as
   they were."
  (:require [laser-show.app :as app]
            [laser-show.backend.output-runtime :as output-runtime]
            [laser-show.common.timing :as timing]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.input-mapper :as input-mapper]
            [laser-show.idn.fake-dac :as dac]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.stream :as stream]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.router :as router]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]))

(def ^:private temporary-id
  "The id of the projector watch! adds when it is given none."
  :output-watch)

(def ^:private temporary-projector
  "An IDN projector as Add Projector makes one: it plays All."
  {:name "Output watch"
   :service-id 0
   :zone-groups []
   :exclude-from-all? false
   :tags #{}
   :scan-rate stream/DEFAULT_SCAN_RATE
   :output-config {:color-bit-depth 8 :xy-bit-depth 16}})


;; Where it may run

(defn- refusal
  "Why watch! won't run here, or nil."
  [agent-repl? projector-id]
  (let [s (state/get-raw-state)
        projector (get-in s [:projectors projector-id])]
    (cond
      (not (true? agent-repl?))
      (str "watch! runs only in a REPL an agent started for itself, on a start-test! app"
           " (the app-repl skill). Pass :agent-repl? true to say this is one.")

      (nil? @@#'app/*app)
      "No app is mounted. Call (laser-show.app/start-test!) first."

      (or (some #{::input-mapper/generalized-mapper} (:global-handlers (router/list-handlers)))
          (gamepad/running?))
      (str "This app was started with start!, which runs the hardware inputs, not start-test!."
           " watch! runs only in a test-mode app.")

      (or (get-in s [:backend :streaming :running?]) (seq (output-runtime/registry)))
      "The app is streaming. Stop it first: watch! streams only to its own loopback DAC."

      (and projector-id (nil? projector))
      (str "No projector " projector-id ". Leave out :projector-id to watch a temporary one.")

      (and projector (not= :idn (:driver projector :idn)))
      (str "watch! watches IDN output, and " projector-id " uses the " (:driver projector)
           " driver. Leave out :projector-id to watch a temporary IDN projector."))))

(defn- watched
  "projectors while watch! runs: the one at id an IDN projector at
   127.0.0.1:port, enabled; every other one disabled."
  [projectors id port]
  (-> (update-vals projectors #(assoc % :enabled? false))
      (assoc id (-> (get projectors id temporary-projector)
                    (dissoc :driver :driver-config)
                    (assoc :host "127.0.0.1" :port port :enabled? true)))))

(defn- check-loopback-only!
  "Throw unless the only projector the output runtime would stream from
   projectors is id, at 127.0.0.1:port."
  [projectors id port]
  (let [wanted (output-runtime/wanted projectors)]
    (when-not (and (= [id] (keys wanted))
                   (= "127.0.0.1" (get-in wanted [id :host]))
                   (= port (get-in wanted [id :port])))
      (throw (ex-info "watch!: something other than the loopback DAC would stream; not streaming"
                      {:wanted wanted})))))


;; Streaming

(defn- status-of [id]
  (get-in (state/get-raw-state) (conj output-runtime/status-path :projectors id)))

(defn- stream-for!
  "Turn streaming on, wait ms, and return id's last status seen meanwhile
   (read every 50 ms; the runtime publishes it at most every 250 ms)."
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

(defn- close-pair?
  "Are the last two of datagrams (fake-dac's :received) the channel close
   and the RT close that end a stream?"
  [datagrams]
  (let [[close rt-close] (dac/decode-all (take-last 2 datagrams))]
    (boolean (and (= hello/CMD_RT_CHANNEL_MESSAGE (:cmd close))
                  (= stream/CHUNK_TYPE_VOID (:chunk-type close))
                  (:close? close)
                  (= hello/CMD_RT_CLOSE (:cmd rt-close))))))

(defn- stop-streaming!
  "Turn streaming off, then wait (at most 3 s) for id's engine to leave the
   registry and (at most 1 s more) for its close pair to reach fake."
  [id fake]
  (events/dispatch! {:event/type :idn/stop-multi-streaming})
  (dac/wait-for! #(not (contains? (output-runtime/registry) id)) 3000)
  (dac/wait-for! #(close-pair? @(:received fake)) 1000))


;; What arrived

(defn- round1 [x]
  (/ (Math/round (* 10.0 (double x))) 10.0))

(defn- summary
  "What fake received, for watch!'s result. With datagrams dropped by the
   :keep cap, what was kept counts from its first message with a
   configuration, so the check doesn't fault the cut."
  [fake]
  (let [kept @(:received fake)
        dropped (- (long @(:arrived fake)) (count kept))
        msgs (vec (dac/decode-all kept))
        start (if (pos? dropped)
                (or (first (keep-indexed (fn [i m] (when (:has-config? m) i)) msgs)) (count msgs))
                0)
        kept (subvec kept start)
        msgs (subvec msgs start)
        frames (filterv #(= stream/CHUNK_TYPE_FRAME_SAMPLES (:chunk-type %)) msgs)
        points (mapv (comp count :samples) frames)
        secs (when (< 1 (count frames))
               (/ (- (long (:ns (peek frames))) (long (:ns (first frames)))) 1e9))]
    {:frames (count frames)
     :points (when (seq points) {:min (apply min points) :max (apply max points) :last (peek points)})
     :fps (when (and secs (pos? secs)) (round1 (/ (dec (count frames)) secs)))
     :violations (dac/check kept)
     :close-arrived? (close-pair? kept)
     :dropped dropped}))


;; Public API

(defn watch!
  "Stream one projector to a loopback fake DAC for ms milliseconds, and say
   what arrived. Only for a start-test! app in a REPL an agent started for
   itself (see the namespace doc); it throws, saying why, anywhere else.

   opts:
   - :agent-repl? - true says this REPL is one an agent started for itself
     (required: nothing in the app says so)
   - :ms - how long to stream (default 2000)
   - :projector-id - the IDN projector to watch; meanwhile its host and port
     point at the fake DAC. Default: a temporary projector that plays All
   - :keep - how many datagrams the fake DAC keeps, the last ones (default
     600: 10 s at 60 fps)

   It starts the show clock if it isn't running, and then stops it after
   (start-test! runs none). It turns streaming on
   (:idn/start-multi-streaming), waits ms, turns it off and waits for the
   close, then puts the projectors back. With nothing playing, frames are
   empty: trigger a cue first.

   Returns {:projector-id :ms
            :frames - frame messages that arrived
            :points - {:min :max :last} samples per frame, as sent (with the
                      dark first sample the engine adds to a lit frame)
            :fps - frames a second, by arrival time
            :violations - fake-dac/check on what arrived: [] when none
            :close-arrived? - the close pair came after Stop
            :status - the projector's last entry in [:backend :streaming
                      :status] while it streamed
            :dropped - datagrams the :keep cap dropped; the rest count from
                       the first that carries a configuration}"
  [{:keys [agent-repl? ms projector-id] keep-n :keep :or {ms 2000 keep-n 600}}]
  {:pre [(pos? ms) (int? keep-n) (<= 2 keep-n)]}
  (when-let [why (refusal agent-repl? projector-id)]
    (throw (ex-info why {:agent-repl? agent-repl? :projector-id projector-id})))
  (let [id (or projector-id temporary-id)
        fake (dac/start! {:keep keep-n})]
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
        (dac/stop! fake)))))
