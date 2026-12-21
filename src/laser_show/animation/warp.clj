(ns laser-show.animation.warp
  "The maths of projection geometry over -1..1: Lens's radial map, Scanner
   Geometry's per-axis terms, Grid Warp's mesh, a quad's map (a homography
   when convex), and subdivide, which adds points along long lit lines. The
   ! fns move an io double[2] in place, point-kernel runs one per point, and
   mesh-plan caches a mesh's plan. No registry: effects and routing share it."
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
   its x, y in and out and idx its index; clamp? as t/update-point-xy."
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

(defn lens!
  "Moves io's x, y by f(r²) / max(f(1), f(2)), f(s) = 1 + k·s: a pincushion
   pre-warp for k > 0 (the corners stay), a barrel one for k < 0 (the edge
   midpoints stay). The divisor keeps the field inside -1..1."
  [^double k ^doubles io]
  (let [x (aget io 0) y (aget io 1)
        f (+ 1.0 (* k (+ (* x x) (* y y))))
        s (/ f (Math/max (+ 1.0 k) (+ 1.0 (* 2.0 k))))]
    (aset io 0 (* x s))
    (aset io 1 (* y s))
    io))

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
  (let [x (aget io 0) y (aget io 1)
        xx (* x x) yy (* y y)]
    (aset io 0 (+ x (* (aget t 0) x yy) (* (aget t 2) yy) (* (aget t 4) x (- 1.0 xx)) (* (aget t 6) y)))
    (aset io 1 (+ y (* (aget t 1) y xx) (* (aget t 3) xx) (* (aget t 5) y (- 1.0 yy)) (* (aget t 7) x)))
    io))

(def ^:const max-step
  "The longest gap a warp leaves between two points of a lit line."
  0.1)

(def ^:private ^:const max-segments
  64)

(defn- finite-xy?
  [pt]
  (and (Double/isFinite (t/channel pt t/X)) (Double/isFinite (t/channel pt t/Y))))

(defn- segments
  ^long [^double dx ^double dy ^double step]
  (Math/min max-segments (long (Math/ceil (/ (Math/hypot dx dy) step)))))

(defn subdivide
  "A transducer adding evenly spaced points, in its colour, before each lit point
   more than step from the one before; a blanked point, the first, and one
   beside a non-finite point get none. It holds one point."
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
                     n (segments dx dy step)]
                 (loop [i 1 acc result]
                   (cond
                     (reduced? acc) acc
                     (< i n) (let [f (/ (double i) (double n))]
                               (recur (inc i) (rf acc [(+ ax (* f dx)) (+ ay (* f dy)) (pt t/R) (pt t/G) (pt t/B)])))
                     :else (rf acc pt))))
               (rf result pt)))))))))

(def ^:private ^:const subdivide-room
  8)

