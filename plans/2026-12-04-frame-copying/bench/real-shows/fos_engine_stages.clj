;; Where a tick's engine bytes go, stage by stage (exclusive bytes, this
;; thread, ThreadMXBean), for a few of frames_on_shows' cases: each laser's
;; multi-engine/projector-frame with these vars wrapped. Escape analysis
;; off for exact counts:
;;   clj -J-XX:-DoEscapeAnalysis -J-XX:+UseSerialGC … -M:mac-arm:dev -i scratch/fos_engine_stages.clj
(ns scratch.fos-engine-stages
  (:require [laser-show.animation.fit-guard]
            [laser-show.animation.frames]
            [laser-show.animation.safety]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.multi-engine :as multi-engine]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.input.store :as input-store]
            [laser-show.routing.compose]
            [laser-show.routing.legacy-shows-test :as legacy]
            [laser-show.routing.rig]
            [laser-show.routing.zone-shows-test :as zone-shows]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]
           [java.util HashMap]))

(set! *warn-on-reflection* true)

(def ^:private ^ThreadMXBean mx (ManagementFactory/getThreadMXBean))
(def ^:private ^"[J" child (long-array 64))
(def ^:private ^"[I" depth (int-array 1))
(def ^:private ^HashMap acc (HashMap.))

(defmacro ^:private measure
  "expr's exclusive bytes (less those of the measured stages it calls) added under k."
  [k expr]
  `(let [d# (aget depth 0) d1# (inc d#)]
     (aset child d1# 0)
     (aset depth 0 (int d1#))
     (let [b0# (.getCurrentThreadAllocatedBytes mx)
           r# ~expr
           total# (- (.getCurrentThreadAllocatedBytes mx) b0#)
           ^"[J" a# (or (.get acc ~k) (let [a# (long-array 2)] (.put acc ~k a#) a#))]
       (aset depth 0 (int d#))
       (aset child d# (+ (aget child d#) total#))
       (aset a# 0 (inc (aget a# 0)))
       (aset a# 1 (+ (aget a# 1) (- total# (aget child d1#))))
       r#)))

(defn- wrap [k f]
  (fn
    ([] (measure k (f)))
    ([a] (measure k (f a)))
    ([a b] (measure k (f a b)))
    ([a b c] (measure k (f a b c)))
    ([a b c d] (measure k (f a b c d)))
    ([a b c d & more] (measure k (apply f a b c d more)))))

(def ^:private stage-vars
  '[laser-show.backend.multi-engine/projector-frame laser-show.backend.multi-engine/show-frame
    laser-show.routing.compose/projector-frame laser-show.routing.compose/pictures laser-show.routing.compose/contributions
    laser-show.routing.compose/plan-of laser-show.routing.compose/pieces laser-show.routing.compose/build
    laser-show.routing.compose/fit-region laser-show.animation.frames/concatenate-frames
    laser-show.routing.rig/resolve-ref laser-show.routing.rig/resolve-ref-for
    laser-show.animation.fit-guard/guard laser-show.backend.multi-engine/apply-projector-effects
    laser-show.backend.multi-engine/guard-safety laser-show.animation.safety/apply-safety
    laser-show.animation.safety/normalize laser-show.backend.multi-engine/stamp])

(defn- wrap-all! []
  (into {} (for [s stage-vars :let [v (resolve s)] :when v]
             (let [f @v k (name s)]
               (alter-var-root v (fn [_] (wrap k f)))
               [v f]))))

(def ^:private cases
  [["destination" [0 0]] ["starter" [0 0]] ["selectors" [4 0]] ["starter" :all] ["item-zones" :all]
   ["zones/unison" [0 0]] ["zones/unison" :all]])

(defn- opened [show]
  (if (= show "zones/unison")
    (assoc-in (zone-shows/open-on :legacy (zone-shows/fixture-files)) [:zone-map :active] :map/unison)
    (legacy/open-show show)))

(defn -main []
  (doseq [[show c] cases
          :let [o (opened show)
                cells (if (= c :all) (vec (sort (keys (get-in o [:chains :cue-chains])))) [c])]]
    (with-redefs [events/dispatch! (fn [_])]
      (state/init-state! o)
      (show-time/reset-runtime!)
      (output-errors/clear!)
      (input-store/clear-continuous-values!)
      (doseq [[col row] cells] (events/event-handler {:event/type :grid/trigger-cell :col col :row row}))
      (let [pf (fn [s] (doseq [p (sort (keys (get-in s [:routing :outputs])))] (#'multi-engine/projector-frame p s)))]
        (dotimes [i 3000] (pf (show-clock/tick! (* i 16666667))))
        (.clear acc)
        (let [originals (wrap-all!)]
          (try
            (dotimes [i 2000] (pf (show-clock/tick! (* (+ 3000 i) 16666667))))
            (finally (doseq [[v f] originals] (alter-var-root v (constantly f))))))
        (println (str show " " (pr-str c) ": "
                      (apply str (for [[k ^longs a] (sort-by key (into {} acc))]
                                   (format "%s %d×/tick %.0f B/tick; " k (quot (aget a 0) 2000) (/ (aget a 1) 2000.0))))))
        (show-time/reset-runtime!)))))

(-main)
(flush)
(shutdown-agents)
(System/exit 0)
