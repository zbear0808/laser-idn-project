(ns laser-show.common.text-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.common.text :as words]))

(deftest whole-long-test
  (is (= 3 (words/whole-long 3.0)))
  (is (= -4 (words/whole-long -4)))
  (is (= Long/MIN_VALUE (words/whole-long -9.223372036854775808E18)) "-2^63 is a long")
  (is (nil? (words/whole-long 9.223372036854775808E18)) "2^63 isn't (merged review D #4)")
  (is (nil? (words/whole-long 2.5)))
  (is (nil? (words/whole-long ##NaN)))
  (is (nil? (words/whole-long ##Inf)))
  (is (nil? (words/whole-long "3"))))

(deftest count-text-test
  (is (= "1 cue" (words/count-text 1 "cue" "cues")))
  (is (= "0 cues" (words/count-text 0 "cue" "cues")))
  (is (= "4 cues" (words/count-text 4 "cue" "cues"))))

(deftest number-text-test
  (is (= "2" (words/number-text 2.0)))
  (is (= "3" (words/number-text 3)))
  (is (= "2.5" (words/number-text 2.5)))
  (is (= "0.25" (words/number-text 0.25)))
  (is (= "0.33" (words/number-text (/ 1.0 3.0))))
  (is (= "Infinity" (words/number-text ##Inf)) "not Long/MAX_VALUE, as (long ##Inf) gives")
  (is (= "-Infinity" (words/number-text ##-Inf)))
  (is (= "NaN" (words/number-text ##NaN)))
  (is (not= (str Long/MAX_VALUE) (words/number-text 1e19)) "past a long: not a clipped long"))

(deftest owners-text-test
  (is (= "2 cues, 1 effect cell and 1 show" (words/owners-text 2 1 1)))
  (is (= "2 cues" (words/owners-text 2 0 0)))
  (is (= "1 effect cell and 2 shows" (words/owners-text 0 1 2)))
  (is (nil? (words/owners-text 0 0 0)) "nil for none"))
