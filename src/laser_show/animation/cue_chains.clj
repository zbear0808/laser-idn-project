(ns laser-show.animation.cue-chains
  "Cue chains: a cue's presets, drawn one after another, each with its own
   :params and :effects, in groups, each enabled or not:
   {:items [{:type :preset :id uuid :preset-id :circle :params {} :effects []
             :enabled? true}
            {:type :group :id uuid :name \"…\" :items [...] :effects [] :enabled? true}]}"
  (:require
   [clojure.string :as str]
   [laser-show.animation.chains :as chains]
   [laser-show.animation.presets :as presets]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn create-preset-instance
  "A new instance of preset-id with its default params and no effects; opts
   may give :params, :effects and :enabled?. It has no :target, so it goes
   where its group, track, cue, column or show sends it."
  ([preset-id] (create-preset-instance preset-id {}))
  ([preset-id {:keys [params effects enabled?]
               :or {params {} effects [] enabled? true}}]
   (let [default-params (presets/get-default-params preset-id)
         merged-params (merge default-params params)]
     {:type :preset
      :id (random-uuid)
      :preset-id preset-id
      :params merged-params
      :effects effects
      :enabled? enabled?})))

(defn timeline-cue?
  "Check whether a cue-chain map is configured as a timeline cue.
   Returns true if :editor-type is explicitly :timeline,
   or if :editor-type is not :cue-chain and the cue has tracks or timeline items."
  [cue-chain]
  (boolean
   (and (map? cue-chain)
        (case (:editor-type cue-chain)
          :timeline true
          :cue-chain false
          (or (seq (:tracks cue-chain))
              (some (fn [item]
                      (or (contains? item :timeline/start)
                          (contains? item :timeline/duration)
                          (contains? item :track-id)))
                    (:items cue-chain [])))))))

(defn grid-content
  "{:timeline? :preset-count :first-preset-id :has-content?} (and
   :first-label) of a grid cell's cue, counting the :type :preset items at any
   group depth; a timeline cue or a preset is content, a name or group isn't."
  [cue]
  (let [presets (filterv #(= :preset (:type %))
                         (tree-seq chains/group? #(:items % []) {:type :group :items (:items cue [])}))
        timeline? (timeline-cue? cue)
        label (presets/item-label (first presets))]
    (cond-> {:timeline? timeline?
             :preset-count (count presets)
             :first-preset-id (:preset-id (first presets))
             :has-content? (or timeline? (pos? (count presets)))}
      (some? label) (assoc :first-label label))))

(defn label
  "A cue's text on its cell, from grid-content's map with :name: its name, else its
   first preset's (its :first-label when it has one) and the count of the others;
   'Timeline' for a timeline cue an Open couldn't move."
  [{:keys [name first-preset-id first-label preset-count timeline?]}]
  (let [first-text (if (some? first-label)
                     first-label
                     (some-> first-preset-id clojure.core/name (str/replace "-" " ")))]
    (cond
      (seq name) name
      (nil? first-preset-id) (if timeline? "Timeline" "")
      (= preset-count 1) first-text
      :else (str first-text " +" (dec (long preset-count))))))
