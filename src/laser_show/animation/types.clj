(ns laser-show.animation.types
  "A LaserPoint [x y r g b]: x and y in -1..1 (+x right, +y up; an effect
   chain may pass them on the way), r g b in 0..1, blanked when r = g = b =
   0. The channel indexes, the clamps and the checks on one point; a frame
   of them is laser-show.animation.frame's. The output driver converts to
   the wire.")

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const X 0)
(def ^:const Y 1)
(def ^:const R 2)
(def ^:const G 3)
(def ^:const B 4)

(defn clamp-coord
  "v in -1..1 as u/clamp has a double there: -1.0 below, 1.0 above, else
   v itself (NaN and -0.0 too)."
  ^double [^double v]
  (if (< v -1.0) -1.0 (if (> v 1.0) 1.0 v)))

(defn clamp-unit
  "v clamped to 0..1 as a primitive double, NaN and -0.0 as they are, with
   nothing boxed; expanded inline."
  {:inline (fn [v] `(let [v# (double ~v)] (if (< v# 0.0) 0.0 (if (> v# 1.0) 1.0 v#))))
   :inline-arities #{1}}
  ^double [^double v]
  (if (< v 0.0) 0.0 (if (> v 1.0) 1.0 v)))

(def ^:private zero (Double/valueOf 0.0))
(def ^:private one (Double/valueOf 1.0))

(defn unit-box
  "v in 0..1 (clamp-unit) as a Double, 0.0 and 1.0 shared: how a channel
   read off a Frame into a vector is boxed."
  [^double v]
  (let [c (clamp-unit v)]
    (if (== c 1.0) one (if (== (Double/doubleToRawLongBits c) 0) zero c))))

(defmacro blanked-rgb?
  "Is colour r g b dark: no channel at least 1e-6, a NaN counting dark? g
   is evaluated only when r is dark, and b only when g is."
  [r g b]
  `(not (or (>= (double ~r) 1e-6) (>= (double ~g) 1e-6) (>= (double ~b) 1e-6))))

(defn blanked?
  "Check if a point is blanked (invisible).
   A point is blanked when all color channels are zero (or very close to zero).
   A NaN channel counts as dark."
  [point]
  (blanked-rgb? (point R) (point G) (point B)))

(defn channel
  "Value i of point p (X…B) as a double, read as a drawing reads a point
   that may be bad: NaN where p has no number (nil, text, a short point)."
  ^double [p ^long i]
  (let [v (nth p i nil)]
    (if (number? v) (double v) Double/NaN)))

(defn drawn?
  "Do the preview and the rasterizer draw p: finite x, y and colour with a
   channel at least 1e-6? Stricter than (not (blanked? p))."
  [p]
  (let [r (channel p R) g (channel p G) b (channel p B)]
    (and (Double/isFinite (channel p X)) (Double/isFinite (channel p Y))
         (Double/isFinite r) (Double/isFinite g) (Double/isFinite b)
         (or (>= r 1e-6) (>= g 1e-6) (>= b 1e-6)))))

(defn bound-xy
  "Coordinate v clamped to -1..1 when clamp? and v is finite, else v
   itself, so a non-finite one stays for the sanitizer to drop; inline."
  {:inline (fn [v clamp?]
             `(let [v# (double ~v)]
                (if ~clamp?
                  (if (< v# -1.0)
                    (if (== v# Double/NEGATIVE_INFINITY) v# -1.0)
                    (if (> v# 1.0) (if (== v# Double/POSITIVE_INFINITY) v# 1.0) v#))
                  v#)))
   :inline-arities #{2}}
  ^double [^double v clamp?]
  (if clamp?
    (if (< v -1.0)
      (if (== v Double/NEGATIVE_INFINITY) v -1.0)
      (if (> v 1.0) (if (== v Double/POSITIVE_INFINITY) v 1.0) v))
    v))

(defn update-point-xy
  "pt at x, y with its colour, each coordinate as bound-xy leaves it,
   clamp? true unless given."
  ([pt ^double new-x ^double new-y] (update-point-xy pt new-x new-y true))
  ([pt ^double new-x ^double new-y clamp?]
   [(bound-xy new-x clamp?) (bound-xy new-y clamp?) (pt R) (pt G) (pt B)]))

(defn clamp-point-xy
  "Final XY bounds for an effect chain with deferred transforms. Keep
   in-range points as-is, including blank travel, and leave NaN/Inf invalid."
  [pt]
  (let [x (double (pt X)) y (double (pt Y))]
    (if (and (<= -1.0 x) (<= x 1.0) (<= -1.0 y) (<= y 1.0)) pt (update-point-xy pt x y))))

(defn empty-frame
  []
  [])
