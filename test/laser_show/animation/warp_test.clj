(ns laser-show.animation.warp-test
  "The projection maths: Lens's fitted radial map, and subdivide adding
   points along long lit lines."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.warp :as warp]))

(defn- pg-near?
  [tolerance expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [e a] (< (Math/abs (- (double e) (double a))) tolerance)) expected actual))))

(deftest lens-fits-the-field-test
  (doseq [[k cases] [[0.15 [[[1 0] [0.8846 0]] [[1 1] [1 1]] [[0.5 0] [0.399 0]] [[0.5 0.5] [0.4135 0.4135]] [[0 0] [0 0]]]]
                     [-0.15 [[[1 0] [1 0]] [[1 1] [0.8235 0.8235]] [[0.5 0] [0.5662 0]] [[0.5 0.5] [0.5441 0.5441]] [[0 0] [0 0]]]]
                     [0.1 [[[1 0] [0.9167 0]] [[1 1] [1 1]] [[0.5 0] [0.4271 0]] [[0.5 0.5] [0.4375 0.4375]] [[0 0] [0 0]]]]]
          [[x y] expected] cases]
    (testing (str "k " k " at " [x y])
      (is (pg-near? 1e-4 expected (warp/lens-xy k x y))))))

(deftest lens-stays-in-the-field-and-in-order-test
  (doseq [k [0.15 -0.15]]
    (testing (str "k " k ": along the axis and the diagonal, no point past 1 and no fold")
      (let [axis (map #(first (warp/lens-xy k (/ % 100.0) 0.0)) (range 101))
            diagonal (map #(first (warp/lens-xy k (/ % 100.0) (/ % 100.0))) (range 101))]
        (is (every? #(<= % (+ 1.0 1e-12)) (concat axis diagonal)))
        (is (apply < axis))
        (is (apply < diagonal))))))

(deftest subdivide-fills-long-lit-lines-only-test
  (testing "§ 7.1: a lit point 0.25 from the one before gets two points between, in its colour"
    (let [out (into [] (warp/subdivide 0.1) [[0.0 0.0 0.0 0.0 0.0] [0.25 0.0 1.0 1.0 1.0]])]
      (is (= 4 (count out)))
      (is (every? true? (map (partial pg-near? 1e-4)
                             [[0 0 0 0 0] [0.0833 0 1 1 1] [0.1667 0 1 1 1] [0.25 0 1 1 1]]
                             out)))))
  (testing "a blanked point gets nothing before it"
    (is (= [[0.0 0.0 1.0 1.0 1.0] [0.9 0.0 0.0 0.0 0.0]]
           (into [] (warp/subdivide 0.1) [[0.0 0.0 1.0 1.0 1.0] [0.9 0.0 0.0 0.0 0.0]]))))
  (testing "a lit point within step of the one before, and the first point, get nothing"
    (is (= [[0.5 0.5 1.0 0.0 0.0] [0.55 0.5 1.0 0.0 0.0]]
           (into [] (warp/subdivide 0.1) [[0.5 0.5 1.0 0.0 0.0] [0.55 0.5 1.0 0.0 0.0]]))))
  (testing "a point that isn't finite gets nothing, and the one after it nothing from it"
    (is (= [[0.0 0.0 1.0 1.0 1.0] [##Inf 0.0 1.0 1.0 1.0] [0.9 0.0 1.0 1.0 1.0]]
           (into [] (warp/subdivide 0.1) [[0.0 0.0 1.0 1.0 1.0] [##Inf 0.0 1.0 1.0 1.0] [0.9 0.0 1.0 1.0 1.0]]))))
  (testing "the field's diagonal at 0.1: evenly spaced, every gap at most 0.1"
    (let [out (into [] (warp/subdivide 0.1) [[-1.0 -1.0 0.0 0.0 0.0] [1.0 1.0 0.0 1.0 0.0]])
          gaps (map (fn [[ax ay] [bx by]] (Math/hypot (- bx ax) (- by ay))) out (rest out))]
      (is (= 30 (count out)))
      (is (every? #(<= % 0.1) gaps))
      (is (= [1.0 1.0 0.0 1.0 0.0] (peek out))))))

(deftest subdivide-holds-one-point-test
  (let [rf ((warp/subdivide 0.1) conj)
        in [[0.0 0.0 1.0 1.0 1.0] [0.3 0.0 1.0 1.0 1.0] [0.3 0.05 0.0 0.0 0.0] [0.3 0.5 1.0 0.0 0.0]]
        steps (reductions rf [] in)]
    (testing "each point is passed on as it comes, after the points added before it"
      (is (= in (map peek (rest steps)))))
    (is (= [1 4 5 10] (map count (rest steps))))
    (is (= (last steps) (rf (last steps))) "nothing held back for the end")))
