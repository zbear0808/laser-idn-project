(ns laser-show.views.components.preset-param-editor
  "The cue chain editor's preset parameters (the shared parameter controls), sent as
   :cue-chain/update-preset-param, -param-from-text, :cue-chain/update-preset-color and
   :cue-chain/apply-look by the item's :id."
  (:require [laser-show.views.components.figure-view :as figure-view]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.animation.presets :as presets]))

(def ^:private max-grown-rows
  20)

(def ^:private figure-side 180)

(defn- scrolled-rows
  [rows]
  {:fx/type :scroll-pane
   :fit-to-width true
   :style-class "scroll-pane-base"
   :content {:fx/type :v-box
             :spacing 8
             :padding {:top 4}
             :children rows}})

(defn- looks-and-figure
  [rows {:keys [preset-id params]} on-look-event]
  [{:fx/type figure-view/looks-strip :preset-id preset-id :event on-look-event}
   {:fx/type :h-box
    :v-box/vgrow :always
    :spacing 12
    :children [(assoc (scrolled-rows rows) :h-box/hgrow :always)
               {:fx/type figure-view/figure :preset-id preset-id :params params :side figure-side}]}])

(defn preset-param-editor
  "The selected preset's parameters, never shorter than up to max-grown-rows rows; a
   longer list, or one beside its figure (a preset with looks), scrolls. Its edits name
   the item by :id and the cue by its :cell, so a handler finds the item where it is
   then, and does nothing once it is gone."
  [{:keys [cell preset-instance]}]
  (let [preset-id (:preset-id preset-instance)
        preset-def (presets/presets-by-id preset-id)
        current-params (:params preset-instance {})
        [col row] (if (and (vector? cell) (= 2 (count cell)))
                    cell
                    [0 0])
        item {:col col :row row :item-id (:id preset-instance)}
        on-change-event (assoc item :event/type :cue-chain/update-preset-param)
        on-text-event (assoc item :event/type :cue-chain/update-preset-param-from-text)
        on-color-event (assoc item :event/type :cue-chain/update-preset-color)
        rows (param-controls/preset-param-sections
              preset-def current-params
              {:on-change-event on-change-event
               :on-text-event on-text-event
               :on-color-event on-color-event
               :label-width (if (:sections preset-def) 170 100)})]
    {:fx/type :v-box
     :spacing 8
     :min-height (if (and (nil? (:looks preset-def)) (<= (count rows) max-grown-rows)) :use-pref-size :use-computed-size)
     :style-class "dialog-section"
     :children (into [{:fx/type :label
                       :text (if preset-def
                               (str "PRESET: " (:name preset-def))
                               "PRESET PARAMETERS")
                       :style-class "header-section"}]
                     (cond
                       (:looks preset-def) (looks-and-figure rows preset-instance (assoc item :event/type :cue-chain/apply-look))
                       preset-def [(scrolled-rows rows)]
                       :else [{:fx/type :label
                               :text "Select a preset from the chain"
                               :style-class "dialog-placeholder-text"}]))}))
