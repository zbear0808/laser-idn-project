;; The fit guard alone (plans/2026-12-04-frame-copying, prototype 1): bytes
;; and µs per fit-guard/guard call, on a frame over its budget, at the
;; stress load (one laser of the shared rig: 21,040 points composed, thinned
;; to 12,624) and on a 2,000-point circle at 25 kpps (thinned to 1,250).
;;   clj -M:mac-arm:dev -i plans/2026-12-04-frame-copying/probes/guard_probe.clj
;; and with -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC for the counts.
(ns perf.guard-probe
  (:require [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.routing.compose :as compose])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(load-file "plans/2026-12-04-frame-copying/probes/scenarios.clj")
(alias 'sc 'perf.scenarios)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))

(defn- per-call
  "[bytes µs] per call of (f): the median µs of runs, after warm-up."
  [f warm runs]
  (dotimes [_ warm] (f))
  (let [b0 (.getCurrentThreadAllocatedBytes mx)
        _ (dotimes [_ runs] (f))
        bytes (/ (- (.getCurrentThreadAllocatedBytes mx) b0) (double runs))
        ns (vec (sort (for [_ (range runs)] (let [t0 (System/nanoTime)] (f) (- (System/nanoTime) t0)))))]
    [bytes (/ (nth ns (quot runs 2)) 1e3)]))

(defn -main []
  (sc/play! (sc/stress-state) sc/stress-cells)
  (let [s (sc/tick! 3)
        r (:routing s)
        p (first (sc/pids s))
        stress (:frame (compose/projector-frame (:cues s) r p))
        {:keys [scan-rate fit]} (get-in r [:outputs p])
        circle (into [[0.5 0.0 0.0 0.0 0.0]]
                     (map (fn [i] (let [a (/ (* 2.0 Math/PI i) 1999)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 1.0 1.0 1.0])))
                     (range 1999))]
    (println (sc/machine))
    (doseq [[label frame warm runs] [["stress laser (21,040 → 12,624)" stress 200 200]
                                     ["2,000-point circle at 25 kpps (→ 1,250)" circle 3000 2000]]]
      (let [[bytes us] (per-call #(fit-guard/guard frame scan-rate fit) warm runs)
            out (fit-guard/guard frame scan-rate fit)]
        (println (format "  %-42s %,10.0f bytes  %8.1f µs median  (%d → %d points)"
                         label bytes us (count frame) (count (:frame out))))))))

(-main)
(shutdown-agents)
(System/exit 0)
