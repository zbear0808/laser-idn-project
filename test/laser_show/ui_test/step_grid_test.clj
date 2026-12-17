(ns laser-show.ui-test.step-grid-test
  "The steps window (target steps P2): opened from a cue's Target menu or its
   grid cell's ⇄, to click, drag or type the cue's steps. What each row says,
   the warnings and the guard for a state are
   laser-show.views.step-grid-desc-test's."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.views.components.step-grid :as step-grid-view]
            [laser-show.views.keys :as keys])
  (:import [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control ButtonBase Menu]
           [javafx.scene.input KeyCode KeyEvent MouseEvent TouchEvent TouchPoint TouchPoint$State]
           [javafx.stage Stage Window WindowEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private A :auto/left)
(def ^:private B :auto/right)
(def ^:private C :auto/center)

(def ^:private a1 [0 0])
(def ^:private b1 [1 0])

(defn- steps-of [k] (get-in (state/get-raw-state) [:chains :cue-chains k :target-steps]))
(defn- cue-params [] (steps-of a1))
(defn- steps [] (:steps (cue-params)))

(def ^:private cue-title "Steps — Cue A1 \"Beams\"")

(def ^:private new-steps
  {:rows [A B] :steps (vec (take 8 (cycle [[A] [B]]))) :rate 2.0 :offset 0.0
   :step-on :clock :clock :cue :restart-on :own})

(defn- grid-on-a1!
  ([] (grid-on-a1! {}))
  ([extra]
   (events/write-state! #(-> %
                             (assoc-in [:chains :cue-chains a1 :name] "Beams")
                             (update-in [:chains :cue-chains a1] dissoc :target)
                             (assoc-in [:chains :cue-chains a1 :target-steps] (merge new-steps extra))))))

