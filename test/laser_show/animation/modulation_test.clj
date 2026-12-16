(ns laser-show.animation.modulation-test
  "Tests for the parameter modulation system."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.interpolation :as interp]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-evaluators :as mod-eval]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.registries :as registries]
            [laser-show.timeline.playback :as playback]))

(defn- approx=
  ([a b] (approx= a b 0.01))
  ([a b tolerance]
   (< (Math/abs (- a b)) tolerance)))

(defn- make-test-context
  [time-ms bpm]
  (mod/make-context {:time-ms time-ms :bpm bpm
                     :accumulated-beats (/ (* (double time-ms) (double bpm)) 60000.0)
                     :accumulated-ms (double time-ms)}))

(defn- make-point-context
  [time-ms bpm x y point-index point-count]
  (assoc (make-test-context time-ms bpm)
         :x x :y y :point-index point-index :point-count point-count))

(deftest resolve-param-static-test
  (testing "Static values pass through unchanged"
    (let [context (make-test-context 0 120)]
      (is (= 1.5 (mod/resolve-param 1.5 context)))
      (is (= 0 (mod/resolve-param 0 context)))
      (is (= -10 (mod/resolve-param -10 context))))))

(deftest modulator-config?-test
  (testing "modulator-config? correctly identifies configs"
    (is (mod/modulator-config? {:type :sine :min 0 :max 1}))
    (is (not (mod/modulator-config? 1.5)))
    (is (not (mod/modulator-config? {:foo :bar})))
    (is (not (mod/modulator-config? (fn [x] x))))))

(deftest resolve-params-map-test
  (testing "resolve-params resolves all params in a map"
    (let [context (make-test-context 0 120)
          params {:static 1.5
                  :modulated {:type :sine :min 0.0 :max 2.0 :period 1.0}}
          resolved (mod/resolve-params params context)]
      (is (= 1.5 (:static resolved)))
      (is (approx= 2.0 (:modulated resolved) 0.1)))))

(deftest sine-mod-range-test
  (testing "Sine modulator stays within min/max bounds"
    (let [config {:type :sine :min 0.5 :max 1.5 :period 1.0}]
      (doseq [t (range 0 2000 50)]
        (let [value (mod/resolve-param config (make-test-context t 120))]
          (is (>= value 0.5) (str "Value " value " below min at t=" t))
          (is (<= value 1.5) (str "Value " value " above max at t=" t)))))))

(deftest sine-mod-period-speed-test
  (testing "Period controls cycle speed"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config-1beat {:type :sine :min 0.0 :max 1.0 :period 1.0}
          config-half-beat {:type :sine :min 0.0 :max 1.0 :period 0.5}
          val-1-half (mod/resolve-param config-1beat (make-test-context (* 0.5 ms-per-beat) bpm))
          val-half-quarter (mod/resolve-param config-half-beat (make-test-context (* 0.25 ms-per-beat) bpm))]
      (is (approx= val-1-half val-half-quarter 0.05)))))

(deftest waves-at-a-beat-test
  (let [saw {:type :sawtooth :min 0.0 :max 1.0 :period 1.0}
        once (fn [m] (assoc m :loop-mode :once))]
    (doseq [[config rows] [[{:type :sine :min 0.0 :max 1.0 :period 1.0}
                            [[0 1.0 0.05] [0.25 0.5 0.05] [0.5 0.0 0.05] [0.75 0.5 0.05] [2 1.0 0.05]]]
                           [{:type :sine :min 0.0 :max 1.0 :period 1.0 :phase 0.25} [[0 0.5 0.05]]]
                           [{:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.5}
                            [[0 1.0 0.0] [0.25 1.0 0.0] [0.5 0.0 0.0] [0.75 0.0 0.0]]]
                           [{:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.25}
                            [[0 1.0 0.0] [0.1 1.0 0.0] [0.3 0.0 0.0] [0.75 0.0 0.0]]]
                           [saw [[0 1.0 0.05] [0.5 0.5 0.05]]]
                           [(once {:type :sine :min 0.0 :max 1.0 :period 1.0})
                            [[0 1.0 0.05] [0.5 0.0 0.05] [1 1.0 0.05] [5 1.0 0.05]]]
                           [(once {:type :triangle :min 0.0 :max 1.0 :period 1.0}) [[0 1.0 0.05] [1 1.0 0.05] [5 1.0 0.05]]]
                           [(once saw) [[0 1.0 0.05] [0.5 0.5 0.1] [1 0.0 0.05] [5 0.0 0.05]]]
                           [(once {:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.5})
                            [[0 1.0 0.0] [0.6 0.0 0.0] [1 0.0 0.0] [5 0.0 0.0]]]
                           [(once (assoc saw :period 2.0)) [[1 0.5 0.1] [2 0.0 0.05]]]
                           [(once (assoc saw :once-periods 3.0)) [[1 0.0 0.05] [2 0.0 0.05] [3 0.0 0.05] [5 0.0 0.05]]]
                           [(once (assoc saw :once-periods 0.5)) [[0.25 0.75 0.1] [0.5 0.5 0.1] [2 0.5 0.1]]]
                           [(once {:type :sine :min 0.0 :max 1.0 :period 1.0 :once-periods 2.0})
                            [[0 1.0 0.05] [1 1.0 0.05] [2 1.0 0.05] [5 1.0 0.05]]]]
            [beats expected tolerance] rows
            :let [v (mod/resolve-param config (make-test-context (* 500.0 beats) 120))]]
      (is (<= (Math/abs (- (double expected) (double v))) tolerance) (pr-str config beats v)))))

(deftest triangle-mod-range-test
  (testing "Triangle modulator stays within bounds"
    (let [config {:type :triangle :min 0.0 :max 1.0 :period 1.0}]
      (doseq [t (range 0 2000 50)]
        (let [value (mod/resolve-param config (make-test-context t 120))]
          (is (>= value 0.0))
          (is (<= value 1.0)))))))

(deftest seconds-time-unit-loop-mode-test
  (testing "loop-mode :seconds ignores BPM and uses real elapsed time"
    (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :time-unit :seconds}
          at (fn [bpm ctx] (mod/resolve-param config (merge {:bpm bpm} ctx)))]
      (doseq [bpm [60 120 140]]
        (is (approx= 0.5 (at bpm {:accumulated-ms 250.0
                                  :effective-beats (* 0.25 (/ bpm 60.0))}) 1e-9)
            (str "accumulated-ms at bpm " bpm)))
      (is (= (at 60 {:accumulated-ms 400.0 :effective-beats 0.4})
             (at 120 {:accumulated-ms 400.0 :effective-beats 0.8})))))
  (testing "loop-mode :beats still follows BPM"
    (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :time-unit :beats}]
      (is (not (approx= (mod/resolve-param config (make-test-context 250 60))
                        (mod/resolve-param config (make-test-context 250 120))
                        0.1))))))

