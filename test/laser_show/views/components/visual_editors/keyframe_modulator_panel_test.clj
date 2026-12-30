(ns laser-show.views.components.visual-editors.keyframe-modulator-panel-test
  "The keyframe panel's Value spinner, and what its lane can show."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.views.components.visual-editors.keyframe-modulator-panel :as keyframe-panel]))

(deftest a-colours-channels-are-one-lane-test
  (let [shown (fn [id] (mapv (juxt :key :label) (keyframe-panel/lane-params (effects/get-effect id))))]
    (is (= [[:color "Color"]] (shown :set-color)))
    (is (= [:r-mult :g-mult :b-mult] (mapv first (shown :color-filter))) "multipliers, not a colour")))

(deftest numeric-value-factory-test
  (is (= {:fx/type :double-spinner-value-factory :min 0.0 :max 2.0 :amount-to-step-by 0.1 :value 1.5}
         (#'keyframe-panel/numeric-value-factory {:type :float :min 0.0 :max 2.0} 1.5)))
  (is (= {:fx/type :integer-spinner-value-factory :min -9999 :max 9999 :amount-to-step-by 1 :value 3}
         (#'keyframe-panel/numeric-value-factory {:type :int} 3)))
  (is (nil? (#'keyframe-panel/numeric-value-factory {:type :float} ##NaN)) "a stored value that isn't finite: no spinner")
  (testing "review 04 B1: a bound that isn't finite is no bound"
    (is (= {:fx/type :double-spinner-value-factory :min -9999.0 :max 9999.0 :amount-to-step-by 0.1 :value 0.5}
           (#'keyframe-panel/numeric-value-factory {:type :float :min ##NaN :max ##Inf} 0.5)))))
