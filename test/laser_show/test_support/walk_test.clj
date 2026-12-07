(ns laser-show.test-support.walk-test
  "The walks' shrinker and seeds (laser-show.test-support.walk)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.walk :as walk]))

(defn- needs-3-then-7
  "A replay that fails at the step where a 7 comes after a 3."
  [steps]
  (some (fn [i] (when (and (= 7 (nth steps i)) (some #{3} (take i steps))) {:step i :problem "3 then 7"}))
        (range (count steps))))

(deftest shrink-finds-the-steps-a-failure-needs-test
  (let [steps (vec (concat (range 10 40) [3] (range 40 80) [5 7] (range 80 120)))
        {:keys [steps failure]} (walk/shrink steps needs-3-then-7)]
    (is (= [3 7] steps))
    (is (= {:step 1 :problem "3 then 7"} failure)))
  (testing "only a failure same? accepts counts"
    (let [replay (fn [steps] (or (needs-3-then-7 steps)
                                 (when (some #{5} steps) {:problem "a 5"})))]
      (is (= [5] (:steps (walk/shrink [5 3 7] replay))) "any failure: the shortest")
      (is (= [3 7] (:steps (walk/shrink [5 3 7] replay {:same? #(= (:problem %1) (:problem %2))}))))))
  (testing "steps that don't fail when replayed come back as they are"
    (is (= {:steps [1 2] :failure nil :replayed 2} (walk/shrink [1 2] needs-3-then-7))))
  (testing "the budget stops it with the shortest so far"
    (let [steps (vec (concat [3] (range 10 1000) [7]))
          {:keys [steps failure replayed]} (walk/shrink steps needs-3-then-7 {:budget 3000})]
      (is (some? failure))
      (is (< (count steps) 992) "cut some")
      (is (<= replayed 4000)))))

(deftest counting-uuids-repeat-test
  (let [a (walk/counting-uuids) b (walk/counting-uuids)
        xs (repeatedly 3 a)]
    (is (= xs (repeatedly 3 b)) "the same ids every run")
    (is (apply distinct? xs))
    (is (every? #(and (= 4 (.version ^java.util.UUID %)) (= 2 (.variant ^java.util.UUID %))) xs)
        "random-uuid's version and variant")))
