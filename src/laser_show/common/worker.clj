(ns laser-show.common.worker
  "Named daemon threads, and a worker's lifecycle as fns over its owner's
   runtime {:state :idle|:open|:closed :generation n :executor}: :idle until the
   first request, :closed from close! until open!; n counts close!s, so an old
   request isn't current?. The owner keeps its lock and calls these under it."
  (:require [laser-show.common.timing :as timing])
  (:import [java.util.concurrent ExecutorService ThreadFactory TimeUnit]))

(defn daemon-thread
  "An unstarted daemon Thread named thread-name that runs r."
  ^Thread [thread-name ^Runnable r]
  (doto (Thread. r ^String thread-name)
    (.setDaemon true)))

(defn daemon-factory
  "A ThreadFactory whose threads are daemons named thread-name."
  ^ThreadFactory [thread-name]
  (reify ThreadFactory
    (newThread [_ r]
      (daemon-thread thread-name r))))

(defn join-fully
  "Waits up to ms for thread to end whatever the interrupt status (an
   interrupt before or during doesn't cut it short, and is set again after)."
  [^Thread thread ms]
  (let [deadline (+ (System/nanoTime) (timing/ms->nanos (long ms)))]
    (loop [interrupted? (Thread/interrupted)]
      (let [left-ms (timing/nanos->ms (- deadline (System/nanoTime)))]
        (if (and (pos? left-ms) (.isAlive thread))
          (recur (boolean (or (try (.join thread left-ms) false
                                   (catch InterruptedException _ true))
                              interrupted?)))
          (when interrupted?
            (.interrupt (Thread/currentThread))))))))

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
  "Runs (f generation executor) on the worker with the caller's bindings,
   opening an :idle runtime with (make-executor) first. Under the owner's lock,
   after refusing a closed one. True."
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
  "Refuses later requests until open!, and makes earlier ones not current?:
   the runtime as it was, with the executor to stop. Under the owner's lock."
  [!runtime]
  (let [old @!runtime]
    (reset! !runtime {:state :closed :generation (inc (:generation old))})
    old))

(defn stop!
  "Shuts executor down (nil: nothing), giving its tasks timeout-ms, then
   (on-timeout) and an interrupt. An interrupt of the caller ends the wait at
   once (no on-timeout), the flag set again; never throws."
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
