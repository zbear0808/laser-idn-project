(ns laser-show.views.components.visual-editors.timeline.drop
  "Where a drag from the timeline browser lands. Pure: a hit and the dragged bank item
   in, the one event the drop sends and its hover preview out; one stateless decision,
   unlike timeline.gesture's press-move-release."
  (:require [laser-show.animation.effects :as effects]
            [laser-show.common.util :as u]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.region :as region]
            [laser-show.timeline.takes :as takes]
            [laser-show.views.components.visual-editors.timeline.notes :as notes]))

(defn valid-payload?
  "A bank-item drag payload: {:kind :preset|:effect :id kw ...} or
   {:kind :grid :id uuid ...}, and :params, a map, when it has one."
  [m]
  (boolean
   (and (map? m)
        (or (and (= :grid (:kind m)) (uuid? (:id m)))
            (and (contains? #{:preset :effect} (:kind m))
                 (keyword? (:id m))))
        (let [c (:category m)]
          (or (nil? c) (keyword? c) (and (set? c) (every? keyword? c))))
        (or (not (contains? m :params)) (map? (:params m))))))

(defn- preset-target [base hit {:keys [cue snap]}]
  (let [{:keys [type row beat track-id]} hit]
    (case type
      (:lane :clip)
      (when (and (:id row) (number? beat))
        (let [start (max 0.0 (model/snap (double beat) snap))]
          (if (= :take (:kind row))
            {:event (assoc base :track-id (:track-id row) :take-id (:take-id row) :start start)
             :preview {:ghost {:row-id (:id row) :start start :length model/default-clip-length}}}
            (when-let [leaf (if (= :folder (:kind row)) (model/insert-track (:tracks cue []) (:id row)) (:id row))]
              {:event (assoc base :track-id (:id row) :start start)
               :preview {:ghost {:row-id leaf :start start :length model/default-clip-length}}}))))

      :header
      (when track-id
        {:event (assoc base :track-id track-id)})

      :empty
      (when (number? beat)
        (let [start (max 0.0 (model/snap (double beat) snap))]
          {:event (assoc base :new-track? true :start start)
           :preview {:ghost {:new-track? true :start start :length model/default-clip-length}}}))

      nil)))

(defn- content-target
  [payload {:keys [type row clip]} {:keys [show-id cue time-selection selection]}]
  (when (and (notes/becomes-clip? payload) (= :clip type) (:id clip) (not= :folder (:kind row)))
    (when-let [changes? (cond (takes/note? clip) takes/note? (takes/makes-light? clip) takes/makes-light?)]
      {:event (if (takes/note? clip)
                (assoc (notes/convert-event show-id payload) :clip-id (:id clip))
                (notes/replace-event show-id (:id clip) payload))
       :preview {:highlight-clips (region/clips-to-edit cue time-selection selection (:id clip) changes?)}})))

(defn- effect-target [base payload hit {:keys [cue time-selection selection]}]
  (let [{:keys [type row clip track-id index target]} hit
        zone? (effects/zone-effect? payload)
        on-track (fn [id] (when (and id (not zone?))
                            {:event (assoc base :target-track-id id :select-target? true)
                             :preview {:highlight-row id}}))]
    (case type
      :clip (if (= :folder (:kind row))
              (on-track (:id row))
              (when (takes/takes-effects? clip)
                (when-let [ids (not-empty (region/clips-to-edit cue time-selection selection (:id clip) takes/takes-effects?))]
                  {:event (cond-> (assoc base :target-item-ids ids)
                            (not (or (next ids) (contains? selection (:id clip)))) (assoc :select-target? true))
                   :preview {:highlight-clips ids}})))
      :lane (when-not (= :take (:kind row)) (on-track (:id row)))
      :header (on-track track-id)
      :chain (let [{:keys [kind entity ids]} target
                   id (:id entity)]
               (cond
                 (= :clips kind)
                 (when-let [ids (not-empty (region/clips-to-edit cue nil ids nil takes/takes-effects?))]
                   {:event (assoc base :target-item-ids ids)})

                 (and id (nat-int? index) (or (= :clip kind) (and (= :track kind) (not zone?))))
                 {:event (assoc base :index index
                                (if (= :clip kind) :target-item-ids :target-track-id)
                                (if (= :clip kind) #{id} id))}))
      nil)))

(defn drop-target
  "{:event :preview} of dropping payload on hit (hits/hit-test's with :beat, a header or a
   chain position), or nil where it can't land: a look replaces what a clip or note draws, an
   effect is added to it, and all of region/clips-to-edit change with it. Never throws."
  [payload hit {:keys [show-id] :as opts}]
  (try
    (when (and (valid-payload? payload) (map? hit))
      (let [base {:show-id show-id :item-id (:id payload)}]
        (or (content-target payload hit opts)
            (case (:kind payload)
              :preset (preset-target (cond-> (assoc base :event/type :timeline/add-preset-to-track)
                                       (contains? payload :params) (assoc :params (:params payload)))
                                     hit opts)
              :grid (preset-target (assoc base :event/type :timeline/add-grid-cue-to-track) hit opts)
              :effect (effect-target (assoc base :event/type :timeline/add-effect-to-item) payload hit opts)))))
    (catch Exception _ nil)))

(defn chain-insert-index
  "Insertion index for a drop at x among the device cards, given each card's
   [min-x width] in the same coordinates: before the first card whose centre
   is right of x, else after the last."
  [spans x]
  (or (u/index-where (fn [[min-x w]] (> (+ (double min-x) (/ (double w) 2.0)) (double x))) spans)
      (count spans)))
