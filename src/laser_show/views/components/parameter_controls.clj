(ns laser-show.views.components.parameter-controls
  "Unified parameter control components for effects and presets.
   
   All controls use an event-template pattern for flexible event routing.
   Event templates are maps that get merged with parameter-specific keys
   like :param-key when the control fires an event.
   
   Supported parameter types:
   - :float / :int - Numeric slider with text field
   - :bool - Checkbox
   - :choice - Combo box dropdown (its :labels name the choices)
   - :ref, :ref-list - Where a zone pattern takes its picture from, and its
     places (zones plan Z5): chips and the Target menu's rows
   - :ref-table - A Reroute's {from to} table: a row of two place pickers
     per entry
   - :step-list - A step grid's steps (zones plan Z6): how many
   - :ilda-file - The ILDA file a clip plays, as text: it is chosen when the
     clip is imported
   
   Note: Color parameters are now handled as separate :red, :green, :blue floats
   for modulator support. Use param-color-picker (or color-picker, without its
   label) when you need a unified color picker interface that reads/writes
   these separate RGB params; it sends the picked colour as plain data.
   
   Usage:
   ```clojure
   {:fx/type param-control
    :param-key :x-scale
    :param-spec {:min 0.0 :max 2.0 :default 1.0 :type :float}
    :current-value 1.5
    :on-change-event {:event/type :my/update-param}}
   ```"
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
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
  "Convert effect/preset parameters from vector format (registry) to map format (UI).
   
   Registry format: [{:key :x-scale :default 1.0 :min 0.0 :max 2.0} ...]
   UI format: {:x-scale {:key :x-scale :default 1.0 :min 0.0 :max 2.0} ...}
   
   This makes it easier to look up parameter specs by key in the UI.
   Note: The :key field is preserved in the spec for convenience. An array
   map, so the lists show the parameters in their order however many there
   are (a zone pattern has 13)."
  [params-vector]
  (apply array-map (mapcat (juxt :key identity) params-vector)))

(defn number-field
  "The text field beside a numeric parameter's slider, showing text. On
   Enter, or when it loses focus, it dispatches event with what was typed as
   :text (commit-field reads it on the FX thread), which the handler parses
   and clamps (events.helpers/parse-number-text); text that sets nothing is
   put back. Props: :id, :text, :event, :pref-width, :style."
  [{:keys [id text event pref-width style]}]
  {:fx/type commit-field/commit-field
   :id id
   :text text
   :pref-width pref-width
   :style-class ["text-field" "param-text-field"]
   :style style
   :on-commit (fn [typed] (assoc event :text typed))})

