(ns laser-show.animation.chains
  "Chains: vectors of items, each a leaf (any map without :type :group) or a
   group {:type :group :items [...] :enabled? bool}, nested up to
   max-nesting-depth. Items are identified by their :id uuid; paths look like
   [1 :items 0]; a disabled item or group is skipped when flattened."
  (:require [clojure.walk :as cwalk]))

(defn group?
  "Check if an item is a group (contains nested items).
   Groups have {:type :group :items [...]}."
  [item]
  (= :group (:type item)))

(defn item-enabled?
  "Check if an item is enabled.
   Returns true if :enabled? is true or missing (default enabled)."
  [item]
  (:enabled? item true))

(def max-nesting-depth
  "Maximum allowed nesting depth for groups (0 = flat, 3 = up to 3 levels)."
  3)

(defn nesting-depth
  "Calculate the maximum nesting depth of a chain.
   Returns 0 for flat chains, 1 for one level of groups, etc."
  [items]
  (if (empty? items)
    0
    (apply max
           (map (fn [item]
                  (if (group? item)
                    (inc (nesting-depth (:items item [])))
                    0))
                items))))

(defn- conj-leaves!
  [acc items]
  (reduce (fn [acc item]
            (cond
              (not (:enabled? item true)) acc
              (group? item) (conj-leaves! acc (:items item []))
              :else (conj! acc item)))
          acc
          items))

(defn flatten-chain
  "The chain's enabled leaf items, in order, skipping every item of a
   disabled group. Eager: it runs per frame per chain."
  [items]
  (persistent! (conj-leaves! (transient []) items)))

(defn get-item-at-path
  "Get an item from a chain at the given path.
   Path is a vector like [1 :items 0].
   
   Returns: Item at path, or nil if not found"
  [items path]
  (get-in (vec items) (vec path)))

(defn find-path-by-id
  "Find the path to an item with the given ID in a chain.
   Returns nil if not found.
   
   Returns: Path vector like [1 :items 0] or nil if not found"
  ([items id] (find-path-by-id items id []))
  ([items id prefix]
   (reduce
    (fn [_ idx]
      (let [item (nth items idx)
            path (conj prefix idx)]
        (cond
          (= id (:id item))
          (reduced path)

          (group? item)
          (if-let [found (find-path-by-id (:items item []) id (conj path :items))]
            (reduced found)
            nil)

          :else nil)))
    nil
    (range (count items)))))

(defn collect-all-ids
  "Collect all item IDs in a chain in document order, recursively including groups.
  
  Returns: Vector of UUIDs in document order (for indexOf operations)"
  ([items] (collect-all-ids items []))
  ([items acc]
   (reduce
    (fn [acc item]
      (let [with-current (if (:id item) (conj acc (:id item)) acc)]
        (if (group? item)
          (collect-all-ids (:items item []) with-current)
          with-current)))
    acc
    items)))

(defn collect-descendant-ids
  "The set of ids of every item under group, at any depth (not the group's
   own); nil when item isn't a group."
  [group]
  (when (group? group)
    (reduce
     (fn [ids item]
       (let [with-item (if (:id item) (conj ids (:id item)) ids)]
         (if (group? item)
           (into with-item (collect-descendant-ids item))
           with-item)))
     #{}
     (:items group []))))

(defn count-items-recursive
  "Count total leaf items in a chain, including those inside groups."
  [items]
  (reduce
   (fn [acc item]
     (if (group? item)
       (+ acc (count-items-recursive (:items item [])))
       (inc acc)))
   0
   items))

(defn stored-effect-content
  "{:has-content? :leaves} of an effects cell's saved items: content when it
   holds anything (an empty group counts), and every :effect-id map in groups'
   :items, in order, enabled or not. What plays is flatten-chain's."
  [items]
  (letfn [(leaves [items]
            (mapcat #(cond
                       (group? %) (leaves (:items % []))
                       (some? (:effect-id %)) [%])
                    items))]
    {:has-content? (boolean (seq items))
     :leaves (vec (leaves items))}))

(defn create-group
  "A new group of items; opts may give :name, :enabled? and :collapsed?."
  ([items] (create-group items {}))
  ([items {:keys [name enabled? collapsed?]
           :or {name "New Group" enabled? true collapsed? false}}]
   {:type :group
    :id (random-uuid)
    :name name
    :items (vec items)
    :enabled? enabled?
    :collapsed? collapsed?}))

(defn ensure-item-fields
  "item with an :id (a new uuid) and :enabled? true when it has none: what
   adding an item to a chain gives it."
  [item]
  (cond-> item
    (not (contains? item :id)) (assoc :id (random-uuid))
    (not (contains? item :enabled?)) (assoc :enabled? true)))

(defn fresh-ids
  "x with a new uuid for every uuid that is the :id of a map inside it,
   wherever that uuid appears in x (a clip's :track-id follows its track); a
   uuid not defined inside x stays. x itself when nothing in it has one."
  [x]
  (let [renames (reduce (fn [m node]
                          (let [id (when (map? node) (:id node))]
                            (if (and (uuid? id) (not (contains? m id)))
                              (assoc m id (random-uuid))
                              m)))
                        {}
                        (tree-seq coll? seq x))]
    (if (empty? renames)
      x
      (cwalk/postwalk #(if (uuid? %) (get renames % %) %) x))))

(defn- with-uuid
  [item]
  (cond-> item (not (uuid? (:id item))) (assoc :id (random-uuid))))

(defn deep-copy-item
  "item with new uuids for it and everything inside it, references among
   them kept (fresh-ids): what a paste gives."
  [item]
  (fresh-ids (with-uuid item)))

(defn deep-copy-items
  "Deep copy multiple items, as deep-copy-item does each; a reference from
   one to another follows it.
   
   Returns: Vector of copied items with fresh UUIDs"
  [items]
  (fresh-ids (mapv with-uuid items)))

(defn sole-selected
  "[path item] of the item selected-ids names in items, or nil unless
   exactly one id is selected and items holds it."
  [items selected-ids]
  (when (= 1 (count selected-ids))
    (when-let [path (find-path-by-id items (first selected-ids))]
      [path (get-item-at-path items path)])))
