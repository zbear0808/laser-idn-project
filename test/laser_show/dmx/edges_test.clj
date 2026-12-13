(ns laser-show.dmx.edges-test
  "A universe's bytes become control changes for the channels that moved and
   presses and releases by hysteresis (on at 128 or more, off at 64 or less;
   Q-PR-3-b ★). Channels are 1-based."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.dmx.edges :as edges]))

(defn- universe
  [m]
  (let [b (byte-array 512)]
    (doseq [[ch v] m]
      (aset b (int (dec ch)) (unchecked-byte v)))
    b))

(defn- walk-channel
  "Feeds channel 37 each value in turn, from a universe already seen at 0,
   and gives each step's [presses releases]."
  [values]
  (:out (reduce (fn [{:keys [prev pressed out]} v]
                  (let [b (universe {37 v})
                        r (edges/step prev b pressed)]
                    {:prev b :pressed (:pressed r) :out (conj out [(:presses r) (:releases r)])}))
                {:prev (universe {}) :pressed #{} :out []}
                values)))

(deftest hysteresis-test
  (testing "0 130 90 200 90 40 0: a press at 130, nothing at 90, 200 and 90, a release at 40, nothing at 0"
    (is (= [[[] []] [[37] []] [[] []] [[] []] [[] []] [[] [37]] [[] []]]
           (walk-channel [0 130 90 200 90 40 0]))))
  (testing "the thresholds are inclusive: 128 presses, 64 releases"
    (is (= [[[] []] [[37] []] [[] []] [[] [37]]] (walk-channel [127 128 65 64]))))
  (testing "a value that never reaches 128 never presses"
    (is (= [[[] []] [[] []] [[] []]] (walk-channel [127 64 127])))))

(deftest changed-channels-only-test
  (testing "only the channels whose value changed, each 0..1 (value / 255)"
    (let [r (edges/step (universe {1 10 5 0}) (universe {1 10 5 128 512 255}) #{})]
      (is (= [[5 (/ 128 255.0)] [512 1.0]] (:changed r)))
      (is (< 0.50195 (second (first (:changed r))) 0.50197))))
  (testing "nothing changed: nothing at all"
    (is (= {:changed [] :presses [] :releases [] :pressed #{3}}
           (edges/step (universe {3 200}) (universe {3 200}) #{3}))))
  (testing "a universe's first bytes change every channel, so the store holds each one"
    (let [r (edges/step nil (universe {2 255}) #{})]
      (is (= 512 (count (:changed r))))
      (is (= [[1 0.0] [2 1.0] [3 0.0]] (take 3 (:changed r))))
      (is (= [2] (:presses r))))))

(deftest release-all-test
  (testing "data loss or stop releases every held channel, in channel order"
    (is (= {:releases [2 37 512] :pressed #{}} (edges/release-all #{512 2 37})))
    (is (= {:releases [] :pressed #{}} (edges/release-all #{})))))
