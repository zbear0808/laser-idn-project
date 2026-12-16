(ns laser-show.animation.warp
  "The maths of projection geometry, pure, over -1..1: Lens's fitted radial
   map, Scanner Geometry's per-axis terms, Grid Warp's mesh, a quad's map (a
   homography when it is convex), and subdivide, which
   adds points along long lit lines so that a warp bends them. No registry:
   effects and routing share it."
  (:require [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn lens-xy
  "[x' y'] = [x y] · f(r²) / max(f(1), f(2)), f(s) = 1 + k·s: a pincushion
   pre-warp for k > 0 (the corners stay), a barrel one for k < 0 (the edge
   midpoints stay). The divisor keeps the field inside -1..1."
  [^double k ^double x ^double y]
  (let [f (+ 1.0 (* k (+ (* x x) (* y y))))
        s (/ f (Math/max (+ 1.0 k) (+ 1.0 (* 2.0 k))))]
    [(* x s) (* y s)]))

(defn terms-xy
  "[x' y'] for Scanner Geometry's terms t {:pincushion-x :pincushion-y :bow-x
   :bow-y :linearity-x :linearity-y :shear-x :shear-y}, doubles, all read
   from the input point: x' = x + px·x·y² + bx·y² + lx·x·(1 − x²) + sx·y,
   and y' likewise with the axes swapped."
  [{:keys [pincushion-x pincushion-y bow-x bow-y linearity-x linearity-y shear-x shear-y]} ^double x ^double y]
  (let [xx (* x x) yy (* y y)]
    [(+ x (* (double pincushion-x) x yy) (* (double bow-x) yy) (* (double linearity-x) x (- 1.0 xx)) (* (double shear-x) y))
     (+ y (* (double pincushion-y) y xx) (* (double bow-y) xx) (* (double linearity-y) y (- 1.0 yy)) (* (double shear-y) x))]))

(def ^:const max-step
  "The longest gap a warp leaves between two points of a lit line."
  0.1)

(def ^:private ^:const max-segments
  64)

(defn- finite-xy?
  [pt]
  (and (Double/isFinite (t/channel pt t/X)) (Double/isFinite (t/channel pt t/Y))))

(defn subdivide
  "A transducer over points: before each lit point more than step from the
   point before it, evenly spaced points from that one, in the lit point's
   colour, so no gap is wider than step. A blanked point, the first, and a
   point either side of a non-finite one get none. It holds one point."
  [step]
  (let [step (double step)]
    (fn [rf]
      (let [prev (volatile! nil)]
        (fn
          ([] (rf))
          ([result] (rf result))
          ([result pt]
           (let [p @prev]
             (vreset! prev pt)
             (if (and p (not (t/blanked? pt)) (finite-xy? p) (finite-xy? pt))
               (let [ax (double (p t/X)) ay (double (p t/Y))
                     dx (- (double (pt t/X)) ax) dy (- (double (pt t/Y)) ay)
                     n (Math/min max-segments (long (Math/ceil (/ (Math/hypot dx dy) step))))]
                 (loop [i 1 acc result]
                   (cond
                     (reduced? acc) acc
                     (< i n) (let [f (/ (double i) (double n))]
                               (recur (inc i) (rf acc [(+ ax (* f dx)) (+ ay (* f dy)) (pt t/R) (pt t/G) (pt t/B)])))
                     :else (rf acc pt))))
               (rf result pt)))))))))

(defn- corner-loop
  [{:keys [bl-x bl-y br-x br-y tr-x tr-y tl-x tl-y]}]
  [[bl-x bl-y] [br-x br-y] [tr-x tr-y] [tl-x tl-y]])

