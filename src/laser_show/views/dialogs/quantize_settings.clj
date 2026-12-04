(ns laser-show.views.dialogs.quantize-settings
  "Quantize Settings (⇧⌘U in the timeline editor): the grid, Start and End,
   and the Amount Quantize uses, edited live as session prefs at
   [:ui :timeline-prefs :quantize] (plans/2026-12-02-performance-recording/
   01-quantize.md §4). Quantize applies them to the open editor's selection
   and closes the window. Non-modal, so the keyboard's bindings and the main
   window, BLACKOUT's included, stay live while it is open.
   State: [:ui :dialogs :quantize-settings] {:open?}."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.timeline.quantize :as quantize]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.dialogs.common :as common]))

(def ^:private grid-items
  (into [:current] (map :beats) quantize/grid-choices))

(defn- grid-text [snap-value grid]
  (if (= :current grid)
    (str "Current grid (" (quantize/grid-label snap-value) ")")
    (quantize/grid-label grid)))

(defn- editor-selection-count
  "How many items the open timeline editor's show has selected; 0 with no
   editor open."
  [context]
  (if (fx/sub-ctx context subs/dialog-open? :timeline-cue-editor)
    (let [{:keys [show-id]} (fx/sub-ctx context subs/dialog-data :timeline-cue-editor)]
      (if show-id
        (count (:selection (fx/sub-ctx context subs/timeline-ui show-id)))
        0))
    0))

(defn- row [label control]
  {:fx/type :h-box
   :spacing 12
   :alignment :center-left
   :children [{:fx/type :label
               :text label
               :min-width 70
               :style-class ["label-secondary"]}
              control]})

(defn- setting
  "desc showing the setting k's value v, each change a :timeline/set-quantize."
  [property k v desc]
  {:fx/type applied-value/applied-control
   :property property
   :address [:quantize-settings k]
   :value v
   :on-change (fn [x] (when (some? x) {:event/type :timeline/set-quantize k x}))
   :desc desc})

(defn- quantize-settings-content
  [{:keys [fx/context]}]
  (let [prefs (fx/sub-ctx context subs/timeline-prefs)
        {:keys [grid amount starts? ends?]} (quantize/normalize-settings (:quantize prefs))
        snap-value (get-in prefs [:snap :value] 0.25)
        text (partial grid-text snap-value)
        nothing-to-do? (or (not (or starts? ends?))
                           (zero? (editor-selection-count context)))]
    {:fx/type :v-box
     :id "quantize-settings"
     :spacing 12
     :padding 20
     :pref-width 360
     :style-class ["container-primary"]
     :children
     [(row "Grid"
           (setting :value :grid grid
                    {:fx/type :combo-box
                     :id "quantize-grid"
                     :items grid-items
                     :button-cell (fn [g] {:text (if (some? g) (text g) "")})
                     :cell-factory {:fx/cell-type :list-cell
                                    :describe (fn [g] {:text (if (some? g) (text g) "")})}}))
      (row "Quantize"
           {:fx/type :h-box
            :spacing 12
            :children [(setting :selected :starts? starts?
                                {:fx/type :check-box :id "quantize-start" :text "Start"})
                       (setting :selected :ends? ends?
                                {:fx/type :check-box :id "quantize-end" :text "End"})]})
      (row "Amount"
           {:fx/type :h-box
            :spacing 8
            :alignment :center-left
            :children [(setting :value :amount amount
                                {:fx/type :slider
                                 :id "quantize-amount"
                                 :min 0.0
                                 :max 1.0
                                 :pref-width 180})
                       {:fx/type :label
                        :id "quantize-amount-value"
                        :min-width 40
                        :text (format "%d %%" (Math/round (* 100.0 (double amount))))}]})
      {:fx/type :h-box
       :alignment :center-right
       :spacing 8
       :children [{:fx/type :button
                   :id "quantize-close"
                   :text "Close"
                   :cancel-button true
                   :style-class ["button-secondary"]
                   :on-action {:event/type :ui/close-dialog :dialog-id :quantize-settings}}
                  {:fx/type :button
                   :id "quantize-apply"
                   :text "Quantize"
                   :default-button true
                   :disable nothing-to-do?
                   :style-class ["button-primary"]
                   :on-action {:event/type :timeline/apply-quantize-settings}}]}]}))

(defn quantize-settings-dialog
  [_props]
  {:fx/type common/dialog-stage
   :dialog-id :quantize-settings
   :title "Quantize Settings"
   :resizable false
   :content {:fx/type quantize-settings-content}})
