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
            [laser-show.subs :as subs])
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
      :name "Follow the cue's mode (toggle or retrigger)"
      :description "A press does what the cue's trigger mode says."}
     {:id :momentary
      :name "While held (momentary)"
      :description "The cue plays while the control is held down."}]))

(defn binding-label
  "A trigger-map key as the user knows the control: \"MIDI Ch 1 Note 36\",
   \"OSC /x\", \"Key Space\", or the key itself."
  [trigger-key]
  (case (:source trigger-key)
    :midi (str "MIDI Ch " (inc (or (:channel trigger-key) 0))
               " Note " (:note trigger-key))
    :osc (str "OSC " (:id trigger-key))
    :keyboard (str "Key " (keyboard/label (:id trigger-key)))
    (str trigger-key)))

(defn bindings-text
  "A pad's controls, \"MIDI Ch 1 Note 36 · Key Space\", or empty-hint
   while it has none."
  [bindings empty-hint]
  (if (seq bindings)
    (str/join " · " (map binding-label bindings))
    empty-hint))

(defn target-bindings
  "A subscription: the trigger-map keys bound to target (learn-attempt/
   learn-target: {:type :stop-all}, {:type :toggle-show :target [:show
   id]}), in a stable order."
  [context target]
  (->> (fx/sub-val context get-in [:config :input :trigger-map])
       (keep (fn [[k action]] (when (= target (learn-attempt/learn-target action)) k)))
       (sort-by pr-str)
       vec))

(defn learn-menu-items
  "A control's Learn, Cancel Learning and Clear menu items for target,
   ids id-prefix-learn, -cancel-learn and -clear, read through context:
   Learn starts a learn into the open show (subs/document-id), Cancel ends
   the one waiting for target (subs/learn-for-target; disabled while none
   waits), and Clear, named with its bindings (the noun plural for two or
   more), sends clear. noun is what the items call it: \"Control\",
   \"Stop Control\". Every learn menu builds its items here, so they read
   the same everywhere."
  [context {:keys [id-prefix noun target bindings clear]}]
  (let [learn (fx/sub-ctx context subs/learn-for-target target)
        document-id (fx/sub-ctx context subs/document-id)]
  [{:fx/type :menu-item
    :id (str id-prefix "-learn")
    :text (str "Learn " noun "…")
    :on-action {:event/type :input/start-learn :target-action target :document-id document-id}}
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
                 :style-class "button-danger"
                 :on-action {:event/type :input/remove-trigger :trigger-key trigger-key}}]}))

(defn fader-label
  "An input store key learned for a fader as the user knows the control:
   \"MIDI Ch 1 CC 7\", \"OSC /fader/1\", \"OSC CC 5\" (a mapped address),
   \"Gamepad 1 trigger left\", or the key itself."
  [[source a b :as store-key]]
  (cond
    (and (= :midi source) (number? a)) (str "MIDI Ch " (inc (long a)) " CC " b)
    (and (= :osc source) (string? a)) (str "OSC " a)
    (= :osc source) (str "OSC CC " b)
    (and (= :gamepad source) (number? a)) (str "Gamepad " (inc (long a)) " " (str/replace (name b) "-" " "))
    :else (str store-key)))

(defn trigger-bank
  "The Controls dialog's list of the controls learned for a cell, its
   Behavior picker and its Learn Control… button.
   
   Props:
   - :col, :row - Cell coordinates
   - :cell-mode - :cue or :effects
   - :trigger-map - Map of input-key -> target-action
   - :learn - The learn waiting for this cell, as its Cancel names it
     ({:learn-id :document-id}), or nil
   - :behavior - The behaviour shown (:follow or :momentary,
     subs/trigger-editor-behavior): a waiting learn's, else the cell's
     first binding's, else the editor's choice
   - :document-id - The open show's, sent with Learn and the choice"
  [{:keys [col row cell-mode trigger-map learn behavior document-id]}]
  (let [effects? (= cell-mode :effects)
        target-type (if effects? :trigger-effect :trigger-cue)
        current-target {:type target-type :target [col row]}
        learning? (some? learn)
        cell-triggers (into []
                            (keep (fn [[k v]]
                                    (when (and (= (:type v) target-type)
                                               (= (:target v) [col row]))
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
       :style-class "header-section"}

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
            :style-class "button-secondary"
            :on-action {:event/type :input/clear-cell-triggers
                        :target-action current-target}}])}
        {:fx/type :label
         :text "No controls learned yet"
         :style-class "dialog-placeholder-text"})

      {:fx/type :h-box
       :id "trigger-behavior-controls"
       :spacing 8
       :alignment :center-left
       :children
       [{:fx/type :label :text "Behavior:"}
        {:fx/type :combo-box
         :id "trigger-behavior-selector"
         :value option
         :items options
         :converter option-name
         :on-value-changed {:event/type :input/update-cell-trigger-action
                            :target-action current-target
                            :document-id document-id}}]}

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
           :style-class "button-danger"
           :on-action (merge {:event/type :input/cancel-learn} learn)}]}
        {:fx/type :button
         :id "trigger-learn-button"
         :text "Learn Control…"
         :style-class "button-primary"
         :on-action {:event/type :input/start-learn
                     :owner :trigger-editor
                     :target-action current-target
                     :document-id document-id}})]}))
