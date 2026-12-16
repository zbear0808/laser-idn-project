(ns laser-show.views.components.preset-param-editor
  "The cue chain editor's preset parameters (the shared parameter controls), sent as
   :cue-chain/update-preset-param, -param-from-text and :cue-chain/update-preset-color
   by the item's :id."
  (:require [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.animation.presets :as presets]))

(def ^:private max-grown-rows
  20)

(defn preset-param-editor
  "The selected preset's parameters, never shorter than its rows when it has at most
   max-grown-rows of them; a longer list (the Abstraction preset's) scrolls in the room
   the editor has. Its edits name the item by :id and the cue by its :cell, so a
   handler finds the item where it is then, and does nothing once it is gone."
  [{:keys [cell preset-instance]}]
  (let [preset-id (:preset-id preset-instance)
        preset-def (presets/presets-by-id preset-id)
        current-params (:params preset-instance {})
        params-map (param-controls/params-vector->map (:parameters preset-def []))
        [col row] (if (and (vector? cell) (= 2 (count cell)))
                    cell
                    [0 0])
        item {:col col :row row :item-id (:id preset-instance)}
        on-change-event (assoc item :event/type :cue-chain/update-preset-param)
        on-text-event (assoc item :event/type :cue-chain/update-preset-param-from-text)
        on-color-event (assoc item :event/type :cue-chain/update-preset-color)
        rows (param-controls/preset-param-rows
              params-map current-params
              {:on-change-event on-change-event
               :on-text-event on-text-event
               :on-color-event on-color-event
               :label-width 100})]
    {:fx/type :v-box
     :spacing 8
     :min-height (if (<= (count rows) max-grown-rows) :use-pref-size :use-computed-size)
     :style-class "dialog-section"
     :children [{:fx/type :label
                 :text (if preset-def
                         (str "PRESET: " (:name preset-def))
                         "PRESET PARAMETERS")
                 :style-class "header-section"}
                (if preset-def
                   {:fx/type :scroll-pane
                    :fit-to-width true
                    :style-class "scroll-pane-base"
                    :content {:fx/type :v-box
                              :spacing 8
                              :padding {:top 4}
                              :children rows}}
                   {:fx/type :label
                    :text "Select a preset from the chain"
                    :style-class "dialog-placeholder-text"})]}))
