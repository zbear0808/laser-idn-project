(ns laser-show.animation.effects.calibration
  "Calibration effects for projector-specific corrections.
   These are static effects applied at the projector level to compensate
   for hardware differences between laser projectors.
   
   Points are 5-element vectors: [x y r g b]
   - x, y: position in [-1.0, 1.0]
   - r, g, b: color intensity in [0.0, 1.0]
   
   NOTE: All curve points use NORMALIZED values (0.0-1.0)."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- curve-value
  "The curve's value at a normalized channel value v: its LUT (256 entries
   for 0, 1/255 … 1) interpolated between the two entries around v · 255,
   so identity curves give v back and every level of a fade stays its own
   (review 03 #2: the entry at ⌊v · 255⌋ took 0.5 to 0.498 and 0.0039 to
   black). v outside [0, 1] is its end; the value stays in [0, 1]. NaN
   stays NaN, so the frame sanitiser drops the point instead of the curve
   lighting it."
  ^double [lut ^double v]
  (if (Double/isNaN v)
    v
    (let [p (* 255.0 (Math/min 1.0 (Math/max 0.0 v)))
          i (long p)]
      (if (>= i 255)
        (double (nth lut 255))
        (let [a (double (nth lut i))
              b (double (nth lut (inc i)))]
          (Math/min 1.0 (Math/max 0.0 (+ a (* (- p (double i)) (- b a))))))))))

(defn- rgb-curves-xf
  "Each channel through its curve's LUT (curve-value); when all three
   curves are the identity (curves/identity-curve?), clojure.core/identity,
   a transducer that adds no step: no LUT built, no point made."
  [time-ms bpm params ctx]
  (let [resolved (effects/resolve-params-global params time-ms bpm ctx)
        ;; Get control points with defaults (normalized 0.0-1.0)
        r-points (or (:r-curve-points resolved) [[0.0 0.0] [1.0 1.0]])
        g-points (or (:g-curve-points resolved) [[0.0 0.0] [1.0 1.0]])
        b-points (or (:b-curve-points resolved) [[0.0 0.0] [1.0 1.0]])]
    (if (and (curves/identity-curve? r-points) (curves/identity-curve? g-points) (curves/identity-curve? b-points))
      identity
      (let [;; Generate LUTs (returns 256-entry vector of normalized values)
            r-lut (curves/generate-curve-lut r-points)
            g-lut (curves/generate-curve-lut g-points)
            b-lut (curves/generate-curve-lut b-points)]
        (map (fn [pt]
               ;; Blanked points stay dark, even when a curve's low end is raised
               (if (t/blanked? pt)
                 pt
                 ;; The point is made here, not with t/update-point-rgb: the
                 ;; values are in [0, 1] already, and each is boxed once
                 [(pt t/X) (pt t/Y)
                  (curve-value r-lut (double (pt t/R)))
                  (curve-value g-lut (double (pt t/G)))
                  (curve-value b-lut (double (pt t/B)))])))))))

(effects/register-effect!
 {:id :rgb-curves
  :name "RGB Curves"
  :category :calibration
  :timing :static
  :ui-hints {:renderer :rgb-curves
             :default-mode :visual}
  :parameters [{:key :r-curve-points
                :label "Red Curve"
                :type :curve-points
                :default [[0.0 0.0] [1.0 1.0]]}
               {:key :g-curve-points
                :label "Green Curve"
                :type :curve-points
                :default [[0.0 0.0] [1.0 1.0]]}
               {:key :b-curve-points
                :label "Blue Curve"
                :type :curve-points
                :default [[0.0 0.0] [1.0 1.0]]}]
  :apply-transducer rgb-curves-xf})


;; Axis Transform Effect (mirror and swap axes)


(defn- axis-transform-xf [time-ms bpm params ctx]
 (let [clamp? (:clamp-after? ctx true)
       resolved (effects/resolve-params-global params time-ms bpm ctx)
       mirror-x? (:mirror-x? resolved)
       mirror-y? (:mirror-y? resolved)
       swap-axes? (:swap-axes? resolved)]
   (map (fn [pt]
          (let [x (double (pt t/X)) y (double (pt t/Y))
                ;; Apply mirroring first
                x' (if mirror-x? (- x) x)
                y' (if mirror-y? (- y) y)
                ;; Then swap if needed
                final-x (if swap-axes? y' x')
                final-y (if swap-axes? x' y')]
            (t/update-point-xy pt final-x final-y clamp?))))))

(effects/register-effect!
 {:id :axis-transform
  :transforms-xy? true
  :name "Axis Transform"
  :category :calibration
  :timing :static
  :parameters [{:key :mirror-x?
                :label "Mirror X"
                :type :bool
                :default false}
               {:key :mirror-y?
                :label "Mirror Y"
                :type :bool
                :default false}
               {:key :swap-axes?
                :label "Swap Axes"
                :type :bool
                :default false}]
  :apply-transducer axis-transform-xf})
