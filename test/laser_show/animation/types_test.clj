(ns laser-show.animation.types-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.types :as t]))

(deftest nan-colour-is-not-lit-test
  (is (t/blanked? [0.0 0.0 ##NaN ##NaN ##NaN]))
  (is (t/blanked? [0.0 0.0 ##NaN 0.0 0.0]))
  (is (not (t/blanked? [0.0 0.0 ##NaN 1.0 0.0])) "another channel is lit")
  (is (t/blanked? [0.0 0.0 0.0 0.0 0.0]))
  (is (t/blanked? [0.0 0.0 1e-7 0.0 0.0]))
  (is (not (t/blanked? [0.0 0.0 0.0 0.0 1e-6]))))

(deftest channel-reads-a-number-or-nan-test
  (is (= 0.5 (t/channel [0.5 0 1 1 1] t/X)))
  (is (= 1.0 (t/channel [0 0 1 1 1] t/R)) "a long, as a double")
  (doseq [[p i] [[[0 0 "1" 1 1] t/R] [[0 0 nil 1 1] t/R] [[0 0 1 1] t/B] [nil t/X] [[] t/Y]]]
    (is (Double/isNaN (t/channel p i)) (str (pr-str p) " at " i))))

(deftest drawn-when-finite-and-lit-test
  (is (t/drawn? [0.0 0.0 1.0 0.0 0.0]))
  (is (t/drawn? [5.0 -5.0 0.0 0.0 1e-6]) "off the canvas is still drawn: the canvas clips it")
  (is (t/drawn? [0.0 0.0 2.0 -1.0 0.0]) "a channel past 0..1 is clamped when drawn, not dropped")
  (doseq [p [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1e-7 0.0 0.0] [##NaN 0.0 1.0 1.0 1.0] [0.0 ##Inf 1.0 1.0 1.0]
             [0.0 0.0 ##NaN 1.0 1.0] [0.0 0.0 1.0 1.0 ##-Inf] [0.0 0.0 "1" 1.0 1.0] [0.0 0.0 1.0 1.0] [] nil]]
    (is (not (t/drawn? p)) (pr-str p))))
