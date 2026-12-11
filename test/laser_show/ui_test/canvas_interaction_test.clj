(ns laser-show.ui-test.canvas-interaction-test
  "The shared interactive canvas (views/components/visual_editors/
   canvas_interaction.clj): its keys reach :on-key, and it lets the scroll
   wheel go on to its parent, as the timeline's lanes pane takes it."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.event Event EventHandler]
           [javafx.scene Node Scene]
           [javafx.scene.canvas Canvas]
           [javafx.scene.input KeyCode KeyEvent ScrollEvent ScrollEvent$HorizontalTextScrollUnits
            ScrollEvent$VerticalTextScrollUnits]
           [javafx.scene.layout StackPane]
           [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- wheel
  ^ScrollEvent [x y dy]
  (ScrollEvent. ScrollEvent/SCROLL x y x y false false false false false false 0.0 dy 0.0 dy
                ScrollEvent$HorizontalTextScrollUnits/NONE 0.0 ScrollEvent$VerticalTextScrollUnits/NONE 0.0 0 nil))

(defn- with-canvas
  [desc passed-up f]
  (let [component (ui/on-fx-thread #(fx/create-component desc))
        ^Canvas canvas (fx/instance component)
        pane (ui/on-fx-thread #(doto (StackPane. (into-array Node [canvas]))
                                 (.addEventHandler ScrollEvent/SCROLL
                                                   (reify EventHandler (handle [_ _] (swap! passed-up inc))))))
        stage (ui/on-fx-thread #(doto (Stage.) (.setScene (Scene. pane 300 200)) (.show)))]
    (try
      (f canvas)
      (finally
        (ui/on-fx-thread #(do (.close ^Stage stage)
                              (fx/delete-component component)))))))

(def ^:private canvas-desc
  {:fx/type ci/interactive-canvas
   :id "scroll-canvas" :width 200 :height 100 :value 3
   :render! (fn [_canvas _value _drag])})

(deftest keys-reach-the-canvas-and-the-wheel-its-parent-test
  (let [sent (atom [])
        passed-up (atom 0)]
    (with-redefs [events/dispatch! (fn [event] (swap! sent conj event))]
      (with-canvas
        (assoc canvas-desc
               :on-key (fn [code _shift? value _drag]
                         {:dispatch {:event/type :test/key :code code :value value}}))
        passed-up
        (fn [^Canvas canvas]
          (testing "its keys reach :on-key"
            (ui/on-fx-thread #(Event/fireEvent canvas (KeyEvent. KeyEvent/KEY_PRESSED "" "" KeyCode/LEFT false false false false)))
            (is (= [{:event/type :test/key :code KeyCode/LEFT :value 3}] @sent)))
          (testing "a wheel turn over it goes on to its parent"
            (reset! sent [])
            (ui/on-fx-thread #(Event/fireEvent canvas (wheel 150.0 100.0 -40.0)))
            (is (= 1 @passed-up))
            (is (= [] @sent))))))))
