(ns laser-show.views.components.visual-editors.canvas-interaction-test
  "The editors' shared hit test."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]))

(deftest nearest-within-test
  (is (= :b (ci/nearest-within 5 {:a 4 :b 1 :c 3} [:a :b :c])))
  (is (= :a (ci/nearest-within 5 {:a 2 :b 2} [:a :b])) "the first of equal distances, as sort-by then first")
  (is (nil? (ci/nearest-within 5 {:a 5 :b 9} [:a :b])) "under the threshold, not at it")
  (is (= :b (ci/nearest-within 5 {:b 1} [:a :b])) "an x dist can't place is skipped")
  (is (= :b (ci/nearest-within 5 {:a ##NaN :b 4} [:a :b])))
  (is (nil? (ci/nearest-within 5 {} []))))
