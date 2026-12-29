(ns laser-show.timeline.automation
  "Automation: a clip, track or folder effect's envelope {param-key points}
   and the show's Master faders', each point [beat v] or [beat v shape], v
   0..1 of the declared range; their normal form, which parameters they
   drive and the editor's point edits. Pure; param-curves reads them at a beat."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.timeline.takes :as takes]
            [laser-show.timeline.tracks :as tracks]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def fader-slots
  "The Master slots a show can automate (C-2), and each one's name."
  {:slider-1 "Intensity" :slider-2 "Morph"})

(def fader-start
  "Where a Master envelope drawn by hand starts, for each of fader-slots:
   Intensity at full, as the fader rests; Morph at its bottom."
  {:slider-1 1.0 :slider-2 0.0})

(def ^:private ^:const same-beat 1.0e-6)

(defn- normal-point
  [p]
  (when (and (sequential? p) (<= 2 (count p) 3) (curves/finite-point? p))
    (let [[b v shape] p
          v (Math/clamp (double v) 0.0 1.0)]
      (cond
        (contains? interpolation/interpolation-fns shape) [(double b) v shape]
        (= :step shape) [(double b) v :step]
        (cue-timing/finite shape) [(double b) v (Math/clamp (double shape) -1.0 1.0)]
        :else [(double b) v]))))

