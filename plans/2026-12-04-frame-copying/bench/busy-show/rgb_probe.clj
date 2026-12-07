(ns perf.rgb-probe
  (:require [laser-show.animation.types :as t]
            [laser-show.animation.colors :as colors])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))

(defn- per-call [f]
  (dotimes [_ 200000] (f))
  (let [b0 (.getCurrentThreadAllocatedBytes mx)]
    (dotimes [_ 100000] (f))
    (/ (- (.getCurrentThreadAllocatedBytes mx) b0) 100000.0)))

(def pt [0.1 0.2 0.3 0.4 0.5])
(def ^:private boxed (vec (colors/hsv->normalized 200.0 0.5 0.8)))

(println "update-point-rgb, boxed args from a vector:"
         (per-call #(let [[nr ng nb] boxed] (t/update-point-rgb pt nr ng nb))))
(println "update-point-rgb, primitive products:"
         (per-call #(let [r (double (pt 2))] (t/update-point-rgb pt (* r 0.5) (* r 0.6) (* r 0.7)))))
(println "update-point-rgb, literal 0.0:" (per-call #(t/update-point-rgb pt 0.0 0.0 0.0)))
(println "hsv->normalized:" (per-call #(colors/hsv->normalized 200.0 0.5 0.8)))
(shutdown-agents)
(System/exit 0)
