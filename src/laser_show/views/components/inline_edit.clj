(ns laser-show.views.components.inline-edit
  "A dialog header's name, which a double-click makes editable, as a list row's
   rename is. Enter or focus loss applies what was typed (unchanged text only
   ends the edit), and Escape cancels. The edit state is the dialog's
   :editing-name?, passed in as :editing?."
  (:require [cljfx.api :as fx]
            [laser-show.events.core :as events])
  (:import [javafx.scene.control TextField]
           [javafx.scene.input KeyCode MouseButton MouseEvent]))

(defn- done!
  [^TextField field]
  (.put (.getProperties field) ::done true))

(defn- on-blur!
  [^TextField field]
  (when-not (.get (.getProperties field) ::done)
    (done! field)
    (let [{:keys [value on-commit on-cancel]} (.getUserData field)
          text (.getText field)]
      (events/dispatch! (if (= text (or value "")) on-cancel (assoc on-commit :name text))))))

(defn- rename-text-field
  [{:keys [id value placeholder on-commit on-cancel]}]
  {:fx/type fx/ext-on-instance-lifecycle
   :on-created (fn [^TextField node]
                 (javafx.application.Platform/runLater
                   (fn []
                     (.requestFocus node)
                     (javafx.application.Platform/runLater #(.selectAll node))))
                 (.addListener (.focusedProperty node)
                   (reify javafx.beans.value.ChangeListener
                     (changed [_ _ _ new-focused?]
                       (when-not new-focused?
                         (on-blur! node))))))
   :desc {:fx/type :text-field
          :id id
          :text (or value "")
          :prompt-text placeholder
          :style-class "dialog-name-field"
          :user-data {:value value :on-commit on-commit :on-cancel on-cancel}
          :on-action (fn [^javafx.event.ActionEvent e]
                       (let [^TextField field (.getSource e)]
                         (done! field)
                         (events/dispatch! (assoc (:on-commit (.getUserData field)) :name (.getText field)))))
          :on-key-pressed (fn [^javafx.scene.input.KeyEvent e]
                            (when (= (.getCode e) KeyCode/ESCAPE)
                              (let [^TextField field (.getSource e)]
                                (.consume e)
                                (done! field)
                                (events/dispatch! (:on-cancel (.getUserData field))))))}})

(defn start-edit
  "The event that puts dialog-id's name into edit mode."
  [dialog-id]
  {:event/type :ui/update-dialog-data :dialog-id dialog-id :editing-name? true})

(defn inline-edit-text
  "A dialog header's text that a double-click makes editable; :on-commit gets :name, and
   cancel clears the dialog's :editing-name?. The label's id is <:id-prefix>-name-label,
   the field's <:id-prefix>-name-field."
  [{:keys [id-prefix dialog-id value placeholder editing? on-commit context-menu]}]
  (let [on-start-edit (start-edit dialog-id)
        on-cancel {:event/type :ui/update-dialog-data :dialog-id dialog-id :editing-name? false}]
    (if editing?
      {:fx/type rename-text-field
       :id (str id-prefix "-name-field")
       :value value
       :placeholder placeholder
       :on-commit on-commit
       :on-cancel on-cancel}
      (cond-> {:fx/type :label
               :id (str id-prefix "-name-label")
               :text (if (seq value) value placeholder)
               :style-class (cond-> ["dialog-name-label"]
                              (empty? value) (conj "inline-edit-placeholder"))
               :on-mouse-clicked (fn [^MouseEvent event]
                                   (when (and (= MouseButton/PRIMARY (.getButton event))
                                              (>= (.getClickCount event) 2))
                                     (events/dispatch! on-start-edit)))}
        context-menu (assoc :context-menu context-menu)))))
