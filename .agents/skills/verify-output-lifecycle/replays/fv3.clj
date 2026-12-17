(ns replays.fv3
  "FV3 (NoLoopCallAfterClose, P2a): a loop :ready? throws, and its :on-error
   runs past Stop's deadline; the join runs out, the session is closed, and
   recover! then sends its [] to the closed session. The lit path FV3 first
   named (a frame built before Stop, sent after the close) is closed by
   send-provided!'s @running? before the send."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV3, NoLoopCallAfterClose (16 steps): a :ready? throws, its :on-error outlasts STOP_JOIN_MS, then the recovery []")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {:ready (constantly true) :fail-ready? (fn [_] @armed)})
        on-error (:on-error (:driver rec))
        driver (assoc (:driver rec) :on-error (fn [session ex]
                                                (on-error session ex)
                                                (when (compare-and-set! armed true false)
                                                  (deliver (:entered h) (System/nanoTime))
                                                  (r/pause! 1300))))
        e (se/create-driver-engine driver {} (constantly r/lit-frame) :id :test/recording :fps 60)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 3)
    (reset! armed true)
    (r/entered! h)
    (r/log t0 "1-7. open, LoopSeesRunning, LoopReady, LoopReadyThrows, OnError: :on-error entered, 1.3 s long")
    (let [stopper (r/stopper! e)]
      (.join stopper 3000)
      (r/log t0 "8-11, 13-15. StopSetsDeadline, StopClearsRunning, PassCutoff, PassDeadline, JoinTimesOut, CloseClearsSession, DriverClose: stop-all! returned")
      (r/pause! 500)
      (r/log t0 "12, 16. OnErrorReturns, SendRecovery (12 commutes with 13-15)")
      (r/report t0 rec e))))
