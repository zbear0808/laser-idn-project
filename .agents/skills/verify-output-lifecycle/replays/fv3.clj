(ns replays.fv3
  "FV3 (NoLoopCallAfterClose, P2a): a frame the provider built before Stop
   goes to :send-frame! after the session's :close!, once the join gave up:
   interrupted (replay), or run out (replay-timeout)."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV3, NoLoopCallAfterClose (10 steps): the frame provider holds the loop past :343, the join is interrupted")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {})
        e (r/engine rec (fn [] (when @armed (r/hold! h)) r/lit-frame) 5)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/until! #(<= 2 (count @(:calls rec))) 5000)
    (r/log t0 "1-3. OpenSeesRunning, OpenReturns, OpenRechecks")
    (reset! armed true)
    (r/entered! h)
    (r/log t0 "4. LoopSeesRunning: the loop passed :343 and is in the frame provider")
    (let [stopper (r/stopper! e)]
      (r/until! #(not (se/running? e)) 2000)
      (r/log t0 "5-6. StopSetsDeadline, StopClearsRunning")
      (r/pause! 20)
      (.interrupt stopper)
      (r/log t0 "7. JoinInterrupted")
      (r/until! #(r/closed? rec) 2000)
      (r/log t0 "8-9. CloseClearsSession, DriverClose")
      (r/release! h)
      (r/pause! 300)
      (r/log t0 "10. SendLit: the provider returned")
      (r/report t0 rec e))))

(defn replay-timeout []
  (println "\n== FV3 by timeout, no interrupt: the frame provider takes 1.3 s, longer than STOP_JOIN_MS")
  (let [armed (atom false)
        rec (rd/recording-driver {})
        e (r/engine rec (fn [] (when (compare-and-set! armed true false) (r/pause! 1300)) r/lit-frame) 60)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 3)
    (reset! armed true)
    (r/pause! 50)
    (r/log t0 "4. LoopSeesRunning: the provider is in its 1.3 s call; Stop")
    (let [stopper (r/stopper! e)]
      (.join stopper 3000)
      (r/log t0 "StopSetsDeadline, StopClearsRunning, PassCutoff, PassDeadline, JoinTimesOut, CloseClearsSession, DriverClose: stop-all! returned")
      (r/pause! 600)
      (r/log t0 "SendLit: the provider returned")
      (r/report t0 rec e))))
