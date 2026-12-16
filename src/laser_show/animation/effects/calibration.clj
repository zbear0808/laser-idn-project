(ns laser-show.animation.effects.calibration
  "Calibration effects: static per-projector corrections for differences
   between lasers (RGB curves on normalized 0..1 points, axis transforms)
   and for the lens, the scanners and the wall (Lens, Scanner Geometry,
   Grid Warp)."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]
            [laser-show.common.util :as u]))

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

(defn- rgb-curves-xf
  [time-ms bpm params ctx]
  (let [{r-points :r-curve-points g-points :g-curve-points b-points :b-curve-points}
        (effects/resolve-params-global params time-ms bpm ctx)]
    (if (and (curves/identity-curve? r-points) (curves/identity-curve? g-points) (curves/identity-curve? b-points))
      identity
      (let [[r-lut g-lut b-lut] (channel-luts [r-points g-points b-points])]
        (map (fn [pt]
               (if (t/blanked? pt)
                 pt
                 [(pt t/X) (pt t/Y)
                  (curve-value r-lut (double (pt t/R)))
                  (curve-value g-lut (double (pt t/G)))
                  (curve-value b-lut (double (pt t/B)))])))))))

(effects/register-effect!
 {:id :rgb-curves
  :name "RGB Curves"
  :category :calibration
  :ui-hints {:renderer :rgb-curves}
  :parameters [{:key :r-curve-points :label "Red Curve" :type :curve-points :default curves/identity-points}
               {:key :g-curve-points :label "Green Curve" :type :curve-points :default curves/identity-points}
               {:key :b-curve-points :label "Blue Curve" :type :curve-points :default curves/identity-points}]
  :apply-transducer rgb-curves-xf})

(defn- axis-transform-xf [time-ms bpm params ctx]
 (let [clamp? (effects/clamp-after? ctx)
       resolved (effects/resolve-params-global params time-ms bpm ctx)
       mirror-x? (:mirror-x? resolved)
       mirror-y? (:mirror-y? resolved)
       swap-axes? (:swap-axes? resolved)]
   (map (fn [pt]
          (let [x (double (pt t/X)) y (double (pt t/Y))
                x' (if mirror-x? (- x) x)
                y' (if mirror-y? (- y) y)
                final-x (if swap-axes? y' x')
                final-y (if swap-axes? x' y')]
            (t/update-point-xy pt final-x final-y clamp?))))))

(effects/register-effect!
 {:id :axis-transform
  :transforms-xy? true
  :name "Axis Transform"
  :category :calibration
  :parameters [{:key :mirror-x? :label "Mirror X" :type :bool :default false}
               {:key :mirror-y? :label "Mirror Y" :type :bool :default false}
               {:key :swap-axes? :label "Swap Axes" :type :bool :default false}]
  :apply-transducer axis-transform-xf})

(defn- at-rest
  [clamp?]
  (if clamp? (map t/clamp-point-xy) identity))

(defn- warped
  [clamp? warp-xy]
  (comp (warp/subdivide warp/max-step)
        (map (fn [pt]
               (let [[x y] (warp-xy (double (pt t/X)) (double (pt t/Y)))]
                 (t/update-point-xy pt (double x) (double y) clamp?))))))

(def ^:private ^:const lens-limit
  0.15)

(defn- lens-xf
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        k (cue-timing/finite-in (:amount (effects/resolve-params-global params time-ms bpm ctx)) (- lens-limit) lens-limit 0.0)]
    (if (zero? k)
      (at-rest clamp?)
      (warped clamp? (fn [x y] (warp/lens-xy k x y))))))

(effects/register-effect!
 {:id :lens
  :transforms-xy? true
  :name "Lens"
  :category :calibration
  :parameters [{:key :amount :label "Barrel ↔ Pincushion" :type :float :default 0.0 :min (- lens-limit) :max lens-limit}]
  :apply-transducer lens-xf})

(def ^:private ^:const term-limit
  0.3)

(def ^:private scanner-terms
  [[:pincushion-x "Pincushion X"] [:pincushion-y "Pincushion Y"]
   [:bow-x "Bow X"] [:bow-y "Bow Y"]
   [:linearity-x "Linearity X"] [:linearity-y "Linearity Y"]
   [:shear-x "Shear X"] [:shear-y "Shear Y"]])

(defn- scanner-geometry-xf
  [time-ms bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        resolved (effects/resolve-params-global params time-ms bpm ctx)
        terms (into {} (map (fn [[k]] [k (cue-timing/finite-in (get resolved k) (- term-limit) term-limit 0.0)])) scanner-terms)]
    (if (every? zero? (vals terms))
      (at-rest clamp?)
      (warped clamp? (fn [x y] (warp/terms-xy terms x y))))))

(effects/register-effect!
 {:id :scanner-geometry
  :transforms-xy? true
  :name "Scanner Geometry"
  :category :calibration
  :parameters (mapv (fn [[k label]] {:key k :label label :type :float :default 0.0 :min (- term-limit) :max term-limit})
                    scanner-terms)
  :apply-transducer scanner-geometry-xf})

(defn- grid-warp-xf
  [_time-ms _bpm params ctx]
  (let [clamp? (effects/clamp-after? ctx)
        mesh (warp/read-mesh (:mesh params))]
    (if (warp/identity-mesh? mesh)
      (at-rest clamp?)
      (warped clamp? (fn [x y] (warp/mesh-xy mesh x y))))))

(effects/register-effect!
 {:id :grid-warp
  :transforms-xy? true
  :name "Grid Warp"
  :category :calibration
  :ui-hints {:renderer :grid-warp-2d}
  :parameters [{:key :mesh :label "Mesh" :type :mesh :default (warp/identity-mesh 3 3) :modulatable? false}]
  :apply-transducer grid-warp-xf})
