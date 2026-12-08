(ns laser-show.views.dialogs.effect-chain-editor
  "Effects chain editor dialog.
   
   Two-column layout:
   - Left sidebar: Current effect chain with drag-and-drop reordering
   - Right section: Effect bank (tabbed by category) + parameter editor
   
   Effects are as the effect registry was last published (reactivity plan
   17: subs/effect-descriptors), so a re-registered effect shows once it is.
   
   Features:
   - Multi-select with Click, Ctrl+Click, Shift+Click
   - Keyboard shortcuts: Ctrl+C (copy), Ctrl+V (paste), Ctrl+A (select all), Delete
   - Drag-and-drop reordering
   - Copy/paste across cells"
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.animation.chains :as chains]
            [laser-show.views.components.effect-bank :as effect-bank]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.inline-edit :as inline-edit]
            [laser-show.views.components.list :as list-view]
            [laser-show.views.dialogs.common :as common]))

(defn- effect-bank-tabs
  [{:keys [col row active-bank-tab]}]
  {:fx/type effect-bank/effect-bank
   :active-tab (or active-bank-tab :shape)
   :on-tab-change {:event/type :ui/update-dialog-data
                   :dialog-id :effect-chain-editor}
   :item-event-template {:event/type :effect-chain/add-effect-from-bank
                         :col col
                         :row row}
   :scope :global})

(defn- parameter-editor
  [{:keys [fx/context col row selected-effect-path selected-effect dialog-data]}]
  (let [effect-def (when selected-effect
                     (fx/sub-ctx context subs/effect-descriptor (:effect-id selected-effect)))]
    (if selected-effect
      {:fx/type param-editor/effect-parameter-editor
       :domain :effect-chains
       :entity-key [col row]
       :effect-path selected-effect-path
       :effect selected-effect
       :effect-def effect-def
       :dialog-data dialog-data}
      {:fx/type :v-box
       :spacing 8
       :style-class "dialog-section"
       :children [{:fx/type :label
                   :text "PARAMETERS"
                   :style-class "header-section"}
                  {:fx/type :label
                   :text "Select an effect from the chain"
                   :style-class "dialog-placeholder-text"}]})))

(defn- effect-chain-editor-content
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :effect-chain-editor)
        {:keys [col row active-bank-tab]} dialog-data
        list-state (fx/sub-ctx context subs/list-ui-state [:effect-chain col row])
        selected-ids (:selected-ids list-state #{})
        cell-data (fx/sub-ctx context subs/effect-cell-chain col row)
        effect-chain (:items cell-data [])
        active? (:active? cell-data false)
        first-selected-id (when (= 1 (count selected-ids))
                            (first selected-ids))
        first-selected-path (when first-selected-id
                              (chains/find-path-by-id effect-chain first-selected-id))
        effect-descriptors (fx/sub-ctx context subs/effect-descriptors)
        chain-name (:name cell-data)
        default-name (common/default-name col row)
        editing-name? (:editing-name? dialog-data false)]
    {:fx/type :v-box
     :spacing 0
     :style-class "dialog-content"
     :pref-width 800
     :pref-height 550
     :children [{:fx/type :h-box
                :alignment :center-left
                :style-class "dialog-header"
                :children [{:fx/type inline-edit/inline-edit-text
                            :value chain-name
                            :placeholder default-name
                            :editing? editing-name?
                            :on-start-edit {:event/type :ui/update-dialog-data
                                            :dialog-id :effect-chain-editor
                                            :editing-name? true}
                            :on-commit {:event/type :effect-chain/set-name
                                        :col col
                                        :row row}
                            :on-cancel {:event/type :ui/update-dialog-data
                                        :dialog-id :effect-chain-editor
                                        :editing-name? false}}]}
               {:fx/type :h-box
                :spacing 0
                :v-box/vgrow :always
                :children [{:fx/type list-view/list-editor
                            :h-box/hgrow :always
                            :items effect-chain
                            :component-id [:effect-chain col row]
                            :items-path [:chains :effect-chains [col row] :items]
                            :item-id-key :effect-id
                            :item-registry-fn [get effect-descriptors]
                            :fallback-label "Unknown Effect"
                            :on-change-event :chain/set-items
                            :on-change-params {:domain :effect-chains :entity-key [col row]}
                            :header-label "CHAIN"
                            :empty-text "No effects\nAdd from bank →"}
                                   
                           {:fx/type :v-box
                            :spacing 0
                            :h-box/hgrow :always
                            :children (filterv
                                       some?
                                       [{:fx/type effect-bank-tabs
                                         :col col :row row
                                         :active-bank-tab active-bank-tab}

                                        {:fx/type parameter-editor
                                         :col col :row row
                                         :selected-effect-path first-selected-path
                                         :selected-effect (when first-selected-path
                                                            (get-in effect-chain first-selected-path))
                                         :dialog-data dialog-data}])}]}
               
               {:fx/type :h-box
                :alignment :center-left
                :spacing 12
                :style-class "dialog-footer"
                :children [{:fx/type :check-box
                            :text "Active"
                            :selected active?
                            :on-selected-changed {:event/type :effects/toggle-cell
                                                  :col col :row row}}
                           {:fx/type :button
                            :text "⚡ Triggers..."
                            :style-class "button-secondary"
                            :on-action {:event/type :ui/open-dialog
                                        :dialog-id :trigger-editor
                                        :data {:col col
                                               :row row
                                               :cell-mode :effects}}}
                           {:fx/type :region :h-box/hgrow :always}
                           {:fx/type :button
                            :text "Close"
                            :style-class "button-primary"
                            :on-action {:event/type :ui/close-dialog
                                        :dialog-id :effect-chain-editor}}]}]}))

(defn effect-chain-editor-dialog
  "The effect chain editor dialog window."
  [{:keys [fx/context]}]
  (let [{:keys [col row]} (fx/sub-ctx context subs/dialog-data :effect-chain-editor)
        chain-name (:name (fx/sub-ctx context subs/effect-cell-chain col row))]
    {:fx/type common/dialog-stage
     :dialog-id :effect-chain-editor
     :title (common/window-title "Effects Chain" chain-name col row)
     :content {:fx/type effect-chain-editor-content}}))
