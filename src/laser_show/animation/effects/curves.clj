(ns laser-show.animation.effects.curves
  "Catmull-Rom curves through normalized 0..1 control points, as a 256-entry
   lookup table for the RGB curves effect and as samples for its editor.")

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

(defn- interpolate-y-at-x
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
  "A 256-entry vector of values in 0..1 interpolated through control points
   [[x y] …] in 0..1, sorted by x."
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
  "num-samples [x y] points (0..1) along the curve through control-points,
   for drawing it."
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
