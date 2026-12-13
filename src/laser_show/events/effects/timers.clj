(ns laser-show.events.effects.timers
  "The one scheduler of the effects: schedule! runs a task once, after its
   delay, on one daemon thread, laser-show-timers. :dispatch-later and the
   gesture alarm (:history/gesture-alarm) set their timers through it, and a
   test replaces it with a recorder.

   A timer fires once, never before its delay. A pending :dispatch-later
   isn't cancelled when its app stops: what it dispatches then is dropped by
   the retired app instance (events.core/instance-handler). The gesture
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
  "The :dispatch-later effect: value is {:event e :delay-ms ms}, or a vector
   of them; each event is dispatched once through dispatch, ms from now, on
   the timer thread. An entry whose :delay-ms isn't a number throws here, on
   the calling thread, before any timer is set."
  [value dispatch]
  (let [entries (if (map? value) [value] value)]
    (doseq [{:keys [delay-ms] :as entry} entries]
      (when-not (number? delay-ms)
        (throw (ex-info ":dispatch-later needs a number :delay-ms" {:entry entry}))))
    (doseq [{:keys [event delay-ms]} entries]
      (schedule! delay-ms #(dispatch event)))))

(defonce ^{:private true}
  !gesture-alarm
  (atom nil))

(defn effect-gesture-alarm
  "The :history/gesture-alarm effect: cancel the open press's wake-up when
   :cancel-id names its gesture, and with :arm {:gesture-id :delay-ms} set
   the next one, in its place; when it fires it dispatches
   :history/gesture-timeout with that :history/gesture-id. One wake-up at a
   time: one that was replaced or cancelled sends nothing."
  [{:keys [cancel-id arm]} dispatch]
  (when (some? cancel-id)
    (let [[old _] (swap-vals! !gesture-alarm #(if (= cancel-id (:gesture-id %)) nil %))]
      (when (and (= cancel-id (:gesture-id old)) (:cancel old))
        ((:cancel old)))))
  (when-let [{:keys [gesture-id delay-ms]} arm]
    (let [token (Object.)
          wake (fn []
                 (let [[old _] (swap-vals! !gesture-alarm #(if (identical? token (:token %)) nil %))]
                   (when (identical? token (:token old))
                     (dispatch {:event/type :history/gesture-timeout :history/gesture-id gesture-id}))))
          [old _] (swap-vals! !gesture-alarm (constantly {:gesture-id gesture-id :token token}))
          _ (when-let [cancel (:cancel old)] (cancel))
          cancel (schedule! delay-ms wake)
          kept (swap! !gesture-alarm #(if (identical? token (:token %)) (assoc % :cancel cancel) %))]
      (when-not (identical? token (:token kept))
        (cancel)))))

(defn dispose-gesture-alarm!
  "Cancel the armed wake-up, if any: app/stop! retires it with its app."
  []
  (let [[old _] (reset-vals! !gesture-alarm nil)]
    (when-let [cancel (:cancel old)]
      (cancel))))
