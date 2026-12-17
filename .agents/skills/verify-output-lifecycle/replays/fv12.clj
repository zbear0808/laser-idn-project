(ns replays.fv12
  "FV12 (DarkAfterBufferStateThrew, P1): a pull loop's :buffer-state under
   way at Stop throws after the CAS; last-threw skips the tail, and the close
   follows a lit frame (FV9 for a buffered driver)."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV12, DarkAfterBufferStateThrew (18 steps): a :buffer-state held across Stop's CAS, then it throws")
  (let [h (r/hold)
        armed (atom false)
        rec (rd/recording-driver {:fifo {:capacity 4096 :scan-rate 30000}
                                  :buffer-state (fn [answer _]
                                                  (when @armed
                                                    (r/hold! h)
                                                    (throw (ex-info "replay: :buffer-state fails after Stop" {})))
                                                  answer)})
        e (se/create-driver-engine (:driver rec) {} (fn [_] r/lit-frame) :id :test/recording :fps 60
                                   :lead-ms-of (constantly 30))
        t0 (System/nanoTime)]
    (se/start! e)
    (r/streaming! rec 3)
    (reset! armed true)
    (r/entered! h)
    (r/log t0 "1-11. open, PullSeesRunning, LoopBufferState, BufferStateReturns, SendSeesRunning, SendLit, SendReturns, PullSeesRunning, LoopBufferState: held in :buffer-state")
    (let [stopper (r/stopper! e)]
      (r/until! #(not (se/running? e)) 2000)
      (r/log t0 "12-13. StopSetsDeadline, StopClearsRunning")
      (r/release! h)
      (.join stopper 3000)
      (r/log t0 "14-18. LoopBufferStateThrows, LoopEnds (last-threw: no tail), JoinEnds, CloseClearsSession, DriverClose")
      (r/report t0 rec e))))
