(ns laser-show.views.components.tabbed-bank
  "Generic tabbed bank component for items organized by category.
   
   Used for:
   - Effect banks (shape, color, intensity categories)
   - Preset banks (geometric, wave, beam, abstract categories)
   
   The component provides a tab bar at the top and a scrollable
   flow pane showing items for the selected category.
   
   IMPORTANT: This component uses DATA-DRIVEN props (maps, keywords, vectors)
   rather than function props to ensure stable prop identity for cljfx
   memoization. Passing functions as props causes re-renders on every
   context change because function identity changes.
   
   Usage:
   ```clojure
   {:fx/type tabbed-bank
    :tab-definitions [{:id :shape :label \"Shape\"} ...]
    :active-tab :shape
    :on-tab-change {:event/type :my/tab-change}
    :items [{:id :item-1 :name \"Item 1\"} ...]
    :item-event-template {:event/type :my/item-click}
    :empty-text \"No items\"
    :hgap 4 :vgap 4 :padding 8}
   ```"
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
             :style-class "bank-item-btn"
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
  "Generic tabbed item bank with DATA-DRIVEN configuration.
   
   This component avoids function props to ensure stable prop identity
   for cljfx memoization. Use :items directly or provide category filtering
   via :items-by-category map.
   
   Props:
   - :tab-definitions - Vector of {:id :label} maps for tabs
   - :active-tab - Currently active tab ID (defaults to first tab)
   - :on-tab-change - Event map for tab changes
   
   Item Display (choose one approach):
   - :items - Direct vector of items to display (ignores tabs/categories)
   - :items-by-category - Map of category-id -> items vector
   
   Items are maps with an :id and a :name, and optionally:
   - :params - added to the item's event and drag payload (an ILDA file's
     clip: the preset bank's ILDA tab)
   - :key - told apart from items with the same :id
   - :item-event-template - Event map base, will have :item-id merged
   - :drag-kind - :preset or :effect: buttons can also be dragged (see item-button)
   
   Layout:
   - :empty-text - Text shown when category is empty
   - :hgap, :vgap - Gaps between buttons
   - :padding - Padding around flow pane
   - :fill? - Grow with the parent instead of the fixed 80 px height
   - :hint, :hint-id - A line under the items (the effects grid's Zone tab
     says what order its patterns run in), and its node's id
   - :headers - {tab-id [desc …]}: nodes before that tab's items (the
     preset bank's Import ILDA file… and test pattern buttons)"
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
