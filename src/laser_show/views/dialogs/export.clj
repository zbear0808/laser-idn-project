(ns laser-show.views.dialogs.export
  "Export with an add-on's exporter: how many beats, how many frames a second, the
   exporter's own settings, then Export… asks where (:export/save).
   State: [:ui :dialogs :export]."
  (:require [cljfx.api :as fx]
            [laser-show.subs :as subs]
            [laser-show.subs.export :as export-subs]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.driver-fields :as driver-fields]
            [laser-show.views.dialogs.common :as common]))

(def ^:private what-it-holds
  {:cue "The file holds the cue with its effects. Calibration and safety zones are left out, so whatever plays it needs its own."
   :show "A new folder gets one file per zone the show lights. Calibration and safety zones are left out, so whatever plays them needs its own."
   :page "The file holds every cue on the grid with its effects. Calibration and safety zones are left out, so whatever plays it needs its own."
   :effects "The file holds the effects that are on in this cell."})

(defn- number-text [n]
  (let [v (double n)]
    (if (== v (Math/rint v)) (str (long v)) (str v))))

(defn- number-cells
  [row label id field value]
  [(driver-fields/label-cell row label)
   {:fx/type commit-field/commit-field
    :fx/key [field :control]
    :grid-pane/row row
    :grid-pane/column 1
    :id id
    :text (number-text value)
    :pref-width 80
    :on-commit (fn [typed]
                 (when-let [v (parse-double (str typed))]
                   {:event/type :export/set :field field :value v}))}])

(defn- export-content
  [{:keys [fx/context]}]
  (let [{:keys [title kind beats fps inputs]} (fx/sub-ctx context subs/dialog-data :export)
        {:keys [exporter errors]} (fx/sub-ctx context export-subs/form)]
    {:fx/type :v-box
     :id "export-dialog"
     :spacing 12
     :padding 20
     :pref-width 440
     :style-class ["container-primary"]
     :children
     [{:fx/type :label
       :id "export-title"
       :text (str "Export " title ": " (:name exporter))}
      {:fx/type :label
       :id "export-about"
       :wrap-text true
       :style-class ["label-secondary"]
       :text (get what-it-holds kind "")}
      {:fx/type :grid-pane
       :hgap 12
       :vgap 8
       :children (-> (number-cells 0 "Beats:" "export-beats" :beats (or beats 0))
                     (into (number-cells 1 "Frames per second:" "export-fps" :fps (or fps 0)))
                     (into (driver-fields/grid-cells {:start-row 2
                                                      :fields (:fields exporter)
                                                      :values inputs
                                                      :errors errors
                                                      :mode :commit
                                                      :event {:event/type :export/set-field}
                                                      :key (:id exporter)})))}
      {:fx/type :h-box
       :alignment :center-right
       :spacing 8
       :children [{:fx/type :button
                   :id "export-cancel"
                   :text "Cancel"
                   :cancel-button true
                   :style-class ["button"]
                   :on-action {:event/type :ui/close-dialog :dialog-id :export}}
                  {:fx/type :button
                   :id "export-save"
                   :text "Export…"
                   :default-button true
                   :disable (boolean (or (nil? exporter) (seq errors)))
                   :style-class ["button" "primary"]
                   :on-action {:event/type :export/save}}]}]}))

(defn export-dialog
  "The Export window, open while [:ui :dialogs :export :open?]."
  [_props]
  {:fx/type common/dialog-stage
   :dialog-id :export
   :own-escape? true
   :title "Export"
   :resizable false
   :content {:fx/type export-content}})
