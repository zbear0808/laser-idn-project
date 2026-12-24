(ns laser-show.views.components.trigger-bank
  "Learned controls: the Controls dialog's list of a cue or effect cell's
   MIDI, OSC and keyboard controls, and the Learn, Cancel Learning and
   Clear menu items every learn menu shares."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.common.util :as u]
            [laser-show.css.core :as css]
            [laser-show.input.keyboard :as keyboard]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.subs :as subs]
            [laser-show.subs.input :as input-subs]
            [laser-show.views.components.applied-value :as applied-value])
  (:import [javafx.util StringConverter]))

(def ^:private option-name
  (proxy [StringConverter] []
    (toString [option] (str (:name option)))
    (fromString [_] nil)))

(defn- behavior-options
  [cell-mode]
  (if (= cell-mode :effects)
    [{:id :follow
      :name "Toggle on each press"
      :description "A press turns the effect on or off."}
     {:id :momentary
      :name "While held (momentary)"
      :description "The effect is on while the control is held down."}]
    [{:id :follow
      :name "Follow the cue's mode (toggle, retrigger or while held)"
      :description "A press does what the cue's trigger mode says."}
     {:id :momentary
      :name "While held (momentary)"
      :description "The cue plays while the control is held down."}]))

(defn fader-label
  "An input store key learned for a fader as the user knows the control:
   \"APC40 mkII · Ch 1 CC 7\", \"MIDI Ch 1 CC 7\" (any input), \"OSC /fader/1\",
   \"OSC CC 5\" (a mapped address), \"Gamepad 1 trigger left\", or the key itself."
  [[source a b c :as store-key]]
  (cond
    (and (= :midi source) (string? a) (number? b)) (str a " · Ch " (inc (long b)) " CC " c)
    (and (= :midi source) (number? a)) (str "MIDI Ch " (inc (long a)) " CC " b)
    (and (= :osc source) (string? a)) (str "OSC " a)
    (= :osc source) (str "OSC CC " b)
    (and (= :gamepad source) (number? a)) (str "Gamepad " (inc (long a)) " " (str/replace (name b) "-" " "))
    :else (str store-key)))

(defn binding-label
  "A trigger-map key as the user knows the control: \"APC40 mkII · Ch 1 Note 36\"
   (\"MIDI Ch 1 Note 36\" with no input), \"OSC /x\", \"Key Space\", a store key
   (a vector) as fader-label names it, or the key itself."
  [trigger-key]
  (case (when (map? trigger-key) (:source trigger-key))
    nil (if (vector? trigger-key) (fader-label trigger-key) (str trigger-key))
    :midi (str (if-let [device (:device trigger-key)] (str device " · ") "MIDI ")
               "Ch " (inc (or (:channel trigger-key) 0))
               " Note " (:note trigger-key))
    :osc (str "OSC " (:id trigger-key))
    :keyboard (str "Key " (keyboard/label (:id trigger-key)))
    (str trigger-key)))

(defn bindings-text
  "A control's bindings as the user knows them, \"MIDI Ch 1 Note 36 · Key Space\";
   \"\" for none."
  [bindings]
  (str/join " · " (map binding-label bindings)))

(defn target-bindings
  "A subscription: the trigger-map keys bound to target (learn-attempt/
   learn-target: {:type :toggle-show :target [:show id]}), in a stable order."
  [context target]
  (->> (fx/sub-val context get-in [:config :input :trigger-map])
       (keep (fn [[k action]] (when (= target (learn-attempt/learn-target action)) k)))
       (sort-by pr-str)
       vec))

(defn learn-menu-items
  "Every learn menu's Learn, Cancel Learning and Clear items for target (ids
   id-prefix-learn, -cancel-learn, -clear): Learn into the open show (with :capture,
   :continuous for a fader, when given), Cancel target's learn, Clear naming bindings."
  [context {:keys [id-prefix noun target capture bindings clear]}]
  (let [learn (fx/sub-ctx context input-subs/learn-for-target target)
        document-id (fx/sub-ctx context subs/document-id)]
  [{:fx/type :menu-item
    :id (str id-prefix "-learn")
    :text (str "Learn " noun "…")
    :on-action (cond-> {:event/type :input/start-learn :target-action target :document-id document-id}
                 capture (assoc :capture capture))}
   {:fx/type :menu-item
    :id (str id-prefix "-cancel-learn")
    :text "Cancel Learning"
    :disable (nil? learn)
    :on-action (merge {:event/type :input/cancel-learn} learn)}
   {:fx/type :menu-item
    :id (str id-prefix "-clear")
    :text (if (seq bindings)
            (str "Clear " noun (when (< 1 (count bindings)) "s") " (" (str/join ", " (map binding-label bindings)) ")")
            (str "Clear " noun))
    :disable (empty? bindings)
    :on-action clear}]))

