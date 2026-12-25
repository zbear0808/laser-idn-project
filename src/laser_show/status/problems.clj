(ns laser-show.status.problems
  "What is wrong now, as rows: {:id :group :level :text :fix :raw :go :actions}, :group
   :output for a laser's, :level :error or :warning, :go the event that shows where it is
   fixed. A row exists while its condition holds. Pure."
  (:require [laser-show.status.words :as words]))

(defn- open-card
  [id]
  {:event/type :ui/reveal-projector :projector-id id})

(defn- laser-row
  [id kind row]
  (merge {:id [:laser id kind] :group :output :go (open-card id)
          :actions [{:label "Open card" :event (open-card id)}]}
         row))

(defn- laser-rows
  [id card {:keys [state warning detail low? load] :as status}]
  (let [laser (:name card)]
    (cond-> []
      (= :error state)
      (conj (update (laser-row id :error (assoc (select-keys (words/laser-error status card) [:text :fix :raw]) :level :error))
                    :actions conj {:label "Turn off"
                                   :event {:event/type :projectors/set-enabled :projector-id id :enabled? false}}))

      warning
      (conj (laser-row id :warning {:level :warning :text (str laser ": " warning) :fix nil :raw detail}))

      (and low? load)
      (conj (laser-row id :low-fps {:level :warning
                                    :text (str laser " draws " (:guard-fps load) " fps (its minimum is " (:min-fps load) ")")
                                    :fix "Simplify the cue, or lower its minimum." :raw nil})))))

(defn output-rows
  "The rows of the lasers that fail, warn or draw below their minimum fps while
   running?: statuses is [:backend :streaming :status]'s :projectors, order the rig's ids,
   cards {id {:name :host :port}}. In rig order, then the ids the rig no longer has."
  [{:keys [running? statuses order cards]}]
  (if running?
    (let [placed? (set order)
          gone (sort (remove placed? (keys statuses)))]
      (into []
            (mapcat (fn [id] (laser-rows id (get cards id {:name (name id)}) (get statuses id))))
            (concat order gone)))
    []))
