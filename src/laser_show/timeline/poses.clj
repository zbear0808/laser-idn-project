(ns laser-show.timeline.poses
  "A clip effect's poses: its keyframes, each holding every parameter, as the
   timeline's pose lane shows and edits them, in the clip's own beats. A beat is
   a keyframe's :position times the :period; an edit keeps every other pose's
   beat, growing the period when it must. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const same-beat 1.0e-6)

(defn posed?
  "Does effect fx play poses a pose lane can show: keyframes on, over time in beats, from
   its clip's start?"
  [fx]
  (let [km (:keyframe-modulator fx)]
    (boolean (and (:enabled? km)
                  (seq (:keyframes km))
                  (not (kf/spatial-driver? (kf/setting km :driver)))
                  (= :beats (kf/setting km :time-unit))
                  (contains? #{nil :own} (:restart-on km))))))

(defn style
  "The lanes effect fx opens to: :poses or :curves. What it has decides; with neither, picked
   (the editor's choice for it), else its kind (effects/posable?)."
  [fx picked]
  (cond
    (posed? fx) :poses
    (or (seq (:automation fx)) (:enabled? (:keyframe-modulator fx))) :curves
    picked picked
    (effects/posable? (effects/get-effect (:effect-id fx))) :poses
    :else :curves))

(defn period
  "The beats fx's poses run over, once or in each loop."
  ^double [fx]
  (double (kf/setting (:keyframe-modulator fx) :period)))

(defn loops?
  "Do fx's poses repeat every period?"
  [fx]
  (= :loop (kf/setting (:keyframe-modulator fx) :loop-mode)))

(defn beats
  "The own beat of each of fx's poses, by index."
  [fx]
  (let [p (period fx)]
    (mapv #(* p (cue-timing/finite-or (:position %) 0.0)) (:keyframes (:keyframe-modulator fx)))))

(defn indices-at
  "The indices of fx's poses at own beats bs."
  [fx bs]
  (into (sorted-set)
        (keep-indexed (fn [i b] (when (some #(< (Math/abs (- (double b) (double %))) same-beat) bs) i)))
        (beats fx)))

(defn- placed
  [fx poses picked?]
  (let [km (:keyframe-modulator fx)
        sorted (sort-by (fn [[b]] (double b)) poses)
        p (if (loops? fx) (period fx) (max (period fx) (double (first (last sorted)))))]
    {:effect (assoc fx :keyframe-modulator
                    (assoc km :period p
                           :keyframes (mapv (fn [[b kf]] (assoc kf :position (Math/clamp (/ (double b) p) 0.0 1.0))) sorted)))
     :idxs (into (sorted-set) (keep-indexed (fn [i [_ _ tag]] (when (picked? tag) i))) sorted)}))

(defn- tagged
  [fx]
  (mapv vector (beats fx) (:keyframes (:keyframe-modulator fx)) (range)))

(defn- first-pose
  [fx beat [_ end]]
  (let [own (merge (effects/get-default-params (:effect-id fx)) (:params fx))
        p (max 1.0 (double end))]
    (assoc fx
           :params (kf/without-modulators (:params fx))
           :keyframe-modulator (assoc kf/default-config
                                      :enabled? true :loop-mode :once :period p
                                      :keyframes [{:position (/ (double beat) p) :params (kf/plain-params own) :interpolation :linear}]))))

(defn- bounds
  [fx [lo hi]]
  (let [lo (double lo)]
    [lo (if (loops? fx) (max lo (min (double hi) (period fx))) (double hi))]))

(defn- held
  ^double [b [lo hi]]
  (Math/clamp (double b) (double lo) (double hi)))

(defn- in-loop
  [fx b]
  (let [b (double b)]
    (if (and (posed? fx) (loops? fx) (> b (period fx))) (u/mod-double b (period fx)) b)))

(defn- added
  [fx {:keys [beat]} window]
  (if-not (posed? fx)
    {:effect (first-pose fx (held beat window) window) :idxs #{0}}
    (let [b (held (in-loop fx beat) (bounds fx window))
          there (indices-at fx [b])]
      (if (seq there)
        {:effect fx :idxs there}
        (let [specs (:parameters (effects/get-effect (:effect-id fx)))
              {:keys [params interpolation]} (let [{:keys [keyframes idx]} (kf/added (:keyframe-modulator fx) specs (min 1.0 (/ b (period fx))) nil)]
                                               (nth keyframes idx))]
          (placed fx (conj (tagged fx) [b {:params params :interpolation interpolation} :new]) #{:new}))))))

(defn- moved-value
  [kf dv k spec]
  (let [v (get-in kf [:params k])]
    (if (and spec (cue-timing/finite v) (not (zero? (double dv))))
      (assoc-in kf [:params k] (curves/scaled (Math/clamp (+ (curves/unscaled v spec) (double dv)) 0.0 1.0) spec))
      kf)))

(defn- moved
  [fx {:keys [idxs by param-key]} window]
  (let [[db dv] by
        now (beats fx)
        moving (map #(nth now %) idxs)
        [lo hi] (bounds fx window)
        down (- (double lo) (double (apply min moving)))
        up (- (double hi) (double (apply max moving)))
        db (if (<= down up) (Math/clamp (double db) down up) 0.0)
        spec (when param-key (get (effects/automatable-specs (:effect-id fx)) param-key))]
    (placed fx
            (mapv (fn [[b kf i]] (if (contains? idxs i) [(+ (double b) db) (moved-value kf dv param-key spec) i] [b kf i])) (tagged fx))
            idxs)))

(defn- deleted
  [fx {:keys [idxs]}]
  (let [left (into [] (remove (fn [[_ _ i]] (contains? idxs i))) (tagged fx))]
    (if (seq left)
      (placed fx left (constantly false))
      {:effect (-> fx
                   (update :params merge (:params (first (:keyframes (:keyframe-modulator fx)))))
                   (dissoc :keyframe-modulator))
       :idxs #{}})))

(defn- shaped
  [fx {:keys [idxs shape]}]
  {:effect (if (contains? interpolation/interpolation-fns shape)
             (update-in fx [:keyframe-modulator :keyframes]
                        (partial u/mapv-indexed (fn [i kf] (if (contains? idxs i) (assoc kf :interpolation shape) kf))))
             fx)
   :idxs idxs})

(defn- looped
  [fx {:keys [every]}]
  (let [end (double (apply max (beats fx)))]
    (cond
      (nil? every) {:effect (assoc-in fx [:keyframe-modulator :loop-mode] :once) :idxs #{}}
      (or (not (cue-timing/positive every)) (< (double every) (- end same-beat))) {:effect fx :idxs #{}}
      :else (let [now (tagged fx)]
              (placed (update fx :keyframe-modulator assoc :loop-mode :loop :period (double every)) now (constantly false))))))

(defn- pasted
  [fx {:keys [beat poses]} window]
  (let [base (if (posed? fx) fx (first-pose fx (held beat window) window))
        at (double (in-loop base beat))
        [_ hi] (bounds base window)
        known (map :key (:parameters (effects/get-effect (:effect-id fx))))
        values (:params (first (:keyframes (:keyframe-modulator base))))
        new (into []
                  (comp (map (fn [{:keys [beat params interpolation]}]
                               [(+ at (double beat)) {:params (merge values (select-keys params known)) :interpolation interpolation} :new]))
                        (filter (fn [[b]] (<= (double b) (+ (double hi) same-beat)))))
                  poses)
        taken (when (posed? fx) (indices-at fx (map first new)))]
    (if (seq new)
      (placed base (into new (when (posed? fx) (remove (fn [[_ _ i]] (contains? taken i)) (tagged fx)))) #{:new})
      {:effect fx :idxs #{}})))

(defn edited
  "{:effect :idxs}: fx after an edit of its poses inside window [lo hi] own beats, and those it
   leaves picked: :add at :beat, :move :idxs :by [beats value], :delete, :shape, :loop :every
   beats (nil once), :paste :poses at :beat. fx itself when it can't apply."
  [fx {:keys [edit idxs] :as o} window]
  (let [n (count (:keyframes (:keyframe-modulator fx)))
        o (assoc o :idxs (into (sorted-set) (filter #(and (int? %) (< -1 (long %) n))) idxs))
        picked? (and (posed? fx) (seq (:idxs o)))
        beat? (cue-timing/finite (:beat o))]
    (or (case edit
          :add (when beat? (added fx o window))
          :move (when (and picked? (every? cue-timing/finite (:by o))) (moved fx o window))
          :delete (when picked? (deleted fx o))
          :shape (when picked? (shaped fx o))
          :loop (when (posed? fx) (looped fx o))
          :paste (when beat? (pasted fx o window))
          nil)
        {:effect fx :idxs #{}})))

(defn drawn-beats
  "The own beats from lo to hi where fx's poses play again in its later loops; none once."
  [fx lo hi]
  (let [p (period fx)
        bs (beats fx)]
    (if (and (posed? fx) (loops? fx) (< (/ (- (double hi) (double lo)) p) 256.0))
      (into [] (comp (mapcat (fn [n] (map #(+ (double %) (* p (double n))) bs)))
                     (filter #(<= (double lo) (double %) (double hi))))
            (range (max 1 (long (Math/floor (/ (double lo) p)))) (inc (long (Math/floor (/ (double hi) p))))))
      [])))

(defn segment-at
  "The index of fx's pose whose :interpolation shapes own beat b; nil where an end is held."
  [fx b]
  (when (posed? fx)
    (kf/segment-index (:keyframe-modulator fx) (Math/clamp (/ (double (in-loop fx b)) (period fx)) 0.0 1.0))))

(defn picked
  "The indices of fx's poses its editor has selected: selected, the keyframe its card edits,
   and those at positions, marked with it."
  [fx selected positions]
  (let [keyframes (:keyframes (:keyframe-modulator fx))]
    (if (posed? fx) (kf/marked-indices keyframes positions (kf/selected-index keyframes selected)) (sorted-set))))

(defn copied
  "Poses idxs of fx for the clipboard, [{:beat :params :interpolation}], beats from the first."
  [fx idxs]
  (let [picked (filterv (fn [[_ _ i]] (contains? idxs i)) (tagged fx))
        start (double (or (ffirst picked) 0.0))]
    (mapv (fn [[b kf]] {:beat (- (double b) start) :params (:params kf) :interpolation (:interpolation kf :linear)}) picked)))
