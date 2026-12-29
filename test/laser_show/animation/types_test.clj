(ns laser-show.animation.types-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]))

(deftest nan-colour-is-not-lit-test
  (is (t/blanked? [0.0 0.0 ##NaN ##NaN ##NaN]))
  (is (t/blanked? [0.0 0.0 ##NaN 0.0 0.0]))
  (is (not (t/blanked? [0.0 0.0 ##NaN 1.0 0.0])) "another channel is lit")
  (is (t/blanked? [0.0 0.0 0.0 0.0 0.0]))
  (is (t/blanked? [0.0 0.0 1e-7 0.0 0.0]))
  (is (not (t/blanked? [0.0 0.0 0.0 0.0 1e-6]))))

(deftest blanked-rgb-is-no-channel-at-least-1e-6-test
  (let [lit? (fn [c] (>= (double c) 1e-6))
        edges [0.0 -0.0 1e-6 (Math/nextDown 1e-6) (Math/nextUp 1e-6) 1.0 -1.0 -1e-6
               ##NaN (Double/longBitsToDouble -1) ##Inf ##-Inf
               Double/MIN_VALUE Double/MAX_VALUE (- Double/MAX_VALUE)]
        rnd (java.util.Random. 1)
        any-double #(Double/longBitsToDouble (.nextLong rnd))
        wrong (fn [points]
                (remove (fn [[r g b]]
                          (= (not (or (lit? r) (lit? g) (lit? b))) (t/blanked-rgb? r g b)))
                        points))]
    (is (empty? (wrong (for [r edges g edges b edges] [r g b]))))
    (is (empty? (wrong (repeatedly 20000 (fn [] [(any-double) (any-double) (any-double)])))))
    (is (not (t/blanked-rgb? 0.0 0.0 1.0)) "pure blue is lit")))

(deftest drawn-when-finite-and-lit-test
  (let [drawn? #(frame/drawn-at? (frame/from-vectors [%]) 0)]
    (is (drawn? [0.0 0.0 1.0 0.0 0.0]))
    (is (drawn? [5.0 -5.0 0.0 0.0 1e-6]) "off the canvas is still drawn: the canvas clips it")
    (is (drawn? [0.0 0.0 2.0 -1.0 0.0]) "a channel past 0..1 is clamped when drawn, not dropped")
    (doseq [p [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1e-7 0.0 0.0] [##NaN 0.0 1.0 1.0 1.0] [0.0 ##Inf 1.0 1.0 1.0]
               [0.0 0.0 ##NaN 1.0 1.0] [0.0 0.0 1.0 1.0 ##-Inf]]]
      (is (not (drawn? p)) (pr-str p)))))
