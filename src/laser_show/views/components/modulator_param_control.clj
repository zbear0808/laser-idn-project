(ns laser-show.views.components.modulator-param-control
  "A numeric parameter as a static value or a modulator (∿), and the modulator header
   and params the visual editors embed. Each control names the effect by its instance
   and sends only its own field (field-event), so two edits from one render both stay;
   after a refused change each shows the value that applies (applied-value,
   commit-field)."
  (:require [cljfx.api :as fx]
            [clj-font-awesome.core :as fa]
            [clojure.string :as str]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.common.text :as phrases]
            [laser-show.subs :as subs]
            [laser-show.subs.timeline :as timeline-subs]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.gesture :as gesture]
            [laser-show.views.components.parameter-controls :as param-controls]
            [laser-show.views.components.text :as text]
            [laser-show.views.components.visual-editors.sizing :as sizing]
            [laser-show.views.components.visual-editors.timeline.param-readout :as param-readout]))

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
  "The modulator types the dropdown offers in domain, from the published descriptors:
   all but the internal ones, by category and name, and for calibration
   (:projector-effects) none of the :pulse ones."
  [descriptors domain]
  (cond->> (->> (vals descriptors)
                (remove #(= :internal (:category %)))
                (sort-by (juxt :category :name)))
    (= :projector-effects domain) (remove #(= :pulse (:category %)))))

(defn- id-part
  [{:keys [param-key mod-field]}]
  (str (some-> param-key name) (when mod-field (str "-" (name mod-field)))))

(defn- modulator-type-selector
  [{:keys [fx/context current-type on-select-event]}]
  (let [descriptors (fx/sub-ctx context subs/modulator-descriptors)
        all-types (cond->> (vec (modulator-choices descriptors (:domain on-select-event)))
                    (:mod-field on-select-event) (filterv #(= :external (:category %))))
        current-info (get descriptors current-type)]
    {:fx/type fx/ext-recreate-on-key-changed
     :key all-types
     :desc {:fx/type applied-value/applied-control
            :property :value
            :address [on-select-event :type]
            :value (or current-info (first all-types))
            :on-change (fn [item] (when-let [id (:id item)] (assoc on-select-event :mod-type id)))
            :desc (text/cells {:fx/type :combo-box
                               :id (str "modulator-type-" (id-part on-select-event))
                               :pref-width 140
                               :items all-types}
                              (fn [item] (modulator-cell-desc item)))}}))

(defn- param-id
  [on-change-event key]
  (str "modulator-" (id-part on-change-event) "-" (name key)))

(defn- field-row
  [label & controls]
  {:fx/type :h-box
   :spacing 6
   :alignment :center-left
   :children (into [{:fx/type :label
                     :text label
                     :pref-width 90
                     :style-class ["text-small"]
                     :style "-fx-text-fill: #909090;"}]
                   controls)})

(defn- knob-toggle
  [knob-event on?]
  {:fx/type applied-value/applied-control
   :property :selected
   :address [knob-event :knob]
   :value on?
   :on-change (fn [v] (assoc knob-event :fx/event v))
   :desc {:fx/type :toggle-button
          :id (str "mod-knob-" (id-part knob-event))
          :text "∿"
          :focus-traversable false
          :style-class [(if on? "modulator-toggle-active" "modulator-toggle")]
          :tooltip {:fx/type :tooltip :text (if on? "Stop following a knob" "Follow a MIDI CC, OSC or Fader")}}})

(defn- modulator-param-slider
  [{:keys [param-def current-value on-change-event on-text-event knob-event]}]
  (let [{:keys [key label min max type]} param-def
        is-int? (= :int type)
        value (param-controls/static-value param-def current-value)
        base-text-event (or on-text-event on-change-event)
        text-event (assoc base-text-event :mod-text-field? true)]
    (apply field-row label
           (filterv some?
            [(when knob-event (knob-toggle knob-event false))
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
                                       :source-id (param-controls/slider-source-id :modulator-slider
                                                                             (if-let [field (:mod-field on-change-event)] [field key] key)
                                                                             on-change-event)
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
                            :mod-param-max max)}]))))

(defn- modulator-param-choice
  [{:keys [param-def current-value on-change-event]}]
  (let [{:keys [key label choices default labels]} param-def
        value (or current-value default)
        text (fn [item] (when item (get labels item (name item))))]
    (field-row label
               {:fx/type applied-value/applied-control
                :property :value
                :address [on-change-event key]
                :value value
                :on-change (fn [v] (when (some? v) (assoc on-change-event :mod-param-key key :fx/event v)))
                :desc (text/cells {:fx/type :combo-box
                                   :id (param-id on-change-event key)
                                   :items (vec choices)
                                   :pref-width (if labels 170 100)}
                                  (fn [item] {:text (text item)}))})))

(defn- number-list-text
  [values]
  (str/join " " (map (fn [v] (str (or (phrases/whole-long v) (double v)))) values)))

(defn- modulator-param-number-list
  [{:keys [param-def current-value on-change-event]}]
  (let [{:keys [key label]} param-def
        event (assoc on-change-event :mod-param-key key :text-field? true)]
    (field-row label
               {:fx/type commit-field/commit-field
                :id (param-id on-change-event key)
                :text (number-list-text current-value)
                :prompt-text "200 215 320"
                :pref-width 140
                :style-class ["text-field" "param-text-field"]
                :style "-fx-font-size: 10; -fx-padding: 2 4;"
                :on-commit (fn [typed] (assoc event :text typed))})))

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
    (field-row label
               {:fx/type applied-value/applied-control
                :property :selected
                :address [on-change-event key]
                :value value
                :on-change (fn [on?] (assoc on-change-event :mod-param-key key :fx/event on?))
                :desc {:fx/type :check-box
                       :id (param-id on-change-event key)}})))

(declare modulator-params-editor)

(defn- modulator-knob-row
  [{:keys [param-def knob knob-event on-param-change-event]}]
  (let [{:keys [key label]} param-def
        knob-range (select-keys param-def [:min :max])]
    {:fx/type :v-box
     :spacing 4
     :children [(field-row label
                           (knob-toggle knob-event true)
                           {:fx/type modulator-type-selector
                            :current-type (:type knob)
                            :on-select-event (assoc on-param-change-event :event/type :modulator/set-type
                                                    :mod-field key :param-spec knob-range)})
                {:fx/type modulator-params-editor
                 :modulator-config knob
                 :on-param-change-event (assoc on-param-change-event :mod-field key)
                 :param-spec knob-range}]}))

(defn- modulator-params-editor
  [{:keys [fx/context modulator-config on-param-change-event on-retrigger-event param-spec]}]
  (let [descriptor (get (fx/sub-ctx context subs/modulator-descriptors) (:type modulator-config))
        base-params (cond->> (:params descriptor [])
                      (= :projector-effects (:domain on-param-change-event))
                      (remove #(= :restart-on (:key %))))
        spread (:spread modulator-config)
        spreads? (and (number? spread) (not (zero? (double spread))))
        params (into []
                     (keep (fn [param-def]
                             (case (:key param-def)
                               (:min :max) (assoc param-def
                                                  :min (or (:min param-spec) -10.0)
                                                  :max (or (:max param-spec) 10.0))
                               :across (when spreads? param-def)
                               param-def)))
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
                 (for [param-def params
                       :let [current (get modulator-config (:key param-def))
                             knob-event (when (and (:knob? param-def) (nil? (:mod-field on-param-change-event)))
                                          (assoc on-param-change-event :event/type :modulator/toggle
                                                 :mod-field (:key param-def) :param-spec param-spec))]]
                   (assoc
                    (cond
                      (and knob-event (map? current))
                      {:fx/type modulator-knob-row
                       :param-def param-def
                       :knob current
                       :knob-event knob-event
                       :on-param-change-event on-param-change-event}

                      :else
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
                        :current-value current
                        :on-change-event on-param-change-event
                        :on-text-event on-param-change-event
                        :knob-event knob-event}))
                    :fx/key (:key param-def)))))}))

