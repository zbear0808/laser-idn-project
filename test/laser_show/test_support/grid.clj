(ns laser-show.test-support.grid
  "Cue grids for tests: a cue a test places gets its slot's id (cid), so a
   test can name it, its key (ck) and its path before and after events."
  (:require [clojure.walk :as cwalk]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.state.grid :as grid])
  (:import [java.util UUID]))

(defn cid
  "The id a cue a test places at [col row] gets: the same for the same slot."
  [col row]
  (UUID. 0x6375650000000000 (+ (* 1000 (long col)) (long row))))

(defn fid
  "The id an effect cell a test places at [col row] gets: the same for the
   same slot."
  [col row]
  (UUID. 0x6678000000000000 (+ (* 1000 (long col)) (long row))))

(defn ->slot
  "The slot a test names: a slot as it is, or the slot whose cid or fid a
   key (or an id) holds."
  [x]
  (let [id (cond (uuid? x) x (grid/key-grid x) (nth x 1))]
    (if (and id (#{0x6375650000000000 0x6678000000000000} (.getMostSignificantBits ^UUID id)))
      (let [l (.getLeastSignificantBits ^UUID id)] [(quot l 1000) (rem l 1000)])
      x)))

(defn sid
  "cid of slot [col row] (or of the slot a ck key names, ->slot)."
  [slot]
  (let [[col row] (->slot slot)]
    (cid col row)))

(defn- sid* [slot] (grid/cue-key (sid slot)))

(defn k
  "The key a test names a cue by: a slot [col row] is the key of the cue a
   test placed there (ck); anything else (a show's key, nil) is itself."
  [x]
  (if (grid/slot? x) (sid* x) x))

(defn ck
  "The key of the cue a test placed at [col row]: [:cue (cid col row)]."
  [col row]
  (grid/cue-key (cid col row)))

(defn with-cue
  "state with cue at slot (or the slot a ck key names, ->slot): the cue
   there keeps its id, an empty slot gets its cid."
  [state slot cue]
  (let [[col row :as slot] (->slot slot)
        id (or (grid/id-at state :cues slot) (cid col row))]
    (-> state
        (assoc-in [:chains :cue-chains id] cue)
        (grid/place :cues slot id))))

(defn with-cues
  "state with each cue of cues ({[col row] cue}) at its slot (with-cue)."
  [state cues]
  (reduce-kv with-cue state cues))

(defn set-cues
  "state with its cues replaced by cues ({[col row] cue}), each placed at
   its slot under its cid."
  [state cues]
  (with-cues (-> state (assoc-in [:chains :cue-chains] {}) (assoc-in [:grid :cues] {})) cues))

(declare with-fxs)

(defn cue-list
  "The address of the list of the items of the cue a test placed at [col row],
   or with owner-id of that item's effects."
  ([col row] (chain-paths/cue-list (grid/cue-key (cid col row))))
  ([col row owner-id] (chain-paths/effects-of (cue-list col row) owner-id)))

(defn fx-list
  "The address of the list of the effect cell a test placed at [col row]."
  [col row]
  (chain-paths/cell-list (grid/fx-key (fid col row))))

(defn laser-list
  "The address of the list of a laser's calibration effects."
  [projector-id]
  (chain-paths/laser-list projector-id))

(defn placed
  "state, whose [:chains :cue-chains] or [:chains :effect-chains] a test
   wrote by slot ({[col row] chain}), with each one under its cid or fid and
   placed at its slot."
  [state]
  (let [by-slot (fn [m] (into {} (filter (comp grid/slot? key)) m))
        cues (by-slot (get-in state [:chains :cue-chains]))
        fxs (by-slot (get-in state [:chains :effect-chains]))]
    (cond-> state
      (seq cues) (-> (update-in [:chains :cue-chains] #(apply dissoc % (keys cues))) (with-cues cues))
      (seq fxs) (-> (update-in [:chains :effect-chains] #(apply dissoc % (keys fxs))) (with-fxs fxs)))))

(defn key-at
  "The key of the cue at slot (->slot) in state, or nil."
  [state slot]
  (grid/key-at state :cues (->slot slot)))

(defn- existing-key
  [state x]
  (when (and (grid/cue-key? x) (some? (grid/chain state x)))
    x))

(defn cue-at
  "The cue a key names in state, or the cue at slot (->slot), or nil."
  [state slot]
  (if (existing-key state slot)
    (grid/chain state slot)
    (grid/chain-at state :cues (->slot slot))))

(defn- unplaced-cid
  [state slot]
  (let [id (sid slot)]
    (when (and (some? (get-in state [:chains :cue-chains id]))
               (nil? (grid/slot-of state (grid/cue-key id))))
      id)))

(defn cue-path
  "The path of the cue a key names in state, or of the cue at slot, then
   ks: the cue placed there, or a test's literal cue under the slot's cid
   placed nowhere; for an empty slot a path that holds nothing."
  [state slot & ks]
  (if-let [k (or (existing-key state slot) (key-at state slot))]
    (apply grid/path k ks)
    (into [:chains :cue-chains (or (unplaced-cid state slot) ::empty)] ks)))

(defn- ensure-placed
  [state slot]
  (cond
    (existing-key state slot) state
    (key-at state slot) state
    (unplaced-cid state slot) (grid/place state :cues (->slot slot) (unplaced-cid state slot))
    :else (with-cue state slot {})))

(defn assoc-cue-in
  "(assoc-in state path v), path ks inside the cue at slot, placed there
   first (ensure-placed) while the slot is empty."
  [state slot ks v]
  (let [state (ensure-placed state slot)]
    (assoc-in state (apply cue-path state slot ks) v)))

(defn update-cue-in
  "(apply update-in state path f args), path ks inside the cue at slot,
   placed there first (ensure-placed) while the slot is empty."
  [state slot ks f & args]
  (let [state (ensure-placed state slot)]
    (apply update-in state (apply cue-path state slot ks) f args)))

(defn file-cue-in
  "What files (a project's {member data}) hold at ks inside the cue saved at
   slot, through project-metadata.edn's layout."
  [files slot & ks]
  (when-let [id (get-in files ["project-metadata.edn" :grid :cues slot])]
    (get-in files (into ["content.edn" :chains :cue-chains id] ks))))

(defn fk
  "The key of the effect cell a test placed at [col row]: [:fx (fid col row)]."
  [col row]
  (grid/fx-key (fid col row)))

(defn fxk
  "The key a test names an effect cell by: a slot is fk's, anything else
   itself."
  [x]
  (if (grid/slot? x) (let [[col row] x] (fk col row)) x))

(defn with-fx
  "state with chain the effect cell at slot (->slot): the cell there keeps
   its id, an empty slot gets its fid."
  [state slot chain]
  (let [[col row :as slot] (->slot slot)
        id (or (grid/id-at state :effects slot) (fid col row))]
    (-> state
        (assoc-in [:chains :effect-chains id] chain)
        (grid/place :effects slot id))))

(defn with-fxs
  "state with each chain of cells ({[col row] chain}) at its slot (with-fx)."
  [state cells]
  (reduce-kv with-fx state cells))

(defn set-fxs
  "state with its effect cells replaced by cells ({[col row] chain})."
  [state cells]
  (with-fxs (-> state (assoc-in [:chains :effect-chains] {}) (assoc-in [:grid :effects] {})) cells))

(defn fx-key-at
  "The key of the effect cell at slot in state, or nil."
  [state slot]
  (grid/key-at state :effects slot))

(defn fx-slots
  "x with each effect key in it ([:fx id]) that state places replaced by its
   slot: what a test compares by where a cell sits."
  [state x]
  (cwalk/postwalk #(or (when (grid/fx-key? %) (grid/slot-of state %)) %) x))

(defn without-fx
  "state without the effect cell at slot: its chain and its slot, nothing
   else (what names it still does)."
  [state slot]
  (if-let [id (grid/id-at state :effects slot)]
    (-> state
        (update-in [:chains :effect-chains] dissoc id)
        (update-in [:grid :effects] dissoc slot))
    state))

(defn fx-at
  "The effect cell a key names, or the one at slot (->slot), or nil."
  [state slot]
  (if (and (grid/fx-key? slot) (grid/chain state slot))
    (grid/chain state slot)
    (grid/chain-at state :effects (->slot slot))))

(defn fx-path
  "The path of the effect cell at slot (or a key), then ks: the cell placed
   there, or a test's literal cell under the slot's fid placed nowhere (a
   saved content.edn); for an empty slot a path that holds nothing."
  [state slot & ks]
  (if-let [k (if (and (grid/fx-key? slot) (grid/chain state slot))
               slot
               (grid/key-at state :effects (->slot slot)))]
    (apply grid/path k ks)
    (let [[col row] (->slot slot)
          id (fid col row)]
      (into [:chains :effect-chains (if (some? (get-in state [:chains :effect-chains id])) id ::empty)] ks))))

(defn assoc-fx-in
  "(assoc-in state path v), path ks inside the effect cell at slot, placed
   there first while the slot is empty."
  [state slot ks v]
  (let [state (cond-> state (nil? (fx-at state slot)) (with-fx slot {:items [] :active? false}))]
    (assoc-in state (apply fx-path state slot ks) v)))

(defn update-fx-in
  "(apply update-in state path f args), path ks inside the effect cell at
   slot, placed there first while the slot is empty."
  [state slot ks f & args]
  (let [state (cond-> state (nil? (fx-at state slot)) (with-fx slot {:items [] :active? false}))]
    (apply update-in state (apply fx-path state slot ks) f args)))