(defn learn-prompt-style
  "The inline style of a learn's waiting prompt in a toolbar or a table row."
  []
  (str "-fx-text-fill: " (css/orange) "; -fx-font-weight: bold;"))

(defn- binding-row [{:keys [source id] :as trigger-key}]
  (let [shortcut (when (= :keyboard source) (keyboard/builtin-shortcut id))]
    {:fx/type :h-box
     :fx/key trigger-key
     :spacing 10
     :alignment :center-left
     :children [{:fx/type :v-box
                 :h-box/hgrow :always
                 :spacing 2
                 :children (cond-> [{:fx/type :label
                                     :text (binding-label trigger-key)
                                     :style-class ["label" "trigger-item-label"]}]
                             shortcut (conj {:fx/type :label
                                             :text (str "Overrides built-in shortcut: " (:label shortcut))
                                             :wrap-text true
                                             :style-class "label-secondary"}))}
                {:fx/type :button
                 :id (str "trigger-remove-" (hash trigger-key))
                 :text "Remove"
                 :style-class ["button" "danger"]
                 :on-action {:event/type :input/remove-trigger :trigger-key trigger-key}}]}))

(defn trigger-bank
  "The Controls dialog's list of a cell's learned controls, its Behavior picker
   (:behavior: a waiting learn's, else the first binding's, else the editor's choice)
   and Learn Control…. :target is the cell's (subs/cell-target)."
  [{:keys [cell-mode target trigger-map learn behavior document-id]}]
  (let [effects? (= cell-mode :effects)
        current-target target
        learning? (some? learn)
        cell-triggers (into []
                            (keep (fn [[k v]]
                                    (when (and (= (:type v) (:type target))
                                               (= (:target v) (:target target)))
                                      k)))
                            trigger-map)
        options (behavior-options cell-mode)
        option (u/seek #(= behavior (:id %)) options)]
    {:fx/type :v-box
     :spacing 10
     :padding 10
     :children
     [{:fx/type :label
       :id "trigger-configuration-title"
       :text "Learned Controls"
       :style-class "section-title"}

      {:fx/type :label
       :text (if effects?
               "Controls learned here switch this effect cell on and off"
               "Controls learned here play this cue cell")
       :style-class "label-secondary"}

      (if (seq cell-triggers)
        {:fx/type :v-box
         :id "trigger-mapped-list"
         :spacing 5
         :children
         (u/concatv
          (mapv binding-row cell-triggers)
          [{:fx/type :button
            :id "trigger-clear-all"
            :text "Clear All Controls"
            :style-class ["button"]
            :on-action {:event/type :input/clear-cell-triggers
                        :target-action current-target}}])}
        {:fx/type :label
         :text "No controls learned yet"
         :style-class "hint"})

      {:fx/type :h-box
       :id "trigger-behavior-controls"
       :spacing 8
       :alignment :center-left
       :children
       [{:fx/type :label :text "Behavior:" :min-width :use-pref-size}
        {:fx/type applied-value/applied-control
         :property :value
         :address [:trigger-behavior current-target]
         :value option
         :on-change (fn [chosen] {:event/type :input/update-cell-trigger-action
                                  :target-action current-target
                                  :document-id document-id
                                  :fx/event chosen})
         :desc {:fx/type :combo-box
                :id "trigger-behavior-selector"
                :items options
                :converter option-name}}]}

      {:fx/type :label
       :id "trigger-behavior-description"
       :text (:description option)
       :wrap-text true
       :style-class "label-secondary"}

      (if learning?
        {:fx/type :v-box
         :id "trigger-learning-panel"
         :spacing 5
         :children
         [{:fx/type :label
           :text (if effects? "Press the control for this effect" "Press the control for this cue")
           :style-class "label-primary"}
          {:fx/type :button
           :id "trigger-cancel-learn-button"
           :text "Cancel Learning"
           :style-class ["button" "danger"]
           :on-action (merge {:event/type :input/cancel-learn} learn)}]}
        {:fx/type :button
         :id "trigger-learn-button"
         :text "Learn Control…"
         :style-class ["button" "primary"]
         :on-action {:event/type :input/start-learn
                     :owner :trigger-editor
                     :target-action current-target
                     :document-id document-id}})]}))
