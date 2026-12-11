;; The busy show (scratch/scenarios.clj busy-state) played tick by tick: every
;; 10th tick of 1,200 (both maps of its Map cycle, 20 seconds), each laser's
;; frame as test-support.rig-shows/digest makes it, composed (compose's frame and
;; regions), sent (the engine's frame, and its fit record) and sanitized
;; (frame-rules/sanitize-frame of the sent one); the preview's master view
;; and ref frames; the cue warnings. Writes scratch/busy-digests.edn, which
;; must be the same file before and after; prints what each laser draws at
;; one tick under each map. From the worktree's root:
;;   clj -M:mac-arm:dev -i scratch/busy_check.clj
(ns perf.busy-check
  (:require [clojure.pprint :as pprint]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.routing.compose :as compose]
            [laser-show.test-support.rig-shows :as legacy]))

(load-file "scratch/scenarios.clj")
(alias 'sc 'perf.scenarios)

(defn- tick-digests [s]
  (let [pids (sc/pids s)
        preview (some-> (:preview s) deref)]
    {:map (get-in s [:routing :map])
     :lasers (into (sorted-map)
                   (for [p pids]
                     (let [c (compose/projector-frame (:cues s) (:routing s) p)
                           sent (#'multi-engine/projector-frame p s)]
                       [p {:composed (some-> c :frame legacy/digest (assoc :regions (:regions c)))
                           :sent (some-> sent legacy/digest)
                           :fit (some-> sent meta :fit pr-str)
                           :sanitized (some-> sent frame-rules/sanitize-frame legacy/digest)}])))
     :preview {:points (legacy/digest (:points preview))
               :ref-frames (into (sorted-map) (map (fn [[k f]] [(pr-str k) (legacy/digest f)])) (:ref-frames preview))}
     :cue-warnings (pr-str (into (sorted-map) (compose/cue-warnings (:cues s) (:routing s))))}))

(defn- summary [i s]
  (println (format "tick %d, map %s:" i (get-in s [:routing :map])))
  (doseq [p (sc/pids s)]
    (let [c (compose/projector-frame (:cues s) (:routing s) p)
          sent (#'multi-engine/projector-frame p s)
          fit (:fit (meta sent))]
      (println (format "  %-4s composed %5s  sent %5s  fit %s" (name p) (count (:frame c)) (count sent)
                       (pr-str (select-keys fit [:points :drawn :thinned? :reduced :fps :min-fps :budget :kept]))))))
  (println "  cue warnings:" (pr-str (compose/cue-warnings (:cues s) (:routing s)))))

(defn -main []
  (println (sc/machine))
  (sc/play! (sc/busy-state) sc/busy-cells)
  (let [digests (into (sorted-map)
                      (keep (fn [i]
                              (let [s (sc/tick! i)]
                                (when (#{30 90} i) (summary i s))
                                (when (zero? (mod i 10)) [i (tick-digests s)]))))
                      (range 1200))]
    (println "maps:" (frequencies (map :map (vals digests))))
    (spit "scratch/busy-digests.edn" (with-out-str (binding [*print-namespace-maps* false] (pprint/pprint digests))))
    (println "wrote scratch/busy-digests.edn," (count digests) "ticks")))

(-main)
(shutdown-agents)
(System/exit 0)
