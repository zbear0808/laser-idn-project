(ns laser-show.subs.vibes
  "The UI's reads of vibe mode: the strip, pads, header, editor, picker,
   lint, checklist, wizard and faders."
  (:require [cljfx.api :as fx]
            [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.state.grid :as grid]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.groups :as groups]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.reactions :as reactions]
            [laser-show.vibes.rotation :as rotation]))

(defn- vibe-config
  [context]
  (fx/sub-val context get-in [:config :vibes]))

(defn- grid-contents
  [context]
  {:chains {:cue-chains (fx/sub-val context get-in [:chains :cue-chains])
            :effect-chains (update-vals (fx/sub-val context get-in [:chains :effect-chains]) #(select-keys % [:items]))}
   :grid {:cues (fx/sub-val context grid/layout :cues)
          :effects (fx/sub-val context grid/layout :effects)}})

(defn- filled-vibes
  [context]
  (let [vibes (fx/sub-ctx context vibe-config)]
    (if (some groups/chosen-group (vals (:library vibes)))
      (library/filled-vibes vibes (fx/sub-ctx context grid-contents))
      vibes)))

(defn- filled-vibe
  [context id]
  (get-in (fx/sub-ctx context filled-vibes) [:library id]))

(defn vibe-current-id
  "The vibe playing (vibes.library/current-id): the first of :order until a
   press or a select makes one current; nil without vibes."
  [context]
  (fx/sub-val context library/current-id))

(defn- next-vibe-id [state]
  (library/next-id state (library/current-id state)))

(defn- vibe-next-id
  [context]
  (let [next-id (fx/sub-val context next-vibe-id)]
    (when (not= next-id (fx/sub-ctx context vibe-current-id))
      next-id)))

(defn- vibe-dark?
  [context]
  (or (fx/sub-ctx context subs/estop-on?) (fx/sub-ctx context subs/blackout-on?)))

(defn vibe-strip
  "One chip per vibe, in order: [{:id :name :color :current? :next?}]."
  [context]
  (let [{:keys [order library]} (fx/sub-ctx context vibe-config)
        current (fx/sub-ctx context vibe-current-id)
        next-id (fx/sub-ctx context vibe-next-id)]
    (mapv (fn [id]
            (let [{vibe-name :name :keys [color]} (get library id)]
              {:id id :name vibe-name :color color
               :current? (= id current) :next? (= id next-id)}))
          order)))

(defn- learning-target
  [context]
  (let [{:keys [type role slot]} (fx/sub-ctx context input-subs/input-learning-target)]
    (case type
      :vibe {:role role}
      :macro {:slot slot}
      nil)))

(defn- learn-all-attempt
  [state]
  (let [attempt (learn-attempt/active-learn state)]
    (when (= :learn-all (:owner attempt))
      (select-keys attempt [:target-action :wizard]))))

(defn vibe-wizard
  "Learn all, while it waits for a key: {:role :step (from 1) :of
   :refused}; nil otherwise. Its Cancel names the learn attempt."
  [context]
  (when-let [{:keys [target-action wizard]} (fx/sub-val context learn-all-attempt)]
    (let [{:keys [queue done refused]} wizard]
      {:role (:role target-action) :step (inc (count done)) :of (+ (count queue) (count done)) :refused refused})))

(defn vibe-header
  "The Perform header: the vibe's {:name :color}, :rotation, :dark?, :banner (dark-status's
   :line while E-STOP or BLACKOUT is on), :learning ({:role r} for a pad's learn,
   {:slot s} for a fader's, else nil) and :wizard (vibe-wizard)."
  [context]
  (let [{:keys [library]} (fx/sub-ctx context vibe-config)
        {vibe-name :name :keys [color]} (get library (fx/sub-ctx context vibe-current-id))
        dark? (fx/sub-ctx context vibe-dark?)]
    {:name vibe-name :color color
     :rotation (fx/sub-val context get-in [:vibe-runtime :rotation])
     :dark? dark?
     :banner (when dark? (:line (fx/sub-ctx context subs/dark-status)))
     :learning (fx/sub-ctx context learning-target)
     :wizard (fx/sub-ctx context vibe-wizard)}))

(defn vibe-rotation
  "The Perform tab's auto-advance: {:auto? :rotation (:active :armed or
   :locked) :entered-at (ms) :seconds :next (nil with one vibe) :dark?}: it
   waits while E-STOP or BLACKOUT is on."
  [context]
  {:auto? (fx/sub-val context rotation/auto?)
   :rotation (fx/sub-val context get-in [:vibe-runtime :rotation])
   :entered-at (fx/sub-val context get-in [:vibe-runtime :entered-at])
   :seconds (fx/sub-val context rotation/seconds)
   :next (some->> (fx/sub-ctx context vibe-next-id) (get (:library (fx/sub-ctx context vibe-config))) :name)
   :dark? (fx/sub-ctx context vibe-dark?)})

