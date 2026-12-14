(ns laser-show.output.fields-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.output.fields :as fields]))

(deftest whole-in-range-test
  (doseq [[x expected] [[1 1] [7255 7255] [65535 65535]
                        [0 nil] [65536 nil] [-1 nil] [72.5 nil] ["7255" nil] [nil nil] [##NaN nil]]]
    (is (= expected (fields/whole-in-range fields/port x)) (pr-str x)))
  (is (= -5 (fields/whole-in-range {:max 3} -5)) "no :min: no bottom")
  (is (= 9000 (fields/whole-in-range {} 9000)) "neither: any integer")
  (is (= 4 (fields/whole-in-range {:min "1" :max :big} 4)) "a bound that isn't a number: no bound"))
