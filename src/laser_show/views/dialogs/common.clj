(ns laser-show.views.dialogs.common
  "What the dialogs share: names and titles, the trigger mode picker, the
   undo/redo keys and dialog-stage, the one stage every dialog window is
   (keyboard plan 02, D4 A)."
  (:require [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.views.key-triggers :as key-triggers])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.scene Parent]
           [javafx.scene.input KeyCode KeyEvent]))

(defn default-name
  "A chain's name until it has its own: \"Cell A1\"."
  [col row]
  (str "Cell " (u/cell-label col row)))

(defn window-title
  "\"Cue Chain Editor - Intro (Cell A1)\", or \"Cue Chain Editor - Cell A1\"
   when the chain has no name: the chain editors' titles."
  [prefix chain-name col row]
  (let [cell-id (default-name col row)]
    (str prefix " - " (if (seq chain-name) (str chain-name " (" cell-id ")") cell-id))))

(defn close-button
  "The footer's Close button, which closes dialog-id."
  [dialog-id]
  {:fx/type :button
   :text "Close"
   :min-width :use-pref-size
   :style-class "button-primary"
   :on-action {:event/type :ui/close-dialog :dialog-id dialog-id}})

(defn triggers-button
  "The footer's ⚡ Triggers... button, opening the trigger editor on the cell
   at [col row] of cell-mode (:cue or :effects)."
  [col row cell-mode]
  {:fx/type :button
   :text "⚡ Triggers..."
   :min-width :use-pref-size
   :style-class "button-secondary"
   :on-action {:event/type :ui/open-dialog
               :dialog-id :trigger-editor
               :data {:col col :row row :cell-mode cell-mode}}})

(def trigger-mode-options
  "Options for per-cue trigger mode dropdown."
  [{:id :toggle :name "Toggle"}
   {:id :retrigger :name "Retrigger"}])

(defn trigger-mode-dropdown
  "The Trigger picker for the cue at [col row]: Toggle or Retrigger."
  [{:keys [col row trigger-mode]}]
  (let [current-option (or (u/seek #(= (:id %) trigger-mode) trigger-mode-options)
                           (first trigger-mode-options))]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text "Trigger:"
                 :min-width :use-pref-size
                 :style-class "zone-picker-label"}
                {:fx/type :combo-box
                 :value current-option
                 :pref-width 120
                 :min-width :use-pref-size
                 :items trigger-mode-options
                 :tooltip {:fx/type :tooltip
                           :text (str "Toggle: a click starts the cue, the next one stops it\n"
                                      "Retrigger: every click starts it again\n"
                                      "The toolbar's Trigger can set it for every cue")}
                 :button-cell (fn [mode]
                                {:text (or (:name mode) "Toggle")})
                 :cell-factory {:fx/cell-type :list-cell
                                :describe (fn [mode]
                                            {:text (or (:name mode) "Toggle")})}
                 :on-value-changed {:event/type :cue-chain/set-trigger-mode
                                    :col col
                                    :row row}}]}))

(defn undo-redo-event
  "The event a key press in an editor window means: :edit/undo for
   Shortcut+Z, :edit/redo for Shift+Shortcut+Z or Shortcut+Y, else nil.
   key-data is {:code :z :shortcut? bool :shift? bool}."
  [{:keys [code shortcut? shift?]}]
  (when shortcut?
    (case code
      :z (if shift? :edit/redo :edit/undo)
      :y :edit/redo
      nil)))

(defn- key-data
  [^KeyEvent e]
  {:code (condp = (.getCode e) KeyCode/Z :z KeyCode/Y :y nil)
   :shortcut? (or (.isShortcutDown e) (.isControlDown e))
   :shift? (.isShiftDown e)})

(defn- handle-undo-redo-key
  [^KeyEvent e]
  (when-let [event-type (undo-redo-event (key-data e))]
    (.consume e)
    (events/dispatch! {:event/type event-type})
    true))

(defn scene-key-handler
  "Undo/redo first, then the dialog's own keys. A focused control gets its
   keys before the scene. extra-fn consumes only the keys it handles."
  [extra-fn]
  (if extra-fn
    (fn [e] (when-not (handle-undo-redo-key e) (extra-fn e)))
    handle-undo-redo-key))

(defn- fit-window-to-content!
  "Keep a dialog's window the size of its content (dialog-stage's
   :fit-to-content?; the stage sets no :width or :height). After any layout change the window is sized to the
   scene again when the content's preferred height isn't the window's, so
   the window is as big as the platform's fonts and title bar need. Reads
   only the node, never state."
  [^Parent root]
  (.addListener (.needsLayoutProperty root)
                (reify ChangeListener
                  (changed [_ _ _ needs?]
                    (when needs?
                      (Platform/runLater
                       (fn []
                         (when-let [scene (.getScene root)]
                           (when-let [window (.getWindow scene)]
                             (when (> (Math/abs (- (.prefHeight root (.getWidth scene)) (.getHeight scene))) 0.5)
                               (.sizeToScene window)))))))))))

(defn dialog-stage
  "The window of the dialog dialog-id: shown while the dialog is open, its
   stylesheets the main window's (they follow Reload Styles), closed by the
   window's close through :ui/close-dialog unless :on-close-request says
   otherwise.

   Props:
   - :dialog-id, :title, :content (the scene's root description) - required
   - :modality - :none (default) or :application-modal; :resizable
   - :width :height :min-width :min-height - the stage's
   - :on-close-request - the window's close (default :ui/close-dialog)
   - :undo-keys? - Shortcut+Z, Shift+Shortcut+Z and Shortcut+Y undo and
     redo (default true for :none, false for a modal question)
   - :on-key-extra - (fn [KeyEvent]) for the dialog's own keys, after undo
     and redo; it consumes what it uses
   - :claimed-keys - keys this editor uses anywhere in its window
   - :fit-to-content? - the window follows its content's size
     (fit-window-to-content!)"
  [{:keys [fx/context dialog-id title content modality resizable fit-to-content?
           width height min-width min-height on-close-request undo-keys? on-key-extra claimed-keys]}]
  (let [modality (or modality :none)
        undo? (if (some? undo-keys?) undo-keys? (= :none modality))
        on-key (if undo? (scene-key-handler on-key-extra) on-key-extra)
        scene (cond-> {:fx/type :scene
                       :stylesheets (fx/sub-ctx context subs/stylesheet-urls)
                       :root (if fit-to-content?
                               {:fx/type fx/ext-on-instance-lifecycle
                                :on-created fit-window-to-content!
                                :desc content}
                               content)}
                on-key (assoc :on-key-pressed on-key))]
    (u/assoc-some {:fx/type :stage
                   :showing (fx/sub-ctx context subs/dialog-open? dialog-id)
                   :title title
                   :modality modality
                   :on-close-request (or on-close-request {:event/type :ui/close-dialog :dialog-id dialog-id})
                   :scene (if (= :none modality) (key-triggers/wrap-scene scene claimed-keys) scene)}
                  :resizable resizable
                  :width width
                  :height height
                  :min-width min-width
                  :min-height min-height)))
