(ns laser-show.animation.point-budget-test
  "point-budget/fill's table, and a seeded
   property that a fill only repeats the frame whole.
   POINT_BUDGET_FUZZ_SEED=<seed> for one seed, POINT_BUDGET_FUZZ_SEEDS=<n> for 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.points :as points]
            [laser-show.animation.point-budget :as point-budget]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(defn- frame-of [n]
  (mapv (fn [i] [(/ (double i) 10000.0) 0.0 1.0 0.0 0.0]) (range n)))

(deftest fill-table-test
  (doseq [[n budget cap expected why] [[200 600 4096 600 "3 copies"]
                                       [250 600 4096 750 "3 copies, whole frames only"]
                                       [0 600 4096 0 "dark stays dark"]
                                       [3000 600 4096 3000 "never shortened"]
                                       [3000 4000 4096 3000 "a second copy would pass the cap"]
                                       [200 600 nil 600 "no cap"]
                                       [200 nil 4096 200 "no budget"]]]
    (testing why
      (let [frame (frame-of n)
            out (point-budget/fill (frame/from-vectors frame) budget cap)]
        (is (= expected (count out)))
        (is (= (pos? n) (frame/frame? out)))
        (when (pos? n)
          (is (= (apply concat (repeat (quot expected n) frame)) (frame/->vectors out))))))))

(deftest fill-adds-no-new-points-test
  (doseq [seed (walk/seeds "POINT_BUDGET_FUZZ" [20261215 3 77])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 200]
        (let [n (.nextInt rng 0 300)
              frame (mapv (fn [_] [(.nextDouble rng -1.0 1.0) (.nextDouble rng -1.0 1.0)
                                   (.nextDouble rng) (.nextDouble rng) (.nextDouble rng)])
                          (range n))
              budget (.nextInt rng 0 5000)
              cap (.nextInt rng 2 5000)
              out (frame/->vectors (point-budget/fill (frame/from-vectors frame) budget cap))
              k (if (pos? n) (quot (count out) n) 0)]
          (is (and (or (zero? n) (and (<= 1 k) (zero? (mod (count out) n))))
                   (= out (vec (apply concat (repeat (max k 1) frame))))
                   (or (= out frame) (<= (count out) cap)))
              (pr-str {:seed seed :n n :budget budget :cap cap :out (count out)})))))))

(deftest a-frame-fills-whole-copies-test
  (doseq [seed (walk/seeds "POINT_BUDGET_FUZZ" [20261221])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 200]
        (let [n (.nextInt rng 1 300)
              points (mapv (fn [_] [(.nextDouble rng -1.0 1.0) -0.0 (.nextDouble rng) ##NaN (.nextDouble rng)])
                           (range n))
              packed (if (.nextBoolean rng)
                       (frame/from-vectors points)
                       (frame/take (frame/from-vectors (conj points [0.9 0.9 1.0 1.0 1.0])) n))
              budget (.nextInt rng 0 5000)
              cap (.nextInt rng 2 5000)
              out (point-budget/fill packed budget cap)
              copies (if (< (long budget) n) 1 (max 1 (min (quot (+ budget (dec n)) n) (quot cap n))))
              why (pr-str {:seed seed :n n :budget budget :cap cap})]
          (is (frame/frame? out) why)
          (is (= (points/frame-bits (vec (apply concat (repeat copies points)))) (points/frame-bits out)) why)
          (when (== 1 copies)
            (is (identical? packed out) why)))))))
