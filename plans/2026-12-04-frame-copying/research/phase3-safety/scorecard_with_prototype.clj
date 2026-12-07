;; The scorecard's projector-frame metrics (laser-show.perf.scorecard-test,
;; its own b-projector-frame) counted with today's safety stage and with the
;; phase 3 prototype swapped in, plus a candidate metric for a limit that
;; clips. Run from the worktree's root, escape analysis off as the
;; scorecard counts:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -J-Xmx1g -J-Djava.io.tmpdir=debug-output/tmp -M:mac-arm:dev -i scratch/scorecard_with_prototype.clj
(require '[laser-show.perf.scorecard-test :as sc]
         '[laser-show.animation.safety :as safety])
(load-file "scratch/safety_new.clj")

(def frame-of @#'sc/b-projector-frame)
(def blocked @#'sc/b-blocked-zone)
(def originals {#'safety/apply-safety @#'safety/apply-safety})

(defn counts []
  (into (sorted-map)
        (for [[k zone] [[:projector-frame nil]
                        [:projector-frame-blocked blocked]
                        [:candidate-projector-frame-limit {:limit [-0.7 -0.7 0.7 0.7] :blocked []}]]]
          (let [{:keys [bytes points dark errors]} (frame-of zone nil)]
            [k {:bytes (long bytes) :points points :dark dark :errors (count errors)}]))))

(println "today:" (pr-str (counts)))
(alter-var-root #'safety/apply-safety (constantly scratch.safety-new/apply-safety))
(println "steps 1-2:" (pr-str (counts)))
(alter-var-root #'safety/apply-safety (constantly scratch.safety-new/apply-safety-3))
(println "step 3:" (pr-str (counts)))
(flush)
(shutdown-agents)
(System/exit 0)
