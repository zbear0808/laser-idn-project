;; The routing's per-tick work (plans/2026-12-04-frame-copying, prototypes 2
;; and 3): every laser's routing.compose/projector-frame for one tick, and
;; one routing.compose/cue-warnings run, as bytes (ThreadMXBean) and median
;; µs, at the stress load (the handoff's: scale-timing-test's 10 cues × 3
;; keys × 1,000 points on the shared rig, and under Each laser) and at the
;; realistic load (probes/scenarios.clj, as the show clock renders it).
;;   clj -M:mac-arm:dev -i plans/2026-12-04-frame-copying/probes/compose_probe.clj
(ns perf.compose-probe
  (:require [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.scale-timing-test :as st]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.rigs :as rigs])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(load-file "plans/2026-12-04-frame-copying/probes/scenarios.clj")
(alias 'sc 'perf.scenarios)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))

(defn- per-call [f warm runs]
  (dotimes [_ warm] (f))
  (let [b0 (.getCurrentThreadAllocatedBytes mx)
        _ (dotimes [_ runs] (f))
        bytes (/ (- (.getCurrentThreadAllocatedBytes mx) b0) (double runs))
        ns (vec (sort (for [_ (range runs)] (let [t0 (System/nanoTime)] (f) (- (System/nanoTime) t0)))))]
    [bytes (/ (nth ns (quot runs 2)) 1e3)]))

(defn- report [label cues routing warm runs]
  (let [pids (vec (sort-by #(get-in routing [:outputs % :index] Long/MAX_VALUE) (keys (:outputs routing))))
        [fb fus] (per-call #(doseq [p pids] (compose/projector-frame cues routing p)) warm runs)
        [wb wus] (per-call #(compose/cue-warnings cues routing) warm runs)
        points (reduce + (map #(count (:frame (compose/projector-frame cues routing %))) pids))]
    (println (format "  %-34s %3d lasers, %,7d points composed: every laser's frame %,12.0f bytes %,9.0f µs | cue-warnings %,11.0f bytes %,8.0f µs"
                     label (count pids) points fb fus wb wus))))

(defn -main []
  (println (sc/machine))
  (let [cues @#'st/cues]
    (report "stress, shared rig" (cues #(targets/zone-ref (mod % 3)))
            (rig/routing (rig/routing-inputs (rigs/shared-rig) rigs/shared-map-id)) 20 60)
    (report "stress, Each laser" (cues #(targets/zone-ref (mod (* 11 %) 100)))
            (rig/routing (rig/routing-inputs (rigs/rig-state 100) :map/each-laser)) 20 60))
  (sc/play! (sc/realistic-state) sc/realistic-cells)
  (let [s (last (mapv sc/tick! (range 5)))]
    (report "realistic, legacy rig" (:cues s) (:routing s) 3000 3000)))

(-main)
(shutdown-agents)
(System/exit 0)
