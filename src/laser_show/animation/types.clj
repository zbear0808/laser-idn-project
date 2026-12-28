(ns laser-show.animation.types
  "A LaserPoint [x y r g b]: x and y in -1..1 (+x right, +y up; an effect
   chain may pass them on the way), r g b in 0..1, blanked when r = g = b = 0:
   what frame/from-vectors takes, ->vectors gives and the REPL shows. The
   channel indexes and clamps; a frame is a packed Frame, read and built
   through laser-show.animation.frame. The output driver converts to the wire.")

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

(defmacro dark-sign
  "A long, negative when colour channel c is dark: below 1e-6, or NaN. Worked
   out on c's raw bits, which order as the doubles do from 0.0 to infinity, so
   it has no branch."
  [c]
  `(let [bits# (Double/doubleToRawLongBits (double ~c))]
     (bit-or bits#
             (unchecked-subtract bits# ~(Double/doubleToRawLongBits 1e-6))
             (unchecked-subtract ~(Double/doubleToRawLongBits Double/POSITIVE_INFINITY) bits#))))

(defmacro blanked-rgb?
  "Is colour r g b dark: no channel at least 1e-6, a NaN counting dark? Never short-circuits,
   on purpose: with `or`, the JIT drops the blue check until it is needed, so the first pure
   blue point throws away code every laser shares, and all of them slow down."
  [r g b]
  `(neg? (bit-and (dark-sign ~r) (dark-sign ~g) (dark-sign ~b))))

(defn blanked?
  "Check if a point is blanked (invisible).
   A point is blanked when all color channels are zero (or very close to zero).
   A NaN channel counts as dark."
  [point]
  (blanked-rgb? (point R) (point G) (point B)))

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

(defn empty-frame
  []
  [])
