(ns replays.fv11
  "FV11 (NoSessionInfoAfterClose, C-3): :open returns while Stop's join runs
   out; open-session! has set :session, so stop-all!'s close! closes it, and
   the :session-info open-session! asks next runs on the closed session."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== FV11, NoSessionInfoAfterClose (10 steps): :open across Stop, the close before :session-info")
  (let [h-open (r/hold)
        h-info (r/hold)
        rec (rd/recording-driver {:on-open (fn [_ _ _] (r/hold! h-open))
                                  :fifo {:capacity 4096 :scan-rate 30000}
                                  :session-info {:scan-rate 30000}})
        info (:session-info (:driver rec))
        driver (assoc (:driver rec) :session-info (fn [session] (r/hold! h-info) (info session)))
        e (se/create-driver-engine driver {} (fn [_] r/lit-frame) :id :test/recording :fps 60
                                   :lead-ms-of (constantly 30))
        t0 (System/nanoTime)]
    (se/start! e)
    (r/entered! h-open)
    (r/log t0 "1. OpenSeesRunning: :open entered and is held")
    (let [stopper (r/stopper! e)]
      (r/until! #(not (se/running? e)) 2000)
      (r/log t0 "2-3. StopSetsDeadline, StopClearsRunning")
      (r/release! h-open)
      (r/entered! h-info)
      (r/log t0 "6. OpenReturns: :session holds it; held before :session-info (4-5, the deadline, come while the join waits)")
      (r/until! #(r/closed? rec) 3000)
      (r/log t0 "7-9. JoinTimesOut, CloseClearsSession, DriverClose")
      (r/release! h-info)
      (.join stopper 3000)
      (r/pause! 100)
      (r/log t0 "10. SessionInfoCall")
      (r/report t0 rec e))))
