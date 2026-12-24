(ns ^:os-specific laser-show.ui-test.controls-look-test
  "Controls keep one height and their whole text: a field beside a dropdown, and the
   toolbar's buttons in the narrowest window the grid is laid out for."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.layout Region]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- look-height
  [selector]
  (ui/on-fx-thread #(.getHeight ^Region (ui/first-node selector))))

(deftest fields-dropdowns-and-buttons-are-one-height-test
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :shows})
  (ui/assert-visible! "#shows-search")
  (let [heights (map look-height ["#shows-search" "#shows-scope" "#shows-new"])]
    (is (<= (- (apply max heights) (apply min heights)) 3.0) (pr-str heights))))

(deftest the-toolbar-shows-its-words-in-a-narrow-window-test
  (doseq [width [1000 1024]]
    (ui/set-size! (ui/main-window) width 700)
    (testing width
      (doseq [[selector text] {"#estop-btn" "E-STOP" "#blackout-btn" "BLACKOUT" "#tap-tempo-btn" "TAP" "#stream-btn" "Stream"}]
        (is (ui/wait-for! #(= text (last (ui/on-fx-thread (fn [] (mapv (fn [^javafx.scene.text.Text t] (.getText t))
                                                                       (filter (partial instance? javafx.scene.text.Text)
                                                                               (.getChildrenUnmodifiable ^javafx.scene.Parent (ui/first-node selector)))))))))
            selector)
        (is (<= (nth (ui/scene-bounds (ui/first-node selector)) 2) width) selector)))))