(deftest ui-modulator-list-test
  (testing "the three that follow a press, under :pulse"
    (is (= #{:pulse} (set (map #(:category (reg/get-modulator %)) [:envelope :step :energy])))))
  (testing "internal modulator is still registered for keyframe evaluation"
    (is (reg/valid-modulator-type? :unified-keyframe-param))))

(deftest per-point-modulators-are-the-compiled-ones-test
  (is (= (set (keys mod-eval/modulator-compilers))
         (set (filter reg/per-point? (keys mod-eval/modulator-evaluators)))))
  (doseq [[id compile] mod-eval/modulator-compilers]
    (is (identical? compile (reg/get-compiler id)) (str id))))

(deftest decay-modulator-test
  (let [base {:type :decay :min 0.0 :max 1.0 :duration 2.0 :time-unit :beats}
        at (fn [config ctx] (mod/resolve-param config (merge {:bpm 120.0} ctx)))]
    (testing "linear decay goes max -> min over :duration beats, then holds"
      (let [config (assoc base :decay-curve :linear)]
        (is (approx= 1.0 (at config {:accumulated-beats 0.0}) 1e-9))
        (is (approx= 0.5 (at config {:accumulated-beats 1.0}) 1e-9))
        (is (approx= 0.0 (at config {:accumulated-beats 2.0}) 1e-9))
        (is (approx= 0.0 (at config {:accumulated-beats 7.5}) 1e-9) "holds at min, no per-beat ramp")))
    (testing ":exp is fast-start, :log is slow-start, both reach the end points"
      (let [mid #(at (assoc base :decay-curve %) {:accumulated-beats 1.0})]
        (is (< (mid :exp) 0.5))
        (is (> (mid :log) 0.5))
        (doseq [c [:exp :log :ease-in-out]]
          (is (approx= 1.0 (at (assoc base :decay-curve c) {:accumulated-beats 0.0}) 1e-9))
          (is (approx= 0.0 (at (assoc base :decay-curve c) {:accumulated-beats 2.0}) 1e-9)))))
    (testing ":ease-in-out leaves and lands slowly, crossing the middle at half time"
      (let [at-beat #(at (assoc base :decay-curve :ease-in-out) {:accumulated-beats %})]
        (is (approx= 0.5 (at-beat 1.0) 1e-9))
        (is (> (at-beat 0.5) 0.75))
        (is (< (at-beat 1.5) 0.25))))
    (testing ":seconds time-unit uses elapsed ms and ignores BPM"
      (let [config (assoc base :decay-curve :linear :time-unit :seconds)]
        (is (approx= 0.75 (at config {:accumulated-ms 500.0 :accumulated-beats 99.0}) 1e-9))
        (is (approx= 0.75 (at config {:accumulated-ms 500.0 :bpm 60.0}) 1e-9))))
    (testing "default curve from the registry (:exp) is applied when unset"
      (is (< (at base {:accumulated-beats 1.0}) 0.5)))))

(deftest random-mod-range-test
  (testing "Random modulator stays within bounds"
    (let [config {:type :random :min 0.0 :max 1.0 :changes-per-beat 4.0}]
      (doseq [t (range 0 2000 100)]
        (let [value (mod/resolve-param config (make-test-context t 120))]
          (is (>= value 0.0))
          (is (<= value 1.0)))))))

(deftest random-mod-deterministic-test
  (testing "Random modulator produces same value for same time"
    (let [config {:type :random :min 0.0 :max 1.0 :changes-per-beat 4.0}
          context (make-test-context 500 120)]
      (is (= (mod/resolve-param config context)
             (mod/resolve-param config context))))))

(deftest random-mod-spread-test
  (testing "consecutive random steps are well spread over [min, max]"
    (let [config {:type :random :min 2.0 :max 4.0 :period 1.0}
          ms-per-beat 500.0
          values (mapv #(mod/resolve-param config (make-test-context (* (+ % 0.5) ms-per-beat) 120))
                       (range 64))]
      (is (every? #(<= 2.0 % 4.0) values))
      (is (>= (- (apply max values) (apply min values)) (* 0.8 2.0))
          (str "random values should cover >= 80% of range, got " values))
      (is (> (count (distinct values)) 60) "consecutive steps should differ")))
  (testing "value is held within a period and changes between periods"
    (let [config {:type :random :min 0.0 :max 1.0 :period 2.0}
          at-beat #(mod/resolve-param config {:effective-beats % :bpm 120.0})]
      (is (= (at-beat 0.1) (at-beat 1.9)))
      (is (not= (at-beat 1.9) (at-beat 2.1)))))
  (testing "hash-unit stays in [0, 1)"
    (is (every? #(let [v (mod-eval/hash-unit %)] (and (>= v 0.0) (< v 1.0)))
                (concat (range -1000 1000) [Long/MIN_VALUE Long/MAX_VALUE])))))

(deftest config-requires-per-point-test
  (testing "Per-point configs are correctly flagged"
    (is (mod/config-requires-per-point? {:type :pos-x :min 0 :max 1}))
    (is (mod/config-requires-per-point? {:type :pos-y :min 0 :max 1}))
    (is (mod/config-requires-per-point? {:type :radial :min 0 :max 1}))
    (is (mod/config-requires-per-point? {:type :angle :min 0 :max 1}))
    
    (is (mod/config-requires-per-point? {:type :point-index :min 0 :max 1}))
    
    (is (not (mod/config-requires-per-point? {:type :sine :min 0 :max 1})))
    (is (not (mod/config-requires-per-point? {:type :triangle :min 0 :max 1})))
    (is (not (mod/config-requires-per-point? {:type :square :min 0 :max 1})))
    (is (not (mod/config-requires-per-point? {:type :sawtooth :min 0 :max 1})))

    (is (mod/config-requires-per-point? {:type :sine :min 0 :max 1 :spread 1.0}))
    (is (mod/config-requires-per-point? {:type :ease-in :min 0 :max 1 :spread -0.5 :across :x}))
    (is (not (mod/config-requires-per-point? {:type :sine :min 0 :max 1 :spread 0.0})))
    (is (not (mod/config-requires-per-point? {:type :sine :min 0 :max 1 :spread ##NaN})))
    (is (not (mod/config-requires-per-point? {:type :sine :min 0 :max 1 :spread "1"})))
    (is (not (mod/config-requires-per-point? {:type :sine :min 0 :max 1 :spread 1.0 :active? false})))
    (is (not (mod/config-requires-per-point? {:type :random :min 0 :max 1 :spread 1.0})))
    
    (is (not (mod/config-requires-per-point? 1.5)))
    (is (not (mod/config-requires-per-point? "test")))))

(deftest keyframe-modulator-requires-per-point-test
  (let [effect (fn [modulator]
                 {:effect-id :set-color
                  :params {:red 1.0}
                  :keyframe-modulator (merge {:keyframes [{:position 0.0 :params {:red 0.0}}
                                                          {:position 1.0 :params {:red 1.0}}]}
                                             modulator)})]
    (testing "a spatial driver needs each point's position"
      (is (true? (mod/keyframe-modulator-requires-per-point? (effect {:enabled? true :driver :pos-x})))))
    (testing "a time driver doesn't, named or by default"
      (is (false? (mod/keyframe-modulator-requires-per-point? (effect {:enabled? true :driver :time :period 1.0}))))
      (is (false? (mod/keyframe-modulator-requires-per-point? (effect {:enabled? true})))))
    (testing "nor does a switched-off modulator, or none"
      (is (not (mod/keyframe-modulator-requires-per-point? (effect {:enabled? false :driver :point-index}))))
      (is (not (mod/keyframe-modulator-requires-per-point? {:effect-id :set-color :params {:red 1.0}}))))))

(deftest position-x-mod-test
  (testing "Position X modulator maps X coordinate to range"
    (let [config {:type :pos-x :min 0.0 :max 100.0}]
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 -1.0 0.0 0 100))))
      
      (is (approx= 50.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 1.0 0.0 0 100)))))))

(deftest position-y-mod-test
  (testing "Position Y modulator maps Y coordinate to range"
    (let [config {:type :pos-y :min 0.0 :max 100.0}]
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 0.0 -1.0 0 100))))
      
      (is (approx= 50.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 0.0 1.0 0 100)))))))

