(ns laser-show.vibes.reactions
  "Tap reactions: effect cells whose modulators follow a role's press, made in
   one click from a template into a vibe's FX set or onto the effects grid.
   Also which cells react to which role (listens-to, reactions)."
  (:require [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.modulators]
            [laser-show.common.util :as u]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.targets :as targets]
            [laser-show.state.extractors :as ex]))

(defn- envelope [source lo hi & {:as opts}]
  (merge {:type :envelope :active? true :source source :min lo :max hi
          :attack 0.0 :release 1.0 :curve :exp :hold? false}
         opts))

(defn- step [source lo hi steps & {:as opts}]
  (merge {:type :step :active? true :source source :min lo :max hi :steps steps
          :order :up :wrap? false :glide 0.0 :values []}
         opts))

(defn- scale [x y] {:x-scale x :y-scale y :uniform? false})

(def templates
  "The one-click reactions in menu order: {:kind :menu :name :role :effects},
   :into :flash-fx for flash-only ones; each is identity at rest but Pump."
  (let [punch (envelope :hit 1.0 1.25 :release 0.5)
        swell (envelope :flash 1.0 1.4 :attack 0.5 :release 1.0 :curve :linear :hold? true)
        energy {:type :energy :active? true :source :any :min 1.0 :max 1.4 :rise 0.2 :fall 0.25}]
    [{:kind :punch-size :role :hit :menu "Punch: size" :name "Punch size"
      :effects [{:effect-id :scale :params (scale punch punch)}]}
     {:kind :pump :role :hit :menu "Pump: brightness (35 % between hits)" :name "Pump"
      :effects [{:effect-id :intensity :params {:amount (envelope :hit 0.35 1.0 :release 0.75)}}]}
     {:kind :step-colour :role :hit :menu "Step: colour" :name "Step colour"
      :effects [{:effect-id :hue-shift :params {:degrees (step :hit 0.0 180.0 4)}}]}
     {:kind :step-spin :role :hit :menu "Step: spin" :name "Step spin"
      :effects [{:effect-id :rotation :params {:angle (step :hit 0.0 360.0 8 :wrap? true :glide 0.25)}}]}
     {:kind :flip :role :accent :menu "Flip" :name "Flip"
      :effects [{:effect-id :scale :params (scale (step :accent -1.0 1.0 2 :order :down) 1.0)}]}
     {:kind :scatter :role :accent :menu "Scatter: position" :name "Scatter"
      :effects [{:effect-id :translate :params {:x (step :accent -0.4 0.4 9 :order :scatter) :y 0.0}}]}
     {:kind :swell :role :flash :menu "Swell while held" :name "Swell"
      :effects [{:effect-id :scale :params (scale swell swell)}]}
     {:kind :strobe :role :flash :menu "Strobe while held" :name "Strobe" :into :flash-fx
      :effects [{:effect-id :intensity
                 :params {:amount {:type :square :active? true :min 0.0 :max 1.0 :period 0.125
                                   :time-unit :beats :loop-mode :loop :once-periods 1.0
                                   :duty-cycle 0.5 :phase 0.0 :restart-on :flash}}}]}
     {:kind :fade-in :role :vibe :menu "Fade in" :name "Fade in"
      :effects [{:effect-id :intensity :params {:amount (envelope :vibe 1.0 0.0 :release 1.0 :curve :linear)}}]}
     {:kind :energy-size :role :any :menu "Energy: size" :name "Energy size"
      :effects [{:effect-id :scale :params (scale energy energy)}]}]))

(def ^:private by-kind (u/map-into :kind templates))

(defn template
  "The template of kind, or nil."
  [kind]
  (get by-kind kind))

