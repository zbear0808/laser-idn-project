(ns laser-show.backend.streaming-engine
  "One projector's streaming thread: it decides when a frame goes out,
   sanitizes it and cuts it to the driver's limit, keeps stats, blanks
   after an error, and sends up to DARK_FRAMES [] before a stop's close (C-13).
   Drivers are called only on that thread and its output-close-<id> thread,
   through driver/with-loader, except :status. Errors go under [:engine id] for the run."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.common.process-priority :as process-priority]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.stream :as stream]
            [laser-show.animation.types :as t]
            [laser-show.output.driver :as driver]
            [laser-show.profiling.frame-profiler :as profiler])
  (:import [java.util.concurrent.atomic AtomicLong]
           [java.util.concurrent.locks LockSupport]))

(set! *warn-on-reflection* true)

(def ^:const DEFAULT_FPS 60)

(def ^:const READY_POLL_US
  "How often a device-paced driver's :ready? is asked again."
  500)

(def REOPEN_MS
  "How long the streaming thread waits before it tries a driver's :open
   again after it threw."
  1000)

(def CLOSE_MS
  "How long stopping an engine waits for its driver's :close!, which runs on
   its own thread. One that takes longer is logged and left behind."
  500)

(def ^:const DARK_FRAMES
  "How many [] a stopping projector's streaming thread sends, one frame interval apart, before
   its :close!, so a lost close still leaves the DAC dark; one, at once, when its last frame came
   too late for the first to fit before the stop's cutoff (C-13)."
  3)

(defrecord Stats
  [^long frames-sent
   ^long packets-sent
   ^long fragments-sent
   ^long frames-skipped
   last-send-ns
   last-attempt-ns
   opening-since-ns
   ^long frame-duration-us
   ^double interval-us
   ^double frame-time-us
   ^double send-fps
   ^double draw-fps
   scan-limited?
   tick-to-send-us
   fit
   queued-points
   lead-us
   ^long underruns])

(def ^:private initial-stats
  (map->Stats {:frames-sent 0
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
               :fit nil
               :queued-points nil
               :lead-us nil
               :underruns 0}))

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

(def ^:const PULL_MIN_GAP_MS
  "The least time between two sends to a buffered driver whose queue is
   known."
  1)

(defn- max-gap-ns
  ^long [^long interval-ns]
  (min (* KEEPALIVE_INTERVALS interval-ns)
       (+ interval-ns (timing/ms->nanos KEEPALIVE_SLACK_MS))
       (timing/ms->nanos MAX_GAP_MS)))

(defn create-driver-engine
  "An unstarted engine sending frame-provider's frames through driver. opts:
   :id, :fps (≥ MIN_FPS), :scan-rate (clamped, default stream/DEFAULT_SCAN_RATE),
   :frame-signal (the show clock's ticks), :lead-ms-of (a no-arg fn: a buffered driver's lead in ms),
   :gives-way? (its thread can wait: process-priority/give-way! in place of real-time!)."
  [driver config frame-provider & {:keys [id fps scan-rate frame-signal lead-ms-of gives-way?]
                                   :or {fps DEFAULT_FPS}}]
  (let [fps (max (long fps) MIN_FPS)
        engine-id (or id (:id driver))]
    {:id engine-id
     :driver-id (:id driver)
     :driver driver
     :driver-config config
     :session (atom nil)
     :session-info (atom nil)
     :lead-ms-of lead-ms-of
     :gives-way? gives-way?
     :frame-provider frame-provider
     :frame-signal frame-signal
     :fps fps
     :frame-interval-us (stream/frame-duration-us fps)
     :max-points (driver/frame-limit driver config)
     :scan-rate (or (stream/clamp-scan-rate scan-rate) stream/DEFAULT_SCAN_RATE)
     :running? (atom false)
     :thread (atom nil)
     :stats (atom initial-stats)
     :latency (profiler/send-ring (:id driver) engine-id (driver/display-name driver (:id driver)))
     :result-warned? (atom false)
     :busy? (atom false)
     :driver-status (atom nil)
     :status-warned? (atom false)
     :stop-deadline (atom 0)
     :thumbnail (atom nil)}))

