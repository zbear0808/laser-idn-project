(ns laser-show.animation.test-pattern-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.test-pattern :as test-pattern]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]))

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

(deftest warp-grid-layer-matches-mesh-test
  (doseq [cols (range warp/mesh-min-size (inc warp/mesh-max-size))
          rows (range warp/mesh-min-size (inc warp/mesh-max-size))]
    (let [layer (test-pattern/warp-grid-layer 0.25 [cols rows])
          pts (frame/->vectors layer)
          segments (partition 34 pts)
          {:keys [points]} (warp/identity-mesh cols rows)
          expected-xs (sort (distinct (map first points)))
          expected-ys (sort (distinct (map second points)))
          vert (take cols segments)
          horiz (drop cols segments)]
      (is (frame/frame? layer))
      (is (= (* (+ cols rows) 34) (count pts)))
      (is (= expected-xs (map #(first (first %)) vert)))
      (is (every? (fn [seg]
                    (let [x (first (first seg))]
                      (and (every? #(= x (first %)) seg)
                           (= -1.0 (second (first seg)))
                           (= 1.0 (second (last seg)))
                           (t/blanked? (first seg))
                           (every? #(= [0.25 0.25 0.25] (subvec % 2 5)) (rest seg)))))
                  vert))
      (is (= expected-ys (map #(second (first %)) horiz)))
      (is (every? (fn [seg]
                    (let [y (second (first seg))]
                      (and (every? #(= y (second %)) seg)
                           (= -1.0 (first (first seg)))
                           (= 1.0 (first (last seg)))
                           (t/blanked? (first seg))
                           (every? #(= [0.25 0.25 0.25] (subvec % 2 5)) (rest seg)))))
                  horiz))))
  (doseq [[label bad] (concat (map #(vector (pr-str %) %)
                                   [nil [] [3] [1 3] [10 3] [3 1] [3 10] [3 3 1] [3.5 3] [3N 3]
                                    ["3" 3] {:a 1 :b 2} :bad])
                              [["infinite lazy seq" (repeat 3)]])]
    (is (thrown? clojure.lang.ExceptionInfo (test-pattern/warp-grid-layer 0.25 bad)) label)))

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
