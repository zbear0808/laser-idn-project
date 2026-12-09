(ns laser-show.backend.streaming-engine
  "Streaming engine - streams one projector's frames through its output
   driver (plans/2026-11-19-output-drivers/01@639000ae §1). Each engine runs its own
   streaming thread, which decides when a frame goes out (the show clock's
   ticks or its own deadline, keepalive, a device-paced driver's :ready?),
   checks it (frame-rules/sanitize-frame), keeps the stats and blanks after
   an error. The driver only decides how the frame goes out: IDN is the
   built-in :idn driver (idn/driver.clj).

   The core calls into a driver only on the engine's streaming thread (:open
   included) and its output-close-<id> thread, never on the caller's, so a
   driver that blocks can't hold up the output lifecycle thread or Stop
   (01 §1.4 C-7). The one exception is :status, which output-runtime's
   status thread asks through poll-driver-status! and which only reads what
   the session already knows. Every call goes through driver/with-loader, so
   an add-on's namespaces are found on every thread.

   A driver's error may say more in its ex-data (01 §1.1): {:reopen? true}
   from :send-frame! or :ready? closes the session and opens a new one;
   {:busy? true :holder \"…\"} says another program has the device.

   Each engine keeps one observation for its rig card's thumbnail
   (thumbnail): the frame of its last driver call that returned normally,
   and when it returned. A return says only that the call returned, not what
   the device received or drew.

   A driver error is reported under [:engine id] (output-errors) for the
   run that made the call, and only while that run owns the engine
   (report-error!, report-ok!): what a stopped engine's call throws or
   returns late is never its replacement's status, and a new run starts
   with no error of the run before it."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.stream :as stream]
            [laser-show.idn.output-config :as output-config]
            [laser-show.animation.types :as t]
            [laser-show.output.driver :as driver]
            [laser-show.profiling.frame-profiler :as profiler])
  (:import [java.util.concurrent.atomic AtomicLong]
           [java.util.concurrent.locks LockSupport]))

(def ^:const DEFAULT_FPS 60)

(def ^:const READY_POLL_US
  "How often a device-paced driver's :ready? is asked again (01 §1.3)."
  500)

(def REOPEN_MS
  "How long the streaming thread waits before it tries a driver's :open
   again after it threw (01 §1.1)."
  1000)

(def CLOSE_MS
  "How long stopping an engine waits for its driver's :close!, which runs on
   its own thread (01 §1.1). One that takes longer is logged and left behind."
  500)

(def ^:private initial-stats
  {:frames-sent 0
   :packets-sent 0
   :fragments-sent 0
   :frames-skipped 0
   :last-send-ns nil
   :last-attempt-ns nil
   :opening-since-ns nil
   :frame-duration-us 0
   :interval-us 0.0
   :frame-time-us 0.0
   :send-fps 0.0
   :draw-fps 0.0
   :scan-limited? false
   :tick-to-send-us nil
   :fit nil})

(def ^:const KEEPALIVE_INTERVALS
  "A send comes at most this many frame intervals after the last attempt
   (max-gap-ns): 50 ms at 60 fps."
  3)

(def ^:const KEEPALIVE_SLACK_MS
  "A send comes at most this long after the next frame would have
   (max-gap-ns)."
  35)

(def ^:const MAX_GAP_MS
  "A send comes at most this long after the last attempt, at any frame rate:
   an engine runs at MIN_FPS or more, and its keepalive comes at most this
   long after the last attempt (max-gap-ns)."
  200)

(def ^:const MIN_FPS
  "The lowest frame rate an engine runs at, a frame every MAX_GAP_MS: a
   lower :fps counts as this."
  (quot 1000 MAX_GAP_MS))

(defn- max-gap-ns
  ^long [^long interval-ns]
  (min (* KEEPALIVE_INTERVALS interval-ns)
       (+ interval-ns (timing/ms->nanos KEEPALIVE_SLACK_MS))
       (timing/ms->nanos MAX_GAP_MS)))

