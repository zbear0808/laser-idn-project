(ns laser-show.idn.output-config-test
  "Tests for IDN output configuration."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.idn.output-config :as output-config]))

(deftest nan-gives-zero-test
  (testing "NaN gives 0, at both bit depths"
    (is (= 0 (output-config/xy->16 ##NaN)))
    (is (= 0 (output-config/xy->8 ##NaN)))
    (is (= 0 (output-config/color->16 ##NaN)))
    (is (= 0 (output-config/color->8 ##NaN)))))