(defn reaction-cell
  "An effect cell for reaction kind, off, named after the vibe; nil for no
   such kind."
  [kind vibe-name]
  (when-let [{:keys [name effects]} (template kind)]
    {:name (if vibe-name (str vibe-name " · " name) name)
     :active? false
     :items (mapv #(assoc % :enabled? true) effects)}))

(defn first-empty-effect-cell
  "The first empty effect cell from the bottom row up, each row left to
   right: where a new reaction goes; nil when the grid is full."
  [state]
  (let [[cols rows] ex/effects-grid-size
        chains (get-in state [:chains :effect-chains])]
    (first (for [row (range (dec rows) -1 -1)
                 col (range cols)
                 :when (nil? (get chains [col row]))]
             [col row]))))

(defn add-to-vibe
  "state with reaction kind made for the vibe in the first empty effect cell,
   off, last in its FX set (or flash FX); unchanged without the vibe, kind or
   free cell."
  [state vibe-id kind]
  (let [vibe (get-in state [:config :vibes :library vibe-id])
        cell (first-empty-effect-cell state)
        made (when vibe (reaction-cell kind (:name vibe)))]
    (if (and made cell)
      (-> state
          (assoc-in [:chains :effect-chains cell] (update made :items #(mapv chains/ensure-item-fields %)))
          (update-in [:config :vibes :library vibe-id]
                     #(if (= :flash-fx (:into (template kind)))
                        (update-in % [:flash :fx] (fnil conj []) cell)
                        (update % :fx (fnil conj []) cell))))
      state)))

(defn effects-in
  "Every enabled effect in x (a chain, an item, a group, a track, or a
   vector of them), through the enabled ones (also vibes.faders')."
  [x]
  (cond
    (map? x) (when (not= false (:enabled? x))
               (if (:effect-id x)
                 [x]
                 (mapcat effects-in [(:items x) (:effects x) (:tracks x) (:reroutes x)])))
    (sequential? x) (mapcat effects-in x)
    :else nil))

(defn- default-source [mod-type]
  (some #(when (= :source (:key %)) (:default %)) (reg/get-params mod-type)))

(defn- modulator-source
  [v]
  (when (and (map? v) (keyword? (:type v)) (not= false (:active? v)))
    (let [source (if (= :pulse (:category (reg/get-modulator (:type v))))
                   (or (:source v) (default-source (:type v)))
                   (:restart-on v))]
      (when (and source (not= :own source))
        source))))

(defn- effect-sources [{:keys [params keyframe-modulator]}]
  (let [{:keys [enabled? restart-on]} keyframe-modulator]
    (cond-> (into #{}
                  (keep modulator-source)
                  (vals params))
      (and enabled? restart-on (not= :own restart-on)) (conj restart-on))))

(defn listens-to
  "The sources chain follows (#{} for none): any enabled effect's pulse
   sources and :restart-on, and a cue's target steps' Step on and Restart on
   (target-steps/sources)."
  [chain]
  (into (if-let [ts (targets/cue-steps chain)] (target-steps/sources ts) #{})
        (mapcat effect-sources)
        (effects-in chain)))

(def roles-of
  "The roles whose press a source follows: :any is all three, a cue start
   (:cue) is no role's."
  {:hit [:hit] :accent [:accent] :flash [:flash] :vibe [:vibe] :any [:hit :accent :flash]})

(defn- words [k] (str/replace (name k) "-" " "))

(defn- display-name
  [grid chain vibe-name]
  (let [n (:name chain)
        prefix (str vibe-name " · ")]
    (cond
      (and (seq n) vibe-name (str/starts-with? n prefix)) (subs n (count prefix))
      (seq n) n
      (= :cues grid) (or (some-> (first (:items chain)) presets/item-label) (some-> (first (:items chain)) :preset-id words) "")
      :else (or (some-> (first (effects-in chain)) :effect-id words) ""))))

(defn reactions
  "{role [{:grid :cell :name}]} of the cells reacting to each role while
   vibe-id plays (with :own? only its own); {} for no such vibe."
  [state vibe-id & {:keys [own?]}]
  (if-let [vibe (get-in state [:config :vibes :library vibe-id])]
    (let [effect-chains (get-in state [:chains :effect-chains])
          cue-chains (get-in state [:chains :cue-chains])
          on-grid (when-not own?
                    (sort-by (fn [[col row]] [row col]) (keep (fn [[cell c]] (when (:active? c) cell)) effect-chains)))
          cells (distinct (concat (for [cell (concat (:fx vibe) (get-in vibe [:flash :fx]) on-grid)] [:effects cell])
                                  (for [cell (concat (get-in vibe [:hit :cells]) (get-in vibe [:accent :cells])
                                                     [(get-in vibe [:flash :cue]) (:bed vibe)])
                                        :when cell]
                                    [:cues cell])))]
      (reduce (fn [acc [grid cell]]
                (let [chain (get (if (= :effects grid) effect-chains cue-chains) cell)
                      entry {:grid grid :cell cell :name (display-name grid chain (:name vibe))}]
                  (reduce (fn [acc role] (update acc role (fnil conj []) entry))
                          acc
                          (distinct (mapcat roles-of (listens-to chain))))))
              {}
              cells))
    {}))
