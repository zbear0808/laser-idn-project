(ns laser-show.views.dialogs.effect-chain-editor
  "The effect chain editor: the cell's chain on the left (multi-select, copy and paste,
   drag to reorder), the effect bank and the selected effect's parameters on the right,
   with the effects as last published (subs/effect-descriptors)."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.item-tree :as item-tree]
            [laser-show.views.components.effect-bank :as effect-bank]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.inline-edit :as inline-edit]
            [laser-show.views.components.list :as list-view]
            [laser-show.views.components.panel-buttons :as panel-buttons]
            [laser-show.views.components.side-panel :as side-panel]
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
  [{:keys [fx/context cell-key selected-effect-path selected-effect]}]
  (let [effect-def (when selected-effect
                     (fx/sub-ctx context subs/effect-descriptor (:effect-id selected-effect)))]
    (if selected-effect
      {:fx/type param-editor/effect-parameter-editor
       :domain :effect-chains
       :entity-key (grid/key-id cell-key)
       :effect-path selected-effect-path
       :effect selected-effect
       :effect-def effect-def
       :effect-ui (fx/sub-ctx context subs/effect-editor-ui :effect-chain-editor)}
      {:fx/type :v-box
       :spacing 8
       :style-class "dialog-section"
       :children [{:fx/type :label
                   :text "PARAMETERS"
                   :style-class "section-title"}
                  {:fx/type :label
                   :text "Select an effect from the chain"
                   :style-class "hint"}]})))

(defn- effect-chain-editor-content
  [{:keys [fx/context]}]
  (let [dialog-data (editor-cell context)
        {:keys [col row active-bank-tab] cell-key :key} dialog-data
        cell-data (fx/sub-ctx context subs/effect-cell-chain col row)
        effect-chain (:items cell-data [])
        {:keys [selected-ids]} (item-tree/live-selection (fx/sub-ctx context subs/list-ui-state [:effect-chain col row])
                                                         effect-chain)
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
                                        :row row}}
                           {:fx/type :region :h-box/hgrow :always}
                           {:fx/type panel-buttons/panel-button
                            :id "effect-chain-panel-toggle-left"
                            :place :effect-chain-editor
                            :window :effect-chain-editor
                            :slot :left}]}
               {:fx/type side-panel/side-panel
                :v-box/vgrow :always
                :panel :effect-chain/chain
                :side :left
                :desc {:fx/type list-view/list-editor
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
                :rest {:fx/type :v-box
                       :spacing 0
                       :children [{:fx/type effect-bank-tabs
                                   :col col :row row
                                   :active-bank-tab active-bank-tab}
                                  {:fx/type parameter-editor
                                   :v-box/vgrow :always
                                   :cell-key cell-key
                                   :selected-effect-path first-selected-path
                                   :selected-effect selected-effect}]}}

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
     :on-key-extra #(panel-buttons/on-key :effect-chain-editor %)
     :content {:fx/type effect-chain-editor-content}}))
