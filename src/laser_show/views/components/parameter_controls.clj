(ns laser-show.views.components.parameter-controls
  "The parameter controls of effects and presets, each sending an event template merged
   with its :param-key: :float and :int sliders with a text field, :bool, :choice, :ref,
   :ref-list, :ref-table, :step-list, :ilda-file and :text. A colour is three float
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
            [laser-show.routing.zone-patterns :as zone-patterns]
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
  [{:keys [id text event pref-width style]}]
  {:fx/type commit-field/commit-field
   :id id
   :text text
   :pref-width pref-width
   :style-class ["text-field" "param-text-field"]
   :style style
   :on-commit (fn [typed] (assoc event :text typed))})

(defn slider-source-id
  "What a parameter's slider stands for, as its press's :source-id: kind, key and what
   its template names (the chain, the effect by instance, item or clip, keyframe,
   modulator field), so a slider re-rendered for another one ends its press."
  [kind k template]
  [kind k (select-keys template (if (some #(some? (get template %)) [:effect-instance-id :item-id :clip-id])
                                  [:domain :entity-key :col :row :owner-id :effect-instance-id :item-id
                                   :show-id :clip-id :keyframe-idx :param-key]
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
  "A numeric parameter's slider and text field (int-slider for :int): a modulator shows
   its static value, a stored value that isn't finite the default (static-value); after
   a refused change both show what applies."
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
               :desc (view-text/cells {:fx/type :combo-box
                                       :id (or id (str "param-" (name param-key) "-choice"))
                                       :items (vec (or choices []))
                                       :pref-width (if labels 180 150)}
                                      (fn [item] {:text (text item)}))})))

(defn- param-checkbox
  [{:keys [param-key param-spec current-value on-change-event]}]
  (let [value (true? (if (some? current-value) current-value (:default param-spec false)))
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

(defn color-picker
  "A colour picker showing :red :green :blue of :current-params (0.0-1.0); a pick sends
   :event with :color [r g b], plain data. An open palette's colour is a preview, not an
   edit; after a refused pick it shows what applies."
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

(defn- place-text
  [names ref]
  (cond
    (= :lane/lasers ref) "Every laser"
    (= :any ref) "Everything the cue draws"
    :else (targets/ref-name names ref)))

(defn param-ref-list
  "A zone pattern's places in order (:ref-list): a chip each, × taking it out, then + ▾
   with the Target menu's :pattern rows; with :pair? (Swap) two pickers, the lane's
   first two places."
  [{:keys [fx/context param-key param-spec current-value on-change-event label-width pair?]}]
  (let [refs (zone-patterns/place-list current-value (:default param-spec))
        {:keys [names] :as ctx} (target-control/menu-context context)
        rows #(target-control/menu-model (assoc ctx :scope :pattern :lane %))
        edit-event #(assoc on-change-event :event/type :chain/edit-ref-list :param-key param-key :edit %)
        text #(place-text names %)]
    (assoc
     (apply
      param-row (param-label param-key param-spec) label-width
      (if pair?
        (let [[a b] (mapv #(get refs % (zone-patterns/pair-default %)) [0 1])
              picker (fn [i ref]
                        {:fx/type :menu-button
                         :id (str "zone-pattern-pair-" i)
                         :text (text ref)
                         :focus-traversable false
                         :min-width :use-pref-size
                         :style-class ["menu-button" "target-chip" "zone-pattern-place"]
                         :items (ref-menu-items (rows [ref]) #(edit-event {:op :set-pair :index i :ref %}))})]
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
                                               :on-action (edit-event {:op :remove :ref ref})}]})
                                refs)
                          {:fx/type :menu-button
                           :id "zone-pattern-lane-add"
                           :text "+"
                           :focus-traversable false
                           :style-class ["menu-button" "target-chip" "zone-pattern-place-add"]
                           :tooltip {:fx/type :tooltip :text "Put a place in, or take one out"}
                           :items (ref-menu-items (rows refs) #(edit-event {:op :toggle :ref %}))})}]))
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
               :items (ref-menu-items rows (fn [target] (fn [_] (send-value! on-change-event param-key target))))})))

(defn- place-picker
  [id text rows pick-action]
  {:fx/type :menu-button
   :id id
   :text text
   :focus-traversable false
   :min-width :use-pref-size
   :style-class ["menu-button" "target-chip" "zone-pattern-place"]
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
                                                                     #(edit-event {:op :from :from from :put %}))
                                                       {:fx/type :label :text "→" :style-class ["label" "zone-pattern-arrow"]}
                                                       (place-picker (str "reroute-to-" i) (text to) (place-rows ctx to)
                                                                     #(edit-event {:op :to :from from :put %}))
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
                                    :style-class ["text-field" "param-text-field"]
                                    :on-commit (fn [t] (assoc on-change-event :param-key param-key :value t))}]
                            (not= typed drawn)
                            (conj {:fx/type :label
                                   :id (str "param-" (name param-key) "-drawn")
                                   :style-class ["label-secondary"]
                                   :text (str (:name (fonts/font-of font)) " draws “" drawn "”")}))})))

(defn param-control
  "The control for the param-spec's :type: slider, choice, check box, the zone pattern
   refs, step list, ref table, ILDA file or text (as typed, with what the
   item's :font, from :current-params, draws of it when that differs)."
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
           :current-params (:current-params props)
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
  "A preset's param rows in order: its :color-group? :red :green :blue as one
   param-color-picker (on-color-event), every other a param-control."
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
        :current-params current-params
        :on-change-event on-change-event
        :on-text-event on-text-event
        :label-width label-width}))))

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
