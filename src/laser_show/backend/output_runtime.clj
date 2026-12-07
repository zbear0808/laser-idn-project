(ns laser-show.backend.output-runtime
  "Owns every streaming engine. App state never holds one.

   - The registry (a runtime atom) maps projector-id to
     {:engine :fingerprint :started-ms}. An engine goes in before its thread
     starts and comes out only after its close pair was sent.
   - One lifecycle thread (output-lifecycle) runs the commands submit-sync!
     and submit-stop! queue, one at a time. A queued sync is replaced by a
     newer one; a stop drops any queued sync.
   - Each engine computes and sends its frames on its own streaming thread
     (streaming-engine/start!). The lifecycle thread only starts, stops and
     replaces engines.
   - The status thread (output-status) asks each running engine's driver for
     its :status (streaming-engine/poll-driver-status!), then publishes
     pure-data status as :output/status at most every STATUS_INTERVAL_MS,
     when it differs from what app state holds.
   - A rig card's thumbnail reads its projector's engine's last driver
     return itself, as pure data (thumbnail-observation), never through
     app state.
   - drain! closes the runtime: every engine is stopped and later submits are
     dropped until open! (app/start!). Before the first open!/drain! the runtime
     opens on the first submit, so tests without an app can stream."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as engine]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.output.driver :as driver]
            [laser-show.state.core :as state])
  (:import [java.lang Thread$State]
           [java.util.concurrent ExecutorService Executors ScheduledExecutorService
            TimeUnit]))

(def ^:const STATUS_INTERVAL_MS 250)

(def ^:const STUCK_MS
  "A running engine whose driver's :open has taken this long, or whose
   streaming thread hasn't tried a frame for this long, is \"not
   responding\": its driver is stuck in a call
   (plans/2026-11-19-output-drivers/01@639000ae §1.4 C-5)."
  1000)

(def status-path [:backend :streaming :status])


;; Fingerprints

(defn fingerprint
  "What an engine is built from. A change restarts the projector's engine;
   names, groups, the rig's order, fit and safety settings restart nothing:
   the routing, safety and calibration come with each tick. An IDN
   projector has no :driver or :driver-config, so its fingerprint is the same
   as before there were drivers (plans/2026-11-19-output-drivers/01@639000ae §5.5)."
  [projector]
  (select-keys projector [:driver :driver-config :host :port :service-id :output-config :scan-rate]))

(defn wanted
  "{projector-id fingerprint} of the projectors that should stream: enabled,
   and for IDN with a non-blank host. Any other driver's projector is wanted
   whether or not its driver is installed (its start fails and says so). Pure:
   it never reads the driver registry."
  [projectors]
  (into {}
        (keep (fn [[id p]]
                (let [host (:host p)]
                  (when (and (:enabled? p true)
                             (or (not= :idn (driver/projector-driver-id p))
                                 (and (string? host) (not (str/blank? host)))))
                    [id (fingerprint p)]))))
        projectors))


;; Runtime state

(defonce ^:private !registry (atom {}))

(defonce ^{:private true
           :doc "{:state :idle|:open|:closed, :executor, :ticker, :dispatch}"}
  !runtime
  (atom {:state :idle}))

(defonce ^{:private true :doc "Commands not yet run: [:sync projectors] or [:stop]."}
  !queue
  (atom []))

(defonce ^{:private true
           :doc "{:wanted {id fingerprint} (nil = stopped), :failed {id message}, :busy? bool}"}
  !intent
  (atom {:wanted nil :failed {} :busy? false}))

(defonce ^:private lock (Object.))

(defonce ^:private !shutdown-hook (atom nil))

(defn- closed? []
  (= :closed (:state @!runtime)))

(defn registry
  "{projector-id {:engine :fingerprint :started-ms}} of every engine that
   exists (for status and tests)."
  []
  @!registry)

