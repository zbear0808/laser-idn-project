(ns laser-show.idn.output-config-test
  "Tests for IDN output configuration."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.idn.output-config :as output-config]))

(deftest test-normalized-to-output-xy-16bit
  (testing "Normalized XY to 16-bit output"
    (is (= 0 (output-config/xy->16 0.0)))
    (is (= 32767 (output-config/xy->16 1.0)))
    (is (= -32767 (output-config/xy->16 -1.0)))
    (is (< (Math/abs (- 16383 (output-config/xy->16 0.5))) 2))))

(deftest test-normalized-to-output-xy-8bit
  (testing "Normalized XY to 8-bit output is signed (IDN-Stream Section 3.4.7)"
    (is (= 0 (output-config/xy->8 0.0)))
    (is (= 127 (output-config/xy->8 1.0)))
    (is (= -127 (output-config/xy->8 -1.0)))
    (is (= 64 (output-config/xy->8 0.5)))
    (is (= -64 (output-config/xy->8 -0.5)))))

(deftest test-xy-clamping
  (testing "XY values outside range are clamped"
    (is (= 32767 (output-config/xy->16 2.0)))
    (is (= -32767 (output-config/xy->16 -2.0)))
    (is (= 127 (output-config/xy->8 2.0)))
    (is (= -127 (output-config/xy->8 -2.0)))))

(deftest test-normalized-to-output-color-16bit
  (testing "Normalized color to 16-bit output"
    (is (= 0 (output-config/color->16 0.0)))
    (is (= 65535 (output-config/color->16 1.0)))
    (is (< (Math/abs (- 32767 (output-config/color->16 0.5))) 2))))

(deftest test-normalized-to-output-color-8bit
  (testing "Normalized color to 8-bit output"
    (is (= 0 (output-config/color->8 0.0)))
    (is (= 255 (output-config/color->8 1.0)))
    (is (< (Math/abs (- 127 (output-config/color->8 0.5))) 2))))

(deftest test-color-clamping
  (testing "Color values outside range are clamped"
    (is (= 65535 (output-config/color->16 2.0)))
    (is (= 0 (output-config/color->16 -0.5)))
    (is (= 255 (output-config/color->8 2.0)))
    (is (= 0 (output-config/color->8 -0.5)))))

(deftest nan-gives-zero-test
  (testing "NaN gives 0, at both bit depths"
    (is (= 0 (output-config/xy->16 ##NaN)))
    (is (= 0 (output-config/xy->8 ##NaN)))
    (is (= 0 (output-config/color->16 ##NaN)))
    (is (= 0 (output-config/color->8 ##NaN)))))