(deftest position-radial-mod-test
  (testing "Position radial modulator maps distance from center to range"
    (let [config {:type :radial :min 0.0 :max 100.0}]
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 1.0 1.0 0 100)) 1.0)))))

(deftest point-index-mod-test
  (testing "Point index modulator maps point index to range"
    (let [config {:type :point-index :min 0.0 :max 100.0}]
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      (is (approx= 50.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 50 100)) 1.0))
      
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 99 100)))))))

(deftest compiled-per-point-modulators-at-their-edges-test
  (let [kfs [{:position 0.0 :params {:a -1.0}}
             {:position 0.6 :params {:a 0.8} :interpolation :exp-decay}
             {:position 0.6 :params {:a 0.2} :interpolation :step}
             {:position 1.0 :params {:a 2.0} :interpolation :exp-grow}]
        unit {:min 0.0 :max 1.0}
        wrap {:min -1.0 :max 3.0 :wrap? true}
        point-index mod-eval/compile-point-index
        keyframe (fn [driver pc]
                   (mod-eval/compile-unified-keyframe-param {:param-key :a :keyframe-mod {:driver driver :keyframes kfs}} pc nil))]
    (doseq [[what f x idx expected]
            [["point index, no points" (point-index unit 0) 0.0 0 0.0]
             ["point index, one point" (point-index unit 1) 0.0 0 0.0]
             ["point index, the last of two" (point-index unit 2) 0.0 1 1.0]
             ["wrapped point index, no points" (point-index wrap 0) 0.0 0 -1.0]
             ["wrapped point index, one point" (point-index wrap 1) 0.0 0 -1.0]
             ["wrapped point index, the last of two wraps to :min" (point-index wrap 2) 0.0 1 -1.0]
             ["keyframes by point index, no points" (keyframe :point-index 0) 0.0 0 -1.0]
             ["keyframes by point index, one point" (keyframe :point-index 1) 0.0 0 -1.0]
             ["keyframes by point index, the first of two" (keyframe :point-index 2) 0.0 0 -1.0]
             ["keyframes by point index, the last of two" (keyframe :point-index 2) 0.0 1 2.0]
             ["keyframes between the first two" (keyframe :pos-x 2) 0.0 0 0.5]
             ["two keyframes at one position: the later, a :step" (keyframe :pos-x 2) 0.2 0 0.2]
             ["after them, the :step holds" (keyframe :pos-x 2) 0.6 0 0.2]
             ["an unknown driver is at the first keyframe" (keyframe :nonesuch 2) 0.5 1 -1.0]]]
      (is (approx= expected (f x 0.0 idx) 1e-12) what))))

(deftest angle-mod-test
  (testing "Angle modulator maps point angle to range"
    (let [config {:type :angle :min 0.0 :max 360.0}]
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 1.0 0.0 0 100)) 1.0))
      
      (is (approx= 90.0 (mod/resolve-param config (make-point-context 0 120 0.0 1.0 0 100)) 1.0))
      
      (is (approx= 180.0 (mod/resolve-param config (make-point-context 0 120 -1.0 0.0 0 100)) 1.0))
      
      (is (approx= 270.0 (mod/resolve-param config (make-point-context 0 120 0.0 -1.0 0 100)) 1.0))))
  
  (testing "Angle modulator returns min when context missing"
    (let [context (make-test-context 0 120)]
      (is (= 0.0 (mod/resolve-param {:type :angle :min 0.0 :max 360.0} context))))))

(deftest per-point-modulator-without-context-test
  (testing "Per-point modulators return default when context missing"
    (let [context (make-test-context 0 120)]
      (is (= 0.0 (mod/resolve-param {:type :pos-x :min 0.0 :max 100.0} context)))
      (is (= 0.0 (mod/resolve-param {:type :pos-y :min 0.0 :max 100.0} context)))
      (is (= 0.0 (mod/resolve-param {:type :point-index :min 0.0 :max 100.0} context))))))

(deftest ease-modulators-test
  (let [ms-per-beat 500.0
        at (fn [config beats] (mod/resolve-param config (make-test-context (* beats ms-per-beat) 120)))
        ease (fn [type] {:type type :min 1.0 :max 3.0 :period 1.0})]
    (testing "each rises from Min to Max over a period, then starts again"
      (doseq [type [:ease-in :ease-out :ease-in-out]]
        (is (approx= 1.0 (at (ease type) 0.0) 1e-9) (str type " at the start"))
        (is (approx= 3.0 (at (ease type) 0.9999) 1e-2) (str type " at the end"))
        (is (approx= 1.0 (at (ease type) 2.0) 1e-9) (str type " loops"))))
    (testing "the curves match the keyframe panel's"
      (is (< (at (ease :ease-in) 0.5) 2.0) "Ease In: slow start")
      (is (> (at (ease :ease-out) 0.5) 2.0) "Ease Out: fast start")
      (is (approx= 2.0 (at (ease :ease-in-out) 0.5) 1e-9) "Ease In-Out: half way at half time")
      (is (< (at (ease :ease-in-out) 0.25) 1.5) "Ease In-Out: slow start")
      (is (> (at (ease :ease-in-out) 0.75) 2.5) "Ease In-Out: slow finish"))
    (testing "once mode rises once and holds at Max"
      (doseq [type [:ease-in :ease-out :ease-in-out]]
        (let [config (assoc (ease type) :loop-mode :once)
              once #(mod/resolve-param config (make-test-context (* % ms-per-beat) 120))]
          (is (approx= 1.0 (once 0.0) 1e-9) (str type " at the start"))
          (is (approx= 3.0 (once 1.0) 1e-9) (str type " at the end"))
          (is (approx= 3.0 (once 5.0) 1e-9) (str type " holds")))))
    (testing "Min above Max eases down"
      (is (approx= 3.0 (at {:type :ease-in-out :min 3.0 :max 1.0 :period 1.0} 0.0) 1e-9))
      (is (approx= 2.0 (at {:type :ease-in-out :min 3.0 :max 1.0 :period 1.0} 0.5) 1e-9)))))

(deftest random-once-mode-test
  (testing "Random modulator in once mode holds consistent value after one period"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :random :min 0.0 :max 1.0 :period 1.0 :loop-mode :once}
          val-after-period (mod/resolve-param config (make-test-context (* 1.5 ms-per-beat) bpm))
          val-well-after (mod/resolve-param config (make-test-context (* 5 ms-per-beat) bpm))]
      (is (>= val-after-period 0.0))
      (is (<= val-after-period 1.0))
      (is (= val-after-period val-well-after)))))