(defn slider-source-id
  "What a parameter's slider stands for, as its press's :source-id
   (gesture/slider): kind and key, and what its event template names: the
   chain (:domain :entity-key, or a cue's :col :row), the effect by its
   instance (:effect-instance-id, with :owner-id), a cue item by its
   :item-id (the preset editor's) or a show's clip by its :show-id and
   :clip-id (the clip inspector's), or by its place (:effect-path) for a
   template that names neither, the keyframe it edits (:keyframe-idx) and,
   for a modulator's field, the parameter (:param-key). Re-rendered for
   another effect or item under the same label, the slider stands for
   another control, so its press ends (reactivity plan 16); moved with its
   effect, it doesn't."
  [kind k template]
  [kind k (select-keys template (if (some #(some? (get template %)) [:effect-instance-id :item-id :clip-id])
                                  [:domain :entity-key :col :row :owner-id :effect-instance-id :item-id
                                   :show-id :clip-id :keyframe-idx :param-key]
                                  [:domain :entity-key :effect-path :keyframe-idx :param-key]))])

(def int-slider
  "What a slider for a whole number (an :int parameter, or an :int field of
   a modulator) adds to its props: it stops at each whole number and
   nowhere between (no minor ticks: JavaFX's default three let it stop at
   quarters), and an arrow key moves it by one. The handlers round what it
   sends mid-drag as well (params/param-value)."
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

(defn param-slider
  "Slider control for numeric parameters with editable text field.
   
   Supports both :float and :int parameter types.
   Int parameters step by whole numbers (int-slider) and display as integers.
   
   A modulator map shows its static value, and a stored value that isn't a
   finite number the param's default (static-value).
   
   The slider and the field show the value that applies after a change the
   app refused (the show lock) too: applied-value, commit-field.
   
   Props:
   - :param-key - Parameter key (e.g., :x-scale)
   - :param-spec - Parameter specification {:min :max :default :type :label ...}
   - :current-value - Current parameter value
   - :on-change-event - Event template with :param-key and :fx/event added for slider changes
   - :on-text-event - Event template with :param-key, :min, :max, :is-int?
     and the typed :text added for the text field (number-field)
   - :label-width - Label width"
  [{:keys [param-key param-spec current-value on-change-event on-text-event label-width]}]
  (let [{:keys [min max]} param-spec
        value (static-value param-spec current-value)
        is-int? (= :int (:type param-spec))
        display-label (param-label param-key param-spec)]
    (param-row display-label label-width
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-change-event param-key]
               :value (double value)
               :desc (cond-> {:fx/type gesture/slider
                              :id (str "param-" (name param-key) "-slider")
                              :min min
                              :max max
                              :pref-width 150
                              :snap-to-ticks false
                              :major-tick-unit (/ (- max min) 10.0)
                              :gesture {:label (str "Adjust " display-label)
                                        :source-id (slider-source-id :slider param-key on-change-event)
                                        :on-value-changed (assoc on-change-event :param-key param-key)}}
                       is-int? (merge int-slider))}
               {:fx/type number-field
                :id (str "param-" (name param-key) "-field")
                :text (if is-int?
                        (int-text value)
                        (format "%.2f" (double value)))
                :pref-width 55
                :style "-fx-font-size: 11; -fx-padding: 2 4;"
                :event (assoc on-text-event
                              :param-key param-key
                              :min min
                              :max max
                              :is-int? is-int?)})))

(defn choice-text
  "A choice as its param says it: its :labels' text, else its name."
  [param-spec item]
  (if (some? item) (get (:labels param-spec) item (name item)) ""))

(defn- param-choice
  [{:keys [param-key param-spec current-value on-change-event label-width id]}]
  (let [{:keys [choices labels]} param-spec
        value (if (keyword? current-value) current-value (:default param-spec))
        display-label (param-label param-key param-spec)
        text #(choice-text param-spec %)]
    (param-row display-label label-width
              {:fx/type applied-value/applied-control
               :property :value
               :address [on-change-event param-key]
               :value value
               :on-change (fn [v] (when (some? v) (assoc on-change-event :param-key param-key :fx/event v)))
               :desc {:fx/type :combo-box
                      :id (or id (str "param-" (name param-key) "-choice"))
                      :items (vec (or choices []))
                      :pref-width (if labels 180 150)
                      :button-cell (fn [item] {:text (text item)})
                      :cell-factory {:fx/cell-type :list-cell
                                     :describe (fn [item] {:text (text item)})}}})))

(defn- param-checkbox
  [{:keys [param-key param-spec current-value on-change-event]}]
  (let [value (if (some? current-value) current-value (:default param-spec false))
        display-label (param-label param-key param-spec)]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type applied-value/applied-control
                 :property :selected
                 :address [on-change-event param-key]
                 :value value
                 :on-change (fn [on?] (assoc on-change-event :param-key param-key :fx/event on?))
                 :desc {:fx/type :check-box
                        :id (str "param-" (str/replace (name param-key) "?" "") "-check")
                        :text display-label}}]}))

