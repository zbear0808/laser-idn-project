(ns laser-show.backend.output-runtime
  "Owns every streaming engine; app state never holds one. The registry maps projector-id to
   {:engine :fingerprint :started-ms}; an engine enters and starts under the fair lock drain!
   closes it under, and leaves after its close pair is sent. The output-lifecycle thread runs
   queued syncs and stops one at a time (a newer sync replaces a queued one, a stop drops it);
   output-status publishes :output/status. drain! closes it until open!; before either, a submit opens it."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.common.worker :as worker]
            [laser-show.routing.rig :as rig]
            [laser-show.state.core :as state])
  (:import [java.lang Thread$State]
           [java.util.concurrent ExecutorService Executors ScheduledExecutorService
            TimeUnit]
           [java.util.concurrent.locks ReentrantLock]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def STATUS_INTERVAL_MS 250)

(def STUCK_MS
  "A running engine whose driver's :open has taken this long, or whose
   streaming thread hasn't tried a frame for this long, is \"not responding\"."
  1000)

(def OPEN_STAGGER_MS
  "How far apart the opens of projectors started by one sync are: the k-th
   opens k times this after the sync, so a rig's opens and first frames
   don't all compete for the CPU at once."
  50)

(def status-path [:backend :streaming :status])

(defn fingerprint
  "What an engine is built from: a change restarts the projector's engine.
   Names, groups, rig order, fit and safety settings restart nothing (they
   come with each tick). An IDN projector has no :driver or :driver-config."
  [projector]
  (select-keys projector [:driver :driver-config :host :port :service-id :output-config :scan-rate]))

(defn wanted
  "{projector-id fingerprint} of the projectors that should stream: enabled,
   and for IDN with a non-blank host; any other driver's whether or not it is
   installed. Pure: it never reads the driver registry."
  [projectors]
  (into {}
        (keep (fn [[id p]]
                (when (and (rig/enabled? p)
                           (or (not (rig/idn? p))
                               (rig/idn-host? (:host p))))
                  [id (fingerprint p)])))
        projectors))

(defonce ^:private !registry (atom {}))

(defonce ^{:private true}
  !runtime
  (atom {:state :idle}))

(defonce ^{:private true}
  !queue
  (atom []))

(defonce ^{:private true}
  !intent
  (atom {:wanted nil :failed {} :busy? false}))

(defonce ^:private ^ReentrantLock lock (ReentrantLock. true))

