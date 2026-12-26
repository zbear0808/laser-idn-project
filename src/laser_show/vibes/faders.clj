(ns laser-show.vibes.faders
  "The two faders, 1 Intensity and 2 Morph: a Fader modulator ({:type :macro
   :slot}) follows the control learned for its slot, looked up each tick
   (tick-inputs) and never kept, so a slot never outlives its binding. Also
   the cells that wire them in one click (the Master, the Morphs), and
   whether a vibe wires a fader."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.state.grid :as grid]
            [laser-show.vibes.groups :as groups]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]))

(def slots
  "The two faders: 1 Intensity, 2 Morph."
  [:slider-1 :slider-2])

(def slot-names
  "Each fader's name as Perform's meters write it."
  {:slider-1 "Intensity" :slider-2 "Morph"})

(def ^:private slot-keys (mapv #(vector :macro %) slots))

(defn fader-values
  "{slot value} of the controls learned for each slot in macro-map, read from
   input-values; a slot with nothing learned or no value yet is absent."
  [input-values macro-map]
  (reduce-kv (fn [m k slot]
               (if-let [v (get input-values k)] (assoc m slot v) m))
             {}
             macro-map))

(defn tick-inputs
  "{:faders {slot value} :input-values} of one read of the input store: raw
   with each fader's value at [:macro slot] and no other; made once a tick."
  [raw macro-map]
  (let [levels (fader-values raw macro-map)]
    {:faders levels
     :input-values (reduce-kv (fn [m slot v] (assoc m [:macro slot] v))
                              (apply dissoc raw slot-keys)
                              levels)}))

(defn with-faders
  "input-values as the Fader modulators read them (tick-inputs'
   :input-values): each fader's value (fader-values) at [:macro slot], and
   no other [:macro slot], whatever the store holds."
  [input-values macro-map]
  (:input-values (tick-inputs input-values macro-map)))

(defn- fader
  [slot lo hi default]
  {:type :macro :active? true :slot slot :min lo :max hi :default default})

(defn master-cell
  "The Master, with fresh ids: an effect cell, on, whose Intensity follows
   fader 1, full until the fader first moves."
  []
  {:name "Master" :active? true
   :items [(chains/ensure-item-fields {:effect-id :intensity :enabled? true
                                  :params {:amount (fader :slider-1 0.0 1.0 1.0)}})]})

(def morph-templates
  "What fader 2 can morph, in menu order: {:kind :menu :name :effects}. Each
   is neutral until the fader first moves: Size at 1.0x, Spin at 0°, Colour
   at 0° of hue."
  (let [size (fader :slider-2 0.5 1.5 0.5)]
    [{:kind :size :menu "Size" :name "Morph: Size"
      :effects [{:effect-id :scale :params {:x-scale size :y-scale size :uniform? false}}]}
     {:kind :spin :menu "Spin" :name "Morph: Spin"
      :effects [{:effect-id :rotation :params {:angle (fader :slider-2 0.0 360.0 0.0)}}]}
     {:kind :colour :menu "Colour" :name "Morph: Colour"
      :effects [{:effect-id :hue-shift :params {:degrees (fader :slider-2 -180.0 180.0 0.5)}}]}]))

(def ^:private by-kind (u/map-into :kind morph-templates))

(defn morph-cell
  "An effect cell for the Morph kind, off, with fresh ids, named after the
   vibe (\"Groove · Morph: Size\", just the Morph's name without one). nil
   for no such kind."
  [kind vibe-name]
  (when-let [{:keys [name effects]} (by-kind kind)]
    {:name (if vibe-name (str vibe-name " · " name) name)
     :active? false
     :items (mapv #(chains/ensure-item-fields (assoc % :enabled? true)) effects)}))

(defn- follows?
  [slot v]
  (and (map? v) (= :macro (:type v)) (not= false (:active? v))
       (= slot (get v :slot (first slots)))))

(defn- wires?
  [chain slot]
  (boolean (some #(some (partial follows? slot) (vals (:params %))) (reactions/effects-in chain))))

(defn master-effect?
  "Is effect a Master: an Intensity whose amount follows fader 1?"
  [effect]
  (and (= :intensity (:effect-id effect))
       (follows? :slider-1 (get-in effect [:params :amount]))))

(defn holds-master?
  "Does chain (an effect cell) hold a Master among its enabled effects?"
  [chain]
  (boolean (some master-effect? (reactions/effects-in chain))))

(defn master-at
  "The key of the effect cell holding a Master, an Intensity whose amount
   follows fader 1 (on or off on the effects grid), or nil."
  [state]
  (some #(when (holds-master? (grid/chain state %)) %) (grid/reading-order state :effects)))

(defn master-only?
  "Is chain a Master and nothing more: its one enabled effect an Intensity
   whose amount follows fader 1, as a new project's has it?"
  [chain]
  (let [[effect & more] (reactions/effects-in chain)]
    (boolean (and effect (empty? more) (master-effect? effect)))))

(defn masters-last
  "effects, a flat chain (chains/flatten-chain), its Masters after the rest,
   so no effect undoes fader 1's dim; each part in its own order."
  [effects]
  (if-let [masters (seq (filterv master-effect? effects))]
    (into (filterv (complement master-effect?) effects) masters)
    effects))

(defn add-master
  "state with a Master in the first empty effect cell (reactions/
   first-empty-effect-cell). Unchanged while there is one (master-at), so
   the fader never dims twice, or without a free cell."
  [state]
  (let [cell (reactions/first-empty-effect-cell state)]
    (if (and cell (nil? (master-at state)))
      (first (grid/put state :effects cell (master-cell)))
      state)))

(defn add-morph
  "state with a Morph of kind for the vibe: in the first empty effect cell,
   off, in its FX set; unchanged without the vibe, kind or a free cell, and
   for a group vibe, whose FX are picked."
  [state vibe-id kind]
  (let [vibe (library/saved-vibe state vibe-id)
        cell (reactions/first-empty-effect-cell state)
        made (when (and vibe (not (groups/chosen-group vibe))) (morph-cell kind (:name vibe)))]
    (if (and made cell)
      (let [[state k] (grid/put state :effects cell made)]
        (update-in state [:config :vibes :library vibe-id :fx] (fnil conj []) k))
      state)))

(defn slot-wired?
  "Does moving the fader on slot change what plays in vibe-id (nil: none): a
   Fader on slot, on, in its FX set, flash effects or the cues it plays?"
  [state vibe-id slot]
  (let [vibe (library/vibe state vibe-id)
        effect-chains (get-in state [:chains :effect-chains])]
    (boolean
     (some #(wires? % slot)
           (concat (keep #(grid/chain state %) (concat (:fx vibe) (get-in vibe [:flash :fx])))
                   (filter :active? (vals effect-chains))
                   (keep #(grid/chain state %) (mapcat #(library/slot-cells vibe %) library/cue-slots)))))))
