(ns laser-show.animation.effects.calibration-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.types :as t]
            [laser-show.events.handlers.projector :as projector]))

(def ^:private raised-red
  "Diode threshold compensation: red starts at 0.1"
  {:effects [{:id (random-uuid) :effect-id :rgb-curves :enabled? true
              :params {:r-curve-points [[0.0 0.1] [1.0 1.0]]
                       :g-curve-points [[0.0 0.0] [1.0 1.0]]
                       :b-curve-points [[0.0 0.0] [1.0 1.0]]}}]})

(deftest rgb-curves-keep-blanked-points-dark-test
  (let [[blank lit nan-red] (effects/apply-effect-chain [(t/blanked-point 0.5 0.5)
                                                         [0.2 0.2 0.0 1.0 0.0]
                                                         [0.3 0.3 ##NaN 1.0 0.0]]
                                                        raised-red)]
    (testing "a blanked point stays blanked"
      (is (= [0.5 0.5 0.0 0.0 0.0] blank))
      (is (t/blanked? blank)))
    (testing "a lit point is still mapped through the curve"
      (is (< 0.09 (lit t/R) 0.11)))
    (testing "a NaN channel stays NaN, for the sanitiser to drop"
      (is (Double/isNaN (nan-red t/R))))))


;; Identity curves are the identity (review 03 #2): curve-value floored v ·
;; 255 to a LUT entry, so a new projector's identity Curves took 0.5 to
;; 0.498 and 0.0039 to black, and kept 256 of a ramp's levels

(def ^:private d-identity-points [[0.0 0.0] [1.0 1.0]])

(defn- d-curves
  "An RGB Curves instance with these control points for red, green and blue."
  [r g b]
  {:id :curves :effect-id :rgb-curves :enabled? true
   :params {:r-curve-points r :g-curve-points g :b-curve-points b}})

(defn- d-grey-ramp
  "Points at v, v, v for every v from 0 to 1 in steps of 1e-4."
  []
  (mapv (fn [i] (let [v (* i 1e-4)] [0.0 0.0 v v v])) (range 10001)))

(defn- d-within? [tolerance expected actual]
  (<= (Math/abs (- (double expected) (double actual))) tolerance))

(deftest identity-curves-change-nothing-test
  (testing "a new projector's calibration chain leaves every colour as it is"
    (let [in (d-grey-ramp)
          chain {:effects (filterv #(= :rgb-curves (:effect-id %)) projector/DEFAULT_PROJECTOR_EFFECTS)}]
      (is (= 1 (count (:effects chain))))
      (is (= in (effects/apply-effect-chain in chain)))))
  (testing "an identity curve beside one that isn't: its channel is its input, within 1e-12, read through the LUT"
    (let [in (d-grey-ramp)
          out (effects/apply-effect-chain in {:effects [(d-curves d-identity-points d-identity-points [[0.0 0.2] [1.0 1.0]])]})]
      (is (every? true? (map (fn [[_ _ v] [_ _ r g]] (and (d-within? 1e-12 v r) (d-within? 1e-12 v g))) in out)))
      (is (d-within? 1e-12 0.6 (nth (nth out 5000) 4)) "blue on its raised curve: 0.2 + 0.8 × 0.5"))))

(deftest a-ramp-keeps-its-levels-test
  (let [ramp (mapv (fn [i] [0.0 0.0 (/ i 1000.0) 0.0 0.0]) (range 1001))
        levels (fn [frame] (count (distinct (map #(nth % 2) frame))))
        through (fn [r] (effects/apply-effect-chain ramp {:effects [(d-curves r d-identity-points [[0.0 0.0] [1.0 0.5]])]}))]
    (is (= 1001 (levels ramp)))
    (testing "1,001 levels in, 1,001 out: through an identity curve, a gamma, and a raised one"
      (is (= 1001 (levels (through d-identity-points))))
      (is (= 1001 (levels (through [[0.0 0.0] [0.5 0.3] [1.0 1.0]]))))
      (is (= 1001 (levels (through [[0.0 0.1] [1.0 1.0]])))))
    (testing "a saved curve moves by less than one LUT step: here, slope 0.8, less than 1/255"
      (let [lut-entry (fn [i] (+ 0.1 (* 0.8 (/ (double i) 255.0))))
            floored (fn [v] (lut-entry (long (* 255.0 (double v)))))]
        (is (every? (fn [[[_ _ v] [_ _ r]]] (< (Math/abs (- (double r) (double (floored v)))) (/ 1.0 255.0)))
                    (map vector (rest ramp) (rest (through [[0.0 0.1] [1.0 0.9]])))))))))

(deftest raised-curve-keeps-dark-points-dark-test
  (let [raised [[0.0 0.2] [1.0 1.0]]
        dark [(t/blanked-point 0.5 0.5) [0.1 0.1 0.0 0.0 0.0] [0.2 0.2 1.0e-7 5.0e-7 0.0] [0.3 0.3 9.0e-7 9.0e-7 9.0e-7]]
        out (effects/apply-effect-chain (conj dark [0.4 0.4 0.5 0.0 1.0]) {:effects [(d-curves raised raised raised)]})]
    (testing "every channel lifted to 0.2, and still the points below t/blanked?'s 1e-6 stay as they were"
      (is (= dark (pop out)))
      (is (every? t/blanked? (pop out))))
    (testing "a lit point is lifted on every channel, its dark one too"
      (is (every? true? (map #(d-within? 1e-12 %1 %2) [0.4 0.4 0.6 0.2 1.0] (peek out)))))))
