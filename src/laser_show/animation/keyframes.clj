(ns laser-show.animation.keyframes
  "Keyframe animations: a parameter's values at positions (0..1) of a period,
   or across a frame for a spatial driver (repeated, scrolled and moved: see
   spatial-position), each keyframe's :interpolation (:linear, :exp-decay,
   :exp-grow, :ease-in-out, :sine, :step) curving to the next:
   {:keyframes [{:position 0.0 :params {:x 0} :interpolation :linear} …] :period 2.0}"
  (:require
   [laser-show.animation.cue-timing :as cue-timing]
   [laser-show.animation.interpolation :as interp]
   [laser-show.animation.modulator-registry :as reg]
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

(defn valid-setting?
  "Does an edit of keyframe setting k to v make a value the readers take as
   stored (default-config's settings); any v for a setting it doesn't hold?"
  [k v]
  (if-let [ok? (setting-valid? k)] (boolean (ok? v)) true))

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

(defn- positions-filled
  [km]
  (if (vector? (:keyframes km))
    (u/update-same km :keyframes
                   (partial u/mapv-same #(if (or (not (map? %)) (cue-timing/finite (:position %)))
                                           %
                                           (assoc % :position 0.0))))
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
                 (u/update-same x :keyframe-modulator (comp settings-filled positions-filled))
                 x))
    (vector? x) (u/mapv-same filled x)
    :else x))

(defn selected-index
  "Which of keyframes an editor shows and edits for idx, the last one picked:
   idx itself, the last keyframe when it is past the end, the first when none
   was picked (nil)."
  [keyframes idx]
  (if (nil? idx)
    0
    (max 0 (min (long idx) (dec (count keyframes))))))

