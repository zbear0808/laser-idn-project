(ns laser-show.ui-test.safety-editor-test
  "The safety zone editor in the projector panel (zones plan Z1): drag the
   limit, add and remove blocked areas, type the numbers, ask before growing
   a live projector's area, and Identify's reason when it can't run."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.keys :as keys])
  (:import [javafx.event ActionEvent Event]
           [javafx.scene Node Parent]
           [javafx.scene.control TextField]
           [javafx.scene.input KeyCode MouseButton MouseEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- app-state [] (state/get-raw-state))

(defn- zone [] (get-in (app-state) [:projectors :a :safety]))

(defn- with-projector!
  "Projector :a, selected, with zone; :running? sets the stream on (the
   projector then counts as outputting: enabled, with a host)."
  [zone & {:keys [running?]}]
  (events/write-state! #(-> %
                            (assoc :projectors {:a {:name "Fake 1" :host "127.0.0.1" :port 7255 :service-id 1
                                                    :enabled? true :zone-groups [:all] :safety zone
                                                    :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
                            (assoc-in [:projector-ui :active-projector] :a)
                            (assoc-in [:backend :streaming :running?] (boolean running?)))))

(defn- px
  "The canvas pixel of model x (the editor's 260 px canvas, 10 px margin)."
  [x]
  (+ 10.0 (* (/ (+ x 1.0) 2.0) 240.0)))

(defn- py [y]
  (+ 10.0 (* (/ (- 1.0 y) 2.0) 240.0)))

(defn- mouse-event!
  "Fire one primary-button mouse event at node's local (x, y), as a real
   mouse sends it, on the FX thread this runs on."
  [^Node node event-type x y]
  (let [scene (.localToScene node (double x) (double y))
        screen (.localToScreen node (double x) (double y))]
    (Event/fireEvent node
                     (MouseEvent. event-type (.getX scene) (.getY scene) (.getX screen) (.getY screen)
                                  MouseButton/PRIMARY 1 false false false false
                                  (not= event-type MouseEvent/MOUSE_RELEASED) false false
                                  false false false nil))))

(defn- fire-canvas!
  "Fire one primary-button mouse event at the canvas's local (x, y), as a
   real mouse sends it (headless, a robot drag loses its button)."
  [event-type x y]
  (let [^Node node (ui/query "#safety-canvas")]
    (ui/on-fx-thread #(mouse-event! node event-type x y))
    (ui/sync-fx!)))

(defn- fire-press-and-drag!
  "Press on the canvas at (x0, y0) and drag to (x1, y1) in four moves,
   still holding the button."
  [[x0 y0] [x1 y1]]
  (fire-canvas! MouseEvent/MOUSE_PRESSED x0 y0)
  (doseq [i (range 1 5)]
    (fire-canvas! MouseEvent/MOUSE_DRAGGED (+ x0 (* (- x1 x0) (/ i 4.0))) (+ y0 (* (- y1 y0) (/ i 4.0))))))

(defn- fire-canvas-drag!
  "Press on the canvas at (x0, y0), drag to (x1, y1) and release."
  [from [x1 y1 :as to]]
  (fire-press-and-drag! from to)
  (fire-canvas! MouseEvent/MOUSE_RELEASED x1 y1))

(defn- in-one-render!
  "(f find) on the FX thread in one go, find being (fn [selector] node) in
   the main window: no render runs in between, so every field f commits
   commits from the same render."
  [f]
  (let [window (ui/main-window)]
    (ui/on-fx-thread #(let [^Parent root (.getRoot (.getScene window))]
                        (f (fn [selector] (.lookup root selector)))))
    (ui/sync-fx!)))

(defn- enter!
  "Type text into field and press Enter (its action), on the FX thread."
  [^TextField field text]
  (.setText field text)
  (Event/fireEvent field (ActionEvent.)))

(deftest drag-the-limit-in-test
  (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []})
  (ui/click! (ui/robot) "#projectors-tab")
  (ui/wait-for! #(some? (ui/query "#safety-canvas")))
  (fire-canvas-drag! [(px 0.8) (py 0.0)] [(- (px 0.8) 40.0) (py 0.0)])
  (ui/wait-for! #(< (get-in (zone) [:limit 2]) 0.5))
  (is (< 0.4 (get-in (zone) [:limit 2]) 0.5) "the right edge followed the mouse")
  (is (= [-0.8 -0.8] (subvec (:limit (zone)) 0 2)) "the other edges stayed")
  (testing "the field shows it"
    (ui/wait-for! #(= (format "%.2f" (get-in (zone) [:limit 2])) (ui/node-text "#safety-limit-x1"))))
  (testing "the drag is one press, one step: Undo puts the edge back, Redo drags it in again (reactivity plan 16)"
    (ui/wait-for! #(nil? (get-in (app-state) [:history :transaction])))
    (is (= ["Change Safety Zone"] (mapv :description (get-in (app-state) [:history :undo-stack]))))
    (let [dragged (get-in (zone) [:limit 2])]
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(= 0.8 (get-in (zone) [:limit 2])))
      (events/dispatch! {:event/type :edit/redo})
      (ui/wait-for! #(= dragged (get-in (zone) [:limit 2]))))))

(deftest escape-puts-back-the-zone-test
  (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []})
  (ui/click! (ui/robot) "#projectors-tab")
  (ui/wait-for! #(some? (ui/query "#safety-canvas")))
  (fire-press-and-drag! [(px 0.8) (py 0.0)] [(- (px 0.8) 40.0) (py 0.0)])
  (ui/wait-for! #(< (get-in (zone) [:limit 2]) 0.5))
  (is (ui/on-fx-thread #(keys/claims? (ui/query "#safety-canvas") :escape)) "Escape cancels the drag")
  (ui/press! (ui/robot) KeyCode/ESCAPE)
  (ui/wait-for! #(= 0.8 (get-in (zone) [:limit 2])))
  (is (not (ui/on-fx-thread #(keys/claims? (ui/query "#safety-canvas") :escape))) "no drag left to cancel")
  (fire-canvas! MouseEvent/MOUSE_RELEASED (- (px 0.8) 40.0) (py 0.0))
  (is (= [-0.8 -0.8 0.8 0.8] (:limit (zone))) "the zone from before the drag, and the release changes nothing")
  (is (not (get-in (app-state) [:ui :dialogs :confirm :open?])) "it didn't ask"))

(deftest drag-a-blocked-area-test
  (with-projector! {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.2 -0.2 0.2 0.2]]})
  (ui/click! (ui/robot) "#projectors-tab")
  (ui/wait-for! #(some? (ui/query "#safety-canvas")))
  (fire-canvas-drag! [(px 0.0) (py 0.0)] [(+ (px 0.0) 24.0) (py 0.0)])
  (ui/wait-for! #(> (get-in (zone) [:blocked 0 0]) -0.15))
  (let [[x0 y0 x1 y1] (get-in (zone) [:blocked 0])]
    (is (< (Math/abs x0) 1e-6) "it moved right by 24 px (0.2): from -0.2 to 0")
    (is (< (Math/abs (- 0.4 (- x1 x0))) 1e-6) "its size stayed")
    (is (= [-0.2 0.2] [y0 y1]))))

(deftest a-field-and-a-drag-from-one-render-both-stay-test
  ;; Follow-up B3: a drag sends the numbers it moves, never the zone it was
  ;; drawn with, so a field's edit that lands after that render stays
  (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []})
  (ui/click! (ui/robot) "#projectors-tab")
  (ui/wait-for! #(some? (ui/query "#safety-canvas")))
  (testing "Enter in x0, then a drag of the right edge in, before the editor shows the first"
    (in-one-render! (fn [find]
                      (enter! (find "#safety-limit-x0") "-0.6")
                      (let [canvas (find "#safety-canvas")]
                        (mouse-event! canvas MouseEvent/MOUSE_PRESSED (px 0.8) (py 0.0))
                        (doseq [i (range 1 5)]
                          (mouse-event! canvas MouseEvent/MOUSE_DRAGGED (- (px 0.8) (* 10.0 i)) (py 0.0)))
                        (mouse-event! canvas MouseEvent/MOUSE_RELEASED (- (px 0.8) 40.0) (py 0.0)))))
    (ui/wait-for! #(< (get-in (zone) [:limit 2]) 0.5))
    (ui/wait-for! #(nil? (get-in (app-state) [:history :transaction])))
    (is (= -0.6 (get-in (zone) [:limit 0])) "the field's edit stays")
    (is (< 0.4 (get-in (zone) [:limit 2]) 0.5) "and the drag moved its edge")
    (is (= [-0.8 0.8] [(get-in (zone) [:limit 1]) (get-in (zone) [:limit 3])]))
    (is (= ["Change Safety Zone" "Change Safety Zone"] (mapv :description (get-in (app-state) [:history :undo-stack])))
        "one undo step each")
    (ui/assert-text! "#safety-limit-x0" "-0.60")))

(deftest a-drag-out-asks-and-its-allow-gives-only-that-zone-test
  ;; Follow-up B3: the drag's question is one of its own; its Allow applies
  ;; only to the zone it asked about
  (let [robot (ui/robot)
        question "Allow light in a larger area?"]
    (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []} :running? true)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#safety-canvas")))
    (testing "a drag out asks on release, and Allow sets the edge it moved"
      (fire-canvas-drag! [(px 0.8) (py 0.0)] [(+ (px 0.8) 18.0) (py 0.0)])
      (ui/wait-for! #(some #{question} (ui/window-titles)))
      (is (= [-0.8 -0.8 0.8 0.8] (:limit (zone))) "nothing changes before the answer")
      (ui/click! robot "#confirm-ok")
      (ui/wait-for! #(< 0.9 (get-in (zone) [:limit 2])))
      (is (= [-0.8 -0.8 0.8] (mapv #(get-in (zone) [:limit %]) [0 1 3])))
      (ui/wait-for! #(not (some #{question} (ui/window-titles)))))
    (testing "an edit of the zone while it asks: the old Allow writes nothing, and says so"
      (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []} :running? true)
      (ui/wait-for! #(= "0.80" (ui/node-text "#safety-limit-x1")))
      (fire-canvas-drag! [(px 0.8) (py 0.0)] [(+ (px 0.8) 18.0) (py 0.0)])
      (ui/wait-for! #(some #{question} (ui/window-titles)))
      (events/dispatch! {:event/type :projectors/set-safety-coordinate :projector-id :a :path [:limit 0] :value -0.6})
      (ui/wait-for! #(= -0.6 (get-in (zone) [:limit 0])))
      (ui/click! robot "#confirm-ok")
      (ui/wait-for! #(= "Safety zone changed; review the edit again" (get-in (app-state) [:ui :notice :text])))
      (is (= {:limit [-0.6 -0.8 0.8 0.8] :blocked []} (zone)) "the newer edit stays, and the drag doesn't land")
      (ui/wait-for! #(not (some #{question} (ui/window-titles)))))))

(deftest add-and-remove-a-blocked-area-test
  (let [robot (ui/robot)]
    (with-projector! {:limit [-0.8 -0.6 0.8 1.0] :blocked []})
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#safety-add-blocked-button")
    (ui/wait-for! #(= 1 (count (:blocked (zone)))))
    (ui/wait-for! #(some? (ui/query "#safety-remove-blocked-0")))
    (ui/click! robot "#safety-remove-blocked-0")
    (ui/wait-for! #(empty? (:blocked (zone))))))

(deftest number-fields-commit-test
  (let [robot (ui/robot)]
    (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []})
    (ui/click! robot "#projectors-tab")
    (ui/fill! robot "#safety-limit-x1" "0.5")
    (ui/press! robot KeyCode/ENTER)
    (ui/wait-for! #(= 0.5 (get-in (zone) [:limit 2])))
    (testing "a number outside -1..1 is refused, and the field shows the stored value"
      (ui/fill! robot "#safety-limit-x1" "3")
      (ui/press! robot KeyCode/ENTER)
      (ui/wait-for! #(= "0.50" (ui/node-text "#safety-limit-x1")))
      (is (= 0.5 (get-in (zone) [:limit 2]))))))

(deftest two-coordinate-commits-from-one-render-test
  ;; plans/2026-11-23-cljfx-reactivity/08@385b6bac §1: each field sends its own
  ;; coordinate, so a second commit from the same render keeps the first
  (let [undo-depth #(count (get-in (app-state) [:history :undo-stack]))]
    (with-projector! {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
    (ui/click! (ui/robot) "#projectors-tab")
    (ui/assert-text! "#safety-limit-x0" "-0.50")
    (testing "Enter in x0, then in y1, before the editor shows the first"
      (in-one-render! (fn [find]
                        (enter! (find "#safety-limit-x0") "-0.4")
                        (enter! (find "#safety-limit-y1") "0.3")))
      (ui/wait-for! #(= {:limit [-0.4 -0.5 0.5 0.3] :blocked []} (zone)))
      (ui/assert-text! "#safety-limit-x0" "-0.40")
      (ui/assert-text! "#safety-limit-y1" "0.30")
      (is (= 2 (undo-depth)) "one undo step each"))
    (testing "leaving x1 commits it as Enter does, and Enter in y0 keeps it"
      (in-one-render! (fn [find]
                        (let [^TextField x1 (find "#safety-limit-x1")
                              ^TextField y0 (find "#safety-limit-y0")]
                          (.requestFocus x1)
                          (.setText x1 "0.4")
                          (.requestFocus y0)
                          (enter! y0 "-0.3"))))
      (ui/wait-for! #(= {:limit [-0.4 -0.3 0.4 0.3] :blocked []} (zone)))
      (ui/assert-text! "#safety-limit-x1" "0.40")
      (ui/assert-text! "#safety-limit-y0" "-0.30")
      (ui/assert-text! "#safety-limit-x0" "-0.40")
      (ui/assert-text! "#safety-limit-y1" "0.30")
      (is (= 4 (undo-depth))))))

(deftest blocked-area-fields-commit-from-one-render-test
  ;; plans/2026-11-23-cljfx-reactivity/08@385b6bac §7 example 2, after the rows moved:
  ;; a blocked area's fields send the layout the editor shows now
  (let [robot (ui/robot)]
    (with-projector! {:limit [-0.5 -0.5 0.5 0.5]
                      :blocked [[-0.45 -0.45 -0.35 -0.35] [-0.2 -0.2 0.2 0.2] [0.3 0.3 0.4 0.4]]})
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#safety-remove-blocked-0")
    (ui/wait-for! #(= [[-0.2 -0.2 0.2 0.2] [0.3 0.3 0.4 0.4]] (:blocked (zone))))
    (ui/assert-text! "#safety-blocked-0-x0" "-0.20")
    (in-one-render! (fn [find]
                      (enter! (find "#safety-blocked-0-x0") "-0.3")
                      (enter! (find "#safety-blocked-0-y1") "0.25")))
    (ui/wait-for! #(= {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.3 -0.2 0.2 0.25] [0.3 0.3 0.4 0.4]]} (zone)))
    (ui/assert-text! "#safety-blocked-0-x0" "-0.30")
    (ui/assert-text! "#safety-blocked-0-y1" "0.25")
    (ui/assert-text! "#safety-blocked-1-x0" "0.30")))

(deftest growing-while-streaming-asks-test
  (let [robot (ui/robot)]
    (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []} :running? true)
    (ui/click! robot "#projectors-tab")
    (ui/fill! robot "#safety-limit-x1" "0.95")
    (ui/press! robot KeyCode/ENTER)
    (ui/wait-for! #(some #{"Allow light in a larger area?"} (ui/window-titles)))
    (is (= 0.8 (get-in (zone) [:limit 2])) "nothing changes before the answer")
    (ui/assert-text! "#confirm-message" "Fake 1 is on. Light can reach places it couldn't before.")
    (ui/click! robot "#confirm-ok")
    (ui/wait-for! #(= 0.95 (get-in (zone) [:limit 2])))))

(deftest cancelled-field-shows-the-stored-zone-test
  (let [robot (ui/robot)]
    (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []} :running? true)
    (ui/click! robot "#projectors-tab")
    (ui/fill! robot "#safety-limit-x1" "0.95")
    (ui/press! robot KeyCode/ENTER)
    (ui/wait-for! #(some #{"Allow light in a larger area?"} (ui/window-titles)))
    (ui/click! robot "#confirm-cancel")
    (ui/wait-for! #(not (some #{"Allow light in a larger area?"} (ui/window-titles))))
    (ui/wait-for! #(= "0.80" (ui/node-text "#safety-limit-x1")))
    (is (= 0.8 (get-in (zone) [:limit 2])))))

(deftest identify-needs-stream-test
  (with-projector! nil)
  (ui/click! (ui/robot) "#projectors-tab")
  (ui/assert-disabled! "#projector-identify-button")
  (ui/assert-text! "#projector-identify-note" "Turn on Stream to see it on the laser")
  (testing "a turned-off projector says so"
    (events/write-state! #(-> % (assoc-in [:backend :streaming :running?] true)
                              (assoc-in [:projectors :a :enabled?] false)))
    (ui/wait-for! #(= "Fake 1 is turned off" (ui/node-text "#projector-identify-note"))))
  (testing "streaming, on: Identify can run"
    (events/write-state! assoc-in [:projectors :a :enabled?] true)
    (ui/wait-for! #(ui/enabled? "#projector-identify-button"))))

(deftest locked-coordinate-allows-shrinking-and-restores-a-refused-widening-test
  ;; plans/2026-11-23-cljfx-reactivity/13@385b6bac §7: the show lock lets a zone get
  ;; smaller and refuses a larger one; the field shows what is stored
  (let [robot (ui/robot)
        notice-id #(get-in (app-state) [:ui :notice :id])
        undo-depth #(count (get-in (app-state) [:history :undo-stack]))]
    (with-projector! {:limit [-0.8 -0.8 0.8 0.8] :blocked []} :running? false)
    (ui/click! robot "#projectors-tab")
    (ui/assert-text! "#safety-limit-x0" "-0.80")
    (events/dispatch! {:event/type :vibe/set-show-lock :locked? true})
    (ui/wait-for! #(true? (get-in (app-state) [:ui :show-lock?])))
    (testing "the left edge in, to -0.6: smaller, so it goes through"
      (let [depth (undo-depth)]
        (ui/fill! robot "#safety-limit-x0" "-0.6")
        (ui/press! robot KeyCode/ENTER)
        (ui/wait-for! #(= [-0.6 -0.8 0.8 0.8] (:limit (zone))))
        (ui/assert-text! "#safety-limit-x0" "-0.60")
        (is (= (inc depth) (undo-depth)) "one undo step")
        (is (nil? (get-in (app-state) [:ui :show-lock-notice])))))
    (testing "out to -0.9: larger, refused, and the field shows the zone"
      (let [depth (undo-depth)
            before (notice-id)]
        (ui/fill! robot "#safety-limit-x0" "-0.9")
        (ui/press! robot KeyCode/ENTER)
        (ui/wait-for! #(and (some? (notice-id)) (not= before (notice-id))
                            (= {:text "Larger safety zone refused" :event :projectors/set-safety-coordinate}
                               (get-in (app-state) [:ui :show-lock-notice]))))
        (is (= [-0.6 -0.8 0.8 0.8] (:limit (zone))))
        (ui/assert-text! "#safety-limit-x0" "-0.60")
        (is (= depth (undo-depth)) "no undo step")))))

(deftest unreadable-coordinate-fields-require-reset-test
  ;; plans/2026-11-23-cljfx-reactivity/08@385b6bac §7 example 5: a zone that can't be
  ;; read is drawn as the whole range, but only Reset replaces it
  (let [robot (ui/robot)
        bad {:limit [0 0]}
        fields ["#safety-limit-x0" "#safety-limit-y0" "#safety-limit-x1" "#safety-limit-y1"]
        question "Allow light in a larger area?"]
    (with-projector! {:limit [-0.5 -0.5 0.5 0.5] :blocked []})
    (ui/click! robot "#projectors-tab")
    (ui/assert-enabled! "#safety-limit-y1")
    (testing "an edit sent from the fields as they were, handled once the zone can't be read, leaves it as it is"
      (in-one-render! (fn [find]
                        (events/dispatch! {:event/type :dev/write-state :f assoc-in :args [[:projectors :a :safety] bad]})
                        (enter! (find "#safety-limit-y1") "0.3")))
      (ui/wait-for! #(some? (ui/query "#safety-unreadable")))
      (doseq [field fields] (ui/assert-disabled! field))
      (events/flush!)
      (is (= bad (zone))))
    (testing "streaming, Reset asks, and Cancel leaves the zone as it is"
      (events/write-state! assoc-in [:backend :streaming :running?] true)
      (ui/click! robot "#safety-reset-button")
      (ui/wait-for! #(some #{question} (ui/window-titles)))
      (ui/click! robot "#confirm-cancel")
      (ui/wait-for! #(not (some #{question} (ui/window-titles))))
      (is (= bad (zone)))
      (is (some? (ui/query "#safety-unreadable")))
      (ui/assert-disabled! "#safety-limit-x0"))
    (testing "off, Reset puts the whole range, and the fields edit it"
      (events/write-state! assoc-in [:backend :streaming :running?] false)
      (ui/click! robot "#safety-reset-button")
      (ui/wait-for! #(= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (zone)))
      (ui/wait-for! #(nil? (ui/query "#safety-unreadable")))
      (doseq [field fields] (ui/assert-enabled! field))
      (ui/assert-text! "#safety-limit-x0" "-1.00")
      (ui/fill! robot "#safety-limit-x0" "-0.8")
      (ui/press! robot KeyCode/ENTER)
      (ui/wait-for! #(= [-0.8 -1.0 1.0 1.0] (:limit (zone))))
      (ui/assert-text! "#safety-limit-x0" "-0.80"))))
