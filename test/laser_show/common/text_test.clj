(ns laser-show.common.text-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.common.text :as phrases])
  (:import [javafx.event ActionEvent]))

(deftest whole-long-test
  (is (= 3 (phrases/whole-long 3.0)))
  (is (= -4 (phrases/whole-long -4)))
  (is (= Long/MIN_VALUE (phrases/whole-long -9.223372036854775808E18)) "-2^63 is a long")
  (is (nil? (phrases/whole-long 9.223372036854775808E18)) "2^63 isn't (merged review D #4)")
  (is (nil? (phrases/whole-long 2.5)))
  (is (nil? (phrases/whole-long ##NaN)))
  (is (nil? (phrases/whole-long ##Inf)))
  (is (nil? (phrases/whole-long "3"))))

(deftest own-name-test
  (is (= " Beam " (phrases/own-name {:name " Beam "})))
  (is (every? nil? (map #(phrases/own-name {:name %}) [nil "" "  " 7 :beam])))
  (is (nil? (phrases/own-name nil))))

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

(deftest parse-number-text-test
  (is (= 0.42 (phrases/parse-number-text "0.42" 0.0 1.0 false)))
  (is (= 1000.0 (phrases/parse-number-text " 1e3 " nil nil false)) "spaces and exponents, as Double/parseDouble reads them")
  (is (= 1.0 (phrases/parse-number-text "7" 0.0 1.0 false)) "clamped to max")
  (is (= -2.0 (phrases/parse-number-text "-5" -2.0 2.0 false)) "and to min")
  (testing "a whole number for an :int parameter"
    (is (= 3 (phrases/parse-number-text "2.6" 1 8 true)))
    (is (instance? Long (phrases/parse-number-text "2.6" 1 8 true)))
    (is (= 8 (phrases/parse-number-text "12" 1 8 true))))
  (testing "nothing for text that isn't a finite number, or isn't text"
    (doseq [text ["abc" "" "  " "NaN" "Infinity" "-Infinity" "0,42" nil (ActionEvent.)]]
      (is (nil? (phrases/parse-number-text text 0.0 1.0 false)) (pr-str text)))))