(defn plain-params
  "params with each modulator's static value in its place: what a keyframe holds."
  [params]
  (update-vals params #(if (or (nil? %) (reg/modulated? %)) (reg/get-static-value % 0.0) %)))

(defn without-modulators
  "params with every modulator switched off: keyframes and they are exclusive."
  [params]
  (update-vals params #(if (reg/modulated? %) (assoc % :active? false) %)))

(defn indices-at
  "The indices of the keyframes at positions, a set."
  [keyframes positions]
  (keep-indexed (fn [i kf] (when (contains? positions (:position kf)) i)) keyframes))

(defn marked-indices
  "The indices of the keyframes an editor has selected together, a sorted set: those at
   marks (#{position}) and selected, the one it edits."
  [keyframes marks selected]
  (into (sorted-set selected) (indices-at keyframes marks)))

(def driver-places
  "{driver kind}: the place (animation.place/place-fn) each spatial driver reads."
  {:point-index :points :pos-x :x :pos-y :y :radial :radius})

(def driver-names
  "What each driver is called, in the order the editor offers them."
  [[:time "Time"]
   [:point-index "Point Index"]
   [:pos-x "Position X"]
   [:pos-y "Position Y"]
   [:radial "Radial"]])

(defn driver-name
  "driver's name; Time's for none."
  [driver]
  (get (into {} driver-names) driver "Time"))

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

(defn repeats
  "config's :repeats as a double, its default when it has none that an edit makes."
  ^double [config]
  (double (setting config :repeats)))

(defn moves?
  "Does keyframe animation config scroll its spatial profile over time: a
   spatial :driver whose :moves is :forward or :back? Any other :moves,
   missing or not, is Still."
  [config]
  (and (spatial-driver? (:driver config))
       (contains? #{:forward :back} (:moves config))))

(defn scrolls?
  "Does config's spatial profile move over time: a :scroll other than 0, or
   Moves (moves?)?"
  [config]
  (or (moves? config) (not (zero? (double (setting config :scroll))))))

(defn repeated?
  "Does config repeat or move its spatial keyframes, so their position wraps
   (wrap-position)? Not at 1 repeat, no scroll and Still: the default."
  [config]
  (or (not (== 1.0 (repeats config))) (scrolls? config)))

(defn- moves-phase
  ^double [config context]
  (case (:moves config)
    :forward (- (calculate-time-position config context))
    :back (calculate-time-position config context)
    0.0))

(defn scroll-phase
  "How far config's spatial keyframes have moved at the context's time, in 0..1:
   frac(:scroll × t + m), t the loop time in :time-unit from :restart-on's newest
   press, m :moves' share of its :period (calculate-time-position), less :forward."
  ^double [{:keys [time-unit restart-on] :as config} context]
  (let [scroll (double (setting config :scroll))
        scrolled (if (zero? scroll)
                   0.0
                   (let [context (if (and restart-on (not= :own restart-on))
                                   (pulses/rebase context restart-on true)
                                   context)]
                     (* scroll (time/get-loop-time-from-context context time-unit))))
        moved (if (moves? config) (moves-phase config context) 0.0)]
    (u/fmod (+ scrolled moved) 1.0)))

(defn wrap-position
  "The position in [0, 1) spatial keyframes are read at for a driver's
   position s: frac(repeats × s + phase), phase from scroll-phase."
  ^double [^double repeats ^double phase ^double s]
  (u/fmod (+ (* repeats s) phase) 1.0))

(defn spatial-position
  "The position in 0..1 config's spatial keyframes are read at for the context's
   point: its :driver's, wrapped by :repeats and scroll-phase when repeated?."
  ^double [{:keys [driver] :as config} context]
  (let [s (calculate-spatial-position driver context config)]
    (if (repeated? config)
      (wrap-position (repeats config) (scroll-phase config context) s)
      s)))

(defn get-keyframe-position
  "The position in 0..1 a keyframe animation reads: spatial-position for a
   spatial :driver, else time."
  ^double [{:keys [driver] :as config} context]
  (if (spatial-driver? driver)
    (spatial-position config context)
    (calculate-time-position config context)))

(defn find-surrounding-keyframes
  "[before after], the keyframes around phase in sorted-keyframes (a
   vector), wrapping."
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
          [(peek sorted-keyframes) (first sorted-keyframes)])))))

(defn calculate-interp-factor
  "The factor t in 0..1 of phase between before's and after's positions,
   across the wrap: 1 where a keyframe at 1 meets the one at 0."
  ^double [before after ^double phase]
  (let [p1 (double (:position before))
        p2 (double (:position after))
        range-val (if (< p2 p1)
                    (+ (- 1.0 p1) p2)
                    (- p2 p1))
        offset (if (< phase p1)
                (+ (- 1.0 p1) phase)
                (- phase p1))]
   (if (zero? range-val)
     (if (< p2 p1) 1.0 0.0)
     (/ offset range-val))))

(defn find-surrounding-keyframes-clamped
 "[before after], the keyframes around position, clamped to the first and
  last of sorted-keyframes (a vector) without wrapping: for spatial
  keyframes."
 [sorted-keyframes ^double position]
 (let [n (count sorted-keyframes)]
   (cond
     (= n 1)
     [(first sorted-keyframes) (first sorted-keyframes)]
     
     (<= position (double (:position (first sorted-keyframes))))
     [(first sorted-keyframes) (first sorted-keyframes)]
     
     (>= position (double (:position (peek sorted-keyframes))))
     [(peek sorted-keyframes) (peek sorted-keyframes)]
     
     :else
     (let [after-idx (u/index-where #(> (double (:position %)) position) sorted-keyframes)]
       (if after-idx
         [(nth sorted-keyframes (dec (long after-idx)))
          (nth sorted-keyframes after-idx)]
         [(peek sorted-keyframes) (peek sorted-keyframes)])))))

(defn params-at
  "The params map config's keyframes (at least one) play at position (0 to
   1), interpolated between the two around it, with :edge-behavior :wrap or
   :clamp."
  [config ^double position]
  (let [sorted-keyframes (vec (sort-by :position (:keyframes config)))
        [before after] (if (= :clamp (:edge-behavior config))
                         (find-surrounding-keyframes-clamped sorted-keyframes position)
                         (find-surrounding-keyframes sorted-keyframes position))
        t (calculate-interp-factor before after position)]
    (interp/interpolate-params (:params before) (:params after) t (:interpolation before))))

(defn eval-keyframe
  "The params map interpolated between config's keyframes at the context's
   position (time, or its point for a spatial :driver), with :edge-behavior
   :wrap or :clamp; nil without keyframes."
  [config context]
  (when (seq (:keyframes config))
    (params-at config (get-keyframe-position config context))))

(defn- in-order
  [keyframes kf]
  (let [sorted (vec (sort-by :position keyframes))]
    {:keyframes sorted :idx (.indexOf ^java.util.List sorted kf)}))

(defn moved
  "{:keyframes :idx}: keyframes with keyframe idx at position (held to 0 to
   1), values ({param value}, or nil) set on it, in order, and where it is
   now."
  [keyframes idx ^double position values]
  (let [kf (cond-> (assoc (nth keyframes idx) :position (Math/clamp position 0.0 1.0))
             (seq values) (update :params merge values))]
    (in-order (assoc (vec keyframes) idx kf) kf)))

(defn- with-defaults
  [config specs]
  (let [ks (into #{} (mapcat (comp keys :params)) (:keyframes config))
        defaults (into {} (comp (filter #(and (ks (:key %)) (#{:float :int} (:type %)))) (map (juxt :key :default))) specs)]
    (update config :keyframes (partial mapv #(update % :params (partial merge defaults))))))

(defn- playing-params
  [config specs ^double position]
  (reduce (fn [params {:keys [key type]}]
            (let [v (when (= :int type) (cue-timing/finite (get params key)))]
              (if v (assoc params key (Math/round (double v))) params)))
          (params-at (cond-> config (spatial-driver? (:driver config)) (with-defaults specs)) position)
          specs))

(defn colour?
  "Do parameters ks, a set or a map by key, hold a colour (interpolation/colour-keys)?"
  [ks]
  (every? #(contains? ks %) interp/colour-keys))

(defn shown-colour
  "params' colour as the editors show it, [r g b]: each channel held to 0..1,
   its default in specs where params hold no finite number."
  [params specs]
  (mapv (fn [k]
          (let [default (:default (u/seek #(= k (:key %)) specs))]
            (cue-timing/finite-in (get params k) 0.0 1.0 default)))
        interp/colour-keys))

(defn colour-at
  "The colour, [r g b], config's keyframes of an effect with parameters specs
   play at position (0 to 1)."
  [config specs ^double position]
  (shown-colour (playing-params config specs position) specs))

(defn segment-index
  "The index in keyframes, in order, of the one whose :interpolation shapes
   what plays at position (0 to 1); nil where config holds an end."
  [{:keys [keyframes edge-behavior]} ^double position]
  (let [n (count keyframes)
        after (long (or (u/index-where #(> (double (:position %)) position) keyframes) n))]
    (cond
      (< 0 after n) (dec after)
      (and (= :wrap edge-behavior) (pos? n)) (dec n))))

(defn added
  "{:keyframes :idx}: config's keyframes with one more at position (held to 0
   to 1), and where it is: what plays there, a whole number for an :int one of
   specs, then values ({param value}, or nil); its segment's :interpolation."
  [config specs position values]
  (let [position (Math/clamp (double position) 0.0 1.0)
        keyframes (vec (:keyframes config))
        shaping (get keyframes (or (segment-index config position) 0))
        kf {:position position
            :params (merge (playing-params config specs position) values)
            :interpolation (:interpolation shaping :linear)}]
    (in-order (conj keyframes kf) kf)))