(deftest once-periods-fractional-holds-at-position-test
  (testing "Once mode with fractional periods holds at the exact final position"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)]
      (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 1.5}
            final-val (mod/resolve-param config (make-test-context (* 1.5 ms-per-beat) bpm))
            held-val (mod/resolve-param config (make-test-context (* 5 ms-per-beat) bpm))]
        (is (approx= 0.0 final-val 0.05))
        (is (approx= final-val held-val 0.01) "Should hold at exact final position"))
      
      (let [config {:type :sawtooth :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 1.25}
            final-val (mod/resolve-param config (make-test-context (* 1.25 ms-per-beat) bpm))
            held-val (mod/resolve-param config (make-test-context (* 5 ms-per-beat) bpm))]
        (is (approx= 0.75 final-val 0.1))
        (is (approx= final-val held-val 0.01) "Should hold at exact final position"))
      
      (let [config {:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.5 :loop-mode :once :once-periods 1.25}
            final-val (mod/resolve-param config (make-test-context (* 1.25 ms-per-beat) bpm))
            held-val (mod/resolve-param config (make-test-context (* 5 ms-per-beat) bpm))]
        (is (= 1.0 final-val))
        (is (= final-val held-val) "Should hold at exact final position")))))

(defn- cue-timing
  ([t0 ms bpm] (cue-timing (cue-timing/start-timing t0 0.0 {}) t0 ms bpm))
  ([timing from ms bpm]
   (reduce (fn [t now] (cue-timing/update-cue-timing t now bpm 1.0 nil))
           timing
           (concat (range from (+ from ms) 33) [(+ from ms)]))))

(defn- scaled-x
  ([x-scale t bpm] (scaled-x {:x-scale x-scale :y-scale 1.0} nil t bpm))
  ([params keyframe-mod t bpm]
   (let [ctx (cue-timing/get-cue-timing-context t bpm)
         effect (cond-> {:id :fx :effect-id :scale :enabled? true :params params}
                  keyframe-mod (assoc :keyframe-modulator keyframe-mod))]
     (get-in (effects/apply-effect-chain [[0.5 0.0 1.0 1.0 1.0]] {:effects [effect]} ctx)
             [0 0]))))

(def ^:private once-saw {:type :sawtooth :min 0.0 :max 1.0 :period 4.0 :loop-mode :once})

(deftest once-mode-progresses-in-a-grid-cue-test
  (let [t0 (System/currentTimeMillis)
        x (fn [x-scale ms] (scaled-x x-scale (cue-timing t0 ms 120.0) 120.0))]
    (testing "sawtooth over 4 beats (2 s at 120 BPM): 1 -> 0, then held"
      (is (approx= 0.5 (x once-saw 0)))
      (is (approx= 0.25 (x once-saw 1000)))
      (is (approx= 0.0 (x once-saw 2000)))
      (is (approx= 0.0 (x once-saw 3000))))
    (testing "sine: down to min half way, back to max, then held"
      (let [sine (assoc once-saw :type :sine)]
        (is (approx= 0.5 (x sine 0)))
        (is (approx= 0.0 (x sine 1000)))
        (is (approx= 0.5 (x sine 3000)))))
    (testing "square: max for the first half, then min, then held"
      (let [square (assoc once-saw :type :square :duty-cycle 0.5)]
        (is (approx= 0.5 (x square 500)))
        (is (approx= 0.0 (x square 1500)))
        (is (approx= 0.0 (x square 3000)))))
    (testing "random: steps through new values, then holds the last"
      (let [random {:type :random :min 0.0 :max 1.0 :period 4.0 :changes-per-beat 4.0 :loop-mode :once}]
        (is (not= (x random 250) (x random 1250)))
        (is (= (x random 3000) (x random 5000)))))
    (testing "a time-driven keyframe modulator in once mode"
      (let [kf-mod {:enabled? true :period 4.0 :loop-mode :once
                    :keyframes [{:position 0.0 :params {:x-scale 0.0}}
                                {:position 1.0 :params {:x-scale 1.0}}]}
            kx (fn [ms] (scaled-x {:x-scale 1.0 :y-scale 1.0} kf-mod (cue-timing t0 ms 120.0) 120.0))]
        (is (approx= 0.125 (kx 500)) "a quarter of the way: x-scale 0.25")
        (is (approx= 0.375 (kx 1500)) "three quarters: x-scale 0.75")))))

(deftest once-mode-restarts-on-retrigger-test
  (let [t0 (System/currentTimeMillis)
        played (cue-timing t0 1000 120.0)
        retriggered (cue-timing/reset-cue-timing played)]
    (is (approx= 0.25 (scaled-x once-saw played 120.0)))
    (is (approx= 0.5 (scaled-x once-saw retriggered 120.0)) "back at the start")
    (is (approx= 0.375 (scaled-x once-saw (cue-timing retriggered (+ t0 1000) 500 120.0) 120.0))
        "and running again")))

(deftest beats-once-mode-ignores-tempo-changes-test
  (let [t0 (System/currentTimeMillis)
        two-beats (cue-timing t0 1000 120.0)]
    (is (approx= (scaled-x once-saw two-beats 120.0) (scaled-x once-saw two-beats 60.0))
        "a tempo change doesn't move it: 2 beats played are 2 beats")
    (is (approx= 0.125 (scaled-x once-saw (cue-timing two-beats (+ t0 1000) 1000 60.0) 60.0))
        "1 s more at 60 BPM is 1 beat more: 3 of 4")))

(deftest seconds-once-mode-uses-elapsed-ms-test
  (let [t0 (System/currentTimeMillis)
        saw (assoc once-saw :time-unit :seconds :period 2.0)]
    (is (approx= 0.375 (scaled-x saw (cue-timing t0 500 120.0) 120.0)) "500 ms of 2 s")
    (is (approx= 0.375 (scaled-x saw (cue-timing t0 500 60.0) 60.0)) "whatever the tempo")))

(deftest find-surrounding-keyframes-test
  (testing "Finding surrounding keyframes"
    (let [keyframes [{:position 0.0 :params {:x 0}}
                     {:position 0.25 :params {:x 25}}
                     {:position 0.5 :params {:x 50}}
                     {:position 0.75 :params {:x 75}}]]
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.25)]
        (is (= 0.0 (:position before)))
        (is (= 0.25 (:position after))))
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.3)]
        (is (= 0.25 (:position before)))
        (is (= 0.5 (:position after))))
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.1)]
        (is (= 0.0 (:position before)))
        (is (= 0.25 (:position after))))
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.9)]
        (is (= 0.75 (:position before)))
        (is (= 0.0 (:position after))))))
  
  (testing "Single keyframe"
    (let [keyframes [{:position 0.5 :params {:x 50}}]
          [before after] (kf/find-surrounding-keyframes keyframes 0.3)]
      (is (= 0.5 (:position before)))
      (is (= 0.5 (:position after))))))

(deftest calculate-interp-factor-test
  (testing "Interpolation factor calculation"
    (let [kf1 {:position 0.0 :params {}}
          kf2 {:position 1.0 :params {}}]
      (is (approx= 0.0 (kf/calculate-interp-factor kf1 kf2 0.0) 0.01))
      (is (approx= 0.5 (kf/calculate-interp-factor kf1 kf2 0.5) 0.01))
      (is (approx= 0.9 (kf/calculate-interp-factor kf1 kf2 0.9) 0.01))))
  
  (testing "Partial range"
    (let [kf1 {:position 0.25 :params {}}
          kf2 {:position 0.75 :params {}}]
      (is (approx= 0.0 (kf/calculate-interp-factor kf1 kf2 0.25) 0.01))
      (is (approx= 0.5 (kf/calculate-interp-factor kf1 kf2 0.5) 0.01))
      (is (approx= 1.0 (kf/calculate-interp-factor kf1 kf2 0.75) 0.01))))
  
  (testing "Wrap-around case"
    (let [kf1 {:position 0.75 :params {}}
          kf2 {:position 0.25 :params {}}]
      (is (approx= 0.25 (kf/calculate-interp-factor kf1 kf2 0.875) 0.01))
      (is (approx= 0.75 (kf/calculate-interp-factor kf1 kf2 0.125) 0.01))))
  
  (testing "Same position keyframes"
    (let [kf1 {:position 0.5 :params {}}
          kf2 {:position 0.5 :params {}}]
      (is (= 0.0 (kf/calculate-interp-factor kf1 kf2 0.5))))))

