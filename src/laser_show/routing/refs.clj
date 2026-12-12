(ns laser-show.routing.refs
  "Every place a zone-group id can be stored, in one table: which cues name a
   group, and re-pointing or clearing every reference at once.

   The places (ref-places):
   - a cue's :target (zones plan Z4), and a show's ([:chains :shows], a
     timeline cue map, rewritten as a cue);
   - the :target of every item and group, recursively (cue chain items,
     timeline clips and group clips), and of every timeline track and folder,
     a ref inside a union too;
   - the preview's [:config :preview :grid-cells i :target];
   - the grid's column defaults, [:grid :column-targets col], and the
     show's, [:config :default-target] (Z4);
   - the zone-stage effects' own fields (Z5, Z6, Reroute), on a cue
     (:zone-patterns) and in an effect cell (:items, through its groups):
     each stored parameter map's places (:zones), source (:from), lit
     steps (:steps) and a Reroute's :table, its keys and its values, the
     keyframes' too, on or off (pattern-ref-sites).

   Membership lists (a projector's or virtual projector's :zone-groups) are
   not places: they say which lasers are in a group, not where content goes.
   Nothing here touches them.

   Rewrites keep the identity of everything they don't change, so a state
   where nothing names the old id comes back identical?."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-patterns :as zone-patterns]))

(defn- replaced
  [smap id]
  (if (and (some? id) (contains? smap id))
    [true (get smap id)]
    [false id]))

(defn- rewrite-target
  [t smap]
  (let [refs (targets/target-refs t)]
    (if (some #(and (some? %) (contains? smap %)) refs)
      (targets/normalize-target (keep #(if (contains? smap %) (get smap %) %) refs))
      t)))

(defn- rewrite-target-key
  [m k smap]
  (if (contains? m k)
    (let [old (get m k)
          new (rewrite-target old smap)]
      (cond
        (identical? old new) m
        (nil? new) (dissoc m k)
        :else (assoc m k new)))
    m))

(declare rewrite-nodes)

(defn- rewrite-node
  [node smap]
  (-> node
      (rewrite-target-key :target smap)
      (u/update-same :items #(rewrite-nodes % smap))))

(defn- rewrite-nodes [nodes smap]
  (u/mapv-same #(rewrite-node % smap) nodes))

(defn- node-refs [node]
  (concat (targets/target-refs (:target node))
          (mapcat node-refs (:items node))))

(def ^:private pattern-tokens
  #{:lane/lasers :any})

(defn- pattern-ref? [x]
  (and (keyword? x) (not (contains? pattern-tokens x))))

(defn- pattern-params
  [items]
  (letfn [(walk [prefix items]
            (when (sequential? items)
              (mapcat (fn [i item]
                        (let [at (conj prefix i)]
                          (cond
                            (not (map? item)) nil
                            (chains/group? item) (walk (conj at :items) (:items item))
                            (contains? zone-patterns/zone-stage-ids (:effect-id item))
                            (concat
                             (when (map? (:params item)) [[(conj at :params) (:params item)]])
                             (let [kfs (get-in item [:keyframe-modulator :keyframes])]
                               (when (sequential? kfs)
                                 (keep-indexed (fn [k kf]
                                                 (when (and (map? kf) (map? (:params kf)))
                                                   [(into at [:keyframe-modulator :keyframes k :params]) (:params kf)]))
                                               kfs))))
                            :else nil)))
                      (range) items)))]
    (vec (walk [] items))))

(defn- param-sites
  [{:keys [zones from steps table]}]
  (concat
   (when (map? table)
     (mapcat (fn [[f t]]
               (when (pattern-ref? f)
                 (cons {:path [:table f] :role :table-from :ref f}
                       (when (pattern-ref? t) [{:path [:table f] :role :table-to :ref t}]))))
             table))
   (when (sequential? zones)
     (keep-indexed (fn [i r] (when (pattern-ref? r) {:path [:zones i] :role :lane :ref r})) zones))
   (when (pattern-ref? from)
     [{:path [:from] :role :source :ref from}])
   (when (sequential? steps)
     (apply concat (keep-indexed (fn [s step]
                                   (when (sequential? step)
                                     (keep-indexed (fn [j r] (when (pattern-ref? r) {:path [:steps s j] :role :lit :ref r})) step)))
                                 steps)))))

(defn- pattern-ref-sites
  [items]
  (into []
        (mapcat (fn [[path params]] (map #(update % :path (partial into path)) (param-sites params))))
        (pattern-params items)))

(defn- pattern-refs
  [items]
  (into #{} (map :ref) (pattern-ref-sites items)))

(defn- re-pointed
  [replacements ref]
  (if (and (pattern-ref? ref) (contains? replacements ref))
    (let [new (get replacements ref)]
      (if (nil? new) ::cleared new))
    ref))

(defn- moves? [replacements ref]
  (and (pattern-ref? ref) (contains? replacements ref) (not= ref (get replacements ref))))

(defn- in-form
  [coll xs]
  (if (vector? coll) (vec xs) (apply list xs)))

(defn- same-elements-or
  [coll xs]
  (if (and (= (count coll) (count xs)) (every? true? (map identical? coll xs)))
    coll
    (in-form coll xs)))

(defn- each-ref-once
  [xs]
  (let [seen (volatile! #{})]
    (filterv #(or (not (pattern-ref? %))
                  (when-not (contains? @seen %) (vswap! seen conj %)))
             xs)))

(defn- re-pointed-seq
  [xs replacements]
  (if (some #(moves? replacements %) xs)
    (same-elements-or xs (each-ref-once (remove #{::cleared} (map #(re-pointed replacements %) xs))))
    xs))

(defn- rewrite-table
  [table replacements]
  (if (and (map? table) (some (fn [[f t]] (or (moves? replacements f) (moves? replacements t))) table))
    (let [{renamed true kept false} (group-by #(moves? replacements (key %)) table)
          moved? (fn [[f t]] (or (moves? replacements f) (moves? replacements t)))
          entry (fn [[f t]] [(re-pointed replacements f) (re-pointed replacements t)])
          keep? (fn [e [f t]] (not (or (= ::cleared f) (= ::cleared t) (and (moved? e) (= f t)))))
          table' (into {} (keep (fn [e] (let [e' (entry e)] (when (keep? e e') e')))) kept)]
      (reduce (fn [acc e] (let [[f t :as e'] (entry e)] (if (or (contains? acc f) (not (keep? e e'))) acc (assoc acc f t))))
              table'
              (sort-by key renamed)))
    table))

(defn- rewrite-params
  [params replacements]
  (let [{:keys [zones steps from table]} params
        table' (rewrite-table table replacements)
        zones' (if (sequential? zones) (re-pointed-seq zones replacements) zones)
        rank (when-not (identical? zones zones')
               (zipmap (filter pattern-ref? zones') (range)))
        step' (fn [step]
                (if (sequential? step)
                  (let [s (re-pointed-seq step replacements)]
                    (if rank (same-elements-or step (sort-by #(get rank % Long/MAX_VALUE) s)) s))
                  step))
        steps' (if (sequential? steps) (same-elements-or steps (map step' steps)) steps)
        from' (re-pointed replacements from)]
    (cond-> params
      (not (identical? table table')) (assoc :table table')
      (not (identical? zones zones')) (assoc :zones zones')
      (not (identical? steps steps')) (assoc :steps steps')
      (= ::cleared from') (dissoc :from)
      (not (or (= ::cleared from') (identical? from from'))) (assoc :from from'))))

(defn- assoc-at
  [coll k v]
  (if (or (map? coll) (vector? coll))
    (assoc coll k v)
    (apply list (assoc (vec coll) k v))))

(defn- assoc-path [coll [k & ks] v]
  (if ks
    (assoc-at coll k (assoc-path (if (or (map? coll) (vector? coll)) (get coll k) (nth coll k)) ks v))
    (assoc-at coll k v)))

(defn- map-pattern-refs
  [items replacements]
  (if (empty? replacements)
    items
    (reduce (fn [items [path params]]
              (let [params' (rewrite-params params replacements)]
                (if (identical? params params') items (assoc-path items path params'))))
            items
            (pattern-params items))))

(defn cue-refs
  "The set of refs cue's own data names in any place, its zone patterns'
   too. A cue with no target of its own names :all, as the routing falls
   back to it when its column and the show set none. (What a cue can draw
   to, its column's and the show's defaults included, is
   routing.targets/cue-refs.)"
  [cue]
  (let [own (targets/target-refs (:target cue))]
    (into (if (seq own) (set own) #{:all})
          (remove nil?)
          (concat (mapcat node-refs (:items cue))
                  (mapcat node-refs (:tracks cue))
                  (pattern-refs (:zone-patterns cue))))))

(defn cues-using
  "The sorted set of grid cells [col row] whose cue names ref, from
   cue-chains ([:chains :cue-chains]). Effect cells and the preview are not
   cues, so they never count."
  [cue-chains ref]
  (into (sorted-set)
        (keep (fn [[cell cue]]
                (when (and cue (contains? (cue-refs cue) ref)) cell)))
        cue-chains))

(defn effect-cells-using
  "The sorted set of effect cells [col row] whose zone patterns store ref,
   from effect-chains ([:chains :effect-chains]): cues-using's effects grid."
  [effect-chains ref]
  (into (sorted-set)
        (keep (fn [[cell chain]]
                (when (and (map? chain) (contains? (pattern-refs (:items chain)) ref)) cell)))
        effect-chains))

(defn- ref-usage
  [owners cue-chains effect-chains shows]
  (let [add (fn [usage k cell refs]
              (reduce (fn [usage ref] (update usage ref #(update (or % owners) k conj cell))) usage refs))
        cue-owners (fn [k]
                     (fn [usage id cue] (if (map? cue) (add usage k id (cue-refs cue)) usage)))
        usage (reduce-kv (cue-owners :cues) {} cue-chains)
        usage (reduce-kv (cue-owners :shows) usage shows)]
    (reduce-kv (fn [usage cell chain] (if (map? chain) (add usage :effect-cells cell (pattern-refs (:items chain))) usage))
               usage
               effect-chains)))

(defn shows-using
  "The sorted set of show ids whose show names ref, from shows ([:chains
   :shows] {id show}): cues-using's show library."
  [shows ref]
  (into (sorted-set)
        (keep (fn [[id show]]
                (when (and (map? show) (contains? (cue-refs show) ref)) id)))
        shows))

(defn chain-ref-usage
  "Who stores each ref in the show's two grids: {ref {:cues #{[col row] …}
   :effect-cells #{[col row] …}}}, sorted sets, both there for every ref
   named; a cue's refs are cue-refs' (its implicit All too), an effect
   cell's its zone patterns'. Every literal reference, whether or not
   anything draws there now: the zone catalogue and the rig report read it.
   Given shows ([:chains :shows]) too, each entry has :shows #{id …} as
   well, a show's refs as a cue's."
  ([cue-chains effect-chains]
   (ref-usage {:cues (sorted-set) :effect-cells (sorted-set)} cue-chains effect-chains nil))
  ([cue-chains effect-chains shows]
   (ref-usage {:cues (sorted-set) :effect-cells (sorted-set) :shows (sorted-set)} cue-chains effect-chains shows)))

(defn- rewrite-cue [cue smap]
  (-> cue
      (rewrite-target-key :target smap)
      (u/update-same :items #(rewrite-nodes % smap))
      (u/update-same :tracks #(rewrite-nodes % smap))
      (u/update-same :zone-patterns #(map-pattern-refs % smap))))

(defn- update-in-same [m path f]
  (if (seq path)
    (u/update-same m (first path) #(update-in-same % (rest path) f))
    (f m)))

(def ref-places
  "Every place a zone-group id is stored: {:kind :replace}, where :replace
   is (fn [state smap] state') and keeps state identical? when nothing
   changes. Later phases add their places here. A cue's zone patterns are
   the cue's (:cue-chains), an effect cell's its cell's (:effect-chains);
   a show (a timeline cue map, [:chains :shows]) is rewritten as a cue."
  [{:kind :cue-chains
    :replace (fn [state smap]
               (update-in-same state [:chains :cue-chains]
                               #(u/update-vals-same % (fn [cue] (when cue (rewrite-cue cue smap))))))}
   {:kind :shows
    :replace (fn [state smap]
               (update-in-same state [:chains :shows]
                               #(u/update-vals-same % (fn [show] (when show (rewrite-cue show smap))))))}
   {:kind :effect-chains
    :replace (fn [state smap]
               (update-in-same state [:chains :effect-chains]
                               #(u/update-vals-same % (fn [cell] (if (map? cell) (u/update-same cell :items (fn [items] (map-pattern-refs items smap))) cell)))))}
   {:kind :preview-cells
    :replace (fn [state smap]
               (update-in-same state [:config :preview :grid-cells]
                               (fn [cells]
                                 (u/mapv-same (fn [cell]
                                              (let [[found? new] (replaced smap (get cell :target))]
                                                (if (and found? (contains? cell :target)) (assoc cell :target new) cell)))
                                            cells))))}
   {:kind :column-targets
    :replace (fn [state smap]
               (update-in-same state [:grid]
                               #(if (map? %) (u/update-same % :column-targets (fn [cols] (reduce-kv (fn [acc col _] (rewrite-target-key acc col smap)) cols cols))) %)))}
   {:kind :default-target
    :replace (fn [state smap]
               (update-in-same state [:config]
                               #(if (map? %) (u/update-same % :default-target (fn [t] (rewrite-target t smap))) %)))}])

(defn replace-refs
  "Re-point every reference to a zone group in state, by smap {old new}.
   A nil new clears it: the ref leaves a target (a union keeps its other
   refs; with none left the key goes and the level inherits), a column
   default goes, the show default is none (All); a preview
   cell shows the master view (nil); a zone pattern drops it from its
   places and steps, and a source of it goes; a Reroute drops every entry
   naming it, and an entry renamed onto a key its table has goes, the
   existing one wins (map-pattern-refs).
   Membership lists are left alone. Returns state itself (identical?) when
   nothing names an old id."
  [state smap]
  (if (empty? smap)
    state
    (reduce (fn [s {:keys [replace]}] (replace s smap)) state ref-places)))
