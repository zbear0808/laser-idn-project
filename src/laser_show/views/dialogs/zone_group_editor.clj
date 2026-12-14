(ns laser-show.views.dialogs.zone-group-editor
  "Dialog for creating and editing zone groups.
   
   Features:
   - Name field
   - Description field  
   - Color picker (preset colors or custom hex)"
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.state.domains :as domains]
            [laser-show.subs :as subs]
            [laser-show.views.dialogs.common :as common]))

(def color-presets
  "Predefined colors for zone groups."
  [{:id :gray    :color "#808080" :name "Gray"}
   {:id :blue    :color "#4A90D9" :name "Blue"}
   {:id :red     :color "#D94A4A" :name "Red"}
   {:id :green   :color "#4AD94A" :name "Green"}
   {:id :purple  :color "#9B59B6" :name "Purple"}
   {:id :orange  :color "#E67E22" :name "Orange"}
   {:id :cyan    :color "#1ABC9C" :name "Cyan"}
   {:id :yellow  :color "#F1C40F" :name "Yellow"}
   {:id :pink    :color "#E91E63" :name "Pink"}
   {:id :teal    :color "#009688" :name "Teal"}])

(defn- color-swatch
  [{:keys [color selected? on-click]}]
  {:fx/type :region
   :pref-width 28
   :pref-height 28
   :style (str "-fx-background-color: " color "; "
              "-fx-background-radius: 4; "
              "-fx-cursor: hand;"
              (when selected?
                " -fx-border-color: white; -fx-border-width: 2; -fx-border-radius: 4;"))
   :on-mouse-clicked on-click})

(defn- color-picker
  [{:keys [selected-color dialog-id]}]
  {:fx/type :v-box
   :spacing 8
   :children [{:fx/type :label
               :text "Color"
               :style-class ["label-secondary"]}
              {:fx/type :flow-pane
               :hgap 6
               :vgap 6
               :children (vec (for [{:keys [color]} color-presets]
                                {:fx/type color-swatch
                                 :fx/key color
                                 :color color
                                 :selected? (= color selected-color)
                                 :on-click {:event/type :zone-groups/set-editor-color
                                            :color color}}))}
              {:fx/type :h-box
               :spacing 8
               :alignment :center-left
               :children [{:fx/type :label
                           :text "Hex:"
                           :style-class ["label-hint"]
                           :style "-fx-font-style: normal;"}
                          {:fx/type :text-field
                           :id "zone-group-color-field"
                           :text (or selected-color (:color domains/new-zone-group))
                           :pref-width 90
                           :style-class ["text-field" "text-monospace"]
                           :on-text-changed {:event/type :ui/update-dialog-data
                                             :dialog-id dialog-id
                                             :updates {:color :fx/event}}}
                          {:fx/type :region
                           :pref-width 24
                           :pref-height 24
                           :style (str "-fx-background-color: " (or selected-color (:color domains/new-zone-group)) "; "
                                      "-fx-background-radius: 4;")}]}]})

(defn- zone-group-editor-content
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :zone-group-editor)
        editing? (:editing? dialog-data)
        group-id (:group-id dialog-data)
        name-value (or (:name dialog-data) "")
        description-value (or (:description dialog-data) "")
        color-value (or (:color dialog-data) (:color domains/new-zone-group))]
    {:fx/type :v-box
     :spacing 16
     :padding 20
     :style-class ["container-primary"]
     :pref-width 400
     :children [{:fx/type :label
                 :text (if editing? "Edit Zone Group" "New Zone Group")
                 :style-class ["header-primary"]}
                {:fx/type :label
                 :text "Zone groups help organize zones into categories for easier routing."
                 :style-class ["label-secondary"]}
                {:fx/type :v-box
                 :spacing 12
                 :children [{:fx/type :v-box
                             :spacing 4
                             :children [{:fx/type :label
                                         :text "Name"
                                         :style-class ["label-secondary"]}
                                        {:fx/type :text-field
                                         :id "zone-group-name-field"
                                         :text name-value
                                         :prompt-text "e.g., Left Side, Audience, Stage"
                                         :style-class ["text-field"]
                                         :on-text-changed {:event/type :ui/update-dialog-data
                                                           :dialog-id :zone-group-editor
                                                           :updates {:name :fx/event}}}]}
                            {:fx/type :v-box
                             :spacing 4
                             :children [{:fx/type :label
                                         :text "Description (optional)"
                                         :style-class ["label-secondary"]}
                                        {:fx/type :text-field
                                         :id "zone-group-description-field"
                                         :text description-value
                                         :prompt-text "Brief description of this zone group"
                                         :style-class ["text-field"]
                                         :on-text-changed {:event/type :ui/update-dialog-data
                                                           :dialog-id :zone-group-editor
                                                           :updates {:description :fx/event}}}]}
                            {:fx/type color-picker
                             :selected-color color-value
                             :dialog-id :zone-group-editor}]}
                {:fx/type :h-box
                 :spacing 8
                 :alignment :center-right
                 :padding {:right 8}
                 :children [{:fx/type :button
                             :id "zone-group-cancel-button"
                             :text "Cancel"
                             :style-class ["button-secondary"]
                             :cancel-button true
                             :on-action {:event/type :ui/close-dialog
                                         :dialog-id :zone-group-editor}}
                            {:fx/type :button
                             :id "zone-group-save-button"
                             :text (if editing? "Save Changes" "Create Group")
                             :style-class ["button-primary"]
                             :disable (str/blank? name-value)
                             :on-action (if editing?
                                          {:event/type :zone-groups/save-edit
                                           :group-id group-id
                                           :name name-value
                                           :description description-value
                                           :color color-value}
                                          {:event/type :zone-groups/create-new
                                           :name name-value
                                           :description description-value
                                           :color color-value})}]}]}))

(defn zone-group-editor-dialog
  [{:keys [fx/context]}]
  (let [{:keys [editing?]} (fx/sub-ctx context subs/dialog-data :zone-group-editor)]
    {:fx/type common/dialog-stage
     :dialog-id :zone-group-editor
     :title (if editing? "Edit Zone Group" "New Zone Group")
     :content {:fx/type zone-group-editor-content}}))
