(ns replays.fv4
  "FV4 (NoTailCallAfterClose, P2b): a tail [] after :close!, the stop's join
   interrupted between the tail's in-time? and its send."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV4, NoTailCallAfterClose (14 steps): held between the tail's in-time? and its send, the join is interrupted")
  (let [h (r/hold)
        rec (rd/recording-driver {})
        e (r/engine rec (constantly r/lit-frame) 5)
        dark-frame! @#'se/dark-frame!
        t0 (System/nanoTime)]
    (with-redefs-fn {#'se/dark-frame! (fn [& args] (r/hold! h) (apply dark-frame! args))}
      (fn []
        (se/start! e)
        (r/streaming! rec 2)
        (r/log t0 "1-6. open, LoopSeesRunning, SendLit, SendReturns")
        (let [stopper (r/stopper! e)]
          (r/entered! h)
          (r/log t0 "7-10. StopSetsDeadline, StopClearsRunning, LoopEnds, TailInTime: in-time? was true, dark-frame! not yet run")
          (.interrupt stopper)
          (r/log t0 "11. JoinInterrupted")
          (r/until! #(r/closed? rec) 2000)
          (r/log t0 "12-13. CloseClearsSession, DriverClose")
          (r/release! h)
          (r/pause! 300)
          (r/log t0 "14. SendDark")
          (r/report t0 rec e))))))
