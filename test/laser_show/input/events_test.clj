(ns laser-show.input.events-test
  "Unit tests for the input events system."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.input.events :as input-events]))

(deftest control-change-test
  (testing "Clamps values to 0.0-1.0 range"
    (is (= 0.0 (:value (input-events/control-change :midi 0 1 -0.5))))
    (is (= 1.0 (:value (input-events/control-change :midi 0 1 1.5))))))

(deftest note-on-test
  (testing "Clamps velocity to 0.0-1.0 range"
    (is (= 0.0 (:velocity (input-events/note-on :midi 0 60 -0.1))))
    (is (= 1.0 (:velocity (input-events/note-on :midi 0 60 2.0))))))
