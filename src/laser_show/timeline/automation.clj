(ns laser-show.timeline.automation
  "Parameter automation (C-4 of docs/RECORDED_SHOWS.md): the points of a
   clip effect's envelope and of a track or folder effect's :param curve,
   what they are worth at a beat, which parameters an effect lets them
   drive, and the point edits the editor makes.

   A point is [beat v] or [beat v shape]: beat an own beat, v from 0 to 1
   of the parameter's declared range, shape a key of
   animation.interpolation/interpolation-fns for the segment to the next
   point (every segment is read as linear). An envelope is {param-key points} on
   an effect instance's :automation.

   Pure. The model's normal form and ops call it; what a point is worth
   at a beat is animation.param-curves'."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.common.util :as u]
            [laser-show.timeline.takes :as takes]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def fader-slots
  "The slots a fader curve (an :automation item's :slot, C-2) can
   automate, and each one's name."
  {:slider-1 "Intensity" :slider-2 "Morph"})

(def fader-start
  "Where a fader curve drawn by hand starts, for each of fader-slots (C-2):
   Intensity at full, as the fader rests; Morph at its bottom."
  {:slider-1 1.0 :slider-2 0.0})

(defn fader-curve?
  "Is item a fader curve, an :automation item that drives a fader slot
   (fader-slots, C-2): a recorded one, or one drawn on a curve track?"
  [item]
  (and (= :automation (:type item)) (contains? fader-slots (:slot item))))

(defn param-curve?
  "Is item a :param curve, an :automation item that drives an effect's
   parameter (C-4), not a fader's :slot?"
  [item]
  (and (= :automation (:type item)) (map? (:param item))))

(defn- normal-point
  [p]
  (when (and (sequential? p) (<= 2 (count p) 3) (curves/finite-point? p))
    (let [[b v shape] p
          v (Math/clamp (double v) 0.0 1.0)]
      (if (contains? interpolation/interpolation-fns shape)
        [(double b) v shape]
        [(double b) v]))))

