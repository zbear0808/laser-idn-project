(ns laser-show.vibes.library
  "Vibes: cues grouped by feel at [:config :vibes], saved and undoable:
   {:order :next-id :library {id vibe} :settings}, a vibe {:id :name :color
   :allow-audience? :hit {:cells :select :mode :beats} :accent
   :flash {:cue :fx :solo?} :bed :fx}. Pure: reads, the Vibes tab's edits
   (vibes in, vibes out) and the lint; vibes.engine plays them."
  (:require [clojure.string :as str]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.zone]
            [laser-show.common.util :as u]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.domains :as domains]
            [laser-show.timeline.playback :as playback]
            [laser-show.vibes.reactions :as reactions]))

(def empty-library
  "A project's vibes before there are any (state.domains config :vibes)."
  (:vibes domains/config-initial))

(def roles
  "The five controls, in the order the pads show them."
  [:hit :accent :flash :vibe :blackout])

(def role-names
  "Each role's name as the tabs, menus and lint write it, and :any's: a tap
   reaction that follows any of HIT, ACCENT and FLASH."
  {:hit "HIT" :accent "ACCENT" :flash "FLASH" :vibe "VIBE" :blackout "BLACKOUT" :any "HIT, ACCENT or FLASH"})

(defn settings
  "The vibe settings, a key missing from the project as its default."
  [state]
  (merge (:settings empty-library) (get-in state [:config :vibes :settings])))

(defn vibe
  "The vibe with id, or nil."
  [state id]
  (get-in state [:config :vibes :library id]))

(defn current-id
  "The vibe playing: [:vibe-runtime :current] while it names one, else the
   first of :order (nothing current yet, or it was undone or deleted). nil
   without vibes."
  [state]
  (let [current (get-in state [:vibe-runtime :current])]
    (if (vibe state current)
      current
      (first (get-in state [:config :vibes :order])))))

(defn current-vibe [state]
  (vibe state (current-id state)))

