(ns laser-show.routing.refs
  "Every place a zone-group id is stored (ref-places): cue, item, track and
   show targets, a cue's target steps, the preview's cells, the column and show defaults, and the
   zone-stage effects' fields; not membership lists. Rewrites keep the
   identity of everything they don't change."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.reroute :as reroute]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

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

(defn- stored-ref? [x]
  (keyword? x))

(defn- stage-params
  [items]
  (letfn [(walk [prefix items]
            (when (sequential? items)
              (mapcat (fn [i item]
                        (let [at (conj prefix i)]
                          (cond
                            (not (map? item)) nil
                            (chains/group? item) (walk (conj at :items) (:items item))
                            (contains? reroute/zone-stage-ids (:effect-id item))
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

(defn- table-refs
  [{:keys [table]}]
  (when (map? table)
    (mapcat (fn [[f t]]
              (when (stored-ref? f)
                (cons f (when (stored-ref? t) [t]))))
            table)))

(defn- stage-refs
  [items]
  (into #{} (mapcat (comp table-refs second)) (stage-params items)))

(defn- re-pointed
  [replacements ref]
  (if (and (stored-ref? ref) (contains? replacements ref))
    (let [new (get replacements ref)]
      (if (nil? new) ::cleared new))
    ref))

(defn- moves? [replacements ref]
  (and (stored-ref? ref) (contains? replacements ref) (not= ref (get replacements ref))))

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
    (filterv #(or (not (stored-ref? %))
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

(defn- rewrite-rows-and-steps
  [params replacements]
  (let [rows (:rows params)
        steps (:steps params)
        rows' (if (sequential? rows) (re-pointed-seq rows replacements) rows)
        rank (when-not (identical? rows rows')
               (zipmap (filter stored-ref? rows') (range)))
        step' (fn [step]
                (if (sequential? step)
                  (let [s (re-pointed-seq step replacements)]
                    (if rank (same-elements-or step (sort-by #(get rank % Long/MAX_VALUE) s)) s))
                  step))
        steps' (if (sequential? steps) (same-elements-or steps (map step' steps)) steps)]
    (cond-> params
      (not (identical? rows rows')) (assoc :rows rows')
      (not (identical? steps steps')) (assoc :steps steps'))))

(defn- rewrite-params
  [params replacements]
  (let [table (:table params)
        table' (rewrite-table table replacements)]
    (cond-> params
      (not (identical? table table')) (assoc :table table'))))

(defn- rewrite-target-steps
  [cue replacements]
  (if (and (targets/cue-steps cue) (seq replacements))
    (u/update-same cue :target-steps #(rewrite-rows-and-steps % replacements))
    cue))

(defn- target-steps-refs
  [{:keys [rows steps]}]
  (filter stored-ref? (concat (when (sequential? rows) rows)
                               (when (sequential? steps) (mapcat #(when (sequential? %) %) steps)))))

(defn- assoc-at
  [coll k v]
  (if (or (map? coll) (vector? coll))
    (assoc coll k v)
    (apply list (assoc (vec coll) k v))))

(defn- assoc-path [coll [k & ks] v]
  (if ks
    (assoc-at coll k (assoc-path (if (or (map? coll) (vector? coll)) (get coll k) (nth coll k)) ks v))
    (assoc-at coll k v)))

(defn- map-stage-refs
  [items replacements]
  (if (empty? replacements)
    items
    (reduce (fn [items [path params]]
              (let [params' (rewrite-params params replacements)]
                (if (identical? params params') items (assoc-path items path params'))))
            items
            (stage-params items))))

(defn cue-refs
  "The set of refs cue's own data names, its target steps' and Reroutes'
   too; :all for a cue with neither a target nor steps of its own
   (targets/cue-refs is where it can draw)."
  [cue]
  (let [own (concat (targets/target-refs (:target cue)) (target-steps-refs (targets/cue-steps cue)))]
    (into (if (seq own) (set own) #{:all})
          (remove nil?)
          (concat (mapcat node-refs (:items cue))
                  (mapcat node-refs (:tracks cue))
                  (stage-refs (:reroutes cue))))))

(defn cues-using
  "The sorted set of slots [col row] whose cue names ref: cue-chains {id cue}
   placed by layout {[col row] id}. Effect cells and the preview are not
   cues, so they never count."
  [cue-chains layout ref]
  (into (sorted-set)
        (keep (fn [[slot id]]
                (let [cue (get cue-chains id)]
                  (when (and cue (contains? (cue-refs cue) ref)) slot))))
        layout))

(defn effect-cells-using
  "The sorted set of slots [col row] whose effect cell's Reroutes store ref:
   effect-chains {id chain} placed by layout, cues-using's effects grid."
  [effect-chains layout ref]
  (into (sorted-set)
        (keep (fn [[slot id]]
                (let [chain (get effect-chains id)]
                  (when (and (map? chain) (contains? (stage-refs (:items chain)) ref)) slot))))
        layout))

(defn- ref-usage
  [owners cue-chains effect-chains shows]
  (let [add (fn [usage k cell refs]
              (reduce (fn [usage ref] (update usage ref #(update (or % owners) k conj cell))) usage refs))
        cue-owners (fn [k]
                     (fn [usage id cue] (if (map? cue) (add usage k id (cue-refs cue)) usage)))
        usage (reduce-kv (cue-owners :cues) {} cue-chains)
        usage (reduce-kv (cue-owners :shows) usage shows)]
    (reduce-kv (fn [usage cell chain] (if (map? chain) (add usage :effect-cells cell (stage-refs (:items chain))) usage))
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
  "{ref {:cues #{cell} :effect-cells #{cell}}} (and :shows #{id} given shows):
   every literal reference in the show's two grids, whether or not it draws."
  ([cue-chains effect-chains]
   (ref-usage {:cues (sorted-set) :effect-cells (sorted-set)} cue-chains effect-chains nil))
  ([cue-chains effect-chains shows]
   (ref-usage {:cues (sorted-set) :effect-cells (sorted-set) :shows (sorted-set)} cue-chains effect-chains shows)))

(defn- rewrite-cue [cue smap]
  (-> cue
      (rewrite-target-key :target smap)
      (u/update-same :items #(rewrite-nodes % smap))
      (u/update-same :tracks #(rewrite-nodes % smap))
      (u/update-same :reroutes #(map-stage-refs % smap))
      (rewrite-target-steps smap)))

(defn- update-in-same [m path f]
  (if (seq path)
    (u/update-same m (first path) #(update-in-same % (rest path) f))
    (f m)))

(def ref-places
  "Every place a zone-group id is stored: [{:kind :replace}], :replace (fn
   [state smap] state'), identical? when nothing changes."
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
                               #(u/update-vals-same % (fn [cell] (if (map? cell) (u/update-same cell :items (fn [items] (map-stage-refs items smap))) cell)))))}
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
  "state with every reference to a zone group re-pointed by smap {old new};
   a nil new clears it (a level then inherits). Membership lists stay;
   state itself (identical?) when nothing names an old id."
  [state smap]
  (if (empty? smap)
    state
    (reduce (fn [s {:keys [replace]}] (replace s smap)) state ref-places)))
