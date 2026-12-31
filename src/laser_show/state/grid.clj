(ns laser-show.state.grid
  "Where each cue and effect cell sits on its grid: a cell lives in its
   chains map under its id (a uuid), and the grid is a layout over them,
   {[col row] id}. What names a cell (a binding, a vibe, a recorded clip, a
   playing run) names its key, [:cue id] or [:fx id], so a move edits only
   the layout. Pure."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.common.util :as u]
            [laser-show.state.extractors :as ex]
            [laser-show.vibes.refs :as refs]))

(def ^:private grids
  {:cues {:layout [:grid :cues] :chains [:chains :cue-chains] :tag :cue :trigger :trigger-cue
          :empty {:items []}}
   :effects {:layout [:grid :effects] :chains [:chains :effect-chains] :tag :fx :trigger :trigger-effect
             :empty {:items [] :active? false}}})

(def ^:private tag-grid
  {:cue :cues :fx :effects})

(defn layout-path
  "Where grid's layout ({[col row] id}) lives: grid :cues or :effects."
  [grid]
  (:layout (get grids grid)))

(defn chains-path
  "Where grid's chains ({id chain}) live."
  [grid]
  (:chains (get grids grid)))

(defn- trigger-type
  [grid]
  (:trigger (get grids grid)))

(defn- grid-key
  [grid id]
  [(:tag (get grids grid)) id])

(defn cue-key
  "The key that names cue id: [:cue id], also the key it plays under."
  [id]
  [:cue id])

(defn fx-key
  "The key that names effect cell id: [:fx id]."
  [id]
  [:fx id])

(defn key-grid
  "The grid a key names a cell of, :cues or :effects, or nil when k is no
   [:cue uuid] or [:fx uuid]."
  [k]
  (when (and (vector? k) (= 2 (count k)) (uuid? (nth k 1)))
    (tag-grid (nth k 0))))

(defn cue-key?
  "Is k a cue's key, exactly [:cue uuid]?"
  [k]
  (= :cues (key-grid k)))

(defn fx-key?
  "Is k an effect cell's key, exactly [:fx uuid]?"
  [k]
  (= :effects (key-grid k)))

(defn key-id
  "The id a cue or effect key names, else nil."
  [k]
  (when (key-grid k) (nth k 1)))

(defn slot?
  "Is x a grid slot, [col row] of naturals below the grid's columns and
   extractors/max-cue-rows?"
  [x]
  (and (vector? x) (= 2 (count x))
       (nat-int? (nth x 0)) (< (long (nth x 0)) (long ex/grid-cols))
       (nat-int? (nth x 1)) (< (long (nth x 1)) (long ex/max-cue-rows))))

(defn path
  "Where the chain key k names lives, then ks inside it; nil for a k that
   is no cue or effect key."
  ([k]
   (when-let [grid (key-grid k)]
     (conj (chains-path grid) (nth k 1))))
  ([k & ks]
   (some-> (path k) (into ks))))

(defn chain
  "The chain key k names in state, or nil."
  [state k]
  (when-let [grid (key-grid k)]
    (get (get-in state (chains-path grid)) (nth k 1))))

(defn layout
  "grid's layout in state, {[col row] id}."
  [state grid]
  (get-in state (layout-path grid)))

(defn id-at
  "The id at slot of grid in state, or nil."
  [state grid slot]
  (get (layout state grid) slot))

(defn key-at
  "The key of the cell at slot of grid in state, or nil when it is empty."
  [state grid slot]
  (some->> (id-at state grid slot) (grid-key grid)))

(defn chain-at
  "The chain at slot of grid in state, or nil."
  [state grid slot]
  (when-let [id (id-at state grid slot)]
    (get-in state (conj (chains-path grid) id))))

(defn slot-in
  "The slot of id in layout, or nil."
  [layout id]
  (reduce-kv (fn [_ slot v] (if (= id v) (reduced slot) nil)) nil layout))

(defn slot-of
  "The slot [col row] the cue or effect key k sits at in state, or nil when
   it is placed nowhere (or k is no key)."
  [state k]
  (when-let [grid (key-grid k)]
    (slot-in (layout state grid) (nth k 1))))

(defn label
  "What the user calls the cell key k names: its slot's \"A1\", or \"?\"
   when it is placed nowhere."
  [state k]
  (if-let [[col row] (slot-of state k)]
    (u/cell-label col row)
    "?"))

(defn column
  "The column of the cell key k names, or nil when it is placed nowhere."
  [state k]
  (first (slot-of state k)))

(defn one-at-a-time?
  "Is grid column col one at a time ([:grid :one-at-a-time])? A press on a cue
   there lets go of the others there (timeline.playback/press-cue)."
  [state col]
  (contains? (get-in state [:grid :one-at-a-time]) col))

(defn column-cues
  "The cue keys in [:playback :active-cues] whose cue sits in grid column col,
   lit or held."
  [state col]
  (filterv #(and (cue-key? %) (= col (column state %)))
           (keys (get-in state [:playback :active-cues]))))

