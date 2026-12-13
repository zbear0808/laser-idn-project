(ns laser-show.animation.keyframes
  "Keyframe interpolation for effect parameter animation.
   
   Keyframe modulators allow defining exact parameter values at specific
   positions within a period, with interpolation between them. Each keyframe's
   :interpolation key determines the curve used for interpolation TO THE NEXT keyframe.
   
   Supported interpolation modes:
   - :linear (default) - Linear interpolation
   - :exp-decay - Ease out (fast start, slow end)
   - :exp-grow - Ease in (slow start, fast end)
   - :ease-in-out - Ease in and out (slow start, slow end)
   - :step - Hold value until next keyframe
   
   Usage:
   {:keyframes [{:position 0.0 :params {:x 0 :y 0} :interpolation :linear}
                {:position 0.5 :params {:x 1 :y 1} :interpolation :exp-decay}
                {:position 1.0 :params {:x 0 :y 0} :interpolation :step}]
    :period 2.0
    :loop-mode :loop}"
  (:require
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.pulses :as pulses]
   [laser-show.animation.time :as time]
   [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private sqrt-2 (Math/sqrt 2.0))

(def default-config
  "A keyframe animation's settings when it is made, and what a saved one
   opens with for a setting it is missing or holds as a value no edit makes
   (filled): the readers take them as stored."
  {:driver :time
   :period 4.0
   :time-unit :beats
   :loop-mode :loop
   :edge-behavior :clamp
   :normalize? true})

(def ^:private setting-valid?
  {:driver #{:time :point-index :pos-x :pos-y :radial}
   :period #(some? (cue-timing/positive %))
   :time-unit #{:beats :seconds}
   :loop-mode #{:loop :once}
   :edge-behavior #{:clamp :wrap}
   :normalize? boolean?})

(defn- settings-filled
  [km]
  (if-let [bad (seq (remove #((setting-valid? %) (get km %)) (keys default-config)))]
    (merge km (select-keys default-config bad))
    km))

(defn filled
  "x (chains, or any part of them) with every keyframe animation in it (an
   effect's :keyframe-modulator) given default-config's value for each
   setting it is missing or holds as a value no edit makes (a :period that
   isn't a finite number above 0, a :driver the panel doesn't offer): what
   a saved show, rig file or clip opens with. The same x (identical?) when
   none needs one."
  [x]
  (cond
    (map? x) (let [x (u/update-vals-same x filled)
                   km (:keyframe-modulator x)]
               (if (map? km)
                 (u/update-same x :keyframe-modulator settings-filled)
                 x))
    (vector? x) (u/mapv-same filled x)
    :else x))

(defn spatial-driver?
  "Returns true if the driver type is spatial (requires per-point evaluation)"
  [driver]
  (contains? #{:point-index :pos-x :pos-y :radial} driver))

(defn calculate-time-position
  "Calculate position in [0,1] based on time and period settings.
   
   Parameters:
   - config: Map with :period, :time-unit, :loop-mode keys, and :restart-on
     to count from the newest press of a source (pulses/rebase), as the
     waves do
   - context: Modulation context with the cue's accumulators
   
   Returns: Position in [0, 1]"
  ^double [{:keys [period time-unit loop-mode restart-on]} context]
  (let [period' (double period)
        context (if (and restart-on (not= :own restart-on))
                  (pulses/rebase context restart-on (not= :once loop-mode))
                  context)]
    (if (= loop-mode :once)
      (time/calculate-once-progress context period' time-unit)
      (u/fmod (/ (time/get-loop-time-from-context context time-unit) period') 1.0))))

(defn calculate-spatial-position
  "Calculate position in [0,1] based on spatial context and driver type.
   Delegates to get-spatial-position for the actual calculation.
   
   Parameters:
   - driver: Spatial driver type (:point-index, :pos-x, :pos-y, :radial)
   - context: Modulation context with per-point data
   - config: Optional config map for driver-specific settings
   
   Returns: Position in [0, 1]"
  (^double [driver context]
   (calculate-spatial-position driver context default-config))
  (^double [driver context config]
   (let [x (double (or (:x context) 0.0))
         y (double (or (:y context) 0.0))
         point-index (long (or (:point-index context) 0))
         point-count (long (or (:point-count context) 1))
         normalize? (:normalize? config)]
     (case driver
       :point-index (let [pc (double point-count)]
                      (if (<= pc 1.0)
                        0.0
                        (double (/ (double point-index) (double (- pc 1.0))))))
       :pos-x (/ (+ x 1.0) 2.0)
       :pos-y (/ (+ y 1.0) 2.0)
       :radial (let [dist (Math/sqrt (+ (* x x) (* y y)))
                     max-dist (double (if normalize? sqrt-2 1.0))]
                 (min 1.0 (/ dist max-dist)))
       0.0))))

(defn get-keyframe-position
  "Get the current position [0,1] for keyframe evaluation based on driver type.
   
   Routes to time-based or spatial calculation depending on the driver.
   
   Parameters:
   - config: Keyframe config map with :driver, :period, :time-unit, :loop-mode
   - context: Modulation context with timing and spatial info
   
   Returns: Position in [0, 1]"
  ^double [{:keys [driver] :as config} context]
  (if (spatial-driver? driver)
    (calculate-spatial-position driver context config)
    (calculate-time-position config context)))

(defn find-surrounding-keyframes
  "Find the keyframes before and after the given phase position.
   Handles wrap-around for looping.
   
   Parameters:
   - sorted-keyframes: Keyframes sorted by :position
   - phase: Position within period (0.0 to 1.0)
   
   Returns: [before-keyframe after-keyframe]"
  [sorted-keyframes phase]
  (let [n (count sorted-keyframes)]
    (cond
      (= n 1) [(first sorted-keyframes) (first sorted-keyframes)]
      
      :else
      (let [phase' (double phase)
            after-idx (u/index-where #(>= (double (:position %)) phase') sorted-keyframes)]
        (if after-idx
          (let [before-idx (if (zero? (long after-idx)) (dec n) (dec (long after-idx)))]
            [(nth sorted-keyframes before-idx)
             (nth sorted-keyframes after-idx)])
          [(last sorted-keyframes) (first sorted-keyframes)])))))

(defn calculate-interp-factor
  "Calculate linear interpolation factor between two keyframes.
   
   Parameters:
   - before: Keyframe before current phase
   - after: Keyframe after current phase
   - phase: Current position within period (0.0 to 1.0)
   
   Returns: Interpolation factor t (0.0 to 1.0)"
  ^double [before after ^double phase]
  (let [p1 (double (:position before))
        p2 (double (:position after))
        range-val (if (< p2 p1)
                    (+ (- 1.0 p1) p2)
                    (- p2 p1))
        offset (if (< phase p1)
                (+ (- 1.0 p1) phase)
                (- phase p1))]
   (if (zero? range-val) 0.0 (/ offset range-val))))

(defn find-surrounding-keyframes-clamped
 "Find the keyframes before and after the given position, without wrap-around.
  Used for spatial keyframes where clamping to first/last is preferred.
  
  Parameters:
  - sorted-keyframes: Keyframes sorted by :position
  - position: Position value (0.0 to 1.0)
  
  Returns: [before-keyframe after-keyframe]"
 [sorted-keyframes ^double position]
 (let [n (count sorted-keyframes)]
   (cond
     (= n 1)
     [(first sorted-keyframes) (first sorted-keyframes)]
     
     (<= position (double (:position (first sorted-keyframes))))
     [(first sorted-keyframes) (first sorted-keyframes)]
     
     (>= position (double (:position (last sorted-keyframes))))
     [(last sorted-keyframes) (last sorted-keyframes)]
     
     :else
     (let [after-idx (u/index-where #(> (double (:position %)) position) sorted-keyframes)]
       (if after-idx
         [(nth sorted-keyframes (dec (long after-idx)))
          (nth sorted-keyframes after-idx)]
         [(last sorted-keyframes) (last sorted-keyframes)])))))

(defn eval-keyframe
  "Evaluate keyframe modulator by interpolating between keyframes.
   
   The keyframe modulator allows users to define exact parameter values at
   specific positions within a period. Each keyframe's :interpolation key
   determines the curve used for interpolation TO THE NEXT keyframe.
   
   Supports both time-based drivers (default) and spatial drivers for per-point
   evaluation based on point position in space.
   
   Parameters:
   - config: Keyframe modulator config map with:
     - :keyframes - Vector of {:position (0.0-1.0) :params {...} :interpolation kw} maps
     - :driver - Driver type (:time, :point-index, :pos-x, :pos-y, :radial)
     - :edge-behavior - Edge behavior (:wrap or :clamp)
     - :period - Beats (or seconds) per cycle for the time driver
     - :time-unit - :beats or :seconds
     - :loop-mode - :loop or :once
     (default-config holds each one's value when it is made)
   - context: Modulation context (mod/make-context) with its timing, and
     for spatial drivers its point (:x, :y, :point-index, :point-count)
   
   Returns: Interpolated params map, or nil if no keyframes"
  [config context]
  (when-let [keyframes (seq (:keyframes config))]
    (let [position (get-keyframe-position config context)
          sorted-keyframes (vec (sort-by :position keyframes))
          [before after] (if (= :clamp (:edge-behavior config))
                           (find-surrounding-keyframes-clamped sorted-keyframes position)
                           (find-surrounding-keyframes sorted-keyframes position))
          t (calculate-interp-factor before after position)]
      (interp/interpolate-params (:params before) (:params after) t (:interpolation before)))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
