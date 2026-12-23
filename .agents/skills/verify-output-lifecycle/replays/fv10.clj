(ns replays.fv10
  "FV10 (DarkAfterSendThrew, P1 by C-13's text): a loop send under way at
   Stop throws after the CAS; last-threw skips the tail. C-13 exempts only a
   tail send that throws; the recording driver's send-threw? exempts any."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn- c13-text [rec]
  (let [before-close (take-while #(not= :close (first %)) @(:calls rec))
        last-send (last (filter #(= :send (first %)) before-close))]
    (if (and (r/closed? rec) last-send (pos? (long (second last-send))))
      "C-13 as written: closed after a lit frame with no [] (a loop send threw, not a tail send)"
      "C-13 as written: kept")))

(defn replay []
  (println "\n== FV10, DarkAfterSendThrew (13 steps): a lit send held across Stop's CAS, then it throws")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {:result (fn [frame]
                                            (when (and @armed (pos? (count frame)))
                                              (r/hold! h)
                                              (throw (ex-info "replay: the send fails after Stop" {}))))})
        e (r/engine rec (constantly r/lit-frame) 5)
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 2)
    (reset! armed true)
    (r/entered! h)
    (r/log t0 "1-6. OpenSeesRunning, OpenReturns, OpenRechecks, LoopSeesRunning, SendSeesRunning, SendLit: held in :send-frame!")
    (let [stopper (r/stopper! e)]
      (r/until! #(not (se/running? e)) 2000)
      (r/log t0 "7-8. StopSetsDeadline, StopClearsRunning")
      (r/release! h)
      (.join stopper 3000)
      (r/log t0 "9-13. SendThrows, LoopEnds (last-threw: no tail), JoinEnds, CloseClearsSession, DriverClose")
      (r/report t0 rec e)
      (r/log t0 (c13-text rec)))))
