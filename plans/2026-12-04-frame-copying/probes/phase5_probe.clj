;; Phase 5's once-a-tick work (plans/2026-12-04-frame-copying §4.3): as
;; bytes (ThreadMXBean) and median µs a call, at the realistic load
;; (probes/scenarios.clj, as the show clock renders it) and the stress load
;; (scale-timing-test's cues on the shared rig):
;; - the master view's join, (:points (preview-data cues nil));
;; - the preview's ref frames (ref-frames, through the routing's map);
;; - every laser's compose (routing.compose/projector-frame) and one
;;   cue-warnings run, which read each cue's keys in key order;
;; - the preview's laser cells and the engines both composing a laser:
;;   every laser's projector-frame and guard, the preview's delays forced.
;; For exact bytes:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC -M:mac-arm:dev -i plans/2026-12-04-frame-copying/probes/phase5_probe.clj
(ns perf.phase5-probe
  (:require [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.scale-timing-test :as st]
            [laser-show.routing.targets :as targets]
            [laser-show.services.frame-service :as frame-service]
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

(defn- line [label [b us]]
  (println (format "    %-30s %,12.0f bytes %,9.1f µs" label b us)))

(defn- report [label cues routing warm runs]
  (let [pids (vec (keys (:outputs routing)))]
    (println (format "  %s: %d cues, %d lasers" label (count cues) (count pids)))
    (line "master view's join" (per-call #(:points (frame-service/preview-data cues nil)) warm runs))
    (line "ref-frames" (per-call #(#'frame-service/ref-frames cues routing) warm runs))
    (line "every laser's compose" (per-call #(doseq [p pids] (compose/projector-frame cues routing p)) warm runs))
    (line "cue-warnings" (per-call #(compose/cue-warnings cues routing) warm runs))
    (line "preview's laser cells forced" (per-call #(doseq [d (vals (:projector-frames (frame-service/preview-data cues routing)))] @d) warm runs))))

(defn -main []
  (println (sc/machine))
  (sc/play! (sc/realistic-state) sc/realistic-cells)
  (let [s (last (mapv sc/tick! (range 5)))]
    (report "realistic, legacy rig" (:cues s) (:routing s) 2000 2000))
  (let [cues @#'st/cues]
    (report "stress, shared rig" (cues #(targets/zone-ref (mod % 3)))
            (rig/routing (rig/routing-inputs (rigs/shared-rig) rigs/shared-map-id)) 20 40)))

(-main)
(shutdown-agents)
(System/exit 0)
