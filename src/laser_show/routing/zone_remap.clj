(ns laser-show.routing.zone-remap
  "The zone stage: a cue's frames by key move between places by a Reroute's
   table, before the point effects. Pure. Each key maps to another; frames
   landing on one key join in old-key order, each object once; no point or
   colour changes."
  (:require [laser-show.animation.frames :as frames]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.targets :as targets]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- join
  [fs]
  (let [once (reduce (fn [acc f] (if (some #(identical? % f) acc) acc (conj acc f))) [] fs)]
    (if (= 1 (count once))
      (first once)
      (frames/concatenate-frames once))))

(defn- rekey
  [frames f]
  (let [moves (mapv (fn [[k frame]] [k (f k) frame]) frames)]
    (if (every? (fn [[k k']] (= k k')) moves)
      frames
      (reduce-kv (fn [acc k' entries]
                   (if-let [frame (join (map #(nth % 2) (sort-by (comp compose/key-order first) entries)))]
                     (assoc acc k' frame)
                     acc))
                 {}
                 (group-by second (filterv #(some? (nth % 1)) moves))))))

(defn rekey-item-points
  "The routing's :item-points ([[item-id {key points}] …], an edited cue's) after the
   key function f: each item's points under the keys its frames went to, so
   an editor's \"Most points\" still finds the item's laser."
  [item-points f]
  (when item-points
    (mapv (fn [[id by-key]]
            [id (reduce-kv (fn [m k n] (if-let [k' (f k)] (update m k' (fnil + 0) n) m)) {} by-key)])
          item-points)))

(defn- ref-table-fn
  [table]
  (fn [k]
    (let [refs (targets/key-refs k)]
      (if (some #(contains? table %) refs)
        (targets/normalize-target (map #(get table % %) refs))
        k))))

(defn routing-ctx
  "What the stage reads of a tick's routing (routing.rig/routing), the rig
   alone: {:known? (a ref a table may name: any ref the rig
   knows)}."
  [routing]
  (let [refs (:refs routing)]
    {:known? #(contains? refs %)}))

(defn table-moves
  "{from to} of a Reroute :table's entries that move a picture, both in
   known?; {} for a table that isn't a map."
  [table known?]
  (if (map? table)
    (into {} (filter (fn [[from to]] (and (keyword? from) (keyword? to) (not= from to) (known? from) (known? to)))) table)
    {}))

(defn run-reroute
  "{:frames :f} of a Reroute on frames at ctx: each frame whose
   literal key holds a from moves under the mapped key; :f nil, and frames
   itself, when nothing moved."
  [frames params ctx]
  (let [table (table-moves (:table params) (:known? ctx))
        f (when (and (seq table) (seq frames)) (ref-table-fn table))
        out (if f (rekey frames f) frames)]
    {:frames out
     :f (when-not (identical? out frames) f)}))
