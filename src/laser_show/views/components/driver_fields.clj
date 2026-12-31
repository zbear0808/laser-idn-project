(ns laser-show.views.components.driver-fields
  "An output driver's settings, built from its field specs: a text field (:host :string
   :int), a combo (:choice), a check box (:boolean), ids driver-field-<key> and its
   problem driver-field-<key>-error. :live mode (Add Projector) sends each keystroke;
   :commit mode (projector settings) applies on Enter or focus loss only text
   driver/coerce-field takes."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [laser-show.output.driver :as driver]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field])
  (:import [javafx.scene.control TextField]))

(defn- field-id [ids k]
  (get ids k (str "driver-field-" (name k))))

(defn- text-of [v]
  (if (nil? v) "" (str v)))

(defn- control
  [{:keys [spec id value mode event disable]}]
  (let [{k :key type :type :keys [options hint]} spec
        with-value (fn [v] (assoc event :key k :value v))]
    (case type
      :choice {:fx/type applied-value/applied-control
               :property :value
               :address [event k]
               :value value
               :on-change with-value
               :desc (text/combo {:fx/type :combo-box
                                  :id id
                                  :max-width Double/MAX_VALUE
                                  :items (mapv first options)
                                  :disable (boolean disable)}
                                 (into {} (map (fn [[v text]] [v (str text)])) options))}
      :boolean {:fx/type applied-value/applied-control
                :property :selected
                :address [event k]
                :value (true? value)
                :on-change with-value
                :desc {:fx/type :check-box
                       :id id
                       :disable (boolean disable)}}
      (if (= :live mode)
        {:fx/type fx/ext-on-instance-lifecycle
         :on-created (let [initial (text-of value)]
                       (fn [^TextField field] (.setText field initial)))
         :desc {:fx/type :text-field
                :id id
                :prompt-text (or hint "")
                :pref-width 180
                :disable (boolean disable)
                :style-class ["text-input" "text-field"]
                :on-text-changed (with-value :fx/event)}}
        {:fx/type commit-field/commit-field
         :id id
         :text (text-of value)
         :pref-width 150
         :disable disable
         :on-commit (fn [typed]
                      (let [result (driver/coerce-field spec typed)]
                        (when-not (contains? result :error)
                          (with-value typed))))}))))

(defn label-cell
  "A form row's label, in a grid pane's first column at row."
  [row text]
  {:fx/type :label
   :fx/key [:label row]
   :grid-pane/row row
   :grid-pane/column 0
   :text text
   :min-width :use-pref-size
   :style-class ["label-secondary"]})

(defn grid-cells
  "One grid row per field spec from :start-row: its label, its control and any :errors
   problem under it, so a form's own rows line up. Each change dispatches :event with
   :key and :value. :ids {key id} names controls whose id isn't driver-field-<key>;
   a label's is its control's with -label."
  [{:keys [fields ids values errors mode event disable start-row key]}]
  (vec
   (mapcat (fn [row {k :key :keys [label] :as spec}]
             (let [r (+ start-row (* 2 row))
                   id (field-id ids k)]
               (cond-> [(assoc (label-cell r (str label ":")) :fx/key [key k :label] :id (str id "-label"))
                        {:fx/type control
                         :fx/key [key k :control]
                         :grid-pane/row r
                         :grid-pane/column 1
                         :spec spec
                         :id id
                         :value (get values k)
                         :mode mode
                         :event event
                         :disable disable}]
                 (get errors k)
                 (conj {:fx/type :label
                        :fx/key [key k :error]
                        :grid-pane/row (inc r)
                        :grid-pane/column 1
                        :id (str id "-error")
                        :text (get errors k)
                        :style-class ["label-error"]}))))
           (range)
           fields)))
