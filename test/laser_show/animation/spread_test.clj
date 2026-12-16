(ns laser-show.animation.spread-test
  "A wave's Spread and Across (its phase shifted along the shape, compiled as
   interpreted) and knobs and time waves on a modulator's settings
   (space-time-modulation S2 and S3, beyond-import C5)."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-registry :as reg]))

(defn- approx=
  [a b tolerance]
  (< (Math/abs (- (double a) (double b))) tolerance))

(defn- stm-timing [beat]
  {:accumulated-beats beat :effective-beats beat :accumulated-ms (* 500.0 beat) :time-ms (* 500.0 beat) :bpm 120.0})

(defn- stm-resolver [config n beat]
  (effects/make-param-resolver :v {:v config} (* 500.0 beat) 120.0 {:point-count n :timing-ctx (stm-timing beat)}))

(defn- stm-values [config xs beat]
  (let [r (stm-resolver config (count xs) beat)]
    (mapv (fn [i [x y]] (r (double x) (double y) i)) (range) xs)))

(defn- stm-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map #(approx= %1 %2 1e-9) expected actual))))

(def ^:private stm-line (mapv (fn [x] [x 0.0]) [-1.0 -0.5 0.0 0.5 1.0]))

(def ^:private stm-spread-sine {:type :sine :min 0.0 :max 1.0 :period 1.0 :spread 1.0 :across :points})

(deftest spread-sine-travels-along-the-points-test
  (is (stm-close? [1.0 0.5 0.0 0.5 1.0] (stm-values stm-spread-sine stm-line 0.0)))
  (is (stm-close? [0.5 1.0 0.5 0.0 0.5] (stm-values stm-spread-sine stm-line 0.25)) "the peak moved one point forward")
  (testing "compiled, as interpreted"
    (doseq [beat [0.0 0.25 1.7] i (range 5)
            :let [[x y] (nth stm-line i)]]
      (is (approx= (nth (stm-values stm-spread-sine stm-line beat) i)
                   (mod/evaluate-modulator stm-spread-sine (mod/make-context (assoc (stm-timing beat) :x x :y y :point-index i :point-count 5)))
                   1e-12)))))

(deftest spread-zero-is-a-constant-test
  (doseq [config [(assoc stm-spread-sine :spread 0.0) (dissoc stm-spread-sine :spread) (assoc stm-spread-sine :spread ##NaN)]]
    (let [r (stm-resolver config 5 0.0)]
      (is (instance? laser_show.animation.effects.ConstantNumber r) (pr-str config))
      (is (== 1.0 (r 0.0 0.0 3))))))

(deftest spread-across-each-place-test
  (is (stm-close? [1.0 0.5 0.0] (stm-values (assoc stm-spread-sine :spread 0.5 :across :x) [[-1.0 0.0] [0.0 0.0] [1.0 0.0]] 0.0)))
  (is (stm-close? [1.0 0.5 0.0] (stm-values (assoc stm-spread-sine :spread 0.5 :across :y) [[0.3 -1.0] [0.3 0.0] [0.3 1.0]] 0.0))))

(deftest spread-once-holds-each-points-phase-test
  (let [config (assoc stm-spread-sine :loop-mode :once :once-periods 1.0 :spread 0.5)
        at-5 (stm-values config stm-line 5.0)]
    (is (stm-close? at-5 (stm-values config stm-line 6.0)) "a still wave")
    (is (< 0.1 (- (apply max at-5) (apply min at-5))) "each point at its own phase")))

(deftest spread-without-a-point-reads-position-zero-test
  (doseq [beat [0.0 0.3 2.6]]
    (is (== (mod/resolve-param (dissoc stm-spread-sine :spread) (mod/make-context (stm-timing beat)))
            (mod/resolve-param stm-spread-sine (mod/make-context (stm-timing beat)))))))

(def ^:private stm-spreadable #{:sine :triangle :sawtooth :square :ease-in :ease-out :ease-in-out})

(deftest spreadable-waves-have-compilers-test
  (doseq [id stm-spreadable]
    (is (some? (reg/get-compiler id)) (str id))
    (is (not (reg/per-point? id)) (str id " is still not per point by itself"))
    (is (= #{:spread :across} (set (filter #{:spread :across} (map :key (reg/get-params id))))) (str id)))
  (doseq [id [:random :decay :envelope :step :energy :midi :pos-x]]
    (is (not-any? #{:spread :across} (map :key (reg/get-params id))) (str id)))
  (testing "every spread wave, compiled, as interpreted, and inside its range"
    (doseq [id stm-spreadable
            loop-mode [:loop :once]
            beat [0.0 0.4 3.3]
            spread [1.0 -2.5]
            across [:points :x :angle]
            :let [config {:type id :min -0.5 :max 2.0 :period 2.0 :loop-mode loop-mode :spread spread :across across}
                  vs (stm-values config stm-line beat)]
            [i [x y]] (map-indexed vector stm-line)]
      (is (approx= (nth vs i)
                   (mod/evaluate-modulator config (mod/make-context (assoc (stm-timing beat) :x x :y y :point-index i :point-count 5)))
                   1e-9)
          (pr-str config beat i))
      (is (<= -0.5 (nth vs i) 2.0)))))

(def ^:private stm-knob-sine
  {:type :sine :min 0.0 :period 1.0 :max {:type :midi :channel 1 :cc 21 :min 0.0 :max 2.0}})

(defn- stm-cc [v] (mod/make-context (assoc (stm-timing 0.0) :input-values {[:midi 0 21] v})))

(deftest a-knob-sets-a-sines-max-test
  (is (approx= 0.5 (mod/evaluate-modulator stm-knob-sine (stm-cc 0.25)) 1e-12) "CC 21 at 0.25: Max 0.5, at the sine's peak")
  (is (approx= 2.0 (mod/evaluate-modulator stm-knob-sine (stm-cc 1.0)) 1e-12))
  (is (approx= 1.0 (mod/evaluate-modulator (mod/bounded stm-knob-sine 0.0 1.0) (stm-cc 1.0)) 1e-12)
      "then bounded to its parameter's range")
  (is (approx= 0.25 (mod/evaluate-modulator stm-knob-sine (mod/make-context (assoc (stm-timing 0.25) :input-values {[:midi 0 21] 0.25}))) 1e-12)
      "a quarter period on, half of 0.5")
  (testing "a knob on Phase slides the wave"
    (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :phase {:type :macro :slot :slider-2 :min 0.0 :max 1.0 :default 0.0}}]
      (is (approx= 1.0 (mod/evaluate-modulator config (mod/make-context (stm-timing 0.0))) 1e-12) "until moved, its default")
      (is (approx= 0.0 (mod/evaluate-modulator config (mod/make-context (assoc (stm-timing 0.0) :input-values {[:macro :slider-2] 0.5}))) 1e-12))))
  (testing "a knob on Spread spreads it"
    (let [config (assoc stm-spread-sine :spread {:type :midi :channel 1 :cc 5 :min 0.0 :max 2.0})
          ctx (assoc (stm-timing 0.0) :input-values {[:midi 0 5] 0.5})
          r (effects/make-param-resolver :v {:v config} 0.0 120.0 {:point-count 5 :timing-ctx ctx})]
      (is (stm-close? [1.0 0.5 0.0 0.5 1.0] (mapv (fn [i [x y]] (r x y i)) (range) stm-line))))))

(deftest knobs-resolve-once-a-frame-test
  (let [config (assoc stm-spread-sine :max {:type :midi :channel 1 :cc 21 :min 0.0 :max 1.0})
        reads (atom 0)
        ctx (assoc (stm-timing 0.0) :input-values (reify clojure.lang.ILookup
                                                    (valAt [_ _] (swap! reads inc) 1.0)
                                                    (valAt [_ _ _] (swap! reads inc) 1.0)))
        r (effects/make-param-resolver :v {:v config} 0.0 120.0 {:point-count 5 :timing-ctx ctx})
        n @reads]
    (dotimes [i 5] (r 0.0 0.0 i))
    (is (= 1 n) "the CC read once, as the frame's resolver is made")
    (is (= n @reads) "and never per point"))
  (is (identical? stm-spread-sine (mod/with-knobs stm-spread-sine (mod/make-context (stm-timing 0.0))))
      "a config with no knob is itself"))

(deftest a-deeper-or-per-point-knob-reads-the-default-test
  (doseq [bad [{:type :point-index :min 0.0 :max 2.0}
               {:type :sine :min 0.0 :max 2.0 :period 1.0 :spread 1.0}
               {:type :sine :min 0.0 :max 2.0 :period 1.0 :spread {:type :midi :channel 1 :cc 22 :min 0.0 :max 1.0}}
               {:type :sine :min 0.0 :max {:type :midi :channel 1 :cc 22 :min 0.0 :max 1.0} :period 1.0}
               {:type :envelope :source :hit :min 0.0 :max 2.0}
               {:type :sawtooth :min 0.0 :max 2.0 :period ##NaN}
               {:type :midi :channel 1 :cc 21 :min 0.0 :max {:type :midi :channel 1 :cc 22 :min 0.0 :max 1.0}}
               {:type :nonesuch}
               {:no :type}]]
    (is (== 1.0 (:max (mod/with-knobs (assoc stm-knob-sine :max bad) (stm-cc 0.25)))) (pr-str bad)))
  (is (== 1.0 (:max (mod/with-knobs (assoc stm-knob-sine :max {:type :midi :cc 21 :min ##NaN :max 1.0}) (stm-cc 0.25))))
      "a knob that reads NaN: the field's default")
  (is (== 0.0 (:phase (mod/with-knobs (assoc stm-knob-sine :phase "x") (stm-cc 0.25)))) "text is no knob, and a number field reads its default")
  (is (= 7 (:period (mod/with-knobs (assoc stm-knob-sine :period 7) (stm-cc 0.25)))) "Period is no knob field: left as it is"))

(deftest an-off-modulator-with-a-knob-has-a-static-value-test
  (is (== 0.5 (mod/resolve-param (assoc stm-knob-sine :active? false) (stm-cc 0.9)))
      "the midpoint of Min and the knob's static value (1.0)")
  (is (== 0.5 (reg/get-static-value (assoc stm-knob-sine :active? false) 3.0))))

(deftest a-spread-knob-spreads-test
  (let [knobbed (assoc stm-spread-sine :spread {:type :midi :channel 1 :cc 5 :min 0.0 :max 2.0})]
    (is (mod/spreads? knobbed) "a knob on Spread spreads, before it is read")
    (is (mod/config-requires-per-point? knobbed))
    (is (mod/reads-time-per-point? knobbed))
    (is (mod/spreads? (assoc stm-spread-sine :spread {:type :sine :min 0.0 :max 1.0})) "a wave there spreads it too")
    (is (not (mod/spreads? (assoc stm-spread-sine :spread {:type :sine :min 0.0 :max 1.0 :spread 1.0})))
        "but not one that spreads itself")
    (is (not (mod/spreads? (assoc knobbed :active? false))))
    (let [f (mod/compile-per-point-modulator knobbed 5 (mod/make-base-context (assoc (stm-timing 0.0) :input-values {[:midi 0 5] 0.5})))]
      (is (stm-close? [1.0 0.5 0.0 0.5 1.0] (mapv (fn [i [x y]] (f x y i)) (range) stm-line))
          "compiled from the raw config, the knob read once: Spread 1"))))

(def ^:private stm-wave-sine
  {:type :sine :min 0.0 :period 1.0 :max {:type :sawtooth :min 1.0 :max 2.0 :period 4.0}})

(deftest a-wave-sets-a-sines-max-test
  (is (approx= 2.0 (mod/evaluate-modulator stm-wave-sine (mod/make-context (stm-timing 0.0))) 1e-12)
      "beat 0: the sawtooth at its Max, where it ramps down from, and the sine at its peak")
  (is (approx= 1.5 (mod/evaluate-modulator stm-wave-sine (mod/make-context (stm-timing 2.0))) 1e-12)
      "beat 2: half way up the sawtooth, at the sine's peak again")
  (is (approx= 0.71875 (mod/evaluate-modulator stm-wave-sine (mod/make-context (stm-timing 2.25))) 1e-9)
      "a quarter period on, half of its Max, 1.4375 by then")
  (testing "in its own unit and phase"
    (let [config (assoc stm-wave-sine :max {:type :square :min 0.5 :max 2.0 :period 1.0 :time-unit :seconds :duty-cycle 0.5})]
      (is (approx= 2.0 (mod/evaluate-modulator config (mod/make-context (stm-timing 0.0))) 1e-12))
      (is (approx= 0.5 (mod/evaluate-modulator config (mod/make-context (stm-timing 1.0))) 1e-12) "500 ms on: the square's low half")))
  (testing "a wave on Min and on Max, as the converter writes a Y Oscillator whose amplitude moves"
    (let [y-osc {:type :sine :period 0.5 :spread 2.0 :across :x
                 :min {:type :sine :min -0.1 :max -0.5 :period 4.0}
                 :max {:type :sine :min 0.1 :max 0.5 :period 4.0}}]
      (is (stm-close? [0.5 -0.5 0.5] (stm-values y-osc [[-1.0 0.0] [-0.5 0.0] [0.0 0.0]] 0.0)) "amplitude 0.5 at beat 0")
      (is (stm-close? [0.1 -0.1 0.1] (stm-values y-osc [[-1.0 0.0] [-0.5 0.0] [0.0 0.0]] 2.0)) "0.1 two beats on")))
  (testing "a wave on Spread spreads it"
    (is (mod/spreads? (assoc stm-spread-sine :spread {:type :triangle :min 1.0 :max 1.0 :period 1.0})))
    (is (stm-close? [1.0 0.5 0.0 0.5 1.0]
                    (stm-values (assoc stm-spread-sine :spread {:type :triangle :min 1.0 :max 1.0 :period 1.0}) stm-line 0.0))))
  (testing "off, its static value is its midpoint"
    (is (== 0.75 (mod/resolve-param (assoc stm-wave-sine :active? false) (mod/make-context (stm-timing 0.0)))))
    (is (== 1.0 (:max (mod/with-knobs (assoc stm-wave-sine :max (assoc (:max stm-wave-sine) :active? false :value 1.0))
                                      (mod/make-context (stm-timing 2.0))))))))

(deftest setting-waves-resolve-once-a-frame-test
  (let [config (assoc stm-spread-sine :max {:type :triangle :min 0.5 :max 1.0 :period 2.0})
        evaluated (atom [])
        evaluate mod/evaluate-modulator]
    (with-redefs [mod/evaluate-modulator (fn [c ctx] (swap! evaluated conj (:type c)) (evaluate c ctx))]
      (let [r (stm-resolver config 5 0.0)
            made @evaluated]
        (dotimes [i 5] (r 0.0 0.0 i))
        (is (= [:triangle] made) "the Triangle evaluated once, as the frame's resolver is made")
        (is (= made @evaluated) "and never per point")))))
