;; The classes of the busy show's frames at each stage (tick 30 and 90):
;; the frame itself and its points, composed, guarded, sent and sanitized.
;;   clj -M:mac-arm:dev -i scratch/class_check.clj
(ns perf.class-check
  (:require [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.routing.compose :as compose]))

(load-file "scratch/scenarios.clj")
(alias 'sc 'perf.scenarios)

(defn- cls [x] (some-> x class .getSimpleName))

(sc/play! (sc/busy-state) sc/busy-cells)
(doseq [i (range 91)
        :let [s (sc/tick! i)]
        :when (#{30 90} i)]
  (println "tick" i
           (frequencies
            (for [p (sc/pids s)]
              (let [c (:frame (compose/projector-frame (:cues s) (:routing s) p))
                    {:keys [scan-rate fit]} (get-in s [:routing :outputs p])
                    g (:frame (fit-guard/guard c scan-rate fit))
                    sent (#'multi-engine/projector-frame p s)
                    san (frame-rules/sanitize-frame sent)]
                [(cls c) (cls g) (cls sent) (cls san)
                 (into (sorted-set) (map cls) c) (into (sorted-set) (map cls) sent)])))))
(shutdown-agents)
(System/exit 0)
