(ns laser-show.subs.routing
  "The UI's reads of routing: target groups and zone groups, the badges
   and reach of a target, a cue's steps and their window and the STEP pad,
   a cue's Reroute."
  (:require [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.reroute :as reroute]
            [laser-show.state.grid :as grid]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.timeline.playback :as playback]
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

(defn one-at-a-time?
  "Does grid column col play one cue at a time (playback/one-at-a-time?)?"
  [context col]
  (fx/sub-val context playback/one-at-a-time? col))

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

(defn- key-column [context k]
  (first (fx/sub-ctx context subs/key-slot k)))

(defn- key-column-target [context k]
  (when-let [col (key-column context k)]
    (fx/sub-ctx context column-target col)))

(defn cell-target-badge
  "The badge of the cue at [col row] (routing.targets/cell-badge), or nil."
  [context col row]
  (when-let [cue (some->> (fx/sub-ctx context subs/cue-key-at col row) grid/path (fx/sub-val context get-in))]
    (targets/cell-badge (fx/sub-ctx context names-ctx) cue
                        (fx/sub-ctx context column-target col)
                        (fx/sub-ctx context default-target)
                        col)))

(defn cell-target-tooltip
  "The badge's line in its cell's tooltip, or nil."
  [context col row]
  (when-let [badge (fx/sub-ctx context cell-target-badge col row)]
    (targets/cell-badge-tooltip (fx/sub-ctx context names-ctx) badge)))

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
  "Who draws to ref: {:cues (the grid's cues with ref among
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
                       (key-column context k)))

(defn cue-reroute
  "The first Reroute among the :reroutes of the cue playing under
   playback key k (a cue's [:cue id] or a show's [:show id]), and
   where: {:effect-path [i] :effect fx}, or nil."
  [context k]
  (let [items (fx/sub-val context get-in (conj (shows/cue-path k) :reroutes))]
    (when-let [i (reroute/stage-index items)]
      {:effect-path [i] :effect (nth items i)})))

(defn- steps-world
  [context]
  {:projectors (fx/sub-val context :projectors)
   :rig (fx/sub-val context :rig)
   :zone-groups (fx/sub-val context :zone-groups)
   :config {:input {:trigger-map (fx/sub-val context get-in [:config :input :trigger-map])}}})

(def ^:private fold-projector-keys
  [:name :host :service-id :enabled? :exclude-from-all? :zone-groups])

(defn- steps-fold-world
  [context]
  {:projectors (update-vals (fx/sub-val context :projectors) #(select-keys % fold-projector-keys))
   :rig (select-keys (fx/sub-val context :rig) [:order :middle])
   :zone-groups (update-vals (fx/sub-val context :zone-groups) #(select-keys % [:name]))})

(defn- fold-names
  [context]
  (targets/names (rig/target-groups (fx/sub-ctx context steps-fold-world))))

(defn- cue-has-steps?
  [context k]
  (some? (targets/cue-steps (fx/sub-val context get-in (grid/path k)))))

(defn- show-has-steps?
  [context id]
  (some? (targets/cue-steps (fx/sub-val context get-in [:chains :shows id]))))

(defn steps-in-use?
  "Does a cue or a library show have steps? Perform's STEP pad shows then.
   Each part is its own sub."
  [context]
  (boolean
   (or (some #(fx/sub-ctx context cue-has-steps? %) (fx/sub-ctx context subs/cue-cells))
       (some #(fx/sub-ctx context show-has-steps? %) (fx/sub-ctx context subs/show-ids)))))

(defn- zone-step-bindings
  [context]
  (->> (fx/sub-val context get-in [:config :input :trigger-map])
       (keep (fn [[k action]] (when (= :zone-step (:type action)) k)))
       (sort-by pr-str)
       vec))

(defn step-pad
  "The STEP pad: {:bindings (the Zone step key's) :learning?}; the count
   it shows is the newest tick's."
  [context]
  {:bindings (fx/sub-ctx context zone-step-bindings)
   :learning? (input-subs/learning? context {:type :zone-step})})

(defn cue-steps
  "The steps of the cue under playback key k (routing.target-steps), or nil."
  [context k]
  (when (some? k)
    (targets/cue-steps (fx/sub-val context get-in (shows/cue-path k)))))

(defn cue-steps-text
  "The steps of the cue under playback key k in one line
   (target-steps/describe), or nil without steps."
  [context k]
  (when-let [ts (fx/sub-ctx context cue-steps k)]
    (target-steps/describe ts (fx/sub-ctx context names-ctx))))

(defn steps-fold
  "How steps over rows fold onto this rig, the steps window's ⓘ line
   (target-steps/fold-text). A group's name changes it; a rate or a key
   learned doesn't."
  [context rows]
  (target-steps/fold-text (fx/sub-ctx context steps-fold-world) {:rows rows} (fx/sub-ctx context fold-names)))

(defn step-grid
  "The steps window for the cue under playback key k, or nil when it has no
   steps: {:cue-key :params :rows :next-row :lit :length :cursor :locked?
   :warnings}."
  [context k]
  (when-let [ts (fx/sub-ctx context cue-steps k)]
    (let [world (fx/sub-ctx context steps-world)
          lasers (rig/e-order (rig/rig-inputs world))
          params (step-grid/normalize ts)
          names (fx/sub-ctx context names-ctx)
          dialog (fx/sub-ctx context subs/dialog-data :step-grid-editor)]
      {:cue-key k
       :params params
       :rows (mapv (fn [ref] {:ref ref :text (targets/ref-name names ref)}) (step-grid/rows params))
       :next-row (step-grid/next-row params lasers)
       :lit (mapv set (:steps params))
       :length (step-grid/length params)
       :cursor (step-grid/fit-cursor params (when (= k (:cue-key dialog)) (:cursor dialog)))
       :locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
       :warnings (target-steps/warnings world params names)})))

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