(defn- timeline-automation
  [context base param-key]
  (when-let [show-id (chain-paths/show-of-edit (:domain base) (:entity-key base))]
    (fx/sub-ctx context timeline-subs/param-automation show-id (:effect-instance-id base) param-key)))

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

(defn visual-editor-modulator-header
  "The ∿ toggle and type selector a visual editor embeds, so modulation needs no numeric
   mode; :modulator-event-base needs :domain, :entity-key and :effect-instance-id. :size
   :compact stacks them."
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
  "A visual editor's active modulator's parameters (min, max, period …)."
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
  "A numeric parameter's slider or its modulator's controls, with the ∿ toggle. Its
   static value is the first of: :current-value when finite, the param's :default, 0.0."
  [{:keys [fx/context param-key param-spec current-value on-change-event on-text-event modulator-event-base label-width]}]
  (let [{:keys [min max]} param-spec
        automated (timeline-automation context modulator-event-base param-key)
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
                                                    :desc (cond-> {:fx/type gesture/slider
                                                                   :id (str "param-" (name param-key) "-slider")
                                                                   :min min
                                                                   :max max
                                                                   :pref-width 120
                                                                   :snap-to-ticks false
                                                                   :major-tick-unit (/ (- max min) 10.0)
                                                                   :gesture {:label (str "Adjust " display-label)
                                                                             :source-id (param-controls/slider-source-id :slider param-key static-change-event)
                                                                             :on-value-changed static-change-event}}
                                                            is-int? (merge param-controls/int-slider))}
                                                   {:fx/type param-controls/number-field
                                                    :id (str "param-" (name param-key) "-field")
                                                    :text (if is-int?
                                                            (param-controls/int-text static-value)
                                                            (format "%.2f" (double static-value)))
                                                    :pref-width 50
                                                    :style "-fx-background-color: #404040; -fx-text-fill: white; -fx-font-size: 10; -fx-padding: 2 4;"
                                                    :event static-text-event}]})
                                     (when automated
                                       {:fx/type param-readout/readout
                                        :show-id (chain-paths/show-of-edit (:domain modulator-event-base)
                                                                           (:entity-key modulator-event-base))
                                        :effect-id (:effect-instance-id modulator-event-base)
                                        :param-key param-key
                                        :param-spec param-spec
                                        :state automated})])}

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
  "A :modulatable? :choice: a combo box while static; with ∿ a modulator's value picks a
   choice by index (animation.effects/choice-at), its Min and Max indices labelled \"0
   Alternate · 1 Chase …\"."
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
                                          :desc (text/cells {:fx/type :combo-box
                                                             :id (str "choice-" (name param-key))
                                                             :items (vec (:choices param-spec))
                                                             :pref-width 150}
                                                            (fn [item] {:text (text item)}))}))]}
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
  "param-control with modulators: modulator-param-control for :float and :int,
   modulator-choice-control for a :modulatable? :choice, else param-control."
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
  "param-controls-list with modulators; each label default-label-width wide."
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

