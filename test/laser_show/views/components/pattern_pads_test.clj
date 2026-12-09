(ns laser-show.views.components.pattern-pads-test
  "The pattern pads' tooltips as data."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.pattern-pads :as pattern-pads]))

(deftest tooltip-says-what-the-style-does-then-its-controls-test
  (is (= "Every pattern plays the style it was made with" (pattern-pads/tooltip :as-set [])))
  (is (= "One zone after another" (pattern-pads/tooltip :chase nil)))
  (is (= "Steps the patterns that step on the Zone step key · MIDI Ch 2 Note 40"
         (pattern-pads/tooltip :step [{:source :midi :channel 1 :note 40}]))))
