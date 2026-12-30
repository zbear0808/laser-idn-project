(ns laser-show.animation.interpolation
  "Shared interpolation infrastructure for keyframe systems.
   
   Provides interpolation curves and functions for both time-based and
   spatial keyframes. Supports linear, ease out, ease in, ease in-out, sine
   (half a cosine: two keyframes make a sine wave) and step interpolation modes."
  (:import
   [clojure.lang IFn$DD]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private exp-power 2.5)

(def interpolation-fns
  "Registry of interpolation functions.
   Each function transforms a linear t value (0.0-1.0) to a curved t value,
   a ^double fn of a ^double (apply-interpolation calls it so)."
  {:linear   (fn ^double [^double t] t)
   :exp-decay (fn ^double [^double t]
                (- 1.0 (Math/pow (- 1.0 t) exp-power)))
   :exp-grow (fn ^double [^double t]
               (Math/pow t exp-power))
   :ease-in-out (fn ^double [^double t]
                  (if (< t 0.5)
                    (* 0.5 (Math/pow (* 2.0 t) exp-power))
                    (- 1.0 (* 0.5 (Math/pow (* 2.0 (- 1.0 t)) exp-power)))))
   :sine     (fn ^double [^double t]
               (* 0.5 (- 1.0 (Math/cos (* Math/PI t)))))
   :step     (fn ^double [^double t]
               (if (>= t 1.0) 1.0 0.0))})

(def shape-names
  "[[mode name] …] of interpolation-fns, in the order the editors offer them."
  [[:linear "Linear"]
   [:exp-decay "Ease Out"]
   [:exp-grow "Ease In"]
   [:ease-in-out "Ease In-Out"]
   [:sine "Sine"]
   [:step "Step"]])

(defn apply-interpolation
  "Apply interpolation curve to linear t value.
   Falls back to linear for unknown or nil modes."
  ^double [^double t mode]
  (let [interp-fn (get interpolation-fns mode (:linear interpolation-fns))]
    (.invokePrim ^IFn$DD interp-fn t)))

(defn interpolate-value
  "Interpolate between two single numeric values."
  ^double [^double v1 ^double v2 ^double t]
  (+ (* (- 1.0 t) v1) (* t v2)))

(defn interpolate-params
  "Interpolate between two parameter maps.
   Applies interpolation curve before computing values."
  ([params1 params2 t]
   (interpolate-params params1 params2 t :linear))
  ([params1 params2 ^double t interpolation]
   (let [curved-t (apply-interpolation t interpolation)]
     (into {}
           (map (fn [[k v1]]
                  (let [v2 (get params2 k v1)]
                    [k (if (and (number? v1) (number? v2))
                         (interpolate-value v1 v2 curved-t)
                         v1)])))
           params1))))