(defn color-channel
  "A colour channel's value as the colour controls show it, 0.0-1.0: a
   number, clamped; a modulator that is off, its static value (the :value
   it keeps, else the middle of its range, as reg/get-static-value); one
   that is on, the middle of its range, which it moves about, else its
   :value; full (1.0) for nothing there or anything else.
   
   Example: (color-channel {:type :sine :active? false :min 0.0 :max 1.0 :value 0.25}) => 0.25"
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

(defn color-picker
  "A colour picker showing the colour of :red, :green and :blue in
   :current-params (normalized, 0.0-1.0). The user's pick sends :event
   with that colour as :color [red green blue] (send-picked-color!): plain
   data, never the picker or its ActionEvent. A colour it shows while its
   palette or custom colour dialog is open is a preview, not an edit. After
   a pick the app refused, or that changed nothing, it shows the colour
   that applies again (applied-value).
   Props: :current-params, :event, and the :color-picker's own (:id,
   :style, :pref-width)."
  [{:keys [current-params event] :as props}]
  (let [{:keys [red green blue]} current-params]
    {:fx/type applied-value/applied-control
     :property :value
     :address [event :color]
     :value (normalized-color red green blue)
     :desc (-> props
               (dissoc :current-params :event :fx/context)
               (assoc :fx/type :color-picker
                      :on-action #(send-picked-color! event %)))}))

(defn- param-color-picker
  [{:keys [current-params on-change-event label-width]}]
  (param-row "Color" label-width
             {:fx/type color-picker
              :id "param-color-picker"
              :current-params current-params
              :event on-change-event
              :pref-width 100}))

(defn- send-value!
  [on-change-event param-key v]
  (events/dispatch! (assoc on-change-event :param-key param-key :value v)))

(defn- ref-menu-items
  [rows on-pick]
  (into []
        (keep (fn [{:keys [kind text checked? taken? target]}]
                (case kind
                  :header {:fx/type :menu-item :text text :disable true :style-class ["menu-item" "target-menu-header"]}
                  :separator {:fx/type :separator-menu-item}
                  (:ref :group) {:fx/type :menu-item
                                       :text (str (if checked? "✓ " "   ") text)
                                       :disable (boolean taken?)
                                       :on-action (fn [_] (on-pick target))}
                  nil)))
        rows))

(defn- place-text
  [names ref]
  (cond
    (= :lane/lasers ref) "Every laser"
    (= :any ref) "Everything the cue draws"
    :else (targets/ref-name names ref)))

(defn- refs-of [value default]
  (vec (distinct (filter keyword? (if (sequential? value) value default)))))

(defn param-ref-list
  "A zone pattern's places, in order (:ref-list): a chip per place, its ×
   taking it out, then + ▾, the Target menu's :pattern rows (Every laser,
   All, the groups), a click putting a place in or taking it
   out. With :pair? (Swap) two pickers instead, the lane's first two places.
   Props: param-control's, and :pair?."
  [{:keys [fx/context param-key param-spec current-value on-change-event label-width pair?]}]
  (let [refs (refs-of current-value (:default param-spec))
        {:keys [names] :as ctx} (target-control/menu-context context)
        rows #(target-control/menu-model (assoc ctx :scope :pattern :lane %))
        send! #(send-value! on-change-event param-key %)
        text #(place-text names %)]
    (assoc
     (apply
      param-row (param-label param-key param-spec) label-width
      (if pair?
        (let [[a b] [(get refs 0 :auto/left) (get refs 1 :auto/right)]
              picker (fn [i ref]
                        {:fx/type :menu-button
                         :id (str "zone-pattern-pair-" i)
                         :text (text ref)
                         :focus-traversable false
                         :min-width :use-pref-size
                         :style-class ["menu-button" "target-chip" "zone-pattern-place"]
                         :items (ref-menu-items (rows [ref]) #(send! (assoc (into refs (drop (count refs)) [:auto/left :auto/right]) i %)))})]
          [(picker 0 a) {:fx/type :label :text "⇄" :style-class ["label" "zone-pattern-arrow"]} (picker 1 b)])
        [{:fx/type :flow-pane
          :h-box/hgrow :always
          :hgap 6
          :vgap 4
          :alignment :center-left
          :children (conj (u/mapv-indexed
                                (fn [i ref]
                                  {:fx/type :h-box
                                   :alignment :center-left
                                   :spacing 2
                                   :style-class ["zone-pattern-place"]
                                   :children [{:fx/type :label :text (text ref) :style-class ["label" "zone-pattern-place-name"]}
                                              {:fx/type :button
                                               :id (str "zone-pattern-place-remove-" i)
                                               :text "×"
                                               :focus-traversable false
                                               :style-class ["button" "zone-pattern-place-remove"]
                                               :tooltip {:fx/type :tooltip :text (str "Take " (text ref) " out")}
                                               :on-action (fn [_] (send! (into (subvec refs 0 i) (subvec refs (inc i)))))}]})
                                refs)
                          {:fx/type :menu-button
                           :id "zone-pattern-lane-add"
                           :text "+"
                           :focus-traversable false
                           :style-class ["menu-button" "target-chip" "zone-pattern-place-add"]
                           :tooltip {:fx/type :tooltip :text "Put a place in, or take one out"}
                           :items (ref-menu-items (rows refs)
                                                  #(send! (if (some #{%} refs) (filterv (fn [r] (not= r %)) refs) (conj refs %))))})}]))
     :id "zone-pattern-lane")))

(defn- place-rows
  [ctx ref]
  (into [] (remove #(= :lane/lasers (:ref %))) (target-control/menu-model (assoc ctx :scope :pattern :lane [ref]))))

(defn- param-ref
  [{:keys [fx/context param-key param-spec current-value on-change-event label-width]}]
  (let [ref (if (keyword? current-value) current-value (:default param-spec))
        {:keys [names] :as ctx} (target-control/menu-context context)
        rows (into [{:kind :ref :ref :any :text "Everything the cue draws" :checked? (= :any ref) :target :any}]
                   (place-rows ctx ref))]
    (param-row (param-label param-key param-spec) label-width
              {:fx/type :menu-button
               :id (str "zone-pattern-" (name param-key))
               :text (place-text names ref)
               :focus-traversable false
               :min-width :use-pref-size
               :style-class ["menu-button" "target-chip"]
               :items (ref-menu-items rows #(send-value! on-change-event param-key %))})))

(defn- place-picker
  [id text rows on-pick]
  {:fx/type :menu-button
   :id id
   :text text
   :focus-traversable false
   :min-width :use-pref-size
   :style-class ["menu-button" "target-chip" "zone-pattern-place"]
   :items (ref-menu-items rows on-pick)})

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
        edit! #(events/dispatch! (edit-event %))
        text #(place-text names %)]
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
                                                                     #(edit! {:op :from :from from :put %}))
                                                       {:fx/type :label :text "→" :style-class ["label" "zone-pattern-arrow"]}
                                                       (place-picker (str "reroute-to-" i) (text to) (place-rows ctx to)
                                                                     #(edit! {:op :to :from from :put %}))
                                                       {:fx/type :button
                                                        :id (str "reroute-remove-" i)
                                                        :text "×"
                                                        :focus-traversable false
                                                        :style-class ["button" "zone-pattern-place-remove"]
                                                        :tooltip {:fx/type :tooltip :text (str "Stop moving " (text from))}
                                                        :on-action (edit-event {:op :remove :from from})}]
                                                (not (contains? moves from))
                                                (conj {:fx/type :label
                                                       :id (str "reroute-idle-" i)
                                                       :text "moves nothing"
                                                       :style-class ["label" "zone-pattern-hint"]}))})
                                 (table-entries table order))
                                {:fx/type :button
                                 :id "reroute-add-row"
                                 :text "+ Add"
                                 :disable (nil? free)
                                 :focus-traversable false
                                 :style-class ["button-secondary"]
                                 :tooltip {:fx/type :tooltip :text "A new row: pick the place a picture is drawn into, then where it goes"}
                                 :on-action (edit-event {:op :add :refs candidates})})})))

(defn- step-count-text
  [steps]
  (let [n (if (sequential? steps) (count steps) 0)]
    (case n
      0 "No steps yet"
      1 "1 step"
      (str n " steps"))))

(defn- param-step-list
  [{:keys [param-key param-spec current-value on-change-event label-width]}]
  (param-row (param-label param-key param-spec) label-width
             {:fx/type :label
              :id "zone-pattern-step-count"
              :text (step-count-text current-value)
              :style-class ["label"]}
             {:fx/type :button
              :id "zone-pattern-edit-grid"
              :text "Edit grid…"
              :focus-traversable false
              :style-class ["button-secondary"]
              :on-action {:event/type :step-grid/open
                          :target (select-keys on-change-event [:domain :entity-key :effect-instance-id])}}))

(defn- param-ilda-file
  [{:keys [param-key param-spec current-value label-width]}]
  (param-row (param-label param-key param-spec) label-width
             {:fx/type :label
              :id "ilda-file-label"
              :text (ilda/file-text current-value)}))

(defn- param-text
  [{:keys [param-key param-spec current-value on-change-event label-width]}]
  (let [text (text/shown-text current-value)]
    (param-row (param-label param-key param-spec) label-width
               {:fx/type commit-field/commit-field
                :id (str "param-" (name param-key) "-text")
                :text text
                :pref-width 180
                :style-class ["text-field" "param-text-field"]
                :on-commit (fn [typed] (assoc on-change-event :param-key param-key :value typed))})))

(defn param-control
  "Render appropriate control based on parameter type.
   
   Routes to param-slider, param-choice, or param-checkbox
   based on the :type field in param-spec.
   
   Note: Color parameters are handled as separate :red, :green, :blue floats.
   Use param-color-picker directly for a unified color picker interface.
   
   Props:
   - :param-key - Parameter key
   - :param-spec - Parameter specification with :type (:float :int :bool
     :choice, zones plan Z5's :ref :ref-list, Z6's
     :step-list, a Reroute's :ref-table, :ilda-file, and the Text preset's
     :text)
   - :current-value - Current parameter value
   - :on-change-event - Event template for value changes
   - :on-text-event - Event template for text field changes (slider only)
   - :label-width - Label width"
  [{:keys [param-spec] :as props}]
  (case (:type param-spec :float)
    :choice {:fx/type param-choice
             :param-key (:param-key props)
             :param-spec param-spec
             :current-value (:current-value props)
             :on-change-event (:on-change-event props)
             :label-width (:label-width props)}
    (:ref :ref-list) {:fx/type (if (= :ref (:type param-spec)) param-ref param-ref-list)
                      :param-key (:param-key props)
                      :param-spec param-spec
                      :current-value (:current-value props)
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
           :on-change-event (:on-change-event props)
           :label-width (:label-width props)}
    :ilda-file {:fx/type param-ilda-file
                :param-key (:param-key props)
                :param-spec param-spec
                :current-value (:current-value props)
                :label-width (:label-width props)}
    :step-list {:fx/type param-step-list
                :param-key (:param-key props)
                :param-spec param-spec
                :current-value (:current-value props)
                :on-change-event (:on-change-event props)
                :label-width (:label-width props)}
    (:bool :boolean) {:fx/type param-checkbox
                      :param-key (:param-key props)
                      :param-spec param-spec
                      :current-value (:current-value props)
                      :on-change-event (:on-change-event props)}
    {:fx/type param-slider
     :param-key (:param-key props)
     :param-spec param-spec
     :current-value (:current-value props)
     :on-change-event (:on-change-event props)
     :on-text-event (:on-text-event props)
     :label-width (:label-width props)}))

(defn preset-param-rows
  "The rows of a preset's params (params-map, params-vector->map's), in
   order: its :color-group? :red, :green and :blue as one
   param-color-picker sent with on-color-event, every other one a
   param-control sent with on-change-event and on-text-event."
  [params-map current-params {:keys [on-change-event on-text-event on-color-event label-width]}]
  (vec
   (for [[param-key param-spec] params-map
         :when (not (and (:color-group? param-spec) (#{:green :blue} param-key)))]
     (if (and (:color-group? param-spec) (= :red param-key))
       {:fx/type param-color-picker
        :current-params current-params
        :on-change-event on-color-event
        :label-width label-width}
       {:fx/type param-control
        :param-key param-key
        :param-spec param-spec
        :current-value (get current-params param-key)
        :on-change-event on-change-event
        :on-text-event on-text-event
        :label-width label-width}))))

(defn param-controls-list
  "Render a list of parameter controls for all parameters in a params-map.
   
   Props:
   - :params-map - Map of param-key -> param-spec (from params-vector->map)
   - :current-params - Map of param-key -> current-value
   - :on-change-event - Event template for value changes
   - :on-text-event - Event template for text field changes
   Each control's label is default-label-width wide."
  [{:keys [params-map current-params on-change-event on-text-event]}]
  {:fx/type :v-box
   :spacing 6
   :children (vec
              (for [[param-key param-spec] params-map]
                {:fx/type param-control
                 :param-key param-key
                 :param-spec param-spec
                 :current-value (get current-params param-key)
                 :on-change-event on-change-event
                 :on-text-event on-text-event
                 :label-width default-label-width}))})
