(ns laser-show.views.components.visual-editors.keyframe-timeline-test
  "A keyframe's position as the keyframe timeline and panel show it."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]))

(deftest position-text-reads-any-number-test
  (is (= ["0%" "25%" "100%" "50%"] (mapv #(keyframe-timeline/position-text {:position %}) [0 0.25 1 1/2]))
      "a whole number, as the shipped examples save 0, reads as a double does"))
