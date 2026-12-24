(ns laser-show.events.effects.timers
  "The one scheduler of the effects: schedule! runs a task once, never
   before its delay, on the daemon thread laser-show-timers (a test replaces
   it). :dispatch-later and the gesture alarm use it. A pending :dispatch-later
   outlives its app (the retired instance drops what it sends); the gesture
   alarm is cancelled (dispose-gesture-alarm!)."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.worker :as worker])
  (:import [java.util.concurrent Executors ScheduledExecutorService ScheduledFuture TimeUnit]))

(defonce ^{:private true}
  executor
  (delay (Executors/newSingleThreadScheduledExecutor
          (worker/daemon-factory "laser-show-timers"))))

(defn schedule!
  "Run (f) once, (max 0 delay-ms) from now, with the caller's bindings, on
   the timer thread, made on first use. A throw in f is logged at ERROR, and
   the thread goes on to the next timer. Returns a fn that cancels it."
  [delay-ms f]
  (let [task (bound-fn* (fn []
                          (try
                            (f)
                            (catch Throwable t
                              (log/error t "A timer's task failed")))))
        ^ScheduledFuture pending (.schedule ^ScheduledExecutorService @executor
                                            ^Runnable task
                                            (long (max 0 delay-ms))
                                            TimeUnit/MILLISECONDS)]
    #(.cancel pending false)))

(defn effect-dispatch-later
  "The :dispatch-later effect: {:event e :delay-ms ms}, or a vector of them,
   each dispatched once ms from now on the timer thread."
  [value dispatch]
  (doseq [{:keys [event delay-ms]} (if (map? value) [value] value)]
    (schedule! delay-ms #(dispatch event))))

(defonce ^{:private true}
  !gesture-alarm
  (atom nil))

(defn effect-gesture-alarm
  "The :history/gesture-alarm effect: cancels the open press's wake-up when
   :cancel-id names it and, with :arm {:gesture-id :delay-ms}, sets the next,
   which dispatches :history/gesture-timeout. One at a time."
  [{:keys [cancel-id arm]} dispatch]
  (when (some? cancel-id)
    (let [[old _] (swap-vals! !gesture-alarm #(if (= cancel-id (:gesture-id %)) nil %))]
      (when (= cancel-id (:gesture-id old))
        ((:cancel old)))))
  (when-let [{:keys [gesture-id delay-ms]} arm]
    (let [wake #(dispatch {:event/type :history/gesture-timeout :history/gesture-id gesture-id})
          [old _] (reset-vals! !gesture-alarm {:gesture-id gesture-id :cancel (schedule! delay-ms wake)})]
      (when-let [cancel (:cancel old)]
        (cancel)))))

(defn dispose-gesture-alarm!
  "Cancel the armed wake-up, if any: app/stop! retires it with its app."
  []
  (let [[old _] (reset-vals! !gesture-alarm nil)]
    (when-let [cancel (:cancel old)]
      (cancel))))