(deftest interpolate-params-test
  (testing "Linear interpolation of numeric params"
    (let [p1 {:scale 1.0 :hue 0.0 :amount 100.0}
          p2 {:scale 2.0 :hue 360.0 :amount 200.0}]
      (let [result (interp/interpolate-params p1 p2 0.0)]
        (is (approx= 1.0 (:scale result)))
        (is (approx= 0.0 (:hue result)))
        (is (approx= 100.0 (:amount result))))
      (let [result (interp/interpolate-params p1 p2 0.5)]
        (is (approx= 1.5 (:scale result)))
        (is (approx= 180.0 (:hue result)))
        (is (approx= 150.0 (:amount result))))
      (let [result (interp/interpolate-params p1 p2 1.0)]
        (is (approx= 2.0 (:scale result)))
        (is (approx= 360.0 (:hue result)))
        (is (approx= 200.0 (:amount result))))))
  
  (testing "Non-numeric params use first value"
    (let [p1 {:mode :linear :name "first"}
          p2 {:mode :radial :name "second"}
          result (interp/interpolate-params p1 p2 0.5)]
      (is (= :linear (:mode result)))
      (is (= "first" (:name result)))))
  
  (testing "Missing keys in second map"
    (let [p1 {:scale 1.0 :extra 10.0}
          p2 {:scale 2.0}
          result (interp/interpolate-params p1 p2 0.5)]
      (is (approx= 1.5 (:scale result)))
      (is (approx= 10.0 (:extra result))))))

(deftest eval-keyframe-basic-test
  (testing "Basic keyframe evaluation"
    (let [config {:keyframes [{:position 0.0 :params {:scale 1.0}}
                              {:position 0.5 :params {:scale 2.0}}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)]
      (let [ctx (make-test-context 0 bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 1.0 (:scale result) 0.1)))
      (let [ctx (make-test-context (* 0.25 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 1.5 (:scale result) 0.1)))
      (let [ctx (make-test-context (* 0.5 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 2.0 (:scale result) 0.1))))))

(deftest eval-keyframe-multiple-keyframes-test
  (testing "Multiple keyframes evaluation"
    (let [config {:keyframes [{:position 0.0 :params {:x 0.0 :y 0.0}}
                              {:position 0.25 :params {:x 100.0 :y 50.0}}
                              {:position 0.5 :params {:x 200.0 :y 100.0}}
                              {:position 0.75 :params {:x 100.0 :y 50.0}}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)]
      (let [ctx (make-test-context (* 0.25 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 100.0 (:x result) 1.0))
        (is (approx= 50.0 (:y result) 1.0)))
      (let [ctx (make-test-context (* 0.375 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 150.0 (:x result) 5.0))
        (is (approx= 75.0 (:y result) 5.0))))))

(deftest eval-keyframe-period-test
  (testing "Keyframe period affects cycle speed"
    (let [config-1beat {:keyframes [{:position 0.0 :params {:scale 1.0}}
                                    {:position 0.5 :params {:scale 2.0}}]
                        :period 1.0
                        :time-unit :beats}
          config-2beat {:keyframes [{:position 0.0 :params {:scale 1.0}}
                                    {:position 0.5 :params {:scale 2.0}}]
                        :period 2.0
                        :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result-1 (kf/eval-keyframe config-1beat ctx)
          result-2 (kf/eval-keyframe config-2beat ctx)]
      (is (approx= 2.0 (:scale result-1) 0.1))
      (is (approx= 1.5 (:scale result-2) 0.1)))))

(deftest eval-keyframe-loop-mode-test
  (testing "Keyframe loop mode vs once mode"
    (let [config-loop {:keyframes [{:position 0.0 :params {:scale 0.0}}
                                   {:position 0.5 :params {:scale 1.0}}]
                       :period 1.0
                       :loop-mode :loop
                       :time-unit :beats}
          config-once {:keyframes [{:position 0.0 :params {:scale 0.0}}
                                   {:position 0.5 :params {:scale 1.0}}]
                       :period 1.0
                       :loop-mode :once
                       :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)]
      (let [ctx (make-test-context (* 1.25 ms-per-beat) bpm)
            result-loop (kf/eval-keyframe config-loop ctx)]
        (is (approx= 0.5 (:scale result-loop) 0.1)))
      (let [ctx-once (make-test-context (* 0.5 ms-per-beat) bpm)
            result-once (kf/eval-keyframe config-once ctx-once)]
        (is (approx= 1.0 (:scale result-once) 0.1))))))

(deftest eval-keyframe-empty-keyframes-test
  (testing "Empty keyframes returns nil"
    (let [config {:keyframes [] :period 1.0}
          ctx (make-test-context 0 120)]
      (is (nil? (kf/eval-keyframe config ctx))))))

(deftest eval-keyframe-wrap-around-test
  (testing "Keyframe interpolation wraps around at period boundary"
    (let [config {:keyframes [{:position 0.0 :params {:scale 1.0}}
                              {:position 0.5 :params {:scale 2.0}}]
                  :period 1.0
                  :loop-mode :loop
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.75 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      (is (approx= 1.5 (:scale result) 0.1)))))

(deftest eval-keyframe-interpolation-modes-test
  (testing "Linear interpolation (default)"
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :linear}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      (is (approx= 0.5 (:scale result) 0.05))))
  
  (testing "Exp-decay interpolation (ease out - fast start)"
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :exp-decay}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      (is (> (:scale result) 0.6) "Exp-decay should be past midpoint at t=0.5")))
  
  (testing "Exp-grow interpolation (ease in - slow start)"
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :exp-grow}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      (is (< (:scale result) 0.4) "Exp-grow should be before midpoint at t=0.5")))
  
  (testing "Step interpolation (hold until next)"
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :step}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)]
      (let [ctx (make-test-context (* 0.25 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 0.0 (:scale result) 0.05) "Step should hold at first value"))
      (let [ctx (make-test-context (* 0.75 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 0.0 (:scale result) 0.05) "Step should still hold at first value"))
      (let [ctx (make-test-context (* 0.99 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 0.0 (:scale result) 0.1) "Step should hold until t=1")))))

(deftest eval-keyframe-backward-compatibility-test
  (testing "Keyframes without :interpolation key default to linear"
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0}}
                              {:position 1.0 :params {:scale 1.0}}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      (is (approx= 0.5 (:scale result) 0.05)))))

(deftest eval-keyframe-wrap-around-interpolation-test
  (testing "Interpolation mode applies correctly at period boundary (wrap-around)"
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :linear}
                              {:position 0.5 :params {:scale 1.0} :interpolation :step}]
                  :period 1.0
                  :loop-mode :loop
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.75 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      (is (approx= 1.0 (:scale result) 0.05) "Step interpolation should hold during wrap-around"))))