(defn- vibe-role-bindings
  [context role]
  (->> (fx/sub-ctx context input-subs/input-trigger-map)
       (keep (fn [[k action]] (when (library/binds-role? action role) k)))
       (sort-by pr-str)
       vec))

(defn- vibe-held?
  [state role]
  (or (some? (get-in state [:vibe-runtime :held role]))
      (true? (get-in state [:playback :pulses role :held?]))))

(defn- vibe-playing-cell
  [state role]
  (let [{:keys [cell run]} (get-in state [:vibe-runtime :voices role])]
    (when (and run (= run (get-in state [:playback :active-cues cell :run])))
      (grid/slot-of state cell))))

(defn- vibe-learning?
  [context role]
  (input-subs/learning? context {:type :vibe :role role}))

(defn- vibe-problem
  [state role]
  (let [{problem-role :role why :why} (get-in state [:vibe-runtime :problem])]
    (when (= role problem-role) why)))

(defn cue-group
  "The group of the cue at [col row]: {:group :auto (the one worked out)
   :chosen? (the cue says its own)}."
  [context col row]
  (let [cue (fx/sub-ctx context subs/cue-cell-chain col row)]
    {:group (groups/cue-group cue)
     :auto (groups/drawn-group cue)
     :chosen? (some? (groups/chosen-group cue))}))

(defn- vibes? [state]
  (boolean (seq (get-in state [:config :vibes :order]))))

(defn- vibe-locked? [state]
  (= :locked (get-in state [:vibe-runtime :rotation])))

(defn- audience-rig-inputs
  [context]
  {:projectors (fx/sub-val context :projectors)
   :virtual-projectors (fx/sub-val context :virtual-projectors)
   :rig (fx/sub-val context :rig)})

(defn vibe-audience-groups
  "The refs that reach the audience (vibes.library/audience-groups), from
   audience-rig-inputs alone: a default changing leaves them be."
  [context]
  (library/audience-groups (fx/sub-ctx context audience-rig-inputs)))

(defn vibe-audience-routing
  "What the audience rule reads besides the chain it asks about: the
   audience rig inputs, the groups and the column and show defaults. The pads
   add their chains, so they re-run only when these change."
  [context]
  (assoc (fx/sub-ctx context audience-rig-inputs)
         :zone-groups (fx/sub-val context :zone-groups)
         :grid {:column-targets (fx/sub-val context get-in [:grid :column-targets])
                :cues (fx/sub-val context grid/layout :cues)
                :effects (fx/sub-val context grid/layout :effects)}
         :config {:default-target (fx/sub-val context get-in [:config :default-target])}))

(defn- slot-chains
  [context cells]
  (into {} (keep (fn [k] (when-let [id (grid/key-id k)] [id (fx/sub-ctx context subs/cue-chain-of k)]))) cells))

(defn- with-modulators
  [context state]
  (assoc-in state [:backend :registries :modulators] (fx/sub-ctx context subs/modulator-descriptors)))

