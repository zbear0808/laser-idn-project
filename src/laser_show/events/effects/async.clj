(ns laser-show.events.effects.async
  "One way for an effect to work off the event thread. submit! runs a
   task's :work on the effects pool or on the FX thread, then dispatches
   the event :done makes of its result, or the one :failed makes of its
   throw, and logs whatever goes wrong on the way, with the throwable. The
   only namespace outside the views that calls Platform/runLater."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.worker :as worker])
  (:import [java.util.concurrent Callable ExecutorService Executors]
           [javafx.application Platform]))

(defonce ^{:private true}
  pool
  (delay (Executors/newCachedThreadPool (worker/daemon-factory "laser-show-effects"))))

(defn- hand-off!
  [^Runnable f]
  (Platform/runLater f))

(defn- event-of
  [task make x]
  (try
    {:event (when make (make x))}
    (catch Throwable t
      (log/error t "Effect" task "couldn't make its event")
      {:thrown t})))

(defn- send!
  [dispatch task make x]
  (let [{:keys [event] :as made} (event-of task make x)]
    (if (or (contains? made :thrown) (nil? event))
      made
      (try
        (dispatch event)
        made
        (catch Throwable t
          (log/error t "Effect" task "couldn't dispatch" (:event/type event))
          {:thrown t})))))

(defn- failed!
  [dispatch {:keys [task failed level message]} ^Throwable t]
  (log/log level t message)
  (send! dispatch task failed t))

(defn- run-task
  [dispatch {:keys [task work done] :as job}]
  (let [[ok? x] (try
                  [true (work)]
                  (catch Throwable t
                    [false t]))]
    (if ok?
      (send! dispatch task done x)
      (failed! dispatch job x))))

(defn- result
  [{:keys [event thrown]}]
  (if thrown
    (throw thrown)
    event))

(defn submit!
  "Runs task {:task :on :work :done :failed :level :message} off the event
   thread, then dispatches (done value), or logs a throw at :level and
   dispatches (failed t); nil dispatches nothing. :pool returns the Future."
  [dispatch {:keys [on] :as task}]
  (case on
    :pool (.submit ^ExecutorService @pool ^Callable (bound-fn* #(result (run-task dispatch task))))
    :fx (do (try
              (hand-off! #(run-task dispatch task))
              (catch Throwable t
                (failed! dispatch task t)))
            nil)))