(defmacro ^:private add-moved!
  [b io move! idx clamp?]
  `(let [^Builder b# ~b ^"[D" io# ~io clamp?# ~clamp?]
     (.invokePrim ~(with-meta move! {:tag 'clojure.lang.IFn$OLO}) io# (long ~idx))
     (.add b# (t/bound-xy (aget io# 0) clamp?#) (t/bound-xy (aget io# 1) clamp?#)
           (aget io# 2) (aget io# 3) (aget io# 4))))

(defn- steps-to
  ^long [^doubles a ^long qa ^double step]
  (if (and (pos? qa)
           (not (t/blanked-rgb? (aget a (+ qa 2)) (aget a (+ qa 3)) (aget a (+ qa 4))))
           (Double/isFinite (aget a (- qa 5))) (Double/isFinite (aget a (- qa 4)))
           (Double/isFinite (aget a qa)) (Double/isFinite (aget a (inc qa))))
    (segments (- (aget a qa) (aget a (- qa 5))) (- (aget a (inc qa)) (aget a (- qa 4))) step)
    0))

(defn subdivide-moving
  "Frame f through subdivide at step, then each point moved by (move! io
   idx) as point-kernel moves it, idx counting the points out, and bounded
   as t/update-point-xy bounds it: one pass, built through frame/builder."
  [^Frame f step move! clamp?]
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
              (add-moved! b io move! (+ idx j) clamp?)))
          (System/arraycopy a qa io 0 5)
          (add-moved! b io move! (+ idx (Math/max 0 (dec k))) clamp?)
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
  (let [dx (aget c 0) dy (aget c 1) cx (aget c 2) cy (aget c 3)
        ax (aget c 4) ay (aget c 5) bx (aget c 6) by (aget c 7)]
    (and (loop [k 0] (or (= k 8) (and (Double/isFinite (aget c k)) (recur (inc k)))))
         (let [t0 (turn ax ay bx by cx cy)
               t1 (turn bx by cx cy dx dy)
               t2 (turn cx cy dx dy ax ay)
               t3 (turn dx dy ax ay bx by)]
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
  (let [x0 (aget c 4) y0 (aget c 5) x1 (aget c 6) y1 (aget c 7)
        x2 (aget c 2) y2 (aget c 3) x3 (aget c 0) y3 (aget c 1)
        dx1 (- x1 x2) dy1 (- y1 y2)
        dx2 (- x3 x2) dy2 (- y3 y2)
        dx3 (- (+ (- x0 x1) x2) x3) dy3 (- (+ (- y0 y1) y2) y3)
        den (- (* dx1 dy2) (* dx2 dy1))
        g (/ (- (* dx3 dy2) (* dx2 dy3)) den)
        hh (/ (- (* dx1 dy3) (* dx3 dy1)) den)]
    (aset h 0 (+ (- x1 x0) (* g x1)))
    (aset h 1 (+ (- x3 x0) (* hh x3)))
    (aset h 2 x0)
    (aset h 3 (+ (- y1 y0) (* g y1)))
    (aset h 4 (+ (- y3 y0) (* hh y3)))
    (aset h 5 y0)
    (aset h 6 g)
    (aset h 7 hh)
    h))

(defn apply-bilinear!
  "Moves io's x, y by the blend of c's corners, c a corner-array."
  [^doubles c ^doubles io]
  (let [u (/ (+ (aget io 0) 1.0) 2.0)
        v (/ (+ (aget io 1) 1.0) 2.0)
        one-minus-u (- 1.0 u)
        one-minus-v (- 1.0 v)]
    (aset io 0 (+ (* one-minus-u one-minus-v (aget c 4))
                  (* u one-minus-v (aget c 6))
                  (* one-minus-u v (aget c 0))
                  (* u v (aget c 2))))
    (aset io 1 (+ (* one-minus-u one-minus-v (aget c 5))
                  (* u one-minus-v (aget c 7))
                  (* one-minus-u v (aget c 1))
                  (* u v (aget c 3))))
    io))

(def ^:private ^:const min-w
  1e-6)

(defn apply-homography!
  "Moves io's x, y by h, solve-homography!'s for the corner-array c. Where
   the homography has no finite image (c folds, or w, its divisor, is under
   min-w: the point is at or past its horizon), by apply-bilinear! of c."
  [^doubles c ^doubles h ^doubles io]
  (let [u (/ (+ (aget io 0) 1.0) 2.0)
        v (/ (+ (aget io 1) 1.0) 2.0)
        w (+ (* (aget h 6) u) (* (aget h 7) v) 1.0)
        x (/ (+ (* (aget h 0) u) (* (aget h 1) v) (aget h 2)) w)
        y (/ (+ (* (aget h 3) u) (* (aget h 4) v) (aget h 5)) w)]
    (if (and (> w min-w) (Double/isFinite x) (Double/isFinite y))
      (do (aset io 0 x) (aset io 1 y) io)
      (apply-bilinear! c io))))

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

(defn identity-mesh
  "The mesh of cols × rows nodes that moves nothing: {:cols :rows :points},
   the nodes [x y] evenly over -1..1, row by row from the bottom, x fastest."
  [cols rows]
  (let [cols (long cols) rows (long rows)
        at (fn [i n] (- (/ (* 2.0 (double i)) (double (dec (long n)))) 1.0))]
    {:cols cols
     :rows rows
     :points (vec (for [j (range rows) i (range cols)] [(at i cols) (at j rows)]))}))

(def default-mesh
  "The 3 × 3 identity-mesh: Grid Warp's default, and what read-mesh makes
   of a value that isn't a mesh."
  (identity-mesh 3 3))

(defn- finite-number? [v]
  (some? (cue-timing/finite v)))

(defn- mesh-size? [n]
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
   nodes; a point outside -1..1 goes by the nearest edge cell."
  [plan ^doubles io]
  (let [cols (long (:cols plan)) rows (long (:rows plan))
        fx (* (/ (+ (aget io 0) 1.0) 2.0) (double (dec cols)))
        fy (* (/ (+ (aget io 1) 1.0) 2.0) (double (dec rows)))
        i (Math/clamp (long (Math/floor fx)) 0 (- cols 2))
        j (Math/clamp (long (Math/floor fy)) 0 (- rows 2))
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
