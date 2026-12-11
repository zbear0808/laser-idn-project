(ns laser-show.views.components.clock-view-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.clock-view :as clock-view]))

(deftest beat-in-bar-test
  (testing "the snapshot's beat, which the show clock works out from the tick's global beats"
    (is (= 0 (clock-view/beat-in-bar {:tick 1 :beat-index 0})))
    (is (= 1 (clock-view/beat-in-bar {:tick 9 :beat-index 1})))
    (is (= 3 (clock-view/beat-in-bar {:tick 12 :beat-index 3}))))
  (testing "a stale snapshot keeps the beat the clock stopped on, as app state did"
    (is (= 2 (clock-view/beat-in-bar {:tick 40 :at-ns 0 :beat-index 2}))))
  (testing "before the first tick, the downbeat"
    (is (= 0 (clock-view/beat-in-bar nil)))))
