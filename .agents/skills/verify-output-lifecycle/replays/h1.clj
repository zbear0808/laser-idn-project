(ns replays.h1
  "H1, G1's likeliest cause (not shown): a stop whose join is interrupted
   mid-tail; the streaming thread ends before output-close-<id> reaches
   :close!, so the recorder's stand-in for the app giving up misses it."
  (:require [laser-show.backend.streaming-engine :as se]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn replay []
  (println "\n== H1 (G1): the join is interrupted mid-tail; the thread ends before output-close-<id> reaches :close!")
  (let [h-close (r/hold)
        rec (rd/recording-driver {})
        e (r/engine rec (constantly r/lit-frame) 5)
        with-loader driver/with-loader
        t0 (System/nanoTime)]
    (with-redefs-fn {#'driver/with-loader (fn [d f]
                                            (when (.startsWith (.getName (Thread/currentThread)) "output-close-") (r/hold! h-close))
                                            (with-loader d f))}
      (fn []
        (se/start! e)
        (r/streaming! rec 2)
        (let [thread ^Thread @(:thread e)
              stopper (r/stopper! e)]
          (r/log t0 "LoopSeesRunning, SendLit, SendReturns; StopSetsDeadline, StopClearsRunning, LoopEnds")
          (r/until! #(some (fn [[c n]] (and (= :send c) (zero? (long n)))) @(:calls rec)) 2000)
          (r/log t0 "TailInTime, SendDark, SendDarkReturns: one [] went")
          (.interrupt stopper)
          (r/entered! h-close)
          (r/log t0 "JoinInterrupted, CloseClearsSession: output-close-<id> started, held before :close!")
          (.join thread 2000)
          (r/log t0 "TailEnds (in-time? false: :session is nil); the streaming thread ended:" (not (.isAlive thread)))
          (r/release! h-close)
          (r/pause! 100)
          (r/log t0 "DriverClose")
          (r/report t0 rec e))))))
