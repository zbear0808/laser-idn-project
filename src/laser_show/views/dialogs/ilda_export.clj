(ns laser-show.views.dialogs.ilda-export
  "Export .ild (a grid cell's or a show's menu, :ilda/export): one laser's
   frames of a cue as that laser is sent them, its calibration and safety
   zone applied, written as an ILDA file. The operator picks the laser, the
   format (5, true colour; 1, indexed, for older players) and how many
   beats; Export… asks where to save it (:ilda/export-save).
   State: [:ui :dialogs :ilda-export] {:open? :key :title :lasers :projector
   :format :beats}."
  (:require [cljfx.api :as fx]
            [laser-show.animation.ilda :as ilda]
            [laser-show.routing.rig :as rig]
            [laser-show.subs :as subs]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.dialogs.common :as common]))

(def ^:private formats
  [[5 "True colour (format 5)"]
   [1 "Indexed, 64 colours (format 1)"]])

(def ^:private format-names (into {} formats))

(defn- row [label control]
  {:fx/type :h-box
   :spacing 12
   :alignment :center-left
   :children [{:fx/type :label
               :text label
               :min-width 70
               :style-class ["label-secondary"]}
              control]})

(defn- beats-text [beats]
  (let [v (double beats)]
    (if (== v (Math/rint v)) (str (long v)) (str v))))

(defn- ilda-export-content
  [{:keys [fx/context]}]
  (let [{:keys [title lasers projector format beats]} (fx/sub-ctx context subs/dialog-data :ilda-export)
        projectors (fx/sub-val context :projectors)
        laser-name #(if (some? %) (rig/display-name (get projectors %) %) "")]
    {:fx/type :v-box
     :id "ilda-export-dialog"
     :spacing 12
     :padding 20
     :pref-width 420
     :style-class ["container-primary"]
     :children
     [{:fx/type :label
       :id "ilda-export-title"
       :text (str "Export " title " as an ILDA file")}
      {:fx/type :label
       :wrap-text true
       :style-class ["label-secondary"]
       :text (str "The file holds the frames this laser is sent, after its calibration and safety zone, at "
                  (long ilda/default-fps) " frames a second. Whatever plays it later sees only these points.")}
      (row "Laser"
           {:fx/type :combo-box
            :id "ilda-export-laser"
            :items lasers
            :value projector
            :button-cell (fn [id] {:text (laser-name id)})
            :cell-factory {:fx/cell-type :list-cell
                           :describe (fn [id] {:text (laser-name id)})}
            :on-value-changed {:event/type :ilda/export-set :field :projector :value :fx/event}})
      (row "Format"
           {:fx/type :combo-box
            :id "ilda-export-format"
            :items (mapv first formats)
            :value format
            :button-cell (fn [f] {:text (get format-names f "")})
            :cell-factory {:fx/cell-type :list-cell
                           :describe (fn [f] {:text (get format-names f "")})}
            :on-value-changed {:event/type :ilda/export-set :field :format :value :fx/event}})
      (row "Beats"
           {:fx/type commit-field/commit-field
            :id "ilda-export-beats"
            :text (beats-text beats)
            :pref-width 80
            :on-commit (fn [typed]
                         (when-let [v (parse-double (str typed))]
                           {:event/type :ilda/export-set :field :beats :value v}))})
      {:fx/type :h-box
       :alignment :center-right
       :spacing 8
       :children [{:fx/type :button
                   :id "ilda-export-cancel"
                   :text "Cancel"
                   :cancel-button true
                   :style-class ["button-secondary"]
                   :on-action {:event/type :ui/close-dialog :dialog-id :ilda-export}}
                  {:fx/type :button
                   :id "ilda-export-save"
                   :text "Export…"
                   :default-button true
                   :disable (nil? projector)
                   :style-class ["button-primary"]
                   :on-action {:event/type :ilda/export-save}}]}]}))

(defn ilda-export-dialog
  "The Export .ild window, open while [:ui :dialogs :ilda-export :open?]."
  [_props]
  {:fx/type common/dialog-stage
   :dialog-id :ilda-export
   :title "Export ILDA File"
   :resizable false
   :content {:fx/type ilda-export-content}})
