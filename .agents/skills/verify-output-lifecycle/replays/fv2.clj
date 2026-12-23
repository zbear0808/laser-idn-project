(ns replays.fv2
  "FV2 (DarkTailOfThree, P1b only): the tail's first [] is stuck across the
   cutoff, so one [] goes where the recording driver wants three."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV2, DarkTailOfThree (18 steps): the tail's first [] stuck across the cutoff")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {:result (fn [frame] (when (and @armed (zero? (count frame))) (r/hold! h)) nil)})
        e (r/engine rec (constantly r/lit-frame) 5)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 2)
    (r/log t0 "1-8. open, LoopSeesRunning, SendSeesRunning, SendLit, SendReturns")
    (reset! armed true)
    (let [stopper (r/stopper! e)]
      (r/entered! h)
      (r/log t0 "9-12. StopSetsDeadline, StopClearsRunning, LoopEnds, TailInTime, SendDark: the first [] entered and is stuck")
      (let [deadline (long @(:stop-deadline e))
            cutoff (- deadline (quot (long (* 1e9 (/ 1 5))) 4))]
        (r/until! #(>= (System/nanoTime) (+ cutoff 10000000)) 3000)
        (r/log t0 "13. PassCutoff: now is" (long (/ (- deadline (System/nanoTime)) 1e6)) "ms before the deadline")
        (r/release! h)
        (.join stopper 3000)
        (r/log t0 "14-18. SendDarkReturns, TailEnds (in-time? false), JoinEnds, CloseClearsSession, DriverClose")
        (r/report t0 rec e)))))
