(ns laser-show.views.components.modulator-param-control
  "Parameter control with modulator support.
   
   Allows numeric parameters to be either static values or modulator configs.
   When a modulator is selected, displays modulator-specific parameters.
   
   Uses the event-template pattern for flexible event routing. Event templates
   are maps that get merged with modulator-specific keys when controls fire events.
   
   Usage:
   ```clojure
   {:fx/type modulator-param-control
    :param-key :x-scale
    :param-spec {:min 0.0 :max 2.0 :default 1.0 :type :float}
    :current-value 1.5  ; or {:type :sine :min 0.8 :max 1.2 :period 1.0}
    :on-change-event {:event/type :chain/update-param
                      :domain :effect-chains
                      :entity-key [0 0]
                      :effect-path [0]}
    :on-text-event {:event/type :chain/update-param-from-text ...}}
   ```
   
   Also provides visual-editor-modulator-header for embedding modulator controls
   directly in single-parameter visual editors (rotation dial, hue slider, etc).
   
   The ∿ toggle, and a control that edits one field of a parameter's
   modulator (its type, a field, or the static value while it is off),
   name the effect by its instance (field-event), and a field's control
   sends that field only: the handler edits what is stored now, where that
   effect is now, so two edits from one render both stay (reactivity plan
   07). :current-value is what the controls show. After a change the app
   refused (the show lock) or that changed nothing, each control shows the
   value that applies again (applied-value; the text fields, commit-field)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [clojure.string :as str]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.animation.show-time :as show-time]
            [laser-show.subs :as subs]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.clock-view :as clock-view]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.text :as text]
            [laser-show.views.components.visual-editors.sizing :as sizing])
  (:import [javafx.scene.control Label]))

(defn- field-event
  [base event-type param-key]
  (assoc (select-keys base [:domain :entity-key :effect-instance-id :owner-id :dialog-id])
         :event/type event-type
         :param-key param-key))

(defn- modulator-cell-desc
  [item]
  (when item
    (if-let [icon-name (:icon-name item)]
      (let [icon-style (or (:icon-style item) :solid)]
        {:text (:name item)
         :graphic {:fx/type fa/icon :name icon-name :style icon-style :size 12}})
      {:text (str (:icon item) " " (:name item))})))

