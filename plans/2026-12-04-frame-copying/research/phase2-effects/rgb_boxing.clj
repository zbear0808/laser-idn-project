;; Follow-up 1 (00-overview.md §4.3): bytes a call of t/update-point-rgb as
;; it is, against the same with t/unit's cond replaced by nested ifs, and of
;; unit alone. From the repo root, escape analysis off as the scorecard counts:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -M:mac-arm -i plans/2026-12-04-frame-copying/research/phase2-effects/rgb_boxing.clj
;; On b3a22dc8 (Apple M1, Java 25.0.5): :update-point-rgb 224.0 :nested-if 152.0
;; :unit-cond 72.0 :unit-if 24.0
(require '[laser-show.animation.types :as t])
(import '[java.lang.management ManagementFactory])
(def mx ^com.sun.management.ThreadMXBean (ManagementFactory/getThreadMXBean))
(defn per-call [f]
  (dotimes [_ 200000] (f))
  (let [b0 (.getCurrentThreadAllocatedBytes ^com.sun.management.ThreadMXBean mx)]
    (dotimes [_ 100000] (f))
    (/ (- (.getCurrentThreadAllocatedBytes ^com.sun.management.ThreadMXBean mx) b0) 100000.0)))
(def pt [0.1 0.2 0.3 0.4 0.5])
(defn unit-if ^double [^double v] (if (< v 0.0) 0.0 (if (> v 1.0) 1.0 v)))
(defn rgb-if [pt ^double r ^double g ^double b] [(pt 0) (pt 1) (unit-if r) (unit-if g) (unit-if b)])
(let [r (double (rand 0.5))]
  (println :update-point-rgb (per-call #(t/update-point-rgb pt r r r))
           :nested-if (per-call #(rgb-if pt r r r))
           :unit-cond (per-call #(#'t/unit r))
           :unit-if (per-call #(unit-if r))))
(shutdown-agents) (System/exit 0)
