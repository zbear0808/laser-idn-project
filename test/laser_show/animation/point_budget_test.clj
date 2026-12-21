(ns laser-show.animation.point-budget-test
  "point-budget/fill's table, and a seeded
   property that a fill only repeats the frame whole.
   POINT_BUDGET_FUZZ_SEED=<seed> for one seed, POINT_BUDGET_FUZZ_SEEDS=<n> for 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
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
            out (point-budget/fill frame budget cap)]
        (is (= expected (count out)))
        (is (vector? out))
        (when (pos? n)
          (is (= (apply concat (repeat (quot expected n) frame)) out)))))))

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
              out (point-budget/fill frame budget cap)
              k (if (pos? n) (quot (count out) n) 0)]
          (is (and (or (zero? n) (and (<= 1 k) (zero? (mod (count out) n))))
                   (= out (vec (apply concat (repeat (max k 1) frame))))
                   (or (= out frame) (<= (count out) cap)))
              (pr-str {:seed seed :n n :budget budget :cap cap :out (count out)})))))))

(defn- budget-bits [f]
  (mapv (fn [p] (mapv #(Double/doubleToLongBits (double %)) p)) (frame/->vectors f)))

(deftest a-frame-fills-as-its-vector-test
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
              want (point-budget/fill points budget cap)
              out (point-budget/fill packed budget cap)
              why (pr-str {:seed seed :n n :budget budget :cap cap})]
          (is (frame/frame? out) why)
          (is (= (budget-bits want) (budget-bits out)) why)
          (when (identical? points want)
            (is (identical? packed out) why)))))))