(defn- open-grid! [k]
  (events/dispatch! {:event/type :step-grid/open :cue-key k})
  (ui/wait-for! #(some? (ui/query "#step-grid-body"))))

(defn- fire! [selector]
  (ui/wait-for! #(some? (ui/query selector)))
  (ui/on-fx-thread #(.fire ^ButtonBase (ui/query selector)))
  (ui/sync-fx!))

(defn- body ^Node [] (ui/query "#step-grid-body"))

(defn- cell-classes [row step]
  (ui/on-fx-thread #(set (.getStyleClass ^Node (ui/query (format "#step-cell-%d-%d" row step))))))

(defn- lit-cell? [row step] (contains? (cell-classes row step) "step-cell-on"))

(defn- fire-grid!
  [event-type x y]
  (ui/fire-mouse-at! (body) event-type x y)
  (ui/sync-fx!))

(defn- cell-centre
  [row step]
  [(* (+ step 0.5) step-grid-view/cell-w) (* (+ row 0.5) step-grid-view/cell-h)])

(defn- key!
  [code & {:keys [shift? shortcut?]}]
  (let [meta? (and shortcut? (= KeyCode/COMMAND (ui/shortcut-key-code)))
        ctrl? (and shortcut? (not meta?))]
    (ui/on-fx-thread #(Event/fireEvent (body) (KeyEvent. KeyEvent/KEY_PRESSED "" "" code (boolean shift?) (boolean ctrl?) false (boolean meta?))))
    (ui/sync-fx!)))

(defn- cursor [] (get-in (state/get-raw-state) [:ui :dialogs :step-grid-editor :cursor]))

(defn- target-chip-text []
  (let [chip (ui/first-node "#target-chip-cue")]
    (ui/on-fx-thread #(some-> ^javafx.scene.control.Labeled chip .getText))))

(deftest target-menu-adds-and-removes-steps-test
  (events/write-state! #(-> %
                            (assoc-in [:chains :cue-chains a1 :name] "Beams")
                            (assoc-in [:chains :cue-chains a1 :target] [A B])))
  (fixtures/open-cue-editor! 0 0)
  (testing "a cue's Target menu ends in Steps…, which gives it steps from its target and opens them"
    (ui/wait-for! #(some? (ui/menu-item "#target-chip-cue" {:id "target-steps-add"})))
    (is (nil? (ui/menu-item "#target-chip-cue" {:id "target-steps-edit"})) "no steps yet: nothing to edit")
    (is (nil? (ui/query "#pattern-chip-cue")) "and no Pattern chip beside it")
    (ui/fire-menu-item! "#target-chip-cue" {:id "target-steps-add"})
    (ui/wait-for! #(ui/window-showing? cue-title))
    (ui/wait-for! #(some? (body)))
    (is (= new-steps (cue-params)) "Left and Right, its target's two, 8 steps of Alternate at 2 a beat")
    (is (nil? (get-in (state/get-raw-state) [:chains :cue-chains a1 :target])) "the target gives way to them")
    (is (= "Add Steps" (history/undo-label (:history (state/get-raw-state)))))
    (ui/assert-text! "#step-row-0" "Left")
    (ui/assert-text! "#step-row-1" "Right")
    (is (lit-cell? 0 0))
    (is (lit-cell? 1 1))
    (testing "the chip says them"
      (ui/wait-for! #(= "Steps · 8 · Left Right · 2 a beat" (target-chip-text)))))
  (testing "with steps: Edit steps… opens them again"
    (fire! "#step-grid-close")
    (ui/wait-for! #(not (ui/window-showing? cue-title)))
    (ui/wait-for! #(some? (ui/menu-item "#target-chip-cue" {:id "target-steps-edit"})))
    (is (nil? (ui/menu-item "#target-chip-cue" {:id "target-steps-add"})))
    (ui/fire-menu-item! "#target-chip-cue" {:id "target-steps-edit"})
    (ui/wait-for! #(ui/window-showing? cue-title)))
  (testing "Remove steps: the cue inherits again, and the window on them closes"
    (ui/fire-menu-item! "#target-chip-cue" {:id "target-steps-remove"})
    (ui/wait-for! #(nil? (cue-params)))
    (ui/wait-for! #(not (ui/window-showing? cue-title)))
    (is (= "Remove Steps" (history/undo-label (:history (state/get-raw-state)))))
    (ui/wait-for! #(not= "Steps · 8 · Left Right · 2 a beat" (target-chip-text)))
    (ui/wait-for! #(some? (ui/menu-item "#target-chip-cue" {:id "target-steps-add"}))))
  (testing "a group picked in the menu takes the steps' place too"
    (ui/fire-menu-item! "#target-chip-cue" {:id "target-steps-add"})
    (ui/wait-for! #(some? (cue-params)))
    (ui/pick-menu-item! (ui/menu-items "#target-chip-cue") "Right")
    (ui/wait-for! #(= B (get-in (state/get-raw-state) [:chains :cue-chains a1 :target])))
    (is (nil? (cue-params)))))

(deftest grid-cell-badge-opens-the-steps-test
  (grid-on-a1!)
  (ui/wait-for! #(some? (ui/query "#grid-cell-steps-0-0")))
  (is (nil? (ui/query "#grid-cell-steps-1-0")) "a cue without steps has no ⇄")
  (ui/click! (ui/robot) "#grid-cell-steps-0-0")
  (ui/wait-for! #(ui/window-showing? cue-title))
  (ui/wait-for! #(some? (body)))
  (events/flush!)
  (is (nil? (get-in (state/get-raw-state) [:playback :active-cues a1])) "the click opened the steps, it played nothing"))

(defn- touch-press!
  [selector]
  (let [point (TouchPoint. 1 TouchPoint$State/PRESSED 5.0 5.0 5.0 5.0 nil nil)]
    (ui/on-fx-thread #(Event/fireEvent (ui/query selector) (TouchEvent. TouchEvent/TOUCH_PRESSED point [point] 1 false false false false)))
    (ui/sync-fx!)))

(deftest a-touch-on-the-steps-glyph-plays-no-held-cue-test
  (grid-on-a1!)
  (events/write-state! assoc-in [:chains :cue-chains a1 :trigger-mode] :held)
  (ui/wait-for! #(some? (ui/query "#grid-cell-steps-0-0")))
  (touch-press! "#grid-cell-steps-0-0")
  (is (events/flush!))
  (is (nil? (get-in (state/get-raw-state) [:playback :active-cues a1])) "the ⇄ keeps its touch: the pad under it plays nothing")
  (touch-press! "#grid-cell-0-0")
  (is (ui/wait-for! #(some? (get-in (state/get-raw-state) [:playback :active-cues a1]))) "the pad's own touch plays it"))

(deftest click-toggles-a-cell-test
  (grid-on-a1!)
  (open-grid! a1)
  (let [robot (ui/robot)]
    (ui/click! robot "#step-cell-1-0")
    (testing "an unlit cell lights"
      (ui/wait-for! #(= [A B] (first (steps)))))
    (ui/wait-for! #(lit-cell? 1 0))
    (is (= "Edit Step Grid" (history/undo-label (:history (state/get-raw-state)))))
    (is (= [1 0] (cursor)) "the cursor follows the click")
    (is (contains? (cell-classes 1 0) "step-cell-cursor"))
    (ui/click! robot "#step-cell-1-0")
    (testing "a lit one clears"
      (ui/wait-for! #(= [A] (first (steps)))))
    (ui/wait-for! #(not (lit-cell? 1 0)))))

(deftest ^:os-specific drag-paints-a-row-test
  (grid-on-a1! {:rows [A B C] :steps (vec (repeat 9 []))})
  (open-grid! a1)
  (testing "a press on an unlit cell lights every cell the drag crosses (Z6-Q3 A)"
    (let [depth (count (get-in (state/get-raw-state) [:history :undo-stack]))]
      (ui/fire-drag! (body) (* 3 step-grid-view/cell-w) 0)
      (ui/wait-for! #(= [[] [] [] [] [B] [B] [B] [B] []] (steps)))
      (is (= (inc depth) (count (get-in (state/get-raw-state) [:history :undo-stack]))) "one drag, one undo step")
      (is (nil? (get-in (state/get-raw-state) [:history :transaction])))
      (ui/wait-for! #(every? (fn [k] (lit-cell? 1 k)) [4 5 6 7]))))
  (testing "a press on a lit cell clears every cell crossed"
    (let [[x0 y0] (cell-centre 1 7)
          [x1 _] (cell-centre 1 5)]
      (fire-grid! MouseEvent/MOUSE_PRESSED x0 y0)
      (fire-grid! MouseEvent/MOUSE_DRAGGED x1 y0)
      (fire-grid! MouseEvent/MOUSE_RELEASED x1 y0)
      (ui/wait-for! #(= [[] [] [] [] [B] [] [] [] []] (steps))))))

(deftest ^:os-specific undo-reverts-a-drag-test
  (grid-on-a1! {:steps (vec (repeat 8 []))})
  (open-grid! a1)
  (let [[x0 y0] (cell-centre 0 1)
        [x1 _] (cell-centre 0 6)]
    (fire-grid! MouseEvent/MOUSE_PRESSED x0 y0)
    (fire-grid! MouseEvent/MOUSE_DRAGGED x1 y0)
    (fire-grid! MouseEvent/MOUSE_RELEASED x1 y0)
    (ui/wait-for! #(= [[] [A] [A] [A] [A] [A] [A] []] (steps)))
    (key! KeyCode/Z :shortcut? true)
    (testing "⌘Z (Ctrl+Z) undoes the whole drag"
      (ui/wait-for! #(= (vec (repeat 8 [])) (steps))))
    (ui/wait-for! #(not (lit-cell? 0 3)))
    (key! KeyCode/Z :shortcut? true :shift? true)
    (testing "and ⇧⌘Z redoes it"
      (ui/wait-for! #(= [[] [A] [A] [A] [A] [A] [A] []] (steps))))))

(defn- open-press [] (get-in (state/get-raw-state) [:history :transaction :gesture-id]))

(defn- grid-stage
  ^Stage []
  (ui/on-fx-thread #(some (fn [^Window w] (when (and (instance? Stage w) (.isShowing w) (= cue-title (.getTitle ^Stage w))) w))
                          (vec (Window/getWindows)))))

(defn- lose-window-focus!
  [^Stage stage]
  (ui/on-fx-thread
   #(let [setter (.getMethod (Class/forName "com.sun.javafx.stage.WindowHelper") "setFocused"
                             (into-array Class [Window Boolean/TYPE]))]
      (.invoke setter nil (object-array [stage false]))))
  (ui/sync-fx!))

(deftest intra-cell-motion-dispatches-nothing-test
  (grid-on-a1! {:steps (vec (repeat 8 []))})
  (open-grid! a1)
  (let [sent (atom [])
        [x y] (cell-centre 0 1)]
    (fixtures/record-dispatches!
     sent
     #(do
        (fire-grid! MouseEvent/MOUSE_PRESSED x y)
        (ui/wait-for! (fn [] (= [A] (nth (steps) 1))))
        (reset! sent [])
        (doseq [[dx dy] [[-4 -3] [0 0] [4 3]]]
          (fire-grid! MouseEvent/MOUSE_DRAGGED (+ x dx) (+ y dy)))
        (is (= [] @sent) "motions inside one cell: not one event")
        (doseq [k [2 3 4 5]]
          (fire-grid! MouseEvent/MOUSE_DRAGGED (first (cell-centre 0 k)) y))
        (fire-grid! MouseEvent/MOUSE_RELEASED (first (cell-centre 0 5)) y)
        (is (= [:step-grid/paint :step-grid/paint :step-grid/paint :step-grid/paint :step-grid/paint-end]
               (mapv :event/type @sent))
            "one paint for each new cell, then the end")
        (is (apply = (map :history/gesture-id @sent)) "all the press's own")))
    (ui/wait-for! #(= [[] [A] [A] [A] [A] [A] [] []] (steps)))
    (ui/wait-for! #(every? (fn [k] (lit-cell? 0 k)) [1 2 3 4 5]))
    (ui/wait-for! #(nil? (open-press)))
    (is (= 1 (fixtures/undo-depth)) "one undo step")
    (events/dispatch! {:event/type :edit/undo})
    (ui/wait-for! #(= (vec (repeat 8 [])) (steps)))
    (ui/wait-for! #(not (lit-cell? 0 3)))))

(deftest interrupted-press-finishes-once-test
  (grid-on-a1! {:rows [A B C] :steps (vec (repeat 8 []))})
  (let [sent (atom [])
        ends #(filterv (fn [e] (= :step-grid/paint-end (:event/type e))) @sent)
        held! (fn [row step]
                (let [[x y] (cell-centre row step)]
                  (fire-grid! MouseEvent/MOUSE_PRESSED x y)
                  (fire-grid! MouseEvent/MOUSE_DRAGGED (first (cell-centre row (inc step))) y)
                  (ui/wait-for! #(some? (open-press)))
                  (open-press)))
        sealed! (fn [n]
                  (ui/wait-for! #(and (nil? (open-press)) (= n (fixtures/undo-depth)))))
        lit-pair? (fn [row step] (and (lit-cell? row step) (lit-cell? row (inc step))))]
    (fixtures/record-dispatches!
     sent
     #(do
        (testing "the footer's Close"
          (open-grid! a1)
          (held! 0 0)
          (fire! "#step-grid-close")
          (ui/wait-for! (fn [] (not (ui/window-showing? cue-title))))
          (sealed! 1)
          (is (= [[A] [A]] (subvec (steps) 0 2)) "what the press painted stays"))
        (testing "the window's own close request: consumed, then closed by its state"
          (open-grid! a1)
          (held! 0 2)
          (let [stage (grid-stage)]
            (ui/on-fx-thread (fn [] (Event/fireEvent stage (WindowEvent. stage WindowEvent/WINDOW_CLOSE_REQUEST)))))
          (ui/wait-for! (fn [] (not (ui/window-showing? cue-title))))
          (sealed! 2))
        (testing "the focus moving within the window ends the press; the window stays"
          (open-grid! a1)
          (held! 0 4)
          (ui/on-fx-thread (fn [] (.requestFocus ^Node (ui/query "#step-grid-close"))))
          (sealed! 3)
          (is (ui/window-showing? cue-title))
          (ui/wait-for! (fn [] (lit-pair? 0 4))))
        (testing "another window taking the focus ends it too"
          (held! 1 0)
          (lose-window-focus! (grid-stage))
          (sealed! 4)
          (is (ui/window-showing? cue-title))
          (ui/wait-for! (fn [] (lit-pair? 1 0))))
        (testing "and so does the body going, with no close at all"
          (held! 1 2)
          (events/write-state! assoc-in [:ui :dialogs :step-grid-editor :open?] false)
          (ui/wait-for! (fn [] (not (ui/window-showing? cue-title))))
          (sealed! 5))
        (testing "each press sent its end once"
          (is (= 5 (count (ends))))
          (is (= 5 (count (distinct (map :history/gesture-id (ends)))))))
        (testing "an old end, delivered after a reopen and a new press, ends nothing"
          (let [old-end (first (ends))]
            (open-grid! a1)
            (let [new-press (held! 2 0)]
              (events/dispatch! old-end)
              (events/flush!)
              (is (= new-press (open-press)) "the new press is still open")
              (fire-grid! MouseEvent/MOUSE_RELEASED (first (cell-centre 2 1)) (second (cell-centre 2 1)))
              (sealed! 6))))))
    (is (= (vec (repeat 6 "Edit Step Grid")) (mapv :description (get-in (state/get-raw-state) [:history :undo-stack])))
        "six presses, six steps")
    (is (= [[A B C] [A B C] [A B] [A B] [A] [A] [] []] (steps)) "every no-release paint survived")))

(deftest ^:os-specific keyboard-moves-and-toggles-test
  (grid-on-a1! {:steps (vec (repeat 8 []))})
  (open-grid! a1)
  (ui/focus! (ui/robot) "#step-grid-body")
  (is (= [0 0] (cursor)))
  (key! KeyCode/RIGHT)
  (key! KeyCode/DOWN)
  (ui/wait-for! #(= [1 1] (cursor)))
  (ui/wait-for! #(contains? (cell-classes 1 1) "step-cell-cursor"))
  (testing "Space and Enter toggle the cell under the cursor"
    (key! KeyCode/SPACE)
    (ui/wait-for! #(= [B] (nth (steps) 1)))
    (key! KeyCode/ENTER)
    (ui/wait-for! #(= [] (nth (steps) 1)))
    (key! KeyCode/SPACE))
  (testing "Delete clears the cursor's step, in every row"
    (key! KeyCode/UP)
    (key! KeyCode/SPACE)
    (ui/wait-for! #(= [A B] (nth (steps) 1)))
    (key! KeyCode/DELETE)
    (ui/wait-for! #(= [] (nth (steps) 1))))
  (testing "Shift+→ and Shift+← rotate every row"
    (key! KeyCode/SPACE)
    (ui/wait-for! #(= [A] (nth (steps) 1)))
    (key! KeyCode/RIGHT :shift? true)
    (ui/wait-for! #(= [A] (nth (steps) 2)))
    (key! KeyCode/LEFT :shift? true)
    (ui/wait-for! #(= [A] (nth (steps) 1))))
  (testing "Home and End: the first step and the last"
    (key! KeyCode/END)
    (ui/wait-for! #(= [0 7] (cursor)))
    (key! KeyCode/HOME)
    (ui/wait-for! #(= [0 0] (cursor))))
  (testing "the arrows stop at the edges"
    (key! KeyCode/LEFT)
    (key! KeyCode/UP)
    (ui/wait-for! #(= [0 0] (cursor)))))

(deftest length-buttons-test
  (grid-on-a1!)
  (open-grid! a1)
  (fire! "#step-grid-length-16")
  (ui/wait-for! #(= 16 (count (steps))))
  (ui/wait-for! #(some? (ui/query "#step-cell-0-15")))
  (is (= (vec (concat (take 8 (cycle [[A] [B]])) (repeat 8 []))) (steps)) "rests at the end")
  (fire! "#step-grid-length-32")
  (ui/wait-for! #(= 32 (count (steps))))
  (fire! "#step-grid-length-8")
  (ui/wait-for! #(= 8 (count (steps))))
  (ui/wait-for! #(nil? (ui/query "#step-cell-0-8")))
  (testing "any length from 1 to 64 in the field (Z6-Q4 A)"
    (ui/fill! (ui/robot) "#step-grid-length" "12")
    (ui/submit! (ui/robot) "#step-grid-length")
    (ui/wait-for! #(= 12 (count (steps))))
    (ui/fill! (ui/robot) "#step-grid-length" "99")
    (ui/submit! (ui/robot) "#step-grid-length")
    (ui/wait-for! #(= 64 (count (steps))))
    (ui/wait-for! #(= "64" (ui/node-text "#step-grid-length")))))

(deftest toolbar-settings-edit-the-steps-test
  (grid-on-a1!)
  (open-grid! a1)
  (testing "Rate and Offset are plain numbers, one undo step each"
    (ui/fill! (ui/robot) "#param-rate-field" "4")
    (ui/submit! (ui/robot) "#param-rate-field")
    (ui/wait-for! #(= 4.0 (:rate (cue-params))))
    (ui/wait-for! #(= "4 a beat" (ui/node-text "#step-grid-rate-text")))
    (is (= "Edit Step Grid" (history/undo-label (:history (state/get-raw-state)))))
    (ui/fill! (ui/robot) "#param-offset-field" "99")
    (ui/submit! (ui/robot) "#param-offset-field")
    (testing "clamped to 64"
      (ui/wait-for! #(= 64.0 (:offset (cue-params)))))
    (ui/wait-for! #(= "64.00" (ui/node-text "#param-offset-field")))
    (ui/fill! (ui/robot) "#param-rate-field" "fast")
    (ui/submit! (ui/robot) "#param-rate-field")
    (testing "text that sets nothing is put back"
      (ui/wait-for! #(= "4.00" (ui/node-text "#param-rate-field")))
      (events/flush!)
      (is (= 4.0 (:rate (cue-params)))))))

(deftest add-and-remove-a-row-test
  (events/write-state! assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :zone-groups []}})
  (grid-on-a1!)
  (open-grid! a1)
  (let [p1 :auto.laser/p1]
    (testing "+ Row adds the first of Left, Right and each laser's own group that isn't a row (zone maps removal Q5 A)"
      (fire! "#step-grid-add-row")
      (ui/wait-for! #(= [A B p1] (:rows (cue-params))))
      (ui/assert-text! "#step-row-2" "Laser 1")
      (is (not (ui/on-fx-thread #(.isDisable ^Node (ui/query "#step-grid-add-row")))) "every one is a row: + Row still opens its menu")
      (ui/pick-menu-item! (ui/menu-items (ui/query "#step-grid-add-row")) "Odd")
      (ui/wait-for! #(= [A B p1 :auto/odd] (:rows (cue-params))))
      (ui/assert-text! "#step-row-3" "Odd")
      (ui/pick-menu-item! (ui/query "#step-row-3") "Remove row")
      (ui/wait-for! #(= [A B p1] (:rows (cue-params)))))
    (testing "a row's menu: Change ▸ any group or laser"
      (let [^Menu change (some #(when (= "Change" (ui/menu-label %)) %) (ui/menu-items (ui/query "#step-row-2")))]
        (is (some? change))
        (ui/pick-menu-item! (ui/on-fx-thread #(vec (.getItems change))) "Center"))
      (ui/wait-for! #(= [A B C] (:rows (cue-params))))
      (ui/assert-text! "#step-row-2" "Center"))
    (testing "a row's menu: Remove row"
      (ui/pick-menu-item! (ui/query "#step-row-0") "Remove row")
      (ui/wait-for! #(= [B C] (:rows (cue-params))))
      (is (every? #(not (some #{A} %)) (steps)) "no step names Left")
      (ui/assert-text! "#step-row-0" "Right"))
    (testing "+ Row adds again, and its menu takes any group or laser, never Every laser"
      (let [items (ui/menu-items (ui/query "#step-grid-add-row"))]
        (is (not-any? #{"Every laser, left to right"} (map ui/menu-label items)) "Every laser can't be a row")
        (ui/pick-menu-item! items "Odd"))
      (ui/wait-for! #(= [B C :auto/odd] (:rows (cue-params))))
      (ui/assert-text! "#step-row-2" "Odd"))
    (testing "Move down, and Every 2nd"
      (ui/pick-menu-item! (ui/query "#step-row-0") "Move down")
      (ui/wait-for! #(= [C B :auto/odd] (:rows (cue-params))))
      (ui/pick-menu-item! (ui/query "#step-row-0") "Every 2nd")
      (ui/wait-for! #(= [[C] [B] [C] [B] [C] [B] [C] [B]] (steps))))))

(deftest start-from-chase-test
  (grid-on-a1! {:rows [A B C]})
  (open-grid! a1)
  (is (= "Replaces the grid with the first 8 steps of Chase over these rows" (ui/tooltip-text "#step-grid-start-chase")))
  (fire! "#step-grid-start-chase")
  (ui/wait-for! #(= [[A] [B] [C] [A] [B] [C] [A] [B]] (steps)))
  (is (= "Edit Step Grid" (history/undo-label (:history (state/get-raw-state)))))
  (fire! "#step-grid-start-center-out")
  (ui/wait-for! #(= (vec (take 8 (cycle [[B] [A C]]))) (steps)))
  (fire! "#step-grid-clear")
  (ui/wait-for! #(= (vec (repeat 8 [])) (steps))))

(deftest ^:os-specific copy-and-paste-between-grids-test
  (grid-on-a1!)
  (events/write-state! assoc-in [:chains :cue-chains b1] {:items [] :target-steps (assoc new-steps :rows [C] :steps [[C] [] [C] []])})
  (open-grid! a1)
  (testing "the tooltips name the keys as the platform writes them"
    (is (= (str "Copy this grid (" (shortcuts/shortcut-text :c) ")") (ui/tooltip-text "#step-grid-copy")))
    (is (= (str "Paste the grid you copied (" (shortcuts/shortcut-text :v) ")") (ui/tooltip-text "#step-grid-paste"))))
  (is (ui/enabled? "#step-grid-paste") "nothing copied in this app yet: a paste would read the OS clipboard (keyboard plan D13 B)")
  (fire! "#step-grid-copy")
  (ui/wait-for! #(= :step-grid (get-in (state/get-raw-state) [:ui :clipboard :type])))
  (fire! "#step-grid-close")
  (open-grid! b1)
  (ui/wait-for! #(ui/enabled? "#step-grid-paste"))
  (fire! "#step-grid-paste")
  (testing "the rows it lacked, added"
    (ui/wait-for! #(= [C A B] (:rows (steps-of b1)))))
  (is (= (vec (take 8 (cycle [[A] [B]]))) (:steps (steps-of b1))) "A1's grid, by ref")
  (testing "⌘V (Ctrl+V) pastes too"
    (fire! "#step-grid-clear")
    (ui/wait-for! #(= (vec (repeat 8 [])) (:steps (steps-of b1))))
    (key! KeyCode/V :shortcut? true)
    (ui/wait-for! #(= (vec (take 8 (cycle [[A] [B]]))) (:steps (steps-of b1))))))

(defn- playhead-columns
  []
  (let [w (long (ui/on-fx-thread #(.getWidth ^javafx.scene.canvas.Canvas (ui/query "#step-grid-playhead"))))
        px (ui/node-pixels "#step-grid-playhead")
        y (long (/ step-grid-view/cell-h 2))]
    (vec (keep (fn [k]
                 (let [x (long (+ (* k step-grid-view/cell-w) (/ step-grid-view/cell-w 2)))]
                   (when (not= (unchecked-int 0xFFFFFFFF) (nth px (+ (* y w) x))) k)))
               (range (quot w (long step-grid-view/cell-w)))))))

(deftest playhead-follows-the-clock-test
  (events/write-state! assoc-in [:timing :bpm] 120.0)
  (grid-on-a1!)
  (open-grid! a1)
  (ui/assert-text! "#step-grid-now" "Not playing")
  (is (= [] (playhead-columns)) "no playhead while the cue doesn't play")
  (events/dispatch! {:event/type :transport/play})
  (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
  (ui/wait-for! #(some? (get-in (state/get-raw-state) [:playback :active-cues [0 0]])))
  (ui/wait-for! #(true? (get-in (state/get-raw-state) [:playback :playing?])))
  (fixtures/with-clock 1000000000
    (fn [at-ms]
      (let [step #(get-in (show-time/latest) [:target-steps a1])]
        (ui/wait-for! #(some? (step)))
        (testing "the playhead lights the column of the step the cue is on (:target-steps, step mod L)"
          (let [s0 (step)]
            (ui/wait-for! #(= (str "Step " (inc (mod s0 8)) " of 8") (ui/node-text "#step-grid-now")))
            (ui/wait-for! #(= [(mod s0 8)] (playhead-columns)))))
        (testing "and follows the clock"
          (reset! at-ms 750)
          (ui/wait-for! #(and (step) (pos? (mod (step) 8))))
          (let [s1 (step)]
            (ui/wait-for! #(= (str "Step " (inc (mod s1 8)) " of 8") (ui/node-text "#step-grid-now")))
            (ui/wait-for! #(= [(mod s1 8)] (playhead-columns)))))
        (testing "it reads the snapshot only: the clock writes no app state (08 invariant 7)"
          (is (nil? (get-in (state/get-raw-state) [:ui :dialogs :step-grid-editor :playhead]))))
        (testing "stopped: no playhead, and it says so"
          (events/write-state! assoc-in [:playback :active-cues] {})
          (ui/wait-for! #(nil? (step)))
          (ui/assert-text! "#step-grid-now" "Not playing")
          (ui/wait-for! #(= [] (playhead-columns))))))))

(deftest ^:os-specific keys-reach-the-grid-through-its-window-test
  (let [robot (ui/robot)
        push! (partial ui/press! robot)
        playing? #(true? (get-in (state/get-raw-state) [:playback :playing?]))]
    (grid-on-a1! {:steps (vec (repeat 8 []))})
    (open-grid! a1)
    (ui/focus! robot "#step-grid-body")
    (let [claims? (fn [id] (ui/on-fx-thread #(keys/claims? (.getFocusOwner (.getScene (body))) id)))]
      (is (every? claims? [:space :right :back_space :end]) "the focused grid keeps its editing keys")
      (is (not-any? claims? [:c :v :r]) "Copy and Paste are chords; bare letters can trigger"))
    (push! KeyCode/RIGHT)
    (ui/wait-for! #(= [0 1] (cursor)))
    (push! KeyCode/SPACE)
    (ui/wait-for! #(= [A] (nth (steps) 1)))
    (is (not (playing?)) "Space is the grid's here, not Play")
    (testing "⌘Z (Ctrl+Z) reaches the window's undo"
      (push! KeyCode/SHORTCUT KeyCode/Z)
      (ui/wait-for! #(= [] (nth (steps) 1))))
    (testing "and the grid's toolbar buttons leave the focus on the grid"
      (ui/click! robot "#step-grid-copy")
      (ui/wait-for! #(identical? (body) (ui/on-fx-thread (fn [] (.getFocusOwner (.getScene (body)))))))
      (push! KeyCode/END)
      (ui/wait-for! #(= [0 7] (cursor))))))
