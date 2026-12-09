(ns laser-show.views.components.commit-field
  "A text field that applies its text on Enter or when it loses focus, not on
   every keystroke."
  (:require [cljfx.api :as fx]
            [clojure.string :as str]
            [laser-show.events.core :as events])
  (:import [javafx.animation PauseTransition]
           [javafx.event EventHandler]
           [javafx.scene.control TextField]
           [javafx.scene.input KeyCode KeyCombination KeyCombination$Modifier KeyCodeCombination KeyEvent]
           [javafx.util Duration]))

(defn parse-whole
  "The whole number typed into a field, spaces around it allowed, or nil."
  [text]
  (parse-long (str/trim (str text))))

(defn parse-port
  "The port typed into a Port field, or nil unless it is 1-65535."
  [text]
  (let [port (parse-whole text)]
    (when (and port (<= 1 port 65535))
      port)))

(def ^:private undo-keys
  (KeyCodeCombination. KeyCode/Z (into-array KeyCombination$Modifier [KeyCombination/SHORTCUT_DOWN])))

(def ^:private redo-keys
  (KeyCodeCombination. KeyCode/Z (into-array KeyCombination$Modifier [KeyCombination/SHORTCUT_DOWN KeyCombination/SHIFT_DOWN])))

(defn- undo-filter
  ^EventHandler []
  (reify EventHandler
    (handle [_ e]
      (let [^KeyEvent e e
            ^TextField field (.getSource e)
            {:keys [text]} (.getUserData field)
            event (cond
                    (.match ^KeyCodeCombination redo-keys e) :edit/redo
                    (.match ^KeyCodeCombination undo-keys e) :edit/undo)]
        (when (and event (= text (.getText field)))
          (.consume e)
          (events/dispatch! {:event/type event}))))))

(def ^:private settle-ms
  300)

(defn commit
  "What committing typed does to a field drawn with text: nil when typed is
   text, {:dispatch event} when (on-commit typed) returns an event, and
   {:put-back text} when it returns nil."
  [text typed on-commit]
  (when (not= typed text)
    (if-let [event (on-commit typed)]
      {:dispatch event}
      {:put-back text})))

(defn settled-text
  "The text a field shows once a commit of typed has settled, or nil to
   leave it: the applied text when the field still shows typed and the app
   applied something else (the show lock refused it)."
  [typed shown applied]
  (when (and (= typed shown) (not= typed applied))
    applied))

(defn- show-applied-later!
  [^TextField field typed]
  (doto (PauseTransition. (Duration/millis settle-ms))
    (.setOnFinished (reify EventHandler
                      (handle [_ _]
                        (when-let [text (settled-text typed (.getText field) (:text (.getUserData field)))]
                          (.setText field text)))))
    (.play)))

(defn commit-field
  "A text field showing text, that applies what was typed on Enter or when it
   loses focus. (on-commit typed) returns the event to dispatch, or nil to
   reject the text, which puts text back. Text left as it was commits
   nothing; an event that applies nothing (refused by the show lock) puts it
   back too (settled-text). ⌘Z / ⇧⌘Z while it shows text are the
   app's Undo and Redo (undo-filter).
   
   Props: :id, :text (a string), :on-commit, :pref-width, :disable, :style-class
   (default [\"text-field-dark\"]), :style, :prompt-text"
  [{:keys [id text on-commit pref-width disable style-class style prompt-text]
    :or {style-class ["text-field-dark"]}}]
  (let [commit! (fn [^TextField field]
                  (let [typed (.getText field)
                        step (commit text typed on-commit)]
                    (if-let [event (:dispatch step)]
                      (do (events/dispatch! event)
                          (show-applied-later! field typed))
                      (when step
                        (.setText field ^String (:put-back step))))))]
    {:fx/type fx/ext-on-instance-lifecycle
     :on-created (fn [^TextField field]
                   (.addListener (.focusedProperty field)
                                 (reify javafx.beans.value.ChangeListener
                                   (changed [_ _ _ focused?]
                                     (when-not focused?
                                       (when-let [f (:commit! (.getUserData field))]
                                         (f field))))))
                   (.addEventFilter field KeyEvent/KEY_PRESSED (undo-filter)))
     :desc (cond-> {:fx/type :text-field
                    :id id
                    :text text
                    :pref-width pref-width
                    :disable (boolean disable)
                    :style-class style-class
                    :user-data {:commit! commit! :text text}
                    :on-action (fn [^javafx.event.ActionEvent e]
                                 (commit! (.getSource e)))}
             style (assoc :style style)
             prompt-text (assoc :prompt-text prompt-text))}))
