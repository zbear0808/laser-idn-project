(ns laser-show.animation.test-pattern-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.test-pattern :as test-pattern]
            [laser-show.animation.types :as t]))

(defn- lit [f] (remove t/blanked? (frame/->vectors f)))

(deftest content-layer-is-white-at-brightness-test
  (let [layer (test-pattern/content-layer 0.2)
        points (frame/->vectors layer)]
    (is (frame/frame? layer))
    (is (< 300 (count points) 600) "about 400 points")
    (is (seq (lit layer)))
    (is (every? #(= [0.2 0.2 0.2] (subvec % 2 5)) (lit layer)) "white at the brightness")
    (is (every? (fn [[x y]] (and (<= -0.9 x 0.9) (<= -0.9 y 0.9))) points) "a grid across -0.9..0.9")))

(deftest hold-to-ceiling-lowers-only-what-is-above-test
  (testing "nothing above: the same frame"
    (doseq [f [(test-pattern/content-layer test-pattern/max-brightness)
               (frame/from-vectors [[0.9 -0.9 ##Inf ##NaN 0.5] [2.0 ##Inf -1.0 -0.0 0.0]])
               []
               nil]]
      (is (identical? f (test-pattern/hold-to-ceiling f)))))
  (testing "each finite channel above comes down to it, the input unwritten"
    (let [points [[0.9 0.8 0.999 0.6 0.4] [0.7 1.5 0.0 0.0 0.0] [-1.0 0.6 ##Inf 1e9 ##NaN] [0.0 0.0 0.5 (Math/nextUp 0.5) -3.0]]
          f (frame/from-vectors points)]
      (is (= (frame/from-vectors [[0.9 0.8 0.5 0.5 0.4] [0.7 1.5 0.0 0.0 0.0] [-1.0 0.6 ##Inf 0.5 ##NaN] [0.0 0.0 0.5 0.5 -3.0]])
             (test-pattern/hold-to-ceiling f)))
      (is (= (frame/from-vectors points) f))
      (testing "of a frame that shares a longer array, its own points alone"
        (is (= (frame/from-vectors [[0.9 0.8 0.5 0.5 0.4]]) (test-pattern/hold-to-ceiling (frame/take f 1)))))))
  (testing "anything but a frame throws, so the pattern goes dark"
    (is (thrown? IllegalArgumentException (test-pattern/hold-to-ceiling [[0.0 0.0 1.0 1.0 1.0]])))))

(deftest safety-layer-outlines-stay-visible-test
  (let [s {:limit [-0.8 -0.7 0.8 0.9] :blocked [[-0.2 -0.6 0.2 -0.2] [0.4 0.4 0.6 0.6]]}
        layer (test-pattern/safety-layer s 0.3)
        out (safety/apply-safety s layer)
        lit-near (fn [[x0 y0 x1 y1] margin]
                   (some (fn [[x y]] (and (<= (- x0 margin) x (+ x1 margin)) (<= (- y0 margin) y (+ y1 margin))
                                          (not (and (< (+ x0 margin) x (- x1 margin)) (< (+ y0 margin) y (- y1 margin))))))
                         (lit out)))]
    (is (frame/frame? layer))
    (is (seq (lit out)) "safety leaves the outlines lit")
    (testing "the limit's outline"
      (is (lit-near [-0.8 -0.7 0.8 0.9] 0.001)))
    (testing "each blocked area's outline, just outside it"
      (is (lit-near [-0.2 -0.6 0.2 -0.2] 0.02))
      (is (lit-near [0.4 0.4 0.6 0.6] 0.02)))
    (is (every? #(= [0.3 0.3 0.3] (subvec % 2 5)) (lit out)))))

(deftest identify-flashes-test
  (let [until 10000
        start (- until test-pattern/identify-ms)]
    (is (test-pattern/identify-on? start until) "lit at the start")
    (is (test-pattern/identify-on? (+ start 249) until))
    (is (not (test-pattern/identify-on? (+ start 250) until)) "dark for the next 250 ms")
    (is (test-pattern/identify-on? (+ start 500) until) "and lit again")
    (is (not (test-pattern/identify-on? until until)) "over at its end time")
    (is (not (test-pattern/identify-on? (+ until 1) until)))
    (is (not (test-pattern/identify-on? start nil)) "nothing to show without an end time")))
