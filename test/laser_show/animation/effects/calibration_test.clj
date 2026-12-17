(ns laser-show.animation.effects.calibration-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]
            [laser-show.events.handlers.projector :as projector-handlers]
            [laser-show.test-support.points :as points]))

(def ^:private raised-red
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

(def ^:private d-identity-points [[0.0 0.0] [1.0 1.0]])

(defn- d-curves
  [r g b]
  {:id :curves :effect-id :rgb-curves :enabled? true
   :params {:r-curve-points r :g-curve-points g :b-curve-points b}})

(defn- d-grey-ramp
  []
  (mapv (fn [i] (let [v (* i 1e-4)] [0.0 0.0 v v v])) (range 10001)))

(defn- d-within? [tolerance expected actual]
  (<= (Math/abs (- (double expected) (double actual))) tolerance))

(deftest identity-curves-change-nothing-test
  (testing "review 03 #2: a new projector's calibration chain leaves every colour as it is"
    (let [in (d-grey-ramp)
          chain {:effects (filterv #(= :rgb-curves (:effect-id %)) projector-handlers/DEFAULT_PROJECTOR_EFFECTS)}]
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

(defn- hr-a-curve-as-before
  [points v]
  (let [lut (curves/generate-curve-lut points)
        v (double v)]
    (if (Double/isNaN v)
      v
      (let [p (* 255.0 (Math/min 1.0 (Math/max 0.0 v)))
            i (long p)]
        (if (>= i 255)
          (double (nth lut 255))
          (let [a (double (nth lut i))
                b (double (nth lut (inc i)))]
            (Math/min 1.0 (Math/max 0.0 (+ a (* (- p (double i)) (- b a)))))))))))

(deftest rgb-curves-read-their-luts-as-before-test
  (let [r [[0.0 0.0] [0.3 0.6] [1.0 1.0]]
        g [[0.0 0.1] [0.7 0.4] [1.0 0.9]]
        b [[0.0 0.0] [0.5 0.2] [0.8 0.9] [1.0 1.0]]
        in (conj (subvec (d-grey-ramp) 1) [0.0 0.0 -0.5 1.5 ##NaN] [0.0 0.0 1.0 0.0 0.999])
        bits (fn [frame] (mapv (fn [pt] (mapv #(Double/doubleToLongBits (double %)) (subvec pt 2))) frame))
        expected (mapv (fn [[_ _ rv gv bv]] [0.0 0.0 (hr-a-curve-as-before r rv) (hr-a-curve-as-before g gv) (hr-a-curve-as-before b bv)])
                       in)
        through #(effects/apply-effect-chain in {:effects [(d-curves r g b)]})]
    (is (= (bits expected) (bits (through))) "every level, past the ends and NaN, bit for bit")
    (is (= (bits expected) (bits (through))) "the same curves again")))

(deftest rgb-curves-a-saved-nil-or-missing-channel-is-the-identity-test
  (let [g [[0.0 0.1] [0.7 0.4] [1.0 0.9]]
        in (d-grey-ramp)
        through #(effects/apply-effect-chain in {:effects [%]})
        expected (through (d-curves d-identity-points g d-identity-points))]
    (is (= expected (through (d-curves nil g nil))) "saved nil")
    (is (= expected (through (update (d-curves nil g nil) :params dissoc :r-curve-points :b-curve-points)))
        "missing: the registry's default")))

(deftest rgb-curves-keep-a-bounded-lut-cache-test
  (let [luts #'laser-show.animation.effects.calibration/channel-luts
        bent (fn [i] [[[0.0 0.0] [0.5 (+ 0.3141 (/ (double i) 1000.0))] [1.0 1.0]] d-identity-points d-identity-points])
        first-luts (luts (bent 0))]
    (is (identical? first-luts (luts (bent 0))) "asked for again: the same LUTs, not built again")
    (doseq [i (range 1 16)] (luts (bent i)))
    (is (identical? first-luts (luts (bent 0))) "kept while 16 curves or fewer were asked for")
    (luts (bent 16))
    (let [again (luts (bent 0))]
      (is (not (identical? first-luts again)) "the 17th curves push the oldest out: built again")
      (is (= (mapv vec first-luts) (mapv vec again)) "to the same values"))))

(defn- pg-chain
  [frame effect-id params]
  (effects/apply-effect-chain frame {:effects [{:id (random-uuid) :effect-id effect-id :enabled? true :params params}]}))

(def ^:private pg-frame
  [[0.0 0.0 0.0 0.0 0.0] [1.0 0.0 1.0 0.0 0.0] [1.0 1.0 0.0 1.0 0.0] [0.5 0.5 0.0 0.0 0.0] [-0.5 0.0 0.2 0.4 0.6]])

(deftest lens-at-rest-passes-points-through-test
  (is (identical? pg-frame (effects/apply-effect-chain pg-frame {:effects []})))
  (doseq [params [{} {:amount 0.0} {:amount ##NaN} {:amount "0.1"}]]
    (testing (pr-str params)
      (is (= pg-frame (pg-chain pg-frame :lens params))))))

(deftest lens-bows-a-two-point-edge-test
  (testing "k 0.15: the right edge, two points, becomes a curve through the subdivided points, its ends kept"
    (let [out (pg-chain [[1.0 -1.0 0.0 0.0 0.0] [1.0 1.0 1.0 1.0 1.0]] :lens {:amount 0.15})
          xs (map first out)]
      (is (< 20 (count out)))
      (is (points/numbers-within? 1e-9 [1.0 -1.0] (subvec (first out) 0 2)))
      (is (points/numbers-within? 1e-9 [1.0 1.0] (subvec (peek out) 0 2)))
      (is (< (apply min xs) 0.9) "the middle pulled in: a pincushion pre-warp")
      (is (points/numbers-within? 1e-3 [0.8846] [(apply min xs)]) "the edge's midpoint, where the lens puts (1, 0)"))))

(deftest lens-keeps-colours-and-blanks-test
  (let [out (pg-chain pg-frame :lens {:amount -0.15})
        colours (map #(subvec % 2) out)]
    (testing "the colours in order, each added point in the colour of the lit point after it"
      (is (= (map #(subvec % 2) pg-frame) (dedupe colours))))
    (testing "a blanked point stays blanked, and only lit points are added"
      (is (= 2 (count (filter #(= [0.0 0.0 0.0] %) colours)))))
    (testing "(1, 1) moved to (0.8235, 0.8235), the centre kept"
      (is (points/numbers-within? 1e-4 [0.8235 0.8235] (subvec (last (filter #(= [0.0 1.0 0.0] (subvec % 2)) out)) 0 2)))
      (is (= [0.0 0.0 0.0 0.0 0.0] (first out))))))

(deftest lens-holds-a-loaded-amount-to-its-range-test
  (let [frame [[1.0 1.0 1.0 1.0 1.0] [0.5 0.0 0.0 0.0 0.0]]]
    (is (= (pg-chain frame :lens {:amount -0.15}) (pg-chain frame :lens {:amount -0.5})) "-0.5 from a file draws as -0.15")
    (is (= (pg-chain frame :lens {:amount 0.15}) (pg-chain frame :lens {:amount 3})) "3 draws as 0.15")))

(deftest scanner-geometry-terms-test
  (doseq [[params cases] [[{:pincushion-x 0.2} [[[0.8 0.8] [0.9024 0.8]] [[1.0 0.0] [1.0 0.0]] [[0.5 0.5] [0.525 0.5]]]]
                          [{:pincushion-y 0.2} [[[0.8 0.8] [0.8 0.9024]] [[0.0 1.0] [0.0 1.0]]]]
                          [{:bow-y 0.1} [[[0.0 0.0] [0.0 0.0]] [[1.0 0.0] [1.0 0.1]] [[-0.5 0.5] [-0.5 0.525]]]]
                          [{:bow-x 0.1} [[[0.0 1.0] [0.1 1.0]] [[0.0 0.0] [0.0 0.0]]]]
                          [{:linearity-x 0.2} [[[0.5 0.0] [0.575 0.0]] [[1.0 0.0] [1.0 0.0]]]]
                          [{:linearity-y 0.2} [[[0.0 0.5] [0.0 0.575]] [[0.0 -1.0] [0.0 -1.0]]]]
                          [{:shear-x 0.1} [[[0.0 1.0] [0.1 1.0]] [[0.5 -0.5] [0.45 -0.5]]]]
                          [{:shear-y 0.1} [[[1.0 0.0] [1.0 0.1]]]]
                          [{:pincushion-x 0.2 :shear-x 0.1} [[[0.5 0.5] [0.575 0.5]]]]]
          [[x y] expected] cases]
    (testing (str params " at " [x y])
      (let [out (pg-chain [[x y 1.0 0.5 0.0]] :scanner-geometry params)]
        (is (= 1 (count out)))
        (is (points/numbers-within? 1e-9 expected (subvec (first out) 0 2)))
        (is (= [1.0 0.5 0.0] (subvec (first out) 2))))))
  (testing "a point pushed past ±1 is clamped"
    (is (= [1.0 1.0] (subvec (first (pg-chain [[1.0 1.0 1.0 1.0 1.0]] :scanner-geometry {:shear-x 0.3})) 0 2))))
  (testing "a loaded term past ±0.3 is held to it, a NaN one is 0"
    (is (= (pg-chain [[0.0 1.0 1.0 1.0 1.0]] :scanner-geometry {:bow-x 0.3})
           (pg-chain [[0.0 1.0 1.0 1.0 1.0]] :scanner-geometry {:bow-x 2.0 :shear-y ##NaN}))))
  (testing "a long lit line is subdivided while it bends, and bows"
    (let [out (pg-chain [[-1.0 0.0 0.0 0.0 0.0] [1.0 0.0 1.0 1.0 1.0]] :scanner-geometry {:bow-y 0.1})]
      (is (< 20 (count out)))
      (is (points/numbers-within? 1e-9 [0.0] [(apply min (map second out))]) "the middle stays")
      (is (points/numbers-within? 1e-9 [0.1 0.1] [(second (first out)) (second (peek out))]) "the ends rise"))))

(deftest scanner-geometry-at-rest-passes-points-through-test
  (doseq [params [{} {:pincushion-x 0.0 :bow-y 0.0} {:linearity-x ##NaN}]]
    (testing (pr-str params)
      (is (= pg-frame (pg-chain pg-frame :scanner-geometry params))))))

(deftest grid-warp-identity-passes-points-through-test
  (doseq [params [{} {:mesh (warp/identity-mesh 3 3)} {:mesh (warp/identity-mesh 7 2)} {:mesh {:cols 3 :rows 3 :points [[0 0]]}}]]
    (testing (pr-str params)
      (is (= pg-frame (pg-chain pg-frame :grid-warp params))))))

(deftest grid-warp-moves-points-by-its-mesh-test
  (let [mesh {:cols 3 :rows 3
              :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0] [-1.0 0.0] [0.2 0.0] [1.0 0.0] [-1.0 1.0] [0.0 1.0] [1.0 1.0]]}]
    (testing "the centre node moved to (0.2, 0): one point each"
      (doseq [[in out] [[[0.0 0.0] [0.2 0.0]] [[0.5 0.5] [0.55 0.5]] [[-0.5 0.0] [-0.4 0.0]]]]
        (is (points/numbers-within? 1e-12 out (subvec (first (pg-chain [(conj in 1.0 1.0 1.0)] :grid-warp {:mesh mesh})) 0 2)))))
    (testing "a long lit line is subdivided, so it bends at the moved node"
      (let [out (pg-chain [[-1.0 0.0 0.0 0.0 0.0] [1.0 0.0 1.0 1.0 1.0]] :grid-warp {:mesh mesh})]
        (is (< 20 (count out)))
        (is (some #(points/numbers-within? 1e-12 [0.2 0.0] (subvec % 0 2)) out))))))