(defn- lifecycle-level []
  (if output-errors/*reporting?* :info :debug))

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
               (cond
                 (identical? :unknown outcome) (assoc slot :knowledge :unknown)
                 (identical? :retired outcome) (assoc slot :session-token nil :knowledge :unknown :last-ok nil)
                 :else (assoc slot :knowledge :returned :last-ok outcome))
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
  (and (integer? x) (not (neg? (compare x 0)))))

(defn- duration? [x]
  (when-let [d (cue-timing/finite x)]
    (not (neg? (double d)))))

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
  "What the status says of an open refused because another program holds
   the device: \"In use by <holder>\", cut to
   the status's length, or \"In use by another program\"."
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

(defn- send-ctx
  [tick rendered-at-ns present-at-ns point-budget]
  {:tick tick :rendered-at-ns rendered-at-ns :present-at-ns present-at-ns :point-budget point-budget})

(defn- instant-ctx
  []
  (let [now (System/nanoTime)]
    (send-ctx nil now now nil)))

(defn- send-frame!
  [engine frame session owner source ctx]
  (let [driver (:driver engine)
        send! (:send-frame! driver)
        result (driver/with-loader driver #(send! session frame ctx))]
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
  [stats now-ns duration-us packet-count target-us tick-to-send-us fit]
  (let [now (long now-ns)
        frames-sent (long (:frames-sent stats))
        packets (long packet-count)
        fragments (long (:fragments-sent stats))
        last-send-ns (:last-send-ns stats)
        duration (double duration-us)
        interval (if last-send-ns
                   (/ (- now (long last-send-ns)) 1000.0)
                   (double target-us))
        first? (zero? frames-sent)
        interval' (if first? interval (+ (* 0.9 (double (:interval-us stats))) (* 0.1 interval)))
        frame-time' (if first? duration (+ (* 0.9 (double (:frame-time-us stats))) (* 0.1 duration)))
        old-tick-to-send (:tick-to-send-us stats)
        tick-to-send (cond
                       (nil? tick-to-send-us) old-tick-to-send
                       old-tick-to-send (+ (* 0.9 (double old-tick-to-send)) (* 0.1 (double tick-to-send-us)))
                       :else (double tick-to-send-us))]
    (Stats. (inc frames-sent)
            (+ (long (:packets-sent stats)) packets)
            (if (> packets 1) (+ fragments packets) fragments)
            (long (:frames-skipped stats))
            now
            now
            (:opening-since-ns stats)
            (long duration-us)
            interval'
            frame-time'
            (/ 1e6 interval')
            (/ 1e6 (max interval' frame-time'))
            (> frame-time' (* 1.02 interval'))
            tick-to-send
            fit
            (:queued-points stats)
            (:lead-us stats)
            (long (:underruns stats)))))

(def ^:const LATE_DARK_MARGIN_MS
  "The late [] starts at least this long before the stop's deadline, or an eighth of a
   frame interval when that is less (C-13)."
  2)

(defn- dark-frame!
  [engine session owner ready?]
  (try
    (when (ready?)
      (send-frame! engine (t/empty-frame) session owner :stop (instant-ctx)))
    true
    (catch Throwable e
      (log/debug e "Output driver" (:driver-id engine) "threw from a dark frame before"
                 (:id engine) "closed; closing it now")
      false)))

(defn- send-dark-tail!
  [engine session owner interval-ns first-at]
  (let [{:keys [driver]} engine
        ready? (:ready? driver)
        deadline (long @(:stop-deadline engine))
        cutoff (- deadline (quot (long interval-ns) 4))
        late-by (- deadline (min (quot (long interval-ns) 8) (timing/ms->nanos LATE_DARK_MARGIN_MS)))
        held? (fn [] (identical? session @(:session engine)))
        in-time? (fn [] (and (< (System/nanoTime) cutoff) (held?)))
        late? (fn [] (and (< (System/nanoTime) late-by) (held?)))
        late-ready? (fn [] (or (nil? ready?)
                               (and (driver/with-loader driver #(ready? session)) (late?))))]
    (loop [i 0
           at (long first-at)]
      (when (< i DARK_FRAMES)
        (timing/park-until (if (< at cutoff) at (System/nanoTime)) in-time?)
        (let [woke (System/nanoTime)]
          (cond
            (in-time?) (when (dark-frame! engine session owner
                                          #(or (nil? ready?) (await-ready! driver session woke interval-ns in-time?)))
                         (recur (inc i) (+ woke (long interval-ns))))
            (and (zero? i) (late?)) (dark-frame! engine session owner late-ready?)))))))

(defn- session-max-points
  [engine]
  (:max-points-per-frame @(:session-info engine)))

(defn- new-loop-state
  [engine gap-ns]
  (let [running? (:running? engine)
        last-sent (volatile! nil)]
    {:last-sent last-sent
     :sent? (volatile! false)
     :dead (volatile! nil)
     :await-gap! (fn []
                   (when-let [prev @last-sent]
                     (timing/park-until (+ (long prev) (long gap-ns)) (fn [] @running?))))}))

(defn- send-provided!
  [engine session owner frame produce-start provided {:keys [max-points prepare ctx-of target-us tick-to-send-us queued-us]}]
  (let [{frame-tick :tick at-ns :at-ns fit :fit} (meta frame)
        frame (frame-rules/sanitize-frame (or frame (t/empty-frame)) max-points)
        produced (System/nanoTime)
        frame (prepare frame)]
    (when (and frame @(:running? engine))
      (let [send-start (System/nanoTime)
            [packet-count duration-us] (send-frame! engine frame session owner :normal (ctx-of frame-tick produce-start))
            sent (System/nanoTime)
            tick-to-send (tick-to-send-us frame-tick at-ns sent)]
        (profiler/record-send! (:latency engine) frame-tick produce-start
                               (- (long provided) (long produce-start))
                               (+ (- produced (long provided)) (- sent send-start))
                               sent queued-us)
        (swap! (:stats engine) #(update-stats % sent duration-us packet-count target-us tick-to-send fit))
        sent))))

(defn- mark-dead!
  [engine session dead]
  (vreset! dead (if (and @(:running? engine) (compare-and-set! (:session engine) session nil)) :taken :left)))

(defn- recover!
  [engine session owner e {:keys [last-sent dead await-gap!]}]
  (let [{:keys [running? driver]} engine
        [run] owner
        on-error (:on-error driver)]
    (record-outcome! engine owner :unknown)
    (report-error! engine run e)
    (cond
      (reopen? e) (mark-dead! engine session dead)
      (not @running?) nil
      :else
      (do
        (when on-error
          (try
            (driver/with-loader driver #(on-error session e))
            (catch Throwable e2
              (report-error! engine run e2))))
        (try
          (await-gap!)
          (when @running?
            (send-frame! engine (t/empty-frame) session owner :recovery (instant-ctx))
            (vreset! last-sent (System/nanoTime)))
          (catch Throwable e2
            (report-error! engine run e2)
            (when (reopen? e2)
              (mark-dead! engine session dead))))))))

(defn- end-loop!
  [engine session owner interval-ns {:keys [dead sent? last-sent]}]
  (if-let [d @dead]
    (do (log/info "Output driver" (:driver-id engine) "asked to reopen" (:id engine))
        d)
    (do (when @sent?
          (send-dark-tail! engine session owner interval-ns
                           (if-let [t @last-sent] (+ (long t) (quot (long interval-ns) 2)) (System/nanoTime))))
        nil)))

(defn- streaming-loop
  [engine session owner]
  (let [{:keys [frame-provider frame-signal fps running? stats driver]} engine
        [run] owner
        device-paced? (some? (:ready? driver))
        interval-ns (timing/fps->interval-nanos fps)
        keepalive-ns (max-gap-ns interval-ns)
        keep-running? (fn [] @running?)
        clock-paced? (fn [] (boolean (and frame-signal ((:running? frame-signal)))))
        deadline (volatile! (System/nanoTime))
        last-attempt (volatile! nil)
        seen (volatile! -1)
        {:keys [last-sent sent? dead await-gap!] :as loop-state} (new-loop-state engine (quot interval-ns 2))
        clock-opts {:max-points (session-max-points engine)
                    :target-us (timing/nanos->micros interval-ns)
                    :prepare identity
                    :ctx-of (fn [t start] (send-ctx t start start nil))
                    :tick-to-send-us (fn [frame-tick at-ns sent]
                                       (when (and frame-tick at-ns (> (long frame-tick) (long @seen)))
                                         (/ (- (long sent) (long at-ns)) 1000.0)))}
        self-opts (assoc clock-opts :prepare (fn [f] (await-gap!) f))]
    
    (log/logp (lifecycle-level) (format "Streaming loop started: %s @ %d FPS" (describe engine) fps))
    
    (while (and @running? (nil? @dead))
      (let [paced? (clock-paced?)]
        (if paced?
          ((:await frame-signal) @seen
                                 (+ (long (or @last-attempt (System/nanoTime))) keepalive-ns)
                                 keep-running?)
          (timing/park-until @deadline keep-running?))
        (when @running?
          (let [tick (volatile! (when frame-signal ((:tick frame-signal))))
                woke (System/nanoTime)
                sent (try
                       (if (and device-paced?
                                (not (await-ready! driver session woke interval-ns keep-running?)))
                         (do (swap! stats update :frames-skipped inc)
                             nil)
                         (let [produce-start (System/nanoTime)
                               frame (frame-provider)
                               provided (System/nanoTime)
                               frame-tick (:tick (meta frame))
                               _ (when frame-tick (vreset! tick frame-tick))
                               _ (vreset! sent? true)
                               sent (send-provided! engine session owner frame produce-start provided
                                                    (if paced? clock-opts self-opts))]
                           (when sent
                             (vreset! last-sent sent)
                             (report-ok! engine run))
                           sent))
                       (catch Throwable e
                         (recover! engine session owner e loop-state)
                         nil))]
            (when-let [t @tick]
              (vswap! seen (fn [s] (max (long s) (long t)))))
            (let [now (System/nanoTime)]
              (vreset! last-attempt now)
              (when-not sent
                (swap! stats assoc :last-attempt-ns now))
              (if paced?
                (vreset! deadline (+ now interval-ns))
                (vswap! deadline timing/next-deadline now interval-ns)))))))
    (end-loop! engine session owner interval-ns loop-state)))

(defn pull-step
  "A buffered engine's next step: {:budget :present-at-ns
   :wake-at-ns :underrun? :lead-us} from buffer-state, lead-ms, info {:scan-rate :max-points
   :points-multiple :interval-ns} and now-ns; the scan rate is buffer-state's, else info's."
  [buffer-state lead-ms info now-ns]
  (let [{:keys [queued-points capacity-points]} buffer-state
        {:keys [max-points points-multiple interval-ns]} info
        rate (double (or (:scan-rate buffer-state) (:scan-rate info)))
        queued (long queued-points)
        now (long now-ns)
        target (long (Math/ceil (/ (* rate (double lead-ms)) 1000.0)))
        lead-ns (long (/ (* 1e9 queued) rate))
        base {:underrun? (zero? queued) :lead-us (quot lead-ns 1000)}]
    (if (>= queued target)
      (let [low (- target (long (Math/ceil (/ rate 1000.0))))
            drain-ns (long (/ (* 1e9 (- queued low)) rate))]
        (assoc base :budget 0 :present-at-ns nil
               :wake-at-ns (+ now (-> drain-ns
                                      (max (timing/ms->nanos PULL_MIN_GAP_MS))
                                      (min (long interval-ns))))))
      (let [m (long points-multiple)
            room (- (long capacity-points) queued)
            cap (if max-points (min room (long max-points)) room)
            up (* m (quot (+ (- target queued) (dec m)) m))
            budget (if (> up cap) (* m (quot cap m)) up)]
        (if (pos? budget)
          (assoc base :budget budget :present-at-ns (+ now lead-ns) :wake-at-ns now)
          (assoc base :budget 0 :present-at-ns nil
                 :wake-at-ns (+ now (timing/ms->nanos PULL_MIN_GAP_MS))))))))

(defn- pull-info
  [engine interval-ns]
  (let [info @(:session-info engine)]
    {:scan-rate (:scan-rate info)
     :max-points (:max-points-per-frame info)
     :points-multiple (:points-multiple info)
     :interval-ns interval-ns}))

(defn- pull-loop
  [engine session owner]
  (let [{:keys [frame-provider fps running? stats driver lead-ms-of]} engine
        [run] owner
        buffer-state (:buffer-state driver)
        interval-ns (timing/fps->interval-nanos fps)
        keepalive-ns (max-gap-ns interval-ns)
        gap-ns (timing/ms->nanos PULL_MIN_GAP_MS)
        info (pull-info engine interval-ns)
        keepalive-budget (:points-multiple info)
        keep-running? (fn [] @running?)
        last-attempt (volatile! (System/nanoTime))
        was-empty? (volatile! true)
        {:keys [last-sent sent? dead await-gap!] :as loop-state} (new-loop-state engine gap-ns)
        send-opts {:max-points (:max-points info)
                   :target-us (timing/nanos->micros interval-ns)
                   :tick-to-send-us (constantly nil)}
        attempted! (fn [] (let [now (System/nanoTime)]
                            (vreset! last-attempt now)
                            (swap! stats assoc :last-attempt-ns now)))
        send! (fn [budget present-at-ns state keepalive? queued-us]
                (let [produce-start (System/nanoTime)
                      present-at-ns (max (long present-at-ns) produce-start)
                      static (:max-points info)
                      max-points (cond
                                   (nil? state) static
                                   static (min (long static) (long (:capacity-points state)))
                                   :else (:capacity-points state))
                      room (when state (- (long (:capacity-points state)) (long (:queued-points state))))
                      over (volatile! 0)
                      frame (frame-provider {:point-budget budget :present-at-ns present-at-ns
                                             :max-points max-points})
                      provided (System/nanoTime)
                      _ (vreset! sent? true)
                      sent (send-provided! engine session owner frame produce-start provided
                                           (assoc send-opts
                                                  :max-points max-points
                                                  :queued-us queued-us
                                                  :prepare (fn [f]
                                                             (cond
                                                               (not (and room (> (count f) (long room)))) (do (await-gap!) f)
                                                               keepalive? (do (await-gap!) (t/empty-frame))
                                                               :else (do (vreset! over (- (count f) (long room))) nil)))
                                                  :ctx-of (fn [t start] (send-ctx t start present-at-ns budget))))]
                  (when sent
                    (vreset! last-sent sent)
                    (report-ok! engine run))
                  (cond
                    (pos? (long @over))
                    (let [rate (double (or (:scan-rate state) (:scan-rate info)))
                          drain-ns (long (/ (* 1e9 (double @over)) rate))
                          due-ns (+ (long @last-attempt) keepalive-ns)]
                      (timing/park-until (min due-ns (+ (System/nanoTime) (max gap-ns drain-ns))) keep-running?))
                    sent (vreset! last-attempt sent)
                    :else (attempted!))))]
    (log/logp (lifecycle-level) (format "Pull loop started: %s, lead %s ms" (describe engine) (lead-ms-of)))
    (while (and @running? (nil? @dead))
      (let [now (System/nanoTime)
            due-ns (+ (long @last-attempt) keepalive-ns)]
        (try
          (let [state (driver/sanitize-buffer-state (driver/with-loader driver #(buffer-state session now)))
                step (when (and state @running?) (pull-step state (lead-ms-of) info now))]
            (when step
              (let [empty? (boolean (:underrun? step))
                    drained? (and empty? (not @was-empty?))]
                (vreset! was-empty? empty?)
                (swap! stats #(cond-> (assoc % :queued-points (:queued-points state) :lead-us (:lead-us step))
                                drained? (update :underruns inc)))))
            (cond
              (nil? state)
              (let [push-due (+ (long @last-attempt) interval-ns)]
                (if (and (>= now push-due) @running?)
                  (send! nil now nil false nil)
                  (timing/park-until push-due keep-running?)))
              (pos? (long (:budget step 0))) (send! (:budget step) (:present-at-ns step) state (>= now due-ns) (:lead-us step))
              (>= now due-ns) (send! (when step keepalive-budget) now state true (:lead-us step))
              :else (timing/park-until (min due-ns (long (if step (:wake-at-ns step) (+ now gap-ns))))
                                       keep-running?)))
          (catch Throwable e
            (recover! engine session owner e loop-state)
            (attempted!)
            (timing/park-until (+ (System/nanoTime) interval-ns) keep-running?)))))
    (end-loop! engine session owner interval-ns loop-state)))

(defn- id-name [engine]
  (let [id (:id engine)]
    (if (keyword? id) (name id) (str id))))

(defn- thread-name
  ^String [engine]
  (str (if (= :idn (:driver-id engine)) "idn-streaming-" "output-streaming-")
       (id-name engine)))

(defn- join-until
  [^Thread thread ^long deadline]
  (loop [interrupted? (boolean (Thread/interrupted))]
    (let [left (- deadline (System/nanoTime))]
      (if (and (.isAlive thread) (pos? left))
        (recur (boolean (let [ms (timing/nanos->ms left)]
                          (if (pos? ms)
                            (try
                              (.join thread ms)
                              interrupted?
                              (catch InterruptedException _
                                true))
                            (do (LockSupport/parkNanos left)
                                (or (Thread/interrupted) interrupted?))))))
        interrupted?))))

(defn- restore-interrupt!
  [interrupted?]
  (when interrupted?
    (.interrupt (Thread/currentThread))))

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
    (restore-interrupt! (join-until thread (+ (System/nanoTime) (timing/ms->nanos CLOSE_MS))))
    (when (.isAlive thread)
      (log/warn "Output driver" (:driver-id engine) "is still closing" (:id engine)
                "after" CLOSE_MS "ms; leaving it behind"))))

(defn- session-info
  [driver session]
  (when-let [info-fn (:session-info driver)]
    (try
      (driver/sanitize-session-info (driver/with-loader driver #(info-fn session)))
      (catch Throwable e
        (log/warn e "Output driver" (:id driver) "threw from :session-info; ignoring it")
        nil))))

(defn- session-defaults
  [engine info]
  (let [static (:max-points engine)
        limit (:max-points-per-frame info)]
    (merge {:scan-rate (:scan-rate engine) :points-multiple 1}
           info
           {:max-points-per-frame (if (and static limit) (min (long static) (long limit)) (or static limit))})))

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
                (reset! (:session-info engine) (session-defaults engine (session-info driver session)))
                (swap! stats assoc :last-attempt-ns now)
                (if @running?
                  session
                  (when (compare-and-set! (:session engine) session nil)
                    (close-session! engine session)
                    nil)))))))))

(defn- drop-session!
  [engine session owner dead]
  (record-outcome! engine owner :retired)
  (when (= :taken dead)
    (close-session! engine session))
  (swap! (:stats engine) assoc :last-attempt-ns nil))

(defn- run-engine
  [engine run open-after-ms]
  (let [stream-loop (if (:buffer-state (:driver engine)) pull-loop streaming-loop)]
    (try
      (loop [wait-ms (long open-after-ms)]
        (when-let [session (open-session! engine run wait-ms)]
          (let [owner (open-observation! engine run)]
            (when-let [dead (stream-loop engine session owner)]
              (drop-session! engine session owner dead)
              (recur (long REOPEN_MS))))))
      (finally
        (retire-run! engine run)))))

(defn start!
  "Start a new run of the engine's thread, which opens the session open-after-ms later (at once in
   the 1-arity; a stop before then opens nothing) and streams; within output-errors/without-reports
   the run reports nothing either. Calls no driver, so never blocks (C-7); returns engine."
  ([engine] (start! engine 0))
  ([engine open-after-ms]
    (when @(:running? engine)
      (throw (ex-info "Engine already running" {})))

    (reset! (:result-warned? engine) false)
    (reset! (:status-warned? engine) false)
    (reset! (:busy? engine) false)
    (reset! (:driver-status engine) nil)
    (reset! (:stats engine) initial-stats)
    (let [run (claim-run! engine)
          {:keys [running? stop-deadline gives-way?]} engine
          stream (fn []
                   (if gives-way? (process-priority/give-way!) (process-priority/real-time!))
                   (run-engine engine run open-after-ms))
          thread (worker/daemon-thread (thread-name engine)
                                       (if output-errors/*reporting?*
                                         stream
                                         #(output-errors/without-reports (stream))))]
      (locking stop-deadline
        (reset! running? true))
      (reset! (:thread engine) thread)
      (.start thread))

    (log/logp (lifecycle-level) (format "Streaming engine started: %s (driver %s)" (:id engine) (:driver-id engine)))
    engine))

(def STOP_JOIN_MS
  "How long stop-all! waits, in total, for the engines' threads to end."
  1000)

(defn- close!
  [engine]
  (when-let [session (first (reset-vals! (:session engine) nil))]
    (close-session! engine session))
  (reset! (:thread engine) nil)
  (log/logp (lifecycle-level) "Streaming engine stopped:" (:id engine)))

(defn- stop-engine!
  [engine deadline]
  (let [{:keys [running? stop-deadline]} engine]
    (locking stop-deadline
      (when @running?
        (reset! stop-deadline deadline))
      (compare-and-set! running? true false))))

(defn- wake-waiting!
  [engines]
  (run! (fn [wake!] (wake!)) (distinct (keep (comp :wake! :frame-signal) engines))))

(defn stop-all!
  "Stop engines together: clear each running? flag (one already stopping keeps its first stop's
   deadline), end each run, wake each :frame-signal's waits, join each thread until one STOP_JOIN_MS
   deadline (its dark tail, C-13, fits inside it), close its session. An interrupt shortens no wait and stays set."
  [engines]
  (let [interrupted? (volatile! (Thread/interrupted))
        deadline (+ (System/nanoTime) (timing/ms->nanos STOP_JOIN_MS))
        stopping (filterv #(stop-engine! % deadline) engines)]
    (run! revoke-run! stopping)
    (wake-waiting! stopping)
    (try
      (doseq [engine stopping]
        (when-let [^Thread thread @(:thread engine)]
          (when (join-until thread deadline)
            (vreset! interrupted? true))
          (when (.isAlive thread)
            (log/warn "Streaming engine" (:id engine)
                      "is still sending after its join; closing its session under it (C-4)")))
        (when (Thread/interrupted)
          (vreset! interrupted? true))
        (close! engine))
      (finally
        (restore-interrupt! @interrupted?)))
    stopping))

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
  "Ask the driver's :status about the engine's session and keep it
   sanitized for driver-status, on output-runtime's status thread. nil with
   no session, or when :status throws (logged once per start) or is invalid."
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
  "Current streaming stats: the counts, :send-fps, :draw-fps, :scan-limited?, :frame-duration-us,
   :tick-to-send-us, :frames-skipped, :last-attempt-ns, :opening-since-ns, :fit (the last frame's
   record), and a buffered driver's :queued-points, :lead-us and :underruns."
  [engine]
  @(:stats engine))

(defn thumbnail
  "The engine's thumbnail observation: nil while no run owns it, else
   {:run-token :session-token :knowledge :returned|:unknown :last-ok {:frame
   :at-ns :source}}. It says a call returned, not what the device drew."
  [engine]
  @(:thumbnail engine))
