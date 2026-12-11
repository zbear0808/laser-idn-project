(ns laser-show.views.components.inline-edit
  "Reusable inline-editable text component for dialog headers.
   
   Uses double-click to enter edit mode, similar to the existing
   rename functionality in list items.
   
   The edit state is the dialog's :editing-name?, passed in as :editing?."
  (:require [cljfx.api :as fx]
            [laser-show.events.core :as events])
  (:import [javafx.scene.input KeyCode MouseButton MouseEvent]))

(defn- rename-text-field
  [{:keys [value placeholder on-commit on-cancel]}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [^javafx.scene.control.TextField node]
                 (javafx.application.Platform/runLater
                   (fn []
                     (.requestFocus node)
                     (javafx.application.Platform/runLater #(.selectAll node))))
                 (.addListener (.focusedProperty node)
                   (reify javafx.beans.value.ChangeListener
                     (changed [_ _ _ new-focused?]
                       (when-not new-focused?
                         (events/dispatch! on-cancel))))))
   :desc {:fx/type :text-field
          :text (or value "")
          :prompt-text placeholder
          :style-class "dialog-name-field"
          :on-action (fn [^javafx.event.ActionEvent e]
                       (let [new-value (.getText ^javafx.scene.control.TextField (.getSource e))]
                         (events/dispatch! (assoc on-commit :name new-value))))
          :on-key-pressed (fn [^javafx.scene.input.KeyEvent e]
                            (when (= (.getCode e) KeyCode/ESCAPE)
                              (events/dispatch! on-cancel)))}})

(defn start-edit
  "The event that puts dialog-id's name into edit mode."
  [dialog-id]
  {:event/type :ui/update-dialog-data :dialog-id dialog-id :editing-name? true})

(defn inline-edit-text
  "Inline editable text component for dialog headers.
   
   Uses double-click to enter edit mode (like list item rename).
   
   Props:
   - :dialog-id - The dialog whose :editing-name? a double-click sets and a
     cancel clears
   - :value - Current text value (string or nil)
   - :placeholder - Text shown when value is empty/nil
   - :editing? - Whether edit mode is active
   - :on-commit - Event map dispatched when editing completes, receives :name key
   - :id - optional, the label's id
   - :context-menu - optional, the label's context menu"
  [{:keys [id dialog-id value placeholder editing? on-commit context-menu]}]
  (let [on-start-edit (start-edit dialog-id)
        on-cancel {:event/type :ui/update-dialog-data :dialog-id dialog-id :editing-name? false}]
    (if editing?
      {:fx/type rename-text-field
       :value value
       :placeholder placeholder
       :on-commit on-commit
       :on-cancel on-cancel}
      {:fx/type fx/ext-let-refs
       :refs {::label {:fx/type fx/ext-on-instance-lifecycle
                       :on-created (fn [^javafx.scene.control.Label node]
                                     (.setOnMouseClicked node
                                       (reify javafx.event.EventHandler
                                         (handle [_ e]
                                           (let [^MouseEvent event e
                                                 click-count (.getClickCount event)
                                                 button (.getButton event)]
                                             (when (and (= button MouseButton/PRIMARY)
                                                        (>= click-count 2))
                                               (events/dispatch! on-start-edit)))))))
                       :desc (cond-> {:fx/type :label
                                      :text (if (seq value) value placeholder)
                                      :style-class (cond-> ["dialog-name-label"]
                                                     (empty? value) (conj "inline-edit-placeholder"))}
                               id (assoc :id id)
                               context-menu (assoc :context-menu context-menu))}}
       :desc {:fx/type fx/ext-get-ref
              :ref ::label}})))
