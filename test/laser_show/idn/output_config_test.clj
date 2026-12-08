(ns laser-show.idn.output-config-test
  "Tests for IDN output configuration."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.animation.types :as t]
            [laser-show.idn.output-config :as output-config]))

(deftest test-normalized-to-output-xy-16bit
  (testing "Normalized XY to 16-bit output"
    (is (= 0 (output-config/normalized->output-xy 0.0 16)))
    (is (= 32767 (output-config/normalized->output-xy 1.0 16)))
    (is (= -32767 (output-config/normalized->output-xy -1.0 16)))
    (is (< (Math/abs (- 16383 (output-config/normalized->output-xy 0.5 16))) 2))))

(deftest test-normalized-to-output-xy-8bit
  (testing "Normalized XY to 8-bit output is signed (IDN-Stream Section 3.4.7)"
    (is (= 0 (output-config/normalized->output-xy 0.0 8)))
    (is (= 127 (output-config/normalized->output-xy 1.0 8)))
    (is (= -127 (output-config/normalized->output-xy -1.0 8)))
    (is (= 64 (output-config/normalized->output-xy 0.5 8)))
    (is (= -64 (output-config/normalized->output-xy -0.5 8)))))

(deftest test-xy-clamping
  (testing "XY values outside range are clamped"
    (is (= 32767 (output-config/normalized->output-xy 2.0 16)))
    (is (= -32767 (output-config/normalized->output-xy -2.0 16)))
    (is (= 127 (output-config/normalized->output-xy 2.0 8)))
    (is (= -127 (output-config/normalized->output-xy -2.0 8)))))

(deftest test-normalized-to-output-color-16bit
  (testing "Normalized color to 16-bit output"
    (is (= 0 (output-config/normalized->output-color 0.0 16)))
    (is (= 65535 (output-config/normalized->output-color 1.0 16)))
    (is (< (Math/abs (- 32767 (output-config/normalized->output-color 0.5 16))) 2))))

(deftest test-normalized-to-output-color-8bit
  (testing "Normalized color to 8-bit output"
    (is (= 0 (output-config/normalized->output-color 0.0 8)))
    (is (= 255 (output-config/normalized->output-color 1.0 8)))
    (is (< (Math/abs (- 127 (output-config/normalized->output-color 0.5 8))) 2))))

(deftest test-color-clamping
  (testing "Color values outside range are clamped"
    (is (= 65535 (output-config/normalized->output-color 2.0 16)))
    (is (= 0 (output-config/normalized->output-color -0.5 16)))
    (is (= 255 (output-config/normalized->output-color 2.0 8)))
    (is (= 0 (output-config/normalized->output-color -0.5 8)))))

(deftest test-point-to-output-values
  (testing "Full point conversion with default config (16-bit color and XY)"
    (let [point (t/make-point 0.5 -0.5 1.0 0.5 0.0)
          output (output-config/point->output-values point output-config/default-config)]
      (is (> (:x output) 16000))
      (is (< (:y output) -16000))
      (is (= 65535 (:r output)))
      (is (< (Math/abs (- 32767 (:g output))) 2))
      (is (= 0 (:b output)))))
  
  (testing "Full point conversion with standard config (8-bit color, 16-bit XY)"
    (let [point (t/make-point 0.5 -0.5 1.0 0.5 0.0)
          output (output-config/point->output-values point output-config/standard-config)]
      (is (> (:x output) 16000))
      (is (< (:y output) -16000))
      (is (= 255 (:r output)))
      (is (< (Math/abs (- 127 (:g output))) 2))
      (is (= 0 (:b output))))))