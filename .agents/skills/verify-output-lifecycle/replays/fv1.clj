(ns replays.fv1
  "FV1 (DarkAfterLateFrame, P1): a lit send that returns between the dark
   tail's cutoff and the stop's deadline leaves no [] before the close."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV1, DarkAfterLateFrame (16 steps): a lit send stuck across the cutoff, released inside the late margin before the deadline")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {:result (fn [frame] (when (and @armed (pos? (count frame))) (r/hold! h)) nil)})
        e (r/engine rec (constantly r/lit-frame) 5)
        t0 (System/nanoTime)
        close-at (atom nil)]
    (se/start! e)
    (r/streaming! rec 2)
    (r/log t0 "1-4. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning: streaming")
    (reset! armed true)
    (r/entered! h)
    (r/log t0 "5-6. SendSeesRunning, SendLit: a lit :send-frame! entered and is stuck")
    (let [stopper (r/stopper! e)]
      (r/until! #(not (se/running? e)) 2000)
      (r/log t0 "7-8. StopSetsDeadline, StopClearsRunning")
      (let [deadline (long @(:stop-deadline e))
            cutoff (- deadline (quot (long (* 1e9 (/ 1 5))) 4))
            release-at (- deadline 1000000)]
        (r/until! #(>= (System/nanoTime) release-at) 3000)
        (r/log t0 "9. PassCutoff: now is" (long (/ (- deadline (System/nanoTime)) 1e6)) "ms before the deadline")
        (add-watch (:session e) ::close (fn [_ _ old new] (when (and old (nil? new)) (reset! close-at (System/nanoTime)))))
        (r/release! h)
        (r/log t0 "10. SendReturns")
        (.join stopper 3000)
        (r/log t0 "11-15. LoopEnds, TailEnds, JoinEnds, CloseClearsSession, DriverClose: the session closed"
               (long (/ (- deadline (long @close-at)) 1e6)) "ms before the deadline (the join didn't give up)")
        (r/report t0 rec e)))))
