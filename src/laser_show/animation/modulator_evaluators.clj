(ns laser-show.animation.modulator-evaluators
  "The modulators' evaluators, each (fn [config context] value), and the
   compilers of the per-point types and of a wave spread along the shape,
   each (fn [config point-count context] (fn [x y idx] value)); modulators
   registers them, modulation evaluates them."
  (:require
   [laser-show.animation.time :as time]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.pulses :as pulses]
   [laser-show.common.util :as u]
   [laser-show.input.store :as store])
  (:import
   [clojure.lang IFn$DD IFn$DDLD IFn$DDLLD]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- calculate-loop-mode-phase
  ^double [period phase time-unit context]
  (time/calculate-loop-phase context period phase time-unit))

(defn- calculate-wave-phase
  ^double [{:keys [period phase loop-mode time-unit] :as config} context]
  (if (= loop-mode :once)
    (:final-phase (time/calculate-once-mode-phase-data config context))
    (calculate-loop-mode-phase period phase time-unit context)))

(defn- calculate-sawtooth-phase
  ^double [{:keys [period phase loop-mode time-unit] :as config} context]
  (if (= loop-mode :once)
    (let [{:keys [final-phase total-phase done?]} (time/calculate-once-mode-phase-data config context)
          total-phase' (double total-phase)
          final-phase' (double final-phase)
          adjusted-cycle-phase (let [raw-phase (u/fmod total-phase' 1.0)]
                                 (if (and (< raw-phase 0.001) (>= total-phase' 0.999))
                                   0.9999
                                   raw-phase))]
      (if done?
        (if (< final-phase' 0.001) 0.9999 final-phase')
        adjusted-cycle-phase))
    (calculate-loop-mode-phase period phase time-unit context)))

(defn- calculate-square-phase
  ^double [{:keys [period phase loop-mode time-unit] :as config} context]
  (if (= loop-mode :once)
    (let [{:keys [final-phase total-phase done?]} (time/calculate-once-mode-phase-data config context)
          final-phase' (double final-phase)
          total-phase' (double total-phase)]
      (if done?
        (if (< final-phase' 0.001) 0.9999 final-phase')
        total-phase'))
    (calculate-loop-mode-phase period phase time-unit context)))

(defn- calculate-random-phase
  ^double [{:keys [period once-periods time-unit loop-mode]} context]
  (if (= loop-mode :once)
    (let [num-cycles (double once-periods)
          total-duration (* (double period) num-cycles)
          progress (time/calculate-once-progress context total-duration time-unit)
          total-phase (* progress num-cycles)]
      (if (>= progress 1.0) num-cycles total-phase))
    (time/calculate-loop-phase context period 0.0 time-unit)))

(defn- ease-progress
  ^double [{:keys [period phase loop-mode time-unit] :as config} context]
  (if (= loop-mode :once)
    (let [{:keys [final-phase total-phase done?]} (time/calculate-once-mode-phase-data config context)
          final-phase' (double final-phase)]
      (cond
        (not done?) (u/fmod (double total-phase) 1.0)
        (< final-phase' 0.001) 1.0
        :else final-phase'))
    (u/fmod (calculate-loop-mode-phase period phase time-unit context) 1.0)))

(def ^:private ^:const sqrt-2 (Math/sqrt 2.0))

(def ^:private ^:const two-pi (* 2.0 Math/PI))

(defn position-fn
  "(fn ^double [x y idx]), a point's 0..1 place by across over point-count
   points: :points idx / max(1, n - 1), :x and :y (v + 1) / 2, :radius its
   distance over √2 (at most 1), :angle atan2 turned to 0..1; anything else
   reads as :points."
  [across point-count]
  (case across
    :x (fn ^double [^double x ^double _y ^long _idx] (/ (+ x 1.0) 2.0))
    :y (fn ^double [^double _x ^double y ^long _idx] (/ (+ y 1.0) 2.0))
    :radius (fn ^double [^double x ^double y ^long _idx]
              (clojure.core/min 1.0 (/ (Math/sqrt (+ (* x x) (* y y))) sqrt-2)))
    :angle (fn ^double [^double x ^double y ^long _idx]
             (let [a (Math/atan2 y x)]
               (/ (if (neg? a) (+ a two-pi) a) two-pi)))
    (let [denom (clojure.core/max 1.0 (double (dec (long point-count))))]
      (fn ^double [^double _x ^double _y ^long idx] (/ (double idx) denom)))))

(def ^:private ease-curves
  {:ease-in :exp-grow :ease-out :exp-decay :ease-in-out :ease-in-out})

(defn- base-phase
  ^double [type config context]
  (case type
    (:sine :triangle) (calculate-wave-phase config context)
    :sawtooth (calculate-sawtooth-phase config context)
    :square (calculate-square-phase config context)
    (ease-progress config context)))

(defn- wave-shape
  [type {:keys [min max duty-cycle]}]
  (let [lo (double min)
        hi (double max)]
    (case type
      :sine (fn ^double [^double p] (time/oscillate lo hi p :sine))
      :triangle (fn ^double [^double p] (time/oscillate lo hi p :triangle))
      :sawtooth (fn ^double [^double p] (time/oscillate lo hi p :sawtooth))
      :square (let [duty (double duty-cycle)]
                (fn ^double [^double p] (if (< (u/fmod p 1.0) duty) hi lo)))
      (let [curve (get ease-curves type)]
        (fn ^double [^double p] (+ lo (* (- hi lo) (interp/apply-interpolation p curve))))))))

(defn- shifted
  ^double [type ^double base ^double offset]
  (cond
    (zero? offset) base
    (contains? ease-curves type) (u/fmod (- base offset) 1.0)
    :else (- base offset)))

(defn- spread-of
  ^double [config]
  (let [v (:spread config)]
    (if (number? v)
      (let [d (double v)] (if (Double/isFinite d) d 0.0))
      0.0)))

(defn- point-offset
  ^double [config {:keys [x y point-index point-count]}]
  (let [spread (spread-of config)]
    (if (or (zero? spread) (nil? x) (nil? y) (nil? point-index) (nil? point-count))
      0.0
      (* spread (.invokePrim ^IFn$DDLD (position-fn (:across config) point-count)
                             (double x) (double y) (long point-index))))))

(defn- wave-evaluator
  [type]
  (fn [config context]
    (.invokePrim ^IFn$DD (wave-shape type config)
                 (shifted type (base-phase type config context) (point-offset config context)))))

(defn- spread-compiler
  [type]
  (fn [config point-count context]
    (let [base (base-phase type config context)
          spread (spread-of config)
          ^IFn$DDLD place (position-fn (:across config) point-count)
          ^IFn$DD shape (wave-shape type config)]
      (fn ^double [^double x ^double y ^long idx]
        (.invokePrim shape (shifted type base (* spread (.invokePrim place x y idx))))))))

(def spread-compilers
  "{type compiler} of the waves a Spread can shift along the shape, each
   (fn [config point-count context] (fn [x y idx] value)): the phase at a
   point is the context's minus Spread × its place by Across."
  (into {} (map (fn [type] [type (spread-compiler type)]))
        [:sine :triangle :sawtooth :square :ease-in :ease-out :ease-in-out]))

(defn- eval-decay
  [{:keys [min max duration time-unit decay-curve]} context]
  (let [duration (double duration)
        elapsed (time/elapsed context time-unit)
        p (if (pos? duration)
            (Math/clamp (/ elapsed duration) 0.0 1.0)
            1.0)
        start-v (double max)
        end-v (double min)]
    (+ end-v (* (time/decay-curve-factor decay-curve p) (- start-v end-v)))))

(def ^:private ^:const splitmix-gamma (unchecked-long 0x9E3779B97F4A7C15N))
(def ^:private ^:const splitmix-mul-1 (unchecked-long 0xBF58476D1CE4E5B9N))
(def ^:private ^:const splitmix-mul-2 (unchecked-long 0x94D049BB133111EBN))

(defn hash-unit
  "A long hashed to a double in [0, 1) by the SplitMix64 finaliser, so
   consecutive inputs give unrelated outputs."
  ^double [^long n]
  (let [z (unchecked-add n splitmix-gamma)
        z (unchecked-multiply (bit-xor z (unsigned-bit-shift-right z 30)) splitmix-mul-1)
        z (unchecked-multiply (bit-xor z (unsigned-bit-shift-right z 27)) splitmix-mul-2)
        z (bit-xor z (unsigned-bit-shift-right z 31))]
    (/ (double (unsigned-bit-shift-right z 11)) 9007199254740992.0)))

(defn- eval-random
  [{:keys [min max period changes-per-beat loop-mode once-periods] :as config} context]
  (let [phase (calculate-random-phase config context)
        steps-per-period (if changes-per-beat
                           (* (double changes-per-beat) (double period))
                           1.0)
        step (long (Math/floor (* phase steps-per-period)))
        step (if (= loop-mode :once)
               (clojure.core/min step
                                 (dec (long (Math/ceil (* (double once-periods) steps-per-period)))))
               step)
        t (hash-unit (+ step (* 7919 (long (or (:pulse-count context) 0)))))
        range-v (- (double max) (double min))]
    (+ (double min) (* t range-v))))

(defn- eval-envelope
  [{:keys [source] :as config} context]
  (pulses/envelope config (get (:pulses context) source)))

(defn- eval-step
  [{:keys [source] :as config} context]
  (pulses/step-value config (get (:pulses context) source)))

(defn- eval-energy
  [{:keys [source] :as config} context]
  (pulses/energy config (get (:pulses context) source)))

(defn- eval-midi
  [{:keys [channel cc min max]} {:keys [input-values]}]
  (let [ch (if (number? channel) (clojure.core/max 0 (dec (long channel))) 0)
        val (or (get input-values (store/store-key :midi ch cc)) 0.0)
        cc-val (double val)
        range-v (- (double max) (double min))]
    (+ (double min) (* cc-val range-v))))

(defn- eval-osc
  [{:keys [path channel control min max]} {:keys [input-values]}]
  (let [val (or (get input-values [:osc path])
                (when (some? control)
                  (get input-values (store/store-key :osc channel control)))
                0.0)
        osc-val (double val)
        range-v (- (double max) (double min))]
    (+ (double min) (* osc-val range-v))))

(defn- eval-macro
  [{:keys [slot min max default]} {:keys [input-values]}]
  (let [v (double (or (get input-values [:macro slot]) default))
        lo (double min)]
    (+ lo (* v (- (double max) lo)))))

(defn- eval-unified-keyframe-param
  [{:keys [keyframe-mod param-key]} context]
  (let [{:keys [keyframes driver]} keyframe-mod]
    (if (seq keyframes)
      (let [position (kf/moving-position keyframe-mod context (kf/calculate-spatial-position driver context keyframe-mod))
            sorted-keyframes (vec (sort-by :position keyframes))
            [before after] (kf/find-surrounding-keyframes-clamped sorted-keyframes position)
            t (kf/calculate-interp-factor before after position)
            curved-t (interp/apply-interpolation t (:interpolation before))
            v1 (get-in before [:params param-key] 0.0)
            v2 (get-in after [:params param-key] 0.0)]
        (if (and (number? v1) (number? v2))
          (interp/interpolate-value (double v1) (double v2) curved-t)
          v1))
      0.0)))

(defn- constant-fn
  [^double v]
  (fn ^double [^double _x ^double _y ^long _idx] v))

(defn- compile-pos-x
  [config _point-count]
  (let [min-v (double (:min config))
        max-v (double (:max config))
        range-v (- max-v min-v)]
    (fn ^double [^double x ^double _y ^long _idx]
      (let [t (/ (+ x 1.0) 2.0)]
        (+ min-v (* t range-v))))))

(defn- compile-pos-y
  [config _point-count]
  (let [min-v (double (:min config))
        max-v (double (:max config))
        range-v (- max-v min-v)]
    (fn ^double [^double _x ^double y ^long _idx]
      (let [t (/ (+ y 1.0) 2.0)]
        (+ min-v (* t range-v))))))

(defn- compile-radial
  [config _point-count]
  (let [min-v (double (:min config))
        max-v (double (:max config))
        range-v (- max-v min-v)
        normalize? (:normalize? config)
        max-dist (if normalize? (Math/sqrt 2.0) 1.0)]
    (fn ^double [^double x ^double y ^long _idx]
      (let [dist (Math/sqrt (+ (* x x) (* y y)))
            t (clojure.core/min 1.0 (/ dist max-dist))]
        (+ min-v (* t range-v))))))

(defn compile-point-index
  "(fn [^double x ^double y ^long idx] value) of a point index modulator
   (:min :max :wrap?) over point-count points."
  [config point-count]
  (let [min-v (double (:min config))
        max-v (double (:max config))
        range-v (- max-v min-v)
        wrap? (boolean (:wrap? config))
        denom (clojure.core/max 1.0 (double (dec (long point-count))))]
    (if (pos? (long point-count))
      (fn ^double [^double _x ^double _y ^long idx]
        (let [t (/ (double idx) denom)
              t' (if wrap? (u/fmod t 1.0) t)]
          (+ min-v (* t' range-v))))
      (constant-fn min-v))))

(defn- compile-angle
  [config _point-count]
  (let [min-v (double (:min config))
        max-v (double (:max config))
        range-v (- max-v min-v)
        two-pi (* 2.0 Math/PI)]
    (fn ^double [^double x ^double y ^long _idx]
      (let [raw-angle (Math/atan2 y x)
            normalized (if (neg? raw-angle)
                         (+ raw-angle two-pi)
                         raw-angle)
            t (/ normalized two-pi)]
        (+ min-v (* t range-v))))))

(defn- index-after
  ^long [^doubles positions ^double position]
  (let [n (alength positions)]
    (loop [i 0]
      (if (>= i n)
        -1
        (if (> (aget positions i) position)
          i
          (recur (inc i)))))))

(defn compile-unified-keyframe-param
  "(fn [^double x ^double y ^long idx] value) of a spatial keyframe
   animation's :param-key over point-count points, its keyframes sorted once;
   one that moves scrolls by its time in context, the frame's."
  [config point-count context]
  (let [{:keys [keyframe-mod param-key]} config
        {:keys [keyframes driver normalize?]} keyframe-mod
        point-count' (long point-count)
        moving? (boolean (and context (kf/moves? keyframe-mod)))
        shift (if moving?
                (let [t (kf/calculate-time-position keyframe-mod context)]
                  (if (= :back (:moves keyframe-mod)) t (- t)))
                0.0)]

    (if (seq keyframes)
      (let [sorted-keyframes (vec (sort-by :position keyframes))
            n (count sorted-keyframes)

            pos-fn (case driver
                     :point-index
                     (let [pc (double point-count')
                           pc-minus-1 (- pc 1.0)
                           denom (clojure.core/max 1.0 pc-minus-1)]
                       (fn ^double [^double _x ^double _y ^long idx ^long _pc]
                         (if (<= pc 1.0)
                           0.0
                           (/ (double idx) denom))))

                     :pos-x
                     (fn ^double [^double x ^double _y ^long _idx ^long _pc]
                       (/ (+ x 1.0) 2.0))

                     :pos-y
                     (fn ^double [^double _x ^double y ^long _idx ^long _pc]
                       (/ (+ y 1.0) 2.0))

                     :radial
                     (let [max-dist (double (if normalize? sqrt-2 1.0))]
                       (fn ^double [^double x ^double y ^long _idx ^long _pc]
                         (let [dist (Math/sqrt (+ (* x x) (* y y)))]
                           (clojure.core/min 1.0 (/ dist max-dist)))))

                     (fn ^double [^double _x ^double _y ^long _idx ^long _pc] 0.0))

            positions (double-array (map :position sorted-keyframes))

            param-values (double-array
                          (map #(double (get-in % [:params param-key] 0.0))
                               sorted-keyframes))

            interp-modes (mapv :interpolation sorted-keyframes)]

        (fn ^double [^double x ^double y ^long idx]
          (let [p (.invokePrim ^IFn$DDLLD pos-fn x y idx point-count')
                position (if moving? (u/fmod (+ p shift) 1.0) p)
                first-pos (aget positions 0)
                last-pos (aget positions (dec n))]

            (if (<= position first-pos)
              (aget param-values 0)
              (if (>= position last-pos)
                (aget param-values (dec n))

                (let [found (index-after positions position)
                      before-idx (if (neg? found) (dec n) (dec found))
                      after-idx (if (neg? found) 0 found)

                      p1 (aget positions before-idx)
                      p2 (aget positions after-idx)
                      range-val (- p2 p1)
                      t (if (zero? range-val) 0.0 (/ (- position p1) range-val))

                      curved-t (interp/apply-interpolation t (nth interp-modes before-idx))

                      v1 (aget param-values before-idx)
                      v2 (aget param-values after-idx)]

                  (interp/interpolate-value v1 v2 curved-t)))))))

      (constant-fn 0.0))))

(defn- without-context
  [compile]
  (fn [config point-count _context] (compile config point-count)))

(def modulator-compilers
  "{type compiler} of the per-point modulator types: each (fn [config
   point-count context] (fn [x y idx] value)), context the frame's or nil;
   only a keyframe animation that moves reads it."
  {:pos-x                   (without-context compile-pos-x)
   :pos-y                   (without-context compile-pos-y)
   :radial                  (without-context compile-radial)
   :point-index             (without-context compile-point-index)
   :angle                   (without-context compile-angle)
   :unified-keyframe-param  compile-unified-keyframe-param})

(defn- at-point
  [compile needs]
  (fn [config {:keys [x y point-index point-count] :as context}]
    (if (every? #(get context %) needs)
      ((compile config (or point-count 1)) (double (or x 0.0)) (double (or y 0.0)) (long (or point-index 0)))
      (double (:min config)))))

(def modulator-evaluators
  "Map of modulator type keywords to their evaluation functions.
   Each function takes [config context] and returns a value."
  {:sine         (wave-evaluator :sine)
   :triangle     (wave-evaluator :triangle)
   :sawtooth     (wave-evaluator :sawtooth)
   :ease-in      (wave-evaluator :ease-in)
   :ease-out     (wave-evaluator :ease-out)
   :ease-in-out  (wave-evaluator :ease-in-out)
   :square       (wave-evaluator :square)
   :decay        eval-decay
   :random       eval-random
   :envelope     eval-envelope
   :step         eval-step
   :energy       eval-energy
   :midi         eval-midi
   :osc          eval-osc
   :macro        eval-macro
   :point-index  (at-point compile-point-index [:point-index :point-count])
   :pos-x        (at-point compile-pos-x [:x])
   :pos-y        (at-point compile-pos-y [:y])
   :radial       (at-point compile-radial [:x :y])
   :angle        (at-point compile-angle [:x :y])
   :unified-keyframe-param eval-unified-keyframe-param})
