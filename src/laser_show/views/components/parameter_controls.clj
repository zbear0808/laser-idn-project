(ns laser-show.views.components.parameter-controls
  "The parameter controls of effects and presets, each sending an event template merged
   with its :param-key: :float and :int sliders with a text field, :boolean, :choice,
   :ref-table (a Reroute's), :ilda-file and :text. A colour is three float
   params, :red :green :blue, edited as one by param-color-picker."
  (:require [laser-show.views.components.text :as view-text]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.fonts :as fonts]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.animation.text :as text]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.target-control :as target-control])
  (:import [javafx.event ActionEvent]
           [javafx.scene.control ColorPicker]
           [javafx.scene.paint Color]))

(defn params-vector->map
  "A registry's parameter vector as an array map {key spec} (each spec keeps its :key),
   in the vector's order however many there are."
  [params-vector]
  (apply array-map (mapcat (juxt :key identity) params-vector)))

(defn number-field
  "The text field beside a numeric slider: on Enter or focus loss it dispatches event
   with the typed :text, which the handler parses and clamps; text that sets nothing is
   put back."
  [{:keys [id text event pref-width]}]
  {:fx/type commit-field/commit-field
   :id id
   :text text
   :pref-width pref-width
   :style-class ["text-input" "text-field" "compact"]
   :on-commit (fn [typed] (assoc event :text typed))})

(defn slider-source-id
  "What a parameter's slider stands for, as its press's :source-id: kind, key and what
   its template names (the chain, the effect by instance, item or clips, keyframe,
   modulator field), so a slider re-rendered for another one ends its press."
  [kind k template]
  [kind k (select-keys template (if (some #(some? (get template %)) [:effect-instance-id :item-id :clip-ids])
                                  [:domain :entity-key :col :row :owner-id :effect-instance-id :shared-with :item-id
                                   :show-id :clip-ids :keyframe-idx :param-key]
                                  [:domain :entity-key :effect-path :keyframe-idx :param-key]))])

(def int-slider
  "A whole-number slider's extra props: it stops at each whole number only (no minor
   ticks) and an arrow key moves it by one."
  {:snap-to-ticks true :major-tick-unit 1.0 :minor-tick-count 0 :block-increment 1.0})

(def default-label-width
  "A param control's label width, in pixels, in a list of them."
  80)

(defn param-label
  "A param's label: its spec's :label, else its key's name."
  [param-key param-spec]
  (or (:label param-spec) (name param-key)))

(defn- param-row
  [text label-width & controls]
  {:fx/type :h-box
   :spacing 8
   :alignment :center-left
   :children (into [{:fx/type :label
                     :text text
                     :pref-width label-width
                     :min-width :use-pref-size
                     :style-class ["label-secondary"]}]
                   controls)})

(defn- hinted-row
  [{:keys [hint]} text label-width & controls]
  (cond-> (apply param-row text label-width controls)
    hint (update-in [:children 0] assoc :wrap-text true :tooltip {:fx/type :tooltip :text hint})))

(defn static-value
  "The number a param's slider and field show for its stored value v: v when
   it is a finite number, a modulator's static value when that is
   (reg/get-static-value), else the param's :default, else 0.0."
  [param-spec v]
  (or (cue-timing/finite (reg/get-static-value v (:default param-spec)))
      (:default param-spec)
      0.0))

(defn int-text
  "An :int param's field text for the number v: its whole part, or v as a
   number past the long range."
  [v]
  (let [d (double v)]
    (if (and (<= (double Long/MIN_VALUE) d) (< d (double Long/MAX_VALUE)))
      (str (long d))
      (str d))))

(def mixed-text
  "What a control shows for a value the items it edits don't share (its :mixed?)."
  "Mixed")

