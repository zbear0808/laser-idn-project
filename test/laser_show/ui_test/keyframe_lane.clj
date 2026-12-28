(ns laser-show.ui-test.keyframe-lane
  "The mouse on the keyframe panel's canvas, for UI tests: the only place that knows
   where the canvas draws a keyframe and which press selects, adds, moves or deletes
   one. Places are keyframe positions, 0 to 1."
  (:require [clojure.string :as str]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline])
  (:import [javafx.event Event]
           [javafx.scene.canvas Canvas]
           [javafx.scene.input MouseButton MouseEvent]))

(def drag-label
  "What the undo stack calls a drag of a keyframe."
  "Canvas Edit")

(def ^:private side-margin 30.0)

(def ^:private keyframe-y 34.0)

(defn- canvas
  ^Canvas []
  (ui/first-node ".keyframe-panel-timeline Canvas"))

(defn- fire!
  [event-type button position]
  (let [^Canvas canvas (canvas)]
    (ui/on-fx-thread
     #(let [x (+ side-margin (* (double position) (- (.getWidth canvas) (* 2.0 side-margin))))
            scene (.localToScene canvas x keyframe-y)
            screen (.localToScreen canvas x keyframe-y)
            down? (contains? #{MouseEvent/MOUSE_PRESSED MouseEvent/MOUSE_DRAGGED} event-type)]
        (Event/fireEvent canvas (MouseEvent. event-type (.getX scene) (.getY scene) (.getX screen) (.getY screen)
                                             button 1 false false false false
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

(defn add!
  "Adds a keyframe at position, where there is none."
  [position]
  (click! MouseButton/PRIMARY position))

(defn delete!
  "Deletes the keyframe at position."
  [position]
  (click! MouseButton/SECONDARY position))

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

(defn hover!
  "Moves the pointer over position, no button down."
  [position]
  (fire! MouseEvent/MOUSE_MOVED MouseButton/NONE position))

(defn leave!
  "Moves the pointer off the canvas."
  []
  (fire! MouseEvent/MOUSE_EXITED MouseButton/NONE 0.0))

(defn hand?
  "Is the canvas's cursor the hand of a keyframe that can be picked up?"
  []
  (let [canvas (canvas)]
    (str/includes? (ui/on-fx-thread #(.getStyle canvas)) "hand")))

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