(defn knob-number-control
  "A number that may follow a knob (a MIDI CC, OSC or Fader), as a cue's Speed:
   label, ∿ (#mod-knob-<owner>-<field>) and the number's field
   (#<owner>-<field>), or the knob's type and its own fields. event is the
   change event each sends (:value or :text for the number; :knob-toggle?,
   :mod-type or :mod-param-key for the knob); param-spec gives the number's
   :min, :max and :default."
  [{:keys [owner field label value param-spec event]}]
  (let [knob? (map? value)
        knob-base (assoc event :param-key owner :mod-field field)
        knob-event (assoc knob-base :knob-toggle? true)
        number (if (number? value) (double value) (double (:default param-spec)))]
    {:fx/type :v-box
     :spacing 4
     :children (filterv some?
                        [{:fx/type :h-box
                          :spacing 6
                          :alignment :center-left
                          :children [{:fx/type :label :text label}
                                     (knob-toggle knob-event knob?)
                                     (if knob?
                                       {:fx/type modulator-type-selector
                                        :current-type (:type value)
                                        :on-select-event knob-base}
                                       {:fx/type param-controls/number-field
                                        :id (id-part knob-base)
                                        :text (format "%.2f" number)
                                        :pref-width 50
                                        :event event})]}
                         (when knob?
                           {:fx/type modulator-params-editor
                            :modulator-config value
                            :on-param-change-event knob-base
                            :param-spec (select-keys param-spec [:min :max])})])}))
