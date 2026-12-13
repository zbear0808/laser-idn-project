(ns laser-show.test-support.devices-kit
  "Device test helpers: a call on an interrupted thread, and the threads,
   sockets and engines app state must never hold."
  (:require [laser-show.state.core :as state])
  (:import [java.net DatagramSocket]))

(defn on-interrupted-thread
  "(f) on a new thread, interrupted :before the call, :during it (10 ms in)
   or never (nil). {:value :thrown :interrupted?}, the flag read once f and
   the interrupt are both done; :timed-out past timeout-ms."
  [f interrupt timeout-ms]
  (let [entered (promise)
        sent (promise)
        done (promise)
        t (doto (Thread. ^Runnable
                         (fn []
                           (when (= :before interrupt) (.interrupt (Thread/currentThread)))
                           (deliver entered true)
                           (let [r (try {:value (f)} (catch Throwable e {:thrown e}))]
                             (while (and (= :during interrupt) (not (realized? sent)))
                               (Thread/onSpinWait))
                             (deliver done (assoc r :interrupted? (Thread/interrupted)))))
                         "interrupted-call")
            (.start))]
    (when (= :during interrupt)
      @entered
      (Thread/sleep 10)
      (.interrupt t)
      (deliver sent true))
    (deref done timeout-ms :timed-out)))

(defn live-objects
  "The threads, sockets and engines (maps with a :frame-provider) in app state."
  []
  (filter #(or (instance? Thread %)
               (instance? DatagramSocket %)
               (and (map? %) (contains? % :frame-provider)))
          (tree-seq coll? seq (state/get-raw-state))))
