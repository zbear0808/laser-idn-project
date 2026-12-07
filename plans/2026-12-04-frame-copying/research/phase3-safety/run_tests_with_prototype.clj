;; The existing tests that pin the safety stage, run with the phase 3
;; prototype (scratch/safety_new.clj, step 3) in place of
;; laser-show.animation.safety's apply-safety, intervals and inside?
;; (alter-var-root, nothing in src/ changes). Run from the worktree's root:
;;   clj -J-Djava.io.tmpdir=debug-output/tmp -M:mac-arm:test:dev -i scratch/run_tests_with_prototype.clj
;; With -Dprototype=off the same tests run on today's code.
(require '[clojure.test :as test]
         '[laser-show.test-support.isolation :as isolation]
         '[laser-show.test-support.strict-events :as strict-events])
(System/setProperty strict-events/property "true")
(isolation/isolate!)
(load-file "scratch/safety_new.clj")
(require '[laser-show.animation.safety :as safety])
(when-not (= "off" (System/getProperty "prototype"))
  (alter-var-root #'safety/apply-safety (constantly scratch.safety-new/apply-safety-3))
  (alter-var-root #'safety/intervals (constantly scratch.safety-new/intervals))
  (alter-var-root #'safety/inside? (constantly scratch.safety-new/inside?))
  (println "prototype in place"))
(def nses '[laser-show.animation.safety-test
            laser-show.animation.test-pattern-test
            laser-show.backend.multi-engine-test
            laser-show.routing.legacy-shows-test
            laser-show.routing.zone-shows-test
            laser-show.test-support.contact-sheet-test])
(apply require nses)
(let [{:keys [fail error] :as r} (apply test/run-tests nses)]
  (println (select-keys r [:test :pass :fail :error]))
  (flush)
  (shutdown-agents)
  (System/exit (if (zero? (+ fail error)) 0 1)))