(defmacro ^:private with-lock
  [& body]
  `(do (.lock lock)
       (try ~@body
            (finally (.unlock lock)))))

(defn- closed? []
  (= :closed (:state @!runtime)))

(defn registry
  "{projector-id {:engine :fingerprint :started-ms}} of every engine that
   exists (for status and tests)."
  []
  @!registry)

(defn thumbnail-observation
  "What projector-id's rig card thumbnail may show: its engine's last
   normal driver return (streaming-engine/thumbnail); :unknown while an
   engine has none or a command is pending; :off once settled. Calls no driver."
  [projector-id]
  (let [entry (get @!registry projector-id)
        {:keys [wanted busy?]} @!intent]
    (or (some-> (:engine entry) se/thumbnail)
        (if (or entry (contains? wanted projector-id) busy? (seq @!queue))
          :unknown
          :off))))

(defn- stop-engines!
  [ids]
  (let [entries (into [] (keep #(find @!registry %)) ids)]
    (when (seq entries)
      (let [stopped (se/stop-all! (mapv (comp :engine val) entries))
            stopped? (fn [e] (or (some #(identical? e %) stopped) (not (se/running? e))))]
        (swap! !registry (fn [r]
                           (reduce (fn [r [id entry]]
                                     (if (and (identical? entry (get r id))
                                              (stopped? (:engine entry)))
                                       (dissoc r id)
                                       r))
                                   r entries)))
        (log/info "Output: stopped" (mapv key entries))))))

(defn- register-and-start!
  [id entry open-after-ms]
  (with-lock
    (when-not (closed?)
      (swap! !registry assoc id entry)
      (se/start! (:engine entry) open-after-ms)
      true)))

(defn- not-built
  [t]
  (let [{:keys [message cause]} (output-errors/failure t)
        {:keys [kind driver]} (ex-data t)]
    (cond-> {:state :error :error message}
      cause (assoc :cause cause)
      (= :not-installed kind) (assoc :kind kind :driver driver))))

(defn- create-engine
  [id projector]
  (try
    (me/create-engine-for-projector id projector)
    (catch Throwable t
      (if (contains? (ex-data t) :driver)
        (log/warn "Output: can't start" id "-" (ex-message t))
        (log/error t "Output: can't build the engine of" id))
      (swap! !intent assoc-in [:failed id] (not-built t))
      nil)))

(defn- start-engine! [id projector fp open-after-ms]
  (when-let [e (create-engine id projector)]
    (when (register-and-start! id {:engine e :fingerprint fp :started-ms (System/currentTimeMillis)} open-after-ms)
      (swap! !intent update :failed dissoc id))))

(defn- before-start!
  []
  (when-let [f (:before-start @!runtime)]
    (f)))

(defn- sync!
  [projectors]
  (let [want (wanted projectors)
        have @!registry
        stale (keep (fn [[id {fp :fingerprint}]] (when (not= fp (get want id)) id)) have)
        fresh (filter (fn [[id fp]] (not= fp (get-in have [id :fingerprint]))) want)]
    (when (seq fresh)
      (before-start!))
    (stop-engines! stale)
    (swap! !intent update :failed select-keys (keys want))
    (doseq [[k [id fp]] (map-indexed vector fresh)]
      (when-not (closed?)
        (start-engine! id (get projectors id) fp (* (long k) (long OPEN_STAGGER_MS)))))
    (when (or (seq stale) (seq fresh))
      (log/info (format "Output: sync stopped %d, started %d; %d engine(s)"
                        (count stale) (count fresh) (count @!registry))))))

(defn- stop! []
  (stop-engines! (keys @!registry))
  (swap! !intent assoc :failed {}))

(defn- run-next!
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

(defn stuck?
  "Whether an engine's driver is stuck in a call at now-ns (C-5): it runs,
   its thread is alive, and more than STUCK_MS has passed since its :open
   began, or with no open under way, since it last tried a frame."
  [{:keys [stats thread running?]} now-ns]
  (let [{:keys [opening-since-ns last-attempt-ns]} stats
        since (or opening-since-ns last-attempt-ns)]
    (boolean (and since running? (= :alive thread)
                  (> (- (long now-ns) (long since)) (timing/ms->nanos STUCK_MS))))))

(defn- load-of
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

(defn projector-status
  "One projector's entry in status at now-ns, given output-errors' snapshot errors. The first that
   holds: a safety error, a stuck driver, an engine error, a driver :error, a running engine's ended
   thread (not a stopping one's), no frame yet (:starting), :streaming."
  [{:keys [stats driver-status busy? running? thread] :as observation} errors id now-ns]
  (let [safety-error (:message (get errors [:safety id]))
        engine-error (:message (get errors [:engine id]))
        {:keys [cause] error :message} (some #(get errors [% id]) [:engine :provider :projector-effects])
        {:keys [frames-sent draw-fps scan-limited? fit]} stats
        {driver-level :level driver-message :message driver-info :info} driver-status]
    (cond->
     (cond
       safety-error {:state :error :kind :safety :error "Safety error: output off" :detail safety-error}
       (stuck? observation now-ns) {:state :error :kind :stuck :error "The output driver is not responding"}
       error (cond-> {:state :error :error error}
               cause (assoc :cause cause)
               (and engine-error busy?) (assoc :busy? true))
       (= :error driver-level) {:state :error :error (or driver-message "The output driver reports an error")}
       (and running? (= :ended thread)) {:state :error :kind :ended :error "The streaming thread ended"}
       (zero? (long frames-sent)) {:state :starting}
       :else (cond-> {:state :streaming :fps (/ (Math/round (* 10.0 (double draw-fps))) 10.0)}
               scan-limited? (assoc :scan-limited? true)
               (= :warning driver-level) (assoc :warning (or driver-message "The output driver reports a warning"))
               fit (assoc :low? (boolean (:low? fit)) :load (load-of fit))))
      driver-info (assoc :driver-info driver-info))))

(defn- thread-state
  [^Thread thread]
  (if (nil? thread)
    :none
    (condp = (.getState thread)
      Thread$State/NEW :new
      Thread$State/TERMINATED :ended
      :alive)))

(defn- observe
  [e]
  (let [thread (thread-state @(:thread e))]
    {:stats (se/get-stats e)
     :driver-status (se/driver-status e)
     :busy? (se/busy? e)
     :running? (se/running? e)
     :thread thread}))

(defn- engine-status [e errors id]
  (projector-status (observe e) errors id (System/nanoTime)))

(defn status-errors
  "errors, output-errors' snapshot, with what laser id's settings in state say
   keeps it dark (multi-engine/config-errors) where errors has nothing under
   that key, so the laser reads as an error whether or not a frame is drawn."
  [state errors id]
  (merge (me/config-errors (get-in state [:projectors id :safety])
                           (get-in state [:chains :projector-effects id])
                           id)
         errors))

(defn status
  "Pure-data status, or nil when stopped with nothing running: {:engines :wanted :pending?
   :projectors {id {:state :fps :scan-limited? :warning :error :cause :kind :driver :busy? :low? :load
   :driver-info}}}; :fps counts frames drawn, not sent; :cause output-errors/failure's; :kind :safety,
   :stuck, :ended or :not-installed (then :driver names it); :busy? device in use."
  []
  (let [registry @!registry
        {:keys [wanted failed busy?]} @!intent
        pending? (boolean (or busy? (seq @!queue)))]
    (when (or wanted (seq registry) pending?)
      (let [errors (output-errors/snapshot)
            state (state/get-raw-state)]
        {:engines (count registry)
         :wanted (count wanted)
         :pending? pending?
         :projectors (into {}
                           (map (fn [id]
                                  [id (if-let [e (get-in registry [id :engine])]
                                        (engine-status e (status-errors state errors id) id)
                                        (get failed id {:state :starting}))]))
                           (distinct (concat (keys wanted) (keys registry))))}))))

(defn- poll-driver-statuses!
  []
  (doseq [{e :engine} (vals @!registry)]
    (se/poll-driver-status! e)))

(defn- publish-status!
  []
  (try
    (poll-driver-statuses!)
    (when-let [dispatch (:dispatch @!runtime)]
      (let [s (status)]
        (when (not= s (get-in (state/get-raw-state) status-path))
          (dispatch {:event/type :output/status :status s}))))
    (catch Throwable t
      (log/warn t "Output status could not be published"))))

(defn- ensure-started!
  []
  (when (= :idle (:state @!runtime))
    (let [ticker (Executors/newSingleThreadScheduledExecutor (worker/daemon-factory "output-status"))]
      (.scheduleWithFixedDelay ticker ^Runnable publish-status!
                               (long STATUS_INTERVAL_MS) (long STATUS_INTERVAL_MS) TimeUnit/MILLISECONDS)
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
  [cmd dispatch]
  (with-lock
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

(defn open!
  "Allow submits again after drain! (app/start!). The threads start on the
   next submit. before-start, until the next drain!: a no-arg fn a sync calls
   on the lifecycle thread before it starts an engine; it must return at once."
  ([] (open! nil))
  ([before-start]
   (with-lock
     (when (closed?)
       (reset! !runtime {:state :idle}))
     (swap! !runtime assoc :before-start before-start))))

(defn- await-termination
  [^ExecutorService executor ms]
  (try
    (if (.awaitTermination executor (long ms) TimeUnit/MILLISECONDS) :done :timeout)
    (catch InterruptedException _
      :interrupted)))

(defn- stop-lifecycle!
  [^ExecutorService executor timeout-ms]
  (.shutdown executor)
  (let [first-wait (await-termination executor timeout-ms)]
    (when (= :timeout first-wait)
      (log/warn "Output: the running command did not finish within" timeout-ms "ms"))
    (if (= :done first-wait)
      false
      (do (.shutdownNow executor)
          (or (= :interrupted (await-termination executor se/CLOSE_MS))
              (= :interrupted first-wait))))))

(defn drain!
  "Close the runtime and stop every engine on the calling thread: queued
   commands drop, the running one gets timeout-ms, then all stop together. An
   interrupt ends the wait, never the closing, and stays set. Idempotent."
  [timeout-ms]
  (let [{:keys [^ExecutorService executor ^ScheduledExecutorService ticker]}
        (with-lock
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

(defonce ^:private shutdown-hook
  (delay
    (let [hook (Thread. ^Runnable #(drain! 2000) "output-drain-on-shutdown")]
      (.addShutdownHook (Runtime/getRuntime) hook)
      hook)))

(defn install-shutdown-hook!
  "Register (once) a JVM shutdown hook that drains the runtime, so a kill or a
   System/exit from anywhere still closes every engine."
  []
  @shutdown-hook)
