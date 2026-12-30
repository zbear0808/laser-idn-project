(ns laser-show.animation.modulator-evaluators
  "The modulators' evaluators, each (fn [config context] value), and the
   compilers of the per-point types and of a wave spread along the shape,
   each (fn [config point-count context] (fn [x y idx] value)); modulators
   registers them, modulation evaluates them."
  (:require
   [laser-show.animation.colors :as colors]
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.time :as time]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.keyframes :as kf]
   [laser-show.animation.place :as place]
   [laser-show.animation.pulses :as pulses]
   [laser-show.common.util :as u]
   [laser-show.input.store :as store])
  (:import
   [clojure.lang IFn$DD IFn$DDLD IFn$LLDD]))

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
  (if (zero? offset)
    base
    (if (contains? ease-curves type)
      (u/fmod (- base offset) 1.0)
      (- base offset))))

(defn- spread-of
  ^double [config]
  (cue-timing/finite-or (:spread config) 0.0))

(defn- point-offset
  ^double [config {:keys [x y point-index point-count]}]
  (let [spread (spread-of config)]
    (if (or (zero? spread) (nil? x) (nil? y) (nil? point-index) (nil? point-count))
      0.0
      (* spread (.invokePrim ^IFn$DDLD (place/place-fn (:across config) true point-count)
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
          ^IFn$DDLD place (place/place-fn (:across config) true point-count)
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

(defn- wraps?
  [keyframe-mod]
  (= :wrap (:edge-behavior keyframe-mod)))

(defn- eval-unified-keyframe-param
  [{:keys [keyframe-mod param-key]} context]
  (let [{:keys [keyframes]} keyframe-mod]
    (if (seq keyframes)
      (let [position (kf/spatial-position keyframe-mod context)
            sorted-keyframes (vec (sort-by :position keyframes))
            [before after] (if (wraps? keyframe-mod)
                             (kf/find-surrounding-keyframes sorted-keyframes position)
                             (kf/find-surrounding-keyframes-clamped sorted-keyframes position))
            t (kf/calculate-interp-factor before after position)
            curved-t (interp/apply-interpolation t (:interpolation before))
            v1 (get-in before [:params param-key] 0.0)
            v2 (get-in after [:params param-key] 0.0)
            channel (interp/channel param-key)
            c1 (when channel (interp/colour-of (:params before)))
            c2 (when c1 (interp/colour-of (:params after)))]
        (cond
          c2 (interp/mixed-channel c1 c2 curved-t (long channel))
          (and (number? v1) (number? v2)) (interp/interpolate-value (double v1) (double v2) curved-t)
          :else v1))
      0.0)))

(defn- constant-fn
  [^double v]
  (fn ^double [^double _x ^double _y ^long _idx] v))

(defn- place-compiler
  [kind]
  (fn [config point-count]
    (let [min-v (double (:min config))
          range-v (- (double (:max config)) min-v)
          ^IFn$DDLD f (place/place-fn kind (:normalize? config) point-count)]
      (fn ^double [^double x ^double y ^long idx]
        (+ min-v (* (.invokePrim f x y idx) range-v))))))

(def ^:private compile-pos-x (place-compiler :x))

(def ^:private compile-pos-y (place-compiler :y))

(def ^:private compile-radial (place-compiler :radius))

(def ^:private compile-angle (place-compiler :angle))

(defn compile-point-index
  "(fn [^double x ^double y ^long idx] value) of a point index modulator
   (:min :max :wrap?) over point-count points."
  [config point-count]
  (let [min-v (double (:min config))
        range-v (- (double (:max config)) min-v)
        wrap? (boolean (:wrap? config))
        ^IFn$DDLD f (place/place-fn :points nil point-count)]
    (if (pos? (long point-count))
      (fn ^double [^double x ^double y ^long idx]
        (let [t (.invokePrim f x y idx)
              t' (if wrap? (u/fmod t 1.0) t)]
          (+ min-v (* t' range-v))))
      (constant-fn min-v))))

(defn- index-after
  ^long [^doubles positions ^double position]
  (let [n (alength positions)]
    (loop [i 0]
      (if (>= i n)
        -1
        (if (> (aget positions i) position)
          i
          (recur (inc i)))))))

(defn- index-from
  ^long [^doubles positions ^double position]
  (let [n (alength positions)]
    (loop [i 0]
      (if (>= i n)
        -1
        (if (>= (aget positions i) position)
          i
          (recur (inc i)))))))

(defn- number-mixer
  [^doubles values]
  (fn ^double [^long before ^long after ^double t]
    (interp/interpolate-value (aget values before) (aget values after) t)))

(defn- colour-mixer
  [^doubles values colours ^long channel]
  (let [n (count colours)
        lightness (double-array n)
        as (double-array n)
        bs (double-array n)
        nexts (map vector colours (concat (rest colours) (take 1 colours)))
        held? (boolean-array (map (fn [[c1 c2]] (and (some? c1) (= c1 c2))) nexts))
        mixed? (boolean-array (map (fn [[c1 c2]] (and (some? c1) (some? c2) (not= c1 c2))) nexts))]
    (dotimes [i n]
      (when-let [[red green blue] (nth colours i)]
        (colors/let-oklab [[L a b] [(double red) (double green) (double blue)]]
          (aset lightness i L)
          (aset as i a)
          (aset bs i b))))
    (fn ^double [^long before ^long after ^double t]
      (cond
        (aget held? before) (aget values before)
        (not (aget mixed? before)) (interp/interpolate-value (aget values before) (aget values after) t)
        (<= t 0.0) (aget values before)
        (>= t 1.0) (aget values after)
        :else (colors/oklab-channel (interp/interpolate-value (aget lightness before) (aget lightness after) t)
                                    (interp/interpolate-value (aget as before) (aget as after) t)
                                    (interp/interpolate-value (aget bs before) (aget bs after) t)
                                    channel)))))

(defn- mixer
  [sorted-keyframes param-key]
  (let [values (double-array (map #(double (get-in % [:params param-key] 0.0)) sorted-keyframes))]
    (if-let [channel (interp/channel param-key)]
      (colour-mixer values (mapv #(interp/colour-of (:params %)) sorted-keyframes) (long channel))
      (number-mixer values))))

(defn- wrapped-value
  ^double [^doubles positions mix interp-modes ^double position]
  (let [after-idx (max 0 (index-from positions position))
        before-idx (if (zero? after-idx) (dec (alength positions)) (dec after-idx))
        p1 (aget positions before-idx)
        p2 (aget positions after-idx)
        range-val (if (< p2 p1) (+ (- 1.0 p1) p2) (- p2 p1))
        offset (if (< position p1) (+ (- 1.0 p1) position) (- position p1))
        t (if (zero? range-val) (if (< p2 p1) 1.0 0.0) (/ offset range-val))]
    (.invokePrim ^IFn$LLDD mix before-idx after-idx
                 (interp/apply-interpolation t (nth interp-modes before-idx)))))

(defn compile-unified-keyframe-param
  "(fn [^double x ^double y ^long idx] value) of a spatial keyframe
   animation's :param-key, a colour's channel mixed in Oklab, over point-count points;
   its keyframes are sorted once, its scroll's phase read from the frame's context."
  [config point-count context]
  (let [{:keys [keyframe-mod param-key]} config
        {:keys [keyframes driver normalize?]} keyframe-mod
        point-count' (long point-count)
        repeated? (kf/repeated? keyframe-mod)
        repeats (kf/repeats keyframe-mod)
        phase (if (and repeated? context) (kf/scroll-phase keyframe-mod context) 0.0)]

    (if (seq keyframes)
      (let [sorted-keyframes (vec (sort-by :position keyframes))
            n (count sorted-keyframes)

            pos-fn (if-let [kind (get kf/driver-places driver)]
                     (place/place-fn kind normalize? point-count')
                     (constant-fn 0.0))

            positions (double-array (map :position sorted-keyframes))

            ^IFn$LLDD mix (mixer sorted-keyframes param-key)

            interp-modes (mapv :interpolation sorted-keyframes)]

        (if (wraps? keyframe-mod)
          (fn ^double [^double x ^double y ^long idx]
            (let [s (.invokePrim ^IFn$DDLD pos-fn x y idx)]
              (wrapped-value positions mix interp-modes
                             (if repeated? (kf/wrap-position repeats phase s) s))))
          (fn ^double [^double x ^double y ^long idx]
            (let [s (.invokePrim ^IFn$DDLD pos-fn x y idx)
                  position (if repeated? (kf/wrap-position repeats phase s) s)
                  first-pos (aget positions 0)
                  last-pos (aget positions (dec n))]

              (if (<= position first-pos)
                (.invokePrim mix 0 0 0.0)
                (if (>= position last-pos)
                  (.invokePrim mix (dec n) (dec n) 0.0)

                  (let [found (index-after positions position)
                        before-idx (if (neg? found) (dec n) (dec found))
                        after-idx (if (neg? found) 0 found)

                        p1 (aget positions before-idx)
                        p2 (aget positions after-idx)
                        range-val (- p2 p1)
                        t (if (zero? range-val) 0.0 (/ (- position p1) range-val))

                        curved-t (interp/apply-interpolation t (nth interp-modes before-idx))]

                    (.invokePrim mix before-idx after-idx curved-t))))))))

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
