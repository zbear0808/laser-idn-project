(ns laser-show.common.text-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.common.text :as phrases]))

(deftest whole-long-test
  (is (= 3 (phrases/whole-long 3.0)))
  (is (= -4 (phrases/whole-long -4)))
  (is (= Long/MIN_VALUE (phrases/whole-long -9.223372036854775808E18)) "-2^63 is a long")
  (is (nil? (phrases/whole-long 9.223372036854775808E18)) "2^63 isn't (merged review D #4)")
  (is (nil? (phrases/whole-long 2.5)))
  (is (nil? (phrases/whole-long ##NaN)))
  (is (nil? (phrases/whole-long ##Inf)))
  (is (nil? (phrases/whole-long "3"))))

(deftest count-text-test
  (is (= "1 cue" (phrases/count-text 1 "cue" "cues")))
  (is (= "0 cues" (phrases/count-text 0 "cue" "cues")))
  (is (= "4 cues" (phrases/count-text 4 "cue" "cues"))))

(deftest number-text-test
  (is (= "2" (phrases/number-text 2.0)))
  (is (= "3" (phrases/number-text 3)))
  (is (= "2.5" (phrases/number-text 2.5)))
  (is (= "0.25" (phrases/number-text 0.25)))
  (is (= "0.33" (phrases/number-text (/ 1.0 3.0))))
  (is (= "Infinity" (phrases/number-text ##Inf)) "not Long/MAX_VALUE, as (long ##Inf) gives")
  (is (= "-Infinity" (phrases/number-text ##-Inf)))
  (is (= "NaN" (phrases/number-text ##NaN)))
  (is (not= (str Long/MAX_VALUE) (phrases/number-text 1e19)) "past a long: not a clipped long"))

(deftest owners-text-test
  (is (= "2 cues, 1 effect cell and 1 show" (phrases/owners-text 2 1 1)))
  (is (= "2 cues" (phrases/owners-text 2 0 0)))
  (is (= "1 effect cell and 2 shows" (phrases/owners-text 0 1 2)))
  (is (nil? (phrases/owners-text 0 0 0)) "nil for none"))