(deftest midi-modulator-evaluation-test
  (testing "MIDI CC modulator evaluation with normalized input values"
    (let [eval-midi (get mod-eval/modulator-evaluators :midi)
          config {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0}]
      (is (approx= 10.0 (eval-midi config {:input-values {[:midi 0 1] 0.0}})))
      (is (approx= 30.0 (eval-midi config {:input-values {[:midi 0 1] 0.5}})))
      (is (approx= 50.0 (eval-midi config {:input-values {[:midi 0 1] 1.0}})))
      (is (approx= 10.0 (eval-midi config {:input-values {}})))
      (is (approx= 10.0 (eval-midi config {})))

      (let [config-ch1 {:type :midi :channel 1 :cc 1 :min 10.0 :max 50.0}]
        (is (approx= 50.0 (eval-midi config-ch1 {:input-values {[:midi 0 1] 1.0}})))
        (is (approx= 10.0 (eval-midi config-ch1 {:input-values {[:midi 1 1] 1.0}})) "MIDI channel 2 is another channel")))))

(deftest midi-channel-is-the-editors-channel-test
  (let [eval-midi (get mod-eval/modulator-evaluators :midi)
        cc (fn [channel] {:type :midi :channel channel :cc 7 :min 0.0 :max 1.0})]
    (doseq [[channel input why]
            [[1 {[:midi 0 7] 0.8} "review 03 #5: Channel 1 follows MIDI channel 1"]
             [2 {[:midi 1 7] 0.8 [:midi 2 7] 0.3} "Channel 2 follows MIDI channel 2, not 3"]
             [16 {[:midi 15 7] 0.8} "Channel 16 follows MIDI channel 16"]
             [1 {[:midi 0 7] 0.8 [:midi 1 7] 0.3} "Channel 1 follows MIDI channel 1, not 2"]
             [0 {[:midi 0 7] 0.8} "a hand-made :channel 0 reads MIDI channel 1"]]]
      (is (approx= 0.8 (eval-midi (cc channel) {:input-values input}) 1e-9) why))
    (testing "nothing on its own channel: its :min, whatever another channel sends"
      (is (approx= 0.0 (eval-midi (cc 2) {:input-values {[:midi 2 7] 0.8 [:midi 0 7] 0.8}}) 1e-9))
      (is (approx= 0.0 (eval-midi (cc 16) {:input-values {[:midi 16 7] 0.8}}) 1e-9)))))

(deftest osc-modulator-evaluation-test
  (testing "OSC modulator evaluation with path and channel/control routing"
    (let [eval-osc (get mod-eval/modulator-evaluators :osc)
          config {:type :osc :path "/fader1" :min -1.0 :max 1.0}]
      (is (approx= -1.0 (eval-osc config {:input-values {[:osc "/fader1"] 0.0}})))
      (is (approx= 0.0 (eval-osc config {:input-values {[:osc "/fader1"] 0.5}})))
      (is (approx= 1.0 (eval-osc config {:input-values {[:osc "/fader1"] 1.0}})))
      (is (approx= -1.0 (eval-osc config {:input-values {}})))
      (is (approx= -1.0 (eval-osc config {})))

      (let [config-ctrl {:type :osc :channel 0 :control 5 :min 0.0 :max 100.0}]
        (is (approx= 75.0 (eval-osc config-ctrl {:input-values {[:osc 0 5] 0.75}})))))))

(deftest resolve-param-modulation-test
  (testing "Static numeric values pass through unchanged"
    (let [ctx (mod/make-context {})]
      (is (= 42.0 (mod/resolve-param 42.0 ctx)))
      (is (= 0 (mod/resolve-param 0 ctx)))))

  (testing "Inactive modulators return static :value or midpoint without evaluating context"
    (let [ctx (mod/make-context {:input-values {[:midi 0 1] 1.0}})
          config-with-val {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? false :value 25.0}
          config-without-val {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? false}]
      (is (= 25.0 (mod/resolve-param config-with-val ctx)))
      (is (approx= 30.0 (mod/resolve-param config-without-val ctx)))))

  (testing "Active modulators resolve according to context input-values"
    (let [ctx (mod/make-context {:input-values {[:midi 0 1] 0.5
                                                [:osc "/fader1"] 0.8}})
          midi-config {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? true}
          osc-config {:type :osc :path "/fader1" :min 0.0 :max 10.0 :active? true}]
      (is (approx= 30.0 (mod/resolve-param midi-config ctx)))
      (is (approx= 8.0 (mod/resolve-param osc-config ctx))))))

(deftest param-resolver-fn-test
  (testing "effects/make-param-resolver returns a constant fn for static & global modulators"
    (let [resolver (effects/make-param-resolver :amount {:amount 5.0} 0 120 {})]
      (is (= 5.0 (resolver 0.0 0.0 0)))
      (is (= 5.0 (resolver 1.0 1.0 99))))

    (let [params {:amount {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0}}
          ctx {:timing-ctx {:input-values {[:midi 0 1] 0.5}}}
          resolver (effects/make-param-resolver :amount params 0 120 ctx)]
      (is (approx= 30.0 (resolver 0.1 0.2 0)))
      (is (approx= 30.0 (resolver 0.9 0.9 99))))

    (let [params {:amount {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? false :value 15.0}}
          ctx {:timing-ctx {:input-values {[:midi 0 1] 1.0}}}
          resolver (effects/make-param-resolver :amount params 0 120 ctx)]
      (is (= 15.0 (resolver 0.0 0.0 0)))
      (is (= 15.0 (resolver 1.0 1.0 10))))))

(defn- with-press
  [ctx source beats & {:keys [count] :or {count 1}}]
  (assoc-in ctx [:pulses source] {:count count :beats beats :ms (* 500.0 beats) :held? false
                                  :since-release beats :recent [beats]}))

(def ^:private cue-ctx
  (cue-timing/get-cue-timing-context {:accumulated-beats 9.0 :accumulated-ms 4500.0 :phase-offset 0.0} 120.0))

(defn- at [cfg ctx] (mod/resolve-param cfg (mod/make-context ctx)))

(deftest make-context-carries-pulses-test
  (testing "probe v13 turned around: a :pulses key on a timing context reaches every modulator"
    (let [ctx (-> cue-ctx (assoc :input-values {[:midi 0 1] 0.5}) (with-press :hit 0.5 :count 3))
          pulses (:pulses ctx)]
      (is (= pulses (:pulses (mod/make-context ctx))))
      (is (= pulses (:pulses (mod/make-base-context ctx))))
      (is (= pulses (:pulses (mod/with-point-context (mod/make-base-context ctx) 0.1 0.2 3))))
      (is (= pulses (:pulses (playback/clip-timing-ctx ctx {:timeline/start 1.0} 120.0))))
      (is (nil? (:pulses (mod/make-context cue-ctx))) "none without")
      (testing "through an effect chain"
        (let [chain {:effects [{:id :fx :effect-id :scale :enabled? true
                                :params {:x-scale {:type :envelope :source :hit :min 1.0 :max 3.0 :attack 0.0
                                                   :release 1.0 :curve :linear :hold? false}}}]}]
          (is (approx= 1.0 (ffirst (effects/apply-effect-chain [[0.5 0.0 1.0 1.0 1.0]] chain ctx)) 1e-9)
              "half a beat into a one-beat release from 3x: 2x"))))))

