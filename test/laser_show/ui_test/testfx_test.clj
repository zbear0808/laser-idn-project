(ns laser-show.ui-test.testfx-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.animation PauseTransition]
           [javafx.event EventHandler]
           [javafx.scene Scene]
           [javafx.scene.control Label]
           [javafx.scene.input KeyCode MouseEvent]
           [javafx.scene.layout Pane Region]
           [javafx.stage Stage]
           [javafx.util Duration]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- ms-since [t0] (/ (- (System/nanoTime) (long t0)) 1e6))

(defn- after-ms!
  [ms f]
  (ui/on-fx-thread #(doto (PauseTransition. (Duration/millis ms))
                      (.setOnFinished (reify EventHandler (handle [_ _] (f))))
                      (.play))))

(defn- show-stage!
  ^Stage [id]
  (doto (Stage.)
    (.setScene (Scene. (doto (Label. "a stand-in") (.setId id))))
    (.show)))

(defn- close! [stage]
  (when-let [^Stage s @stage]
    (ui/on-fx-thread #(.close s))))

(deftest holds-for-sees-a-node-that-comes-mid-window-test
  (let [stage (atom nil)
        absent? #(nil? (ui/query "#testfx-test-late"))]
    (try
      (testing "nothing comes: true, at the window's end"
        (let [t0 (System/nanoTime)]
          (is (true? (ui/holds-for! 100 absent?)))
          (is (<= 100 (ms-since t0)))))
      (testing "a node that comes 150 ms in: false as it comes, long before the window's end"
        (after-ms! 150 #(reset! stage (show-stage! "testfx-test-late")))
        (let [t0 (System/nanoTime)]
          (is (false? (ui/holds-for! 10000 absent?)))
          (is (some? @stage))
          (is (< (ms-since t0) 5000))))
      (finally (close! stage)))))

(deftest mouse-helpers-land-where-they-say-test
  (let [seen (atom [])
        stage (atom nil)
        target (Region.)
        robot (ui/robot)
        landed (fn [helper!]
                 (reset! seen [])
                 (helper!)
                 (ui/sync-fx!)
                 (set (map (fn [^MouseEvent e] [(Math/round (.getX e)) (Math/round (.getY e)) (.isSynthesized e)]) @seen)))]
    (try
      (ui/on-fx-thread
       #(do (doto target
              (.setId "testfx-test-target")
              (.setPrefSize 100 40)
              (.relocate 300 200)
              (.addEventHandler MouseEvent/ANY
                                (reify EventHandler
                                  (handle [_ e]
                                    (when (#{MouseEvent/MOUSE_PRESSED MouseEvent/MOUSE_RELEASED MouseEvent/MOUSE_CLICKED
                                             MouseEvent/MOUSE_DRAGGED MouseEvent/DRAG_DETECTED} (.getEventType ^MouseEvent e))
                                      (swap! seen conj e))))))
            (reset! stage (doto (Stage.)
                            (.setScene (Scene. (doto (Pane.) (-> .getChildren (.add target))) 500 400))
                            (.show)))))
      (doseq [[helper helper!]
              {"press-node!" #(ui/press-node! robot "#testfx-test-target")
               "release-node!" #(ui/release-node! robot "#testfx-test-target")
               "modifier-click-node!" #(ui/modifier-click-node! robot target KeyCode/SHIFT)
               "fire-double-click!" #(ui/fire-double-click! target)
               "fire-drag-detected!" #(ui/fire-drag-detected! target)
               "fire-mouse-at!" #(ui/fire-mouse-at! target MouseEvent/MOUSE_PRESSED 50 20)}]
        (is (= #{[50 20 false]} (landed helper!)) helper))
      (is (= #{[50 20 false] [60 20 false] [70 20 false]} (landed #(ui/fire-drag! target 20 0 :steps 2))))
      (finally (close! stage)))))
