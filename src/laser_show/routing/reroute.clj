(ns laser-show.routing.reroute
  "Reroute, the model; zone-remap is its stage. Pure. One effect, :reroute,
   a fixed {from to} table of refs, on a cue's :reroutes or an effects
   cell."
  (:require [laser-show.common.util :as u]
            [laser-show.routing.zone-remap :as zone-remap]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def parameters
  "The :reroute effect's parameters: its {from to} table of refs, which no
   modulator or keyframe animation changes."
  [{:key :table :label "Reroute" :type :ref-table :default {} :modulatable? false}])

(defn edit-table
  "table (a Reroute's, {} when not a map) after one editor edit: {:op :from}
   moves a row's from, {:op :to} its to, {:op :remove}, {:op :add :refs};
   anything else, or a row it hasn't, changes nothing."
  [table {:keys [op from put refs]}]
  (let [table (if (map? table) table {})]
    (case op
      :from (if (and (contains? table from) (not (contains? table put)))
              (assoc (dissoc table from) put (get table from))
              table)
      :to (if (contains? table from) (assoc table from put) table)
      :remove (dissoc table from)
      :add (if-let [free (u/seek #(not (contains? table %)) refs)]
             (assoc table free free)
             table)
      table)))

(defn instance
  "A new Reroute, as an effect instance (no :id yet): an empty table."
  []
  {:effect-id :reroute
   :enabled? true
   :params (u/map-into :key :default parameters)})

(defn stage-index
  "Where a cue's first Reroute is among items (its :reroutes): the
   index the Reroute chip and window edit, or nil."
  [items]
  (u/index-where #(= :reroute (:effect-id %)) items))

(defn reach
  "Every ref a Reroute can send content to: the to of each entry of its
   :table that moves a picture, over every ref."
  [params]
  (into [] (distinct) (vals (zone-remap/table-moves (:table params) any?))))

(def zone-stage-ids
  "The zone-stage effects' ids, a Reroute's (what the show lock counts as a
   Reroute edit, events.show-lock)."
  #{:reroute})