(defn- vibe-reactions
  [context]
  (let [id (fx/sub-ctx context vibe-current-id)]
    (if-let [vibe (fx/sub-ctx context filled-vibe id)]
      (reactions/reactions (with-modulators context
                             {:config {:vibes {:library {id vibe}}}
                              :grid {:effects (fx/sub-val context grid/layout :effects)}
                              :chains {:effect-chains (fx/sub-val context get-in [:chains :effect-chains])
                                       :cue-chains (slot-chains context (u/mapcatv #(library/slot-cells vibe %) library/cue-slots))}})
                           id)
      {})))

(def ^:private cue-slot
  {:hit :hit :accent :accent :flash :flash-cue})

(defn- vibe-pad-cue-status
  [context role]
  (if-let [slot (cue-slot role)]
    (let [vibe (fx/sub-ctx context filled-vibe (fx/sub-ctx context vibe-current-id))
          cells (library/slot-cells vibe slot)
          state (assoc (fx/sub-ctx context vibe-audience-routing) :chains {:cue-chains (slot-chains context cells)})
          playable (library/playable-cells state vibe cells)
          groups (when (:allow-audience? vibe) (fx/sub-ctx context vibe-audience-groups))]
      {:quiet? (empty? playable)
       :audience? (boolean (and groups (some #(library/audience-cell? state % groups) playable)))})
    {:quiet? false :audience? false}))

(defn- vibe-pad-reactions
  [context role]
  (let [names (mapv :name (get (fx/sub-ctx context vibe-reactions) role))
        {:keys [quiet?]} (fx/sub-ctx context vibe-pad-cue-status role)]
    {:reactions names
     :effects-only? (boolean (and quiet? (seq names)))}))

(defn vibe-pad
  "One of Perform's five pads: {:role :label :bindings :held? :playing
   :learning? :problem :dim? :reactions :effects-only?}, :next and :locked? for
   VIBE, :on? for BLACKOUT. Lit while its role is held; all dim during E-STOP."
  [context role]
  (let [estop? (fx/sub-ctx context subs/estop-on?)]
    (cond-> {:role role
             :label (library/role-names role)
             :bindings (fx/sub-ctx context vibe-role-bindings role)
             :held? (fx/sub-val context vibe-held? role)
             :playing (fx/sub-val context vibe-playing-cell role)
             :learning? (vibe-learning? context role)
             :problem (fx/sub-val context vibe-problem role)
             :dim? (or (not (fx/sub-val context vibes?)) estop?)
             :reactions (:reactions (fx/sub-ctx context vibe-pad-reactions role))
             :effects-only? (:effects-only? (fx/sub-ctx context vibe-pad-reactions role))}
      (= :vibe role) (assoc :next (some->> (fx/sub-ctx context vibe-next-id)
                                           (get (:library (fx/sub-ctx context vibe-config)))
                                           :name)
                            :locked? (fx/sub-val context vibe-locked?))
      (= :blackout role) (assoc :on? (fx/sub-ctx context subs/blackout-on?)))))

(defn vibe-edited-id
  "The vibe the Vibes tab edits (vibes.library/edited-id): the one selected,
   or the first."
  [context]
  (fx/sub-val context library/edited-id))

(defn vibe-edit-target
  "What the Vibes tab edits: {:vibe (vibe-edited-id) :slot (what a click on
   its picker fills, vibes.library/slots)}."
  [context]
  {:vibe (fx/sub-ctx context vibe-edited-id)
   :slot (fx/sub-val context get-in [:ui :vibes :slot])})

(defn vibe-editor
  "The vibe the Vibes tab edits, with :slot; nil without vibes. A group
   vibe has its picks, and its group as :from-group."
  [context]
  (let [{:keys [vibe slot]} (fx/sub-ctx context vibe-edit-target)]
    (when-let [v (fx/sub-ctx context filled-vibe vibe)]
      (assoc v :slot slot))))

(defn vibe-list
  "The Vibes tab's list: vibe-strip's entries, with :selected? for the one
   edited and :auto? for a group vibe."
  [context]
  (let [edited (fx/sub-ctx context vibe-edited-id)
        library (:library (fx/sub-ctx context vibe-config))]
    (mapv #(assoc % :selected? (= edited (:id %)) :auto? (some? (groups/chosen-group (get library (:id %))))) (fx/sub-ctx context vibe-strip))))

(defn vibe-cell-index
  "Who names each cell of the cue grid (grid :cue) or the effects grid
   (:fx), and as what (vibes.library/cell-index). Follows the vibes only, and
   the grids while one is a group vibe."
  [context grid]
  (library/cell-index (fx/sub-ctx context filled-vibes) grid))

(defn- indexed-cell-vibes [context grid col row]
  (let [k (if (= :cue grid) (fx/sub-ctx context subs/cue-key-at col row) (fx/sub-ctx context subs/fx-key-at col row))]
    (get (fx/sub-ctx context vibe-cell-index grid) k [])))

(defn cell-vibes
  "Who names the cell [col row] of grid, and as what: [{:vibe :color :role
   :pos}]. The same vector while the cell's own memberships stay as they
   are, whatever another cell's do."
  [context grid col row]
  (fx/sub-ctx context indexed-cell-vibes grid col row))

(defn- edited-allows-audience? [state]
  (boolean (:allow-audience? (library/saved-vibe state (library/edited-id state)))))

(defn- cell-blocked [context col row]
  (let [groups (when-not (fx/sub-val context edited-allows-audience?)
                 (fx/sub-ctx context vibe-audience-groups))]
    (#{:crowd} (library/unplayable (fx/sub-ctx context vibe-audience-routing) (fx/sub-ctx context subs/cue-key-at col row)
                                   (fx/sub-ctx context subs/cue-cell-chain col row) groups))))

(defn vibe-cell-blocked
  "Why the vibe edited never plays the cue at [col row]: :crowd (it can
   reach the audience, which the vibe doesn't allow); nil when it plays it,
   or the cell is empty."
  [context col row]
  (fx/sub-ctx context cell-blocked col row))

(defn- pick-state
  [{:keys [vibe slot]} memberships]
  (let [mine (filterv #(= vibe (:vibe %)) memberships)
        in (u/seek #(= slot (:role %)) mine)]
    {:in? (some? in)
     :pos (:pos in)
     :roles (into [] (comp (map :role) (remove #{slot})) mine)
     :others (into [] (comp (remove #(= vibe (:vibe %))) (map (juxt :vibe :color)) (distinct) (map second))
                   memberships)}))

(defn vibe-pick-cell
  "A cue cell of the Vibes picker: {:in? :pos (its place in a HIT or
   ACCENT pool, from 1) :roles :others :blocked (vibe-cell-blocked)}."
  [context col row]
  (assoc (pick-state (fx/sub-ctx context vibe-edit-target) (fx/sub-ctx context cell-vibes :cue col row))
         :blocked (fx/sub-ctx context vibe-cell-blocked col row)))

(defn- fx-blocked
  [context col row]
  (when-not (fx/sub-val context edited-allows-audience?)
    (when-let [k (fx/sub-ctx context subs/fx-key-at col row)]
      (when (library/audience-fx? (assoc (fx/sub-ctx context vibe-audience-routing)
                                         :chains {:effect-chains {(grid/key-id k) (fx/sub-ctx context subs/fx-chain-of k)}})
                                  k
                                  (fx/sub-ctx context vibe-audience-groups))
        :crowd))))

(defn vibe-pick-fx
  "An effect cell of the Vibes tab's picker: {:in? :pos :roles :others
   :blocked}, as vibe-pick-cell's (:blocked :crowd, fx-blocked)."
  [context col row]
  (assoc (pick-state (fx/sub-ctx context vibe-edit-target) (fx/sub-ctx context cell-vibes :fx col row))
         :blocked (fx/sub-ctx context fx-blocked col row)))

(defn vibe-refused-text
  "What Perform says of an effect cell the vibe left off because it can
   reach the crowd, naming the cell; nil otherwise."
  [context]
  (let [{:keys [why cell]} (fx/sub-val context get-in [:vibe-runtime :problem])]
    (when-let [[col row] (and (= :audience-fx why) (fx/sub-ctx context subs/key-slot cell))]
      (let [kinds (set (map :effect-id (chains/flatten-chain (:items (fx/sub-ctx context subs/fx-chain-of cell)))))]
        (str (u/cell-label col row) (when (contains? kinds :reroute) " (Reroute)")
             " can reach the crowd: tick Allow audience cues in this vibe")))))

(defn vibe-pick-label
  "What a cue cell of the picker shows of its cue (cue-label-data: views/
   components/grid_cell.clj cell-label's keys, and :has-content?): not
   whether it plays, nor the grid's selection."
  [context col row]
  (fx/sub-ctx context subs/cue-label-data col row))

(defn- pick-fx-label [context col row]
  (select-keys (fx/sub-ctx context subs/effect-cell-display-data col row)
               [:name :first-effect-id :effect-count :effect-ids :has-content?]))

(defn vibe-pick-fx-label
  "What an effect cell of the picker shows of what it stores (grid_cell.clj
   effects-label's keys, and :has-content?): not whether it is on."
  [context col row]
  (fx/sub-ctx context pick-fx-label col row))

(defn- lint-vibe
  [vibe]
  (if (map? vibe)
    (cond-> (select-keys vibe [:id :name :allow-audience? :from-group :bed :fx])
      (contains? vibe :hit) (assoc :hit (select-keys (:hit vibe) [:cells]))
      (contains? vibe :accent) (assoc :accent (select-keys (:accent vibe) [:cells]))
      (contains? vibe :flash) (assoc :flash (select-keys (:flash vibe) [:cue :fx])))
    vibe))

(defn- lint-vibes
  [context]
  (let [{:keys [order library]} (fx/sub-ctx context filled-vibes)]
    {:order order
     :library (some-> library (update-vals lint-vibe))}))

(defn- vibe-fx-content
  [context k]
  (let [chain (fx/sub-ctx context subs/fx-chain-of k)]
    (if (map? chain) (dissoc chain :active?) chain)))

(defn- vibe-owned-chains
  [context vibe-id]
  (let [vibe (fx/sub-ctx context filled-vibe vibe-id)
        cells (fn [slots] (into [] (comp (mapcat #(library/slot-cells vibe %)) (distinct)) slots))]
    {:cue-chains (slot-chains context (cells library/cue-slots))
     :effect-chains (into {} (keep (fn [k] (when-let [id (grid/key-id k)] [id (fx/sub-ctx context vibe-fx-content k)])))
                          (cells library/fx-slots))}))

(defn- lint-world
  [context]
  (let [vibes (fx/sub-ctx context lint-vibes)]
    (with-modulators context
      (-> (fx/sub-ctx context vibe-audience-routing)
          (update :config assoc
                  :vibes vibes
                  :input {:trigger-map (fx/sub-ctx context input-subs/input-trigger-map)})
          (assoc :chains (reduce (fn [chains id] (merge-with merge chains (fx/sub-ctx context vibe-owned-chains id)))
                                 {:cue-chains {} :effect-chains {}}
                                 (keys (:library vibes))))))))

(defn vibe-lint
  "What to fix before the show, worst first (vibes.library/lint of
   lint-world): the Vibes tab's rows, and the errors its badge counts
   (vibes-tab-label)."
  [context]
  (library/lint (fx/sub-ctx context lint-world)))

(defn- edited-reactions-world
  [context]
  (let [id (fx/sub-ctx context vibe-edited-id)]
    {:id id
     :state (with-modulators context
              {:config {:vibes {:library {id (get-in (fx/sub-ctx context lint-vibes) [:library id])}}}
               :chains (fx/sub-ctx context vibe-owned-chains id)})}))

(defn vibe-edited-reactions
  "The tap reactions of the edited vibe, by role: its own cells
   (vibes.reactions/reactions :own?). The effects grid's are vibe-reactions'."
  [context]
  (let [{:keys [id state]} (fx/sub-ctx context edited-reactions-world)]
    (reactions/reactions state id :own? true)))

(defn- checklist-world
  [context]
  (-> (fx/sub-ctx context vibe-audience-routing)
      (update :config assoc
              :vibes (fx/sub-ctx context lint-vibes)
              :input {:trigger-map (fx/sub-ctx context input-subs/input-trigger-map)})
      (assoc :chains {:cue-chains (fx/sub-val context get-in [:chains :cue-chains])})))

(defn vibe-checklist
  "What is left to set up (vibes.library/checklist of checklist-world)."
  [context]
  (library/checklist (fx/sub-ctx context checklist-world)))

(defn- vibe-fader-bindings
  [context slot]
  (->> (fx/sub-val context get-in [:config :input :macro-map])
       (keep (fn [[k s]] (when (= slot s) k)))
       (sort-by pr-str)
       vec))

(defn- fader-cells [state]
  {:chains {:effect-chains (get-in state [:chains :effect-chains])}
   :grid {:effects (get-in state [:grid :effects])}})

(defn- fader-room
  [context]
  (let [cells (fx/sub-val context fader-cells)]
    {:master (faders/master-at cells)
     :free? (some? (reactions/first-empty-effect-cell cells))}))

(defn vibe-meter
  "A Perform meter and its menu: {:slot :label :wired? (vibes.faders/slot-wired?) :bindings (store
   keys) :learning? :master (its cell, or nil) :free? (a free effect cell) :vibe-name :vibe}, both the
   playing vibe's, for Add Morph; a group vibe takes none, so its :vibe is nil."
  [context slot]
  (let [{:keys [library]} (fx/sub-ctx context filled-vibes)
        id (fx/sub-ctx context vibe-current-id)
        pool-cells (u/mapcatv #(library/slot-cells (get library id) %) library/cue-slots)
        state {:chains {:effect-chains (fx/sub-val context get-in [:chains :effect-chains])
                        :cue-chains (slot-chains context pool-cells)}
               :config {:vibes {:library library}}}]
    (merge {:slot slot
            :label (faders/slot-names slot)
            :wired? (faders/slot-wired? state id slot)
            :bindings (fx/sub-ctx context vibe-fader-bindings slot)
            :learning? (input-subs/learning? context {:type :macro :slot slot})
            :vibe (when-not (get-in library [id :from-group]) id)
            :vibe-name (get-in library [id :name])}
           (fx/sub-ctx context fader-room))))

(defn- midi-bound?
  [trigger-map macro-map]
  (boolean (or (some #(= :midi (:source %)) (keys trigger-map))
               (some #(= :midi (first %)) (keys macro-map)))))

(defn vibe-perform-status
  "Perform's status line: {:devices (the MIDI inputs connected, sorted) :midi-bound?
   (a trigger-map key or a fader's store key is MIDI's) :all-learned? (each of the five
   roles, library/roles, and both faders, faders/slots, has a control)}."
  [context]
  (let [trigger-map (fx/sub-ctx context input-subs/input-trigger-map)
        macro-map (fx/sub-val context get-in [:config :input :macro-map])
        slots (set (vals macro-map))]
    {:devices (vec (sort (fx/sub-ctx context input-subs/midi-connected-devices)))
     :midi-bound? (midi-bound? trigger-map macro-map)
     :all-learned? (and (= (set library/roles) (library/heard-roles trigger-map))
                        (every? slots faders/slots))}))

(defn vibe-show-lock
  "The Perform tab's show lock (events/show_lock.clj): {:locked? :notice
   (what it refused last, \"Move Cell refused\"; nil)}."
  [context]
  {:locked? (true? (fx/sub-val context get-in [:ui :show-lock?]))
   :notice (fx/sub-val context get-in [:ui :show-lock-notice :text])})

(defn- vibe-played?
  [state]
  (let [pulses (get-in state [:playback :pulses])]
    (boolean (or (get-in state [:vibe-runtime :current])
                 (:hit pulses) (:accent pulses) (:flash pulses)))))

(defn vibe-output-banner
  "Perform's red banner once vibe mode has played and nothing reaches the
   lasers: \"NO OUTPUT: press Stream\" or \"NO OUTPUT: no projectors enabled\"; nil
   otherwise."
  [context]
  (when (fx/sub-val context vibe-played?)
    (case (:state (fx/sub-ctx context projector-subs/connection-status))
      (:stopped :stopping) "NO OUTPUT: press Stream"
      :idle "NO OUTPUT: no projectors enabled"
      nil)))

(defn vibe-audience?
  "Does the vibe that plays allow audience cues (its picks may then reach the
   crowd)?"
  [context]
  (boolean (:allow-audience? (get (:library (fx/sub-ctx context vibe-config)) (fx/sub-ctx context vibe-current-id)))))

(defn vibe-pad-audience?
  "Can role's press start a cue that reaches the audience: the vibe that
   plays allows audience cues, and one its role may play is one
   (vibe-pad-cue-status): HIT's or ACCENT's pool, FLASH's cue."
  [context role]
  (:audience? (fx/sub-ctx context vibe-pad-cue-status role)))

(defn vibes-tab-label
  "The Vibes tab's label: \"Vibes\", and the lint's error count while it
   has errors (\"Vibes ⚠ 2\")."
  [context]
  (let [n (count (filter #(= :error (:level %)) (fx/sub-ctx context vibe-lint)))]
    (if (pos? n) (str "Vibes ⚠ " n) "Vibes")))
