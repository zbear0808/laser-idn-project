(ns replays.fv5
  "FV5 (NoStatusAfterClose, P2c): :status after :close!, the poll having read
   :session and @running? before Stop's CAS (real-peers F1)."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn status-thread-hold [h]
  (let [with-loader driver/with-loader]
    (fn [d f]
      (when (= "output-status" (.getName (Thread/currentThread))) (r/hold! h))
      (with-loader d f))))

(defn replay []
  (println "\n== FV5, NoStatusAfterClose (9 steps): :open returns, status reads the session, Stop, the thread closes it itself")
  (let [h-open (r/hold)
        h-status (r/hold)
        h-stream (r/hold)
        rec (rd/recording-driver {:on-open (fn [_ _ _] (r/hold! h-open)) :status (fn [_] {:level :ok})})
        e (r/engine rec (constantly r/lit-frame) 5)
        t0 (System/nanoTime)
        stream-thread (atom nil)]
    (set-validator! (:stats e) (fn [s]
                                 (when (and (identical? @stream-thread (Thread/currentThread))
                                            (:last-attempt-ns s) @(:session e))
                                   (r/hold! h-stream))
                                 true))
    (with-redefs-fn {#'driver/with-loader (status-thread-hold h-status)}
      (fn []
        (se/start! e)
        (reset! stream-thread @(:thread e))
        (r/entered! h-open)
        (r/log t0 "1. OpenSeesRunning: :open entered")
        (r/release! h-open)
        (r/entered! h-stream)
        (r/log t0 "2. OpenReturns: :session holds it; the thread is held before open-session!'s second @running?")
        (let [status (r/named-thread "output-status" #(se/poll-driver-status! e))]
          (r/entered! h-status)
          (r/log t0 "4-5. StatusReadsSession, StatusSeesRunning: held before :status")
          (let [stopper (r/stopper! e)]
            (r/until! #(not (se/running? e)) 2000)
            (r/log t0 "3, 6. StopSetsDeadline, StopClearsRunning (3 commutes with 4-5: neither reads what the other writes)")
            (r/release! h-stream)
            (r/until! #(r/closed? rec) 2000)
            (r/log t0 "7-8. OpenRechecks: @running? false, CAS :session to nil, close-session!; DriverClose")
            (r/release! h-status)
            (.join status 2000)
            (.join stopper 3000)
            (r/log t0 "9. StatusCall")
            (r/report t0 rec e)))))))
