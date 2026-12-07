(ns laser-show.views.components.text-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.text :as text]))

(deftest whole-long-test
  (is (= 3 (text/whole-long 3.0)))
  (is (= -4 (text/whole-long -4)))
  (is (= Long/MIN_VALUE (text/whole-long -9.223372036854775808E18)) "-2^63 is a long")
  (is (nil? (text/whole-long 9.223372036854775808E18)) "2^63 isn't (merged review D #4)")
  (is (nil? (text/whole-long 2.5)))
  (is (nil? (text/whole-long ##NaN)))
  (is (nil? (text/whole-long ##Inf)))
  (is (nil? (text/whole-long "3"))))
