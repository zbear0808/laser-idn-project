(ns laser-show.animation.modulation
  "Modulation: a parameter is a value or a modulator config, pure data such as
   {:type :sine :min 0.8 :max 1.2 :period 0.5}; this resolves them in a
   context, each kept in its parameter's range once bound to it. The
   evaluators are in modulator-evaluators, the types in modulators."
  (:require
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.modulator-registry :as reg]
   [laser-show.animation.modulators]
   [laser-show.animation.pulses :as pulses]
   [laser-show.common.util :as u])
  (:import
   [clojure.lang IFn$DDLD]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn modulator-config?
  "Check if a value is a modulator config map (pure data representation).
   Modulator configs are maps with a :type key that matches a known modulator type."
  [x]
  (and (map? x)
       (contains? x :type)
       (reg/valid-modulator-type? (:type x))))

(defn make-context
  "A modulation context: time-ms, bpm, input-values, pulses, a point (x, y,
   point-index, point-count) and the accumulators (accumulated-beats,
   accumulated-ms, phase-offset, effective-beats), 0 when not given."
  [{:keys [time-ms bpm input-values pulses
           x y point-index point-count
           accumulated-beats accumulated-ms phase-offset]
    :or {input-values {}
         accumulated-beats 0.0 accumulated-ms 0.0 phase-offset 0.0}}]
  (u/->map&
   time-ms bpm input-values pulses x y point-index
   point-count accumulated-beats accumulated-ms phase-offset
   :effective-beats (+ (double accumulated-beats) (double phase-offset))))

(defn make-base-context
  "A make-context without its point, made once per frame for
   with-point-context to assoc each point into."
  [{:keys [time-ms bpm point-count input-values pulses
           accumulated-beats accumulated-ms phase-offset]
    :or {input-values {}
         accumulated-beats 0.0 accumulated-ms 0.0 phase-offset 0.0}}]
  (let [acc-beats (double accumulated-beats)
        acc-ms (double accumulated-ms)
        phase-off (double phase-offset)]
    (u/->map&
     time-ms bpm input-values pulses point-count
     :accumulated-beats acc-beats
     :accumulated-ms acc-ms
     :phase-offset phase-off
     :effective-beats (+ acc-beats phase-off)
     :x nil
     :y nil
     :point-index nil)))

(defn with-point-context
  "Efficiently update a base context with per-point data.
  Uses assoc instead of creating a new map, much faster than make-context."
  [base-ctx x y point-index]
  (assoc base-ctx :x x :y y :point-index point-index))

(defn config-requires-per-point?
  "Check if a modulator config requires per-point context.
   Returns true if the modulator type is registered with :per-point? true AND :active? is true.
   Inactive modulators don't need per-point processing - they return a static value."
  [config]
  (and (modulator-config? config)
       (reg/per-point? (:type config))
       (reg/active-modulator? config)))

(defn keyframe-modulator-requires-per-point?
  "Does effect's keyframe modulator have a spatial driver, so each point is
   evaluated on its own?"
  [effect]
  (when-let [km (:keyframe-modulator effect)]
    (when (:enabled? km)
      (kf/spatial-driver? (:driver km)))))

(defn within
  "v kept inside [lo, hi], either nil for no bound on that side: a number
   past an end is that end, as a double; anything else, NaN included, is v."
  [v lo hi]
  (cond
    (not (number? v)) v
    (and (some? hi) (> (double v) (double hi))) (double hi)
    (and (some? lo) (< (double v) (double lo))) (double lo)
    :else v))

(defn bounded
  "config, the modulator of a parameter declared over [lo, hi] (nil for no
   bound on a side), with its value kept inside that range wherever it is
   evaluated; its own :min and :max may pass the parameter's."
  [config lo hi]
  (assoc config ::bounds [lo hi]))

(defn- in-bounds
  [v config]
  (if-let [[lo hi] (::bounds config)]
    (within v lo hi)
    v))

(defn- with-defaults
  [config]
  (reduce-kv (fn [m k v] (if (nil? v) m (assoc m k v)))
             (reg/get-defaults (:type config))
             config))

(defn evaluate-modulator
  "config's value in context, a missing key at its registry default, timed
   from :restart-on's newest press, inside its bounded range; :value or :min
   when its type isn't registered."
  [config context]
  (in-bounds
   (if-let [eval-fn (reg/get-evaluator (:type config))]
     (let [full-config (with-defaults config)
           source (:restart-on full-config)]
       (eval-fn full-config
                (if (or (nil? source) (= :own source))
                  context
                  (pulses/rebase context source (and (not= :decay (:type full-config))
                                                     (not= :once (:loop-mode full-config)))))))
     (get config :value (get config :min 0.0)))
   config))

(defn resolve-param
  "param's value: a modulator evaluated when :active?, else its :value or
   midpoint, inside its bounded range; any other value as it is."
  [param context]
  (cond
    (not (modulator-config? param))
    param

    (reg/active-modulator? param)
    (evaluate-modulator param context)

    :else
    (let [{:keys [min max value]} param]
      (in-bounds (or value
                     (when (and min max)
                       (/ (+ (double min) (double max)) 2.0))
                     0.0)
                 param))))

(defn resolve-params
  [params context]
  (update-vals params #(resolve-param % context)))

(defn compile-per-point-modulator
  "(fn [^double x ^double y ^long idx] value) compiled from a per-point
   modulator config for point-count points, with its registry defaults and in
   its bounded range; nil when its type has no compiler."
  [config point-count]
  (when-let [compiler (reg/get-compiler (:type config))]
    (let [f (compiler (with-defaults config) point-count)]
      (if-let [[lo hi] (::bounds config)]
        (if (instance? IFn$DDLD f)
          (let [lo? (some? lo) hi? (some? hi)
                lo (if lo? (double lo) 0.0)
                hi (if hi? (double hi) 0.0)]
            (fn ^double [^double x ^double y ^long idx]
              (let [v (.invokePrim ^IFn$DDLD f x y idx)]
                (if (and hi? (> v hi)) hi (if (and lo? (< v lo)) lo v)))))
          (fn [x y idx] (within (f x y idx) lo hi)))
        f))))
