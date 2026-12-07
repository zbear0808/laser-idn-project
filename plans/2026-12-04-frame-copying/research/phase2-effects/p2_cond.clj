(ns p2-cond
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))
(set! *warn-on-reflection* true)
(defn- allocated ^long [] (.getCurrentThreadAllocatedBytes ^ThreadMXBean (ManagementFactory/getThreadMXBean)))
(defn unit-cond ^double [^double v] (cond (< v 0.0) 0.0 (> v 1.0) 1.0 :else v))
(defn unit-if ^double [^double v] (if (< v 0.0) 0.0 (if (> v 1.0) 1.0 v)))
(defmacro per-call [n & body]
  `(let [n# (long ~n)]
     (dotimes [_# n#] ~@body)
     (let [before# (allocated)]
       (dotimes [_# n#] ~@body)
       (/ (double (- (allocated) before#)) n#))))
(let [^doubles sink (double-array 1) a (* 0.5 (Math/random))]
  (println "cond :else, in range " (per-call 1000000 (aset sink 0 (unit-cond a))))
  (println "nested if,  in range " (per-call 1000000 (aset sink 0 (unit-if a))))
  (println "cond :else, above    " (per-call 1000000 (aset sink 0 (unit-cond (+ a 2.0)))))
  (println "same values?" (every? (fn [v] (= (Double/doubleToRawLongBits (unit-cond v)) (Double/doubleToRawLongBits (unit-if v))))
                                  [-0.0 0.0 1.0 -1.0 2.0 0.5 ##NaN ##Inf ##-Inf 1e-300])))
(shutdown-agents) (System/exit 0)
