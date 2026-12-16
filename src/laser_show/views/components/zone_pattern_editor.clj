(ns laser-show.views.components.zone-pattern-editor
  "Reroute in the editors: the Reroute chip in both cue editors' footers, an effects
   cell's Reroute line and a Reroute's editor. What they say comes from pure fns
   (reroute-cell-tooltip)."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.views.components.parameter-controls :as param-controls]))

(defn- enabled
  [reroute]
  (when (and (map? reroute) (not (false? (:enabled? reroute)))) reroute))

(defn- reroute-text
  [params names]
  (let [say #(targets/ref-name names %)
        moves (sort-by first (for [[from to] (zone-remap/table-moves (:table params) #(contains? (:groups names) %))]
                               [(say from) (say to)]))]
    (if (seq moves)
      (str/join ", " (map (fn [[from to]] (str from " → " to)) moves))
      "nothing")))

(defn- reroute-chip-text
  [reroute names]
  (if-let [{:keys [params]} (enabled reroute)]
    (reroute-text params names)
    "None"))

(defn reroute-cell-tooltip
  "An effects cell's Reroute line: \"Reroute: Left → Odd, Right → Even\", the entries
   that move a picture by their from refs' names; \"Reroute: nothing\" for none."
  [params names]
  (str "Reroute: " (reroute-text params names)))

(defn reroute-visual
  "A Reroute's editor (the :reroute renderer): what it does, then its table
   (parameter-controls' :ref-table rows). Props: the custom renderer's
   :current-params :params-map :on-change-event."
  [{:keys [current-params params-map on-change-event]}]
  {:fx/type :v-box
   :id "reroute-visual"
   :spacing 8
   :children [{:fx/type :label
               :text "Each row moves a picture drawn into its left place to its right place.\nA picture drawn anywhere else stays where it is."
               :style-class ["label-hint"]}
              {:fx/type param-controls/param-control
               :param-key :table
               :param-spec (get params-map :table)
               :current-value (:table current-params)
               :on-change-event on-change-event
               :label-width param-controls/default-label-width}]})

(defn reroute-field
  "\"Reroute:\" and its chip: None or what the cue's Reroute moves; a click opens it, or
   adds one first (:zone-patterns/add-cue-reroute)."
  [{:keys [fx/context cue-key]}]
  (let [reroute (:effect (fx/sub-ctx context routing-subs/cue-reroute cue-key))
        names (fx/sub-ctx context routing-subs/names-ctx)]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children [{:fx/type :label :text "Reroute:" :min-width :use-pref-size :style-class ["label" "target-field-label"]}
                {:fx/type :button
                 :id "cue-reroute-chip"
                 :text (reroute-chip-text reroute names)
                 :focus-traversable false
                 :min-width :use-pref-size
                 :style-class (cond-> ["button" "target-chip" "reroute-chip"] (nil? (enabled reroute)) (conj "reroute-chip-none"))
                 :tooltip {:fx/type :tooltip
                           :text (cond
                                   (enabled reroute) (str (reroute-cell-tooltip (:params reroute) names) ". Click to edit it.")
                                   reroute "The cue's Reroute is off: its pictures stay in the places they're drawn into. Click to edit it."
                                   :else "No Reroute: the cue's pictures stay in the places they're drawn into. Click to add one.")}
                 :on-action (if reroute
                              {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key cue-key}}
                              {:event/type :zone-patterns/add-cue-reroute :cue-key cue-key})}]}))