(deftest restart-on-once-and-decay-test
  (let [swing {:type :triangle :min 0.0 :max 30.0 :period 1.0 :phase 0.5 :loop-mode :once :restart-on :hit}]
    (testing "a Triangle once restarts on each HIT"
      (is (approx= 30.0 (at (dissoc swing :restart-on) (assoc cue-ctx :accumulated-beats 0.5 :effective-beats 0.5)) 1e-9)
          "today: it swings once when its cue starts")
      (is (approx= 0.0 (at swing cue-ctx) 1e-9) "no HIT yet: at rest, though its cue is 9 beats in")
      (is (approx= 30.0 (at swing (with-press cue-ctx :hit 0.5)) 1e-9) "half a beat after a HIT: the top of the swing")
      (is (approx= 0.0 (at swing (with-press cue-ctx :hit 1.0)) 1e-9) "a beat after it: at rest again"))
    (testing "probe v15 turned around: a Decay on an effects-grid cell fires on each HIT"
      (let [decay {:type :decay :min 1.0 :max 1.5 :duration 1.0 :time-unit :beats :decay-curve :exp}
            grid (cue-timing/get-global-timing-context (assoc (cue-timing/reset-global-clock {}) :accumulated-beats 8.0
                                                         :accumulated-ms 4000.0 :effective-beats 8.0)
                                                  120.0)
            on-hit (assoc decay :restart-on :hit)]
        (is (approx= 1.0 (at decay grid) 1e-9) "8 beats into the clock: done, for ever")
        (is (approx= 1.0 (at on-hit grid) 1e-9) "no HIT yet: at rest")
        (is (approx= 1.5 (at on-hit (with-press grid :hit 0.0)) 1e-9) "at the press: the top")
        (is (approx= 1.038 (at on-hit (with-press grid :hit 0.5)) 5e-4))
        (is (approx= 1.0 (at on-hit (with-press grid :hit 1.0)) 1e-9))))))