(defn- ascending?
  [pts]
  (or (empty? pts) (apply <= (map #(double (nth % 0)) pts))))

(defn- normal-points
  [pts]
  (if-not (sequential? pts)
    []
    (let [out (into [] (keep normal-point) pts)
          out (if (ascending? out) out (vec (sort-by #(double (nth % 0)) out)))]
      (if (and (vector? pts) (every? vector? pts) (= out pts))
        pts
        out))))

(defn normal-envelope
  "env, an effect instance's :automation, in normal form (C-4.5): each
   keyword key's points two finite numbers and an optional known shape,
   the value clamped to 0..1, sorted by beat (stably, so two points at one
   beat stay a jump), what isn't a point gone; a key with none left gone;
   nil when no key is left or env isn't a map. env itself, and each key's
   points themselves, when nothing changes."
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

(defn- map-effects
  [f node]
  (let [fxs (:effects node)
        fxs' (map-fx-tree f fxs)
        children (:items node)
        children' (mapv-same #(map-effects f %) children)]
    (cond-> node
      (not (identical? fxs fxs')) (assoc :effects fxs')
      (not (identical? children children')) (assoc :items children'))))

(defn effects-in
  "The effects of node, a show's item or track, and of its children (a
   group clip's items, a folder's tracks), effect groups flattened, as
   their own lists keep them."
  [node]
  (letfn [(flat [fxs] (mapcat #(cond (not (map? %)) [] (chains/group? %) (flat (:items %)) :else [%]) fxs))]
    (concat (flat (:effects node)) (mapcat effects-in (:items node)))))

(defn- normal-effect
  [fx]
  (-> fx
      (normal-key :automation normal-envelope)
      (normal-key :automation-off normal-off)))

(defn normal-item
  "item, a show's item or track, with every envelope in normal form
   (normal-envelope) and every :automation-off a set of keywords (a
   collection's keywords, else none), on its effects, in effect groups too,
   and its children's (a group clip's items, a folder's tracks); and a
   :param or fader curve's :points, as normal-envelope puts a key's. item
   itself when nothing changes."
  [item]
  (let [item' (map-effects normal-effect item)
        pts (when (or (param-curve? item) (fader-curve? item)) (:points item))
        pts' (when (some? pts) (normal-points pts))]
    (cond-> item'
      (and (some? pts) (not (identical? pts pts'))) (assoc :points pts'))))

(defn static-value
  "The value parameter k of effect instance fx has without automation, in
   its own units: its first keyframe's while its keyframes are on, else its
   :params value, a modulator's static one (modulator-registry/
   get-static-value); spec's :default when that isn't a finite number. A
   new curve starts there, and an envelope row with no points draws it."
  [fx k spec]
  (let [km (:keyframe-modulator fx)
        kf (when (:enabled? km) (get-in km [:keyframes 0 :params k]))
        v (if (some? kf) kf (reg/get-static-value (get-in fx [:params k]) (:default spec)))]
    (or (cue-timing/finite v) (:default spec))))

(defn governing
  "Of items, curves with :timeline/start and :points (the ones without
   points left out), the one that plays at beat by the hold rule (C-4.4):
   the latest start at or before beat, of two with one start the later in
   items; before every start, the earliest (of two, the first). nil for
   none."
  [items beat]
  (let [beat (double beat)]
    (reduce (fn [best it]
              (if-not (seq (:points it))
                best
                (let [s (double (:timeline/start it))
                      sb (when best (double (:timeline/start best)))]
                  (cond
                    (nil? best) it
                    (<= s beat) (if (or (> (double sb) beat) (>= s (double sb))) it best)
                    :else (if (and (> (double sb) beat) (< s (double sb))) it best)))))
            nil
            items)))

(defn envelope-window
  "[from to], the own beats a clip shows of its envelope: from its offset
   (at least 0, where its content starts) to offset + duration."
  [clip]
  (let [o (takes/clip-offset clip)]
    [(max 0.0 o) (+ o (double (:timeline/duration clip)))]))

(defn envelope-of
  "{:clip :effect :spec} of the envelope clip-id's effect effect-id has
   (or can have) for key k: the show's top-level item clip-id, its
   top-level effect effect-id, and the number spec automation drives k by
   (animation.effects/number-specs); nil when any is missing."
  [cue clip-id effect-id k]
  (let [clip (u/seek #(= clip-id (:id %)) (:items cue))
        fx (u/seek #(= effect-id (:id %)) (:effects clip))
        spec (get (effects/number-specs (:effect-id fx)) k)]
    (when spec
      {:clip clip :effect fx :spec spec})))

(defn envelope-lane
  "The id of the automation lane of clip clip-id's envelope for key k of
   its effect effect-id: the editor's envelope row's id, and a time
   selection's :lanes entry for it. A curve track's lane is its track id."
  [clip-id effect-id k]
  [:envelope clip-id effect-id k])

(defn- envelope-lane-key
  [lane]
  (when (and (vector? lane) (= 4 (count lane)) (= :envelope (first lane)))
    (subvec lane 1)))

(defn lane-target
  "What an edit of automation lane lane (envelope-lane's id, or a curve
   track's id) in show cue edits: {:op :origin :points :lit}, op the edit
   op without its :edit (:set-envelope, or :set-automation-points of the
   lane's curve item item-id), origin the show beat its own beat 0 falls
   on, points its points, lit [start end] the show beats of the clip or
   item. nil when the lane, its effect or the item is gone."
  [cue lane item-id]
  (if-let [[c e k] (envelope-lane-key lane)]
    (when-let [{:keys [clip effect]} (envelope-of cue c e k)]
      {:op {:op :set-envelope :clip-id c :effect-instance-id e :param-key k}
       :origin (takes/origin clip) :points (get-in effect [:automation k] [])
       :lit [(takes/start-of clip) (takes/end-of clip)]})
    (when-let [item (u/seek #(and (= item-id (:id %)) (= lane (:track-id %)) (seq (:points %))) (:items cue))]
      {:op {:op :set-automation-points :clip-id item-id}
       :origin (takes/origin item) :points (:points item)
       :lit [(takes/start-of item) (takes/end-of item)]})))

(defn lane-targets
  "The lane-targets a span edit of lane over show beats [start end]
   edits, each with its :span in its own beats: an envelope's; on a curve
   track each curve item the span overlaps, the span cut to the item; with
   none, the curve that governs at start (C-4.4) over the whole span, which
   an edit past its end extends. [] when there is none."
  [cue lane start end]
  (let [start (double start)
        end (double end)
        own (fn [{:keys [origin] :as t} a b] (assoc t :span [(- (double a) (double origin)) (- (double b) (double origin))]))]
    (if (envelope-lane-key lane)
      (if-let [t (lane-target cue lane nil)] [(own t start end)] [])
      (let [items (filterv #(and (= lane (:track-id %)) (nil? (:take-id %)) (seq (:points %))) (:items cue))
            over (filterv #(and (< start (takes/end-of %)) (> end (takes/start-of %))) items)]
        (if (seq over)
          (mapv #(own (lane-target cue lane (:id %)) (max start (takes/start-of %)) (min end (takes/end-of %))) over)
          (if-let [g (governing items start)] [(own (lane-target cue lane (:id g)) start end)] []))))))

(defn curve-name
  "A curve's and its curve track's name: the effect's name and the
   parameter's label, \"Set Hue · Hue\"."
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
  "An automation lane's header: its kind (:clip, :track or :folder), then
   curve-name, \"Clip · Scale · X Scale\"."
  [kind effect-name param-label]
  (str (case kind :clip "Clip" :track "Track" :folder "Folder") " · " (curve-name effect-name param-label)))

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
        i (curves/index-after pts (double b))]
    (into (conj (subvec pts 0 i) q) (subvec pts i))))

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

(defn- value-from-left
  ^double [pts ^double beat]
  (if-let [p (u/seek #(== beat (beat-of %)) pts)]
    (double (nth p 1))
    (curves/value-at pts beat)))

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
                       v-hi (value-from-left pts hi)]
                   (rebuilt pts
                            (cond-> before (not (at-beat? pts lo)) (conj [lo v-lo]))
                            (mapv shift (concat [[lo v-lo]] block [[hi v-hi]]))
                            (cond->> after (not (at-beat? pts hi)) (into [[hi v-hi]]))
                            span db window))
          :else (rebuilt pts before (mapv shift block) after span db window))))))

(defn- replaced
  [pts {:keys [span points]} window]
  (let [pts (vec pts)
        [lo hi] (finite-span span window)]
    (if (or (nil? lo) (>= (double lo) (double hi)) (not (sequential? points)) (not (every? two-numbers? points)))
      pts
      (let [lo (double lo)
            hi (double hi)
            new (->> points
                     (filter (fn [[b]] (<= lo (double b) hi)))
                     (map (fn [[b v]] [(double b) (Math/clamp (double v) 0.0 1.0)]))
                     (sort-by #(nth % 0))
                     vec)]
        (if (empty? pts)
          (if (empty? new) pts new)
          (let [v-lo (curves/value-at pts lo)
                v-hi (curves/value-at pts hi)
                edge (fn [b v p] (when-not (or (at-beat? pts b) (= [b v] p)) [[b v]]))
                left (filterv #(<= (beat-of %) lo) pts)
                right (filterv #(>= (beat-of %) hi) pts)
                new (if (and (seq new) (= (peek left) (first new))) (subvec new 1) new)
                right (if (and (seq new) (= (peek new) (first right))) (subvec right 1) right)
                out (-> left
                        (into (edge lo v-lo (first new)))
                        (into new)
                        (into (edge hi v-hi (peek new)))
                        (into right))]
            (if (= out pts) pts out)))))))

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

(defn edit-points
  "pts after an edit op's :edit (C-4, plan §7.6, §7.12, §7.13) inside
   window, [lo hi] in own beats:
   - :add its :point, after any point at its beat;
   - :move point :index to :point, its shape kept; every point it passes
     on the way goes (its target beat past the window's edge passes what
     is at the edge), one at its target beat stays as a jump;
   - :remove point :index;
   - :draw its :points, a stroke, in place of every point from the
     stroke's first beat to its last (what of the stroke is outside the
     window dropped first);
   - :replace, in :span [lo hi], the points strictly inside it by its
     :points (those in the span; [] deletes), with a point at each edge
     that has none holding the value it had there, unless a new point
     there says the same; a new point at an edge the same as the point
     already there goes in once: nothing outside the span changes;
   - :move-span every point in :span by :by [beats value], the points
     it passes going as a :move's do; with :edges? only those strictly
     inside, after a jump is put at each edge (the value there twice, the
     outer one staying), so the span moves as a block.
   A span is cut to the window; points outside the window (hidden) never
   move or go. Beats are clamped into the window, values into 0..1. pts
   itself for an unknown edit, an index pts hasn't, a point that isn't
   two finite numbers, a stroke with none inside the window, a span or
   :by that isn't two finite numbers, or an edit that changes nothing."
  [pts {:keys [edit index point points] :as o} window]
  (let [n (count pts)
        at? (and (integer? index) (< -1 (long index) n))
        point? (two-numbers? point)]
    (case edit
      :add (if point? (with-point pts point window) pts)
      :move (if (and at? point?) (move-point pts index point window) pts)
      :remove (if at? (without-point pts index) pts)
      :draw (if-let [drawn (drawn-in points window)] (drawn-over (vec pts) drawn) pts)
      :replace (replaced pts o window)
      :move-span (span-moved pts o window)
      pts)))

(defn driving
  "Of playing (a show's playing items), the ones param-value-at reads for
   parameter k of effect instance e: its :param curves, and the clips
   with e on top."
  [playing e k]
  (let [param {:effect e :key k}]
    (filterv #(or (= param (:param %)) (some (fn [fx] (= e (:id fx))) (:effects %))) playing)))

(defn param-value-at
  "What the automation of parameter k of effect instance e plays at show
   beat, 0 to 1 of its declared range, among playing (a show's playing
   items, timeline.model/playing-items): its :param curves' by the hold
   rule (governing, C-4.4), else the envelope of the clip that has e on
   top and covers beat, read at that clip's own beat; nil when neither
   does. It doesn't look at :automation-off."
  [playing e k beat]
  (let [beat (double beat)
        param {:effect e :key k}
        curves (filterv #(and (param-curve? %) (= param (:param %))) playing)]
    (if-let [c (governing curves beat)]
      (curves/value-at (:points c) (- beat (takes/origin c)))
      (some (fn [clip]
              (when (and (<= (takes/start-of clip) beat) (< beat (takes/end-of clip)))
                (when-let [pts (some #(when (= e (:id %)) (get-in % [:automation k])) (:effects clip))]
                  (when (seq pts) (curves/value-at pts (- beat (takes/origin clip)))))))
            playing))))

(defn automated-keys
  "#{[effect-id key]} that items, a show's, automate: the keys of each
   top-level item's effects' envelopes, and each :param curve's."
  [items]
  (into #{}
        (mapcat (fn [item]
                  (if-let [{e :effect k :key} (when (param-curve? item) (:param item))]
                    [[e k]]
                    (for [fx (effects-in item)
                          :when (map? (:automation fx))
                          k (keys (:automation fx))]
                      [(:id fx) k]))))
        items))

(defn- update-every-effect
  [cue f]
  (let [items (mapv-same #(map-effects f %) (:items cue))
        tracks (mapv-same #(map-effects f %) (:tracks cue))]
    (cond-> cue
      (not (identical? items (:items cue))) (assoc :items items)
      (not (identical? tracks (:tracks cue))) (assoc :tracks tracks))))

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
  "cue after a hand edit of parameters ks of effect instance e (C-4.3):
   each of ks that cue automates for e (automated-keys: an envelope on e,
   or a :param curve for it) joins the :automation-off of every effect e
   names, so its :params value plays and its curve is kept. cue itself
   when none is automated or all are off already."
  [cue e ks]
  (let [automated (automated-keys (:items cue))
        ks (into #{} (filter #(contains? automated [e %])) ks)]
    (if (empty? ks)
      cue
      (update-every-effect cue #(if (= e (:id %)) (with-off % (fn [off] (into off ks))) %)))))

(defn- changed-keys
  [was now]
  (filter #(not= (get was %) (get now %)) (distinct (concat (keys was) (keys now)))))

(defn override-edited
  "after, a show cue a hand edit of effect instance e made from before,
   with each parameter of e the edit changed overridden
   (override-on-edit): in its :params, or in a keyframe's (keyframe i's
   before against keyframe i's after)."
  [before after e]
  (let [fx-of (fn [cue] (u/seek #(= e (:id %)) (mapcat effects-in (concat (:items cue) (:tracks cue)))))
        was (fx-of before)
        now (fx-of after)
        keyframes #(mapv :params (get-in % [:keyframe-modulator :keyframes]))
        changed (concat (changed-keys (:params was) (:params now))
                        (mapcat changed-keys (keyframes was) (keyframes now)))]
    (override-on-edit after e changed)))

(defn re-enabled
  "cue with parameter k of effect instance e no longer overridden: its
   curve plays again (C-4.3)."
  [cue e k]
  (update-every-effect cue #(if (= e (:id %)) (with-off % (fn [off] (disj off k))) %)))

(defn all-re-enabled
  "cue with no parameter overridden: every curve plays again (C-4.3)."
  [cue]
  (update-every-effect cue #(with-off % (constantly nil))))

(defn without-stale-off
  "cue with every :automation-off key that nothing automates any more
   (no envelope, no :param curve: automated-keys) dropped, and a set left
   empty gone (C-4.5)."
  [cue]
  (if (empty? (off-keys cue))
    cue
    (let [automated (automated-keys (:items cue))]
      (update-every-effect cue #(if (:automation-off %)
                                  (with-off % (fn [off] (into #{} (filter (fn [k] (contains? automated [(:id %) k]))) off)))
                                  %)))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
