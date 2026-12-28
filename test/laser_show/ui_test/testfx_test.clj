(ns laser-show.ui-test.testfx-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.animation PauseTransition]
           [javafx.event EventHandler]
           [javafx.scene Scene]
           [javafx.scene.control Label]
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
