(ns laser-show.views.popups
  "What a popup keeps for itself: a tooltip hides on Escape and lets the key
   go on to its window; a colour palette closes and keeps it, as menus and
   lists do by themselves, but a click that closes one goes on too."
  (:import [javafx.collections ListChangeListener ListChangeListener$Change]
           [javafx.event EventHandler]
           [javafx.scene.control ContextMenu Tooltip]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.stage PopupWindow Window]))

(defonce ^:private keep-escape
  (reify EventHandler
    (handle [_ e]
      (when (= KeyCode/ESCAPE (.getCode ^KeyEvent e))
        (.setConsumeAutoHidingEvents ^PopupWindow (.getSource e) true)))))

(defn- set-escape!
  [window]
  (when (and (instance? PopupWindow window) (not (instance? ContextMenu window)))
    (.setConsumeAutoHidingEvents ^PopupWindow window false)
    (when-not (instance? Tooltip window)
      (.addEventHandler ^PopupWindow window KeyEvent/KEY_PRESSED keep-escape))))

(defonce ^:private on-windows
  (reify ListChangeListener
    (onChanged [_ change]
      (while (.next ^ListChangeListener$Change change)
        (run! set-escape! (.getAddedSubList ^ListChangeListener$Change change))))))

(defn menu-open?
  "Is a menu, list or palette open in any window? Call on the FX thread."
  []
  (boolean (some #(and (instance? PopupWindow %) (not (instance? Tooltip %)) (.isShowing ^Window %)) (Window/getWindows))))

(defn watch!
  "Watches the popups of every window from now on; calling it again adds
   nothing. Call on the FX thread."
  []
  (doto (Window/getWindows)
    (.removeListener ^ListChangeListener on-windows)
    (.addListener ^ListChangeListener on-windows)))