(defn- reading-compare
  ^long [a b]
  (let [[ca ra] (key a)
        [cb rb] (key b)
        by-row (compare ra rb)]
    (if (zero? by-row) (compare ca cb) by-row)))

(defn reading-order
  "The keys of grid's cells in state in reading order: by row, then column."
  [state grid]
  (let [lay (layout state grid)]
    (if (empty? lay)
      []
      (mapv #(grid-key grid (val %)) (sort reading-compare lay)))))

(defn place
  "state with id put at slot of grid, wherever it was before."
  [state grid slot id]
  (let [lay (layout state grid)
        old (slot-in lay id)]
    (assoc-in state (layout-path grid) (assoc (cond-> lay old (dissoc old)) slot id))))

(defn put
  "state with chain at slot of grid: the cell there keeps its id and takes
   chain; an empty slot gets a new one. [state key]."
  [state grid slot chain]
  (let [id (or (id-at state grid slot) (random-uuid))]
    [(-> state
         (assoc-in (conj (chains-path grid) id) chain)
         (place grid slot id))
     (grid-key grid id)]))

(defn ensure-at
  "[state key] of the cell at slot of grid: the one there, or a new empty
   one placed there."
  [state grid slot]
  (if-let [id (id-at state grid slot)]
    [state (grid-key grid id)]
    (put state grid slot (:empty (get grids grid)))))

(defn put-empty
  "state with an empty cell of key k, as ensure-at makes one, at the free slot
   of its grid."
  [state k slot]
  (let [grid (key-grid k)]
    (-> state
        (assoc-in (path k) (:empty (get grids grid)))
        (place grid slot (key-id k)))))

(defn delete
  "state without the cell at slot of grid: its chain, its slot, the bindings
   to it, every vibe's and the engine's names of it, and its run."
  [state grid slot]
  (if-let [id (id-at state grid slot)]
    (let [k (grid-key grid id)]
      (-> state
          (update-in (layout-path grid) dissoc slot)
          (update-in (chains-path grid) dissoc id)
          (update-in [:config :input :trigger-map] refs/remove-trigger-targets k (trigger-type grid))
          (cond-> (= :cues grid) (refs/remove-cue k)
                  (= :effects grid) (refs/remove-fx k)
                  (contains? (get-in state [:playback :active-cues]) k) (update :playback cue-timing/deactivate-cue k))))
    state))

(defn move
  "state with the cell at from of grid moved to to: only the layout changes,
   so whatever names it names it still. A cell at to is deleted first. No
   cell at from: state."
  [state grid from to]
  (if-let [id (and (not= from to) (id-at state grid from))]
    (-> state
        (delete grid to)
        (update-in (layout-path grid) dissoc from)
        (place grid to id))
    state))

(defn empty-chain?
  "Does chain hold nothing: no items and no name?"
  [chain]
  (and (map? chain)
       (empty? (:items chain))
       (every? #{:items :active?} (keys chain))))

(defn- named-keys
  [state]
  (let [{:keys [library]} (get-in state [:config :vibes])]
    (-> #{}
        (into (keep :target) (vals (get-in state [:config :input :trigger-map])))
        (into (mapcat (fn [vibe] (concat (get-in vibe [:hit :cells]) (get-in vibe [:accent :cells])
                                         [(get-in vibe [:flash :cue]) (:bed vibe)]
                                         (:fx vibe) (get-in vibe [:flash :fx]))))
              (vals library)))))

(defn- prunable
  [state grid named]
  (let [chains (get-in state (chains-path grid))]
    (into {} (filter (fn [[_ id]] (and (empty-chain? (get chains id))
                                       (not (contains? @named (grid-key grid id))))))
          (layout state grid))))

(defn prune-empty
  "state (or a document) without the cells holding nothing (no items or
   name; on or off is live) that no binding or vibe names, with their slots:
   what opening an editor on an empty slot made, which is no edit."
  [state]
  (let [named (delay (named-keys state))]
    (reduce (fn [s grid]
              (let [gone (prunable s grid named)]
                (if (empty? gone)
                  s
                  (-> s
                      (update-in (layout-path grid) #(apply dissoc % (keys gone)))
                      (update-in (chains-path grid) #(apply dissoc % (vals gone)))))))
            state
            (keys grids))))

(defn keep-empty
  "restored (a state a restore made) with the empty cells of current that
   prune-empty would drop put back where their slot is free: an editor open
   on one keeps its cell across Undo and Redo."
  [restored current]
  (let [named (delay (named-keys current))]
    (reduce (fn [s grid]
              (reduce-kv (fn [s slot id]
                           (if (or (id-at s grid slot) (some? (get-in s (conj (chains-path grid) id))))
                             s
                             (-> s
                                 (assoc-in (conj (chains-path grid) id) (get-in current (conj (chains-path grid) id)))
                                 (assoc-in (conj (layout-path grid) slot) id))))
                         s
                         (prunable current grid named)))
            restored
            (keys grids))))
