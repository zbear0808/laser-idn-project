(ns laser-show.common.worker
  "Named daemon threads, and the lifecycle of a worker that runs its owner's
   requests on one executor, as small fns over the owner's runtime atom.

   The runtime is {:state :idle|:open|:closed :generation n :executor}:
   :idle until the first request starts the executor (so tests without an
   app can use it), :open while it runs, :closed from close! until open!.
   n counts the close!s, so a request made before one can tell (current?)
   that what it opens is no longer wanted.

   The owner keeps its lock, its executor constructor, its log text and what
   its release closes; the fns that change the runtime are called under the
   owner's lock."
  (:import [java.util.concurrent ExecutorService ThreadFactory TimeUnit]))

(defn daemon-factory
  "A ThreadFactory whose threads are daemons named thread-name."
  ^ThreadFactory [thread-name]
  (reify ThreadFactory
    (newThread [_ r]
      (doto (Thread. ^Runnable r ^String thread-name)
        (.setDaemon true)))))

(def idle
  "A runtime that has run nothing yet."
  {:state :idle :generation 0})

(defn closed?
  "Has close! come, with no open! since?"
  [!runtime]
  (= :closed (:state @!runtime)))

(defn current?
  "Is the runtime not closed, with no close! since a request of generation
   was made?"
  [!runtime generation]
  (let [{:keys [state] g :generation} @!runtime]
    (and (not= :closed state) (= generation g))))

(defn execute!
  "Run (f generation executor) on the worker, with the caller's bindings, as
   a future would have them; an :idle runtime first opens with
   (make-executor). Under the owner's lock, once it has refused a closed
   runtime (closed?). True."
  [!runtime make-executor f]
  (when (= :idle (:state @!runtime))
    (swap! !runtime assoc :state :open :executor (make-executor)))
  (let [{:keys [generation ^ExecutorService executor]} @!runtime]
    (.execute executor ^Runnable (bound-fn* #(f generation executor)))
    true))

(defn open!
  "Take requests again after close!: the executor starts with the next one.
   Under the owner's lock. The new runtime, or nil when it wasn't closed."
  [!runtime]
  (when (closed? !runtime)
    (swap! !runtime assoc :state :idle)))

(defn close!
  "Drop the requests made so far and refuse later ones until open!: the
   generation goes up, so current? is false for them. Under the owner's
   lock, before stop! runs outside it. The runtime as it was, with the
   executor to stop."
  [!runtime]
  (let [old @!runtime]
    (reset! !runtime {:state :closed :generation (inc (:generation old))})
    old))

(defn stop!
  "Shut executor down (nil: nothing to stop): it takes no new task, and
   the ones queued and running get timeout-ms to finish (a request queued
   before close! finds itself not current? and does nothing); past that,
   (on-timeout) (the owner's warning) and the thread is interrupted.
   Interrupting the calling thread, before or during the wait, ends the
   wait at once: the worker's thread is interrupted, with no (on-timeout)
   (it isn't a timeout), and stop! returns without throwing, the caller's
   interrupt flag set again, so a release! still closes what it owns and
   its caller still sees the interrupt."
  [^ExecutorService executor timeout-ms on-timeout]
  (when executor
    (.shutdown executor)
    (when-not (try
                (.awaitTermination executor timeout-ms TimeUnit/MILLISECONDS)
                (catch InterruptedException _
                  (.shutdownNow executor)
                  (.interrupt (Thread/currentThread))
                  true))
      (on-timeout)
      (.shutdownNow executor))))
