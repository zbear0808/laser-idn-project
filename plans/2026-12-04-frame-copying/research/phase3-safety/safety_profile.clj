;; Allocation profiles of today's safety stage (apply-safety) on (b) the
;; realistic Laser 2 frames under its limit and (c) the scorecard's circle
;; under its blocked zone, summarised by plans/…/probes/profile_summary.clj.
;; Run from the worktree's root (EA off for every site, or drop the -J flags):
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -M:mac-arm:dev -i scratch/safety_profile.clj
(System/setProperty "clj-async-profiler.output-dir" "./debug-output/profiling")
(System/setProperty "probe.repl" "true")
(load-file "scratch/safety_bytes.clj")
(load-file "plans/2026-12-04-frame-copying/probes/profile_summary.clj")
(ns perf.safety-profile
  (:require [clj-async-profiler.core :as prof]
            [laser-show.animation.safety :as safety]))
(alias 'sb 'perf.safety-bytes)
(alias 'ps 'perf.profile-summary)

(defn- latest-txt []
  (->> (file-seq (java.io.File. "debug-output/profiling"))
       (filter #(re-find #"collapsed.*\.txt$|\.txt$" (.getName ^java.io.File %)))
       (sort-by #(.lastModified ^java.io.File %))
       last))

(defn- profile! [label frames zone n]
  (let [s (safety/normalize zone)
        fv (vec frames)
        c (count fv)]
    (dotimes [i 3000] (safety/apply-safety s (fv (mod i c))))
    (prof/profile {:event :alloc}
                  (dotimes [i n] (safety/apply-safety s (fv (mod i c)))))
    (let [f (latest-txt)]
      (println "\n#####" label (str f))
      (ps/print-summary (str f) 25))))

(println (perf.scenarios/machine))
(let [cap (sb/capture-realistic 120)
      l2 (mapv second (:p2 cap))
      l2-zone (first (first (:p2 cap)))]
  (profile! "(b) realistic Laser 2 frames, its limit" l2 l2-zone 20000)
  (profile! "(c) the scorecard's circle, its blocked zone" [(sb/circle-frame 1000)]
            {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.3 -1.0 0.3 -0.5]]} 10000))

(flush)
(shutdown-agents)
(System/exit 0)
