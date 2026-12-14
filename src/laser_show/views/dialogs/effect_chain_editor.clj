(ns laser-show.views.dialogs.effect-chain-editor
  "The effect chain editor: the cell's chain on the left (multi-select, copy and paste,
   drag to reorder), the effect bank and the selected effect's parameters on the right,
   with the effects as last published (subs/effect-descriptors)."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.animation.chains :as chains]
            [laser-show.views.components.effect-bank :as effect-bank]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.inline-edit :as inline-edit]
            [laser-show.views.components.list :as list-view]
            [laser-show.state.grid :as grid]
            [laser-show.views.dialogs.common :as common]))

(defn- editor-cell
  [context]
  (let [{:keys [cell col row] :as dialog-data} (fx/sub-ctx context subs/dialog-data :effect-chain-editor)
        k (if (uuid? cell) (grid/fx-key cell) (fx/sub-ctx context subs/fx-key-at col row))
        [col row] (or (some->> k (fx/sub-ctx context subs/key-slot)) [col row])]
    (assoc dialog-data :key k :col col :row row)))

(defn- effect-bank-tabs
  [{:keys [col row active-bank-tab]}]
  {:fx/type effect-bank/effect-bank
   :active-tab active-bank-tab
   :on-tab-change {:event/type :ui/update-dialog-data
                   :dialog-id :effect-chain-editor}
   :item-event-template {:event/type :effect-chain/add-effect-from-bank
                         :col col
                         :row row}
   :scope :global})

(defn- parameter-editor
  [{:keys [fx/context cell-key selected-effect-path selected-effect dialog-data]}]
  (let [effect-def (when selected-effect
                     (fx/sub-ctx context subs/effect-descriptor (:effect-id selected-effect)))]
    (if selected-effect
      {:fx/type param-editor/effect-parameter-editor
       :domain :effect-chains
       :entity-key (grid/key-id cell-key)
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
  (let [dialog-data (editor-cell context)
        {:keys [col row active-bank-tab] cell-key :key} dialog-data
        list-state (fx/sub-ctx context subs/list-ui-state [:effect-chain col row])
        selected-ids (:selected-ids list-state #{})
        cell-data (fx/sub-ctx context subs/effect-cell-chain col row)
        effect-chain (:items cell-data [])
        active? (:active? cell-data false)
        [first-selected-path selected-effect] (chains/sole-selected effect-chain selected-ids)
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
                            :id-prefix "effect-chain"
                            :dialog-id :effect-chain-editor
                            :value chain-name
                            :placeholder default-name
                            :editing? editing-name?
                            :on-commit {:event/type :effect-chain/set-name
                                        :col col
                                        :row row}}]}
               {:fx/type :h-box
                :spacing 0
                :v-box/vgrow :always
                :children [{:fx/type list-view/list-editor
                            :h-box/hgrow :always
                            :items effect-chain
                            :component-id [:effect-chain col row]
                            :items-path (grid/path cell-key :items)
                            :item-id-key :effect-id
                            :item-registry-fn [get effect-descriptors]
                            :fallback-label "Unknown Effect"
                            :on-change-event :chain/set-items
                            :on-change-params {:domain :effect-chains :entity-key (grid/key-id cell-key)}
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
                                         :v-box/vgrow :always
                                         :cell-key cell-key
                                         :selected-effect-path first-selected-path
                                         :selected-effect selected-effect
                                         :dialog-data dialog-data}])}]}
               
               {:fx/type :h-box
                :alignment :center-left
                :spacing 12
                :style-class "dialog-footer"
                :children [{:fx/type :check-box
                            :id "effect-chain-active"
                            :text "Active"
                            :selected active?
                            :on-selected-changed {:event/type :effects/toggle-cell
                                                  :col col :row row}}
                           (assoc (common/controls-button col row :effects) :id "effect-chain-triggers")
                           {:fx/type :region :h-box/hgrow :always}
                           (assoc (common/close-button :effect-chain-editor) :id "effect-chain-close")]}]}))

(defn effect-chain-editor-dialog
  [{:keys [fx/context]}]
  (let [{:keys [col row]} (editor-cell context)
        chain-name (:name (fx/sub-ctx context subs/effect-cell-chain col row))]
    {:fx/type common/dialog-stage
     :dialog-id :effect-chain-editor
     :title (common/window-title "Effects Chain" chain-name col row)
     :content {:fx/type effect-chain-editor-content}}))