(deftest restart-on-loop-resets-the-phase-test
  (let [sweep {:type :sine :min 0.0 :max 1.0 :period 4.0 :restart-on :hit}]
    (is (= (at (dissoc sweep :restart-on) cue-ctx) (at sweep cue-ctx)) "no HIT yet: it runs as it would")
    (is (approx= 1.0 (at sweep (with-press cue-ctx :hit 0.0)) 1e-9) "each HIT starts the sweep again, at its top")
    (is (approx= 0.5 (at sweep (with-press cue-ctx :hit 1.0)) 1e-9) "a beat later: phase 0.25")
    (testing "the Strobe template's square: its first flash starts on the press"
      (let [strobe {:type :square :min 0.0 :max 1.0 :period 0.125 :duty-cycle 0.5 :restart-on :flash}]
        (is (= [1.0 0.0 1.0] (mapv #(at strobe (with-press cue-ctx :flash %)) [0.0 0.07 0.13])))))))

(deftest restart-on-random-gives-a-new-value-per-press-test
  (let [cfg {:type :random :min 0.0 :max 1.0 :period 1.0 :time-unit :beats :loop-mode :once :once-periods 1.0}
        restarted (cue-timing/get-cue-timing-context {:accumulated-beats 0.0 :accumulated-ms 0.0 :phase-offset 0.0} 120.0)]
    (testing "probe v16: today every restart of a once-mode random lands on the same value"
      (is (= 1 (count (set (repeatedly 5 #(at cfg restarted)))))))
    (testing "with Restart on, a different value after each press"
      (let [presses #(mapv (fn [n] (at (assoc cfg :restart-on :hit) (with-press cue-ctx :hit 0.0 :count n))) (range 1 6))
            vals (presses)]
        (is (= 5 (count (set vals))))
        (is (every? #(<= 0.0 % 1.0) vals))
        (is (= vals (presses)) "invariant 8: the same press count, the same value")))))

(deftest restart-on-own-is-unchanged-test
  (testing "invariant 3: a saved modulator without :restart-on, or with :own, evaluates exactly as before"
    (let [pressed (-> cue-ctx (with-press :hit 0.25) (with-press :vibe 1.5))]
      (doseq [cfg [{:type :sine :min 0.0 :max 1.0 :period 3.0}
                   {:type :triangle :min -1.0 :max 1.0 :period 2.0 :loop-mode :once}
                   {:type :sawtooth :min 0.0 :max 5.0 :period 4.0}
                   {:type :square :min 0.0 :max 1.0 :period 0.5 :duty-cycle 0.3}
                   {:type :random :min 0.0 :max 1.0 :period 0.5}
                   {:type :random :min 0.0 :max 1.0 :period 4.0 :loop-mode :once}
                   {:type :decay :min 1.0 :max 2.0 :duration 16.0}]]
        (let [before (at cfg cue-ctx)]
          (is (= before (at cfg pressed)) (str (:type cfg) ": presses don't move it"))
          (is (= before (at (assoc cfg :restart-on :own) pressed)) (str (:type cfg) " with :own")))))))

(deftest macro-reads-its-slot-test
  (let [master {:type :macro :slot :slider-1 :min 0.0 :max 1.0 :default 1.0}
        eval-macro (get mod-eval/modulator-evaluators :macro)]
    (is (= 0.25 (eval-macro master {:input-values {[:macro :slider-1] 0.25}})))
    (is (= 0.25 (at master {:input-values {[:macro :slider-1] 0.25}})) "through resolve-param, as an effect resolves it")
    (is (= 0.0 (at master {:input-values {[:macro :slider-1] 0.0}})) "at 0 the show is dark")
    (is (= 1.0 (at master {:input-values {[:macro :slider-2] 0.25}})) "the other fader's value isn't its own")
    (is (= 1.0 (at master {:input-values {[:midi 0 1] 0.25}})) "nor the control's: only what the mapper writes for the slot")
    (testing "min + v·(max − min)"
      (is (approx= 90.0 (at {:type :macro :slot :slider-2 :min -180.0 :max 180.0 :default 0.5}
                            {:input-values {[:macro :slider-2] 0.75}})
                   1e-9)))))

(deftest macro-default-when-unseen-test
  (testing "R-6: a fader nobody moved reads 0.0 in the store (probe v9), so until it moves the Fader sits at :default"
    (is (= 1.0 (at {:type :macro :slot :slider-1 :min 0.0 :max 1.0 :default 1.0} {:input-values {}})) "unseen: full")
    (is (= 1.0 (at {:type :macro :slot :slider-2 :min 0.5 :max 1.5 :default 0.5} {:input-values {}})) "neutral until moved")
    (is (= 0.0 (at {:type :macro :slot :slider-2 :min 0.0 :max 1.0} {:input-values {}})) "no :default: 0.0")
    (is (= 1.0 (at {:type :macro :slot :slider-1 :min 0.0 :max 1.0 :default 1.0} {})) "no input values at all")))

(deftest saved-nil-param-plays-as-the-registry-default-test
  (testing "M1: a saved :cc nil is the editor's CC 1, not CC 0"
    (is (approx= 0.8 (at {:type :midi :channel 1 :cc nil :min 0.0 :max 1.0}
                         {:input-values {[:midi 0 1] 0.8 [:midi 0 0] 0.2}})
                 1e-9)))
  (testing "any nil param reads its registry default, as a missing one does"
    (doseq [[cfg why] [[{:type :sine :min nil :max 1.0 :period nil} "sine"]
                       [{:type :decay :min 0.0 :max 1.0 :duration nil :decay-curve nil} "decay"]
                       [{:type :envelope :source nil :min 0.0 :max 1.0 :release nil} "envelope"]
                       [{:type :macro :slot :slider-1 :min 0.0 :max 1.0 :default nil} "macro"]
                       [{:type :pos-x :min nil :max 2.0} "pos-x"]]]
      (is (= (at (into {} (remove (comp nil? val)) cfg) cue-ctx) (at cfg cue-ctx)) why))))

(deftest macro-is-registered-and-listed-test
  (let [{:keys [name category per-point? retrigger?]} (reg/get-modulator :macro)
        params (into {} (map (juxt :key identity)) (reg/get-params :macro))]
    (is (= ["Fader" :external false false] [name category per-point? retrigger?]))
    (is (= [:slider-1 :slider-2] (get-in params [:slot :choices])))
    (is (= :slider-1 (get-in params [:slot :default])))
    (is (= [0.0 1.0 0.0] ((juxt :min :max :default) (:default params))) "where it sits until moved, on the fader's 0..1")
    (is (= [:slot :min :max :default] (mapv :key (reg/get-params :macro))))))

(deftest zone-step-is-a-source-test
  (doseq [type [:envelope :step :energy]]
    (let [{:keys [choices labels]} (some #(when (= :source (:key %)) %) (reg/get-params type))]
      (is (= [:hit :accent :flash :vibe :any :cue :zone-step] choices) (str type "'s Follows"))
      (is (= "Zone step key" (get labels :zone-step)))))
  (doseq [type [:sine :square :triangle :sawtooth :random :decay]]
    (let [{:keys [choices labels]} (some #(when (= :restart-on (:key %)) %) (reg/get-params type))]
      (is (= [:own :hit :accent :flash :vibe :any :cue :zone-step] choices) (str type "'s Restart on"))
      (is (= "Zone step key" (get labels :zone-step)))))
  (testing "a Step following it steps on each of its presses"
    (is (= 2.0 (mod/resolve-param {:type :step :active? true :source :zone-step :min 0.0 :max 3.0 :steps 4}
                                  (mod/make-context {:time-ms 0.0 :bpm 120.0 :pulses {:zone-step {:count 2 :beats 0.1}}}))))))

(deftest within-keeps-a-number-inside-its-range-test
  (is (= [5.0 -5.0 2.5] (mapv #(mod/within % -5.0 5.0) [7.5 -7.5 2.5])) "an end, as a double; inside, as it is")
  (is (= 3 (mod/within 3 0.0 5.0)) "inside, a long is left a long")
  (testing "a range with one side"
    (is (= [-100.0 5.0] (mapv #(mod/within % nil 5.0) [-100.0 7.5])) "no min")
    (is (= [100.0 -5.0] (mapv #(mod/within % -5.0 nil) [100.0 -7.5])) "no max")
    (is (= 42.0 (mod/within 42.0 nil nil)) "neither"))
  (testing "what isn't a number passes through"
    (is (Double/isNaN (double (mod/within ##NaN -5.0 5.0))) "NaN: the sanitiser drops a point it reaches")
    (is (= [:chase nil "8"] (mapv #(mod/within % -5.0 5.0) [:chase nil "8"])))))

(deftest a-bounded-modulator-is-clamped-wherever-it-is-evaluated-test
  (let [ctx (mod/make-context {:time-ms 0.0 :bpm 120.0 :input-values {[:midi 0 7] 1.0}})
        cc (fn [hi] {:type :midi :channel 1 :cc 7 :min 0.0 :max hi})]
    (is (= 10.0 (mod/evaluate-modulator (cc 10.0) ctx)) "unbound, as it gives")
    (is (= 5.0 (mod/evaluate-modulator (mod/bounded (cc 10.0) nil 5.0) ctx)))
    (is (= 5.0 (mod/resolve-param (mod/bounded (assoc (cc 10.0) :active? false :value 8.0) 0.0 5.0) ctx))
        "a switched-off one's value too")
    (is (= 5.0 ((mod/compile-per-point-modulator (mod/bounded {:type :pos-x :min 0.0 :max 10.0} 0.0 5.0) 1 nil) 0.5 0.0 0))
        "compiled per point: pos-x 7.5 at x 0.5")))

(deftest defaults-are-cached-when-a-modulator-registers-test
  (let [sine (reg/get-modulator :sine)
        defaults (fn [params] (into {} (keep #(when (some? (:default %)) [(:key %) (:default %)])) params))]
    (try
      (is (= (defaults (:params sine)) (reg/get-defaults :sine)))
      (is (seq (reg/get-defaults :sine)))
      (reg/register-modulator! (update sine :params conj {:key :hr-a-extra :default 3.0}))
      (is (= 3.0 (:hr-a-extra (reg/get-defaults :sine))) "registered again: the new defaults")
      (is (= (reg/get-modulator :sine) (update sine :params conj {:key :hr-a-extra :default 3.0}))
          "the cache isn't part of the registration")
      (is (nil? (meta (:sine (:modulators (registries/descriptors))))) "nor published")
      (is (nil? (reg/get-defaults :no-such-type)))
      (finally
        (reg/register-modulator! sine)))))

(deftest compiled-spatial-keyframes-at-a-nan-position-test
  (let [cfg {:param-key :a :keyframe-mod {:driver :pos-x
                                          :keyframes [{:position 0.0 :params {:a 0.0}}
                                                      {:position 0.5 :params {:a 1.0}}
                                                      {:position 1.0 :params {:a 0.5}}]}}
        f (mod-eval/compile-unified-keyframe-param cfg 10 nil)]
    (is (== 1.0 (f 0.0 0.0 0)) "x 0 is position 0.5")
    (is (== 0.75 (f 0.5 0.0 0)) "between the last two")
    (is (Double/isNaN (f ##NaN 0.0 0)) "a NaN position reads between the last keyframe and the first, and stays NaN")))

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
  (is (stm-close? [1.0 0.5 0.0] (stm-values (assoc stm-spread-sine :spread 0.5 :across :y) [[0.3 -1.0] [0.3 0.0] [0.3 1.0]] 0.0)))
  (testing "each place reads as its per-point modulator from 0 to 1"
    (doseq [[across type] [[:points :point-index] [:x :pos-x] [:y :pos-y] [:radius :radial] [:angle :angle]]
            [i [x y]] (map-indexed vector [[0.3 -0.8] [-0.5 0.5] [0.9 0.1] [-0.2 -0.7]])]
      (let [pos ((mod-eval/position-fn across 4) x y i)
            place ((mod/compile-per-point-modulator {:type type :min 0.0 :max 1.0 :normalize? true} 4 nil) x y i)]
        (is (approx= place pos 1e-12) (pr-str across x y))))))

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
               {:type :sine :min 0.0 :max 2.0 :period 1.0}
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
    (is (not (mod/spreads? (assoc stm-spread-sine :spread {:type :sine :min 0.0 :max 1.0}))) "a wave there is no knob")
    (is (not (mod/spreads? (assoc knobbed :active? false))))
    (let [f (mod/compile-per-point-modulator knobbed 5 (mod/make-base-context (assoc (stm-timing 0.0) :input-values {[:midi 0 5] 0.5})))]
      (is (stm-close? [1.0 0.5 0.0 0.5 1.0] (mapv (fn [i [x y]] (f x y i)) (range) stm-line))
          "compiled from the raw config, the knob read once: Spread 1"))))
