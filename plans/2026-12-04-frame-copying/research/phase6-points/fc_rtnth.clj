;; Does C2 remove the box of (double (nth p k)) on a VP5 point with escape
;; analysis on? It depends on RT/nth's type profile, which every caller in the
;; JVM shares. No app loaded here. Run from fcr4's root:
;;   clj -Sdeps "$(cat scratch/deps.edn)" -M:mac-arm -i scratch/fc_rtnth.clj
(load-file "scratch/fc_types.clj")
(import '[fc.types VP5]
        '[com.sun.management ThreadMXBean]
        '[java.lang.management ManagementFactory])
(set! *warn-on-reflection* true)

(def ^ThreadMXBean tmx (ManagementFactory/getThreadMXBean))
(def ^{:tag 'objects} sink (object-array 1))
(defn bytes-per-point [f frame]
  (dotimes [_ 5000] (aset sink 0 (f frame)))
  (let [b0 (.getCurrentThreadAllocatedBytes tmx)]
    (dotimes [_ 1000] (aset sink 0 (f frame)))
    (/ (double (- (.getCurrentThreadAllocatedBytes tmx) b0)) 1000 (count frame))))

(defn read-nth ^double [frame]
  (let [n (count frame)]
    (loop [i 0 acc 0.0]
      (if (== i n)
        acc
        (let [p (nth frame i)]
          (recur (inc i) (+ acc (double (nth p 0)) (double (nth p 1)) (double (nth p 2))
                            (double (nth p 3)) (double (nth p 4)))))))))

(def vp5-frame (vec (for [i (range 1000)] (VP5. (* 0.001 i) 0.5 1.0 0.0 0.25 nil))))
(def pv-frame (vec (for [i (range 1000)] [(* 0.001 i) 0.5 1.0 0.0 0.25])))
(def vec-frame (vec (for [i (range 1000)] (vector-of :double (* 0.001 i) 0.5 1.0 0.0 0.25))))

(println "EA off?" (some #(= % "-XX:-DoEscapeAnalysis") (.getInputArguments (ManagementFactory/getRuntimeMXBean))))
(println "VP5 frame, first:" (bytes-per-point read-nth vp5-frame) "B/point")
(println "PV frame, then:" (bytes-per-point read-nth pv-frame) "B/point")
(println "Vec frame, then:" (bytes-per-point read-nth vec-frame) "B/point")
(println "VP5 frame again:" (bytes-per-point read-nth vp5-frame) "B/point")
(shutdown-agents)
(System/exit 0)