(defn thumbnail-observation
  "What projector-id's rig card thumbnail may show (the painter samples it
   on the FX thread, preview/output-thumbnail): its current engine's
   observation of the last driver call that returned normally
   (streaming-engine/thumbnail, pure data); :unknown while it has an engine
   with no such record (opening, failed, closing, being replaced), is
   wanted or a command is still pending; :off once all of that is settled.
   Stop intent alone isn't :off while the engine is still there. Reads this
   id's registry entry and the intent; never calls a driver, builds status
   or hands out an engine."
  [projector-id]
  (let [entry (get @!registry projector-id)
        {:keys [wanted busy?]} @!intent]
    (or (some-> (:engine entry) engine/thumbnail)
        (if (or entry (contains? wanted projector-id) busy? (seq @!queue))
          :unknown
          :off))))


;; Engines (lifecycle thread, and drain!)

(defn- stop-engines!
  "Stop the registry's engines for ids together (streaming-engine/stop-all!),
   then remove the ones this call stopped. One that another caller is stopping
   (or that is still starting) is left to that caller."
  [ids]
  (let [entries (into [] (keep #(find @!registry %)) ids)]
    (when (seq entries)
      (let [stopped (engine/stop-all! (mapv (comp :engine val) entries))
            stopped? (fn [e] (some #(identical? e %) stopped))]
        (swap! !registry (fn [r]
                           (reduce (fn [r [id entry]]
                                     (if (and (identical? entry (get r id))
                                              (stopped? (:engine entry)))
                                       (dissoc r id)
                                       r))
                                   r entries)))
        (log/info "Output: stopped" (mapv key entries))))))

(defn- register!
  "Put entry in the registry unless the runtime is closed. True if it went in."
  [id entry]
  (locking lock
    (when-not (closed?)
      (swap! !registry assoc id entry)
      true)))

(defn- create-engine
  "The projector's engine (not started), or nil with the reason as its
   :failed message: \"No host\" for an IDN projector without one, an
   ex-info's message for a config that can't be built
   (driver/projector-config: \"Output driver :acme/nova is not installed\",
   OD-10; \"IDN colour bit depth must be 8 or 16, not 12\"), and any other
   throwable's class and message (output-errors/message). It never throws,
   so one projector whose engine can't be built never keeps sync! from
   starting the others (04 #6)."
  [id projector]
  (try
    (or (multi-engine/create-engine-for-projector id projector)
        (do (swap! !intent assoc-in [:failed id] "No host")
            nil))
    (catch Throwable t
      (if (contains? (ex-data t) :driver)
        (log/warn "Output: can't start" id "-" (ex-message t))
        (log/error t "Output: can't build the engine of" id))
      (swap! !intent assoc-in [:failed id] (output-errors/message t))
      nil)))

(defn- start-engine! [id projector fp]
  (when-let [e (create-engine id projector)]
    (when (register! id {:engine e :fingerprint fp :started-ms (System/currentTimeMillis)})
      (try
        (engine/start! e)
        (swap! !intent update :failed dissoc id)
        ;; drain! may have run while start! did: it might have missed this engine
        (when (closed?) (stop-engines! [id]))
        (catch Throwable t
          (log/error t "Output: could not start" id)
          (engine/stop-all! [e])
          (swap! !registry #(if (identical? e (get-in % [id :engine])) (dissoc % id) %))
          (swap! !intent assoc-in [:failed id] (output-errors/message t)))))))

(defn- sync!
  "Make the registry match projectors: stop engines no longer wanted or whose
   fingerprint changed (together), then start the new and changed ones."
  [projectors]
  (let [want (wanted projectors)
        have @!registry
        stale (keep (fn [[id {fp :fingerprint}]] (when (not= fp (get want id)) id)) have)
        fresh (filter (fn [[id fp]] (not= fp (get-in have [id :fingerprint]))) want)]
    (stop-engines! stale)
    (swap! !intent update :failed select-keys (keys want))
    (doseq [[id fp] fresh]
      (when-not (closed?)
        (start-engine! id (get projectors id) fp)))
    (when (or (seq stale) (seq fresh))
      (log/info (format "Output: sync stopped %d, started %d; %d engine(s)"
                        (count stale) (count fresh) (count @!registry))))))

(defn- stop! []
  (stop-engines! (keys @!registry))
  (swap! !intent assoc :failed {}))

(defn- run-next!
  "Run the oldest queued command (lifecycle thread). Busy from before the pop,
   so the status never shows nothing pending in between."
  []
  (swap! !intent assoc :busy? true)
  (try
    (let [[queue _] (swap-vals! !queue #(if (seq %) (subvec % 1) %))]
      (when-let [[kind arg] (first queue)]
        (try
          (case kind
            :sync (sync! arg)
            :stop (stop!))
          (catch Throwable t
            (log/error t "Output command failed:" kind)))))
    (finally
      (swap! !intent assoc :busy? false))))


;; Status

(defn- stuck?
  "True while e runs but its driver has been in one call for STUCK_MS (C-5):
   an :open still in progress, or, once it is open, no frame tried."
  [e ^Thread thread]
  (let [{:keys [opening-since-ns last-attempt-ns]} (engine/get-stats e)
        since (or opening-since-ns last-attempt-ns)]
    (boolean (and since thread (.isAlive thread) (engine/running? e)
                  (> (- (System/nanoTime) (long since)) (timing/ms->nanos STUCK_MS))))))

(defn- load-of
  "What a card shows of a laser's fit-guard record (smoothed by its
   provider): whole fps and percent, points to the nearest 10, so it changes
   only when the load does. :effect-points, the count the projector effects
   left when they changed it (fit-guard/recount), stays exact: Decimate
   leaves its budget, which holds still, so the meter reads 833 / 1,250 =
   67% as Q-D-1 B has it, not 830's 66%."
  [fit]
  (cond-> {:points-in (fit-guard/tens (:points-in fit))
           :points (fit-guard/tens (:points fit))
           :budget (fit-guard/tens (:budget fit))
           :min-fps (fit-guard/whole (:min-fps fit))
           :scan-rate (:scan-rate fit)
           :est-fps (fit-guard/whole (:est-fps fit))
           :guard-fps (fit-guard/whole (:guard-fps fit))
           :reduced-pct (fit-guard/whole (:reduced-pct fit))
           :dim-pct (fit-guard/whole (:dim-pct fit))
           :regions (or (:regions fit) 0)}
    (:effect-points fit) (assoc :effect-points (fit-guard/whole (:effect-points fit)))
    (:no-room? fit) (assoc :no-room? true)))

(defn- engine-status [e errors id]
  (let [safety-error (:message (get errors [:safety id]))
        engine-error (:message (get errors [:engine id]))
        error (some #(:message (get errors [% id])) [:engine :provider :projector-effects])
        ^Thread thread @(:thread e)
        {:keys [frames-sent draw-fps scan-limited? fit]} (engine/get-stats e)
        ;; The driver's own :status (01 §1, G2), as the status thread last polled it
        {driver-level :level driver-message :message driver-info :info} (engine/driver-status e)]
    (cond->
     (cond
       ;; First: it is why the projector is dark (multi-engine guard-safety)
       safety-error {:state :error :kind :safety :error "Safety error: output off" :detail safety-error}
       (stuck? e thread) {:state :error :kind :stuck :error "The output driver is not responding"}
       error (cond-> {:state :error :error error}
               (and engine-error (engine/busy? e)) (assoc :busy? true))
       (= :error driver-level) {:state :error :error (or driver-message "The output driver reports an error")}
       ;; start! sets :thread before it starts the thread: NEW hasn't ended
       (and thread (not (.isAlive thread)) (not= Thread$State/NEW (.getState thread)))
       {:state :error :error "The streaming thread ended"}
       (zero? frames-sent) {:state :starting}
       :else (let [skipped (:message (get errors [:calibration id]))
                   warnings (cond-> []
                              skipped (conj skipped)
                              (= :warning driver-level)
                              (conj (or driver-message "The output driver reports a warning")))]
               (cond-> {:state :streaming :fps (/ (Math/round (* 10.0 (double draw-fps))) 10.0)}
                 scan-limited? (assoc :scan-limited? true)
                 (seq warnings) (assoc :warning (str/join "; " warnings))
                 fit (assoc :low? (boolean (:low? fit)) :load (load-of fit)))))
      driver-info (assoc :driver-info driver-info))))

(defn status
  "Pure-data status for app state, or nil when stopped with nothing running:
   {:engines n :wanted m :pending? bool
    :projectors {id {:state :streaming|:starting|:error :fps 59.8 :scan-limited? true
                     :warning \"Corner Pin skipped\" :error \"…\"
                     :low? false :load {:points-in :points :budget :min-fps :scan-rate
                                        :est-fps :guard-fps :reduced-pct :dim-pct :regions
                                        :effect-points}}}}
   :fps is how many new frames the projector draws per second
   (streaming-engine/update-stats :draw-fps); :scan-limited? is there when its
   scan rate, not the send rate, sets that; :warning names the calibration
   effects skipped because they fail (multi-engine report-skips!). :load is
   what the fit guard made of its last frame (zones plan Z3: the points it
   was asked for and sent, its budget, the fps before and after the guard,
   what it cut and dimmed, how many halves it drew; and when its projector
   effects changed the count, what they left, which the meter counts),
   rounded, and :low? whether it is still below its minimum; both only while
   a frame has one. A projector whose safety stage fails is {:state :error
   :kind :safety :error \"Safety error: output off\" :detail <message>}; one
   whose driver is stuck in a call (stuck?) is {:state :error :kind :stuck
   :error \"The output driver is not responding\"}, and one whose engine
   can't be built says why (create-engine): \"Output driver :acme/nova is
   not installed\", \"IDN colour bit depth must be 8 or 16, not 12\". A
   driver error that says the device is busy is {:state :error :error \"In
   use by ShowCtl on 10.0.0.3\" :busy? true}.

   A driver with :status (01 §1) adds to it: :level :error is {:state :error
   :error message}, :warning keeps the state and adds its message to
   :warning (after a skipped calibration effect's, joined by \"; \"), and
   its :info is :driver-info, plain EDN, in any state."
  []
  (let [registry @!registry
        {:keys [wanted failed busy?]} @!intent
        pending? (boolean (or busy? (seq @!queue)))]
    (when (or wanted (seq registry) pending?)
      (let [errors (output-errors/snapshot)]
        {:engines (count registry)
         :wanted (count wanted)
         :pending? pending?
         :projectors (into {}
                           (map (fn [id]
                                  [id (if-let [e (get-in registry [id :engine])]
                                        (engine-status e errors id)
                                        (if-let [message (get failed id)]
                                          {:state :error :error message}
                                          {:state :starting}))]))
                           (distinct (concat (keys wanted) (keys registry))))}))))

(defn- poll-driver-statuses!
  "Ask every engine's driver for its :status (streaming-engine/
   poll-driver-status!, which never throws), once per tick of the status
   thread."
  []
  (doseq [{e :engine} (vals @!registry)]
    (engine/poll-driver-status! e)))

(defn- publish-status!
  "Poll the drivers' :status, then dispatch :output/status when the status
   differs from what app state holds (not from what was sent last, so a
   write that got lost is redone)."
  []
  (try
    (poll-driver-statuses!)
    (when-let [dispatch (:dispatch @!runtime)]
      (let [s (status)]
        (when (not= s (get-in (state/get-raw-state) status-path))
          (dispatch {:event/type :output/status :status s}))))
    (catch Throwable t
      (log/warn t "Output status could not be published"))))


;; Commands

(defn- ensure-started!
  "Start the lifecycle and status threads if the runtime isn't open yet
   (call with lock held). Returns the runtime map."
  []
  (when (= :idle (:state @!runtime))
    (let [ticker (Executors/newSingleThreadScheduledExecutor (worker/daemon-factory "output-status"))]
      (.scheduleWithFixedDelay ticker ^Runnable publish-status!
                               STATUS_INTERVAL_MS STATUS_INTERVAL_MS TimeUnit/MILLISECONDS)
      (swap! !runtime assoc
             :state :open
             :executor (Executors/newSingleThreadExecutor (worker/daemon-factory "output-lifecycle"))
             :ticker ticker)))
  @!runtime)

(defn- enqueue [queue [kind :as cmd]]
  (case kind
    :sync (if (= :sync (first (peek queue)))
            (conj (pop queue) cmd)
            (conj queue cmd))
    :stop [cmd]))

(defn- submit!
  "Queue cmd for the lifecycle thread. dispatch is how :output/status gets
   back into the event flow (the effect's dispatch). False if closed."
  [cmd dispatch]
  (locking lock
    (if (closed?)
      (do (log/warn "Output runtime is closed (app stopped); dropping" (first cmd))
          false)
      (let [{:keys [^ExecutorService executor]} (ensure-started!)]
        (when dispatch (swap! !runtime assoc :dispatch dispatch))
        (swap! !intent assoc :wanted (when (= :sync (first cmd)) (wanted (second cmd))))
        (swap! !queue enqueue cmd)
        (.execute executor ^Runnable run-next!)
        true))))

(defn submit-sync!
  "Make the engines match projectors (a projector snapshot), on the lifecycle
   thread. Replaces a sync that hasn't run yet."
  ([projectors] (submit-sync! projectors nil))
  ([projectors dispatch] (submit! [:sync projectors] dispatch)))

(defn submit-stop!
  "Stop every engine, on the lifecycle thread. Drops a sync that hasn't run yet."
  ([] (submit-stop! nil))
  ([dispatch] (submit! [:stop] dispatch)))


;; Open / drain

(defn open!
  "Allow submits again after drain! (app/start!). The threads start on the
   next submit."
  []
  (locking lock
    (when (closed?)
      (reset! !runtime {:state :idle}))))

(defn- await-termination
  "Wait up to ms for executor to end: :done, :timeout or :interrupted. The
   interrupt is caught, so the flag is clear afterwards (drain! sets it
   again once its engines are closed)."
  [^ExecutorService executor ms]
  (try
    (if (.awaitTermination executor (long ms) TimeUnit/MILLISECONDS) :done :timeout)
    (catch InterruptedException _
      :interrupted)))

(defn- stop-lifecycle!
  "Shut the lifecycle executor down: the running command gets up to
   timeout-ms to finish; past that, or at an interrupt of the calling
   thread, it is interrupted and gets up to CLOSE_MS to close the engines it
   was stopping. True if the calling thread was interrupted, before or
   during either wait."
  [^ExecutorService executor timeout-ms]
  (.shutdown executor)
  (let [first-wait (await-termination executor timeout-ms)]
    (when (= :timeout first-wait)
      (log/warn "Output: the running command did not finish within" timeout-ms "ms"))
    (if (= :done first-wait)
      false
      (do (.shutdownNow executor)
          (or (= :interrupted (await-termination executor engine/CLOSE_MS))
              (= :interrupted first-wait))))))

(defn drain!
  "Close the runtime and stop every engine, on the calling thread: queued
   commands are dropped, the running one gets up to timeout-ms to finish, then
   every engine in the registry is stopped together. Later submits are dropped
   until open!. Idempotent.

   A running command that takes longer is interrupted: it waits for nothing
   more but still closes the engines it was stopping
   (streaming-engine/stop-all!), and gets up to CLOSE_MS for that, so they
   are out of the registry when this returns.

   An interrupt of the calling thread (before or during drain!) ends the
   wait for the running command at once, as if timeout-ms had passed, but
   never the closing: the flag is cleared while every engine is stopped,
   with stop-all!'s usual joins and CLOSE_MS per close, and the intent is
   reset; drain! then returns, without throwing, with the flag set again."
  [timeout-ms]
  (let [{:keys [^ExecutorService executor ^ScheduledExecutorService ticker]}
        (locking lock
          (let [old @!runtime]
            (reset! !queue [])
            (reset! !runtime {:state :closed})
            old))]
    (when ticker
      (.shutdownNow ticker))
    (let [interrupted-waiting? (and executor (stop-lifecycle! executor timeout-ms))
          interrupted? (or (Thread/interrupted) interrupted-waiting?)]
      (try
        (stop-engines! (keys @!registry))
        (reset! !intent {:wanted nil :failed {} :busy? false})
        nil
        (finally
          (when interrupted?
            (.interrupt (Thread/currentThread))))))))

(defn install-shutdown-hook!
  "Register (once) a JVM shutdown hook that drains the runtime, so a kill or a
   System/exit from anywhere still closes every engine."
  []
  (locking lock
    (when-not @!shutdown-hook
      (let [hook (Thread. ^Runnable #(drain! 2000) "output-drain-on-shutdown")]
        (.addShutdownHook (Runtime/getRuntime) hook)
        (reset! !shutdown-hook hook))))
  @!shutdown-hook)
