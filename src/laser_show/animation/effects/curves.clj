(ns laser-show.animation.effects.curves
  "Spline interpolation algorithms and LUT generation for RGB curve editor.
   
   Implements Catmull-Rom spline interpolation for smooth curve rendering
   and lookup table (LUT) generation for efficient color transformation.
   
   All control points use NORMALIZED values (0.0-1.0):
   
   Usage:
   (def points [[0.0 0.0] [0.25 0.31] [0.75 0.86] [1.0 1.0]])
   (def lut (generate-curve-lut points))
   ;; => 256-entry vector with smooth interpolation through control points")

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def identity-points
  "The curve that leaves every value as it is: just the corners (0, 0) and
   (1, 1). An RGB Curves channel starts as it."
  [[0.0 0.0] [1.0 1.0]])

(defn- catmull-rom-segment
  [[x0' y0'] [x1' y1'] [x2' y2'] [x3' y3'] t]
  (let [t (double t)
        x0 (double x0') y0 (double y0')
        x1 (double x1') y1 (double y1')
        x2 (double x2') y2 (double y2')
        x3 (double x3') y3 (double y3')
        t2 (* t t)
        t3 (* t2 t)
        b0 (* 0.5 (+ (- t3) (* 2.0 t2) (- t)))
        b1 (* 0.5 (+ (* 3.0 t3) (* -5.0 t2) 2.0))
        b2 (* 0.5 (+ (* -3.0 t3) (* 4.0 t2) t))
        b3 (* 0.5 (+ t3 (- t2)))
        x (+ (* b0 x0) (* b1 x1) (* b2 x2) (* b3 x3))
        y (+ (* b0 y0) (* b1 y1) (* b2 y2) (* b3 y3))]
    [x y]))

(defn interpolate-y-at-x
  "Interpolate Y value at a specific X coordinate using Catmull-Rom spline.
   
   Control points must be sorted by X coordinate.
   For X values outside the control point range, clamps to endpoint values.
   
   Parameters:
   - control-points: Sorted vector of [x y] points
   - target-x: X coordinate to interpolate at
   
   Returns interpolated Y value."
  ^double [control-points ^double target-x]
  (let [n (long (count control-points))]
    (cond
      (= n 1)
      (double (second (first control-points)))
      
      (= n 2)
      (let [[x0' y0'] (first control-points)
            [x1' y1'] (second control-points)
            x0 (double x0') y0 (double y0')
            x1 (double x1') y1 (double y1')]
        (if (== x0 x1)
          y0
          (let [t (/ (- target-x x0) (- x1 x0))
                t-clamped (Math/clamp t 0.0 1.0)]
            (+ y0 (* t-clamped (- y1 y0))))))
      
      :else
      (let [segment-idx (long (loop [i (long 0)]
                                (if (>= i (dec n))
                                  (- n 2)
                                  (let [pt-curr (nth control-points i)
                                        pt-next (nth control-points (inc i))
                                        x-curr (double (nth pt-curr 0))
                                        x-next (double (nth pt-next 0))]
                                    (if (and (>= target-x x-curr) (< target-x x-next))
                                      i
                                      (recur (inc i)))))))
            p0-idx (max 0 (dec segment-idx))
            p2-idx (min (dec n) (inc segment-idx))
            p3-idx (min (dec n) (+ segment-idx 2))
            p0 (nth control-points p0-idx)
            p1 (nth control-points segment-idx)
            p2 (nth control-points p2-idx)
            p3 (nth control-points p3-idx)
            x1 (double (nth p1 0))
            x2 (double (nth p2 0))
            t (if (== x1 x2)
                0.0
                (Math/clamp (/ (- target-x x1) (- x2 x1)) 0.0 1.0))
            result (catmull-rom-segment p0 p1 p2 p3 t)]
        (double (nth result 1))))))

(defn generate-curve-lut
  "Generate 256-entry lookup table from NORMALIZED control points.
   
   Takes a vector of control points [[x0 y0] [x1 y1] ...] sorted by X,
   where X and Y are normalized values in [0.0, 1.0] range.
   Returns a vector of 256 normalized float values (0.0-1.0).
   
   Parameters:
   - control-points: Vector of [x y] pairs with normalized values, sorted by X
   
   Returns vector of 256 floats in [0.0, 1.0] range."
  [control-points]
  (if (or (nil? control-points) (empty? control-points))
    (mapv (fn [i] (/ (double i) 255.0)) (range 256))
    (let [sorted-points (vec (sort-by first control-points))]
      (mapv (fn [input]
              (let [normalized-input (/ (double input) 255.0)
                    y (interpolate-y-at-x sorted-points normalized-input)]
                (Math/clamp y 0.0 1.0)))
            (range 256)))))

(defn- at-corner? [point ^double v]
  (and (sequential? point)
       (let [[x y] point]
         (and (number? x) (number? y) (== (double x) v) (== (double y) v)))))

(defn identity-curve?
  "Do control-points leave every value as it is: none (generate-curve-lut's
   identity), or just the corners (0, 0) and (1, 1)? A point between them,
   even on the diagonal, bends the spline, so such a curve isn't."
  [control-points]
  (or (nil? control-points)
      (and (sequential? control-points)
           (case (count control-points)
             0 true
             2 (let [[a b] control-points]
                 (or (and (at-corner? a 0.0) (at-corner? b 1.0))
                     (and (at-corner? a 1.0) (at-corner? b 0.0))))
             false))))

(defn sample-curve-for-display
  "Sample the curve at regular intervals for smooth rendering.
   
   Returns a sequence of [x y] points suitable for drawing a path.
   All values are normalized (0.0-1.0).
   Samples at higher resolution (typically 256 points) for smooth appearance.
   
   Parameters:
   - control-points: Vector of [x y] control points (normalized 0.0-1.0)
   - num-samples: Number of sample points (default 256)
   
   Returns vector of [x y] pairs for drawing (normalized 0.0-1.0)."
  ([control-points]
   (sample-curve-for-display control-points 256))
  ([control-points num-samples]
   (if (or (nil? control-points) (empty? control-points))
     identity-points
     (let [sorted-points (vec (sort-by first control-points))
           num-samples-long (long num-samples)
           step (/ 1.0 (double (dec num-samples-long)))]
       (mapv (fn [i]
               (let [x (* (double i) step)
                     y (interpolate-y-at-x sorted-points x)]
                 [(Math/clamp x 0.0 1.0)
                  (Math/clamp y 0.0 1.0)]))
             (range num-samples-long))))))
