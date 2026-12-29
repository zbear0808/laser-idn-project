(ns laser-show.ui-test.show-editor
  "Opening the timeline editor on a library show from a UI test."
  (:require [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.testfx :as ui]))

(defn dialog-show
  "The show the timeline editor's dialog names."
  []
  (get-in (state/get-raw-state) [:ui :dialogs :timeline-cue-editor :show-id]))

(defn editor-shown? []
  (some (fn [title] (and title (.startsWith ^String title "Timeline Editor")))
        (ui/window-titles)))

(defn new-show-from-cue!
  "Copy the cue at [col row] into a new show (New Show from Cue), which
   opens the editor on it, or shows it in the open editor. Its id."
  [col row]
  (let [before (dialog-show)]
    (events/dispatch! {:event/type :shows/new-from-cue :col col :row row})
    (ui/wait-for! #(let [id (dialog-show)]
                     (and (some? id) (not= before id)
                          (get-in (state/get-raw-state) (shows/show-path id))
                          (get-in (state/get-raw-state) [:ui :dialogs :timeline-cue-editor :open?]))))
    (ui/wait-for! editor-shown?)
    (dialog-show)))

(defn open-show!
  "Put show (a timeline cue map) in the library as id and open the editor
   on it. id."
  [id show]
  (events/write-state! assoc-in (shows/show-path id) show)
  (events/dispatch! {:event/type :shows/open-editor :show-id id})
  (ui/wait-for! #(= id (dialog-show)))
  (ui/wait-for! editor-shown?)
  id)

(defn fire-at-canvas!
  "Fire each of steps, :press, :release or :menu, at x, y of the lane canvas
   with button, Control held when ctrl?; clicks is the click it is of a
   double-click, 1 when not given."
  ([x y button ctrl? steps] (fire-at-canvas! x y button ctrl? steps 1))
  ([x y button ctrl? steps clicks]
  (let [^javafx.scene.Node canvas (first (ui/query-all "#timeline-canvas"))]
    (doseq [step steps]
      (ui/on-fx-thread
       #(let [screen (.localToScreen canvas (double x) (double y))
              scene (.localToScene canvas (double x) (double y))
              x (.getX scene)
              y (.getY scene)
              sx (.getX screen)
              sy (.getY screen)
              down? (= :press step)]
          (javafx.event.Event/fireEvent
           canvas
           (if (= :menu step)
             (javafx.scene.input.ContextMenuEvent. javafx.scene.input.ContextMenuEvent/CONTEXT_MENU_REQUESTED
                                                   x y sx sy false nil)
             (javafx.scene.input.MouseEvent. ({:press javafx.scene.input.MouseEvent/MOUSE_PRESSED
                                               :release javafx.scene.input.MouseEvent/MOUSE_RELEASED} step)
                                             x y sx sy button (int clicks)
                                             false ctrl? false false
                                             (and down? (= javafx.scene.input.MouseButton/PRIMARY button)) false
                                             (and down? (= javafx.scene.input.MouseButton/SECONDARY button))
                                             false false true nil)))))
      (ui/sync-fx!)))))
