(ns laser-show.animation.place
  "A point's place on the frame, 0..1, by kind: what the per-point
   modulators, a wave's Spread (Across) and the spatial keyframe drivers all
   read, one definition (place-fn)."
  (:import [clojure.lang IFn$DDLD]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const sqrt-2 (Math/sqrt 2.0))

(def ^:private ^:const two-pi (* 2.0 Math/PI))

(def ^:private by-x
  (fn ^double [^double x ^double _y ^long _idx] (/ (+ x 1.0) 2.0)))

(def ^:private by-y
  (fn ^double [^double _x ^double y ^long _idx] (/ (+ y 1.0) 2.0)))

(defn- by-radius
  [^double max-dist]
  (fn ^double [^double x ^double y ^long _idx]
    (min 1.0 (/ (Math/sqrt (+ (* x x) (* y y))) max-dist))))

(def ^:private by-radius-normalized (by-radius sqrt-2))

(def ^:private by-radius-raw (by-radius 1.0))

(def ^:private by-angle
  (fn ^double [^double x ^double y ^long _idx]
    (let [a (Math/atan2 y x)]
      (/ (if (neg? a) (+ a two-pi) a) two-pi))))

(defn- by-index
  [point-count]
  (let [denom (max 1.0 (double (dec (long point-count))))]
    (fn ^double [^double _x ^double _y ^long idx] (/ (double idx) denom))))

(defn place-fn
  "(fn ^double [x y idx]), a point's place by kind: :points idx / max(1, n - 1)
   of point-count; :x, :y (v + 1) / 2; :radius its distance over √2 when
   normalize?, else over 1, at most 1; :angle atan2 in 0..1. Else :points."
  ^IFn$DDLD [kind normalize? point-count]
  (case kind
    :x by-x
    :y by-y
    :radius (if normalize? by-radius-normalized by-radius-raw)
    :angle by-angle
    (by-index point-count)))
