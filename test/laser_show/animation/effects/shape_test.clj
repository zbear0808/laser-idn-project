(ns laser-show.animation.effects.shape-test
  "Scale: around the field's centre, Y by X under Uniform, and with Smart Scale around
   the centre of the frame's lit content. Bend: an arch across the field, its ends
   kept."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape :as shape]))

(defn- lit [x y] [x y 1.0 1.0 1.0])

(defn- dark [x y] [x y 0.0 0.0 0.0])

(defn- xy-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [[ex ey] [ax ay]] (and (close? ex ax) (close? ey ay)))
                          expected actual))))

(defn- scale [frame params]
  (effects/apply-effect-chain frame {:effects [{:effect-id :scale :enabled? true :params params}]}))

(defn- smart-scale [frame params]
  (scale frame (assoc params :smart? true)))

(def ^:private off-centre-square
  [(dark 0.0 0.0)
   (lit 0.3 0.3) (lit 0.7 0.3) (lit 0.7 0.7) (lit 0.3 0.7)])

(deftest content-center-test
  (testing "the bounding box centre of the lit points, ignoring blanked travel"
    (let [[cx cy] (shape/content-center off-centre-square)]
      (is (close? 0.5 cx))
      (is (close? 0.5 cy))))
  (testing "all points when none is lit"
    (is (= [0.0 0.5] (shape/content-center [(dark -1.0 0.0) (dark 1.0 1.0)]))))
  (testing "an empty frame"
    (is (= [0.0 0.0] (shape/content-center [])))))

(deftest scale-around-the-field-or-the-content-test
  (doseq [[pt params out] [[(lit 0.5 0.2) {:x-scale 2.0 :y-scale 0.5} [1.0 0.1]]
                           [(lit 0.5 0.2) {:x-scale 2.0 :y-scale 0.5 :uniform? true} [1.0 0.4]]
                           [(lit 0.5 0.2) {:x-scale 2.0 :y-scale 0.5 :uniform? "yes"} [1.0 0.1]]]]
    (is (xy-close? [out] (scale [pt] params)) (pr-str params)))
  (is (xy-close? [[0.25 0.25] [0.4 0.4]] (take 2 (smart-scale off-centre-square {:x-scale 0.5 :y-scale 2.0 :uniform? true})))
      "Smart Scale and Uniform together: the content's corner halfway to its centre on both axes")
  (is (xy-close? (scale off-centre-square {:x-scale 0.5 :y-scale 0.5})
                 (scale off-centre-square {:x-scale 0.5 :y-scale 0.5 :smart? "true"}))
      "a flag holds only true: any other value is off"))

(deftest smart-scale-scales-around-content-test
  (testing "halving shrinks the square towards its own centre, not the frame's"
    (is (xy-close? [[0.25 0.25] [0.4 0.4] [0.6 0.4] [0.6 0.6] [0.4 0.6]]
                   (smart-scale off-centre-square {:x-scale 0.5 :y-scale 0.5}))))
  (testing "colours are kept"
    (is (= [0.0 0.0 0.0] (subvec (first (smart-scale off-centre-square {:x-scale 0.5 :y-scale 0.5})) 2))))
  (testing "a centred frame scales as it does without Smart Scale"
    (let [frame [(lit -0.5 -0.5) (lit 0.5 -0.5) (lit 0.5 0.5) (lit -0.5 0.5)]]
      (is (xy-close? (scale frame {:x-scale 0.5 :y-scale 2.0}) (smart-scale frame {:x-scale 0.5 :y-scale 2.0})))))
  (testing "defaults leave the frame as it is"
    (is (xy-close? off-centre-square (smart-scale off-centre-square {})))))

(deftest smart-scale-in-a-chain-test
  (testing "effects after it get the scaled points"
    (let [out (effects/apply-effect-chain
               off-centre-square
               {:effects [{:effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 0.5 :smart? true}}
                          {:effect-id :translate :enabled? true :params {:x -0.5 :y -0.5}}]})]
      (is (xy-close? [[-0.25 -0.25] [-0.1 -0.1] [0.1 -0.1] [0.1 0.1] [-0.1 0.1]] out)))))

(defn- bend [frame params]
  (effects/apply-effect-chain frame {:effects [{:effect-id :bend :enabled? true :params params}]}))

(deftest bend-moves-points-along-an-arch-test
  (doseq [[pt params out] [[(lit 0.0 0.0) {:amount 0.5} [0.0 0.5]]
                           [(lit 0.5 0.2) {:amount 0.5} [0.5 0.575]]
                           [(lit -0.5 0.2) {:amount 0.5} [-0.5 0.575]]
                           [(lit 1.0 0.0) {:amount 2.0} [1.0 0.0]]
                           [(lit 0.5 0.0) {:amount -1.0} [0.5 -0.75]]
                           [(lit 0.5 0.0) {:squareness 1.0} [0.6875 0.0]]
                           [(lit -0.5 0.0) {:squareness -1.0} [-0.3125 0.0]]]]
    (is (xy-close? [out] (bend [pt] params)) (pr-str pt params))))

(deftest bend-reads-a-per-point-amount-where-the-point-was-test
  (is (xy-close? [[0.0 0.5] [0.5 0.5625]]
                 (bend [(lit 0.0 0.0) (lit 0.5 0.0)] {:amount {:type :pos-x :min 0.0 :max 1.0 :active? true}}))
      "Amount from the point's own x: 0.5 at the middle, 0.75 at x = 0.5"))

(deftest bend-keeps-colours-and-the-order-across-the-field-test
  (let [line (mapv #(lit (- (/ % 50.0) 1.0) 0.0) (range 101))]
    (doseq [s [-1.0 -0.5 0.0 0.625 1.0]]
      (let [xs (map first (bend line {:amount 0.75 :squareness s}))]
        (is (apply <= xs) (str "squareness " s " never folds the line back"))
        (is (= [-1.0 1.0] [(first xs) (last xs)]) "its ends stay where they were")))
    (is (every? #(= [1.0 1.0 1.0] (subvec % 2)) (bend line {:amount 0.5 :squareness 0.5})))))

(deftest bend-at-its-defaults-passes-points-through-test
  (let [frame [(lit 0.3 0.4) (dark -0.9 0.1)]]
    (is (every? true? (map identical? frame (bend frame {}))) "the same points, none made")
    (is (every? true? (map identical? frame (bend frame {:amount 0.0 :squareness 0.0}))))))
