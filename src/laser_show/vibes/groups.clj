(ns laser-show.vibes.groups
  "Cue groups: a cue's group is worked out from what it draws (round or
   angular or lines, white or coloured, still or moving), unless the cue
   says one (:group); an effect cell's kinds from the effects in it; which
   kinds suit which cues; and a group vibe's picks (fill). Pure."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as keyframes]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.modulators]
            [laser-show.animation.presets :as presets]
            [laser-show.state.grid :as grid]))

(def groups
  "The groups, in the order menus show them and vibes are made."
  [:blank :shapes :rings :lines :graphics])

(def group-names
  "Each group's name."
  {:blank "Blank" :shapes "Shapes" :rings "Rings" :lines "Lines" :graphics "Graphics"})

(def ^:private preset-shapes
  {:circle :round
   :square :angular :triangle :angular :star :angular :spiral :angular
   :horizontal-line :line :beam-fan :line :wave :line})

(def ^:private white-from 0.9)

(def ^:private full-from 0.85)

(defn- drawn
  [items outer]
  (mapcat (fn [{:keys [effects] :as item}]
            (when (chains/item-enabled? item)
              (let [effects (into (chains/flatten-chain effects) outer)]
                (if (chains/group? item)
                  (drawn (:items item) effects)
                  [{:preset-id (:preset-id item)
                    :params (merge (presets/get-default-params (:preset-id item)) (:params item))
                    :effects effects}]))))
          items))

(defn- keyframed? [{{:keys [enabled? keyframes]} :keyframe-modulator}]
  (boolean (and enabled? (seq keyframes))))

(defn- changing? [{:keys [params] :as effect}]
  (or (keyframed? effect)
      (boolean (some reg/modulated? (vals params)))))

