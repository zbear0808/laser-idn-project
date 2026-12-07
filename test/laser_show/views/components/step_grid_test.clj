(ns laser-show.views.components.step-grid-test
  "The step grid window's pure parts: its beat and bar lines."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.step-grid :as step-grid]))

(deftest beat-lines-test
  (is (= {1 :bar 3 :beat 5 :beat 7 :beat 9 :bar} (step-grid/beat-lines {:rate 2 :offset 1} 10)))
  (is (= {} (step-grid/beat-lines {:rate 0.5} 10)) "not a whole number of steps a beat")
  (testing "review 04 A1: a saved :rate or :offset that isn't finite or that a long can't hold draws no lines, no throw"
    (is (= {} (step-grid/beat-lines {:rate ##Inf} 10)))
    (is (= {} (step-grid/beat-lines {:rate 1e19} 10)))
    (is (= {} (step-grid/beat-lines {:rate ##NaN} 10)))
    (is (= {} (step-grid/beat-lines {:rate 1.0 :offset 1e19} 10)))
    (is (= {} (step-grid/beat-lines {:rate 1.0 :offset ##Inf} 10)))
    (is (= {} (step-grid/beat-lines {:rate 1.0 :offset ##NaN} 10)))))
