(ns laser-show.timeline.poses
  "A clip effect's poses: its keyframes, each holding every parameter, as the
   timeline's pose lane shows and edits them, in the clip's own beats. A beat is
   a keyframe's :position times the :period; an edit keeps every other pose's
   beat, growing the period when it must. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const same-beat 1.0e-6)

(defn- timed?
  [km]
  (and (seq (:keyframes km))
       (not (kf/spatial-driver? (kf/setting km :driver)))
       (= :beats (kf/setting km :time-unit))
       (contains? #{nil :own} (:restart-on km))))

(defn posed?
  "Does effect fx play poses a pose lane can show: keyframes on, over time in beats, from
   its clip's start?"
  [fx]
  (let [km (:keyframe-modulator fx)]
    (boolean (and (:enabled? km) (timed? km)))))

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

(defn- same-beat?
  [a b]
  (< (Math/abs (- (double a) (double b))) same-beat))

(defn indices-at
  "The indices of fx's poses at own beats bs."
  [fx bs]
  (into (sorted-set)
        (keep-indexed (fn [i b] (when (some #(same-beat? b %) bs) i)))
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

(defn- first-poses
  [fx beats [_ end]]
  (let [own (merge (effects/get-default-params (:effect-id fx)) (:params fx))
        params (kf/plain-params own)
        p (max 1.0 (double end))]
    (assoc fx
           :params (kf/without-modulators (:params fx))
           :keyframe-modulator (assoc kf/default-config
                                      :enabled? true :loop-mode :once :period p
                                      :keyframes (mapv (fn [b] {:position (/ (double b) p) :params params :interpolation :linear}) beats)))))

(defn started
  "fx with its keyframes made and on: a pose at each end of window, own beats [lo hi], holding
   the effect's values now, played once."
  [fx window]
  (first-poses fx window window))

(defn- bounds
  [fx window]
  (if (loops? fx) [0.0 (period fx)] window))

(defn- held
  ^double [b [lo hi]]
  (Math/clamp (double b) (double lo) (double hi)))

(defn- in-loop
  ^double [fx b]
  (let [b (double b)]
    (if (and (loops? fx) (not (<= 0.0 b (period fx)))) (u/mod-double b (period fx)) b)))

(defn- ready
  [fx beat window]
  (let [km (:keyframe-modulator fx)]
    (cond
      (posed? fx) fx
      (:enabled? km) nil
      (timed? km) (-> fx (assoc-in [:keyframe-modulator :enabled?] true) (update :params kf/without-modulators))
      :else (first-poses fx [(held beat window)] window))))

(defn- added
  [fx {:keys [beat]} window]
  (when-let [fx (ready fx beat window)]
    (let [b (held (in-loop fx beat) (bounds fx window))
          there (indices-at fx [b])]
      (if (seq there)
        {:effect fx :idxs there}
        (let [specs (:parameters (effects/get-effect (:effect-id fx)))
              {:keys [keyframes idx]} (kf/added (:keyframe-modulator fx) specs (min 1.0 (/ b (period fx))) nil)]
          (placed fx (conj (tagged fx) [b (nth keyframes idx) :new]) #{:new}))))))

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
            (keep (fn [[b kf i]]
                    (cond
                      (contains? idxs i) [(+ (double b) db) (moved-value kf dv param-key spec) i]
                      (and (not (zero? db)) (some #(same-beat? b (+ (double %) db)) moving)) nil
                      :else [b kf i]))
                  (tagged fx))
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
  (when-let [base (ready fx beat window)]
    (let [[_ hi :as within] (bounds base window)
          at (held (in-loop base (held beat window)) within)
          first-made? (nil? (:keyframes (:keyframe-modulator fx)))
          known (map :key (:parameters (effects/get-effect (:effect-id fx))))
          values (:params (first (:keyframes (:keyframe-modulator base))))
          new (into []
                    (comp (map (fn [{:keys [beat params interpolation]}]
                                 [(+ at (double beat)) {:params (merge values (select-keys params known)) :interpolation interpolation} :new]))
                          (filter (fn [[b]] (<= (double b) (+ (double hi) same-beat)))))
                    poses)
          taken (indices-at base (map first new))]
      (when (seq new)
        (placed base (into new (when-not first-made? (remove (fn [[_ _ i]] (contains? taken i)) (tagged base)))) #{:new})))))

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

(def ^:private ^:const most-loops 256.0)

(defn loops-in
  "The numbers of the loops of fx's poses that own beats [lo hi] reach, [0] when they play once
   or repeat too often to draw."
  [fx [lo hi]]
  (let [p (period fx)
        lo (double lo)
        hi (double hi)]
    (if (and (loops? fx) (< (/ (- hi lo) p) most-loops))
      (range (long (Math/floor (/ lo p))) (max (inc (long (Math/floor (/ lo p)))) (long (Math/ceil (/ hi p)))))
      [0])))

(defn loop-spans
  "Where in own beats [lo hi] fx's poses play, a loop at a time: [[start length] …]. Loops
   shorter than least beats come as one for several, least long or more."
  [fx [lo hi] least]
  (let [p (period fx)
        lo (double lo)
        length (* p (Math/ceil (max 1.0 (/ (double least) p))))]
    (if (loops? fx)
      (into [] (take-while (fn [[start]] (< (double start) (double hi))))
            (map #(vector (* length (+ (Math/floor (/ lo length)) (double %))) length) (range)))
      [[0.0 p]])))

(defn marks
  "Where fx's poses are in window, own beats [lo hi], in every loop, in order:
   [{:pose index :beat own :again? is it a repeat of one before}]."
  [fx [lo hi :as window]]
  (let [p (period fx)
        in? (fn [b] (<= (- (double lo) same-beat) (double b) (+ (double hi) same-beat)))
        now (beats fx)]
    (first
     (reduce (fn [[out seen] {:keys [pose] :as mark}]
               [(conj out (assoc mark :again? (contains? seen pose))) (conj seen pose)])
             [[] #{}]
             (sort-by :beat
                      (for [n (loops-in fx window)
                            [i b] (map-indexed vector now)
                            :let [own (+ (double b) (* p (double n)))]
                            :when (in? own)]
                        {:pose i :beat own}))))))

(defn segment-at
  "The index of fx's pose whose :interpolation shapes own beat b; nil where an end is held."
  [fx b]
  (when (posed? fx)
    (kf/segment-index (:keyframe-modulator fx) (Math/clamp (/ (in-loop fx b) (period fx)) 0.0 1.0))))

(defn colours?
  "Do fx's poses set a colour (keyframes/colour?), so its lane draws that?"
  [fx]
  (kf/colour? (effects/automatable-specs (:effect-id fx))))

(defn addable
  "What could move fx and doesn't yet: {:poses? :curves [spec …] :waves [spec …]}. Waves only
   for numbers no curve plays over, and none beside keyframes, which switch them off."
  [fx]
  (let [effect-def (effects/get-effect (:effect-id fx))
        ordered (fn [specs] (into [] (keep #(get specs (:key %))) (:parameters effect-def)))
        curve? (fn [{k :key}] (seq (get-in fx [:automation k])))]
    {:poses? (and (effects/posable? effect-def) (not (:enabled? (:keyframe-modulator fx))))
     :curves (into [] (remove curve?) (ordered (effects/automatable-specs (:effect-id fx))))
     :waves (if (:enabled? (:keyframe-modulator fx))
              []
              (into [] (remove #(or (curve? %) (false? (:modulatable? %)) (reg/active-modulator? (get-in fx [:params (:key %)]))))
                    (ordered (effects/number-specs (:effect-id fx)))))}))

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