(defn param-slider
  "A numeric parameter's slider and text field (int-slider for :int): a modulator shows
   its static value, a stored value that isn't finite the default (static-value); after
   a refused change both show what applies. :mixed? keeps the slider at the value."
  [{:keys [param-key param-spec current-value mixed? on-change-event on-text-event label-width]}]
  (let [{:keys [min max]} param-spec
        value (static-value param-spec current-value)
        is-int? (= :int (:type param-spec))
        display-label (param-label param-key param-spec)]
    (hinted-row param-spec display-label label-width
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-change-event param-key]
               :value (double value)
               :desc (cond-> {:fx/type gesture/slider
                              :id (str "param-" (name param-key) "-slider")
                              :min min
                              :max max
                              :pref-width 150
                              :min-width 60
                              :snap-to-ticks false
                              :major-tick-unit (/ (- max min) 10.0)
                              :gesture {:label (str "Adjust " display-label)
                                        :source-id (slider-source-id :slider param-key on-change-event)
                                        :on-value-changed (assoc on-change-event :param-key param-key)}}
                       is-int? (merge int-slider))}
               {:fx/type number-field
                :id (str "param-" (name param-key) "-field")
                :text (cond
                        mixed? mixed-text
                        is-int? (int-text value)
                        :else (format "%.2f" (double value)))
                :pref-width 55
                :event (assoc on-text-event
                              :param-key param-key
                              :min min
                              :max max
                              :is-int? is-int?)})))

(defn choice-text
  "The text of a choice, a keyword: its label among labels, else its name."
  [labels item]
  (get labels item (name item)))

(defn- param-choice
  [{:keys [param-key param-spec current-value mixed? on-change-event label-width]}]
  (let [{:keys [choices labels]} param-spec
        value (when-not mixed? (if (keyword? current-value) current-value (:default param-spec)))
        display-label (param-label param-key param-spec)]
    (hinted-row param-spec display-label label-width
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-change-event param-key]
               :value value
               :on-change (fn [v] (when (some? v) (assoc on-change-event :param-key param-key :fx/event v)))
               :desc (view-text/combo (cond-> {:fx/type :combo-box
                                               :id (str "param-" (name param-key) "-choice")
                                               :items (vec choices)
                                               :pref-width (if labels 180 150)}
                                        mixed? (assoc :prompt-text mixed-text))
                                      [choice-text labels])})))

(defn- param-checkbox
  [{:keys [param-key param-spec current-value mixed? on-change-event]}]
  (let [value (and (not mixed?) (true? (if (some? current-value) current-value (:default param-spec false))))
        display-label (param-label param-key param-spec)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type applied-value/applied-control
                 :property :selected
                 :address [on-change-event param-key]
                 :value value
                 :on-change (fn [on?] (assoc on-change-event :param-key param-key :fx/event on?))
                 :desc (cond-> {:fx/type :check-box
                                :id (str "param-" (str/replace (name param-key) "?" "") "-check")
                                :text display-label}
                         mixed? (assoc :indeterminate true)
                         (:hint param-spec) (assoc :tooltip {:fx/type :tooltip :text (:hint param-spec)}))}]}))

(defn color-channel
  "A colour channel as the colour controls show it, 0.0-1.0: a number, clamped; an off
   modulator's static value; an on one's range middle, else its :value; else 1.0."
  ^double [v]
  (let [middle (fn [{lo :min hi :max}]
                 (when (and (number? lo) (number? hi)) (/ (+ (double lo) (double hi)) 2.0)))
        kept #(let [x (:value %)] (when (number? x) x))
        x (cond
            (number? v) v
            (reg/active-modulator? v) (or (middle v) (kept v))
            (reg/modulated? v) (or (kept v) (middle v))
            :else nil)]
    (if-let [x (cue-timing/finite x)]
      (Math/clamp (double x) 0.0 1.0)
      1.0)))

(defn- normalized-color
  ^Color [red green blue]
  (Color/color (color-channel red) (color-channel green) (color-channel blue)))

