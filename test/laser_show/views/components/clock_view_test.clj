(ns laser-show.views.components.clock-view-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.clock-view :as clock-view]))

(deftest beat-in-bar-test
  (testing "the snapshot's beat, which the show clock works out from the tick's global beats"
    (is (= 0 (clock-view/beat-in-bar {:tick 1 :beat-index 0})))
    (is (= 1 (clock-view/beat-in-bar {:tick 9 :beat-index 1})))
    (is (= 3 (clock-view/beat-in-bar {:tick 12 :beat-index 3}))))
  (testing "a stale snapshot keeps the beat the clock stopped on, as app state did"
    (is (= 2 (clock-view/beat-in-bar {:tick 40 :at-ns 0 :beat-index 2}))))
  (testing "before the first tick, the downbeat"
    (is (= 0 (clock-view/beat-in-bar nil)))))

(defn- snap [now-ms beats]
  {:tick (long now-ms) :now-ns (long (* now-ms 1e6)) :at-ns (long (* now-ms 1e6)) :positions {:k beats}})

(defn- at [prev cur pulse-ms]
  (clock-view/position-at prev cur :k (long (* pulse-ms 1e6))))

(deftest position-at-test
  (let [prev (snap 1000.0 2.0)
        cur (snap 1016.7 2.0334)]
    (testing "the tick's own time: the tick's beats"
      (is (< (Math/abs (- 2.0334 (at prev cur 1016.7))) 1e-9)))
    (testing "between ticks: run on at the last two ticks' rate"
      (is (< (Math/abs (- 2.05 (at prev cur 1025.0))) 1e-3)))
    (testing "late: at most one tick past the newest"
      (is (< (Math/abs (- 2.0668 (at prev cur 1060.0))) 1e-3)))
    (testing "a seek back or a loop: the tick's beats"
      (is (= 1.0 (at prev (snap 1016.7 1.0) 1025.0))))
    (testing "a jump ahead of more than a beat (a seek): the tick's beats"
      (is (= 8.0 (at prev (snap 1016.7 8.0) 1025.0))))
    (testing "just started (not in prev) or no prev: the tick's beats"
      (is (= 2.0334 (at (assoc prev :positions {}) cur 1025.0)))
      (is (= 2.0334 (at nil cur 1025.0))))
    (testing "a stale tick: its beats"
      (is (= 2.0334 (at prev cur (+ 1016.7 300.0)))))
    (testing "not playing at k: nil"
      (is (nil? (clock-view/position-at prev (assoc cur :positions {}) :k 1025000000)))
      (is (nil? (clock-view/position-at nil nil :k 1025000000))))))
