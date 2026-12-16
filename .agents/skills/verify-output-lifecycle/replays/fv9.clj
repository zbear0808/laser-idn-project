(ns replays.fv9
  "FV9 (DarkAfterReadyThrew, P1): a loop :ready? under way at Stop throws
   after the CAS; last-threw skips the tail, and the close follows a lit frame."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV9, DarkAfterReadyThrew (15 steps): a paced :ready? held across Stop's CAS, then it throws")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {:ready (fn [] (when @armed (r/hold! h)) true)
                                  :fail-ready? (fn [_] (realized? (:release h)))})
        e (r/engine rec (constantly r/lit-frame) 60)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 3)
    (reset! armed true)
    (r/entered! h)
    (r/log t0 "1-8. open, LoopReady, SendLit, SendReturns, LoopSeesRunning: :ready? entered and is held")
    (let [stopper (r/stopper! e)]
      (r/until! #(not (se/running? e)) 2000)
      (r/log t0 "9-10. StopSetsDeadline, StopClearsRunning")
      (r/release! h)
      (.join stopper 3000)
      (r/log t0 "11-15. LoopReadyThrows, LoopEnds (last-threw: no tail), JoinEnds, CloseClearsSession, DriverClose")
      (r/report t0 rec e))))
