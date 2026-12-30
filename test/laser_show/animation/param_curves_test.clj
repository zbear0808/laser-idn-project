(ns laser-show.animation.param-curves-test
  "What a parameter automation curve's points are worth at a beat, and the
   values of a declared range they stand for."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.animation.colors :as colors]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.interpolation :as interpolation]
            [laser-show.animation.param-curves :as curves]))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(deftest a-colour-parameters-curve-is-tinted-by-its-value-test
  (let [spec (fn [id k] (get (effects/automatable-specs id) k))]
    (doseq [[id k v hue] [[:set-hue :hue 0.0 0.0] [:set-hue :hue 0.5 180.0] [:hue-shift :degrees 0.5 0.0] [:hue-shift :degrees 0.0 180.0]
                          [:set-color :green 1.0 120.0] [:color-filter :b-mult 1.0 240.0]]
            :let [[r g b] (curves/tint (spec id k) v)]]
      (is (< (abs (- hue (colors/hsv-hue r g b))) 1e-6) (pr-str id k v)))
    (is (= [1.0 1.0 1.0] (curves/tint (spec :saturation :amount) 0.0)))
    (is (nil? (curves/tint {:type :float :min 0.0 :max 1.0} 0.5)) "no colour, no tint")))

(deftest value-at-table-test
  (doseq [[beat v] [[-1.0 0.55] [0.0 0.55] [2.0 0.625] [4.0 0.7] [7.0 0.5875] [8.0 0.55] [20.0 0.55]]]
    (is (close? v (curves/value-at env-pts beat)) (str "beat " beat)))
  (testing "one point holds everywhere"
    (is (every? #(close? 0.7 (curves/value-at [[2.0 0.7]] %)) [0.0 2.0 9.0])))
  (testing "a jump: before it the first value, from it the second"
    (let [jump [[2.0 0.3] [2.0 0.9]]]
      (is (close? 0.3 (curves/value-at jump 1.9)))
      (is (close? 0.9 (curves/value-at jump 2.0)))
      (is (close? 0.9 (curves/value-at jump 3.0)))))
  (testing "scaled onto the declared range"
    (let [x-scale {:key :x-scale :type :float :min -5.0 :max 5.0}
          kpps {:key :kpps :type :int :min 1 :max 100}]
      (is (close? 2.0 (curves/scaled 0.7 x-scale)))
      (is (close? 1.0 (curves/scaled 0.6 x-scale)))
      (is (close? 0.0 (curves/scaled 0.5 x-scale)))
      (is (= 48 (curves/scaled 0.47 kpps)))
      (is (instance? Long (curves/scaled 0.47 kpps)) "an :int parameter gets a long")
      (is (close? 180.0 (curves/scaled 0.5 {:type :float :min 0.0 :max 360.0}))))))

(deftest apply-curve-interpolation-modes-test
  (doseq [shape [:linear :exp-decay :exp-grow :ease-in-out :sine]
          t [0.0 0.25 0.5 0.75 1.0]]
    (is (= (interpolation/apply-interpolation t shape) (curves/apply-curve t shape)) (str shape " at " t)))
  (is (every? #(= 0.0 (curves/apply-curve % :step)) [0.0 0.5 1.0]) ":step holds to the next point")
  (is (= 0.25 (curves/apply-curve 0.25 :bogus)) "an unknown shape is straight"))

(deftest onward-preserves-curved-keyword-segment-test
  (doseq [shape [:exp-decay :exp-grow :ease-in-out :sine]
          cut [0.5 2.0 3.5]
          :let [pts [[0.0 0.0 shape] [4.0 1.0]]
                after (curves/onward pts cut)]
          beat (range cut 4.0 0.05)]
    (is (< (Math/abs (- (curves/value-at pts beat) (curves/value-at after beat))) 0.006)
        (str shape " cut at " cut ", beat " beat))))

(deftest stepped-and-curved-value-at-test
  (testing ":step holds the left value until the next point"
    (let [pts [[0.0 0.2 :step] [4.0 0.8 :step]]]
      (is (close? 0.2 (curves/value-at pts 0.0)))
      (is (close? 0.2 (curves/value-at pts 3.99)))
      (is (close? 0.8 (curves/value-at pts 4.0)))))
  (testing "an unknown shape is straight"
    (is (= 0.25 (curves/apply-curve 0.25 :bogus))))
  (testing "numeric curve tension bends midpoint above or below linear"
    (let [linear (curves/value-at [[0.0 0.0] [4.0 1.0]] 2.0)
          bow-up (curves/value-at [[0.0 0.0 0.8] [4.0 1.0]] 2.0)
          bow-dn (curves/value-at [[0.0 0.0 -0.8] [4.0 1.0]] 2.0)]
      (is (close? 0.5 linear))
      (is (> bow-up 0.5))
      (is (< bow-dn 0.5))))
  (testing "non-finite curve tension falls back to linear"
    (is (close? 0.5 (curves/value-at [[0.0 0.0 ##NaN] [4.0 1.0]] 2.0)))
    (is (close? 0.5 (curves/value-at [[0.0 0.0 ##Inf] [4.0 1.0]] 2.0))))
  (testing "boolean and choice scaling with :choices"
    (is (false? (curves/scaled 0.2 {:type :boolean})))
    (is (true? (curves/scaled 0.8 {:type :boolean})))
    (is (= 1.0 (curves/unscaled true {:type :boolean})))
    (let [cs {:type :choice :choices [:a :b :c]}]
      (is (= :a (curves/scaled 0.1 cs)))
      (is (= :b (curves/scaled 0.5 cs)))
      (is (= :c (curves/scaled 0.9 cs)))
      (is (close? 0.5 (curves/unscaled :b cs))))
    (let [cs-map {:type :choice :choices [{:value :x :label "X"} {:value :y :label "Y"}]}]
      (is (= :x (curves/scaled 0.2 cs-map)))
      (is (= :y (curves/scaled 0.8 cs-map)))
      (is (close? 0.75 (curves/unscaled :y cs-map)))))
  (testing "automatable-specs picks up real :choices parameters"
    (let [specs (curves/automatable-specs {:id :sample
                                           :parameters [{:key :mode :type :choice :choices [:a :b]}
                                                        {:key :on? :type :boolean}]})]
      (is (true? (:step? (:mode specs))))
      (is (true? (:step? (:on? specs)))))))
