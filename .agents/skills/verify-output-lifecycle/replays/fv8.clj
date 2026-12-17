(ns replays.fv8
  "FV8 (DarkAfterPacedTail, P1): a device-paced driver whose :ready? says no
   through the dark tail: the tail ends with no [] before a plain Stop's
   close, with no stuck call and no interrupt."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV8, DarkAfterPacedTail (20 steps): a paced driver's :ready? turns false before a plain stop-all!")
  (let [ready (atom true)
        rec (rd/recording-driver {:ready (fn [] @ready)})
        e (r/engine rec (constantly r/lit-frame) 60)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 3)
    (r/log t0 "1-9. open, LoopSeesRunning, LoopReady, LoopReadyReturns, SendSeesRunning, SendLit, SendReturns: lit frames; now :ready? says no")
    (reset! ready false)
    (let [stopper (r/stopper! e)
          thread ^Thread @(:thread e)]
      (.join stopper 3000)
      (r/log t0 "10-20. Stop, LoopEnds, TailInTime, DarkReady, DarkReadyReturns false, TailEnds, JoinEnds, CloseClearsSession, DriverClose; the thread alive at close:"
             (.isAlive thread))
      (r/report t0 rec e))))
