(ns laser-show.animation.keyframes
  "Keyframe animations: a parameter's values at positions (0..1) of a period,
   or across a frame for a spatial driver (repeated :repeats times, moving
   :scroll cycles per :time-unit), each keyframe's :interpolation curving to
   the next: {:keyframes [{:position 0.0 :params {:x 0} :interpolation :linear} …]
    :period 2.0 :loop-mode :loop}"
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
   :normalize? true
   :repeats 1.0
   :scroll 0.0})

(def ^:private setting-valid?
  {:driver #{:time :point-index :pos-x :pos-y :radial}
   :period #(some? (cue-timing/positive %))
   :time-unit #{:beats :seconds}
   :loop-mode #{:loop :once}
   :edge-behavior #{:clamp :wrap}
   :normalize? boolean?
   :repeats #(some? (cue-timing/positive %))
   :scroll #(some? (cue-timing/finite %))})

(defn setting
  "config's setting k as it plays: its own value, or default-config's when it
   holds none an edit makes."
  [config k]
  (let [v (get config k)]
    (if ((setting-valid? k) v) v (get default-config k))))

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
   (let [{:keys [x y point-index point-count]} context]
     (case driver
       :point-index (if (and point-index point-count (> (double point-count) 1.0))
                      (/ (double point-index) (- (double point-count) 1.0))
                      0.0)
       :pos-x (if (some? x) (/ (+ (double x) 1.0) 2.0) 0.5)
       :pos-y (if (some? y) (/ (+ (double y) 1.0) 2.0) 0.5)
       :radial (if (and (some? x) (some? y))
                 (let [x (double x)
                       y (double y)]
                   (min 1.0 (/ (Math/sqrt (+ (* x x) (* y y)))
                               (double (if (:normalize? config) sqrt-2 1.0)))))
                 0.0)
       0.0))))

(defn repeats
  "config's :repeats as a double, its default when it has none that an edit makes."
  ^double [config]
  (double (setting config :repeats)))

(defn repeated?
  "Does config repeat or scroll its spatial keyframes, so their position
   wraps (wrap-position)? Not at 1 repeat and no scroll: the default."
  [config]
  (not (and (== 1.0 (repeats config)) (zero? (double (setting config :scroll))))))

(defn scroll-phase
  "How far config's spatial keyframes have scrolled at the context's time, in
   0..1: frac(:scroll × t), t the loop time in :time-unit counted from
   :restart-on's newest press, as calculate-time-position counts it."
  ^double [{:keys [time-unit restart-on] :as config} context]
  (let [scroll (double (setting config :scroll))]
    (if (zero? scroll)
      0.0
      (let [context (if (and restart-on (not= :own restart-on))
                      (pulses/rebase context restart-on true)
                      context)]
        (u/fmod (* scroll (time/get-loop-time-from-context context time-unit)) 1.0)))))

(defn wrap-position
  "The position in [0, 1) spatial keyframes are read at for a driver's
   position s: frac(repeats × s + phase), phase from scroll-phase."
  ^double [^double repeats ^double phase ^double s]
  (u/fmod (+ (* repeats s) phase) 1.0))

(defn get-keyframe-position
  "The position in 0..1 a keyframe animation reads: spatial for a spatial
   :driver (repeated and scrolled when repeated?), else time."
  ^double [{:keys [driver] :as config} context]
  (if (spatial-driver? driver)
    (let [s (calculate-spatial-position driver context config)]
      (if (repeated? config)
        (wrap-position (repeats config) (scroll-phase config context) s)
        s))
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
