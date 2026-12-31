(ns laser-show.timeline.bars-test
  "A range of beats as the bars an operator says, written and read back."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.bars :as bars]))

(deftest range-text-round-trips-test
  (testing "the text a range is shown as, and what other ways to type it give"
    (doseq [[beats shown & typed] [[[0.0 256.0] "1–64" "1-64"]
                                   [[32.0 48.0] "9–12" "9-12" "9 – 12" " 9—12 " "9.1–12.4" "9.1.1-12.4.4"]
                                   [[32.0 36.0] "9" "9–9"]
                                   [[32.0 33.0] "9.1" "9–9.1"]
                                   [[34.0 46.0] "9.3–12.2"]
                                   [[34.0 36.0] "9.3–9.4" "9.3–9"]
                                   [[33.25 36.0] "9.2.2–9.4.4"]]]
      (is (= shown (apply bars/range-text beats)))
      (doseq [text (cons shown typed)]
        (is (= beats (bars/parse-range text)) (pr-str text)))))
  (testing "no range"
    (doseq [text ["12–9" "0–4" "9.5" "9.0" "9.1.5" "9.1.1.1" "abc" "" "9–" "-9" "9.5–12" "99999999999999999999" nil]]
      (is (nil? (bars/parse-range text)) (pr-str text))))
  (testing "every range on the sixteenths of three bars comes back"
    (doseq [s (range 48) e (range (inc s) 49)
            :let [beats [(/ s 4.0) (/ e 4.0)]]]
      (is (= beats (bars/parse-range (apply bars/range-text beats))))))
  (testing "off the sixteenths: the nearest, never empty; a saved number that is no place in a show still has a text"
    (is (= "9–12" (bars/range-text 32.1 47.95)))
    (is (= "9.1.1" (bars/range-text 32.0 32.05)))
    (is (= ["9.2.2" "9.2.1"] [(bars/range-text 33.2 33.5) (bars/bar-beat-sub 33.2)]) "a readout names the sixteenth it is in")
    (is (every? string? [(bars/range-text -8.0 1e300) (bars/range-text 1e300 1e301)])))
  (testing "in a sentence"
    (is (= ["bars 9–12" "bar 9"] [(bars/range-name 32.0 48.0) (bars/range-name 32.0 36.0)]))))