(defn next-id
  "The vibe after id in :order, wrapping (the first when id isn't in it); nil
   without vibes."
  [state id]
  (let [order (get-in state [:config :vibes :order])
        after (rest (drop-while #(not= id %) order))]
    (or (first after) (first order))))

(defn binds-role?
  "Is the trigger-map action a binding of role ({:type :vibe :role role})?"
  [action role]
  (and (= :vibe (:type action)) (= role (:role action))))

(defn- crowd-virtual-projectors
  [state]
  (let [projectors (:projectors state)]
    (filter #(or (rig/audience? %) (rig/audience? (get projectors (:parent-projector-id %))))
            (vals (:virtual-projectors state)))))

(defn audience-groups
  "The refs that reach the audience: :crowd, every ref reaching an audience
   projector (rig/audience?: either switch), and All and the groups of a
   virtual projector that is one or whose parent is one."
  [state]
  (-> #{:crowd}
      (into (rig/refs-reaching state rig/audience?))
      (into (mapcat rig/stored-refs) (crowd-virtual-projectors state))))

(defn- cue-refs
  [state [col] cue]
  (targets/cue-refs cue (get-in state [:grid :column-targets col]) (get-in state [:config :default-target])))

(defn- cue-patterns
  [cue]
  (remove #(false? (:enabled? %)) (:zone-patterns cue)))

(defn- stage-reach
  [state {:keys [effect-id params]}]
  (if-let [reach (:reach (effects/get-effect effect-id))]
    (reach state params)
    []))

(defn- stage-reaches?
  [state groups fx]
  (boolean (some #(contains? groups %) (stage-reach state fx))))

(defn audience-cue?
  "Can cue at cell reach the audience: a ref its content draws to in groups,
   or an enabled zone-stage effect's :reach?"
  [state cell cue groups]
  (boolean (or (some #(contains? groups %) (cue-refs state cell cue))
               (some #(stage-reaches? state groups %) (cue-patterns cue)))))

(defn audience-cell?
  "Can the cue at cell reach the audience (audience-cue?)?"
  ([state cell] (audience-cell? state cell (audience-groups state)))
  ([state cell groups]
   (audience-cue? state cell (get-in state [:chains :cue-chains cell]) groups)))

(defn- stage-effects
  [items]
  (filterv #(effects/zone-stage-effect? (effects/get-effect (:effect-id %))) (chains/flatten-chain items)))

(defn audience-fx?
  "Can the effects cell at cell send pictures to the audience through an
   enabled zone-stage effect? A point effect never does."
  [state cell groups]
  (boolean (some #(stage-reaches? state groups %)
                 (stage-effects (get-in state [:chains :effect-chains cell :items])))))

(defn playable-fx
  "Those of cells (in order, each once) vibe may switch on: none that can
   send pictures to the audience (audience-fx?), unless the vibe has
   :allow-audience? true (V10 A)."
  [state vibe cells]
  (let [groups (when-not (:allow-audience? vibe) (audience-groups state))]
    (into []
          (comp (distinct)
                (remove #(and groups (audience-fx? state % groups))))
          cells)))

(defn unplayable
  "Why vibe mode never plays cue at cell: :empty, :timecode, or :crowd (it
   can reach the audience in a vibe that doesn't allow it); nil when it can."
  [state cell cue groups]
  (cond
    (empty? (:items cue)) :empty
    (playback/chases? cue) :timecode
    (and groups (audience-cue? state cell cue groups)) :crowd))

(defn playable-cells
  "Those of cells (in order, each once) vibe may start: the cue has items,
   doesn't follow MIDI timecode, and can't reach the audience, unless the
   vibe has :allow-audience? true."
  [state vibe cells]
  (let [chains (get-in state [:chains :cue-chains])
        groups (when-not (:allow-audience? vibe) (audience-groups state))]
    (into []
          (comp (distinct)
                (filter #(nil? (unplayable state % (get chains %) groups))))
          cells)))

(def cue-slots
  "The roles that name cue cells, as the Vibes tab's picker fills them: the
   HIT and ACCENT pools, and the FLASH cue and the BED, one cell each."
  [:hit :accent :flash-cue :bed])

(def fx-slots
  "The roles that name effect cells: the FX set and the FLASH effects."
  [:fx :flash-fx])

(def slots
  "Every slot: the cue slots, then the effect slots."
  (into cue-slots fx-slots))

(def ^:private slot-paths
  {:hit [:hit :cells] :accent [:accent :cells] :flash-cue [:flash :cue] :bed [:bed]
   :fx [:fx] :flash-fx [:flash :fx]})

(def ^:private one-cell? #{:flash-cue :bed})

(defn slot-cells
  "The cells vibe names in slot, in order: none for an unset FLASH cue or
   BED, or a slot that isn't one."
  [vibe slot]
  (if-let [path (slot-paths slot)]
    (let [v (get-in vibe path)]
      (if (one-cell? slot) (if v [v] []) (vec v)))
    []))

(defn in-slot?
  "Does the vibe with id name cell in slot?"
  [vibes id slot cell]
  (boolean (some #{cell} (slot-cells (get-in vibes [:library id]) slot))))

(defn edited-id
  "The vibe the Vibes tab edits: the one selected ([:ui :vibes :selected]),
   or the first of :order while none is (or it went); nil without vibes."
  [state]
  (let [selected (get-in state [:ui :vibes :selected])]
    (if (vibe state selected) selected (first (get-in state [:config :vibes :order])))))

(def palette
  "The colours new vibes take in turn; the default show's vibes have the first two."
  ["#4A90D9" "#9B59B6" "#E67E22" "#1ABC9C" "#D94A4A" "#F1C40F" "#E91E63" "#4AD94A"])

(defn new-vibe
  "An empty vibe with id, called vibe-name, in the palette's colour for its
   number n."
  [id n vibe-name]
  {:id id :name vibe-name :color (nth palette (mod (dec n) (count palette))) :allow-audience? false
   :hit {:cells [] :select :shuffle :mode :decay :beats 1.0}
   :accent {:cells [] :select :shuffle :mode :decay :beats 2.0}
   :flash {:cue nil :fx [] :solo? true}
   :bed nil :fx []})

(defn- take-id
  [vibes]
  (let [n (first (remove #(contains? (:library vibes) (keyword (str "vibe-" %)))
                         (iterate inc (max 1 (or (:next-id vibes) 1)))))]
    [(keyword (str "vibe-" n)) n (assoc vibes :next-id (inc n))]))

(defn- append-id [vibes id]
  (update vibes :order #(conj (vec %) id)))

(defn add-vibe
  "vibes with a new empty vibe, \"Vibe <n>\", last in :order."
  [vibes]
  (let [[id n vibes] (take-id vibes)]
    (-> vibes
        (assoc-in [:library id] (new-vibe id n (str "Vibe " n)))
        (append-id id))))

(defn duplicate-vibe
  "vibes with a copy of the vibe with id, \"<name> copy\", right after it in
   :order."
  [vibes id]
  (if-let [vibe (get-in vibes [:library id])]
    (let [[copy _ vibes] (take-id vibes)
          order (vec (:order vibes))]
      (-> vibes
          (assoc-in [:library copy] (assoc vibe :id copy :name (str (:name vibe) " copy")))
          (assoc :order (u/insert-at order (inc (or (u/index-where #(= id %) order) (dec (count order)))) copy))))
    vibes))

(defn remove-vibe
  "vibes without the vibe with id, in the library and :order. :next-id
   stays."
  [vibes id]
  (if (or (get-in vibes [:library id]) (u/index-where #(= id %) (:order vibes)))
    (-> vibes
        (update :library dissoc id)
        (update :order #(u/removev #{id} %)))
    vibes))

(defn move-vibe
  "vibes with the vibe with id moved to index to of :order (clamped)."
  [vibes id to]
  (let [order (vec (:order vibes))]
    (if (and (u/index-where #(= id %) order) (integer? to))
      (assoc vibes :order (u/insert-at (u/removev #(= id %) order) to id))
      vibes)))

(defn- edit-vibe
  [vibes id f & args]
  (if (get-in vibes [:library id])
    (apply update-in vibes [:library id] f args)
    vibes))

(defn rename-vibe
  "vibes with the vibe with id called vibe-name, trimmed. A blank name
   changes nothing."
  [vibes id vibe-name]
  (let [vibe-name (some-> vibe-name str str/trim)]
    (if (seq vibe-name)
      (edit-vibe vibes id assoc :name vibe-name)
      vibes)))

(defn set-color
  "vibes with the vibe with id in color, \"#RRGGBB\"."
  [vibes id color]
  (if (and (string? color) (re-matches #"#[0-9A-Fa-f]{6}" color))
    (edit-vibe vibes id assoc :color color)
    vibes))

(defn- toggled
  [cells cell]
  (if (some #{cell} cells)
    (u/removev #(= cell %) cells)
    (conj (vec cells) cell)))

(defn set-single
  "vibes with the FLASH cue or the BED (slot :flash-cue or :bed) of the vibe
   with id set to cell, or cleared with nil."
  [vibes id slot cell]
  (if (one-cell? slot)
    (edit-vibe vibes id assoc-in (slot-paths slot) cell)
    vibes))

(defn toggle-cell
  "vibes with cue cell put in slot (cue-slots) of the vibe with id, or
   taken out: a HIT or ACCENT pool grows at its end (a pool's order is the
   order of the clicks), the FLASH cue and the BED are replaced or cleared."
  [vibes id slot cell]
  (cond
    (nil? cell) vibes
    (one-cell? slot) (set-single vibes id slot (when-not (in-slot? vibes id slot cell) cell))
    (#{:hit :accent} slot) (edit-vibe vibes id update-in (slot-paths slot) toggled cell)
    :else vibes))

(defn toggle-fx
  "vibes with effect cell put at the end of the FX set (slot :fx) or the
   FLASH effects (:flash-fx) of the vibe with id, or taken out."
  [vibes id slot cell]
  (if (and cell (#{:fx :flash-fx} slot))
    (edit-vibe vibes id update-in (slot-paths slot) toggled cell)
    vibes))

(def ^:private options
  (let [pool {:mode #{:decay :gate :sustain}
              :select #{:shuffle :sequence}
              :beats #(and (number? %) (<= 0.25 % 64))}]
    {:hit pool :accent pool :flash {:solo? boolean?} nil {:allow-audience? boolean?}}))

(defn- role-option?
  [role k v]
  (let [valid? (get-in options [role k])]
    (boolean (and valid? (valid? v)))))

(defn set-role-option
  "vibes with option k of role (nil: the vibe's own) of vibe id set to v when
   the option takes it: :mode, :select, :beats (0.25 to 64), :solo? or
   :allow-audience?."
  [vibes id role k v]
  (if (role-option? role k v)
    (edit-vibe vibes id assoc-in (if role [role k] [k]) (if (= :beats k) (double v) v))
    vibes))

(defn set-length
  "vibes with role (:hit, :accent) of vibe id playing for beats (:decay), while
   held (:gate) or until the next press (:sustain), in one edit; :beats changes
   only with :decay, and a value set-role-option refuses changes nothing."
  [vibes id role mode beats]
  (cond
    (not (role-option? role :mode mode)) vibes
    (not= :decay mode) (set-role-option vibes id role :mode mode)
    (role-option? role :beats beats) (-> vibes
                                         (set-role-option id role :mode mode)
                                         (set-role-option id role :beats beats))
    :else vibes))

(def ^:private role-settings [:mode :beats])

(defn- role-filled
  [role-key made role]
  (if-let [bad (and (map? role)
                    (seq (remove #(role-option? role-key % (get role %)) role-settings)))]
    (merge role (select-keys made bad))
    role))

(defn- vibe-filled
  [vibe]
  (if (map? vibe)
    (let [made (new-vibe (:id vibe) 1 (:name vibe))]
      (-> vibe
          (u/update-same :hit #(role-filled :hit (:hit made) %))
          (u/update-same :accent #(role-filled :accent (:accent made) %))))
    vibe))

(defn vibe-role-defaults
  "state with each vibe's HIT and ACCENT given the :mode and :beats it lacks
   or holds as a value no edit makes: what a saved show opens with;
   identical? when none needs one."
  [state]
  (u/update-same state :config
                 (fn [config]
                   (u/update-same config :vibes
                                  (fn [vibes]
                                    (u/update-same vibes :library #(u/update-vals-same % vibe-filled)))))))

(defn make-from-rows
  "vibes with a \"Row A\" … vibe per cue-grid row with cues (its HIT pool, left
   to right), after the others; a row already some vibe's HIT pool is left out."
  [vibes cue-chains [cols rows]]
  (reduce (fn [vibes row]
            (let [cells (filterv #(seq (:items (get cue-chains %))) (for [col (range cols)] [col row]))
                  pools (set (map #(set (get-in % [:hit :cells])) (vals (:library vibes))))]
              (if (or (empty? cells) (contains? pools (set cells)))
                vibes
                (let [[id n vibes] (take-id vibes)]
                  (-> vibes
                      (assoc-in [:library id] (assoc-in (new-vibe id n (str "Row " (char (+ 65 row)))) [:hit :cells] cells))
                      (append-id id))))))
          vibes
          (range rows)))

(defn cell-index
  "{cell [{:vibe :color :role :pos}]} of who names each cell and as what, on
   the cue grid or the effects grid; :pos a HIT or ACCENT pool place from 1."
  [vibes grid]
  (reduce
   (fn [index id]
     (let [vibe (get-in vibes [:library id])]
       (reduce (fn [index slot]
                 (reduce-kv (fn [index i cell]
                              (update index cell (fnil conj [])
                                      (cond-> {:vibe id :color (:color vibe) :role slot}
                                        (#{:hit :accent} slot) (assoc :pos (inc i)))))
                            index
                            (vec (distinct (slot-cells vibe slot)))))
               index
               (if (= :fx grid) fx-slots cue-slots))))
   {}
   (filter #(get-in vibes [:library %]) (distinct (:order vibes)))))

(defn- cell-name
  [[col row]]
  (u/cell-label col row))

(defn heard-roles
  "The roles some binding of trigger-map ([:config :input :trigger-map]) plays, as a set."
  [trigger-map]
  (let [actions (vals trigger-map)]
    (into #{} (filter (fn [role] (some #(binds-role? % role) actions))) roles)))

(defn- learned
  [state]
  (count (heard-roles (get-in state [:config :input :trigger-map]))))

(defn- scanner-through
  [state group]
  (let [projectors (:projectors state)]
    (or (some (fn [id]
                (when (and (rig/audience? (get projectors id)) (some #{group} (rig/reaching state id)))
                  (rig/projector-name state id)))
              (rig/effective-order (get-in state [:rig :order]) projectors))
        (some #(when (some #{group} (rig/stored-refs %)) (:name %)) (crowd-virtual-projectors state)))))

(defn- fx-names
  [state]
  (targets/names (rig/target-groups state)))

(defn- lane-place
  [state params ref]
  (if (some #{ref} (:zones params)) (rig/ref-name state ref) "Every laser"))

(defn- table-place
  [state _params ref]
  (rig/ref-name state ref))

(def ^:private stage-words
  {:zone-pattern {:its "its zone pattern" :places "its places" :place lane-place :warnings zone-patterns/warnings}
   :reroute {:its "its Reroute" :places "its table" :place table-place}})

(defn- place-audience
  [state groups {:keys [effect-id params] :as fx}]
  (when-let [ref (u/seek #(contains? groups %) (stage-reach state fx))]
    [ref ((get-in stage-words [effect-id :place]) state params ref)]))

(defn- audience-text
  [state vibe-name cell cue groups]
  (let [hits (filter #(contains? groups %) (cue-refs state cell cue))
        ref (if (some #{:crowd} hits) :crowd (first (sort hits)))
        through (cond
                  (nil? ref)
                  (let [fx (u/seek #(stage-reaches? state groups %) (cue-patterns cue))
                        [audience] (place-audience state groups fx)]
                    (str (get-in stage-words [(:effect-id fx) :its]) " (" (rig/ref-name state audience) ")"))
                  :else
                  (let [scanner (when-not (or (= :crowd ref) (rig/laser-of ref))
                                  (scanner-through state ref))]
                    (str (rig/ref-name state ref) (when scanner (str " (" scanner ")")))))]
    (str vibe-name ": " (cell-name cell) " reaches the audience through " through
         ", so this vibe never plays it. Allow audience cues, or take it out")))

(defn- cell-problems
  [state vibe-name label cell groups]
  (let [cue (get-in state [:chains :cue-chains cell])]
    (case (unplayable state cell cue groups)
      :empty [{:level :error :text (str vibe-name ": " label (cell-name cell) " can't be played (empty)")}]
      :timecode [{:level :error :text (str vibe-name ": " label (cell-name cell) " can't be played (follows timecode)")}]
      :crowd [{:level :warn :text (audience-text state vibe-name cell cue groups)}]
      nil)))

(defn- stage-rows
  [state vibe-name cell {:keys [effect-id params] :as fx} groups names]
  (let [words (get stage-words effect-id)
        subject (str vibe-name ": " (cell-name cell) " (" (:name (effects/get-effect effect-id)) ")")
        [ref what] (when groups (place-audience state groups fx))]
    (concat
     (when ref
       [{:level :warn
         :text (str subject " can send pictures to the crowd (" (rig/ref-name state ref)
                    "), so this vibe never switches it on. Allow audience cues, or take " what
                    " out of " (:places words))}])
     (when-let [warnings (:warnings words)]
       (warnings state params names subject)))))

(defn- fx-problems
  [state vibe-name cells groups]
  (let [cells (distinct cells)
        stage (into [] (keep (fn [cell] (when-let [fxs (seq (stage-effects (get-in state [:chains :effect-chains cell :items])))]
                                          [cell fxs])))
                    cells)
        names (when (seq stage) (fx-names state))]
    (for [[cell fxs] stage
          fx fxs
          row (stage-rows state vibe-name cell fx groups names)]
      row)))

(defn- moves-only
  [vibe-name role-name moves]
  (when-let [names (seq (distinct (map :name moves)))]
    [{:level :info :text (str vibe-name ": " role-name " moves effects only (" (str/join ", " names) ")")}]))

(defn- unheard
  [state vibe-name moves heard]
  (when (seq heard)
    (for [{:keys [grid cell] reaction :name} (distinct (mapcat val moves))
          :let [sources (reactions/listens-to (get-in state [:chains (if (= :effects grid) :effect-chains :cue-chains) cell]))]
          source [:hit :accent :flash :vibe :any]
          :when (and (contains? sources source) (not-any? heard (reactions/roles-of source)))]
      {:level :warn
       :text (str vibe-name " · " reaction " listens to " (role-names source)
                  (if (= :any source) ", none of which has a key yet" ", which has no key yet"))})))

(defn- vibe-problems
  [state vibe groups heard]
  (let [vibe-name (or (not-empty (:name vibe)) (name (:id vibe)))
        hit (vec (distinct (get-in vibe [:hit :cells])))
        accent (vec (distinct (get-in vibe [:accent :cells])))
        {:keys [cue fx]} (:flash vibe)
        cells (fn [label cs] (mapcat #(cell-problems state vibe-name label % groups) cs))
        moves (reactions/reactions state (:id vibe) :own? true)
        quiet? (fn [cs] (empty? (playable-cells state vibe cs)))]
    (concat
     (cells "" hit)
     (cells "" accent)
     (case (count (playable-cells state vibe hit))
       0 (or (moves-only vibe-name "HIT" (:hit moves))
             [{:level :error :text (str vibe-name ": HIT does nothing (no cues, no tap reactions)")}])
       1 [{:level :warn :text (str vibe-name ": one cue in HIT repeats on every press")}]
       nil)
     (when (quiet? accent) (moves-only vibe-name "ACCENT" (:accent moves)))
     (when cue (cells "FLASH cue " [cue]))
     (cond
       (and (nil? cue) (empty? fx) (empty? (:flash moves)))
       [{:level :warn :text (str vibe-name ": FLASH does nothing in this vibe")}]
       (quiet? (when cue [cue])) (moves-only vibe-name "FLASH" (:flash moves)))
     (when (:bed vibe) (cells "BACKGROUND cue " [(:bed vibe)]))
     (for [cell hit :when (some #{cell} accent)]
       {:level :warn :text (str vibe-name ": " (cell-name cell) " is in both HIT and ACCENT")})
     (fx-problems state vibe-name (concat (:fx vibe) fx) groups)
     (unheard state vibe-name moves heard))))

(defn lint
  "[{:level :error|:warn|:info :vibe :text} …], what to fix before the show,
   worst first."
  [state]
  (let [{:keys [order library]} (get-in state [:config :vibes])
        groups (audience-groups state)
        vibes (keep library (distinct order))
        names (frequencies (map :name vibes))
        heard (heard-roles (get-in state [:config :input :trigger-map]))]
    (->> (concat
          (when (or (not= (count order) (count (distinct order))) (not= (set order) (set (keys library))))
            [{:level :error :text "Order and library disagree"}])
          (mapcat (fn [vibe]
                    (map #(assoc % :vibe (:id vibe))
                         (vibe-problems state vibe (when-not (:allow-audience? vibe) groups) heard)))
                  vibes)
          (for [vibe-name (distinct (map :name vibes))
                :let [k (names vibe-name)]
                :when (and vibe-name (> k 1))]
            {:level :warn :text (str (if (= 2 k) "Two" k) " vibes are called " vibe-name)}))
         (sort-by (comp {:error 0 :warn 1 :info 2} :level))
         vec)))

(defn checklist
  "What is left to do before vibe mode plays, from the data: [{:step :text
   :done?}] for cues on the grid, a vibe, HIT cues to play in every vibe,
   and the five controls. state as lint's."
  [state]
  (let [{:keys [order library]} (get-in state [:config :vibes])
        vibes (keep library order)
        n (learned state)]
    [{:step :cues :text "Make cues on the Grid tab"
      :done? (boolean (some (comp seq :items) (vals (get-in state [:chains :cue-chains]))))}
     {:step :vibes :text "Add a vibe" :done? (boolean (seq vibes))}
     {:step :hit :text "Put HIT cues in every vibe"
      :done? (boolean (and (seq vibes) (every? #(seq (playable-cells state % (get-in % [:hit :cells]))) vibes)))}
     {:step :controls :text (str "Learn the five controls on Perform (" n " of " (count roles) ")")
      :done? (= n (count roles))}]))
