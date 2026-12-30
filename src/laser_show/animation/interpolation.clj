(ns laser-show.animation.interpolation
  "Shared interpolation infrastructure for keyframe systems.
   
   Provides interpolation curves and functions for both time-based and
   spatial keyframes. Supports linear, ease out, ease in, ease in-out, sine
   (half a cosine: two keyframes make a sine wave) and step interpolation modes.
   A colour (colour-keys) mixes whole, in Oklab."
  (:require
   [laser-show.animation.colors :as colors]
   [laser-show.animation.cue-timing :as cue-timing])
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

(def colour-keys
  "The parameters that are one colour together, in channel order."
  [:red :green :blue])

(defn channel
  "Which channel of a colour parameter k is: 0 red, 1 green, 2 blue; nil for
   any other parameter."
  [k]
  (case k :red 0 :green 1 :blue 2 nil))

(defn colour-of
  "params' colour, [r g b]; nil unless each of colour-keys is a finite number."
  [{:keys [red green blue]}]
  (when (and (cue-timing/finite red) (cue-timing/finite green) (cue-timing/finite blue))
    [red green blue]))

(defn mixed-channel
  "Channel k (0 red, 1 green, 2 blue) of the colour t (0 to 1) of the way from
   colour c1 to c2, [r g b] each, mixed in Oklab: at either end, or between
   equal colours, the colour itself."
  ^double [c1 c2 ^double t ^long k]
  (let [[r1 g1 b1] c1
        [r2 g2 b2] c2]
    (cond
      (or (<= t 0.0) (= c1 c2)) (double (nth c1 k))
      (>= t 1.0) (double (nth c2 k))
      :else (colors/let-oklab [[L1 a1 b1'] [(double r1) (double g1) (double b1)]]
              (colors/let-oklab [[L2 a2 b2'] [(double r2) (double g2) (double b2)]]
                (colors/oklab-channel (interpolate-value L1 L2 t)
                                      (interpolate-value a1 a2 t)
                                      (interpolate-value b1' b2' t)
                                      k))))))

(defn- with-mixed-colour
  [params params1 params2 ^double t]
  (let [c1 (colour-of params1)
        c2 (when c1 (colour-of params2))]
    (if c2
      (assoc params
             :red (mixed-channel c1 c2 t 0)
             :green (mixed-channel c1 c2 t 1)
             :blue (mixed-channel c1 c2 t 2))
      params)))

(defn interpolate-params
  "Interpolate between two parameter maps, a colour both hold in Oklab.
   Applies interpolation curve before computing values."
  ([params1 params2 t]
   (interpolate-params params1 params2 t :linear))
  ([params1 params2 ^double t interpolation]
   (let [curved-t (apply-interpolation t interpolation)]
     (-> (into {}
               (map (fn [[k v1]]
                      (let [v2 (get params2 k v1)]
                        [k (if (and (number? v1) (number? v2))
                             (interpolate-value v1 v2 curved-t)
                             v1)])))
               params1)
         (with-mixed-colour params1 params2 curved-t)))))
