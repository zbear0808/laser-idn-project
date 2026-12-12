(ns laser-show.animation.param-curves
  "The points of a parameter automation curve (C-4 of
   docs/RECORDED_SHOWS.md), what they are worth at a beat, and the values
   they stand for: a point is [beat v] or [beat v shape], v from 0 to 1 of
   the parameter's declared range. animation.effects reads them every frame,
   and timeline.automation edits them.

   Pure, and no allocation on the per-frame path (value-at)."
  (:require [laser-show.animation.cue-timing :as cue-timing]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn finite-point?
  "Is p a [beat value] point of an :automation item's :points (or a
   recorded sample) of two finite numbers? A ##NaN would skip the dimmer
   (NaN < 1.0 is false) and reach the show's content."
  [p]
  (and (sequential? p)
       (let [[b v] p]
         (boolean (and (cue-timing/finite b) (cue-timing/finite v))))))

(defn index-after
  "The index of the first of pts (in normal form) whose beat is after
   beat, (count pts) for none: where a point at beat goes after any at its
   beat. A binary search; nothing is allocated."
  ^long [pts ^double beat]
  (loop [lo 0 hi (count pts)]
    (if (< lo hi)
      (let [mid (quot (+ lo hi) 2)]
        (if (<= (double (nth (nth pts mid) 0)) beat) (recur (inc mid) hi) (recur lo mid)))
      lo)))

(defn value-at
  "What pts (in normal form, at least one point) are worth at beat:
   linear between points, the first value before the first point and the
   last after the last (C-4.3); at a jump (two points at one beat), the
   later one. Nothing is allocated."
  ^double [pts ^double beat]
  (let [n (count pts)
        k (index-after pts beat)]
    (cond
      (zero? k) (double (nth (nth pts 0) 1))
      (>= k n) (double (nth (nth pts (dec n)) 1))
      :else (let [p0 (nth pts (dec k))
                  p1 (nth pts k)
                  x0 (double (nth p0 0))
                  x1 (double (nth p1 0))
                  v0 (double (nth p0 1))
                  v1 (double (nth p1 1))]
              (+ v0 (* (- v1 v0) (/ (- beat x0) (- x1 x0))))))))

(defn scaled
  "v, from 0 to 1, as a value of the parameter spec describes: mapped onto
   its [:min :max], rounded to a long for an :int one."
  [v spec]
  (let [lo (double (:min spec))
        x (+ lo (* (double v) (- (double (:max spec)) lo)))]
    (if (= :int (:type spec)) (Math/round x) x)))

(defn unscaled
  "x, a value of the parameter spec describes, as 0 to 1 of its
   [:min :max] (scaled's inverse), clamped."
  ^double [x spec]
  (let [lo (double (:min spec))
        span (- (double (:max spec)) lo)]
    (if (pos? span) (Math/clamp (/ (- (double x) lo) span) 0.0 1.0) 0.0)))

(defn param-specs
  "{key spec} of the parameters of effect-def (a registered effect or its
   descriptor) a curve can drive by type (C-4.2): :float or :int with a
   number :min and :max. animation.effects/number-specs and
   automatable-params also leave out the zone stage's effects."
  [effect-def]
  (into {}
        (keep (fn [{:keys [key type min max] :as spec}]
                (when (and (#{:float :int} type) (number? min) (number? max))
                  [key spec])))
        (:parameters effect-def)))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
