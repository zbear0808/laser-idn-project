(ns replays.fv7
  "FV7 (NothingRunsAfterDrain, P3a, H5): drain! returned while an engine ran,
   when the lifecycle thread stalled between register! and se/start! for all of
   drain!'s waits; the hold on se/start! is that stall. Fixed: register-and-start!
   registers and starts under the runtime's lock, so drain! waits there for the
   start and then stops what it started: both variants print running? [false]."
  (:require [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-runtime :as rt]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [replays.support :as r]))

(defn- drain-returns-with-engine-running [variant]
  (println (str "\n== FV7, NothingRunsAfterDrain (" (if (= variant :printed) "se/start! before drain!'s swap!" "se/start! after drain! would have returned")
                "): the lifecycle thread held in se/start! through drain! 0"))
  (let [h-start (r/hold)
        h-started (r/hold)
        h-dissoc (r/hold)
        rec (rd/recording-driver {:id :test/rt})
        start! se/start!
        stop-all! se/stop-all!
        t0 (System/nanoTime)
        engines (atom [])
        drain-state #(str "registry " (pr-str (keys (rt/registry))) " running? " (pr-str (mapv se/running? @engines)))]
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
      (r/log t0 "SyncSeesOpen, RegisterAndStart: registry" (pr-str (keys (rt/registry))) "; the lifecycle thread is held in se/start!, under the runtime's lock")
      (let [returned (promise)]
        (r/named-thread "drainer" #(do (rt/drain! 0) (deliver returned (System/nanoTime))))
        (if (= variant :printed)
          (do (if (deref (:entered h-dissoc) 1000 nil)
                (r/log t0 "DrainCloses, DrainWaitGivesUp twice, DrainStops: stop-all! returned (running? false, so nothing stopped); held before the swap!")
                (r/log t0 "after 1 s drain! hasn't reached its stop-all!: DrainCloses waits on the lock"))
              (r/release! h-start)
              (r/entered! h-started)
              (r/log t0 "RegisterAndStart: se/start! returned, running?" (pr-str (mapv se/running? @engines)) "; held before the lock is released")
              (r/release! h-dissoc)
              (if (deref returned 1000 nil)
                (r/log t0 "StopEnginesDissoc: drain! returned;" (drain-state))
                (r/log t0 "after 1 s drain! hasn't returned: the start still holds the lock"))
              (r/pause! 300)
              (r/log t0 "after: sends so far" (count (r/sends rec)))
              (r/release! h-started)
              (deref returned 5000 nil)
              (r/log t0 "the start released the lock, and drain! has returned:" (drain-state)))
          (do (if (deref returned 1000 nil)
                (r/log t0 "DrainStops … StopEnginesDissoc: drain! returned with registry" (pr-str (keys (rt/registry))))
                (r/log t0 "after 1 s drain! hasn't returned: DrainCloses waits on the lock"))
              (r/release! h-start)
              (deref returned 5000 nil)
              (r/log t0 "se/start! returned, and drain! has returned:" (drain-state))))
        (r/pause! 1500)
        (r/log t0 "1.5 s later:" (drain-state) "sends so far" (count (r/sends rec)))
        (run! #(stop-all! [%]) @engines)
        (rt/open!)
        (driver/unregister! :test/rt)
        (r/report t0 rec (first @engines))))))

(defn replay [] (drain-returns-with-engine-running :printed))

(defn replay-late [] (drain-returns-with-engine-running :late))
