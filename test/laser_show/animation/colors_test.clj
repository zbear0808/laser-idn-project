(ns laser-show.animation.colors-test
  "Tests for color utilities and conversions.
   
   Tests cover:
   - Normalized color conversions (0.0-1.0 <-> 8-bit <-> 16-bit)
   - HSV color space conversions
   - Rainbow generation
   - Round-trip precision"
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.animation.colors :as colors]))

(defn- rgb->hsv [r g b]
  (let [r (double r) g (double g) b (double b)]
    [(colors/hsv-hue r g b) (colors/hsv-saturation r g b) (colors/hsv-value r g b)]))

(defn- rgb->oklab [r g b]
  (colors/let-oklab [[L a b'] [r g b]] [L a b']))

(defn- oklab->oklch [L a b]
  (colors/let-oklch [[C h] [a b]] [L C h]))

(deftest test-hsv-to-normalized
  (testing "HSV to normalized RGB conversion"
    (let [[r g b] (colors/hsv->normalized 0 1.0 1.0)]
      (is (> r 0.99) "Red channel should be ~1.0")
      (is (< g 0.01) "Green channel should be ~0.0")
      (is (< b 0.01) "Blue channel should be ~0.0"))
    (let [[r g b] (colors/hsv->normalized 120 1.0 1.0)]
      (is (< r 0.01) "Red channel should be ~0.0")
      (is (> g 0.99) "Green channel should be ~1.0")
      (is (< b 0.01) "Blue channel should be ~0.0"))
    (let [[r g b] (colors/hsv->normalized 240 1.0 1.0)]
      (is (< r 0.01) "Red channel should be ~0.0")
      (is (< g 0.01) "Green channel should be ~0.0")
      (is (> b 0.99) "Blue channel should be ~1.0"))
    (let [[r g b] (colors/hsv->normalized 0 0.0 1.0)]
      (is (> r 0.99) "Red channel should be ~1.0")
      (is (> g 0.99) "Green channel should be ~1.0")
      (is (> b 0.99) "Blue channel should be ~1.0"))
    (let [[r g b] (colors/hsv->normalized 0 1.0 0.0)]
      (is (< r 0.01) "Red channel should be ~0.0")
      (is (< g 0.01) "Green channel should be ~0.0")
      (is (< b 0.01) "Blue channel should be ~0.0"))))

(deftest test-normalized-to-hsv
  (testing "Normalized RGB to HSV conversion"
    (let [[h s v] (rgb->hsv 1.0 0.0 0.0)]
      (is (or (< h 1) (> h 359)) "Hue should be ~0")
      (is (> s 0.99) "Saturation should be ~1.0")
      (is (> v 0.99) "Value should be ~1.0"))
    (let [[h s v] (rgb->hsv 0.0 1.0 0.0)]
      (is (and (> h 119) (< h 121)) "Hue should be ~120")
      (is (> s 0.99) "Saturation should be ~1.0")
      (is (> v 0.99) "Value should be ~1.0"))
    (let [[h s v] (rgb->hsv 0.0 0.0 1.0)]
      (is (and (> h 239) (< h 241)) "Hue should be ~240")
      (is (> s 0.99) "Saturation should be ~1.0")
      (is (> v 0.99) "Value should be ~1.0"))))

(deftest test-hsv-roundtrip
  (testing "HSV to RGB and back preserves values"
    (doseq [h [0 60 120 180 240 300]
            s [0.0 0.5 1.0]
            v [0.0 0.5 1.0]]
      (let [[r g b] (colors/hsv->normalized h s v)
            [h2 s2 v2] (rgb->hsv r g b)]
        (when (and (> v 0.01) (> s 0.01))
          (is (< (Math/abs (- (mod h 360) (mod h2 360))) 1.0)
              (str "Hue should roundtrip: " h " vs " h2)))
        (when (> v 0.01)
          (is (< (Math/abs (- s s2)) 0.01)
              (str "Saturation should roundtrip: " s " vs " s2)))
        (is (< (Math/abs (- v v2)) 0.01)
            (str "Value should roundtrip: " v " vs " v2))))))

(deftest test-oklab-roundtrip
  (testing "RGB to Oklab and back preserves values"
    (doseq [r [0.0 0.5 1.0]
            g [0.0 0.5 1.0]
            b [0.0 0.5 1.0]]
      (let [[L a b_] (rgb->oklab r g b)
            [r2 g2 b2] (colors/oklab->rgb L a b_)]
        (is (< (Math/abs (- (double r) (double r2))) 0.001) (str "Red roundtrip: " r " vs " r2))
        (is (< (Math/abs (- (double g) (double g2))) 0.001) (str "Green roundtrip: " g " vs " g2))
        (is (< (Math/abs (- (double b) (double b2))) 0.001) (str "Blue roundtrip: " b " vs " b2))))))

(deftest test-oklab-oklch-roundtrip
  (testing "Oklab to Oklch and back preserves values"
    (doseq [L [0.0 0.5 1.0]
            a [-0.1 0.0 0.1]
            b [-0.1 0.0 0.1]]
      (let [[L2 C h] (oklab->oklch L a b)
            [L3 a2 b2] (colors/oklch->oklab L2 C h)]
        (is (< (Math/abs (- (double L) (double L3))) 0.001) (str "L roundtrip: " L " vs " L3))
        (is (< (Math/abs (- (double a) (double a2))) 0.001) (str "a roundtrip: " a " vs " a2))
        (is (< (Math/abs (- (double b) (double b2))) 0.001) (str "b roundtrip: " b " vs " b2))))))