(defn convex?
  "Do corners {:tl-x :tl-y :tr-x :tr-y :bl-x :bl-y :br-x :br-y}, finite
   numbers each, make a strictly convex quad, either way round?"
  [corners]
  (let [ps (corner-loop corners)]
    (and (every? (fn [[x y]] (and (number? x) (number? y) (Double/isFinite (double x)) (Double/isFinite (double y)))) ps)
         (let [turns (mapv (fn [i]
                             (let [[ax ay] (nth ps i)
                                   [bx by] (nth ps (mod (inc (long i)) 4))
                                   [cx cy] (nth ps (mod (+ (long i) 2) 4))]
                               (- (* (- (double bx) (double ax)) (- (double cy) (double by)))
                                  (* (- (double by) (double ay)) (- (double cx) (double bx))))))
                           (range 4))]
           (or (every? #(pos? (double %)) turns) (every? #(neg? (double %)) turns))))))

(defn- homography
  [corners]
  (let [[[x0 y0] [x1 y1] [x2 y2] [x3 y3]] (corner-loop corners)
        x0 (double x0) y0 (double y0) x1 (double x1) y1 (double y1)
        x2 (double x2) y2 (double y2) x3 (double x3) y3 (double y3)
        dx1 (- x1 x2) dy1 (- y1 y2)
        dx2 (- x3 x2) dy2 (- y3 y2)
        dx3 (- (+ (- x0 x1) x2) x3) dy3 (- (+ (- y0 y1) y2) y3)
        den (- (* dx1 dy2) (* dx2 dy1))
        g (/ (- (* dx3 dy2) (* dx2 dy3)) den)
        h (/ (- (* dx1 dy3) (* dx3 dy1)) den)]
    [(+ (- x1 x0) (* g x1)) (+ (- x3 x0) (* h x3)) x0
     (+ (- y1 y0) (* g y1)) (+ (- y3 y0) (* h y3)) y0
     g h]))

(defn quad-map
  "The map that takes the field's corners to corners {:tl-x … :br-y}: for a
   convex quad its homography, {:kind :homography :h [a b c d e f g h]} over
   u = (x + 1)/2, v = (y + 1)/2, which keeps lines straight; else
   {:kind :bilinear :corners corners}, the corners blended."
  [corners]
  (if (convex? corners)
    {:kind :homography :h (homography corners)}
    {:kind :bilinear :corners corners}))

(defn- bilinear-xy
  [{:keys [tl-x tl-y tr-x tr-y bl-x bl-y br-x br-y]} ^double x ^double y]
  (let [u (/ (+ x 1.0) 2.0)
        v (/ (+ y 1.0) 2.0)
        one-minus-u (- 1.0 u)
        one-minus-v (- 1.0 v)]
    [(+ (* one-minus-u one-minus-v (double bl-x))
        (* u one-minus-v (double br-x))
        (* one-minus-u v (double tl-x))
        (* u v (double tr-x)))
     (+ (* one-minus-u one-minus-v (double bl-y))
        (* u one-minus-v (double br-y))
        (* one-minus-u v (double tl-y))
        (* u v (double tr-y)))]))

(defn quad-xy
  "[x' y'], where quad-map's m takes the point x, y."
  [m ^double x ^double y]
  (if (= :homography (:kind m))
    (let [[a b c d e f g h] (:h m)
          u (/ (+ x 1.0) 2.0)
          v (/ (+ y 1.0) 2.0)
          w (+ (* (double g) u) (* (double h) v) 1.0)]
      [(/ (+ (* (double a) u) (* (double b) v) (double c)) w)
       (/ (+ (* (double d) u) (* (double e) v) (double f)) w)])
    (bilinear-xy (:corners m) x y)))

(def ^:const mesh-min-size
  "The fewest columns, or rows, a Grid Warp mesh has."
  2)

(def ^:const mesh-max-size
  "The most columns, or rows, a Grid Warp mesh has."
  9)

(defn identity-mesh
  "The mesh of cols × rows nodes that moves nothing: {:cols :rows :points},
   the nodes [x y] evenly over -1..1, row by row from the bottom, x fastest."
  [cols rows]
  (let [cols (long cols) rows (long rows)
        at (fn [i n] (- (/ (* 2.0 (double i)) (double (dec (long n)))) 1.0))]
    {:cols cols
     :rows rows
     :points (vec (for [j (range rows) i (range cols)] [(at i cols) (at j rows)]))}))

(defn- finite-number? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- mesh-size? [n]
  (and (int? n) (<= mesh-min-size (long n) mesh-max-size)))

(defn read-mesh
  "v when it is a mesh, {:cols :rows :points} with cols and rows 2..9 and
   cols × rows finite [x y] nodes; else the 3 × 3 identity-mesh."
  [v]
  (let [{:keys [cols rows points]} (when (map? v) v)]
    (if (and (mesh-size? cols) (mesh-size? rows)
             (vector? points) (= (* (long cols) (long rows)) (count points))
             (every? (fn [p] (and (sequential? p) (= 2 (count p)) (every? finite-number? p))) points))
      v
      (identity-mesh 3 3))))

(defn identity-mesh?
  "Does mesh, as read-mesh reads it, move nothing?"
  [mesh]
  (let [{:keys [cols rows points]} mesh]
    (every? true? (map (fn [[x y] [ix iy]] (and (== (double x) (double ix)) (== (double y) (double iy))))
                       points (:points (identity-mesh cols rows))))))

(defn- cell
  [^double v ^long n]
  (let [f (* (/ (+ v 1.0) 2.0) (double (dec n)))
        i (Math/clamp (long (Math/floor f)) 0 (- n 2))]
    [i (- f (double i))]))

(defn mesh-xy
  "[x' y'] where mesh, as read-mesh reads it, takes the point x, y: bilinear
   in its cell of the regular grid of nodes; a point outside -1..1 goes by
   the nearest edge cell."
  [mesh ^double x ^double y]
  (let [{:keys [cols rows points]} mesh
        cols (long cols)
        [i s] (cell x cols)
        [j t] (cell y (long rows))
        i (long i) j (long j) s (double s) t (double t)
        node (fn [di dj] (nth points (+ (* (+ j (long dj)) cols) i (long di))))
        [ax ay] (node 0 0) [bx by] (node 1 0) [cx cy] (node 0 1) [dx dy] (node 1 1)
        blend (fn ^double [a b c d]
                (+ (* (- 1.0 s) (- 1.0 t) (double a)) (* s (- 1.0 t) (double b))
                   (* (- 1.0 s) t (double c)) (* s t (double d))))]
    [(blend ax bx cx dx) (blend ay by cy dy)]))

(defn resample-mesh
  "A cols × rows mesh that warps as mesh does: mesh-xy at each node of the
   new size's identity-mesh."
  [mesh cols rows]
  (update (identity-mesh cols rows) :points
          (fn [nodes] (mapv (fn [[x y]] (mesh-xy mesh x y)) nodes))))
