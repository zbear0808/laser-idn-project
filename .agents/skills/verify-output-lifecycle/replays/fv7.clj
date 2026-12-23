(ns replays.fv7
  "FV7 (NothingRunsAfterDrain, P3a, H5): drain! returns while an engine runs.
   The model holds: this needs the lifecycle thread stalled between register!
   and se/start! for all of drain!'s waits, and the hold on se/start! is that stall."
  (:require [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-runtime :as rt]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn- drain-returns-with-engine-running [variant]
  (println (str "\n== FV7, NothingRunsAfterDrain (" (if (= variant :printed) "se/start! before drain!'s swap!" "se/start! after drain! returned")
                "): the lifecycle thread held before se/start! through drain! 0"))
  (let [h-start (r/hold)
        h-started (r/hold)
        h-dissoc (r/hold)
        rec (rd/recording-driver {:id :test/rt})
        start! se/start!
        stop-all! se/stop-all!
        t0 (System/nanoTime)
        engines (atom [])]
    (driver/register! (:driver rec))
    (rt/open!)
    (with-redefs [me/create-engine-for-projector (fn [id _]
                                                   (let [e (se/create-driver-engine (:driver rec) {} (constantly r/lit-frame) :id id :fps 5)]
                                                     (swap! engines conj e)
                                                     e))
                  se/start! (fn [e & more] (r/hold! h-start) (let [x (apply start! e more)] (when (= variant :printed) (r/hold! h-started)) x))
                  se/stop-all! (fn [es]
                                 (let [x (stop-all! es)]
                                   (when (and (= variant :printed) (= "drainer" (.getName (Thread/currentThread))))
                                     (r/hold! h-dissoc))
                                   x))]
      (rt/submit-sync! {:rt {:name "RT" :driver :test/rt :driver-config {} :enabled? true}})
      (r/entered! h-start)
      (r/log t0 "SyncSeesOpen, RegisterEngine: registry" (pr-str (keys (rt/registry))) "; the lifecycle thread is held before se/start!")
      (let [returned (promise)]
        (r/named-thread "drainer" #(do (rt/drain! 0) (deliver returned (System/nanoTime))))
        (r/log t0 "DrainCloses, DrainWaitGivesUp twice: drain! 0 (0 ms, then CLOSE_MS: the stall)")
        (if (= variant :printed)
          (do (r/entered! h-dissoc)
              (r/log t0 "DrainStops, StopEnginesFinds, StopAllCas: stop-all! returned (running? false, so nothing stopped); held before the swap!")
              (r/release! h-start)
              (r/entered! h-started)
              (r/log t0 "StartEngine: se/start! returned, running?" (pr-str (mapv se/running? @engines)) "; held before ClosedRecheck")
              (r/release! h-dissoc)
              (deref returned 5000 nil)
              (r/log t0 "StopEnginesDissoc: drain! returned; registry" (pr-str (keys (rt/registry)))
                     "running?" (pr-str (mapv se/running? @engines)))
              (r/pause! 300)
              (r/log t0 "after: sends so far" (count (r/sends rec)))
              (r/release! h-started)
              (r/pause! 100)
              (r/log t0 "the lifecycle thread's ClosedRecheck then stop-engines! [id]: registry" (pr-str (keys (rt/registry)))
                     "running?" (pr-str (mapv se/running? @engines))))
          (do (deref returned 5000 nil)
              (r/log t0 "DrainStops … StopEnginesDissoc: drain! returned with registry" (pr-str (keys (rt/registry))))
              (r/release! h-start)
              (r/until! #(some se/running? @engines) 2000)
              (r/log t0 "StartEngine after drain! returned; running?" (pr-str (mapv se/running? @engines)))))
        (r/pause! 1500)
        (r/log t0 "1.5 s later: registry" (pr-str (keys (rt/registry))) "running?" (pr-str (mapv se/running? @engines))
               "sends so far" (count (r/sends rec)))
        (run! #(stop-all! [%]) @engines)
        (rt/open!)
        (driver/unregister! :test/rt)
        (r/report t0 rec (first @engines))))))

(defn replay [] (drain-returns-with-engine-running :printed))

(defn replay-late [] (drain-returns-with-engine-running :late))
