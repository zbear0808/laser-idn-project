(ns laser-show.animation.param-curves-test
  "What a parameter automation curve's points are worth at a beat, and the
   values of a declared range they stand for."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.animation.param-curves :as curves]))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(deftest value-at-table-test
  (doseq [[beat v] [[-1.0 0.55] [0.0 0.55] [2.0 0.625] [4.0 0.7] [7.0 0.5875] [8.0 0.55] [20.0 0.55]]]
    (is (close? v (curves/value-at env-pts beat)) (str "beat " beat)))
  (testing "one point holds everywhere"
    (is (every? #(close? 0.7 (curves/value-at [[2.0 0.7]] %)) [0.0 2.0 9.0])))
  (testing "a jump: before it the first value, from it the second"
    (let [jump [[2.0 0.3] [2.0 0.9]]]
      (is (close? 0.3 (curves/value-at jump 1.9)))
      (is (close? 0.9 (curves/value-at jump 2.0)))
      (is (close? 0.9 (curves/value-at jump 3.0)))))
  (testing "scaled onto the declared range"
    (let [x-scale {:key :x-scale :type :float :min -5.0 :max 5.0}
          kpps {:key :kpps :type :int :min 1 :max 100}]
      (is (close? 2.0 (curves/scaled 0.7 x-scale)))
      (is (close? 1.0 (curves/scaled 0.6 x-scale)))
      (is (close? 0.0 (curves/scaled 0.5 x-scale)))
      (is (= 48 (curves/scaled 0.47 kpps)))
      (is (instance? Long (curves/scaled 0.47 kpps)) "an :int parameter gets a long")
      (is (close? 180.0 (curves/scaled 0.5 {:type :float :min 0.0 :max 360.0}))))))

(deftest stepped-and-curved-value-at-test
  (testing ":step holds the left value until the next point"
    (let [pts [[0.0 0.2 :step] [4.0 0.8 :step]]]
      (is (close? 0.2 (curves/value-at pts 0.0)))
      (is (close? 0.2 (curves/value-at pts 3.99)))
      (is (close? 0.8 (curves/value-at pts 4.0)))))
  (testing "numeric curve tension bends midpoint above or below linear"
    (let [linear (curves/value-at [[0.0 0.0] [4.0 1.0]] 2.0)
          bow-up (curves/value-at [[0.0 0.0 0.8] [4.0 1.0]] 2.0)
          bow-dn (curves/value-at [[0.0 0.0 -0.8] [4.0 1.0]] 2.0)]
      (is (close? 0.5 linear))
      (is (> bow-up 0.5))
      (is (< bow-dn 0.5))))
  (testing "boolean and choice scaling"
    (is (false? (curves/scaled 0.2 {:type :boolean})))
    (is (true? (curves/scaled 0.8 {:type :boolean})))
    (is (= 1.0 (curves/unscaled true {:type :boolean})))
    (let [cs {:type :choice :options [{:value :a :label "A"} {:value :b :label "B"}]}]
      (is (= :a (curves/scaled 0.2 cs)))
      (is (= :b (curves/scaled 0.8 cs))))))