(defn modulator-choices
  "The modulator types the dropdown offers in an editor of domain, from
   descriptors, the types as published ({type descriptor},
   subs/modulator-descriptors): every type but the internal ones (e.g.
   :unified-keyframe-param), by category and name, and for calibration
   (:projector-effects), which never sees a press, none of the :pulse ones
   (Envelope, Step, Energy)."
  [descriptors domain]
  (cond->> (->> (vals descriptors)
                (remove #(= :internal (:category %)))
                (sort-by (juxt :category :name)))
    (= :projector-effects domain) (remove #(= :pulse (:category %)))))

(defn- modulator-type-selector
  [{:keys [fx/context current-type on-select-event]}]
  (let [descriptors (fx/sub-ctx context subs/modulator-descriptors)
        all-types (vec (modulator-choices descriptors (:domain on-select-event)))
        current-info (get descriptors current-type)]
    {:fx/type fx/ext-recreate-on-key-changed
     :key all-types
     :desc {:fx/type applied-value/applied-control
            :property :value
            :address [on-select-event :type]
            :value (or current-info (first all-types))
            :on-change (fn [item] (when-let [id (:id item)] (assoc on-select-event :mod-type id)))
            :desc {:fx/type :combo-box
                   :id (str "modulator-type-" (some-> (:param-key on-select-event) name))
                   :pref-width 140
                   :items all-types
                   :button-cell (fn [item] (modulator-cell-desc item))
                   :cell-factory {:fx/cell-type :list-cell
                                  :describe (fn [item] (modulator-cell-desc item))}}}}))

(defn- param-id
  [on-change-event key]
  (str "modulator-" (some-> (:param-key on-change-event) name) "-" (name key)))

(defn- modulator-param-slider
  [{:keys [param-def current-value on-change-event on-text-event]}]
  (let [{:keys [key label min max type]} param-def
        is-int? (= :int type)
        value (param-controls/static-value param-def current-value)
        base-text-event (or on-text-event on-change-event)
        text-event (assoc base-text-event :mod-text-field? true)]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children [{:fx/type :label
                 :text label
                 :pref-width 90
                 :style-class ["text-small"]
                 :style "-fx-text-fill: #909090;"}
                {:fx/type applied-value/applied-control
                 :property :value
                 :address [on-change-event key]
                 :value (double value)
                 :desc (cond-> {:fx/type gesture/slider
                                :id (param-id on-change-event key)
                                :min min
                                :max max
                                :pref-width 80
                                :gesture {:label (str "Adjust " (or label (name key)))
                                          :source-id (param-controls/slider-source-id :modulator-slider key on-change-event)
                                          :on-value-changed (assoc on-change-event :mod-param-key key)}}
                         is-int? (merge param-controls/int-slider))}
                {:fx/type param-controls/number-field
                 :id (str (param-id on-change-event key) "-field")
                 :text (if is-int?
                         (param-controls/int-text value)
                         (format "%.2f" (double value)))
                 :pref-width 50
                 :style "-fx-font-size: 10; -fx-padding: 2 4;"
                 :event (assoc text-event
                               :mod-param-key key
                               :mod-param-min min
                               :mod-param-max max)}]}))

(defn- modulator-param-choice
  [{:keys [param-def current-value on-change-event]}]
  (let [{:keys [key label choices default labels]} param-def
        value (or current-value default)
        text (fn [item] (when item (get labels item (name item))))]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children [{:fx/type :label
                 :text label
                 :pref-width 90
                 :style-class ["text-small"]
                 :style "-fx-text-fill: #909090;"}
                {:fx/type applied-value/applied-control
                 :property :value
                 :address [on-change-event key]
                 :value value
                 :on-change (fn [v] (when (some? v) (assoc on-change-event :mod-param-key key :fx/event v)))
                 :desc {:fx/type :combo-box
                        :id (param-id on-change-event key)
                        :items (vec choices)
                        :pref-width (if labels 170 100)
                        :button-cell (fn [item] {:text (text item)})
                        :cell-factory {:fx/cell-type :list-cell
                                       :describe (fn [item] {:text (text item)})}}}]}))

(defn- number-list-text
  [values]
  (str/join " " (map (fn [v] (str (or (text/whole-long v) (double v)))) values)))

(defn- modulator-param-number-list
  [{:keys [param-def current-value on-change-event]}]
  (let [{:keys [key label]} param-def
        event (assoc on-change-event :mod-param-key key :text-field? true)]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children [{:fx/type :label
                 :text label
                 :pref-width 90
                 :style-class ["text-small"]
                 :style "-fx-text-fill: #909090;"}
                {:fx/type commit-field/commit-field
                 :id (param-id on-change-event key)
                 :text (number-list-text current-value)
                 :prompt-text "200 215 320"
                 :pref-width 140
                 :style-class ["text-field" "param-text-field"]
                 :style "-fx-font-size: 10; -fx-padding: 2 4;"
                 :on-commit (fn [typed] (assoc event :text typed))}]}))

(defn- modulator-param-text
  [{:keys [param-def current-value on-change-event]}]
  (let [{:keys [key label default]} param-def
        value (or current-value default)
        event (assoc on-change-event :mod-param-key key :text-field? true)]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children [{:fx/type :label
                 :text label
                 :pref-width 90
                 :style "-fx-text-fill: #909090; -fx-font-size: 10;"}
                {:fx/type commit-field/commit-field
                 :id (param-id on-change-event key)
                 :text (str value)
                 :pref-width 100
                 :style-class ["text-field" "param-text-field"]
                 :style "-fx-background-color: #404040; -fx-text-fill: white; -fx-font-size: 10;"
                 :on-commit (fn [typed] (assoc event :text typed))}]}))

