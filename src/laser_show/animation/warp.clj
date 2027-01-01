(ns laser-show.animation.warp
  "The maths of projection geometry over -1..1: Lens's radial map, Scanner
   Geometry's terms, Grid Warp's mesh, Warp's handles, a quad's map (a homography when convex),
   and subdivide-moving, which adds points along long lit lines as it moves
   them. The ! fns move an io double[2] in place, point-kernel runs one per
   point, mesh-plan caches a mesh's plan. No registry: effects and routing share it."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u])
  (:import [laser_show.animation.frame Builder Frame]
           [laser_show.animation.kernel PointKernel]
           [clojure.lang IFn$OLO]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn point-kernel
  "A PointKernel moving each point by (move! io idx), io a double[2] holding
   its x, y in and out and idx its index; each bounded as t/bound-xy with
   clamp?."
  [move! clamp?]
  (let [io (double-array 2)]
    (reify PointKernel
      (run [_ a base idx]
        (aset io 0 (aget a base))
        (aset io 1 (aget a (inc base)))
        (.invokePrim ^IFn$OLO move! io idx)
        (k/set-xy! a base (aget io 0) (aget io 1) clamp?)))))

(defn- xy-of
  [move! x y]
  (let [io (double-array 2)]
    (aset io 0 (double x))
    (aset io 1 (double y))
    (move! io)
    [(aget io 0) (aget io 1)]))

(defn- move-to!
  ^doubles [^doubles io ^double x ^double y]
  (aset io 0 x)
  (aset io 1 y)
  io)

(defn lens!
  "Moves io's x, y by f(r²) / max(f(1), f(2)), f(s) = 1 + k·s: a pincushion
   pre-warp for k > 0 (the corners stay), a barrel one for k < 0 (the edge
   midpoints stay). The divisor keeps the field inside -1..1."
  [^double k ^doubles io]
  (k/with-doubles [[x y] io]
    (let [f (+ 1.0 (* k (+ (* x x) (* y y))))
          s (/ f (Math/max (+ 1.0 k) (+ 1.0 (* 2.0 k))))]
      (move-to! io (* x s) (* y s)))))

(defn lens-xy
  "[x' y'], lens! of k at x, y."
  [k x y]
  (xy-of #(lens! (double k) %) x y))

(def scanner-terms
  "Scanner Geometry's terms, in the order terms! reads them."
  [:pincushion-x :pincushion-y :bow-x :bow-y :linearity-x :linearity-y :shear-x :shear-y])

(defn terms!
  "Moves io's x, y by Scanner Geometry's terms t, a double[8] in scanner-terms'
   order, all read from the input point: x' = x + px·x·y² + bx·y² +
   lx·x·(1 − x²) + sx·y, and y' with the axes swapped."
  [^doubles t ^doubles io]
  (k/with-doubles [[px py bx by lx ly sx sy] t
                   [x y] io]
    (let [xx (* x x) yy (* y y)]
      (move-to! io
                (+ x (* px x yy) (* bx yy) (* lx x (- 1.0 xx)) (* sx y))
                (+ y (* py y xx) (* by xx) (* ly y (- 1.0 yy)) (* sy x))))))

(def ^:const max-step
  "The longest gap a warp leaves between two points of a lit line."
  0.1)

(def ^:private ^:const max-segments
  64)

(defn- segments
  ^long [^double dx ^double dy ^double step]
  (long (Math/min (double max-segments) (Math/ceil (/ (Math/hypot dx dy) step)))))

(def ^:private ^:const subdivide-room
  8)

(defn- add-bounded!
  [^Builder b ^doubles io clamp?]
  (.add b (t/bound-xy (aget io 0) clamp?) (t/bound-xy (aget io 1) clamp?)
        (aget io 2) (aget io 3) (aget io 4)))

(defn- steps-to
  ^long [^doubles a ^long qa ^double step]
  (if (and (pos? qa)
           (not (frame/dark-at? a qa))
           (Double/isFinite (aget a (- qa 5))) (Double/isFinite (aget a (- qa 4)))
           (Double/isFinite (aget a qa)) (Double/isFinite (aget a (inc qa))))
    (segments (- (aget a qa) (aget a (- qa 5))) (- (aget a (inc qa)) (aget a (- qa 4))) step)
    0))

(defn subdivide-moving
  "Frame f with points, in its colour, every step or less before each lit point
   far from the one before (none before the first or beside a non-finite x or
   y), each moved by (move! io idx) as point-kernel moves it: one pass."
  [^Frame f step ^clojure.lang.IFn$OLO move! clamp?]
  (let [^doubles a (.-a f)
        n (.-n f)
        step (double step)
        io (double-array 5)
        b (frame/builder (+ n subdivide-room))]
    (loop [i 0 idx 0]
      (if (< i n)
        (let [qa (* 5 i)
              k (steps-to a qa step)
              ax (if (pos? k) (aget a (- qa 5)) 0.0)
              ay (if (pos? k) (aget a (- qa 4)) 0.0)
              dx (- (aget a qa) ax)
              dy (- (aget a (inc qa)) ay)]
          (dotimes [j (dec k)]
            (let [t (/ (double (inc j)) (double k))]
              (aset io 0 (+ ax (* t dx)))
              (aset io 1 (+ ay (* t dy)))
              (System/arraycopy a (+ qa 2) io 2 3)
              (.invokePrim move! io (+ idx j))
              (add-bounded! b io clamp?)))
          (System/arraycopy a qa io 0 5)
          (.invokePrim move! io (+ idx (Math/max 0 (dec k))))
          (add-bounded! b io clamp?)
          (recur (inc i) (+ idx (Math/max 1 k))))
        (.build b)))))

(def corner-keys
  "A quad's corners, in the order a corner array holds them."
  [:tl-x :tl-y :tr-x :tr-y :bl-x :bl-y :br-x :br-y])

(defn corner-array
  "corners {:tl-x … :br-y} as a double[8] in corner-keys' order, NaN for a
   corner that isn't a finite number."
  ^doubles [corners]
  (let [c (double-array 8)]
    (dotimes [k 8]
      (aset c k (cue-timing/finite-or (get corners (nth corner-keys k)) Double/NaN)))
    c))

(defmacro ^:private turn
  [ax ay bx by cx cy]
  `(- (* (- ~bx ~ax) (- ~cy ~by)) (* (- ~by ~ay) (- ~cx ~bx))))

(defn convex-corners?
  "Do the corners of c, a corner-array, make a strictly convex quad, either
   way round? A corner that isn't finite makes none."
  [^doubles c]
  (k/with-doubles [[tl-x tl-y tr-x tr-y bl-x bl-y br-x br-y] c]
    (and (loop [i 0] (or (= i 8) (and (Double/isFinite (aget c i)) (recur (inc i)))))
         (let [t0 (turn bl-x bl-y br-x br-y tr-x tr-y)
               t1 (turn br-x br-y tr-x tr-y tl-x tl-y)
               t2 (turn tr-x tr-y tl-x tl-y bl-x bl-y)
               t3 (turn tl-x tl-y bl-x bl-y br-x br-y)]
           (or (and (> t0 0.0) (> t1 0.0) (> t2 0.0) (> t3 0.0))
               (and (< t0 0.0) (< t1 0.0) (< t2 0.0) (< t3 0.0)))))))

(defn convex?
  "Do corners {:tl-x :tl-y :tr-x :tr-y :bl-x :bl-y :br-x :br-y} make a
   strictly convex quad, either way round? A corner that isn't two finite
   numbers makes none."
  [corners]
  (convex-corners? (corner-array corners)))

(defn solve-homography!
  "Writes into h, a double[8] [a b c d e f g h], the homography taking the
   unit square (u = (x + 1)/2, v = (y + 1)/2) to the corners of c, a
   corner-array; returns h."
  [^doubles c ^doubles h]
  (k/with-doubles [[tl-x tl-y tr-x tr-y bl-x bl-y br-x br-y] c]
    (let [dx1 (- br-x tr-x) dy1 (- br-y tr-y)
          dx2 (- tl-x tr-x) dy2 (- tl-y tr-y)
          dx3 (- (+ (- bl-x br-x) tr-x) tl-x) dy3 (- (+ (- bl-y br-y) tr-y) tl-y)
          den (- (* dx1 dy2) (* dx2 dy1))
          wu (/ (- (* dx3 dy2) (* dx2 dy3)) den)
          wv (/ (- (* dx1 dy3) (* dx3 dy1)) den)]
      (aset h 0 (+ (- br-x bl-x) (* wu br-x)))
      (aset h 1 (+ (- tl-x bl-x) (* wv tl-x)))
      (aset h 2 bl-x)
      (aset h 3 (+ (- br-y bl-y) (* wu br-y)))
      (aset h 4 (+ (- tl-y bl-y) (* wv tl-y)))
      (aset h 5 bl-y)
      (aset h 6 wu)
      (aset h 7 wv)
      h)))

(defn apply-bilinear!
  "Moves io's x, y by the blend of c's corners, c a corner-array."
  [^doubles c ^doubles io]
  (k/with-doubles [[tl-x tl-y tr-x tr-y bl-x bl-y br-x br-y] c
                   [x y] io]
    (let [u (/ (+ x 1.0) 2.0)
          v (/ (+ y 1.0) 2.0)
          bl (* (- 1.0 u) (- 1.0 v))
          br (* u (- 1.0 v))
          tl (* (- 1.0 u) v)
          tr (* u v)]
      (move-to! io
                (+ (* bl bl-x) (* br br-x) (* tl tl-x) (* tr tr-x))
                (+ (* bl bl-y) (* br br-y) (* tl tl-y) (* tr tr-y))))))

(def ^:private ^:const min-w
  1e-6)

(defn apply-homography!
  "Moves io's x, y by h, solve-homography!'s for the corner-array c. Where
   the homography has no finite image (c folds, or w, its divisor, is under
   min-w: the point is at or past its horizon), by apply-bilinear! of c."
  [^doubles c ^doubles h ^doubles io]
  (k/with-doubles [[xu xv x0 yu yv y0 wu wv] h
                   [from-x from-y] io]
    (let [u (/ (+ from-x 1.0) 2.0)
          v (/ (+ from-y 1.0) 2.0)
          w (+ (* wu u) (* wv v) 1.0)
          x (/ (+ (* xu u) (* xv v) x0) w)
          y (/ (+ (* yu u) (* yv v) y0) w)]
      (if (and (> w min-w) (Double/isFinite x) (Double/isFinite y))
        (move-to! io x y)
        (apply-bilinear! c io)))))

(defn quad-map
  "The field's corners to corners {:tl-x … :br-y}: when convex, the homography
   {:kind :homography :h [a b c d e f g h] :corners corners} over u = (x + 1)/2,
   v = (y + 1)/2, which keeps lines straight; else {:kind :bilinear :corners}."
  [corners]
  (let [c (corner-array corners)]
    (if (convex-corners? c)
      {:kind :homography :h (vec (solve-homography! c (double-array 8))) :corners corners}
      {:kind :bilinear :corners corners})))

(defn quad-xy
  "[x' y'], where quad-map's m takes the point x, y."
  [m x y]
  (let [c (corner-array (:corners m))]
    (if (= :homography (:kind m))
      (let [h (double-array (:h m))] (xy-of #(apply-homography! c h %) x y))
      (xy-of #(apply-bilinear! c %) x y))))

(def ^:const mesh-min-size
  "The fewest columns, or rows, a Grid Warp mesh has."
  2)

(def ^:const mesh-max-size
  "The most columns, or rows, a Grid Warp mesh has."
  9)

(defn mesh-coord
  "Position over -1..1 of node index i among n evenly spaced nodes."
  ^double [^long i ^long n]
  (- (/ (* 2.0 (double i)) (double (dec n))) 1.0))

(defn identity-mesh
  "The mesh of cols × rows nodes that moves nothing: {:cols :rows :points},
   the nodes [x y] evenly over -1..1, row by row from the bottom, x fastest."
  [cols rows]
  (let [cols (long cols) rows (long rows)]
    {:cols cols
     :rows rows
     :points (vec (for [j (range rows) i (range cols)] [(mesh-coord i cols) (mesh-coord j rows)]))}))

(def default-mesh
  "The 3 × 3 identity-mesh: Grid Warp's default, and what read-mesh makes
   of a value that isn't a mesh."
  (identity-mesh 3 3))

(defn- finite-number? [v]
  (some? (cue-timing/finite v)))

(defn mesh-size?
  "Is n an int in mesh-min-size..mesh-max-size?"
  [n]
  (and (int? n) (<= mesh-min-size (long n) mesh-max-size)))

(defn read-mesh
  "v when it is a mesh, {:cols :rows :points} with cols and rows 2..9 and
   cols × rows finite [x y] nodes; else default-mesh."
  [v]
  (let [{:keys [cols rows points]} (when (map? v) v)]
    (if (and (mesh-size? cols) (mesh-size? rows)
             (vector? points) (= (* (long cols) (long rows)) (count points))
             (every? (fn [p] (and (sequential? p) (= 2 (count p)) (every? finite-number? p))) points))
      v
      default-mesh)))

(defn identity-mesh?
  "Does mesh, as read-mesh reads it, move nothing?"
  [mesh]
  (let [{:keys [cols rows points]} mesh]
    (every? true? (map (fn [[x y] [ix iy]] (and (== (double x) (double ix)) (== (double y) (double iy))))
                       points (:points (identity-mesh cols rows))))))

(defn- plan-of
  [mesh]
  (let [{:keys [cols rows points]} mesh]
    {:cols (long cols)
     :rows (long rows)
     :xs (double-array (map #(double (first %)) points))
     :ys (double-array (map #(double (second %)) points))}))

(defmacro ^:private blend
  [vs k cols s t]
  `(let [vs# ~(with-meta vs {:tag 'doubles}) k# ~k cols# ~cols s# ~s t# ~t]
     (+ (* (- 1.0 s#) (- 1.0 t#) (aget vs# k#)) (* s# (- 1.0 t#) (aget vs# (inc k#)))
        (* (- 1.0 s#) t# (aget vs# (+ k# cols#))) (* s# t# (aget vs# (+ k# cols# 1))))))

(defn mesh!
  "Moves io's x, y by a mesh-plan: bilinear in its cell of the regular grid of
   nodes; a point outside -1..1 goes by the nearest edge cell, and one that
   isn't finite stays so, for the sanitizer to drop."
  [plan ^doubles io]
  (let [cols (long (:cols plan)) rows (long (:rows plan))
        fx (* (/ (+ (aget io 0) 1.0) 2.0) (double (dec cols)))
        fy (* (/ (+ (aget io 1) 1.0) 2.0) (double (dec rows)))
        i (long (Math/clamp (Math/floor fx) 0.0 (double (- cols 2))))
        j (long (Math/clamp (Math/floor fy) 0.0 (double (- rows 2))))
        s (- fx (double i))
        t (- fy (double j))
        k (+ (* j cols) i)]
    (aset io 0 (blend (:xs plan) k cols s t))
    (aset io 1 (blend (:ys plan) k cols s t))
    io))

(defn mesh-xy
  "[x' y'] where mesh, as read-mesh reads it, takes the point x, y (mesh!)."
  [mesh x y]
  (let [plan (plan-of mesh)] (xy-of #(mesh! plan %) x y)))

(def ^:private ^:const plan-cache-size 16)

(defonce ^:private !mesh-plans
  (atom []))

(defn mesh-plan
  "The plan mesh! warps by for v as read-mesh reads it, nil for an identity
   mesh (Grid Warp at rest): kept for the last 16 values asked for, so a
   frame builds none for a mesh it has seen."
  [v]
  (if-let [[_ plan] (u/seek #(= v (first %)) @!mesh-plans)]
    plan
    (let [mesh (read-mesh v)
          plan (when-not (identity-mesh? mesh) (plan-of mesh))]
      (swap! !mesh-plans #(into [[v plan]] (take (dec plan-cache-size)) %))
      plan)))

(defn resample-mesh
  "A cols × rows mesh that warps as mesh does: mesh-xy at each node of the
   new size's identity-mesh."
  [mesh cols rows]
  (let [plan (plan-of mesh)]
    (update (identity-mesh cols rows) :points
            (fn [nodes] (mapv (fn [[x y]] (xy-of #(mesh! plan %) x y)) nodes)))))

(def ^:const handle-size
  "The columns, and the rows, of Warp's handles."
  4)

(defn handle-key
  "The param holding the :x or :y (axis) of Warp's handle in column i from the
   left, row j from the bottom, each 0..3: :x-0-3 is the top left's x."
  [axis i j]
  (keyword (str (name axis) "-" i "-" j)))

(def handle-keys
  "Warp's params, in the order a handle array holds them: each handle's x, then
   its y, row by row from the bottom."
  (vec (for [j (range handle-size) i (range handle-size) axis [:x :y]]
         (handle-key axis i j))))

(def handle-identity
  "Warp's params when it moves nothing, {param-key number}: the handles evenly
   over -1..1."
  (zipmap handle-keys (mapcat identity (:points (identity-mesh handle-size handle-size)))))

(defn handle-array
  "values {param-key number} as a double[32] in handle-keys' order, a param
   missing or not finite at handle-identity's."
  ^doubles [values]
  (double-array (map #(cue-timing/finite-or (get values %) (handle-identity %)) handle-keys)))

(defn- cubic
  ^double [^long n ^double u]
  (let [t (* 3.0 u)]
    (case n
      0 (* -0.0625 (- t 1.0) (+ t 1.0) (- u 1.0))
      1 (* 0.5625 (- t 1.0) (- (* u u) 1.0))
      2 (* -0.5625 (+ t 1.0) (- (* u u) 1.0))
      (* 0.0625 (- t 1.0) (+ t 1.0) (+ u 1.0)))))

(defn handles!
  "Moves io's x, y by Warp's handles h, a handle-array: the cubic surface in x
   and y through all of them. A point outside -1..1 moves as far as the nearest
   point of the edge does, and one that isn't finite stays so."
  [^doubles h ^doubles io]
  (let [x (aget io 0) y (aget io 1)
        u (Math/clamp x -1.0 1.0)
        v (Math/clamp y -1.0 1.0)
        u0 (cubic 0 u) u1 (cubic 1 u) u2 (cubic 2 u) u3 (cubic 3 u)
        v0 (cubic 0 v) v1 (cubic 1 v) v2 (cubic 2 v) v3 (cubic 3 v)]
    (loop [j 0 sx 0.0 sy 0.0]
      (if (< j (long handle-size))
        (let [k (* 8 j)
              w (case j 0 v0 1 v1 2 v2 v3)]
          (recur (inc j)
                 (+ sx (* w (+ (* u0 (aget h k)) (* u1 (aget h (+ k 2))) (* u2 (aget h (+ k 4))) (* u3 (aget h (+ k 6))))))
                 (+ sy (* w (+ (* u0 (aget h (+ k 1))) (* u1 (aget h (+ k 3))) (* u2 (aget h (+ k 5))) (* u3 (aget h (+ k 7))))))))
        (do (aset io 0 (+ sx (- x u)))
            (aset io 1 (+ sy (- y v)))
            io)))))

(defn handles-xy
  "[x' y'] where Warp's handles h, a handle-array, take the point x, y."
  [h x y]
  (xy-of #(handles! h %) x y))