(defn- ascending?
  [pts]
  (or (empty? pts) (apply <= (map #(double (nth % 0)) pts))))

(defn- normal-shape?
  [shape]
  (or (= :step shape)
      (contains? interpolation/interpolation-fns shape)
      (and (instance? Double shape) (<= -1.0 (double shape) 1.0))))

(defn- in-normal-form?
  [pts]
  (and (vector? pts)
       (let [n (count pts)]
         (loop [i 0 before Double/NEGATIVE_INFINITY]
           (if (= i n)
             true
             (let [p (nth pts i)
                   size (if (vector? p) (count p) 0)
                   b (when (<= 2 size 3) (nth p 0))
                   v (when (<= 2 size 3) (nth p 1))]
               (if (and (instance? Double b)
                        (instance? Double v)
                        (Double/isFinite (double b))
                        (<= before (double b))
                        (<= 0.0 (double v) 1.0)
                        (or (= 2 size) (normal-shape? (nth p 2))))
                 (recur (inc i) (double b))
                 false)))))))

(defn- rebuilt-points
  [pts]
  (let [out (into [] (keep normal-point) pts)
        out (if (ascending? out) out (vec (sort-by #(double (nth % 0)) out)))]
    (if (and (vector? pts) (every? vector? pts) (= out pts))
      pts
      out)))

(defn normal-points
  "pts in normal form (normal-envelope's rules for one key), [] when it isn't
   a list of points; pts itself when nothing changes."
  [pts]
  (cond
    (not (sequential? pts)) []
    (in-normal-form? pts) pts
    :else (rebuilt-points pts)))

(defn normal-envelope
  "env (an :automation) in C-4.5's normal form: finite points with a known
   shape, v clamped to 0..1, stably sorted by beat, empty keys gone; nil when
   none is left; env itself, and each key's points, when nothing changes."
  [env]
  (when (map? env)
    (let [out (reduce-kv (fn [acc k pts]
                           (let [pts' (when (keyword? k) (normal-points pts))]
                             (cond
                               (empty? pts') (dissoc acc k)
                               (identical? pts' pts) acc
                               :else (assoc acc k pts'))))
                         env
                         env)]
      (when (seq out) out))))

(defn- mapv-same
  [f xs]
  (if (and (sequential? xs) (seq xs))
    (let [out (mapv f xs)]
      (if (and (vector? xs) (every? true? (map identical? xs out))) xs out))
    xs))

(defn- normal-off
  [off]
  (cond
    (and (set? off) (seq off) (every? keyword? off)) off
    (and (coll? off) (not (map? off))) (not-empty (into #{} (filter keyword?) off))))

(defn- normal-key
  [fx k f]
  (if (contains? fx k)
    (let [v (get fx k)
          v' (f v)]
      (cond
        (nil? v') (dissoc fx k)
        (identical? v v') fx
        :else (assoc fx k v')))
    fx))

(defn- map-fx-tree
  [f fxs]
  (mapv-same (fn [fx]
               (cond
                 (not (map? fx)) fx
                 (chains/group? fx) (let [items (map-fx-tree f (:items fx))]
                                      (if (identical? items (:items fx)) fx (assoc fx :items items)))
                 :else (f fx)))
             fxs))

(defn map-effects
  "node (a show's item, track or folder) with f over each of its effects, in
   effect groups and its children's too; node itself when nothing changes."
  [f node]
  (let [fxs (:effects node)
        fxs' (map-fx-tree f fxs)
        children (:items node)
        children' (mapv-same #(map-effects f %) children)]
    (cond-> node
      (not (identical? fxs fxs')) (assoc :effects fxs')
      (not (identical? children children')) (assoc :items children'))))

(defn effects-in
  "Every effect map-effects reaches in node."
  [node]
  (letfn [(flat [fxs] (mapcat #(cond (not (map? %)) [] (chains/group? %) (flat (:items %)) :else [%]) fxs))]
    (concat (flat (:effects node)) (mapcat effects-in (:items node)))))

(defn- normal-effect
  [fx]
  (-> fx
      (normal-key :automation normal-envelope)
      (normal-key :modulation normal-envelope)
      (normal-key :automation-off normal-off)))

(defn normal-item
  "item, its effects' and children's envelopes and :automation-off sets in
   normal form; item itself when nothing changes."
  [item]
  (map-effects normal-effect item))

(defn normal-master
  "master ({:automation {slot [[beat v] …]}}) in normal form, or nil when empty;
   master itself when unchanged."
  [master]
  (when (map? master)
    (let [auto (:automation master)
          auto' (when (map? auto)
                  (not-empty
                   (reduce-kv (fn [acc slot pts]
                                (if (contains? fader-slots slot)
                                  (let [p' (normal-points pts)]
                                    (cond
                                      (empty? p') (dissoc acc slot)
                                      (identical? p' pts) acc
                                      :else (assoc acc slot p')))
                                  (dissoc acc slot)))
                              auto
                              auto)))]
      (when auto'
        (if (and (= 1 (count master)) (identical? auto' auto))
          master
          {:automation auto'})))))

(defn plain-value
  "stored, a parameter as an effect or keyframe holds it, as spec's plain value: a modulator's
   static one, an on/off or a choice as it is, spec's :default for none or a bad number."
  [stored spec]
  (let [v (if (reg/modulated? stored) (reg/get-static-value stored (:default spec)) stored)]
    (if (if (:step? spec) (some? v) (cue-timing/finite v)) v (:default spec))))

(defn static-value
  "Parameter k of effect fx's value without automation, in its own units: its first
   keyframe's while on, else its :params (plain-value)."
  [fx k spec]
  (let [km (:keyframe-modulator fx)
        params (if (:enabled? km) (get-in km [:keyframes 0 :params]) (:params fx))]
    (plain-value (get params k) spec)))

(defn envelope-window
  "[from to], the own beats a clip shows of its envelope: from its offset
   (at least 0, where its content starts) to offset + duration."
  [clip]
  (let [o (takes/clip-offset clip)]
    [(max 0.0 o) (+ o (double (:timeline/duration clip)))]))

(defn envelope-of
  "{:clip :effect :spec} of the envelope for key k of effect effect-id of
   show item clip-id, in its effect groups and a group clip's children too,
   which all play on :clip's own beats; nil when any is missing."
  [cue clip-id effect-id k]
  (let [clip (u/seek #(= clip-id (:id %)) (:items cue))
        fx (u/seek #(= effect-id (:id %)) (effects-in clip))
        spec (get (effects/automatable-specs (:effect-id fx)) k)]
    (when spec
      {:clip clip :effect fx :spec spec})))

(defn envelope-lane
  "The id of the automation lane of clip clip-id's envelope for key k of
   its effect effect-id: the editor's envelope row's id, and a time
   selection's :lanes entry for it."
  [clip-id effect-id k]
  [:envelope clip-id effect-id k])

(defn track-envelope-lane
  "The id of a track/folder effect's inline automation lane (show beats)."
  [track-id effect-id k]
  [:track-envelope track-id effect-id k])

(defn master-envelope-lane
  "The id of a Master fader slot's automation lane (show beats)."
  [slot]
  [:master-envelope slot])

(defn- track-envelope-lane-key
  [lane]
  (when (and (vector? lane) (= 4 (count lane)) (= :track-envelope (first lane)))
    (subvec lane 1)))

(defn- master-envelope-lane-key
  [lane]
  (when (and (vector? lane) (= 2 (count lane)) (= :master-envelope (first lane)))
    (second lane)))

(defn master-envelope-of
  "{:slot :points :spec} for a Master fader slot (:slider-1 / :slider-2), or nil."
  [cue slot]
  (when (contains? fader-slots slot)
    {:slot slot
     :points (get-in cue [:master :automation slot] [])
     :spec {:key slot :label (fader-slots slot) :type :float :min 0.0 :max 1.0 :default (fader-start slot)}}))

(defn track-envelope-of
  "{:track :effect :spec} for parameter k of effect effect-id on track
   track-id (in folders and effect groups too); nil when missing."
  [cue track-id effect-id k]
  (when-let [track (tracks/find-track (:tracks cue []) track-id)]
    (when-let [fx (tracks/find-effect-in (:effects track) effect-id)]
      (when-let [spec (get (effects/automatable-specs (:effect-id fx)) k)]
        {:track track :effect fx :spec spec}))))

(defn- envelope-lane-key
  [lane]
  (when (and (vector? lane) (= 4 (count lane)) (= :envelope (first lane)))
    (subvec lane 1)))

(defn lane-target
  "{:op :origin :points :lit} of what an edit of automation lane lane in show
   cue edits: its op, the show beat of own beat 0, its points and the show
   beats it spans; nil when the lane or its effect is gone."
  [cue lane]
  (cond
    (envelope-lane-key lane)
    (let [[c e k] (envelope-lane-key lane)]
      (when-let [{:keys [clip effect]} (envelope-of cue c e k)]
        {:op {:op :set-envelope :clip-id c :effect-instance-id e :param-key k}
         :origin (takes/origin clip) :points (get-in effect [:automation k] [])
         :lit [(takes/start-of clip) (takes/end-of clip)]}))

    (track-envelope-lane-key lane)
    (let [[tid e k] (track-envelope-lane-key lane)]
      (when-let [{:keys [effect]} (track-envelope-of cue tid e k)]
        {:op {:op :set-track-envelope :track-id tid :effect-instance-id e :param-key k}
         :origin 0.0 :points (get-in effect [:automation k] [])
         :lit [0.0 Double/POSITIVE_INFINITY]}))

    (master-envelope-lane-key lane)
    (let [slot (master-envelope-lane-key lane)]
      (when-let [{:keys [points]} (master-envelope-of cue slot)]
        {:op {:op :set-master-envelope :slot slot}
         :origin 0.0 :points points
         :lit [0.0 Double/POSITIVE_INFINITY]}))

    :else nil))

(defn lane-targets
  "The lane-targets, each with its :span in own beats, for a span edit of lane
   over show beats [start end]; [] for none."
  [cue lane start end]
  (let [own (fn [{:keys [origin] :as t} a b]
              (assoc t :span [(- (double a) (double origin)) (- (double b) (double origin))]))]
    (if-let [t (lane-target cue lane)]
      [(own t start end)]
      [])))

(defn point-index
  "The index in its lane of point {:lane :beat :index}, the one the editor has
   selected (:beat its own beat); nil once no point is there."
  [cue {:keys [lane beat index]}]
  (when (and lane beat index)
    (when-let [p (get (:points (lane-target cue lane)) index)]
      (when (== (double (nth p 0)) (double beat)) index))))

(defn point-at
  "{:lane :beat :index} (point-index's) of lane's point at show beat beat: the one at
   index, else the last there; nil for none."
  [cue lane beat index]
  (when-let [{:keys [points origin]} (lane-target cue lane)]
    (let [here? (fn [i] (< (Math/abs (- (+ (double origin) (double (nth (nth points i) 0))) (double beat))) same-beat))
          i (if (some? index)
              index
              (last (filter here? (range (count points)))))]
      (when (and i (< -1 (long i) (count points)))
        {:lane lane :beat (nth (nth points i) 0) :index i}))))

(defn curve-name
  "An envelope's name: the effect's name and the parameter's label,
   \"Set Hue · Hue\"."
  [effect-name param-label]
  (str effect-name " · " param-label))

(defn value-text
  "v, 0 to 1 of the parameter spec's range, as the parameter's own value
   reads in an automation readout: \"1.25\", a whole number for an :int
   one."
  [v spec]
  (let [x (curves/scaled v spec)]
    (if (integer? x) (str x) (format "%.2f" (double x)))))

(defn lane-label
  "A track's or folder's automation lane's header: its kind (:track or :folder), then
   curve-name, \"Track · Scale · X Scale\"."
  [kind effect-name param-label]
  (str (case kind :track "Track" :folder "Folder") " · " (curve-name effect-name param-label)))

(defn- point-in
  [[b v] [lo hi]]
  [(Math/clamp (double b) (double lo) (double hi)) (Math/clamp (double v) 0.0 1.0)])

(defn- beat-of
  ^double [p]
  (double (nth p 0)))

(defn- with-point
  [pts p window]
  (let [pts (vec pts)
        [b :as q] (point-in p window)
        i (curves/index-after pts (double b))
        q (if (and (pos? i) (= :step (nth (nth pts (dec i)) 2 nil))) (conj q :step) q)]
    (into (conj (subvec pts 0 i) q) (subvec pts i))))

(defn own-beat
  "beat, or the beat of the point of pts within a millionth of it: a show beat less its
   clip's origin isn't quite the point's own."
  ^double [pts ^double beat]
  (let [i (curves/index-after pts (+ beat same-beat))
        b (when (pos? i) (beat-of (nth pts (dec i))))]
    (if (and b (<= (- beat same-beat) (double b))) (double b) beat)))

(defn- with-point-set
  [pts p window]
  (let [pts (vec pts)
        [b v :as q] (update (point-in p window) 0 #(own-beat pts %))
        i (curves/index-after pts (double b))
        n (count pts)
        before (when (pos? i) (nth pts (dec i)))
        shape (when (< i n) (nth before 2 nil))]
    (cond
      (nil? before) (into [q] pts)
      (== (beat-of before) (double b)) (if (== (double (nth before 1)) (double v)) pts (assoc pts (dec i) (assoc before 1 v)))
      :else (into (conj (subvec pts 0 i) (cond-> q shape (conj shape))) (subvec pts i)))))

(defn- crossed?
  [p [lo hi] db [w0 w1]]
  (let [r (beat-of p)
        lo (double lo)
        hi (double hi)
        db (double db)
        a (+ lo db)
        b (+ hi db)]
    (and (<= (double w0) r (double w1))
         (or (< a r b)
             (if (pos? db) (< hi r b) (< a r lo))))))

(defn- rebuilt
  [pts before moved after span db window]
  (let [kept (remove #(crossed? % span db window))
        out (vec (sort-by beat-of (concat (sequence kept before) moved (sequence kept after))))]
    (if (= out pts) pts out)))

(defn- move-point
  [pts i p window]
  (let [pts (vec pts)
        i (long i)
        old (nth pts i)
        b0 (beat-of old)]
    (rebuilt pts (subvec pts 0 i) [(into (point-in p window) (subvec (vec old) 2))] (subvec pts (inc i))
             [b0 b0] (- (double (nth p 0)) b0) window)))

(defn- without-point
  [pts i]
  (let [pts (vec pts)]
    (into (subvec pts 0 i) (subvec pts (inc (long i))))))

(defn- two-numbers?
  [p]
  (and (vector? p) (= 2 (count p)) (curves/finite-point? p)))

(defn- finite-span
  [span [w0 w1]]
  (when (two-numbers? span)
    (let [[lo hi] span]
      [(max (double lo) (double w0)) (min (double hi) (double w1))])))

(defn- at-beat?
  [pts ^double beat]
  (boolean (u/seek #(== beat (beat-of %)) pts)))

(defn- span-moved
  [pts {:keys [span by edges?]} window]
  (let [pts (vec pts)
        [lo hi :as span] (finite-span span window)
        [db dv] (when (two-numbers? by) by)]
    (if (or (nil? span) (nil? db) (> (double lo) (double hi)) (and edges? (= lo hi)) (and (zero? (double db)) (zero? (double dv))))
      pts
      (let [lo (double lo)
            hi (double hi)
            inside? (if edges? #(< lo (beat-of %) hi) #(<= lo (beat-of %) hi))
            block (filterv inside? pts)
            outside (remove inside? pts)
            before (filterv #(<= (beat-of %) lo) outside)
            after (filterv #(> (beat-of %) lo) outside)
            shift (fn [p] (into (point-in [(+ (beat-of p) (double db)) (+ (double (nth p 1)) (double dv))] window) (subvec (vec p) 2)))]
        (cond
          (and (not edges?) (empty? block)) pts
          (and edges? (empty? pts)) pts
          edges? (let [v-lo (curves/value-at pts lo)
                       v-hi (curves/value-before pts hi)
                       cut (conj (into [] (take-while #(< (beat-of %) hi)) (curves/onward pts lo)) [hi v-hi])]
                   (rebuilt pts
                            (cond-> before (not (at-beat? pts lo)) (conj [lo v-lo]))
                            (mapv shift cut)
                            (if (at-beat? pts hi) after (curves/onward pts hi))
                            span db window))
          :else (rebuilt pts before (mapv shift block) after span db window))))))

(defn- jumps-at?
  [pts ^double beat]
  (let [i (long (or (u/index-where #(== beat (beat-of %)) pts) -1))
        before (when (pos? i) (nth pts (dec i)))
        arrives (if (= :step (nth before 2 nil)) (nth before 1) (curves/value-before pts beat))]
    (and (nat-int? i) (not (== (double arrives) (curves/value-at pts beat))))))

(defn- replaced
  [pts {:keys [span points hold-end?]} window]
  (let [pts (vec pts)
        [lo hi] (finite-span span window)]
    (if (or (nil? lo) (>= (double lo) (double hi)) (not (sequential? points)) (not (every? normal-point points)))
      pts
      (let [lo (double lo)
            hi (double hi)
            new (->> (map normal-point points)
                     (filter (fn [[b]] (<= lo (double b) hi)))
                     (sort-by #(nth % 0))
                     vec)]
        (if (empty? pts)
          (if (empty? new) pts new)
          (let [v-lo (curves/value-at pts lo)
                holds? (and hold-end? (seq new) (<= (beat-of (peek pts)) hi) (not (jumps-at? pts hi)))
                left (filterv #(<= (beat-of %) lo) pts)
                right (cond
                        holds? []
                        (at-beat? pts hi) (filterv #(>= (beat-of %) hi) pts)
                        :else (curves/onward pts hi))
                new (if (and (seq new) (= (peek left) (first new))) (subvec new 1) new)
                new (if (and (seq new) (seq right) (= (peek new) (subvec (first right) 0 2))) (pop new) new)
                out (-> left
                        (into (when-not (or (at-beat? pts lo) (= [lo v-lo] (first new))) [[lo v-lo]]))
                        (into new)
                        (into right))]
            (if (= out pts) pts out)))))))

(defn- straight-runs
  [pts]
  (loop [[p & more] pts run [] runs []]
    (cond
      (nil? p) (cond-> runs (seq run) (conj run))
      (nth p 2 nil) (recur more [] (conj runs (conj run p)))
      :else (recur more (conj run p) runs))))

(defn- simplified
  [pts {:keys [span epsilon]} window]
  (let [pts (vec pts)
        [lo hi] (finite-span span window)]
    (if-not (and lo (<= (double lo) (double hi)) (cue-timing/finite epsilon))
      pts
      (let [before (into [] (take-while #(< (beat-of %) (double lo))) pts)
            after (into [] (drop-while #(<= (beat-of %) (double hi))) pts)
            inside (subvec pts (count before) (- (count pts) (count after)))
            out (-> before
                    (into (mapcat #(curves/thin % epsilon)) (straight-runs inside))
                    (into after))]
        (if (= (count out) (count pts)) pts out)))))

(defn- drawn-in
  [points [lo hi]]
  (when (and (sequential? points) (every? two-numbers? points))
    (->> points
         (filter (fn [[b]] (<= (double lo) (double b) (double hi))))
         (map (fn [[b v]] [(double b) (Math/clamp (double v) 0.0 1.0)]))
         (sort-by #(nth % 0))
         seq)))

(defn- drawn-over
  [pts drawn]
  (let [lo (double (nth (first drawn) 0))
        hi (double (nth (last drawn) 0))]
    (-> []
        (into (take-while #(< (double (nth % 0)) lo)) pts)
        (into drawn)
        (into (drop-while #(<= (double (nth % 0)) hi)) pts))))

(defn generate-shape
  "Points [[beat v] …] for an Insert Shape preset over span [lo hi] with
   cycles repetitions: :sine, :triangle, :saw, :inv-saw, :square, :ramp-up,
   :ramp-down, or :adsr."
  [shape [lo hi] cycles]
  (let [lo (double lo)
        hi (double hi)
        len (- hi lo)
        cyc (max 1 (long (or (cue-timing/finite cycles) 1)))]
    (when (pos? len)
      (let [step (/ len (double cyc))]
        (case shape
          :ramp-up [[lo 0.0] [hi 1.0]]
          :ramp-down [[lo 1.0] [hi 0.0]]
          :adsr [[lo 0.0]
                 [(+ lo (* 0.15 len)) 1.0]
                 [(+ lo (* 0.35 len)) 0.65]
                 [(+ lo (* 0.75 len)) 0.65]
                 [hi 0.0]]
          :square (vec (mapcat (fn [i]
                                 (let [a (+ lo (* (double i) step))
                                       m (+ a (* 0.5 step))
                                       b (+ a step)]
                                   [[a 1.0] [m 1.0] [m 0.0] [b 0.0]]))
                               (range cyc)))
          :saw (vec (mapcat (fn [i]
                              (let [a (+ lo (* (double i) step))
                                    b (+ a step)]
                                [[a 0.0] [b 1.0] [b 0.0]]))
                            (range cyc)))
          :inv-saw (vec (mapcat (fn [i]
                                  (let [a (+ lo (* (double i) step))
                                        b (+ a step)]
                                    [[a 1.0] [b 0.0] [b 1.0]]))
                                (range cyc)))
          :triangle (vec (mapcat (fn [i]
                                   (let [a (+ lo (* (double i) step))
                                         m (+ a (* 0.5 step))
                                         b (+ a step)]
                                     [[a 0.0] [m 1.0] [b 0.0]]))
                                 (range cyc)))
          :sine (let [n (* 16 cyc)]
                  (mapv (fn [i]
                          (let [t (/ (double i) (double n))]
                            [(+ lo (* t len))
                             (* 0.5 (+ 1.0 (Math/sin (- (* 2.0 Math/PI t (double cyc)) (/ Math/PI 2.0)))))]))
                        (range (inc n))))
          nil)))))

(defn- curved-segment
  [pts i tension]
  (let [pts (vec pts)
        i (long i)]
    (if (and (< -1 i (dec (count pts))) (cue-timing/finite tension))
      (let [c (Math/clamp (double tension) -1.0 1.0)
            p (nth pts i)
            p' (if (zero? c)
                 (subvec (vec p) 0 2)
                 [(nth p 0) (nth p 1) c])]
        (assoc pts i p'))
      pts)))

(defn- shape-at
  [pts i shape]
  (let [p (nth pts i)
        plain (subvec (vec p) 0 2)]
    (assoc pts i (if (= :linear shape) plain (conj plain shape)))))

(defn- shaped-segments
  [pts {:keys [segment span shape]} window]
  (let [pts (vec pts)
        segments (range (dec (count pts)))
        [lo hi] (when-not segment (finite-span span window))
        ends (fn [i] [(beat-of (nth pts i)) (beat-of (nth pts (inc (long i))))])
        idxs (cond
               segment (filter #{segment} segments)
               lo (or (seq (filter (fn [i] (let [[a b] (ends i)] (and (<= (double lo) (double a)) (<= (double b) (double hi))))) segments))
                      (filter (fn [i] (let [[a b] (ends i)] (and (< (double a) (double hi)) (< (double lo) (double b))))) segments)))
        out (if (contains? interpolation/interpolation-fns shape) (reduce #(shape-at %1 %2 shape) pts idxs) pts)]
    (if (= out pts) pts out)))

(defn- scaled-span
  [pts {:keys [span value-scale time-scale]} window]
  (let [pts (vec pts)
        [lo hi] (finite-span span window)]
    (if (or (nil? lo) (>= (double lo) (double hi)))
      pts
      (let [lo (double lo)
            hi (double hi)
            vs (double (or (cue-timing/finite value-scale) 1.0))
            ts (double (or (cue-timing/finite time-scale) 1.0))
            mid (* 0.5 (+ lo hi))]
        (vec (sort-by beat-of
                      (mapv (fn [p]
                              (let [b (beat-of p)
                                    v (double (nth p 1))]
                                (if (<= lo b hi)
                                  (let [nb (Math/clamp (+ mid (* (- b mid) ts)) (double (first window)) (double (second window)))
                                        nv (Math/clamp (+ 0.5 (* (- v 0.5) vs)) 0.0 1.0)]
                                    (into [nb nv] (subvec (vec p) 2)))
                                  p)))
                            pts)))))))

(defn edit-points
  "pts after an op's :edit inside window [lo hi] own beats (clamped); pts itself for one that can't
   apply or changes nothing. :set writes the last point at a beat, or adds one; :replace keeps the
   old values at its edges, unless :hold-end? and nothing follows its span."
  [pts {:keys [edit index point points segment tension shape span cycles] :as o} window]
  (let [n (count pts)
        at? (and (integer? index) (< -1 (long index) n))
        point? (two-numbers? point)]
    (case edit
      :add (if point? (with-point pts point window) pts)
      :set (if point? (with-point-set pts point window) pts)
      :move (if (and at? point?) (move-point pts index point window) pts)
      :remove (if at? (without-point pts index) pts)
      :draw (if-let [drawn (drawn-in points window)] (drawn-over (vec pts) drawn) pts)
      :replace (replaced pts o window)
      :move-span (span-moved pts o window)
      :simplify (simplified pts o window)
      :curve (curved-segment pts segment tension)
      :shape (shaped-segments pts o window)
      :insert-shape (if-let [sp (finite-span span window)]
                      (if-let [spts (generate-shape shape sp cycles)]
                        (replaced pts {:span sp :points spts} window)
                        pts)
                      pts)
      :scale-span (scaled-span pts o window)
      :clear (if (empty? pts) pts [])
      pts)))

(defn driving
  "Of playing (a show's playing items), the clips effect e is in."
  [playing e]
  (filterv #(some (fn [fx] (= e (:id fx))) (effects-in %)) playing))

(defn track-envelopes
  "{effect-id {key points}} of the envelopes of tracks' and folders' effects
   that play: not on a muted track or in a muted folder, and only of
   parameters that can be automated."
  [tracks]
  (let [muted (tracks/muted-track-ids tracks)]
    (reduce-kv (fn [acc e {:keys [track-id effect effect-id]}]
                 (let [env (when-not (contains? muted track-id)
                             (select-keys (:automation effect) (keys (effects/automatable-specs effect-id))))]
                   (cond-> acc (seq env) (assoc e env))))
               {}
               (tracks/track-effect-owners tracks))))

(defn param-value-at
  "Automation value (0..1) for k of effect e at show beat among playing
   items and tracks: a clip's envelope, else the track's or folder's that
   plays (track-envelopes); nil for none. Ignores :automation-off."
  [playing tracks e k beat]
  (let [beat (double beat)
        clip-value (fn [clip]
                     (when (and (<= (takes/start-of clip) beat) (< beat (takes/end-of clip)))
                       (when-let [pts (some #(when (= e (:id %)) (get-in % [:automation k])) (effects-in clip))]
                         (when (seq pts) (curves/value-at pts (- beat (takes/origin clip)))))))]
    (or (some clip-value playing)
        (when-let [pts (get-in (track-envelopes tracks) [e k])]
          (curves/value-at pts beat)))))

(defn automated-keys
  "#{[effect-id key]} that items and tracks automate inline."
  [items tracks]
  (into #{}
        (mapcat (fn [node]
                  (for [fx (effects-in node)
                        :when (map? (:automation fx))
                        k (keys (:automation fx))]
                    [(:id fx) k])))
        (concat items tracks)))

(defn- update-every-effect
  [cue f]
  (let [items (mapv-same #(map-effects f %) (:items cue))
        tracks (mapv-same #(map-effects f %) (:tracks cue))]
    (cond-> cue
      (not (identical? items (:items cue))) (assoc :items items)
      (not (identical? tracks (:tracks cue))) (assoc :tracks tracks))))

(defn update-effect
  "show cue with f over effect instance e, on its items or tracks; cue itself when
   nothing changes."
  [cue e f]
  (update-every-effect cue #(if (= e (:id %)) (f %) %)))

(defn- off-keys-in
  [nodes]
  (into #{} (mapcat (fn [fx] (map (fn [k] [(:id fx) k]) (:automation-off fx)))) (mapcat effects-in nodes)))

(defn tracks-off-keys
  "#{[effect-id key]} of the overridden parameters (C-4.3) of tracks' and
   folders' effects, in effect groups too."
  [tracks]
  (off-keys-in tracks))

(defn off-keys
  "#{[effect-id key]} of show cue's overridden parameters (C-4.3): the
   :automation-off keys of its items' effects (a group clip's children's
   too) and of its tracks' and folders' effects, in effect groups too."
  [cue]
  (off-keys-in (concat (:items cue) (:tracks cue))))

(defn- with-off
  [fx f]
  (let [off (not-empty (f (:automation-off fx #{})))]
    (cond
      (= off (:automation-off fx)) fx
      off (assoc fx :automation-off off)
      :else (dissoc fx :automation-off))))

(defn override-on-edit
  "cue after a hand edit of ks of effect e (C-4.3): each key cue automates
   for e joins :automation-off, so its :params value plays and its curve is
   kept; cue itself when none needs to."
  [cue e ks]
  (let [automated (automated-keys (:items cue) (:tracks cue))
        ks (into #{} (filter #(contains? automated [e %])) ks)]
    (if (empty? ks)
      cue
      (update-effect cue e #(with-off % (fn [off] (into off ks)))))))

(defn effect-in
  "Effect instance e of item clip, in its groups and children too; nil when gone."
  [clip e]
  (u/seek #(= e (:id %)) (effects-in clip)))

(defn effect-of
  "Effect instance e of show cue, on its items or its tracks; nil when gone."
  [cue e]
  (u/seek #(= e (:id %)) (mapcat effects-in (concat (:items cue) (:tracks cue)))))

(defn- changed-keys
  [was now]
  (filter #(not= (get was %) (get now %)) (distinct (concat (keys was) (keys now)))))

(defn edited-keys
  "The parameters of effect instance e a hand edit changed between show
   cues before and after: in its :params, or in a keyframe's (keyframe i's
   before against keyframe i's after)."
  [before after e]
  (let [was (effect-of before e)
        now (effect-of after e)
        keyframes #(mapv :params (get-in % [:keyframe-modulator :keyframes]))]
    (distinct (concat (changed-keys (:params was) (:params now))
                      (mapcat changed-keys (keyframes was) (keyframes now))))))

(defn override-edited
  "after, a show cue a hand edit of effect instance e made from before,
   with each parameter of e the edit changed (edited-keys) overridden
   (override-on-edit)."
  [before after e]
  (override-on-edit after e (edited-keys before after e)))

(defn re-enabled
  "cue with parameter k of effect instance e no longer overridden: its
   curve plays again (C-4.3)."
  [cue e k]
  (update-effect cue e #(with-off % (fn [off] (disj off k)))))

(defn all-re-enabled
  "cue with no parameter overridden: every curve plays again (C-4.3)."
  [cue]
  (update-every-effect cue #(with-off % (constantly nil))))

(defn- overridden-effect?
  [fx]
  (if (chains/group? fx)
    (some overridden-effect? (:items fx))
    (seq (:automation-off fx))))

(defn- overridden-node?
  [node]
  (or (some overridden-effect? (:effects node))
      (some overridden-node? (:items node))))

(defn without-stale-off
  "cue with every :automation-off key that nothing automates any more
   (no clip or track envelope: automated-keys) dropped, and a set left
   empty gone (C-4.5)."
  [cue]
  (if-not (or (some overridden-node? (:items cue)) (some overridden-node? (:tracks cue)))
    cue
    (let [automated (automated-keys (:items cue) (:tracks cue))]
      (update-every-effect cue #(if (:automation-off %)
                                  (with-off % (fn [off] (into #{} (filter (fn [k] (contains? automated [(:id %) k]))) off)))
                                  %)))))