(defn create-driver-engine
  "Create a streaming engine that sends through driver (a driver map, 01 §1).

   Parameters:
   - driver: the driver map, e.g. from driver/lookup
   - config: what the driver's :open gets (driver/projector-config)
   - frame-provider: Function that returns the current LaserFrame to send. A
     frame may carry {:tick :at-ns} metadata: the show clock's tick it shows
     and when that was published (see :frame-signal); and :fit, the fit
     guard's record, which the stats keep as it is
   - opts:
     - :id - Names the engine in output-errors and its threads (default the
       driver's id)
     - :fps - Target frames per second (default 60), at least MIN_FPS: one
       below it counts as MIN_FPS, so the engine's own pace never leaves more
       than MAX_GAP_MS between frames (max-gap-ns)
     - :scan-rate - Points per second the projector draws (default
       stream/DEFAULT_SCAN_RATE, clamped by stream/clamp-scan-rate). It
       sets each frame's duration, so the galvos never run faster than it
     - :frame-signal - The show clock's ticks to send on (show-time/frame-signal):
       {:tick :running? :await}. While (:running?) is true the engine sends each
       new tick's frame as soon as it is published, and the newest one again once
       max-gap-ns passes without a tick; otherwise, and without a signal, it
       paces itself at :fps

   Returns an engine map that can be started with start!. Its :session holds
   what the driver's :open returned while it runs."
  [driver config frame-provider & {:keys [id fps scan-rate frame-signal]
                                   :or {fps DEFAULT_FPS}}]
  (let [fps (max fps MIN_FPS)]
    {:id (or id (:id driver))
     :driver-id (:id driver)
     :driver driver
     :driver-config config
     :session (atom nil)
     :frame-provider frame-provider
     :frame-signal frame-signal
     :fps fps
     :frame-interval-us (stream/frame-duration-us fps)
     :scan-rate (or (stream/clamp-scan-rate scan-rate) stream/DEFAULT_SCAN_RATE)
     :running? (atom false)
     :thread (atom nil)
     :stats (atom initial-stats)
     :result-warned? (atom false)
     :busy? (atom false)
     :driver-status (atom nil)
     :status-warned? (atom false)
     :thumbnail (atom nil)}))

(defn create-engine
  "Create a streaming engine for an IDN DAC (the :idn driver).
   
   Parameters:
   - target-host: IP address of the laser DAC
   - frame-provider: Function that returns the current LaserFrame to send (see
     create-driver-engine)
   - opts: Optional map with:
     - :id - Names the engine in output-errors (default \"host:port/channel\")
     - :fps - Target frames per second (see create-driver-engine)
     - :port - Target UDP port (default 7255)
     - :channel-id - IDN channel ID for message header (default 0)
     - :service-id - IDN service ID for config header (default 0) - targets specific laser output
     - :output-config - OutputConfig for bit depth (default 16-bit color, 16-bit XY)
     - :scan-rate - Points per second the projector draws (see create-driver-engine)
     - :target-mtu - Target MTU for fragmentation (default 1400)
     - :fragmentation-enabled? - Enable application-layer fragmentation (default false).
       Off by default: frames up to the 0xFF00 message limit are sent in one message
       (Stream §6.2 prefers transport fragmentation), larger frames are truncated.
       Fragments follow Stream §2.1 and §6 (a sequel is its channel message header and
       the chunk's next samples); laser-show.idn.wire-property-test sends them through
       the fake DAC, which puts them back together.
     - :frame-signal - The show clock's ticks to send on (see create-driver-engine)
   
   NOTE: channel-id is for logical multiplexing (0-63), service-id targets physical outputs (0-255).
   For multi-head DACs, each output has a different service-id.
   
   Returns an engine map that can be started with start!"
  [target-host frame-provider & {:keys [id fps port channel-id service-id output-config
                                        scan-rate target-mtu fragmentation-enabled? frame-signal]
                                  :or {fps DEFAULT_FPS
                                       port stream/IDN_PORT
                                       channel-id idn-driver/DEFAULT_CHANNEL_ID
                                       service-id 0
                                       output-config output-config/default-config
                                       target-mtu idn-driver/DEFAULT_TARGET_MTU
                                       fragmentation-enabled? false}}]
  (create-driver-engine idn-driver/driver
                        {:host target-host
                         :port port
                         :channel-id channel-id
                         :service-id service-id
                         :output-config output-config
                         :target-mtu target-mtu
                         :fragmentation-enabled? fragmentation-enabled?}
                        frame-provider
                        :id (or id (str target-host ":" port "/" channel-id))
                        :fps fps
                        :scan-rate scan-rate
                        :frame-signal frame-signal))

(defonce ^:private ^AtomicLong owner-tokens (AtomicLong.))

(defn- next-token [] (.incrementAndGet owner-tokens))

(defn- claim-run!
  [engine]
  (let [run (next-token)
        slot (:thumbnail engine)]
    (locking slot
      (reset! slot {:run-token run :session-token nil :knowledge :unknown :last-ok nil})
      (output-errors/forget! [:engine (:id engine)]))
    run))

(defn- retire-run!
  [engine run]
  (let [slot (:thumbnail engine)]
    (locking slot
      (swap! slot #(when-not (= run (:run-token %)) %)))))

(defn- revoke-run!
  [engine]
  (let [slot (:thumbnail engine)]
    (locking slot
      (reset! slot nil))))

(defn- owns?
  [engine run]
  (= run (:run-token @(:thumbnail engine))))

(defn- open-observation!
  [engine run]
  (let [session (next-token)]
    (swap! (:thumbnail engine) #(if (= run (:run-token %))
                                   (assoc % :session-token session :knowledge :unknown :last-ok nil)
                                   %))
    [run session]))

(defn- record-outcome!
  [engine [run session] outcome]
  (try
    (swap! (:thumbnail engine)
           (fn [slot]
             (if (and slot (= run (:run-token slot)) (= session (:session-token slot)))
               (case outcome
                 :unknown (assoc slot :knowledge :unknown)
                 :retired (assoc slot :session-token nil :knowledge :unknown :last-ok nil)
                 (assoc slot :knowledge :returned :last-ok outcome))
               slot)))
    (catch Throwable _))
  nil)

(defn- describe
  [{:keys [driver driver-config driver-id]}]
  (if-let [describe-fn (:describe driver)]
    (try
      (str (driver/with-loader driver #(describe-fn driver-config)))
      (catch Throwable _
        (str driver-id)))
    (str driver-id)))

(defn- default-duration-us
  ^long [engine frame]
  (stream/frame-scan-duration-us (count frame) (:scan-rate engine) (:frame-interval-us engine)))

(defn- transfers? [x]
  (and (integer? x) (not (neg? x))))

(defn- duration? [x]
  (when-let [d (cue-timing/finite x)]
    (not (neg? d))))

(defn- frame-result
  [engine frame result]
  (let [m? (map? result)
        transfers (when m? (:transfers result))
        duration-us (when m? (:duration-us result))]
    (when (and (or (and (some? result) (not m?))
                   (and (some? transfers) (not (transfers? transfers)))
                   (and (some? duration-us) (not (duration? duration-us))))
               (compare-and-set! (:result-warned? engine) false true))
      (log/warn "Output driver" (:driver-id engine) "of" (:id engine)
                "returned" (pr-str result) "from :send-frame!; expected nil or {:transfers n :duration-us d}"))
    [(if (transfers? transfers) (long transfers) 1)
     (if (duration? duration-us) (Math/round (double duration-us)) (default-duration-us engine frame))]))

(defn busy-message
  "What the status says of an open a driver refused because another
   program holds the device (docs/OUTPUT_DRIVERS.md §1.8, ex-data :busy?):
   \"In use by <holder>\", the driver's :holder trimmed and cut to the
   status's length, or \"In use by another program\" when it names none."
  [e]
  (let [holder (:holder (ex-data e))]
    (if (and (string? holder) (not (str/blank? holder)))
      (str "In use by " (driver/cut-status-string (str/trim holder)))
      "In use by another program")))

(defn- report-error!
  [engine run e]
  (let [slot (:thumbnail engine)]
    (locking slot
      (when (owns? engine run)
        (let [busy? (boolean (:busy? (ex-data e)))]
          (reset! (:busy? engine) busy?)
          (output-errors/report! [:engine (:id engine)] (if busy? (busy-message e) e)))))))

(defn- report-ok!
  [engine run]
  (let [slot (:thumbnail engine)]
    (locking slot
      (when (owns? engine run)
        (output-errors/ok! [:engine (:id engine)])
        (when @(:busy? engine)
          (reset! (:busy? engine) false))))))

(defn- reopen?
  [e]
  (boolean (:reopen? (ex-data e))))

(defn- send-frame!
  [engine frame session owner source]
  (let [driver (:driver engine)
        send! (:send-frame! driver)
        result (driver/with-loader driver #(send! session frame))]
    (record-outcome! engine owner {:frame frame :at-ns (timing/nanotime) :source source})
    (frame-result engine frame result)))

(defn- await-ready!
  [driver session woke-ns interval-ns keep-running?]
  (let [ready? (:ready? driver)
        give-up (+ (long woke-ns) (long interval-ns))
        poll-ns (* READY_POLL_US 1000)]
    (loop []
      (cond
        (driver/with-loader driver #(ready? session)) true
        (not (keep-running?)) false
        :else (let [wait (- give-up (System/nanoTime))]
                (if (pos? wait)
                  (do (LockSupport/parkNanos (min wait poll-ns))
                      (recur))
                  false))))))

(defn- update-stats
  ([stats now-ns duration-us packet-count target-us]
   (update-stats stats now-ns duration-us packet-count target-us nil))
  ([{:keys [frames-sent packets-sent fragments-sent last-send-ns interval-us frame-time-us] :as stats}
    now-ns duration-us packet-count target-us tick-to-send-us]
   (let [interval (if last-send-ns
                    (/ (- now-ns last-send-ns) 1000.0)
                    (double target-us))
         smooth (fn [old x]
                  (if (pos? frames-sent)
                    (+ (* 0.9 old) (* 0.1 x))
                    x))
         interval' (smooth interval-us interval)
         frame-time' (smooth frame-time-us (double duration-us))]
     (cond-> (assoc stats
                    :frames-sent (inc frames-sent)
                    :packets-sent (+ packets-sent packet-count)
                    :fragments-sent (if (> packet-count 1)
                                      (+ fragments-sent packet-count)
                                      fragments-sent)
                    :last-send-ns now-ns
                    :frame-duration-us duration-us
                    :interval-us interval'
                    :frame-time-us frame-time'
                    :send-fps (/ 1e6 interval')
                    :draw-fps (/ 1e6 (max interval' frame-time'))
                    :scan-limited? (> frame-time' (* 1.02 interval')))
       tick-to-send-us (update :tick-to-send-us
                               #(if % (+ (* 0.9 (double %)) (* 0.1 (double tick-to-send-us)))
                                    (double tick-to-send-us)))))))

(defn- streaming-loop
  [engine session owner]
  (let [{:keys [frame-provider frame-signal fps running? stats driver]} engine
        [run] owner
        on-error (:on-error driver)
        device-paced? (some? (:ready? driver))
        interval-ns (timing/fps->interval-nanos fps)
        min-gap-ns (quot interval-ns 2)
        keepalive-ns (max-gap-ns interval-ns)
        target-us (timing/nanos->micros interval-ns)
        keep-running? (fn [] @running?)
        clock-paced? (fn [] (boolean (and frame-signal ((:running? frame-signal)))))
        deadline (volatile! (System/nanoTime))
        last-sent (volatile! nil)
        last-attempt (volatile! nil)
        seen (volatile! -1)
        reopen (volatile! false)
        await-gap! (fn []
                     (when-let [prev @last-sent]
                       (timing/park-until (+ (long prev) min-gap-ns) keep-running?)))]
    
    (log/info (format "Streaming loop started: %s @ %d FPS" (describe engine) fps))
    
    (while (and @running? (not @reopen))
      (let [paced? (clock-paced?)]
        (if paced?
          ((:await frame-signal) @seen
                                 (+ (long (or @last-attempt (System/nanoTime))) keepalive-ns)
                                 keep-running?)
          (timing/park-until @deadline keep-running?))
        (when @running?
          (let [tick (volatile! (when frame-signal ((:tick frame-signal))))
                woke (System/nanoTime)]
            (try
              (if (and device-paced?
                       (not (await-ready! driver session woke interval-ns keep-running?)))
                (swap! stats update :frames-skipped inc)
                (let [produce-start (System/nanoTime)
                      frame (frame-provider)
                      {frame-tick :tick at-ns :at-ns fit :fit} (meta frame)
                      _ (when frame-tick (vreset! tick frame-tick))
                      new-tick? (and frame-tick (> (long frame-tick) (long @seen)))
                      frame (frame-rules/sanitize-frame (or frame (t/empty-frame)))
                      produced (System/nanoTime)
                      _ (when-not paced? (await-gap!))
                      send-start (System/nanoTime)
                      [packet-count duration-us] (send-frame! engine frame session owner :normal)
                      sent (System/nanoTime)]
                  (vreset! last-sent sent)
                  (profiler/record-idn-streaming! (/ (+ (- produced produce-start) (- sent send-start)) 1000.0))
                  (swap! stats #(assoc (update-stats % sent duration-us packet-count target-us
                                                     (when (and new-tick? at-ns) (/ (- sent (long at-ns)) 1000.0)))
                                       :fit fit))
                  (report-ok! engine run)))
              
              (catch Throwable e
                (record-outcome! engine owner :unknown)
                (report-error! engine run e)
                (cond
                  (not @running?) nil
                  (reopen? e) (vreset! reopen true)
                  :else
                  (do
                    (when on-error
                      (try
                        (driver/with-loader driver #(on-error session e))
                        (catch Throwable e2
                          (report-error! engine run e2))))
                    (try
                      (await-gap!)
                      (send-frame! engine (t/empty-frame) session owner :recovery)
                      (vreset! last-sent (System/nanoTime))
                      (catch Throwable e2
                        (report-error! engine run e2)
                        (when (and @running? (reopen? e2))
                          (vreset! reopen true))))))))
            (when-let [t @tick]
              (vswap! seen max (long t)))
            (let [now (System/nanoTime)]
              (vreset! last-attempt now)
              (swap! stats assoc :last-attempt-ns now)
              (if paced?
                (vreset! deadline (+ now interval-ns))
                (vswap! deadline timing/next-deadline now interval-ns)))))))
    (when @reopen
      (log/info "Output driver" (:driver-id engine) "asked to reopen" (:id engine))
      true)))

(defn- id-name [engine]
  (let [id (:id engine)]
    (if (keyword? id) (name id) (str id))))

(defn- thread-name
  ^String [engine]
  (str (if (= :idn (:driver-id engine)) "idn-streaming-" "output-streaming-")
       (id-name engine)))

(defn- join-within
  [^Thread thread ms]
  (try
    (.join thread (long ms))
    (catch InterruptedException _
      (.interrupt (Thread/currentThread)))))

(defn- close-session!
  [engine session]
  (let [{:keys [driver]} engine
        close (:close! driver)
        thread (worker/daemon-thread (str "output-close-" (id-name engine))
                                     (fn []
                                       (try
                                         (driver/with-loader driver #(close session))
                                         (catch Throwable e
                                           (log/error e "Output driver" (:driver-id engine)
                                                      "failed to close" (:id engine))))))]
    (.start thread)
    (join-within thread CLOSE_MS)
    (when (.isAlive thread)
      (log/warn "Output driver" (:driver-id engine) "is still closing" (:id engine)
                "after" CLOSE_MS "ms; leaving it behind"))))

(defn- open-session!
  [engine run wait-ms]
  (let [{:keys [driver driver-config running? stats]} engine
        open (:open driver)
        keep-running? (fn [] @running?)
        ctx {:id (:id engine) :scan-rate (:scan-rate engine) :fps (:fps engine)
             :cancelled? (fn [] (not @running?))}]
    (timing/park-until (+ (System/nanoTime) (timing/ms->nanos wait-ms)) keep-running?)
    (loop []
      (when @running?
        (swap! stats assoc :opening-since-ns (System/nanoTime))
        (let [session (try
                        (or (driver/with-loader driver #(open driver-config ctx))
                            (throw (ex-info (str "Output driver " (:driver-id engine) ": :open returned nil")
                                            {:driver-id (:driver-id engine)})))
                        (catch Throwable e
                          (when @running?
                            (report-error! engine run e))
                          ::failed))
              now (System/nanoTime)]
          (swap! stats assoc :opening-since-ns nil)
          (if (= ::failed session)
            (do (timing/park-until (+ now (timing/ms->nanos REOPEN_MS)) keep-running?)
                (recur))
            (do (reset! (:session engine) session)
                (swap! stats assoc :last-attempt-ns now)
                (if @running?
                  session
                  (when (compare-and-set! (:session engine) session nil)
                    (close-session! engine session)
                    nil)))))))))

(defn- drop-session!
  [engine session owner]
  (record-outcome! engine owner :retired)
  (when (compare-and-set! (:session engine) session nil)
    (close-session! engine session))
  (swap! (:stats engine) assoc :last-attempt-ns nil))

(defn- run-engine
  [engine run]
  (try
    (loop [wait-ms 0]
      (when-let [session (open-session! engine run wait-ms)]
        (let [owner (open-observation! engine run)]
          (when (streaming-loop engine session owner)
            (drop-session! engine session owner)
            (recur (long REOPEN_MS))))))
    (finally
      (retire-run! engine run))))

(defn start!
  "Start the streaming engine: start its own streaming thread, which opens
   the driver's session (open-session!) and streams. Nothing here calls into
   the driver (C-7), so it never blocks. Returns the engine map, or throws on
   error (with nothing left running). Each start is a new run of the
   engine's thumbnail observation, with nothing known yet, and of its
   errors, with none of the run before (claim-run!)."
  [engine]
  (when @(:running? engine)
    (throw (ex-info "Engine already running" {})))
  
  (reset! (:result-warned? engine) false)
  (reset! (:status-warned? engine) false)
  (reset! (:busy? engine) false)
  (reset! (:driver-status engine) nil)
  (reset! (:stats engine) initial-stats)
  (let [run (claim-run! engine)]
    (reset! (:running? engine) true)
    (try
      (let [thread (worker/daemon-thread (thread-name engine) #(run-engine engine run))]
        (reset! (:thread engine) thread)
        (.start thread))
      (catch Throwable t
        (reset! (:running? engine) false)
        (reset! (:thread engine) nil)
        (retire-run! engine run)
        (throw t))))
  
  (log/info (format "Streaming engine started: %s (driver %s)" (:id engine) (:driver-id engine)))
  engine)

(def STOP_JOIN_MS
  "How long stop-all! waits, in total, for the engines' threads to end."
  1000)

(defn- close!
  [engine]
  (when-let [session (first (reset-vals! (:session engine) nil))]
    (close-session! engine session))
  (reset! (:thread engine) nil)
  (log/info "Streaming engine stopped:" (:id engine)))

(defn stop-all!
  "Stop several engines together. Clears every engine's running? flag first,
   so they all go dark within about a frame of each other, and ends each
   one's run (revoke-run!), so no call still in progress can record a
   result or report an error, or its end; then joins each thread (sharing
   one STOP_JOIN_MS deadline) and closes its driver session (for IDN, the
   close pair). Engines that aren't running, or that another stop-all!
   already claimed, are skipped. An interrupt (drain! giving up on the
   command running, output-runtime) ends the waits, never the closes: no
   other stop-all! would take an engine this one claimed, so each is still
   closed (join-within) and returned. Returns the engines this call
   stopped."
  [engines]
  (let [stopping (filterv #(compare-and-set! (:running? %) true false) engines)
        deadline (+ (System/nanoTime) (timing/ms->nanos STOP_JOIN_MS))]
    (run! revoke-run! stopping)
    (doseq [engine stopping]
      (when-let [^Thread thread @(:thread engine)]
        (join-within thread (max 1 (timing/nanos->ms (- deadline (System/nanoTime))))))
      (close! engine))
    stopping))

(defn stop!
  "Stop the streaming engine gracefully: (stop-all! [engine])."
  [engine]
  (stop-all! [engine])
  engine)

(defn running?
  "Check if the engine is currently running."
  [engine]
  @(:running? engine))

(defn busy?
  "True while the engine's last error said the device is in use by another
   program ({:busy? true}, G6)."
  [engine]
  @(:busy? engine))

(defn poll-driver-status!
  "Ask the driver's :status (01 §1) about the engine's session, through
   driver/with-loader, and keep it sanitized (driver/sanitize-status) for
   driver-status. Only while the engine runs with a session; nil otherwise,
   and when :status throws (logged once per start) or returns nothing
   valid. Called by output-runtime's status thread, not the streaming one."
  [engine]
  (let [{:keys [driver running? driver-status]} engine
        status-fn (:status driver)
        session @(:session engine)]
    (reset! driver-status
            (when (and status-fn session @running?)
              (try
                (driver/sanitize-status (driver/with-loader driver #(status-fn session)))
                (catch Throwable e
                  (when (compare-and-set! (:status-warned? engine) false true)
                    (log/warn e "Output driver" (:driver-id engine) "of" (:id engine)
                              "threw from :status; ignoring it"))
                  nil))))))

(defn driver-status
  "The driver's last :status, sanitized: {:level :message :info}, or nil."
  [engine]
  @(:driver-status engine))

(defn get-stats
  "Current streaming statistics: the counts, :send-fps, :draw-fps,
   :scan-limited?, :frame-duration-us, :tick-to-send-us (see update-stats),
   :frames-skipped, :last-attempt-ns and :opening-since-ns, and :fit, the
   last frame's fit-guard record."
  [engine]
  @(:stats engine))

(defn thumbnail
  "The engine's observation for its rig card's thumbnail, pure data: nil
   while no run owns it (never started, stopped, its thread ended), else
   {:run-token :session-token :knowledge :last-ok}. :session-token is nil
   while a session opens or reopens; :knowledge is :returned once a driver
   call of this session returned normally, with :last-ok {:frame (the very
   vector the driver was passed) :at-ns (timing/nanotime when it returned)
   :source (:normal, or :recovery for the empty frame after an error)}, and
   :unknown before that and from an error until the next return. It says
   that a call returned, not what the device received or drew."
  [engine]
  @(:thumbnail engine))