(defn- varies-by-point? [{:keys [params keyframe-modulator] :as effect}]
  (or (and (keyframed? effect) (keyframes/spatial-driver? (:driver keyframe-modulator)))
      (boolean (some #(and (reg/modulated? %) (reg/per-point? (:type %))) (vals params)))))

(defn- param [{:keys [effect-id params]} k]
  (get (effects/merge-with-defaults effect-id params) k))

(defn- turns-unseen?
  [{:keys [effect-id] :as effect}]
  (case effect-id
    :rotation true
    :scale (and (not (keyframed? effect)) (= (param effect :x-scale) (param effect :y-scale)))
    (and (contains? #{:color :intensity} (:category (effects/get-effect effect-id)))
         (not (varies-by-point? effect)))))

(defn- moves? [{:keys [effect-id] :as effect}]
  (and (contains? #{:translate :rotation :scale :warp :corner-pin} effect-id)
       (changing? effect)))

(defn- white? [{:keys [params effects]}]
  (and (every? #(<= white-from (cue-timing/finite-or (get params %) 0.0)) [:red :green :blue])
       (not-any? #(= :color (:category (effects/get-effect (:effect-id %)))) effects)))

(defn- size
  [preset-id params k]
  (cue-timing/finite-or (get params k) (get (presets/get-default-params preset-id) k)))

(defn- preset-reach
  [{:keys [preset-id params]}]
  (let [size #(size preset-id params %)]
    (case preset-id
      :circle (size :radius)
      :square (* (Math/sqrt 0.5) (size :size))
      :triangle (/ (size :size) (Math/sqrt 3.0))
      :star (size :outer-radius)
      :spiral (size :end-radius)
      :horizontal-line (/ (size :length) 2.0)
      :beam-fan 1.0
      :wave (max 0.5 (size :amplitude))
      0.0)))

(defn- still-scale [effect]
  (if (and (= :scale (:effect-id effect)) (not (changing? effect)))
    (max (Math/abs (cue-timing/finite-or (param effect :x-scale) 1.0))
         (Math/abs (cue-timing/finite-or (param effect :y-scale) 1.0)))
    1.0))

(defn- reach
  [leaves]
  (reduce max 0.0 (map #(reduce * (preset-reach %) (map still-scale (:effects %))) leaves)))

(defn- shape-of [leaves]
  (let [shapes (into #{} (map #(get preset-shapes (:preset-id %) :graphic)) leaves)]
    (cond
      (contains? shapes :graphic) :graphic
      (= 1 (count shapes)) (first shapes)
      :else :mixed)))

(defn- leaf-traits [leaves]
  (let [shape (shape-of leaves)
        effects (mapcat :effects leaves)]
    (cond-> #{shape
              (if (every? white? leaves) :white :coloured)
              (if (some moves? effects) :moving :still)}
      (and (= :round shape) (every? turns-unseen? effects)) (conj :symmetric)
      (< full-from (reach leaves)) (conj :full))))

(defn cue-traits
  "What cue draws, as a set: its shape (:round :angular :line :graphic or
   :mixed), :white or :coloured, :moving or :still, :symmetric (rings a turn
   doesn't show on), and :full (it reaches the picture's edge)."
  [cue]
  (leaf-traits (drawn (:items cue) [])))

(defn- shape-group [traits]
  (cond
    (traits :graphic) :graphics
    (traits :round) :rings
    (traits :line) :lines
    :else :shapes))

(defn- traits-group [traits]
  (if (and (traits :white) (traits :still) (not (traits :graphic)))
    :blank
    (shape-group traits)))

(defn drawn-group
  "The group worked out from what cue draws: Blank when it is white and
   still, which takes any colour and motion, else its shape's."
  [cue]
  (traits-group (cue-traits cue)))

(defn chosen-group
  "The group x (a cue or a vibe) says it is, or nil."
  [x]
  (some #{(:group x)} groups))

(defn cue-group
  "cue's group: the one it says (chosen-group), else drawn-group."
  [cue]
  (or (chosen-group cue) (drawn-group cue)))

(defn- cues-in-order [state]
  (for [k (grid/reading-order state :cues)
        :let [cue (grid/chain state k)]
        :when (seq (:items cue))]
    [k cue]))

(defn group-index
  "{group [cue-key …]} of the grid's cues that hold something, each in
   reading order."
  [state]
  (reduce (fn [index [k cue]] (update index (cue-group cue) (fnil conj []) k))
          {}
          (cues-in-order state)))

(defn- follows-a-hand? [{:keys [params]}]
  (boolean (some #(and (reg/modulated? %) (= :external (:category (reg/get-modulator (:type %))))) (vals params))))

(defn- effect-kinds
  [{:keys [effect-id] :as effect}]
  (when-not (follows-a-hand? effect)
    (let [when-changing #(if (changing? effect) #{%} #{})]
      (case effect-id
        :set-color #{(if (changing? effect) :chase :solid)}
        (:hue-shift :oklab-hue-shift) #{:hue}
        :translate (when-changing :move)
        :rotation (when-changing :turn)
        :scale (when-changing :zoom)
        :intensity (when-changing :intensity)
        nil))))

(defn fx-kinds
  "What effect cell chain does to a cue, as a set: :solid and :chase paint
   it, :hue turns its colours, :move, :turn and :zoom move it, :intensity
   dims it. #{} when any effect in it follows a fader or knob, or is another."
  [chain]
  (let [kinds (map effect-kinds (chains/flatten-chain (:items chain)))]
    (if (every? some? kinds)
      (into #{} cat kinds)
      #{})))

(def ^:private misfits
  {:solid {:coloured :spoils}
   :chase {:coloured :spoils}
   :hue {:white :no-op}
   :turn {:symmetric :no-op :moving :spoils}
   :move {:moving :spoils :full :spoils}})

(defn fit
  "What an effect of kind does to a cue with traits: :spoils (paints over
   its colours, fights its motion or pushes it off the edge), :no-op, or
   :good."
  [kind traits]
  (let [found (into #{} (keep (get misfits kind {})) traits)]
    (or (found :spoils) (found :no-op) :good)))

(defn- placed-cues [state]
  (for [[k cue] (cues-in-order state)
        :let [leaves (drawn (:items cue) [])
              traits (leaf-traits leaves)]]
    {:key k
     :group (or (chosen-group cue) (traits-group traits))
     :shape-group (shape-group traits)
     :traits traits
     :reach (reach leaves)}))

(defn- period-beats
  [{:keys [params keyframe-modulator] :as effect}]
  (let [clocks (if (keyframed? effect)
                 (when (= :time (:driver keyframe-modulator)) [keyframe-modulator])
                 (filter reg/modulated? (vals params)))]
    (->> clocks
         (keep (fn [{:keys [period time-unit]}]
                 (when-let [period (cue-timing/positive period)]
                   (if (= :seconds time-unit) (* period (/ cue-timing/default-bpm 60.0)) period))))
         sort
         first)))

(defn- placed-fx [state]
  (for [k (grid/reading-order state :effects)
        :let [chain (grid/chain state k)
              kinds (fx-kinds chain)]
        :when (seq kinds)]
    {:key k
     :kinds kinds
     :period (when (= #{:intensity} kinds)
               (first (sort (keep period-beats (chains/flatten-chain (:items chain))))))}))

(defn- worst-fit [{:keys [kinds]} {:keys [traits]}]
  (let [fits (into #{} (map #(fit % traits)) kinds)]
    (or (fits :spoils) (fits :no-op) :good)))

(defn- suits?
  [cell hits others]
  (and (not-any? #(= :spoils (worst-fit cell %)) (concat hits others))
       (< (count hits) (* 2 (count (filter #(= :good (worst-fit cell %)) hits))))))

(defn- colours? [{:keys [kinds]}]
  (boolean (some #{:solid :chase :hue} kinds)))

(defn- moves-it? [{:keys [kinds]}]
  (boolean (some #{:move :turn :zoom} kinds)))

(defn- colour-and-motion
  [suiting]
  (let [colour (first (filter colours? suiting))
        motion (when-not (and colour (moves-it? colour))
                 (first (filter #(and (moves-it? %) (not (colours? %))) suiting)))]
    (into [] (keep :key) [colour motion])))

(defn- first-least [k xs]
  (when (seq xs)
    (reduce #(if (< (k %2) (k %1)) %2 %1) xs)))

(defn fill
  "A vibe that names a group with its picks from state's grids, the group now its :from-group: HIT
   its cues, ACCENT Blank's of its shape, FLASH the largest full one of those and the fastest intensity
   cell, FX the first colour and first motion cell that suit them. Any other vibe as it is."
  [state vibe]
  (if-let [group (chosen-group vibe)]
    (let [cues (placed-cues state)
          hits (filterv #(= group (:group %)) cues)
          accents (if (= :blank group)
                    []
                    (filterv #(and (= :blank (:group %)) (= group (:shape-group %))) cues))
          flash (first-least (comp - :reach) (filter #(contains? (:traits %) :full) accents))
          fx (placed-fx state)
          strobe (first-least :period (filter :period fx))]
      (-> vibe
          (dissoc :group)
          (assoc-in [:hit :cells] (mapv :key hits))
          (assoc-in [:accent :cells] (mapv :key accents))
          (assoc :from-group group
                 :flash {:cue (:key flash) :fx (into [] (keep :key) [strobe]) :solo? (some? flash)}
                 :bed nil
                 :fx (colour-and-motion (filter #(suits? % hits accents) fx)))))
    vibe))
