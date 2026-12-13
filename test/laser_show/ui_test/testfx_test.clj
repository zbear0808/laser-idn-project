(ns laser-show.ui-test.testfx-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.animation PauseTransition]
           [javafx.event EventHandler]
           [javafx.scene Node Scene]
           [javafx.scene.control Label Tooltip]
           [javafx.scene.input TransferMode]
           [javafx.scene.layout VBox]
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

(deftest assert-no-node-waits-for-a-node-to-go-test
  (let [stage (atom (ui/on-fx-thread #(show-stage! "testfx-test-going")))]
    (try
      (is (some? (ui/query "#testfx-test-going")) "there at first")
      (after-ms! 150 #(.close ^Stage @stage))
      (ui/assert-no-node! "#testfx-test-going")
      (finally (close! stage)))))

(deftest tooltip-text-reads-the-tooltip-test
  (let [stage (atom (ui/on-fx-thread
                     #(doto (Stage.)
                        (.setScene (Scene. (VBox. (into-array Node [(doto (Label. "tipped")
                                                                      (.setId "testfx-test-tipped")
                                                                      (.setTooltip (Tooltip. "says what it does")))
                                                                    (doto (Label. "plain") (.setId "testfx-test-plain"))]))))
                        (.show))))]
    (try
      (is (= "says what it does" (ui/tooltip-text "#testfx-test-tipped")))
      (is (nil? (ui/tooltip-text "#testfx-test-plain")) "a node without one")
      (is (nil? (ui/tooltip-text "#testfx-test-no-such-node")) "no node")
      (finally (close! stage)))))

(deftest start-test-drag-reaches-the-native-start-test
  (ui/assert-visible! "#grid-cell-0-0")
  (let [scene (ui/on-fx-thread #(.getScene ^Node (ui/query "#grid-cell-0-0")))
        start! (fn [how]
                 (let [^Node cell (ui/query "#grid-cell-0-0")
                       n (ui/start-test-drag! cell how)
                       kept? (fixtures/drag-kept? scene)]
                   (ui/fire-drag-done! cell nil)
                   [n kept?]))]
    (testing "a cue's cell starts a drag: the native start runs once, and its drag is kept"
      (is (= [1 true] (start! :ok))))
    (testing "a native start that refuses the content, or throws: it ran, and nothing is kept"
      (is (= [1 false] (start! :refuse)))
      (is (= [1 false] (start! :throw))))
    (testing "an empty cell starts no drag"
      (is (zero? (ui/start-test-drag! (ui/query "#grid-cell-0-1")))))
    (testing "the default is :ok"
      (let [cell (ui/query "#grid-cell-0-0")]
        (is (= 1 (ui/start-test-drag! cell)))
        (is (fixtures/drag-kept? scene))
        (ui/fire-drag-done! cell TransferMode/MOVE)
        (is (not (fixtures/drag-kept? scene)) "and its done ends it")))))

(deftest menu-items-of-a-selector-that-matches-nothing-is-nil-test
  (testing "a selector no node matches, as while a re-render replaces it, gives nil, so a wait-for! goes on waiting"
    (is (nil? (ui/menu-items "#no-such-menu-button")))
    (is (nil? (ui/menu-item "#no-such-menu-button" {:id "no-such-item"})))))
