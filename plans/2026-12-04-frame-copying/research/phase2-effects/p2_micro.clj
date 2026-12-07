(ns p2-micro
  (:require [laser-show.animation.types :as t])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(set! *warn-on-reflection* true)

(defn- allocated ^long []
  (.getCurrentThreadAllocatedBytes ^ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defmacro per-call [n & body]
  `(let [n# (long ~n)]
     (dotimes [_# n#] ~@body)
     (let [before# (allocated)]
       (dotimes [_# n#] ~@body)
       (/ (double (- (allocated) before#)) n#))))


(defn- unit2 ^double [^double v] (cond (< v 0.0) 0.0 (> v 1.0) 1.0 :else v))

(let [^objects sink (object-array 1)
      pt [0.1 0.2 0.3 0.4 0.5]
      a (* 0.25 (Math/random))]
  (println "update-point-rgb    " (per-call 200000 (aset sink 0 (t/update-point-rgb pt 0.5 0.5 0.5))))
  (println "update-point-rgb a  " (per-call 200000 (aset sink 0 (t/update-point-rgb pt a a a))))
  (println "update-point-xy     " (per-call 200000 (aset sink 0 (t/update-point-xy pt 0.5 0.5 true))))
  (println "literal 5 objs      " (per-call 200000 (aset sink 0 [(pt 0) (pt 1) (pt 2) (pt 3) (pt 4)])))
  (println "literal 3 prims     " (per-call 200000 (aset sink 0 [(pt 0) (pt 1) (unit2 a) (unit2 a) (unit2 a)])))
  (println "literal 3 prims raw " (per-call 200000 (aset sink 0 [(pt 0) (pt 1) (+ a 0.1) (+ a 0.2) (+ a 0.3)])))
  (println "make-point          " (per-call 200000 (aset sink 0 (t/make-point a a a a a))))
  (println "unit2 alone         " (per-call 200000 (aset sink 0 (unit2 a))))
  (println "unit2 via let       " (per-call 200000 (let [u (unit2 a) v (unit2 (+ a 0.1)) w (unit2 (+ a 0.2))] (aset sink 0 [(pt 0) (pt 1) u v w]))))
  (println "static Math/abs     " (per-call 200000 (aset sink 0 [(pt 0) (pt 1) (Math/abs a) (Math/abs (+ a 0.1)) (Math/abs (+ a 0.2))])))
  (println "Double/valueOf      " (per-call 200000 (aset sink 0 (Double/valueOf (+ a 0.1))))))
(shutdown-agents)
(System/exit 0)