(defn- send-picked-color!
  [event ^ActionEvent e]
  (let [^Color c (.getValue ^ColorPicker (.getSource e))]
    (when c
      (events/dispatch! (assoc event :color [(.getRed c) (.getGreen c) (.getBlue c)])))))

(def ^:private mixed-color
  (Color/color 1.0 1.0 0.999))

(def ^:private mixed-picker-style
  "-fx-color-label-visible: false; -fx-color-rect-width: 0; -fx-color-rect-height: 0;")

(defn color-picker
  "A colour picker showing :red :green :blue of :current-params (0.0-1.0); a pick sends
   :event with :color [r g b], plain data. An open palette's colour is a preview, not an
   edit; after a refused pick it shows what applies. :mixed? shows no colour."
  [{:keys [current-params event mixed?] :as props}]
  (let [{:keys [red green blue]} current-params]
    {:fx/type applied-value/applied-control
     :property :value
     :address [event :color]
     :value (if mixed? mixed-color (normalized-color red green blue))
     :desc (cond-> (-> props
                       (dissoc :current-params :event :mixed? :fx/context)
                       (assoc :fx/type :color-picker
                              :on-action #(send-picked-color! event %)))
             mixed? (assoc :style mixed-picker-style))}))

(defn- param-color-picker
  [{:keys [current-params on-change-event label-width]}]
  (param-row "Color" label-width
             {:fx/type color-picker
              :id "param-color-picker"
              :current-params current-params
              :event on-change-event
              :pref-width 100}))

(defn- ref-menu-items
  [rows pick-action]
  (into []
        (keep (fn [{:keys [kind text checked? taken? target]}]
                (case kind
                  :header {:fx/type :menu-item :text text :disable true :style-class ["menu-item" "target-menu-header"]}
                  :separator {:fx/type :separator-menu-item}
                  (:ref :group) {:fx/type :menu-item
                                       :text (str (if checked? "✓ " "   ") text)
                                       :disable (boolean taken?)
                                       :on-action (pick-action target)}
                  nil)))
        rows))

(defn- place-rows
  [ctx ref]
  (target-control/menu-model (assoc ctx :scope :places :lane [ref])))

(defn- place-picker
  [id text rows pick-action]
  {:fx/type :menu-button
   :id id
   :text text
   :focus-traversable false
   :min-width :use-pref-size
   :style-class ["menu-button" "target-chip" "reroute-place"]
   :items (ref-menu-items rows pick-action)})

(defn- table-entries
  [table order]
  (let [rank (zipmap order (range))]
    (sort-by (fn [[from]] [(get rank from Long/MAX_VALUE) (str from)])
             (filter (comp keyword? key) table))))

(defn- from-rows
  [ctx table from]
  (mapv #(cond-> % (and (contains? table (:ref %)) (not= from (:ref %))) (assoc :taken? true))
        (place-rows ctx from)))

(defn- param-ref-table
  [{:keys [fx/context param-key param-spec current-value on-change-event label-width]}]
  (let [table (if (map? current-value) current-value (:default param-spec))
        {:keys [names] :as ctx} (target-control/menu-context context)
        order (keep :ref (place-rows ctx nil))
        candidates (vec (concat (remove #{:all} order) [:all]))
        free (u/seek #(not (contains? table %)) candidates)
        moves (zone-remap/table-moves table #(contains? (:groups names) %))
        edit-event #(assoc on-change-event :event/type :chain/edit-ref-table :param-key param-key :edit %)
        text #(targets/ref-name names %)]
    (param-row (param-label param-key param-spec) label-width
               {:fx/type :v-box
                :id "reroute-table"
                :h-box/hgrow :always
                :spacing 4
                :children (conj (u/mapv-indexed
                                 (fn [i [from to]]
                                   {:fx/type :h-box
                                    :alignment :center-left
                                    :spacing 6
                                    :style-class ["reroute-row"]
                                    :children (cond-> [(place-picker (str "reroute-from-" i) (text from) (from-rows ctx table from)
                                                                     #(edit-event {:op :from :from from :put %}))
                                                       {:fx/type :label :text "→" :style-class ["label" "reroute-arrow"]}
                                                       (place-picker (str "reroute-to-" i) (text to) (place-rows ctx to)
                                                                     #(edit-event {:op :to :from from :put %}))
                                                       {:fx/type :button
                                                        :id (str "reroute-remove-" i)
                                                        :text "×"
                                                        :focus-traversable false
                                                        :style-class ["button" "quiet"]
                                                        :tooltip {:fx/type :tooltip :text (str "Stop moving " (text from))}
                                                        :on-action (edit-event {:op :remove :from from})}]
                                                (not (contains? moves from))
                                                (conj {:fx/type :label
                                                       :id (str "reroute-idle-" i)
                                                       :text "moves nothing"
                                                       :style-class ["label" "hint"]}))})
                                 (table-entries table order))
                                {:fx/type :button
                                 :id "reroute-add-row"
                                 :text "+ Add"
                                 :disable (nil? free)
                                 :focus-traversable false
                                 :style-class ["button"]
                                 :tooltip {:fx/type :tooltip :text "A new row: pick the place a picture is drawn into, then where it goes"}
                                 :on-action (edit-event {:op :add :refs candidates})})})))

(defn- param-ilda-file
  [{:keys [param-key param-spec current-value label-width]}]
  (param-row (param-label param-key param-spec) label-width
             {:fx/type :label
              :id "ilda-file-label"
              :text (ilda/file-text current-value)}))

(defn- param-text
  [{:keys [param-key param-spec current-value current-params on-change-event label-width]}]
  (let [font (:font current-params)
        typed (text/box-text current-value)
        drawn (text/shown-text current-value font)]
    (param-row (param-label param-key param-spec) label-width
               {:fx/type :v-box
                :spacing 2
                :children (cond-> [{:fx/type commit-field/commit-field
                                    :id (str "param-" (name param-key) "-text")
                                    :text typed
                                    :pref-width 180
                                    :style-class ["text-input" "text-field" "compact"]
                                    :on-commit (fn [t] (assoc on-change-event :param-key param-key :value t))}]
                            (not= typed drawn)
                            (conj {:fx/type :label
                                   :id (str "param-" (name param-key) "-drawn")
                                   :style-class ["label-secondary"]
                                   :text (str (:name (fonts/font-of font)) " draws “" drawn "”")}))})))

(defn param-control
  "The control for the param-spec's :type: slider, choice, check box, a Reroute's ref
   table, ILDA file or text (as typed, with what the item's :font, from
   :current-params, draws of it when that differs)."
  [{:keys [param-spec] :as props}]
  (case (:type param-spec :float)
    :choice {:fx/type param-choice
             :param-key (:param-key props)
             :param-spec param-spec
             :current-value (:current-value props)
             :mixed? (:mixed? props)
             :on-change-event (:on-change-event props)
             :label-width (:label-width props)}
    :ref-table {:fx/type param-ref-table
                :param-key (:param-key props)
                :param-spec param-spec
                :current-value (:current-value props)
                :on-change-event (:on-change-event props)
                :label-width (:label-width props)}
    :text {:fx/type param-text
           :param-key (:param-key props)
           :param-spec param-spec
           :current-value (:current-value props)
           :current-params (:current-params props)
           :on-change-event (:on-change-event props)
           :label-width (:label-width props)}
    :ilda-file {:fx/type param-ilda-file
                :param-key (:param-key props)
                :param-spec param-spec
                :current-value (:current-value props)
                :label-width (:label-width props)}
    :boolean {:fx/type param-checkbox
              :param-key (:param-key props)
              :param-spec param-spec
              :current-value (:current-value props)
              :mixed? (:mixed? props)
              :on-change-event (:on-change-event props)}
    {:fx/type param-slider
     :param-key (:param-key props)
     :param-spec param-spec
     :current-value (:current-value props)
     :mixed? (:mixed? props)
     :on-change-event (:on-change-event props)
     :on-text-event (:on-text-event props)
     :label-width (:label-width props)}))

(defn- preset-param-rows
  [params-map current-params {:keys [on-change-event on-text-event on-color-event label-width mixed]}]
  (vec
   (for [[param-key param-spec] params-map
         :when (not (and (:color-group? param-spec) (#{:green :blue} param-key)))]
     (if (and (:color-group? param-spec) (= :red param-key))
       {:fx/type param-color-picker
        :fx/key param-key
        :current-params current-params
        :on-change-event on-color-event
        :label-width label-width}
       {:fx/type param-control
        :fx/key param-key
        :param-key param-key
        :param-spec param-spec
        :current-value (get current-params param-key)
        :mixed? (contains? mixed param-key)
        :current-params current-params
        :on-change-event on-change-event
        :on-text-event on-text-event
        :label-width label-width}))))

(defn- in-use?
  [params-map current-params]
  (boolean (some (fn [[k {:keys [default type choices] :as spec}]]
                   (let [v (get current-params k)]
                     (case type
                       :choice (contains? (disj (set choices) default :off) v)
                       :boolean (and (boolean? v) (not= default v))
                       (not (== (double default) (double (static-value spec v)))))))
                 params-map)))

(defn- section-text
  [{:keys [label optional?]} params-map current-params]
  (cond
    (not optional?) label
    (in-use? params-map current-params) (str label " · in use")
    :else (str label " · off")))

(defn- headed-rows
  [params-map current-params opts]
  (into []
        (mapcat (fn [entries]
                  (let [heading (:heading (val (first entries)))]
                    (cond->> (preset-param-rows entries current-params opts)
                      heading (cons {:fx/type :label
                                     :fx/key [:heading heading]
                                     :text heading
                                     :style-class ["label" "section-title"]})))))
        (partition-by (comp :heading val) params-map)))

(defn preset-param-sections
  "preset-def's params for current-params, without its :idle-keys: the rows of no :section,
   then a pane per :section, its rows under their :heading, an :optional? one's title saying
   whether it is in use. opts' :mixed is the keys that several items differ in."
  [{preset-id :id :keys [parameters sections idle-keys]} current-params opts]
  (let [idle (if idle-keys (idle-keys current-params) #{})
        by-section (group-by (comp :section val) (remove (comp idle key) (params-vector->map parameters)))]
    (into (preset-param-rows (get by-section nil) current-params opts)
          (map (fn [{:keys [id open?] :as section}]
                 (let [entries (get by-section id)]
                   {:fx/type :titled-pane
                    :fx/key [preset-id id]
                    :id (str "param-section-" (name id))
                    :style-class ["titled-pane" "param-section"]
                    :text (section-text section entries current-params)
                    :expanded (boolean open?)
                    :animated false
                    :content {:fx/type :v-box
                              :spacing 6
                              :children (headed-rows entries current-params opts)}})))
          sections)))

(defn shown-params
  "params-map's [key spec] entries a parameter list shows: all but a spec whose
   :hidden-when names a param that is true in current-params (Scale's Y Scale
   under Uniform)."
  [params-map current-params]
  (remove (fn [[_ spec]]
            (when-let [k (:hidden-when spec)]
              (true? (get current-params k))))
          params-map))

(defn param-controls-list
  "A control per parameter of params-map it shows (shown-params), each label
   default-label-width wide."
  [{:keys [params-map current-params on-change-event on-text-event]}]
  {:fx/type :v-box
   :spacing 6
   :children (vec
              (for [[param-key param-spec] (shown-params params-map current-params)]
                {:fx/type param-control
                 :param-key param-key
                 :param-spec param-spec
                 :current-value (get current-params param-key)
                 :current-params current-params
                 :on-change-event on-change-event
                 :on-text-event on-text-event
                 :label-width default-label-width}))})
