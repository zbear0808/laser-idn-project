(ns laser-show.views.dialogs.add-projector-manual
  "Dialog for adding a projector by hand: its Type (the installed output drivers, IDN first), then
   its fields: IDN's under the form's own keys, any other's in its :driver-config
   (views/components/driver_fields). Add stays off until they can be used
   (projector-subs/add-manual-form). Add sends no values: its handler
   (:projectors/submit-manual-form) adds what the form holds when it runs."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.idn.stream :as stream]
            [laser-show.subs :as subs]
            [laser-show.subs.projectors :as projector-subs]
            [laser-show.views.components.driver-fields :as driver-fields]
            [laser-show.views.dialogs.common :as common]))

(defn- type-combo
  [types driver]
  (text/combo {:fx/type :combo-box
               :id "add-projector-driver-combo"
               :fx/key :type
               :grid-pane/row 0
               :grid-pane/column 1
               :items (mapv :id types)
               :value driver
               :pref-width 280
               :on-value-changed {:event/type :projectors/set-manual-driver :driver :fx/event}}
              (u/map-into :id :name types)))

(def ^:private idn-looks
  {:host {:id "add-projector-host" :prompt "192.168.1.100" :width 180}
   :port {:id "add-projector-port" :prompt (str stream/IDN_PORT) :width 80}
   :service-id {:id "add-projector-service" :prompt "0" :width 80}})

(defn- idn-note
  [row k suffix text style-class]
  {:fx/type :label
   :id (str (get-in idn-looks [k :id]) "-" suffix)
   :fx/key [:idn k suffix]
   :grid-pane/row row
   :grid-pane/column 1
   :text text
   :wrap-text true
   :max-width 280
   :style-class [style-class]})

(defn- idn-cells
  [start-row fields values errors host-warning]
  (vec
   (mapcat (fn [row {k :key :keys [label]}]
             (let [{:keys [id prompt width]} (idn-looks k)]
               (cond-> [(driver-fields/label-cell row (str label ":"))
                        {:fx/type :text-field
                         :id (str id "-field")
                         :fx/key [:idn k]
                         :grid-pane/row row
                         :grid-pane/column 1
                         :text (str (get values k))
                         :prompt-text prompt
                         :pref-width width
                         :max-width width
                         :style-class ["text-input" "text-field"]
                         :on-text-changed {:event/type :ui/update-dialog-data
                                           :dialog-id :add-projector-manual
                                           :updates {k :fx/event}}}]
                 (get errors k) (conj (idn-note (inc row) k "error" (get errors k) "label-error"))
                 (and host-warning (= :host k)) (conj (idn-note (inc row) k "warning" host-warning "label-warning")))))
           (iterate #(+ 2 %) start-row)
           fields)))

(defn- shown-values
  [fields inputs]
  (into {} (map (fn [{k :key :as spec}]
                  [k (if (some? (get inputs k)) (get inputs k) (:default spec))]))
        fields))

(defn- add-projector-form
  [{:keys [fx/context]}]
  (let [dialog-data (fx/sub-ctx context subs/dialog-data :add-projector-manual)
        types (fx/sub-ctx context projector-subs/add-manual-types)
        {:keys [driver fields inputs errors host-warning can-add? default-name]} (fx/sub-ctx context projector-subs/add-manual-form)
        values (shown-values fields inputs)
        shown-errors (select-keys errors (keep (fn [[k v]] (when-not (str/blank? (str v)) k)) inputs))
        name-value (or (:name dialog-data) "")]
    {:fx/type :v-box
     :spacing 16
     :padding 20
     :style-class ["container-primary"]
     :pref-width 400
     :children [{:fx/type :label
                 :text "Add Projector Manually"
                 :style-class ["header-primary"]}
                {:fx/type :label
                 :id "add-projector-intro"
                 :text "Choose the output type and enter its connection details. It's added off: turn it on from its card."
                 :wrap-text true
                 :style-class ["label-secondary"]}
                {:fx/type :grid-pane
                 :id "add-projector-grid"
                 :hgap 8
                 :vgap 6
                 :children (-> [(driver-fields/label-cell 0 "Type:")
                                (type-combo types driver)
                                (driver-fields/label-cell 2 "Name:")
                                {:fx/type :text-field
                                 :id "add-projector-name-field"
                                 :fx/key :name
                                 :grid-pane/row 2
                                 :grid-pane/column 1
                                 :text name-value
                                 :prompt-text (or default-name "My Projector")
                                 :pref-width 280
                                 :style-class ["text-input" "text-field"]
                                 :on-text-changed {:event/type :ui/update-dialog-data
                                                   :dialog-id :add-projector-manual
                                                   :updates {:name :fx/event}}}]
                               (into (if (= :idn driver)
                                       (idn-cells 4 fields values shown-errors host-warning)
                                       (driver-fields/grid-cells
                                        {:start-row 4
                                         :key driver
                                         :fields fields
                                         :values values
                                         :errors shown-errors
                                         :mode :live
                                         :event {:event/type :projectors/set-manual-field}}))))}
                {:fx/type :h-box
                 :spacing 8
                 :alignment :center-right
                 :children [{:fx/type :button
                             :id "add-projector-cancel-button"
                             :text "Cancel"
                             :style-class ["button"]
                             :cancel-button true
                             :on-action {:event/type :ui/close-dialog
                                         :dialog-id :add-projector-manual}}
                            {:fx/type :button
                             :id "add-projector-confirm-button"
                             :text "Add Projector"
                             :style-class ["button" "primary"]
                             :disable (not can-add?)
                             :on-action {:event/type :projectors/submit-manual-form}}]}]}))

(defn add-projector-manual-dialog
  [_]
  {:fx/type common/dialog-stage
   :dialog-id :add-projector-manual
   :own-escape? true
   :title "Add Projector"
   :fit-to-content? true
   :content {:fx/type add-projector-form}})
