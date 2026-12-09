(ns laser-show.views.components.now-playing-test
  "The now-playing bar's three times, as the show clock's tick draws them."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.now-playing :as now-playing]))

(def ^:private np {:length 64.0 :bpm 120.0 :approx? false :tc-start 0.0 :fps 25.0 :loop? false})

(deftest clock-texts-test
  (testing "at 120 BPM, two beats a second"
    (is (= ["00:00" "-00:32" "00:00:00:00"] (now-playing/clock-texts 0.0 np)))
    (is (= ["00:01" "-00:31" "00:00:01:00"] (now-playing/clock-texts 2.0 np)))
    (is (= ["00:02" "-00:30" "00:00:02:00"] (now-playing/clock-texts 4.0 np)))
    (is (= ["00:32" "-00:00" "00:00:32:00"] (now-playing/clock-texts 64.0 np)) "at the end")
    (is (= "-00:00" (second (now-playing/clock-texts 80.0 np))) "never less than nothing left"))
  (testing "a show that loops has no end"
    (is (= ["00:01" "loop" "00:00:01:00"] (now-playing/clock-texts 2.0 (assoc np :loop? true)))))
  (testing "the timecode counts from the show's start, ≈ while the tempo isn't locked"
    (is (= "00:00:11:00" (peek (now-playing/clock-texts 2.0 (assoc np :tc-start 10.0)))))
    (is (= "00:00:01:00" (peek (now-playing/clock-texts 2.0 (assoc np :tc-start nil))))
        "a start that is no number (tc/tc-start's nil): from 0")
    (is (= "≈00:00:01:00" (peek (now-playing/clock-texts 2.0 (assoc np :approx? true)))))
    (is (= "00:00:00:12" (peek (now-playing/clock-texts 1.0 np))) "half a second at 25 fps"))
  (testing "at 60 BPM, a beat a second"
    (is (= ["00:04" "-01:00" "00:00:04:00"] (now-playing/clock-texts 4.0 (assoc np :bpm 60.0))))))
