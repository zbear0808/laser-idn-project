(ns laser-show.animation.interpolation-test
  (:require
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.interpolation :as interp]))

(deftest interpolation-fns-ends-test
  (doseq [[mode mid] [[:linear 0.5] [:exp-decay #(> % 0.5)] [:exp-grow #(< % 0.5)]]
          :let [f (get interp/interpolation-fns mode)]]
    (is (= 0.0 (f 0.0)) (str mode))
    (is (= 1.0 (f 1.0)) (str mode))
    (if (fn? mid)
      (is (mid (f 0.5)) (str mode " at the midpoint: exp-decay starts fast, exp-grow slow"))
      (is (= mid (f 0.5)) (str mode)))))

(deftest interpolation-fns-ease-in-out-test
  (testing ":ease-in-out starts and ends slow, symmetric about the midpoint"
    (let [f (:ease-in-out interp/interpolation-fns)]
      (is (= 0.0 (f 0.0)))
      (is (= 0.5 (f 0.5)))
      (is (= 1.0 (f 1.0)))
      (is (< (f 0.25) 0.25) "slow start")
      (is (> (f 0.75) 0.75) "slow end")
      (is (< (Math/abs (- 1.0 (+ (f 0.2) (f 0.8)))) 1e-12) "symmetric")
      (is (apply < (map f [0.0 0.1 0.3 0.5 0.7 0.9 1.0])) "rises throughout"))))

(deftest interpolation-fns-sine-test
  (testing ":sine is half a cosine: from one end of a sine wave to the other"
    (let [f (:sine interp/interpolation-fns)]
      (is (= 0.0 (f 0.0)))
      (is (= 1.0 (f 1.0)))
      (doseq [t [0.1 0.25 0.5 0.75 0.9]]
        (is (< (Math/abs (- (f t) (Math/pow (Math/sin (* 0.5 Math/PI t)) 2.0))) 1e-12) (str t))))))

(deftest interpolation-fns-step-test
  (testing ":step holds at 0 until t=1"
    (let [step-fn (:step interp/interpolation-fns)]
      (is (= 0.0 (step-fn 0.0)))
      (is (= 0.0 (step-fn 0.5)))
      (is (= 0.0 (step-fn 0.99)))
      (is (= 1.0 (step-fn 1.0))))))

(deftest apply-interpolation-test
  (testing "nil mode falls back to linear"
    (is (= 0.5 (interp/apply-interpolation 0.5 nil))))
  
  (testing "unknown mode falls back to linear"
    (is (= 0.5 (interp/apply-interpolation 0.5 :unknown-mode))))
  
  (testing "boundary values for all modes"
    (doseq [mode [:linear :exp-decay :exp-grow :ease-in-out :sine :step]]
      (is (= 0.0 (interp/apply-interpolation 0.0 mode)) (str mode " at t=0"))
      (is (= 1.0 (interp/apply-interpolation 1.0 mode)) (str mode " at t=1")))))

(deftest interpolate-value-test
  (testing "basic interpolation"
    (is (= 0.0 (interp/interpolate-value 0.0 10.0 0.0)))
    (is (= 5.0 (interp/interpolate-value 0.0 10.0 0.5)))
    (is (= 10.0 (interp/interpolate-value 0.0 10.0 1.0))))
  
  (testing "negative numbers"
    (is (= -10.0 (interp/interpolate-value -10.0 10.0 0.0)))
    (is (= 0.0 (interp/interpolate-value -10.0 10.0 0.5)))
    (is (= 10.0 (interp/interpolate-value -10.0 10.0 1.0))))
  
  (testing "same value"
    (is (= 5.0 (interp/interpolate-value 5.0 5.0 0.0)))
    (is (= 5.0 (interp/interpolate-value 5.0 5.0 0.5)))
    (is (= 5.0 (interp/interpolate-value 5.0 5.0 1.0)))))

(deftest interpolate-params-test
  (testing "interpolates numeric values"
    (let [p1 {:x 0.0 :y 0.0}
          p2 {:x 10.0 :y 20.0}
          result (interp/interpolate-params p1 p2 0.5)]
      (is (= 5.0 (:x result)))
      (is (= 10.0 (:y result)))))
  
  (testing "preserves non-numeric values from first map"
    (let [p1 {:name "test" :value 0.0}
          p2 {:name "other" :value 10.0}
          result (interp/interpolate-params p1 p2 0.5)]
      (is (= "test" (:name result)))
      (is (= 5.0 (:value result)))))
  
  (testing "missing keys use value from first map"
    (let [p1 {:x 5.0 :y 10.0}
          p2 {:x 15.0}
          result (interp/interpolate-params p1 p2 0.5)]
      (is (= 10.0 (:x result)))
      (is (= 10.0 (:y result)) "y not in p2, uses p1 value")))
  
  (testing "applies interpolation curve"
    (let [p1 {:x 0.0}
          p2 {:x 100.0}
          linear-result (interp/interpolate-params p1 p2 0.5 :linear)
          decay-result (interp/interpolate-params p1 p2 0.5 :exp-decay)]
      (is (= 50.0 (:x linear-result)))
      (is (> (:x decay-result) 50.0) "exp-decay at 0.5 should be > 50")))
  
  (testing "empty params maps"
    (is (= {} (interp/interpolate-params {} {} 0.5)))
    (is (= {} (interp/interpolate-params {} {:x 10.0} 0.5)))))

(deftest a-colour-mixes-in-oklab-test
  (let [colour (fn [[r g b]] {:red r :green g :blue b :x 0.0})
        red (colour [1.0 0.0 0.0])
        blue (assoc (colour [0.0 0.0 1.0]) :x 10.0)
        bytes-at (fn [t mode] (mapv #(Math/round (* 255.0 (double %))) (interp/colour-of (interp/interpolate-params red blue t mode))))]
    (is (= [140 83 162] (bytes-at 0.5 :linear)) "as CSS color-mix(in oklab, red, blue)")
    (is (= 5.0 (:x (interp/interpolate-params red blue 0.5))) "any other parameter as ever")
    (is (= [255 0 0] (bytes-at 0.9 :step)))
    (is (= [(dissoc red :x) (dissoc blue :x)] (mapv #(dissoc (interp/interpolate-params red blue %) :x) [0.0 1.0])) "the ends exactly")
    (is (= red (interp/interpolate-params red red 0.3)) "and a colour held")
    (is (= {:red 0.5 :green 0.0} (interp/interpolate-params {:red 1.0 :green 0.0} {:red 0.0 :green 0.0 :blue 1.0} 0.5))
        "not a whole colour: a number each")
    (is (= [##Inf 0.5] ((juxt :red :blue) (interp/interpolate-params (assoc red :red ##Inf) blue 0.5)))
        "one bad channel leaves the others theirs")
    (doseq [t (range 0.0 1.0 0.05)
            c (interp/colour-of (interp/interpolate-params (colour [0.0 1.0 0.0]) blue t))]
      (is (<= 0.0 c 1.0) "held to what a laser can show"))))

(deftest interpolate-params-default-mode-test
  (testing "2-arity defaults to linear"
    (let [p1 {:x 0.0}
          p2 {:x 100.0}
          result (interp/interpolate-params p1 p2 0.5)]
      (is (= 50.0 (:x result))))))
