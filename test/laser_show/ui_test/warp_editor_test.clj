(ns laser-show.ui-test.warp-editor-test
  "Warp's editor in the effect chain's window: a handle dragged and undone, one past the
   canvas's edge and back, Tab and the arrows, and Reset, on the base params and on the
   selected keyframe's, each one undo step."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.warp :as warp]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.event Event]
           [javafx.scene.canvas Canvas]
           [javafx.scene.control Button]
           [javafx.scene.input KeyCode KeyEvent MouseEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- warp-effect []
  (let [s (state/get-raw-state)]
    (get-in s (tg/fx-path s [0 0] :items 0))))

(defn- open-warp!
  [extra]
  (events/write-state! tg/with-fx [0 0]
                       {:active? false
                        :items [(merge {:id (random-uuid) :effect-id :warp :enabled? true
                                        :params (effects/get-default-params :warp)}
                                       extra)]})
  (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(ui/first-node "#warp-canvas")))

(defn- warp-canvas ^Canvas [] (ui/first-node "#warp-canvas"))

(defn- canvas-px
  [reach [wx wy]]
  (let [side (.getWidth (warp-canvas))
        cy (/ (- side 12.0) 2.0)
        k (/ (- cy 10.0) reach)]
    [(+ (/ side 2.0) (* wx k)) (- cy (* wy k))]))

(defn- drag-handle!
  [reach from & stops]
  (let [canvas (warp-canvas)
        fire! (fn [event-type at] (let [[x y] (canvas-px reach at)] (ui/fire-mouse-at! canvas event-type x y)))]
    (fire! MouseEvent/MOUSE_PRESSED from)
    (run! #(fire! MouseEvent/MOUSE_DRAGGED %) stops)
    (fire! MouseEvent/MOUSE_RELEASED (last stops))))

(defn- near?
  [expected actual]
  (every? (fn [[k v]] (< (abs (- (double v) (double (get actual k ##Inf)))) 1e-6)) expected))

(defn- warp-params-become?
  [changed]
  (ui/wait-for! #(near? (merge warp/handle-identity changed) (:params (warp-effect)))))

(defn- undo! [] (events/dispatch! {:event/type :edit/undo}))

(defn- reset-warp! []
  (let [^Button button (ui/first-node "#warp-reset")]
    (ui/on-fx-thread #(.fire button))))

(defn- press-key!
  [code]
  (let [canvas (warp-canvas)]
    (ui/on-fx-thread #(Event/fireEvent canvas (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false false false false)))))

(deftest a-warp-handle-drags-and-resets-test
  (open-warp! {})
  (let [before (fixtures/undo-depth)
        third (/ 1.0 3.0)]
    (testing "a handle dragged in two moves: its two params, one undo step, and undone"
      (drag-handle! 1.1 [third third] [0.4 0.6] [0.5 0.75])
      (is (warp-params-become? {:x-2-2 0.5 :y-2-2 0.75}))
      (is (ui/wait-for! #(= (inc before) (fixtures/undo-depth))))
      (undo!)
      (is (warp-params-become? {})))
    (testing "a corner dragged far past the canvas's edge stops at 2, and is there to drag back"
      (drag-handle! 1.1 [1.0 1.0] [1.5 1.5] [9.0 1.5])
      (is (warp-params-become? {:x-3-3 2.0 :y-3-3 1.5}))
      (drag-handle! 2.0 [2.0 1.5] [1.25 1.25])
      (is (warp-params-become? {:x-3-3 1.25 :y-3-3 1.25})))
    (testing "Reset: every handle at rest, one undo step, and undone"
      (let [depth (fixtures/undo-depth)]
        (reset-warp!)
        (is (warp-params-become? {}))
        (is (= (inc depth) (fixtures/undo-depth)))
        (undo!)
        (is (warp-params-become? {:x-3-3 1.25 :y-3-3 1.25}))))))

(deftest warp-keys-pick-and-nudge-a-handle-test
  (open-warp! {})
  (press-key! KeyCode/TAB)
  (press-key! KeyCode/UP)
  (is (warp-params-become? {:y-1-0 -0.995}) "the bottom row's second handle, nudged up"))

(deftest warp-edits-the-selected-keyframe-test
  (open-warp! {:keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                    :keyframes [{:position 0.0 :params (assoc warp/handle-identity :x-0-0 -0.5)}
                                                {:position 1.0 :params (assoc warp/handle-identity :x-0-0 -0.25)}]}})
  (let [params #(mapv :params (get-in (warp-effect) [:keyframe-modulator :keyframes]))
        [start end] (params)
        depth (fixtures/undo-depth)]
    (drag-handle! 1.1 [-0.5 -1.0] [-0.75 -0.5])
    (is (ui/wait-for! #(near? {:x-0-0 -0.75 :y-0-0 -0.5} (first (params)))))
    (is (ui/wait-for! #(= (inc depth) (fixtures/undo-depth))))
    (reset-warp!)
    (is (ui/wait-for! #(= [warp/handle-identity end] (params))) "the selected keyframe's 32 params, no other's")
    (is (ui/wait-for! #(= (+ 2 depth) (fixtures/undo-depth))) "one undo step")
    (undo!)
    (undo!)
    (is (ui/wait-for! #(= [start end] (params))))
    (is (= (effects/get-default-params :warp) (:params (warp-effect))) "the base params as they were")))
