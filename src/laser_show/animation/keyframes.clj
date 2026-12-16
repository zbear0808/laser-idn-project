(ns laser-show.animation.keyframes
  "Keyframe animations: a parameter's values at positions (0..1) of a period,
   or across a frame for a spatial driver, each keyframe's :interpolation
   (:linear, :exp-decay, :exp-grow, :ease-in-out, :step) curving to the next:
   {:keyframes [{:position 0.0 :params {:x 0} :interpolation :linear} …]
    :period 2.0 :loop-mode :loop}"
  (:require
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.place :as place]
   [laser-show.animation.pulses :as pulses]
   [laser-show.animation.time :as time]
   [laser-show.common.util :as u])
  (:import [clojure.lang IFn$DDLD]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def default-config
  "A keyframe animation's settings when it is made, and what a saved one
   opens with for a setting it is missing or holds as a value no edit makes
   (filled): the readers take them as stored."
  {:driver :time
   :period 4.0
   :time-unit :beats
   :loop-mode :loop
   :edge-behavior :clamp
   :normalize? true
   :repeats 1.0})

(def ^:private setting-valid?
  {:driver #{:time :point-index :pos-x :pos-y :radial}
   :period #(some? (cue-timing/positive %))
   :time-unit #{:beats :seconds}
   :loop-mode #{:loop :once}
   :edge-behavior #{:clamp :wrap}
   :normalize? boolean?
   :repeats #(when-let [r (cue-timing/positive %)] (<= (double r) 64.0))})

(defn valid-setting?
  "Is v a value an edit may give setting k: one default-config's setting
   may hold (:repeats a finite number in (0, 64]); any v for a setting
   default-config doesn't hold."
  [k v]
  (if-let [valid? (setting-valid? k)]
    (boolean (valid? v))
    true))

(defn- settings-filled
  [km]
  (if-let [bad (seq (remove #((setting-valid? %) (get km %)) (keys default-config)))]
    (merge km (select-keys default-config bad))
    km))

(defn filled
  "x with every keyframe animation in it given default-config's value for a
   setting it lacks or holds as a value no edit makes: what a saved file
   opens with. x itself (identical?) when none needs one."
  [x]
  (cond
    (map? x) (let [x (u/update-vals-same x filled)
                   km (:keyframe-modulator x)]
               (if (map? km)
                 (u/update-same x :keyframe-modulator settings-filled)
                 x))
    (vector? x) (u/mapv-same filled x)
    :else x))

(def driver-places
  "{driver kind}: the place (animation.place/place-fn) each spatial driver reads."
  {:point-index :points :pos-x :x :pos-y :y :radial :radius})

(defn spatial-driver?
  "Returns true if the driver type is spatial (requires per-point evaluation)"
  [driver]
  (contains? #{:point-index :pos-x :pos-y :radial} driver))

(defn calculate-time-position
  "The position in 0..1 of the context's time in config's :period,
   :time-unit and :loop-mode, counting from :restart-on's newest press."
  ^double [{:keys [period time-unit loop-mode restart-on]} context]
  (let [period' (double period)
        context (if (and restart-on (not= :own restart-on))
                  (pulses/rebase context restart-on (not= :once loop-mode))
                  context)]
    (if (= loop-mode :once)
      (time/calculate-once-progress context period' time-unit)
      (u/fmod (/ (time/get-loop-time-from-context context time-unit) period') 1.0))))

(defn calculate-spatial-position
  "The 0..1 position of the context's point for a spatial driver (:point-index,
   :pos-x, :pos-y, :radial; config's :normalize?). A context with no point reads
   as point 0: 0.5 on :pos-x and :pos-y, else 0.0."
  (^double [driver context]
   (calculate-spatial-position driver context default-config))
  (^double [driver context config]
   (let [{:keys [x y point-index point-count]} context
         at (fn ^double [x y idx]
              (.invokePrim ^IFn$DDLD (place/place-fn (get driver-places driver) (:normalize? config) point-count)
                           (double x) (double y) (long idx)))]
     (case driver
       :point-index (if (and point-index point-count (> (double point-count) 1.0)) (at 0.0 0.0 point-index) 0.0)
       :pos-x (if (some? x) (at x 0.0 0) 0.5)
       :pos-y (if (some? y) (at 0.0 y 0) 0.5)
       :radial (if (and (some? x) (some? y)) (at x y 0) 0.0)
       0.0))))

(defn moves?
  "Does keyframe animation config scroll its spatial profile over time: a
   spatial :driver whose :moves is :forward or :back? Any other :moves,
   missing or not, is Still."
  [config]
  (and (spatial-driver? (:driver config))
       (contains? #{:forward :back} (:moves config))))

(defn moving-position
  "position, a spatial driver's 0..1, scrolled by config's :moves at the
   context's time in its :period: fmod(position - t, 1) going :forward,
   fmod(position + t, 1) going :back; position itself when it is :still."
  ^double [config context ^double position]
  (case (:moves config)
    :forward (u/fmod (- position (calculate-time-position config context)) 1.0)
    :back (u/fmod (+ position (calculate-time-position config context)) 1.0)
    position))

(defn repeated-position
  "position, a spatial driver's place, read with the profile repeated
   repeats times along the shape: position itself at 1.0, else
   frac(repeats * position), where a copy's end reads 1.0, as one copy's does."
  ^double [^double repeats ^double position]
  (if (== repeats 1.0)
    position
    (let [x (* repeats position)
          f (u/fmod x 1.0)]
      (if (and (zero? f) (pos? x)) 1.0 f))))

(defn repeats?
  "Does keyframe animation config repeat its spatial profile along the shape:
   a spatial :driver whose :repeats is a number other than 1.0? Any other
   :repeats, missing or not, is one copy."
  [config]
  (let [r (:repeats config)]
    (and (spatial-driver? (:driver config)) (number? r) (not (== (double r) 1.0)))))

(defn spatial-position
  "The 0..1 position a spatial keyframe animation reads at the context's
   point: its place, repeated when it repeats?, then scrolled by its :moves."
  ^double [{:keys [driver] :as config} context]
  (let [place (calculate-spatial-position driver context config)]
    (moving-position config context
                     (if (repeats? config) (repeated-position (double (:repeats config)) place) place))))

(defn get-keyframe-position
  "The position in 0..1 a keyframe animation reads: spatial-position for a
   spatial :driver, else time."
  ^double [{:keys [driver] :as config} context]
  (if (spatial-driver? driver)
    (spatial-position config context)
    (calculate-time-position config context)))

(defn find-surrounding-keyframes
  "[before after], the keyframes around phase in sorted-keyframes, wrapping."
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
  "The factor t in 0..1 of phase between before's and after's positions,
   across the wrap."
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
 "[before after], the keyframes around position, clamped to the first and
  last without wrapping: for spatial keyframes."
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
  "The params map interpolated between config's keyframes at the context's
   position (time, or its point for a spatial :driver), with :edge-behavior
   :wrap or :clamp; nil without keyframes."
  [config context]
  (when-let [keyframes (seq (:keyframes config))]
    (let [position (get-keyframe-position config context)
          sorted-keyframes (vec (sort-by :position keyframes))
          [before after] (if (= :clamp (:edge-behavior config))
                           (find-surrounding-keyframes-clamped sorted-keyframes position)
                           (find-surrounding-keyframes sorted-keyframes position))
          t (calculate-interp-factor before after position)]
      (interp/interpolate-params (:params before) (:params after) t (:interpolation before)))))
