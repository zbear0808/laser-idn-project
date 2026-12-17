(ns laser-show.input.pointer
  "A pad's raw JavaFX pointer event read as a press or a release: the vibe
   pads, the toolbar's E-STOP and BLACKOUT, the STEP pad and a cue cell's
   While-held pad all read it here. Pure."
  (:import [javafx.scene.input MouseButton MouseEvent TouchEvent]))

(defn action
  "What a pad's raw JavaFX event does: :press, :release or nil. A touch
   counts by its own point's events (synthesized mouse events left out); a
   mouse by its primary button only (the secondary, or a Ctrl-click, is the menu)."
  [e]
  (condp instance? e
    MouseEvent (let [^MouseEvent e e]
                 (when (and (not (.isSynthesized e)) (= MouseButton/PRIMARY (.getButton e)))
                   (condp = (.getEventType e)
                     MouseEvent/MOUSE_PRESSED (when-not (.isPopupTrigger e) :press)
                     MouseEvent/MOUSE_RELEASED :release
                     nil)))
    TouchEvent (condp = (.getEventType ^TouchEvent e)
                 TouchEvent/TOUCH_PRESSED :press
                 TouchEvent/TOUCH_RELEASED :release
                 nil)
    nil))
