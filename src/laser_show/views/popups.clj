(ns laser-show.views.popups
  "What Escape does with a popup open: a tooltip hides and lets the key go on
   to its window, and a colour palette closes and keeps it, as menus and lists
   do by themselves."
  (:import [javafx.collections ListChangeListener ListChangeListener$Change]
           [javafx.event EventHandler]
           [javafx.scene.control ColorPicker Tooltip]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.stage PopupWindow Window]))

(defonce ^:private close-palette
  (reify EventHandler
    (handle [_ e]
      (when (= KeyCode/ESCAPE (.getCode ^KeyEvent e))
        (let [owner (.getOwnerNode ^PopupWindow (.getSource e))]
          (when (instance? ColorPicker owner)
            (.consume e)
            (.hide ^ColorPicker owner)))))))

(defn- set-escape!
  [window]
  (cond
    (instance? Tooltip window)
    (.setConsumeAutoHidingEvents ^Tooltip window false)

    (and (instance? PopupWindow window) (instance? ColorPicker (.getOwnerNode ^PopupWindow window)))
    (.addEventHandler ^PopupWindow window KeyEvent/KEY_PRESSED close-palette)))

(defonce ^:private on-windows
  (reify ListChangeListener
    (onChanged [_ change]
      (while (.next ^ListChangeListener$Change change)
        (run! set-escape! (.getAddedSubList ^ListChangeListener$Change change))))))

(defn watch!
  "Watches the popups of every window from now on; calling it again adds
   nothing. Call on the FX thread."
  []
  (doto (Window/getWindows)
    (.removeListener ^ListChangeListener on-windows)
    (.addListener ^ListChangeListener on-windows)))
