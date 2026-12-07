;; The busy show's frames exactly, not rounded: at ticks 30 (Left / Right)
;; and 90 (Each laser), every laser's composed and sent frame as pr-str
;; (doubles print exactly, and a Long prints without ".0"), and the classes
;; of the numbers in each slot of the points. Writes scratch/busy-exact.edn,
;; which must be the same file before and after.
;;   clj -M:mac-arm:dev -i scratch/exact_check.clj
(ns perf.exact-check
  (:require [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.routing.compose :as compose]))

(load-file "scratch/scenarios.clj")
(alias 'sc 'perf.scenarios)

(defn- classes [frame]
  (into (sorted-map) (frequencies (for [p frame [i v] (map-indexed vector p)] (str i " " (.getName (class v)))))))

(sc/play! (sc/busy-state) sc/busy-cells)
(let [out (into (sorted-map)
                (keep (fn [i]
                        (let [s (sc/tick! i)]
                          (when (#{30 90} i)
                            [i (into (sorted-map)
                                     (for [p (sc/pids s)]
                                       (let [c (:frame (compose/projector-frame (:cues s) (:routing s) p))
                                             sent (#'multi-engine/projector-frame p s)]
                                         [p {:composed (pr-str c) :sent (pr-str (vec sent))
                                             :classes-composed (classes c) :classes-sent (classes sent)}])))]))))
                (range 91))]
  (spit "scratch/busy-exact.edn" (pr-str out))
  (println "classes at tick 30, p10 sent:" (get-in out [30 :p10 :classes-sent]))
  (println "classes at tick 90, p1 sent:" (get-in out [90 :p1 :classes-sent])))
(shutdown-agents)
(System/exit 0)
