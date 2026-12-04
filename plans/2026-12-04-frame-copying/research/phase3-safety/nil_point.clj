;; Today's apply-safety on a frame with a nil point in the middle.
(require '[laser-show.animation.safety :as safety])
(let [f [[0.0 0.0 1.0 1.0 1.0] nil [0.2 0.0 1.0 1.0 1.0] [0.3 0.0 1.0 1.0 1.0]]]
  (println "limit only:" (pr-str (safety/apply-safety {:limit [-0.5 -0.5 0.5 0.5]} f)))
  (println "blocked:   " (pr-str (safety/apply-safety {:limit [-0.5 -0.5 0.5 0.5] :blocked [[0.8 0.8 0.9 0.9]]} f)))
  (println "default:   " (pr-str (safety/apply-safety nil f)))
  (println "false pt:  " (pr-str (safety/apply-safety {:limit [-0.5 -0.5 0.5 0.5]} (assoc f 1 false)))))
(shutdown-agents)
(System/exit 0)
