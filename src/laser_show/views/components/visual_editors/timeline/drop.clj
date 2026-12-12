(ns laser-show.views.components.visual-editors.timeline.drop
  "Where a drag from the timeline browser lands. Pure: a hit (from
   layout/hit-test, or a track header or device chain) and the dragged bank
   item in, the one event the drop dispatches and the preview to draw while
   hovering out. A drop is one stateless decision, unlike the
   press-move-release gestures in timeline.gesture.
   See plans/2026-11-08-timeline-rework/08-drag-from-browser.md@779b0cf8 §4.4."
  (:require [laser-show.common.util :as u]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.takes :as takes]))

(defn valid-payload?
  "A bank-item drag payload: {:kind :preset|:effect :id kw :category
   kw|#{kw}|nil}, and :params, a map (an ILDA file's clip), when it has one."
  [m]
  (boolean
   (and (map? m)
        (contains? #{:preset :effect} (:kind m))
        (keyword? (:id m))
        (let [c (:category m)]
          (or (nil? c) (keyword? c) (and (set? c) (every? keyword? c))))
        (or (not (contains? m :params)) (map? (:params m))))))

(defn- zone-effect?
  [{:keys [category]}]
  (or (= :zone category)
      (and (set? category) (contains? category :zone))))

(defn- on-curve-track?
  [tracks track-id]
  (model/curve-track? (model/find-track tracks track-id)))

(defn- preset-target [base hit {:keys [tracks snap]}]
  (let [{:keys [type row beat track-id]} hit]
    (case type
      (:lane :clip)
      (when (and (:id row) (number? beat) (not (:curve row)))
        (let [start (max 0.0 (model/snap (double beat) snap))]
          (if (= :take (:kind row))
            (when-not (on-curve-track? tracks (:track-id row))
              {:event (assoc base :track-id (:track-id row) :take-id (:take-id row) :start start)
               :preview {:ghost {:row-id (:id row) :start start :length model/default-clip-length}}})
            (when-let [leaf (if (= :folder (:kind row)) (model/insert-track tracks (:id row)) (:id row))]
              {:event (assoc base :track-id (:id row) :start start)
               :preview {:ghost {:row-id leaf :start start :length model/default-clip-length}}}))))

      :header
      (when (and track-id (not (on-curve-track? tracks track-id)))
        {:event (assoc base :track-id track-id)})

      nil)))

(defn- effect-target [base payload hit {:keys [tracks]}]
  (let [{:keys [type row clip track-id index target]} hit
        zone? (zone-effect? payload)
        on-track (fn [id] (when (and id (not zone?) (not (on-curve-track? tracks id)))
                            {:event (assoc base :target-track-id id :select-target? true)
                             :preview {:highlight-row id}}))]
    (case type
      :clip (if (= :folder (:kind row))
              (on-track (:id row))
              (when-let [id (when-not (contains? takes/no-own-light-types (:type clip)) (:id clip))]
                {:event (assoc base :target-item-id id :select-target? true)
                 :preview {:highlight-clip id}}))
      :lane (when-not (= :take (:kind row)) (on-track (:id row)))
      :header (on-track track-id)
      :chain (let [{:keys [kind entity]} target
                   id (:id entity)]
               (when (and id (nat-int? index) (not (model/curve-track? entity))
                          (or (= :clip kind) (and (= :track kind) (not zone?))))
                 {:event (assoc base (if (= :clip kind) :target-item-id :target-track-id) id :index index)}))
      nil)))

(defn drop-target
  "{:event e :preview p} for dropping the bank item `payload` on `hit`, or nil
   when it can't land there. `hit` is a layout/hit-test result with the
   pointer's :beat (clip hits don't carry one), {:type :header :track-id id},
   or {:type :chain :target selection-target :index i}. opts: :show-id, the
   show's :tracks and the editor's :snap. Nothing lands on a curve track
   (model/curve-track?) or an envelope row. Previews: {:ghost {:row-id :start
   :length}}, {:highlight-clip id} or {:highlight-row id}. Never throws."
  [payload hit {:keys [show-id] :as opts}]
  (try
    (when (and (valid-payload? payload) (map? hit))
      (let [base {:show-id show-id :item-id (:id payload)}]
        (case (:kind payload)
          :preset (preset-target (cond-> (assoc base :event/type :timeline/add-preset-to-track)
                                   (contains? payload :params) (assoc :params (:params payload)))
                                 hit opts)
          :effect (effect-target (assoc base :event/type :timeline/add-effect-to-item) payload hit opts))))
    (catch Exception _ nil)))

(defn chain-insert-index
  "Insertion index for a drop at x among the device cards, given each card's
   [min-x width] in the same coordinates: before the first card whose centre
   is right of x, else after the last."
  [spans x]
  (or (u/index-where (fn [[min-x w]] (> (+ (double min-x) (/ (double w) 2.0)) (double x))) spans)
      (count spans)))
