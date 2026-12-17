(ns replays.fv4
  "FV4 (NoTailCallAfterClose, P2b): a device-paced driver's tail :ready?
   outlasts Stop's deadline; the join runs out, the session is closed, and
   the :ready? then says yes: dark-frame! sends its [] to the closed session."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV4, NoTailCallAfterClose (21 steps): the tail's :ready? outlasts STOP_JOIN_MS, then says yes")
  (let [e-ref (atom nil)
        slow (atom true)
        rec (rd/recording-driver {:ready (fn []
                                           (when (and @e-ref (not (se/running? @e-ref)) (compare-and-set! slow true false))
                                             (r/pause! 1300))
                                           true)})
        e (reset! e-ref (r/engine rec (constantly r/lit-frame) 60))
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 3)
    (r/log t0 "1-9. open, LoopSeesRunning, LoopReady, LoopReadyReturns, SendSeesRunning, SendLit, SendReturns")
    (let [stopper (r/stopper! e)]
      (.join stopper 3000)
      (r/log t0 "10-14, 15-16, 18-20. Stop, LoopEnds, TailInTime, DarkReady (1.3 s), PassCutoff, PassDeadline, JoinTimesOut, CloseClearsSession, DriverClose: stop-all! returned")
      (r/pause! 500)
      (r/log t0 "17, 21. DarkReadyReturns true, SendDark")
      (r/report t0 rec e))))
