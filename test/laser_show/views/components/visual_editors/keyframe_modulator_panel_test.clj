(ns laser-show.views.components.visual-editors.keyframe-modulator-panel-test
  "The keyframe panel's Value spinner."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.visual-editors.keyframe-modulator-panel :as keyframe-panel]))

(deftest numeric-range-test
  (is (= {:whole? false :min 0.0 :max 2.0 :step 0.1 :value 1.5}
         (#'keyframe-panel/numeric-range {:type :float :min 0.0 :max 2.0} 1.5)))
  (is (= {:whole? true :min -9999 :max 9999 :step 1 :value 3}
         (#'keyframe-panel/numeric-range {:type :int} 3)))
  (is (nil? (#'keyframe-panel/numeric-range {:type :float} ##NaN)) "a stored value that isn't finite: no spinner")
  (testing "review 04 B1: a bound that isn't finite is no bound"
    (is (= {:whole? false :min -9999.0 :max 9999.0 :step 0.1 :value 0.5}
           (#'keyframe-panel/numeric-range {:type :float :min ##NaN :max ##Inf} 0.5)))))
