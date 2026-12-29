(ns laser-show.views.components.visual-editors.timeline.draw-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.visual-editors.timeline.draw :as draw]))

(deftest clip-bounds-stays-on-the-fast-path-test
  (testing "whole pixels, never left of or above the canvas"
    (is (= [10.0 20.0 30.0 40.0] (draw/clip-bounds 10 20 30 40)))
    (is (= [10.0 20.0 31.0 40.0] (draw/clip-bounds 10.4 19.6 30.3 40.2)))
    (is (= [0.0 0.0 25.0 12.0] (draw/clip-bounds -5.3 -8.0 30.0 20.0))))
  (testing "nil when nothing of it is on the canvas"
    (is (nil? (draw/clip-bounds -40.0 5.0 30.0 10.0)))
    (is (nil? (draw/clip-bounds 5.0 -20.0 30.0 10.0)))
    (is (nil? (draw/clip-bounds 5.0 5.0 0.0 10.0)))
    (is (nil? (draw/clip-bounds 5.0 5.0 -3.0 10.0)))))
