(ns laser-show.ui-test.keyframe-lane
  "The mouse on the keyframe panel's canvas, for UI tests: the only place that knows
   where the canvas draws a keyframe and which press selects, adds, moves or deletes
   one. Places are keyframe positions, 0 to 1."
  (:require [laser-show.events.core :as events]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline])
  (:import [javafx.event Event]
           [javafx.scene.canvas Canvas]
           [javafx.scene.input ContextMenuEvent KeyCode KeyEvent MouseButton MouseEvent]))

(def drag-label
  "What the undo stack calls a drag of a keyframe."
  "Move Keyframe")

(def ^:private side-margin 10.0)

(def ^:private keyframe-y 104.0)

(defn- canvas
  ^Canvas []
  (ui/first-node "#keyframe-lane"))

(defn- fire!
  [event-type button position & {:keys [clicks y shift?] :or {clicks 1 y keyframe-y}}]
  (let [^Canvas canvas (canvas)]
    (ui/on-fx-thread
     #(let [x (+ side-margin (* (double position) (- (.getWidth canvas) (* 2.0 side-margin))))
            scene (.localToScene canvas x (double y))
            screen (.localToScreen canvas x (double y))
            down? (contains? #{MouseEvent/MOUSE_PRESSED MouseEvent/MOUSE_DRAGGED} event-type)]
        (Event/fireEvent canvas (MouseEvent. event-type (.getX scene) (.getY scene) (.getX screen) (.getY screen)
                                             button (int clicks) (boolean shift?) false false false
                                             (and down? (= button MouseButton/PRIMARY)) false
                                             (and down? (= button MouseButton/SECONDARY))
                                             false false false nil))))))

(defn- click!
  [button position]
  (fire! MouseEvent/MOUSE_PRESSED button position)
  (fire! MouseEvent/MOUSE_RELEASED button position))

(defn select!
  "Selects the keyframe at position."
  [position]
  (click! MouseButton/PRIMARY position))

(defn select-also!
  "Shift-clicks the keyframe at position: selects it with the others, or takes it out."
  [position]
  (fire! MouseEvent/MOUSE_PRESSED MouseButton/PRIMARY position :shift? true)
  (fire! MouseEvent/MOUSE_RELEASED MouseButton/PRIMARY position :shift? true))

(defn add!
  "Adds a keyframe at position, where there is none."
  [position]
  (click! MouseButton/PRIMARY position)
  (fire! MouseEvent/MOUSE_PRESSED MouseButton/PRIMARY position :clicks 2)
  (fire! MouseEvent/MOUSE_RELEASED MouseButton/PRIMARY position :clicks 2))

(defn key!
  "Presses key on the lane, as its focus owner gets it; with shortcut?, the shortcut key
   held."
  ([key] (key! key false))
  ([^KeyCode key shortcut?]
   (let [canvas (canvas)
         mac? (.contains (.toLowerCase (System/getProperty "os.name")) "mac")]
     (ui/on-fx-thread #(Event/fireEvent canvas (KeyEvent. KeyEvent/KEY_PRESSED "" "" key false
                                                          (boolean (and shortcut? (not mac?))) false (boolean (and shortcut? mac?))))))))

(defn delete!
  "Deletes the keyframe at position: selects it and presses Delete."
  [position]
  (select! position)
  (events/flush!)
  (ui/sync-fx!)
  (key! KeyCode/DELETE))

(defn menu!
  "Right-clicks the lane at position; the menu shown."
  [position]
  (let [canvas (canvas)]
    (ui/on-fx-thread
     #(let [x (+ side-margin (* (double position) (- (.getWidth canvas) (* 2.0 side-margin))))
            scene (.localToScene canvas x keyframe-y)
            screen (.localToScreen canvas x keyframe-y)]
        (Event/fireEvent canvas (ContextMenuEvent. ContextMenuEvent/CONTEXT_MENU_REQUESTED (.getX scene) (.getY scene)
                                                   (.getX screen) (.getY screen) false nil))))
    (ui/wait-for! #(some? (ui/showing-context-menu "keyframe-lane-menu")))
    (ui/showing-context-menu "keyframe-lane-menu")))

(defn hold!
  "Presses the keyframe at from and drags it through each of positions, still held."
  [from & positions]
  (fire! MouseEvent/MOUSE_PRESSED MouseButton/PRIMARY from)
  (doseq [position positions]
    (fire! MouseEvent/MOUSE_DRAGGED MouseButton/PRIMARY position)))

(defn release!
  "Lets go at position of the keyframe hold! holds."
  [position]
  (fire! MouseEvent/MOUSE_RELEASED MouseButton/PRIMARY position))

(defn drag!
  "Drags the keyframe at from through each of positions and lets go at the last."
  [from & positions]
  (apply hold! from positions)
  (release! (last positions)))

(defn drag-on!
  "Moves the keyframe hold! holds to position and lets go."
  [position]
  (fire! MouseEvent/MOUSE_DRAGGED MouseButton/PRIMARY position)
  (release! position))

(defn drag-value!
  "Drags the point of the keyframe at position from value to value to of a
   parameter with range [lo hi]."
  [position from to [lo hi]]
  (let [y-of (fn [v] (+ 39.0 (* 66.0 (- 1.0 (/ (- v lo) (- hi lo))))))]
    (fire! MouseEvent/MOUSE_PRESSED MouseButton/PRIMARY position :y (y-of from))
    (fire! MouseEvent/MOUSE_DRAGGED MouseButton/PRIMARY position :y (y-of to))
    (fire! MouseEvent/MOUSE_RELEASED MouseButton/PRIMARY position :y (y-of to))))

(defn focused?
  "Is the lane its window's focus owner, the one a key press goes to?"
  []
  (let [canvas (canvas)]
    (ui/on-fx-thread #(.isFocused canvas))))

(defn hover!
  "Moves the pointer over position, no button down."
  [position]
  (fire! MouseEvent/MOUSE_MOVED MouseButton/NONE position))

(defn leave!
  "Moves the pointer off the canvas."
  []
  (fire! MouseEvent/MOUSE_EXITED MouseButton/NONE 0.0))

(defn grabbable?
  "Is the canvas's cursor that of a keyframe that can be picked up?"
  []
  (let [canvas (canvas)]
    (boolean (re-find #"hand|h-resize" (ui/on-fx-thread #(.getStyle canvas))))))

(defn positions-named
  "The positions, as text, the canvas writes while (f) runs."
  [f]
  (let [named (atom [])
        position-text keyframe-timeline/position-text]
    (with-redefs [keyframe-timeline/position-text (fn [position]
                                                    (let [text (position-text position)]
                                                      (swap! named conj text)
                                                      text))]
      (f)
      (ui/sync-fx!))
    @named))
