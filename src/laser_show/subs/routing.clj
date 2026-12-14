(ns laser-show.subs.routing
  "The UI's reads of routing: target groups and zone groups, the badges
   and reach of a target, zone patterns, pattern and step pads, and the
   step grid."
  (:require [cljfx.api :as fx]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.timeline.shows :as shows]))

(defn- virtual-projectors-list
  [context]
  (let [items (fx/sub-val context :virtual-projectors)]
    (mapv (fn [[id config]] (assoc config :id id)) items)))

(defn selected-zone-group-id
  "Get the currently selected zone group ID.
   Depends on: zone-group-ui domain"
  [context]
  (:selected-group (fx/sub-val context :zone-group-ui)))

(defn- ref-reach
  [context]
  (let [entries (rig/ref-entries (rig/rig-inputs {:projectors (fx/sub-val context :projectors)
                                                  :rig (fx/sub-val context :rig)
                                                  :zone-groups (fx/sub-val context :zone-groups)}))]
    (update-vals entries #(count (distinct (map first %))))))

(defn target-groups
  "Everything a zone picker offers, in order (routing.rig/target-groups):
   All; Left, Right, Center, Odd, Even; each laser; your groups by name.
   Each {:id :name :color :description :kind}."
  [context]
  (rig/target-groups {:projectors (fx/sub-val context :projectors)
                      :rig (fx/sub-val context :rig)
                      :zone-groups (fx/sub-val context :zone-groups)}))

(defn target-groups-by-id
  "target-groups as {id group}."
  [context]
  (u/map-into :id (fx/sub-ctx context target-groups)))

(defn names-ctx
  "What the Target texts read (routing.targets/names): the target groups."
  [context]
  (targets/names (fx/sub-ctx context target-groups)))

(defn column-target
  "Column col's default target, or nil."
  [context col]
  (fx/sub-val context get-in [:grid :column-targets col]))

(defn default-target
  "The show's default target, or nil (All)."
  [context]
  (fx/sub-val context get-in [:config :default-target]))

(defn effect-ref-inputs
  "The effect cells' chains as their stored references read them
   (routing.refs/chain-ref-usage: the rig report): {cell {:items items}} for
   each cell with items, so switching a cell on or off leaves it equal."
  [context]
  (into {}
        (keep (fn [[cell chain]]
                (when (and (map? chain) (seq (:items chain)))
                  [cell {:items (:items chain)}])))
        (fx/sub-val context get-in [:chains :effect-chains])))

(defn- key-column [k]
  (when-not (shows/play-key? k) (first k)))

(defn- key-column-target [context k]
  (when-let [col (key-column k)]
    (fx/sub-ctx context column-target col)))

(defn cell-target-badge
  "The badge of the cue at [col row] (routing.targets/cell-badge), or nil."
  [context col row]
  (when-let [cue (fx/sub-val context get-in [:chains :cue-chains [col row]])]
    (targets/cell-badge (fx/sub-ctx context names-ctx) cue
                        (fx/sub-ctx context column-target col)
                        (fx/sub-ctx context default-target)
                        col)))

(defn cell-target-tooltip
  "The badge's line in its cell's tooltip, or nil."
  [context col row]
  (when-let [badge (fx/sub-ctx context cell-target-badge col row)]
    (targets/cell-badge-tooltip (fx/sub-ctx context names-ctx) badge)))

(defn- pad-switch
  [context config-key id pending match?]
  {:pending (when match? (if (:bar? pending) :bar :beat))
   :bar? (true? (fx/sub-val context get-in [:config config-key id :bar?]))})

(defn- draw-refs
  [context k]
  (let [cue (fx/sub-val context get-in (shows/cue-path k))]
    (when (map? cue)
      (targets/cue-refs cue (key-column-target context k) (fx/sub-ctx context default-target)))))

(defn- cue-ref-sets
  [context]
  (into [] (keep #(fx/sub-ctx context draw-refs %)) (fx/sub-ctx context subs/cue-cells)))

(defn- show-ref-sets
  [context]
  (into [] (keep #(fx/sub-ctx context draw-refs (shows/play-key %))) (fx/sub-ctx context subs/show-ids)))

(defn ref-usage
  "Who draws to ref (06 §8.7): {:cues (the grid's cues with ref among
   their refs, targets/cue-refs) :shows (the library's shows)}."
  [context ref]
  (let [users (fn [ref-sets] (count (filter #(contains? % ref) ref-sets)))]
    {:cues (users (fx/sub-ctx context cue-ref-sets))
     :shows (users (fx/sub-ctx context show-ref-sets))}))

(defn target-explain
  "How each level of the cue under play key k resolves
   (routing.targets/explain-cue), with the show's default and, for a grid cue,
   its column's."
  [context k]
  (targets/explain-cue (fx/sub-val context get-in (shows/cue-path k))
                       (key-column-target context k)
                       (fx/sub-ctx context default-target)
                       (key-column k)))

(defn cue-stage-effect
  "The first effect-id (:zone-pattern, :reroute) among the :zone-patterns of
   the cue playing under playback key k (a grid cell's [col row] or a
   show's [:show id]), and where: {:effect-path [i] :effect fx}, or nil."
  [context k effect-id]
  (let [items (fx/sub-val context get-in (conj (shows/cue-path k) :zone-patterns))]
    (when-let [i (zone-patterns/stage-index items effect-id)]
      {:effect-path [i] :effect (nth items i)})))

(defn cue-zone-pattern
  "The zone pattern of the cue playing under playback key k: the first
   :zone-pattern of its :zone-patterns (v1 edits one), or nil."
  [context k]
  (:effect (fx/sub-ctx context cue-stage-effect k :zone-pattern)))

(defn zone-pattern-at
  "The effect at effect-path of domain's entity (:cue-zone-patterns, a
   cue's patterns, entity-key a playback key; :effect-chains, a cell's
   items), or nil."
  [context domain entity-key effect-path]
  (when (sequential? effect-path)
    (case domain
      :cue-zone-patterns (fx/sub-val context get-in (into (conj (shows/cue-path entity-key) :zone-patterns) effect-path))
      :effect-chains (fx/sub-val context get-in (into [:chains :effect-chains entity-key :items] effect-path))
      nil)))

(defn pattern-world
  "What a pattern's lane and warnings read of the show
   (routing.zone-patterns): the rig, the groups, the keys learned. Its
   fold line reads less: pattern-fold-world."
  [context]
  {:projectors (fx/sub-val context :projectors)
   :rig (fx/sub-val context :rig)
   :zone-groups (fx/sub-val context :zone-groups)
   :config {:input {:trigger-map (fx/sub-val context get-in [:config :input :trigger-map])}}})

(def ^:private fold-projector-keys
  [:name :host :service-id :enabled? :exclude-from-all? :zone-groups])

(defn- pattern-fold-world
  [context]
  {:projectors (update-vals (fx/sub-val context :projectors) #(select-keys % fold-projector-keys))
   :rig (select-keys (fx/sub-val context :rig) [:order :middle])
   :zone-groups (update-vals (fx/sub-val context :zone-groups) #(select-keys % [:name]))})

(defn- fold-names
  [context]
  (targets/names (rig/target-groups (fx/sub-ctx context pattern-fold-world))))

(defn pattern-fold
  "How a pattern lane (zones, in order) folds onto this rig, the ⓘ line
   (zone-patterns/fold-text). A group's name changes it; a rate or a key
   learned doesn't."
  [context zones]
  (zone-patterns/fold-text (fx/sub-ctx context pattern-fold-world) {:zones zones} (fx/sub-ctx context fold-names)))

(defn- holds-a-zone-pattern? [items]
  (some? (zone-patterns/stage-index items :zone-pattern)))

(defn- cue-has-zone-patterns?
  [context col row]
  (holds-a-zone-pattern? (fx/sub-val context get-in [:chains :cue-chains [col row] :zone-patterns])))

(defn- show-has-zone-patterns?
  [context id]
  (holds-a-zone-pattern? (fx/sub-val context get-in [:chains :shows id :zone-patterns])))

(defn zone-patterns-in-use?
  "Does a zone pattern sit anywhere, on or off: on a cue, a library show or
   an effects cell? The pattern pads show then. Each part is its own sub."
  [context]
  (boolean
   (or (some (fn [[col row]] (fx/sub-ctx context cue-has-zone-patterns? col row))
             (fx/sub-ctx context subs/cue-cells))
       (some #(fx/sub-ctx context show-has-zone-patterns? %) (fx/sub-ctx context subs/show-ids))
       (subs/some-effect-cell? context :zone-pattern?))))

(defn- pattern-pad-bindings
  [context pad]
  (->> (fx/sub-val context get-in [:config :input :trigger-map])
       (keep (fn [[k action]]
               (when (if (= :step pad)
                       (= :zone-step (:type action))
                       (and (= :pattern-pad (:type action)) (= pad (:target action))))
                 k)))
       (sort-by pr-str)
       vec))

(defn pattern-pad
  "One pattern pad: {:id :name :active? :pending (nil, :beat or :bar)
   :bar? :learning? :bindings}."
  [context pad]
  (let [{:keys [style pending]} (fx/sub-val context :pattern-pads)]
    (into {:id pad
           :name (zone-patterns/pad-name pad)
           :active? (= pad (zone-patterns/style-pad style))
           :learning? (input-subs/learning? context {:type :pattern-pad :target pad})
           :bindings (fx/sub-ctx context pattern-pad-bindings pad)}
          (pad-switch context :pattern-pads pad pending
                      (and pending (= pad (zone-patterns/style-pad (:style pending))))))))

(defn step-pad
  "STEP (07 §7.3): {:bindings (the Zone step key's) :learning?}; the count
   it shows is the newest tick's."
  [context]
  {:bindings (fx/sub-ctx context pattern-pad-bindings :step)
   :learning? (input-subs/learning? context {:type :zone-step})})

(defn- every-laser-note
  [names rows]
  (str "Every laser can't be a row, because the number of lasers changes. It became a row for "
       (if (every? #{:auto/left :auto/right} rows) "each half: " "each laser: ")
       (u/and-list (map #(targets/ref-name names %) rows))
       "."))

(defn step-grid
  "The step grid window at target {:domain :entity-key :effect-instance-id}
   (routing.step-grid/locate-pattern), or nil: {:id :params :grid? :rows
   :next-row :lit :length :cursor :keyframes? :locked? :every-laser-note}."
  [context {:keys [domain entity-key effect-instance-id] :as target}]
  (let [items-path (chain-paths/zone-pattern-items-path domain entity-key)
        fx (when items-path
             (:instance (step-grid/locate-pattern (fx/sub-val context get-in items-path) effect-instance-id)))]
    (when fx
      (let [world (fx/sub-ctx context pattern-world)
            lasers (rig/e-order (rig/rig-inputs world))
            params (step-grid/as-grid (:params fx) lasers)
            names (fx/sub-ctx context names-ctx)
            rows (step-grid/rows params)
            len (step-grid/length params)
            dialog (fx/sub-ctx context subs/dialog-data :step-grid-editor)
            cursor (or (when (= target (:target dialog)) (:cursor dialog)) [0 0])]
        {:id (:id fx)
         :params params
         :grid? (step-grid/grid? (:params fx))
         :rows (mapv (fn [ref] {:ref ref :text (targets/ref-name names ref)}) rows)
         :next-row (step-grid/next-row params lasers)
         :lit (mapv set (:steps params))
         :length len
         :cursor (step-grid/fit-cursor params cursor)
         :keyframes? (true? (get-in fx [:keyframe-modulator :enabled?]))
         :locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
         :every-laser-note (when (and (= target (:target dialog)) (seq (:every-laser dialog)))
                             (every-laser-note names (:every-laser dialog)))}))))

(defn zone-groups-tab-list
  "The tab's list: target-groups (All, the automatic groups, each laser,
   yours), each with :count, how many lasers it reaches (ref-reach)."
  [context]
  (let [reach (fx/sub-ctx context ref-reach)]
    (mapv #(assoc % :count (get reach (:id %) 0)) (fx/sub-ctx context target-groups))))

(defn selected-target-group
  "The group the Zone Groups tab shows (target-groups' entry), or nil."
  [context]
  (when-let [id (fx/sub-ctx context selected-zone-group-id)]
    (get (fx/sub-ctx context target-groups-by-id) id)))

(defn group-members
  "The lasers of ref in rig order, for the tab's middle: {:lasers [{:id
   :name :position :mark :enabled? :excluded?}] :vps [{:id :name :member?}]}
   (routing.rig/ref-marks)."
  [context ref]
  (let [projectors (fx/sub-val context :projectors)
        inputs (rig/rig-inputs {:projectors projectors :rig (fx/sub-val context :rig)})
        marks (rig/ref-marks inputs (rig/auto-groups inputs) ref)
        position (zipmap (rig/e-order inputs) (iterate inc 1))]
    {:lasers (mapv (fn [id]
                     {:id id
                      :name (rig/display-name (get projectors id) id)
                      :position (position id)
                      :mark (get marks id)
                      :enabled? (contains? (:enabled inputs) id)
                      :excluded? (contains? (:excluded inputs) id)})
                   (:order inputs))
     :vps (mapv (fn [{:keys [id] vp-name :name :as vp}]
                  {:id id :name (or vp-name (str id)) :member? (boolean (some #{ref} (:zone-groups vp)))})
                (fx/sub-ctx context virtual-projectors-list))}))
