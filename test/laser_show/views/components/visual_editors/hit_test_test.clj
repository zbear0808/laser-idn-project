(ns laser-show.views.components.visual-editors.hit-test-test
  "Each editor's hit test finds the nearest point or handle under its
   threshold, and none from further away."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.visual-editors.curve-canvas :as curve-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]))

(deftest curve-hit-test
  (let [hit #(#'curve-canvas/find-closest-point %1 %2 %3 280 280 25 12)]
    (is (= 1 (hit 141.0 141.0 [[0.0 0.0] [0.5 0.5] [1.0 1.0]])))
    (is (nil? (hit 141.0 141.0 [[0.0 0.0] [1.0 1.0]])))
    (is (nil? (hit 141.0 141.0 [])))))

(deftest spatial-hit-test
  (let [bounds {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}
        hit #(#'spatial-canvas/find-closest-point %1 %2 %3 200 200 bounds 10)]
    (is (= :b (hit 151.0 101.0 [{:id :a :x 0.0 :y 0.0} {:id :b :x 0.5 :y 0.0}])))
    (is (nil? (hit 180.0 20.0 [{:id :a :x 0.0 :y 0.0}])))))

(deftest scale-hit-test
  (testing "handles with no position are skipped"
    (is (= :r (#'scale-canvas/find-closest-handle 101.0 100.0 {:r {:x 100.0 :y 100.0}} 15)))
    (is (nil? (#'scale-canvas/find-closest-handle 200.0 100.0 {:r {:x 100.0 :y 100.0}} 15)))))
