(ns p2-breakdown
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.types :as t]
            [laser-show.backend.output-errors :as oe])
  (:import [com.sun.management ThreadMXBean]
           [java.lang.management ManagementFactory]))

(defn- allocated ^long []
  (.getCurrentThreadAllocatedBytes ^ThreadMXBean (ManagementFactory/getThreadMXBean)))

(defn- bytes-per-call ^double [f]
  (dotimes [i 3000] (f i))
  (let [before (allocated)]
    (dotimes [i 500] (f (+ 3000 i)))
    (/ (- (allocated) before) 500.0)))

(def circle
  (vec (for [i (range 1000)]
         (let [a (* 2.0 Math/PI (/ i 1000.0))]
           [(* 0.8 (Math/cos a)) (* 0.8 (Math/sin a)) 1.0 0.6 0.2]))))

(def ctx (assoc (cue-timing/get-global-timing-context {} 120.0) :input-values {[:midi 0 7] 0.7}))

(defn- chain [id params] {:effects [{:id (java.util.UUID. 0 1) :effect-id id :enabled? true :params params}]})

(def cases
  [[:into-identity (fn [_] (into [] (map identity) circle))]
   [:into-map-indexed (fn [_] (into [] (map-indexed (fn [_i p] p)) circle))]
   [:into-new-rgb (fn [_] (into [] (map (fn [pt] (t/update-point-rgb pt 0.5 0.5 0.5))) circle))]
   [:into-new-xy (fn [_] (into [] (map (fn [pt] (t/update-point-xy pt 0.5 0.5 true))) circle))]
   [:threshold-0 (let [c (chain :threshold {:threshold 0.0})] (fn [_] (effects/apply-effect-chain circle c ctx)))]
   [:translate-0 (let [c (chain :translate {:x 0.0 :y 0.0})] (fn [_] (effects/apply-effect-chain circle c ctx)))]
   [:scale-static (let [c (chain :scale {:x-scale 1.1 :y-scale 0.9})] (fn [_] (effects/apply-effect-chain circle c ctx)))]
   [:intensity-static (let [c (chain :intensity {:amount 1.7})] (fn [_] (effects/apply-effect-chain circle c ctx)))]
   [:chain-empty-frame (let [c (chain :scale {:x-scale 1.1 :y-scale 0.9})] (fn [_] (effects/apply-effect-chain [] c ctx)))]])

(doseq [[k f] cases]
  (oe/clear!)
  (println (format "%-20s %,12d" (name k) (Math/round (bytes-per-call f)))))
(shutdown-agents)
(System/exit 0)
