(ns laser-show.views.dialogs.common
  "What the dialogs share: names and titles, the trigger mode picker, the
   undo/redo keys and dialog-stage, the one stage every dialog window is."
  (:require [laser-show.views.components.text :as text]
            [cljfx.api :as fx]
            [laser-show.common.util :as u]
            [laser-show.events.core :as events]
            [laser-show.subs :as subs]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.key-triggers :as key-triggers])
  (:import [javafx.application Platform]
           [javafx.beans.value ChangeListener]
           [javafx.scene Parent]
           [javafx.scene.control Button]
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

(defn cue-window-title
  "\"Steps — Cue A1 \"Beams\"\": what the window edits (\"Steps\", \"Reroute\"), the
   cue under playback key cue-key at slot [col row] (\"?\" placed nowhere) and its
   name; a show's key gives \"… — Show \"Intro\"\"."
  [what cue-key slot cue-name]
  (if (shows/play-key? cue-key)
    (str what " — Show \"" (shows/title {:name cue-name}) "\"")
    (let [[col row] slot]
      (str what " — Cue " (if slot (u/cell-label col row) "?")
           (when (seq cue-name) (str " \"" cue-name "\""))))))

(defn close-button
  "The footer's Close button, which closes dialog-id."
  [dialog-id]
  {:fx/type :button
   :text "Close"
   :min-width :use-pref-size
   :style-class ["button"]
   :on-action {:event/type :ui/close-dialog :dialog-id dialog-id}})

(defn controls-button
  "The footer's ⚡ Controls… button, opening the trigger editor on the cell
   at [col row] of cell-mode (:cue or :effects)."
  [col row cell-mode]
  {:fx/type :button
   :text "⚡ Controls…"
   :min-width :use-pref-size
   :style-class ["button"]
   :on-action {:event/type :ui/open-dialog
               :dialog-id :trigger-editor
               :data {:col col :row row :cell-mode cell-mode}}})

(def trigger-mode-options
  "Options for per-cue trigger mode dropdown."
  [{:id :toggle :name "Toggle"}
   {:id :retrigger :name "Retrigger"}
   {:id :held :name "While held"}])

(defn trigger-mode-dropdown
  "The Trigger picker for the cue at [col row]: Toggle, Retrigger or While held."
  [{:keys [col row trigger-mode]}]
  (let [current-option (or (u/seek #(= (:id %) trigger-mode) trigger-mode-options)
                           (first trigger-mode-options))]
    {:fx/type :h-box
     :spacing 8
     :alignment :center-left
     :children [{:fx/type :label
                 :text "Trigger:"
                 :min-width :use-pref-size
                 :style-class "field-label"}
                (text/combo {:fx/type :combo-box
                             :id "cue-trigger-mode"
                             :value current-option
                             :pref-width 120
                             :min-width :use-pref-size
                             :items trigger-mode-options
                             :tooltip {:fx/type :tooltip
                                       :text (str "Toggle: a click starts the cue, the next one stops it\n"
                                                  "Retrigger: every click starts it again\n"
                                                  "While held: it plays while its pad, key or note is held down\n"
                                                  "The toolbar's Trigger can set it for every cue")}
                             :on-value-changed {:event/type :cue-chain/set-trigger-mode
                                                :col col
                                                :row row}}
                            :name)]}))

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

(defn- handle-escape-key
  [^KeyEvent e]
  (when (and (= KeyCode/ESCAPE (.getCode e))
             (not (or (.isConsumed e) (.isShiftDown e) (.isControlDown e) (.isAltDown e) (.isMetaDown e))))
    (.consume e)
    (events/dispatch! {:event/type :vibe/press :role :blackout})))

(defn- scene-key-handler
  [handlers]
  (when (seq handlers)
    (fn [^KeyEvent e]
      (run! (fn [handle] (when-not (.isConsumed e) (handle e))) handlers))))

(defn- fit-window-to-content!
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

(defn- focus-default-button!
  [^Parent root]
  (when-let [^Button button (u/seek #(and (instance? Button %) (.isDefaultButton ^Button %))
                                    (tree-seq #(instance? Parent %) #(.getChildrenUnmodifiable ^Parent %) root))]
    (.requestFocus button)))

(defn- focus-default-button-in-scene!
  [^Parent root]
  (.addListener (.sceneProperty root)
                (reify ChangeListener
                  (changed [_ _ _ scene]
                    (when scene (focus-default-button! root))))))

(defn- on-created
  [desc f]
  {:fx/type fx/ext-on-instance-lifecycle :on-created f :desc desc})

(defn dialog-stage
  "The window of dialog-id, shown while it is open; its close sends :ui/close-dialog unless
   :on-close-request. An :application-modal one opens on its default button. An Escape nothing else
   in a non-modal one takes is BLACKOUT; one that uses the key (a Cancel button) says :own-escape?."
  [{:keys [fx/context dialog-id title content modality resizable fit-to-content?
           width height min-width min-height on-close-request undo-keys? on-key-extra window-keys own-escape? on-focused-changed]}]
  (let [modality (or modality :none)
        undo? (if (some? undo-keys?) undo-keys? (= :none modality))
        on-key (scene-key-handler (filterv some? [(when undo? handle-undo-redo-key)
                                                  on-key-extra
                                                  (when (and (= :none modality) (not own-escape?)) handle-escape-key)]))
        scene (cond-> {:fx/type :scene
                       :stylesheets (fx/sub-ctx context subs/stylesheet-urls)
                       :root (cond-> content
                               fit-to-content? (on-created fit-window-to-content!)
                               (= :application-modal modality) (on-created focus-default-button-in-scene!))}
                on-key (assoc :on-key-pressed on-key))]
    (u/assoc-some {:fx/type :stage
                   :showing (fx/sub-ctx context subs/dialog-open? dialog-id)
                   :title title
                   :modality modality
                   :on-close-request (or on-close-request {:event/type :ui/close-dialog :dialog-id dialog-id})
                   :scene (if (= :none modality) (key-triggers/wrap-scene scene window-keys) scene)}
                  :on-focused-changed on-focused-changed
                  :resizable resizable
                  :width width
                  :height height
                  :min-width min-width
                  :min-height min-height)))
