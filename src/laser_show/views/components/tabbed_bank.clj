(ns laser-show.views.components.tabbed-bank
  "The tab bar and flow pane of items by category the effect and preset banks use. Its
   props are data (maps, keywords, vectors), never fns, so cljfx sees equal props and
   doesn't re-render."
  (:require [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.tabs :as tabs]
            [laser-show.css.theme :as theme])
  (:import [javafx.scene.control ButtonBase]
           [javafx.scene.input DragEvent MouseEvent TransferMode]))

(defn- item-button
  [{:keys [item event-template drag-kind]}]
  (let [{item-id :id :keys [params]} item]
    (cond-> {:fx/type :button
             :text (get item :name "Unknown")
             :style-class ["button" "compact" "bank-item-btn"]
             :on-action (cond-> (merge event-template {:item-id item-id})
                          (some? params) (assoc :params params))}
      drag-kind
      (assoc :on-drag-detected (fn [^MouseEvent e]
                                 (dd/start-drag! (.getSource e) :bank-item
                                                 (cond-> {:kind drag-kind :id item-id :category (:category item)}
                                                   (some? params) (assoc :params params))
                                                 [TransferMode/COPY])
                                 (.consume e))
             :on-drag-done (fn [^DragEvent e]
                             (dd/end-drag! (.getSource e))
                             (.disarm ^ButtonBase (.getSource e))
                             (.consume e))))))

(defn tabbed-bank
  "A tabbed item bank: :items, or :items-by-category {tab items}; each item {:id :name},
   with :params added to its event and drag, :key to tell same ids apart; :headers puts
   nodes before a tab's items."
 [{:keys [tab-definitions active-tab on-tab-change
          items items-by-category
          item-event-template drag-kind empty-text hgap vgap padding fill? hint hint-id headers]}]
  (let [active (or active-tab (:id (first tab-definitions)))
        display-items (or items
                         (get items-by-category active)
                         [])
        header (vec (get headers active))
        h 80
        bg-color (::theme/bg-primary theme/theme)]
    {:fx/type :v-box
     :pref-height (if fill? -1.0 h)
     :max-height (if fill? Double/MAX_VALUE h)
     :style-class "panel-primary"
     :children (filterv some?
               [{:fx/type tabs/styled-tab-bar
                 :tabs tab-definitions
                 :active-tab active
                 :on-tab-change on-tab-change}
                {:fx/type :scroll-pane
                  :fit-to-width true
                  :v-box/vgrow :always
                  :style-class "scroll-pane-base"
                 :style (str "-fx-background-color: " bg-color "; -fx-background: " bg-color ";")
                 :content {:fx/type :flow-pane
                           :hgap hgap
                           :vgap vgap
                           :padding padding
                           :style (str "-fx-background-color: " bg-color ";")
                           :children (cond
                                       (seq display-items)
                                       (into (vec (map-indexed (fn [i desc] (assoc desc :fx/key [::header i])) header))
                                             (for [item display-items]
                                               {:fx/type item-button
                                                :fx/key [(:id item) (:key item)]
                                                :item item
                                                :event-template item-event-template
                                                :drag-kind drag-kind}))
                                       (seq header) header
                                       :else [{:fx/type :label
                                               :text empty-text
                                               :style-class "text-muted"}])}}
                (when hint
                  (cond-> {:fx/type :label
                           :text hint
                           :padding {:left 8 :right 8 :bottom 4}
                           :style-class ["label" "text-muted" "bank-hint"]}
                    hint-id (assoc :id hint-id)))])}))
