(ns laser-show.views.components.step-grid-test
  "The step grid window's pure parts: its beat and bar lines, and the paint
   a drag makes."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.step-grid :as step-grid-view]))

(deftest beat-lines-test
  (is (= {1 :bar 3 :beat 5 :beat 7 :beat 9 :bar} (step-grid-view/beat-lines {:rate 2 :offset 1} 10)))
  (is (= {} (step-grid-view/beat-lines {:rate 0.5} 10)) "not a whole number of steps a beat")
  (testing "review 04 A1: a saved :rate or :offset that isn't finite or that a long can't hold draws no lines, no throw"
    (is (= {} (step-grid-view/beat-lines {:rate ##Inf} 10)))
    (is (= {} (step-grid-view/beat-lines {:rate 1e19} 10)))
    (is (= {} (step-grid-view/beat-lines {:rate ##NaN} 10)))
    (is (= {} (step-grid-view/beat-lines {:rate 1.0 :offset 1e19} 10)))
    (is (= {} (step-grid-view/beat-lines {:rate 1.0 :offset ##Inf} 10)))
    (is (= {} (step-grid-view/beat-lines {:rate 1.0 :offset ##NaN} 10))))
  (testing "a whole rate or offset a long holds but checked math can't take (merged review D #1): no throw"
    (is (= {} (step-grid-view/beat-lines {:rate 3e18} 10)) "4 × rate past the long range: no lines")
    (is (= {} (step-grid-view/beat-lines {:rate 5e18 :offset 0} 10)))
    (is (= {1 :beat 2 :beat 3 :beat 4 :bar 5 :beat 6 :beat 7 :beat 8 :bar 9 :beat}
           (step-grid-view/beat-lines {:rate 1.0 :offset -9.223372036854775808E18} 10))
        "the offset reduced first: the same lines as its remainder, here 0")
    (is (= (step-grid-view/beat-lines {:rate 2 :offset 1} 10) (step-grid-view/beat-lines {:rate 2 :offset 17} 10))
        "an offset a bar's steps further on draws the same lines")))

(deftest paint-event-only-for-a-new-cell-test
  (let [address {:editor-id 7 :target {:cue (tg/ck 0 0)}}
        capture {:gesture-id 42 :address address :last-cell [1 3]}]
    (is (nil? (step-grid-view/paint-event capture [1 3])) "motion inside the cell last painted sends nothing")
    (is (= (assoc address :event/type :step-grid/paint :history/gesture-id 42 :row 1 :step 4)
           (step-grid-view/paint-event capture [1 4]))
        "a new cell: one paint, with the press's id")
    (is (= (assoc address :event/type :step-grid/paint :history/gesture-id 42 :row 0 :step 3)
           (step-grid-view/paint-event capture [0 3])))))
