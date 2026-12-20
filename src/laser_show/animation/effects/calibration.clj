(ns laser-show.animation.effects.calibration
  "Calibration effects: static per-projector corrections for differences
   between lasers (RGB curves on normalized 0..1 points, axis transforms)
   and for the lens, the scanners and the wall (Lens, Scanner Geometry,
   Grid Warp)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.warp :as warp]
            [laser-show.common.util :as u])
  (:import [laser_show.animation.effects PointKernel]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- curve-value
  ^double [^doubles lut ^double v]
  (if (Double/isNaN v)
    v
    (let [p (* 255.0 (Math/clamp v 0.0 1.0))
          i (long p)]
      (if (>= i 255)
        (aget lut 255)
        (let [a (aget lut i)
              b (aget lut (inc i))]
          (Math/clamp (+ a (* (- p (double i)) (- b a))) 0.0 1.0))))))

(def ^:private ^:const lut-cache-size 16)

(def ^{:private true}
  !lut-cache
  (atom []))

(defn- channel-luts
  [curves]
  (if-let [[_ luts] (u/seek #(= curves (first %)) @!lut-cache)]
    luts
    (let [luts (mapv #(double-array (curves/generate-curve-lut %)) curves)]
      (swap! !lut-cache #(into [[curves luts]] (take (dec lut-cache-size)) %))
      luts)))

(defn- rgb-curves-kernel
  [time-ms bpm params ctx]
  (let [{r-points :r-curve-points g-points :g-curve-points b-points :b-curve-points}
        (effects/resolve-params-global params time-ms bpm ctx)]
    (when-not (and (curves/identity-curve? r-points) (curves/identity-curve? g-points) (curves/identity-curve? b-points))
      (let [[r-lut g-lut b-lut] (channel-luts [r-points g-points b-points])]
        (reify PointKernel
          (run [_ a base _]
            (let [r (aget a (+ base 2)) g (aget a (+ base 3)) b (aget a (+ base 4))]
              (when-not (effects/blanked-rgb? r g b)
                (effects/set-rgb! a base (curve-value r-lut r) (curve-value g-lut g) (curve-value b-lut b))))))))))

(effects/register-effect!
 {:id :rgb-curves
  :reads-time? false
  :name "RGB Curves"
  :category :calibration
  :ui-hints {:renderer :rgb-curves}
  :parameters [{:key :r-curve-points :label "Red Curve" :type :curve-points :default curves/identity-points}
               {:key :g-curve-points :label "Green Curve" :type :curve-points :default curves/identity-points}
               {:key :b-curve-points :label "Blue Curve" :type :curve-points :default curves/identity-points}]
  :touches :rgb
  :point-kernel rgb-curves-kernel})

(defn- at-rest
  [clamp?]
  (when clamp? effects/clamp-xy-kernel))

(defn- axis-transform-kernel [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolved (effects/resolve-params-global params time-ms bpm ctx)
        mirror-x? (:mirror-x? resolved)
        mirror-y? (:mirror-y? resolved)
        swap-axes? (:swap-axes? resolved)]
    (if (or mirror-x? mirror-y? swap-axes?)
      (reify PointKernel
        (run [_ a base _]
          (let [x (aget a base) y (aget a (inc base))
                x' (if mirror-x? (- x) x)
                y' (if mirror-y? (- y) y)
                final-x (if swap-axes? y' x')
                final-y (if swap-axes? x' y')]
            (effects/set-xy! a base (effects/bound-xy final-x clamp?) (effects/bound-xy final-y clamp?)))))
      (at-rest clamp?))))

(effects/register-effect!
 {:id :axis-transform
  :reads-time? false
  :transforms-xy? true
  :name "Axis Transform"
  :category :calibration
  :parameters [{:key :mirror-x? :label "Mirror X" :type :bool :default false}
               {:key :mirror-y? :label "Mirror Y" :type :bool :default false}
               {:key :swap-axes? :label "Swap Axes" :type :bool :default false}]
  :touches :xy
  :point-kernel axis-transform-kernel})

(defn- warped
  [clamp? move!]
  (let [subdivide (warp/subdivide warp/max-step)]
    (fn [frame]
      (effects/run-kernel (into [] subdivide frame) (warp/point-kernel move! clamp?) :xy))))

(def ^:private ^:const lens-limit
  0.15)

(defn- lens-op
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        k (cue-timing/finite-in (:amount (effects/resolve-params-global params time-ms bpm ctx)) (- lens-limit) lens-limit 0.0)]
    (if (zero? k)
      (at-rest clamp?)
      (warped clamp? (fn [io ^long _] (warp/lens! k io))))))

(effects/register-effect!
 {:id :lens
  :reads-time? false
  :transforms-xy? true
  :name "Lens"
  :category :calibration
  :parameters [{:key :amount :label "Barrel ↔ Pincushion" :type :float :default 0.0 :min (- lens-limit) :max lens-limit}]
  :touches :xy
  :frame-op lens-op})

(def ^:private ^:const term-limit
  0.3)

(def ^:private term-labels
  {:pincushion-x "Pincushion X" :pincushion-y "Pincushion Y"
   :bow-x "Bow X" :bow-y "Bow Y"
   :linearity-x "Linearity X" :linearity-y "Linearity Y"
   :shear-x "Shear X" :shear-y "Shear Y"})

(defn- scanner-geometry-op
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolved (effects/resolve-params-global params time-ms bpm ctx)
        terms (double-array (map #(cue-timing/finite-in (get resolved %) (- term-limit) term-limit 0.0) warp/scanner-terms))]
    (if (every? zero? terms)
      (at-rest clamp?)
      (warped clamp? (fn [io ^long _] (warp/terms! terms io))))))

(effects/register-effect!
 {:id :scanner-geometry
  :reads-time? false
  :transforms-xy? true
  :name "Scanner Geometry"
  :category :calibration
  :parameters (mapv (fn [k] {:key k :label (term-labels k) :type :float :default 0.0 :min (- term-limit) :max term-limit})
                    warp/scanner-terms)
  :touches :xy
  :frame-op scanner-geometry-op})

(defn- grid-warp-op
  [_time-ms _bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)]
    (if-let [plan (warp/mesh-plan (:mesh params))]
      (warped clamp? (fn [io ^long _] (warp/mesh! plan io)))
      (at-rest clamp?))))

(effects/register-effect!
 {:id :grid-warp
  :reads-time? false
  :transforms-xy? true
  :name "Grid Warp"
  :category :calibration
  :ui-hints {:renderer :grid-warp-2d}
  :parameters [{:key :mesh :label "Mesh" :type :mesh :default warp/default-mesh :modulatable? false}]
  :touches :xy
  :frame-op grid-warp-op})