(defn- modulator-param-boolean
  [{:keys [param-def current-value on-change-event]}]
  (let [{:keys [key label default]} param-def
        value (if (some? current-value) current-value default)]
    {:fx/type :h-box
     :spacing 6
     :alignment :center-left
     :children [{:fx/type :label
                 :text label
                 :pref-width 90
                 :style-class ["text-small"]
                 :style "-fx-text-fill: #909090;"}
                {:fx/type applied-value/applied-control
                 :property :selected
                 :address [on-change-event key]
                 :value value
                 :on-change (fn [on?] (assoc on-change-event :mod-param-key key :fx/event on?))
                 :desc {:fx/type :check-box
                        :id (param-id on-change-event key)}}]}))

(defn- modulator-params-editor
  [{:keys [fx/context modulator-config on-param-change-event on-retrigger-event param-spec]}]
  (let [descriptor (get (fx/sub-ctx context subs/modulator-descriptors) (:type modulator-config))
        base-params (cond->> (:params descriptor [])
                      (= :projector-effects (:domain on-param-change-event))
                      (remove #(= :restart-on (:key %))))
        params (mapv (fn [param-def]
                       (case (:key param-def)
                         (:min :max) (assoc param-def
                                            :min (or (:min param-spec) -10.0)
                                            :max (or (:max param-spec) 10.0))
                         param-def))
                     base-params)]
    {:fx/type :v-box
     :spacing 4
     :padding {:top 6 :left 12}
     :children (vec
                (concat
                 (when (and on-retrigger-event
                            (:retrigger? descriptor))
                   [{:fx/type :h-box
                     :spacing 6
                     :alignment :center-left
                     :children [{:fx/type :button
                                 :text "⟲ Retrigger"
                                 :style-class ["retrigger-button"]
                                 :style (str "-fx-font-size: 10; -fx-padding: 2 8; "
                                             "-fx-background-color: #505050; "
                                             "-fx-text-fill: #E0E0E0; "
                                             "-fx-cursor: hand;")
                                 :on-action on-retrigger-event}
                                {:fx/type :label
                                 :text "Reset modulator phase"
                                 :style "-fx-text-fill: #707070; -fx-font-size: 9;"}]}])
                 (for [param-def params]
                   (case (:type param-def)
                     :choice {:fx/type modulator-param-choice
                              :param-def param-def
                              :current-value (get modulator-config (:key param-def))
                              :on-change-event on-param-change-event}
                     :text {:fx/type modulator-param-text
                            :param-def param-def
                            :current-value (get modulator-config (:key param-def))
                            :on-change-event on-param-change-event}
                     :number-list {:fx/type modulator-param-number-list
                                   :param-def param-def
                                   :current-value (get modulator-config (:key param-def))
                                   :on-change-event on-param-change-event}
                     :boolean {:fx/type modulator-param-boolean
                               :param-def param-def
                               :current-value (get modulator-config (:key param-def))
                               :on-change-event on-param-change-event}
                     {:fx/type modulator-param-slider
                      :param-def param-def
                      :current-value (get modulator-config (:key param-def))
                      :on-change-event on-param-change-event
                      :on-text-event on-param-change-event}))))}))

(defn- timeline-automation
  [context base param-key]
  (when-let [show-id (chain-paths/show-of-edit (:domain base) (:entity-key base))]
    (fx/sub-ctx context subs/param-automation show-id (:effect-instance-id base) param-key)))

(defn- modulate-button
  [{:keys [fx/context desc base param-key modulated? toggle-event]}]
  (let [driven? (= :on (timeline-automation context base param-key))]
    {:fx/type applied-value/applied-control
     :property :selected
     :address [base param-key :modulate]
     :value modulated?
     :on-change (fn [on?] (assoc toggle-event :fx/event on?))
     :desc (cond-> (assoc desc :fx/type :toggle-button :id (str "modulate-" (name param-key)))
             driven? (assoc :opacity 0.45 :tooltip {:fx/type :tooltip :text "Overridden by automation"}))}))

(defn- modulate-toggle
  [desc modulator-event-base param-key modulated? toggle-event]
  {:fx/type modulate-button :desc desc :base modulator-event-base :param-key param-key
   :modulated? modulated? :toggle-event toggle-event})

(defn- readout-text
  [v spec]
  (if (some? v)
    (let [x (curves/scaled v spec)]
      (str "● " (if (= :int (:type spec)) (param-controls/int-text x) (format "%.2f" (double x)))))
    "●"))

(defn- redraw-readout!
  [^Label node snapshot {:keys [playing effect-id param-key param-spec play-key cursor-beat]}]
  (let [beat (if-let [b (show-time/cue-beats snapshot play-key)] b cursor-beat)]
    (.setText node (readout-text (automation/param-value-at playing effect-id param-key beat) param-spec))))

(defn- automation-readout
  [{:keys [fx/context show-id effect-id param-key param-spec]}]
  (let [cue (fx/sub-ctx context subs/show-cue show-id)
        ui (fx/sub-ctx context subs/timeline-ui show-id)]
    {:fx/type clock-view/ext-clock-redraw
     :redraw! #'redraw-readout!
     :desc {:fx/type :label
            :id (str "param-" (name param-key) "-automation")
            :style-class ["label" "label-hint"]
            :min-width :use-pref-size
            :text "●"
            :tooltip {:fx/type :tooltip :text "Its automation plays this value"}
            :user-data {:playing (model/playing-items cue {:audition (:audition ui)})
                        :effect-id effect-id :param-key param-key :param-spec param-spec
                        :play-key (shows/play-key show-id) :cursor-beat (:cursor-beat ui)}}}))

(defn visual-editor-modulator-header
  "Modulator toggle header for visual editors.
  
  This component provides a compact modulator toggle and type selector
  that can be embedded in visual editors (rotation dial, hue slider, etc)
  so users don't need to switch to numeric mode to enable modulation.
  
  Props:
  - :param-key - Parameter key (e.g., :angle, :hue, :degrees)
  - :param-spec - Parameter specification map with :min, :max, :default, :label
  - :current-value - Current param value (number or modulator config map)
  - :modulator-event-base - Base event template for modulator operations
                            (must have :domain, :entity-key and the
                            effect's :effect-instance-id: field-event)
  - :size - :compact (no :size) or :full (sizing/dims): compact stacks
    the toggle over the type selector, for the column beside a compact
    editor's canvas"
  [{:keys [param-key param-spec current-value modulator-event-base size]}]
  (let [dims (sizing/dims size)
        is-modulated? (reg/active-modulator? current-value)
        toggle-event (assoc (field-event modulator-event-base :modulator/toggle param-key)
                            :param-spec param-spec)
        set-type-event (assoc (field-event modulator-event-base :modulator/set-type param-key)
                              :param-spec param-spec)]
    {:fx/type (if (:readouts-beside? dims) :v-box :h-box)
     :spacing (:spacing dims)
     :alignment :center-left
     :style-class ["visual-editor-modulator-header"]
     :children (filterv some?
                        [(modulate-toggle {:text (if is-modulated? "∿ Modulating" "∿ Modulate")
                                           :style-class [(if is-modulated?
                                                           "visual-editor-modulator-active"
                                                           "visual-editor-modulator-toggle")]}
                                          modulator-event-base param-key is-modulated? toggle-event)

                         (when is-modulated?
                           {:fx/type modulator-type-selector
                            :current-type (:type current-value)
                            :on-select-event set-type-event})])}))

(defn visual-editor-modulator-params
  "Modulator parameters editor for visual editors.
  
  Shows the modulator-specific parameters (min, max, period, etc) when
  a visual editor's parameter has an active modulator.
  
  Props:
  - :param-key - Parameter key
  - :param-spec - Parameter specification map
  - :current-value - Current modulator config map
  - :modulator-event-base - Base event template for modulator operations"
  [{:keys [param-key param-spec current-value modulator-event-base]}]
  (let [update-mod-param-event (field-event modulator-event-base :modulator/update-param param-key)
        retrigger-event (assoc modulator-event-base
                               :event/type :modulator/retrigger
                               :param-key param-key)]
    {:fx/type modulator-params-editor
     :modulator-config current-value
     :on-param-change-event update-mod-param-event
     :on-retrigger-event retrigger-event
     :param-spec param-spec}))

(defn modulator-param-control
  "Parameter control with modulator support.
   
   Displays either a static slider or modulator config based on current value.
   Includes toggle button to switch between static/modulated mode.
   
   Props:
   - :param-key - Parameter key (e.g., :x-scale)
   - :param-spec - Parameter specification {:min :max :default :type :label ...}
   - :current-value - Current value (number or modulator config map). Its
     static value shows as the first of: the value when it is a finite number,
     the param's :default, 0.0
   - :on-change-event - Event template for static value changes
   - :on-text-event - Event template for the text field, which adds
     :param-key, :min, :max, :is-int? and the typed :text
     (param-controls/number-field). While a modulator is off, the slider and
     the field set its static value instead (:modulator/update-static-value)
   - :modulator-event-base - Base event template for modulator events
     (contains :domain, :entity-key and the effect's :effect-instance-id,
     with :owner-id for an owned effect: field-event)
   - :label-width - Label width"
  [{:keys [fx/context param-key param-spec current-value on-change-event on-text-event modulator-event-base label-width]}]
  (let [{:keys [min max]} param-spec
        driven? (= :on (timeline-automation context modulator-event-base param-key))
        is-modulated? (reg/active-modulator? current-value)
        has-inactive-modulator? (and (reg/modulated? current-value)
                                     (not (reg/active-modulator? current-value)))
        static-value (param-controls/static-value param-spec current-value)
        display-label (param-controls/param-label param-key param-spec)
        is-int? (= :int (:type param-spec))
        toggle-event (assoc (field-event modulator-event-base :modulator/toggle param-key)
                            :param-spec param-spec)
        set-type-event (assoc (field-event modulator-event-base :modulator/set-type param-key)
                              :param-spec param-spec)
        update-mod-param-event (field-event modulator-event-base :modulator/update-param param-key)
        retrigger-event (assoc modulator-event-base
                               :event/type :modulator/retrigger
                               :param-key param-key)
        static-change-event (if has-inactive-modulator?
                              (field-event modulator-event-base :modulator/update-static-value param-key)
                              (assoc on-change-event :param-key param-key))
        static-text-event (assoc (if has-inactive-modulator? static-change-event on-text-event)
                                 :param-key param-key
                                 :min min
                                 :max max
                                 :is-int? is-int?)]
    {:fx/type :v-box
     :spacing 4
     :children (filterv some?
                        [{:fx/type :h-box
                          :spacing 8
                          :alignment :center-left
                          :children (filterv some?
                                     [{:fx/type :label
                                      :text display-label
                                      :pref-width label-width
                                      :style "-fx-text-fill: #B0B0B0; -fx-font-size: 11;"}

                                     (modulate-toggle {:text "∿"
                                                       :style-class [(if is-modulated?
                                                                       "modulator-toggle-active"
                                                                       "modulator-toggle")]
                                                       :tooltip {:fx/type :tooltip
                                                                 :text (if is-modulated? "Stop modulating" "Modulate")}}
                                                      modulator-event-base param-key is-modulated? toggle-event)

                                     (if is-modulated?
                                       {:fx/type modulator-type-selector
                                        :current-type (:type current-value)
                                        :on-select-event set-type-event}
                                       {:fx/type :h-box
                                        :spacing 6
                                        :alignment :center-left
                                        :children [{:fx/type applied-value/applied-control
                                                    :property :value
                                                    :address [static-change-event :static]
                                                    :value (double static-value)
                                                    :on-change (fn [v] (assoc static-change-event :fx/event v))
                                                    :desc (cond-> {:fx/type :slider
                                                                   :id (str "param-" (name param-key) "-slider")
                                                                   :min min
                                                                   :max max
                                                                   :pref-width 120
                                                                   :snap-to-ticks false
                                                                   :major-tick-unit (/ (- max min) 10.0)}
                                                            is-int? (merge param-controls/int-slider))}
                                                   {:fx/type param-controls/number-field
                                                    :id (str "param-" (name param-key) "-field")
                                                    :text (if is-int?
                                                            (param-controls/int-text static-value)
                                                            (format "%.2f" (double static-value)))
                                                    :pref-width 50
                                                    :style "-fx-background-color: #404040; -fx-text-fill: white; -fx-font-size: 10; -fx-padding: 2 4;"
                                                    :event static-text-event}]})
                                     (when driven?
                                       {:fx/type automation-readout
                                        :show-id (shows/key-show-id (:entity-key modulator-event-base))
                                        :effect-id (:effect-instance-id modulator-event-base)
                                        :param-key param-key
                                        :param-spec param-spec})])}

                         (when is-modulated?
                           {:fx/type modulator-params-editor
                            :modulator-config current-value
                            :on-param-change-event update-mod-param-event
                            :on-retrigger-event retrigger-event
                            :param-spec param-spec})])}))

(defn- choice-value
  [{:keys [choices default]} v]
  (let [s (reg/get-static-value v default)
        n (count choices)]
    (cond
      (keyword? s) s
      (and (cue-timing/finite s) (pos? n)) (nth (vec choices) (long (Math/clamp (Math/floor (+ (double s) 1e-9)) 0.0 (double (dec n)))))
      :else default)))

(defn- index-spec
  [{:keys [choices] :as param-spec} v]
  (let [choices (vec choices)
        i (max 0 (.indexOf ^java.util.List choices (choice-value param-spec v)))]
    (assoc param-spec :type :float :min 0.0 :max (double (max 0 (dec (count choices)))) :default (double i))))

(defn- index-labels
  [param-spec]
  (str/join " · " (map-indexed (fn [i c] (str i " " (param-controls/choice-text param-spec c))) (:choices param-spec))))

(defn modulator-choice-control
  "A :choice that says :modulatable? (zones plan Z5): a combo box while
   static, and ∿ to follow a modulator, whose value picks a choice by index
   (animation.effects/choice-at): its Min and Max are indices, labelled
   \"0 Alternate · 1 Chase …\", and a new one spans every choice. Props:
   modulator-param-control's."
  [{:keys [param-key param-spec current-value on-change-event modulator-event-base label-width]}]
  (let [modulated? (reg/active-modulator? current-value)
        inactive? (and (reg/modulated? current-value) (not modulated?))
        spec (index-spec param-spec current-value)
        event (fn [type & {:as more}] (merge modulator-event-base {:event/type type :param-key param-key} more))
        text #(param-controls/choice-text param-spec %)]
    {:fx/type :v-box
     :spacing 4
     :children (filterv some?
                        [{:fx/type :h-box
                          :spacing 8
                          :alignment :center-left
                          :children [{:fx/type :label
                                      :text (param-controls/param-label param-key param-spec)
                                      :pref-width label-width
                                      :style "-fx-text-fill: #B0B0B0; -fx-font-size: 11;"}
                                     (modulate-toggle {:text "∿"
                                                       :focus-traversable false
                                                       :style-class [(if modulated? "modulator-toggle-active" "modulator-toggle")]
                                                       :tooltip {:fx/type :tooltip :text (if modulated? "Stop modulating" "Follow a modulator")}}
                                                      modulator-event-base param-key modulated?
                                                      (assoc (field-event modulator-event-base :modulator/toggle param-key)
                                                             :param-spec spec))
                                     (if modulated?
                                       {:fx/type modulator-type-selector
                                        :current-type (:type current-value)
                                        :on-select-event (assoc (field-event modulator-event-base :modulator/set-type param-key)
                                                                :param-spec spec)}
                                       (let [choose (if inactive?
                                                      (field-event modulator-event-base :modulator/update-static-value param-key)
                                                      (assoc on-change-event :param-key param-key))]
                                         {:fx/type applied-value/applied-control
                                          :property :value
                                          :address [choose :choice]
                                          :value (choice-value param-spec current-value)
                                          :on-change (fn [c] (when (some? c) (assoc choose :fx/event c)))
                                          :desc {:fx/type :combo-box
                                                 :id (str "choice-" (name param-key))
                                                 :items (vec (:choices param-spec))
                                                 :pref-width 150
                                                 :button-cell (fn [item] {:text (text item)})
                                                 :cell-factory {:fx/cell-type :list-cell :describe (fn [item] {:text (text item)})}}}))]}
                         (when modulated?
                           {:fx/type :label
                            :text (index-labels param-spec)
                            :wrap-text true
                            :padding {:left 12}
                            :style-class ["label" "label-hint" "choice-index-labels"]})
                         (when modulated?
                           {:fx/type modulator-params-editor
                            :modulator-config current-value
                            :on-param-change-event (field-event modulator-event-base :modulator/update-param param-key)
                            :on-retrigger-event (event :modulator/retrigger)
                            :param-spec spec})])}))

(defn modulatable-param-control
  "Like param-control but with modulator support for numeric types.
   
   Routes to modulator-param-control for :float/:int and to
   modulator-choice-control for a :modulatable? :choice, otherwise delegates
   to the standard param-control from parameter-controls namespace.
   
   Props: same as modulator-param-control plus support for non-numeric types."
  [{:keys [param-spec] :as props}]
  (case (if (and (= :choice (:type param-spec)) (:modulatable? param-spec)) :modulatable-choice (:type param-spec :float))
    :modulatable-choice (assoc (dissoc props :fx/context) :fx/type modulator-choice-control)
    (:float :int) {:fx/type modulator-param-control
                   :param-key (:param-key props)
                   :param-spec param-spec
                   :current-value (:current-value props)
                   :on-change-event (:on-change-event props)
                   :on-text-event (:on-text-event props)
                   :modulator-event-base (:modulator-event-base props)
                   :label-width (:label-width props)}
    {:fx/type param-controls/param-control
     :param-key (:param-key props)
     :param-spec param-spec
     :current-value (:current-value props)
     :on-change-event (:on-change-event props)
     :on-text-event (:on-text-event props)
     :label-width (:label-width props)}))

(defn modulatable-param-controls-list
  "Like param-controls-list but with modulator support.
   
   Props:
   - :params-map - Map of param-key -> param-spec
   - :current-params - Map of param-key -> current-value (can include modulator configs)
   - :on-change-event - Event template for static value changes
   - :on-text-event - Event template for text field changes
   - :on-color-event - Event template for color picker changes (optional, auto-derived if not provided)
   - :modulator-event-base - Base event template for modulator events
   Each control's label is param-controls/default-label-width wide."
  [{:keys [params-map current-params on-change-event on-text-event on-color-event modulator-event-base]}]
  (let [color-event (or on-color-event
                        (when on-change-event
                          (assoc on-change-event :event/type :chain/update-color-param)))]
    {:fx/type :v-box
     :spacing 6
     :children (vec
                (for [[param-key param-spec] params-map]
                  (let [change-evt (if (= :color (:type param-spec))
                                     color-event
                                     on-change-event)]
                    {:fx/type modulatable-param-control
                     :param-key param-key
                     :param-spec param-spec
                     :current-value (get current-params param-key)
                     :on-change-event change-evt
                     :on-text-event on-text-event
                     :modulator-event-base modulator-event-base
                     :label-width param-controls/default-label-width})))}))
