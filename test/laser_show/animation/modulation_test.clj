(ns laser-show.animation.modulation-test
  "Tests for the parameter modulation system."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.animation.cue-timing :as ct]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.interpolation :as interp]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-evaluators :as mod-eval]
            [laser-show.animation.modulator-registry :as mod-reg]
            [laser-show.animation.registries :as registries]
            [laser-show.timeline.playback :as playback]))


;; Helper Functions


(defn approx=
  "Check if two numbers are approximately equal within tolerance."
  ([a b] (approx= a b 0.01))
  ([a b tolerance]
   (< (Math/abs (- a b)) tolerance)))

(defn make-test-context
  "Create a test modulation context."
  [time-ms bpm]
  {:time-ms time-ms :bpm bpm :midi-state {} :osc-state {}})

(defn make-point-context
  "Create a test context with per-point data."
  [time-ms bpm x y point-index point-count]
  {:time-ms time-ms
   :bpm bpm
   :x x
   :y y
   :point-index point-index
   :point-count point-count
   :midi-state {}
   :osc-state {}})


;; Basic Resolution Tests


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
      ;; Sine at phase 0 with min=0 max=2 starts at max
      (is (approx= 2.0 (:modulated resolved) 0.1)))))


;; Sine Wave Modulator Tests


(deftest sine-mod-range-test
  (testing "Sine modulator stays within min/max bounds"
    (let [config {:type :sine :min 0.5 :max 1.5 :period 1.0}]
      (doseq [t (range 0 2000 50)]
        (let [value (mod/resolve-param config (make-test-context t 120))]
          (is (>= value 0.5) (str "Value " value " below min at t=" t))
          (is (<= value 1.5) (str "Value " value " above max at t=" t)))))))

(deftest sine-mod-period-test
  (testing "Sine modulator completes one cycle per beat"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)  ; 500ms
          config {:type :sine :min 0.0 :max 1.0 :period 1.0}]
      ;; At phase 0, sine starts at peak (uses cosine for intuitive visual behavior)
      (is (approx= 1.0 (mod/resolve-param config (make-test-context 0 bpm)) 0.05))
      ;; At phase 0.25 (1/4 beat), sine should be at midpoint
      (is (approx= 0.5 (mod/resolve-param config (make-test-context (* 0.25 ms-per-beat) bpm)) 0.05))
      ;; At phase 0.5 (1/2 beat), sine is at min
      (is (approx= 0.0 (mod/resolve-param config (make-test-context (* 0.5 ms-per-beat) bpm)) 0.05))
      ;; At phase 0.75 (3/4 beat), sine should be back at midpoint
      (is (approx= 0.5 (mod/resolve-param config (make-test-context (* 0.75 ms-per-beat) bpm)) 0.05)))))

(deftest sine-mod-period-speed-test
  (testing "Period controls cycle speed"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config-1beat {:type :sine :min 0.0 :max 1.0 :period 1.0}      ; 1 beat period
          config-half-beat {:type :sine :min 0.0 :max 1.0 :period 0.5}  ; 0.5 beat period (faster)
          val-1-half (mod/resolve-param config-1beat (make-test-context (* 0.5 ms-per-beat) bpm))
          val-half-quarter (mod/resolve-param config-half-beat (make-test-context (* 0.25 ms-per-beat) bpm))]
      ;; At quarter beat with 0.5 period, should be same as half beat with 1.0 period
      (is (approx= val-1-half val-half-quarter 0.05)))))

(deftest sine-mod-phase-offset-test
  (testing "Phase offset shifts the waveform"
    (let [bpm 120
          config-no-offset {:type :sine :min 0.0 :max 1.0 :period 1.0 :phase 0.0}
          config-quarter-offset {:type :sine :min 0.0 :max 1.0 :period 1.0 :phase 0.25}]
      ;; With no offset at t=0, should be at peak (1.0)
      (is (approx= 1.0 (mod/resolve-param config-no-offset (make-test-context 0 bpm)) 0.05))
      ;; With 0.25 phase offset at t=0, should be at midpoint descending (like 0.25 phase without offset)
      (is (approx= 0.5 (mod/resolve-param config-quarter-offset (make-test-context 0 bpm)) 0.05)))))


;; Square Wave Modulator Tests


(deftest square-mod-values-test
  (testing "Square modulator alternates between min and max"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.5}]
      ;; First half of beat should be max
      (is (= 1.0 (mod/resolve-param config (make-test-context 0 bpm))))
      (is (= 1.0 (mod/resolve-param config (make-test-context (* 0.25 ms-per-beat) bpm))))
      ;; Second half should be min
      (is (= 0.0 (mod/resolve-param config (make-test-context (* 0.5 ms-per-beat) bpm))))
      (is (= 0.0 (mod/resolve-param config (make-test-context (* 0.75 ms-per-beat) bpm)))))))

(deftest square-mod-duty-cycle-test
  (testing "Duty cycle controls on/off ratio"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.25}]  ; 25% on
      ;; First 25% should be max
      (is (= 1.0 (mod/resolve-param config (make-test-context 0 bpm))))
      (is (= 1.0 (mod/resolve-param config (make-test-context (* 0.1 ms-per-beat) bpm))))
      ;; Rest should be min
      (is (= 0.0 (mod/resolve-param config (make-test-context (* 0.3 ms-per-beat) bpm))))
      (is (= 0.0 (mod/resolve-param config (make-test-context (* 0.75 ms-per-beat) bpm)))))))


;; Triangle Wave Modulator Tests


(deftest triangle-mod-range-test
  (testing "Triangle modulator stays within bounds"
    (let [config {:type :triangle :min 0.0 :max 1.0 :period 1.0}]
      (doseq [t (range 0 2000 50)]
        (let [value (mod/resolve-param config (make-test-context t 120))]
          (is (>= value 0.0))
          (is (<= value 1.0)))))))


;; Sawtooth Wave Modulator Tests


(deftest sawtooth-mod-ramp-test
  (testing "Sawtooth ramps from max to min (starts at peak for visual intuition)"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :sawtooth :min 0.0 :max 1.0 :period 1.0}]
      ;; Sawtooth starts at peak (max) and ramps down to min
      (is (approx= 1.0 (mod/resolve-param config (make-test-context 0 bpm)) 0.05))
      (is (approx= 0.5 (mod/resolve-param config (make-test-context (* 0.5 ms-per-beat) bpm)) 0.05)))))


;; Time Unit Tests


(deftest seconds-time-unit-loop-mode-test
  (testing "loop-mode :seconds ignores BPM and uses real elapsed time"
    (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :time-unit :seconds}
          at (fn [bpm ctx] (mod/resolve-param config (merge {:bpm bpm} ctx)))]
      ;; 250ms into a 1s period = quarter cycle -> cosine at 90deg -> midpoint
      (doseq [bpm [60 120 140]]
        (is (approx= 0.5 (at bpm {:accumulated-ms 250.0
                                  :effective-beats (* 0.25 (/ bpm 60.0))}) 1e-9)
            (str "accumulated-ms at bpm " bpm))
        (is (approx= 0.5 (at bpm {:time-ms 250}) 1e-9)
            (str "time-ms fallback at bpm " bpm)))
      (is (= (at 60 {:accumulated-ms 400.0 :effective-beats 0.4})
             (at 120 {:accumulated-ms 400.0 :effective-beats 0.8})))))
  (testing "loop-mode :beats still follows BPM"
    (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :time-unit :beats}]
      (is (not (approx= (mod/resolve-param config (make-test-context 250 60))
                        (mod/resolve-param config (make-test-context 250 120))
                        0.1))))))


;; UI Modulator List Tests


(deftest ui-modulator-list-test
  (let [ids (set (map :id (mod-reg/all-ui-modulators)))]
    (testing "internal modulators are hidden from the dropdown"
      (is (not (contains? ids :unified-keyframe-param)))
      (is (not-any? #(= :internal (:category %)) (mod-reg/all-ui-modulators))))
    (testing "user-facing modulators, including MIDI/OSC, are listed"
      (is (every? ids [:sine :triangle :sawtooth :square :random :decay
                       :pos-x :pos-y :radial :point-index :angle :midi :osc])))
    (testing "and the three that follow a press, under :pulse"
      (is (every? ids [:envelope :step :energy]))
      (is (= #{:pulse} (set (map #(:category (mod-reg/get-modulator %)) [:envelope :step :energy])))))
    (testing "internal modulator is still registered for keyframe evaluation"
      (is (mod-reg/valid-modulator-type? :unified-keyframe-param)))))


;; Decay Modulator Tests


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
        (doseq [c [:exp :log]]
          (is (approx= 1.0 (at (assoc base :decay-curve c) {:accumulated-beats 0.0}) 1e-9))
          (is (approx= 0.0 (at (assoc base :decay-curve c) {:accumulated-beats 2.0}) 1e-9)))))
    (testing ":seconds time-unit uses elapsed ms and ignores BPM"
      (let [config (assoc base :decay-curve :linear :time-unit :seconds)]
        (is (approx= 0.75 (at config {:accumulated-ms 500.0 :accumulated-beats 99.0}) 1e-9))
        (is (approx= 0.75 (at config {:accumulated-ms 500.0 :bpm 60.0}) 1e-9))))
    (testing "default curve from the registry (:exp) is applied when unset"
      (is (< (at base {:accumulated-beats 1.0}) 0.5)))
    (testing "falls back to time-ms - trigger-time without accumulators"
      (let [config (assoc base :decay-curve :linear)]
        ;; 500ms after trigger at 120 BPM = 1 beat = half of 2-beat duration
        (is (approx= 0.5 (at config {:time-ms 10500 :trigger-time 10000}) 1e-9))))))


;; Random and Step Modulator Tests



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
          ;; Sample mid-step of 64 consecutive one-beat steps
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

;; Per-Point Context Detection Tests


(deftest config-requires-per-point-test
  (testing "Per-point configs are correctly flagged"
    ;; Position-based modulators should require per-point context
    (is (mod/config-requires-per-point? {:type :pos-x :min 0 :max 1}))
    (is (mod/config-requires-per-point? {:type :pos-y :min 0 :max 1}))
    (is (mod/config-requires-per-point? {:type :radial :min 0 :max 1}))
    (is (mod/config-requires-per-point? {:type :angle :min 0 :max 1}))
    
    ;; Point index modulators should require per-point context
    (is (mod/config-requires-per-point? {:type :point-index :min 0 :max 1}))
    
    ;; Time-based modulators should NOT require per-point context
    (is (not (mod/config-requires-per-point? {:type :sine :min 0 :max 1})))
    (is (not (mod/config-requires-per-point? {:type :triangle :min 0 :max 1})))
    (is (not (mod/config-requires-per-point? {:type :square :min 0 :max 1})))
    (is (not (mod/config-requires-per-point? {:type :sawtooth :min 0 :max 1})))
    
    ;; Static values should not be per-point
    (is (not (mod/config-requires-per-point? 1.5)))
    (is (not (mod/config-requires-per-point? "test")))))

(deftest any-param-requires-per-point-test
  (testing "any-param-requires-per-point? detects per-point modulators in params"
    ;; Single per-point modulator
    (is (mod/any-param-requires-per-point? {:hue {:type :pos-x :min 0 :max 360}}))
    
    ;; Mixed params (one per-point, one time-based)
    (is (mod/any-param-requires-per-point?
          {:hue {:type :pos-x :min 0 :max 360}
           :amount {:type :sine :min 0.5 :max 1.0}}))
    
    ;; All time-based modulators
    (is (not (mod/any-param-requires-per-point?
               {:hue {:type :sine :min 0 :max 360}
                :amount {:type :sine :min 0.5 :max 1.0}})))
    
    ;; All static values
    (is (not (mod/any-param-requires-per-point? {:hue 180 :amount 0.75})))
    
    ;; Empty params
    (is (not (mod/any-param-requires-per-point? {})))))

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


;; Position-Based Modulator Tests


(deftest position-x-mod-test
  (testing "Position X modulator maps X coordinate to range"
    (let [config {:type :pos-x :min 0.0 :max 100.0}]
      ;; At X=-1.0 (left), should be min (0.0)
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 -1.0 0.0 0 100))))
      
      ;; At X=0.0 (center), should be mid (50.0)
      (is (approx= 50.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      ;; At X=1.0 (right), should be max (100.0)
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 1.0 0.0 0 100)))))))

(deftest position-y-mod-test
  (testing "Position Y modulator maps Y coordinate to range"
    (let [config {:type :pos-y :min 0.0 :max 100.0}]
      ;; At Y=-1.0 (bottom), should be min (0.0)
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 0.0 -1.0 0 100))))
      
      ;; At Y=0.0 (center), should be mid (50.0)
      (is (approx= 50.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      ;; At Y=1.0 (top), should be max (100.0)
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 0.0 1.0 0 100)))))))

(deftest position-radial-mod-test
  (testing "Position radial modulator maps distance from center to range"
    (let [config {:type :radial :min 0.0 :max 100.0}]
      ;; At origin, distance = 0, should be min (0.0)
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      ;; At corner (1,1), distance = sqrt(2) ≈ 1.41 (normalized to 1.0), should be max
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 1.0 1.0 0 100)) 1.0)))))

(deftest point-index-mod-test
  (testing "Point index modulator maps point index to range"
    (let [config {:type :point-index :min 0.0 :max 100.0}]
      ;; First point (index 0) should be min
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 0 100))))
      
      ;; Middle point (index 50) should be mid
      (is (approx= 50.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 50 100)) 1.0))
      
      ;; Last point (index 99) should be max
      (is (approx= 100.0 (mod/resolve-param config (make-point-context 0 120 0.0 0.0 99 100)))))))

(deftest angle-mod-test
  (testing "Angle modulator maps point angle to range"
    (let [config {:type :angle :min 0.0 :max 360.0}]
      ;; At +X axis (angle = 0), should be min (0.0)
      (is (approx= 0.0 (mod/resolve-param config (make-point-context 0 120 1.0 0.0 0 100)) 1.0))
      
      ;; At +Y axis (angle = π/2 = 90°), should be 90.0
      (is (approx= 90.0 (mod/resolve-param config (make-point-context 0 120 0.0 1.0 0 100)) 1.0))
      
      ;; At -X axis (angle = π = 180°), should be 180.0
      (is (approx= 180.0 (mod/resolve-param config (make-point-context 0 120 -1.0 0.0 0 100)) 1.0))
      
      ;; At -Y axis (angle = 3π/2 = 270°), should be 270.0
      (is (approx= 270.0 (mod/resolve-param config (make-point-context 0 120 0.0 -1.0 0 100)) 1.0))))
  
  (testing "Angle modulator returns min when context missing"
    (let [context (make-test-context 0 120)]
      (is (= 0.0 (mod/resolve-param {:type :angle :min 0.0 :max 360.0} context))))))

(deftest per-point-modulator-without-context-test
  (testing "Per-point modulators return default when context missing"
    (let [context (make-test-context 0 120)]  ; No x, y, point-index, point-count
      ;; Should return min value as default
      (is (= 0.0 (mod/resolve-param {:type :pos-x :min 0.0 :max 100.0} context)))
      (is (= 0.0 (mod/resolve-param {:type :pos-y :min 0.0 :max 100.0} context)))
      (is (= 0.0 (mod/resolve-param {:type :point-index :min 0.0 :max 100.0} context))))))


;; Once-Mode (Loop Mode) Tests


(defn make-once-mode-context
  "Create a test context with trigger-time for once-mode testing."
  [time-ms bpm trigger-time]
  {:time-ms time-ms
   :bpm bpm
   :trigger-time trigger-time
   :midi-state {}
   :osc-state {}})

(deftest sine-once-mode-test
  (testing "Sine modulator in once mode holds at max after one period"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)  ; 500ms per beat
          config {:type :sine :min 0.0 :max 1.0 :period 1.0 :loop-mode :once}
          trigger-time 0]
      ;; At start, should be at peak (max)
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context 0 bpm trigger-time)) 0.05))
      ;; At half period, should be at min
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context (* 0.5 ms-per-beat) bpm trigger-time)) 0.05))
      ;; After one full period, should hold at max
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time)) 0.05))
      ;; Well after period, should still hold at max
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time)) 0.05)))))

(deftest triangle-once-mode-test
  (testing "Triangle modulator in once mode holds at max after one period"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :triangle :min 0.0 :max 1.0 :period 1.0 :loop-mode :once}
          trigger-time 0]
      ;; At start, should be at peak (max)
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context 0 bpm trigger-time)) 0.05))
      ;; After one full period, should hold at max
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time)) 0.05))
      ;; Well after period, should still hold at max
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time)) 0.05)))))

(deftest sawtooth-once-mode-test
  (testing "Sawtooth modulator in once mode holds at min after one period"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :sawtooth :min 0.0 :max 1.0 :period 1.0 :loop-mode :once}
          trigger-time 0]
      ;; At start, should be at max (sawtooth starts at peak)
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context 0 bpm trigger-time)) 0.05))
      ;; At half period, should be at mid
      (is (approx= 0.5 (mod/resolve-param config (make-once-mode-context (* 0.5 ms-per-beat) bpm trigger-time)) 0.1))
      ;; After one full period, should hold at min
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time)) 0.05))
      ;; Well after period, should still hold at min
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time)) 0.05)))))

(deftest square-once-mode-test
  (testing "Square modulator in once mode holds at min after one period"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.5 :loop-mode :once}
          trigger-time 0]
      ;; At start (within duty cycle), should be at max
      (is (= 1.0 (mod/resolve-param config (make-once-mode-context 0 bpm trigger-time))))
      ;; After duty cycle but before period end, should be at min
      (is (= 0.0 (mod/resolve-param config (make-once-mode-context (* 0.6 ms-per-beat) bpm trigger-time))))
      ;; After one full period, should hold at min
      (is (= 0.0 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time))))
      ;; Well after period, should still hold at min
      (is (= 0.0 (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time)))))))

(deftest random-once-mode-test
  (testing "Random modulator in once mode holds consistent value after one period"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :random :min 0.0 :max 1.0 :period 1.0 :loop-mode :once}
          trigger-time 0
          ;; Get the value at 1.5 periods
          val-after-period (mod/resolve-param config (make-once-mode-context (* 1.5 ms-per-beat) bpm trigger-time))
          ;; Get the value at 5 periods
          val-well-after (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time))]
      ;; Values should be in range
      (is (>= val-after-period 0.0))
      (is (<= val-after-period 1.0))
      ;; Values after period should be the same (held)
      (is (= val-after-period val-well-after)))))

(deftest loop-mode-default-test
  (testing "Loop mode defaults to :loop (continues oscillating)"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :sine :min 0.0 :max 1.0 :period 1.0}  ; No loop-mode specified
          ;; Should wrap and continue oscillating
          val-at-0 (mod/resolve-param config (make-test-context 0 bpm))
          val-at-2beats (mod/resolve-param config (make-test-context (* 2 ms-per-beat) bpm))]
      ;; Both should be at peak since they're at phase 0 and phase 2 (wrapped to 0)
      (is (approx= 1.0 val-at-0 0.05))
      (is (approx= 1.0 val-at-2beats 0.05)))))

(deftest once-mode-with-different-periods-test
  (testing "Once mode respects period setting"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          config {:type :sawtooth :min 0.0 :max 1.0 :period 2.0 :loop-mode :once}  ; 2 beat period
          trigger-time 0]
      ;; At 1 beat (half period), should still be animating
      (is (approx= 0.5 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time)) 0.1))
      ;; At 2 beats (full period), should hold at min
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context (* 2 ms-per-beat) bpm trigger-time)) 0.05)))))

(deftest once-periods-test
  (testing "Once mode with once-periods runs for multiple periods before holding"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          ;; 1 beat period, run for 3 periods before holding
          config {:type :sawtooth :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 3.0}
          trigger-time 0]
      ;; At 1 beat (1/3 of total), should still be animating - at end of first period
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time)) 0.05))
      ;; At 2 beats (2/3 of total), should still be animating - at end of second period
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context (* 2 ms-per-beat) bpm trigger-time)) 0.05))
      ;; At 3 beats (full once-periods), should hold at min
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context (* 3 ms-per-beat) bpm trigger-time)) 0.05))
      ;; At 5 beats (well after), should still hold at min
      (is (approx= 0.0 (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time)) 0.05)))))

(deftest once-periods-partial-test
  (testing "Once mode with partial once-periods (less than 1 period)"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          ;; 1 beat period, run for 0.5 periods (half a cycle)
          ;; Sawtooth goes from 1.0 to 0.0 over one full cycle
          ;; So 0.5 periods = half cycle = ends at 0.5
          config {:type :sawtooth :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 0.5}
          trigger-time 0]
      ;; At 0.25 beats (half of 0.5 periods), phase = 0.25, sawtooth ≈ 0.75
      (is (approx= 0.75 (mod/resolve-param config (make-once-mode-context (* 0.25 ms-per-beat) bpm trigger-time)) 0.1))
      ;; At 0.5 beats (full once-periods), phase = 0.5, sawtooth = 0.5, holds here
      (is (approx= 0.5 (mod/resolve-param config (make-once-mode-context (* 0.5 ms-per-beat) bpm trigger-time)) 0.1))
      ;; At 2 beats (well after), should still hold at 0.5
      (is (approx= 0.5 (mod/resolve-param config (make-once-mode-context (* 2 ms-per-beat) bpm trigger-time)) 0.1)))))

(deftest once-periods-sine-test
  (testing "Sine once mode with multiple periods"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)
          ;; 1 beat period, run for 2 periods (2 full cycles)
          config {:type :sine :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 2.0}
          trigger-time 0]
      ;; At start, should be at max (peak)
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context 0 bpm trigger-time)) 0.05))
      ;; At 1 beat (end of first cycle), should be at max again
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context ms-per-beat bpm trigger-time)) 0.05))
      ;; At 2 beats (full once-periods), should hold at max
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context (* 2 ms-per-beat) bpm trigger-time)) 0.05))
      ;; At 5 beats (well after), should still hold at max
      (is (approx= 1.0 (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time)) 0.05)))))

(deftest once-periods-fractional-holds-at-position-test
  (testing "Once mode with fractional periods holds at the exact final position"
    (let [bpm 120
          ms-per-beat (/ 60000 bpm)]
      ;; Sine: 1.5 periods means it ends at phase 1.5
      ;; Sine at phase 1.5 = at min (cosine at 1.5*2π = 3π = -1 mapped to min)
      (let [config {:type :sine :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 1.5}
            trigger-time 0
            final-val (mod/resolve-param config (make-once-mode-context (* 1.5 ms-per-beat) bpm trigger-time))
            held-val (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time))]
        ;; At 1.5 periods and after, should hold at the same position (min for sine at phase 1.5)
        (is (approx= 0.0 final-val 0.05))
        (is (approx= final-val held-val 0.01) "Should hold at exact final position"))
      
      ;; Sawtooth: 1.25 periods means it ends at phase 1.25 (cycle phase 0.25)
      ;; Sawtooth ramps from 1.0 to 0.0, so at phase 0.25, it's at 0.75
      (let [config {:type :sawtooth :min 0.0 :max 1.0 :period 1.0 :loop-mode :once :once-periods 1.25}
            trigger-time 0
            final-val (mod/resolve-param config (make-once-mode-context (* 1.25 ms-per-beat) bpm trigger-time))
            held-val (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time))]
        ;; At 1.25 periods, should be at sawtooth value for phase 0.25 of second cycle
        (is (approx= 0.75 final-val 0.1))
        (is (approx= final-val held-val 0.01) "Should hold at exact final position"))
      
      ;; Square: 1.25 periods with 0.5 duty cycle means phase 1.25 = cycle phase 0.25
      ;; 0.25 < 0.5 duty cycle, so should be at max
      (let [config {:type :square :min 0.0 :max 1.0 :period 1.0 :duty-cycle 0.5 :loop-mode :once :once-periods 1.25}
            trigger-time 0
            final-val (mod/resolve-param config (make-once-mode-context (* 1.25 ms-per-beat) bpm trigger-time))
            held-val (mod/resolve-param config (make-once-mode-context (* 5 ms-per-beat) bpm trigger-time))]
        ;; At phase 0.25 of cycle (within duty cycle), should be at max
        (is (= 1.0 final-val))
        (is (= final-val held-val) "Should hold at exact final position")))))


;; Once mode through the app's own path: a grid cue started at the wall-clock
;; time, its timing advanced like the preview tick, the context from
;; get-cue-timing-context, the effect through apply-effect-chain
;; (plans/2026-11-17-modulator-time-base.md@779b0cf8 §7)

(defn- cue-timing
  "The timing of a grid cue started at the wall-clock time t0 and played for ms
   at bpm, ticked every 33 ms."
  ([t0 ms bpm] (cue-timing (ct/start-timing t0 0.0 {}) t0 ms bpm))
  ([timing from ms bpm]
   (reduce (fn [t now] (ct/update-cue-timing t now bpm 1.0 nil))
           timing
           (concat (range from (+ from ms) 33) [(+ from ms)]))))

(defn- scaled-x
  "x of the point [0.5 0 1 1 1] after a :scale effect with x-scale (a value or
   a modulator), in the cue whose timing is t, as the frame service calls it."
  ([x-scale t bpm] (scaled-x {:x-scale x-scale :y-scale 1.0} nil t bpm))
  ([params keyframe-mod t bpm]
   (let [ctx (ct/get-cue-timing-context t bpm)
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
        retriggered (ct/reset-cue-timing played)]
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
      ;; Exact position match
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.25)]
        (is (= 0.0 (:position before)))
        (is (= 0.25 (:position after))))
      ;; Between keyframes
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.3)]
        (is (= 0.25 (:position before)))
        (is (= 0.5 (:position after))))
      ;; Near start
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.1)]
        (is (= 0.0 (:position before)))
        (is (= 0.25 (:position after))))
      ;; After last keyframe (wrap to first)
      (let [[before after] (kf/find-surrounding-keyframes keyframes 0.9)]
        (is (= 0.75 (:position before)))
        (is (= 0.0 (:position after))))))
  
  (testing "Single keyframe"
    (let [keyframes [{:position 0.5 :params {:x 50}}]
          [before after] (kf/find-surrounding-keyframes keyframes 0.3)]
      ;; Both should be the same keyframe
      (is (= 0.5 (:position before)))
      (is (= 0.5 (:position after))))))

(deftest calculate-interp-factor-test
  (testing "Interpolation factor calculation"
    (let [kf1 {:position 0.0 :params {}}
          kf2 {:position 1.0 :params {}}]
      ;; At start
      (is (approx= 0.0 (kf/calculate-interp-factor kf1 kf2 0.0) 0.01))
      ;; At midpoint
      (is (approx= 0.5 (kf/calculate-interp-factor kf1 kf2 0.5) 0.01))
      ;; Near end
      (is (approx= 0.9 (kf/calculate-interp-factor kf1 kf2 0.9) 0.01))))
  
  (testing "Partial range"
    (let [kf1 {:position 0.25 :params {}}
          kf2 {:position 0.75 :params {}}]
      ;; At start of range
      (is (approx= 0.0 (kf/calculate-interp-factor kf1 kf2 0.25) 0.01))
      ;; At midpoint of range
      (is (approx= 0.5 (kf/calculate-interp-factor kf1 kf2 0.5) 0.01))
      ;; At end of range
      (is (approx= 1.0 (kf/calculate-interp-factor kf1 kf2 0.75) 0.01))))
  
  (testing "Wrap-around case"
    (let [kf1 {:position 0.75 :params {}}
          kf2 {:position 0.25 :params {}}]
      ;; Phase after kf1 but before wrap
      (is (approx= 0.25 (kf/calculate-interp-factor kf1 kf2 0.875) 0.01))
      ;; Phase after wrap but before kf2
      (is (approx= 0.75 (kf/calculate-interp-factor kf1 kf2 0.125) 0.01))))
  
  (testing "Same position keyframes"
    (let [kf1 {:position 0.5 :params {}}
          kf2 {:position 0.5 :params {}}]
      ;; Should return 0.0 (avoid division by zero)
      (is (= 0.0 (kf/calculate-interp-factor kf1 kf2 0.5))))))

(deftest interpolate-params-test
  (testing "Linear interpolation of numeric params"
    (let [p1 {:scale 1.0 :hue 0.0 :amount 100.0}
          p2 {:scale 2.0 :hue 360.0 :amount 200.0}]
      ;; At t=0 should equal p1
      (let [result (interp/interpolate-params p1 p2 0.0)]
        (is (approx= 1.0 (:scale result)))
        (is (approx= 0.0 (:hue result)))
        (is (approx= 100.0 (:amount result))))
      ;; At t=0.5 should be midpoint
      (let [result (interp/interpolate-params p1 p2 0.5)]
        (is (approx= 1.5 (:scale result)))
        (is (approx= 180.0 (:hue result)))
        (is (approx= 150.0 (:amount result))))
      ;; At t=1 should equal p2
      (let [result (interp/interpolate-params p1 p2 1.0)]
        (is (approx= 2.0 (:scale result)))
        (is (approx= 360.0 (:hue result)))
        (is (approx= 200.0 (:amount result))))))
  
  (testing "Non-numeric params use first value"
    (let [p1 {:mode :linear :name "first"}
          p2 {:mode :radial :name "second"}
          result (interp/interpolate-params p1 p2 0.5)]
      ;; Non-numeric values should use first value
      (is (= :linear (:mode result)))
      (is (= "first" (:name result)))))
  
  (testing "Missing keys in second map"
    (let [p1 {:scale 1.0 :extra 10.0}
          p2 {:scale 2.0}
          result (interp/interpolate-params p1 p2 0.5)]
      ;; :extra should interpolate with itself (use p1 value)
      (is (approx= 1.5 (:scale result)))
      (is (approx= 10.0 (:extra result))))))

(deftest eval-keyframe-basic-test
  (testing "Basic keyframe evaluation"
    ;; Use positions 0.0 and 0.5 since position 1.0 wraps to 0.0 in looping mode
    (let [config {:keyframes [{:position 0.0 :params {:scale 1.0}}
                              {:position 0.5 :params {:scale 2.0}}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)]
      ;; At start of period (position 0.0), should be scale 1.0
      (let [ctx (make-test-context 0 bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 1.0 (:scale result) 0.1)))
      ;; At position 0.25 (between 0.0 and 0.5), should interpolate to 1.5
      (let [ctx (make-test-context (* 0.25 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 1.5 (:scale result) 0.1)))
      ;; At position 0.5, should be scale 2.0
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
      ;; At position 0.25 (exactly at keyframe)
      (let [ctx (make-test-context (* 0.25 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 100.0 (:x result) 1.0))
        (is (approx= 50.0 (:y result) 1.0)))
      ;; At position 0.375 (between 0.25 and 0.5)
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
      ;; At 0.5 beats:
      ;; - 1-beat period: phase = 0.5, scale should be at max (2.0)
      ;; - 2-beat period: phase = 0.25, scale should be between (1.5)
      (is (approx= 2.0 (:scale result-1) 0.1))
      (is (approx= 1.5 (:scale result-2) 0.1)))))

(deftest eval-keyframe-loop-mode-test
  (testing "Keyframe loop mode vs once mode"
    ;; Use positions 0.0 and 0.5 to avoid wrap-around ambiguity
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
      ;; At 1.25 beats:
      ;; - loop mode: phase = 0.25 (wrapped from 1.25), scale = 0.5 (between 0.0 and 0.5)
      ;; - once mode: phase = 1.0 (clamped), scale = 0.0 (at phase 1.0 which wraps to first keyframe)
      (let [ctx (make-once-mode-context (* 1.25 ms-per-beat) bpm 0)
            result-loop (kf/eval-keyframe config-loop ctx)]
        ;; Loop mode at phase 0.25 should interpolate between 0.0 and 1.0 -> 0.5
        (is (approx= 0.5 (:scale result-loop) 0.1)))
      ;; Test once mode separately at phase 0.5 (within the period)
      (let [ctx-once (make-once-mode-context (* 0.5 ms-per-beat) bpm 0)
            result-once (kf/eval-keyframe config-once ctx-once)]
        ;; At phase 0.5 exactly, should be at scale 1.0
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
      ;; At phase 0.75 (between 0.5 and wrap-around to 0.0)
      ;; Interpolates from position 0.5 (scale=2.0) to position 0.0 (scale=1.0)
      ;; At phase 0.75, we're halfway between 0.5 and 1.0, so t=0.5
      ;; Result = 2.0 + 0.5*(1.0-2.0) = 1.5
      (is (approx= 1.5 (:scale result) 0.1)))))


;; Keyframe Interpolation Modes Tests


(deftest eval-keyframe-interpolation-modes-test
  (testing "Linear interpolation (default)"
    ;; Linear interpolation: at t=0.5, result should be exactly 0.5 between values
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
    ;; Exp-decay: at t=0.5, result should be > 0.5 (fast start, slow end)
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :exp-decay}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      ;; With exp-decay (ease out), at t=0.5 we should be past 0.5 (fast start)
      (is (> (:scale result) 0.6) "Exp-decay should be past midpoint at t=0.5")))
  
  (testing "Exp-grow interpolation (ease in - slow start)"
    ;; Exp-grow: at t=0.5, result should be < 0.5 (slow start, fast end)
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :exp-grow}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      ;; With exp-grow (ease in), at t=0.5 we should be before 0.5 (slow start)
      (is (< (:scale result) 0.4) "Exp-grow should be before midpoint at t=0.5")))
  
  (testing "Step interpolation (hold until next)"
    ;; Step: should hold first value until t=1, then jump
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :step}
                              {:position 1.0 :params {:scale 1.0} :interpolation :linear}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)]
      ;; At t=0.25, should still be at first value
      (let [ctx (make-test-context (* 0.25 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 0.0 (:scale result) 0.05) "Step should hold at first value"))
      ;; At t=0.75, should still be at first value
      (let [ctx (make-test-context (* 0.75 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 0.0 (:scale result) 0.05) "Step should still hold at first value"))
      ;; At t=0.99, should still be at first value (hasn't reached t=1 yet)
      (let [ctx (make-test-context (* 0.99 ms-per-beat) bpm)
            result (kf/eval-keyframe config ctx)]
        (is (approx= 0.0 (:scale result) 0.1) "Step should hold until t=1")))))


(deftest eval-keyframe-backward-compatibility-test
  (testing "Keyframes without :interpolation key default to linear"
    ;; Old config without :interpolation key
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0}}  ; No :interpolation
                              {:position 1.0 :params {:scale 1.0}}]
                  :period 1.0
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.5 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      ;; Should behave as linear (default): at t=0.5, result = 0.5
      (is (approx= 0.5 (:scale result) 0.05)))))


(deftest eval-keyframe-wrap-around-interpolation-test
  (testing "Interpolation mode applies correctly at period boundary (wrap-around)"
    ;; The last keyframe's interpolation mode affects wrap to first keyframe
    (let [config {:keyframes [{:position 0.0 :params {:scale 0.0} :interpolation :linear}
                              {:position 0.5 :params {:scale 1.0} :interpolation :step}]  ; step from 0.5 to 0.0
                  :period 1.0
                  :loop-mode :loop
                  :time-unit :beats}
          bpm 120
          ms-per-beat (/ 60000 bpm)
          ctx (make-test-context (* 0.75 ms-per-beat) bpm)
          result (kf/eval-keyframe config ctx)]
      ;; At phase 0.75 (between keyframe at 0.5 with step interpolation and wrap to 0.0)
      ;; Step should hold the value from keyframe at 0.5 (scale=1.0)
      (is (approx= 1.0 (:scale result) 0.05) "Step interpolation should hold during wrap-around"))))


;; External Input (MIDI / OSC) Modulator Evaluation Tests


(deftest midi-modulator-evaluation-test
  (testing "MIDI CC modulator evaluation with normalized input values"
    (let [eval-midi (get mod-eval/modulator-evaluators :midi)
          config {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0}]
      ;; Min bound (0.0 -> 10.0)
      (is (approx= 10.0 (eval-midi config {:input-values {[:midi 0 1] 0.0}})))
      ;; Midpoint (0.5 -> 30.0)
      (is (approx= 30.0 (eval-midi config {:input-values {[:midi 0 1] 0.5}})))
      ;; Max bound (1.0 -> 50.0)
      (is (approx= 50.0 (eval-midi config {:input-values {[:midi 0 1] 1.0}})))
      ;; Missing input falls back to :min
      (is (approx= 10.0 (eval-midi config {:input-values {}})))
      (is (approx= 10.0 (eval-midi config {})))

      ;; Channel 1 is MIDI channel 1, the store's 0, with no fallback
      ;; between the two (midi-channel-is-the-editors-channel-test)
      (let [config-ch1 {:type :midi :channel 1 :cc 1 :min 10.0 :max 50.0}]
        (is (approx= 50.0 (eval-midi config-ch1 {:input-values {[:midi 0 1] 1.0}})))
        (is (approx= 10.0 (eval-midi config-ch1 {:input-values {[:midi 1 1] 1.0}})) "MIDI channel 2 is another channel")))))

(deftest midi-channel-is-the-editors-channel-test
  ;; The editor offers Channel 1-16 (modulators.clj's midi-params), and the
  ;; input store keys a CC by midi-clj's channel, 0-15 (input.midi, the
  ;; input mapper): Channel n is the store's n - 1
  (let [eval-midi (get mod-eval/modulator-evaluators :midi)
        cc (fn [channel] {:type :midi :channel channel :cc 7 :min 0.0 :max 1.0})]
    (doseq [[channel input why]
            [[1 {[:midi 0 7] 0.8} "review 03 #5: Channel 1 follows MIDI channel 1"]
             [2 {[:midi 1 7] 0.8 [:midi 2 7] 0.3} "Channel 2 follows MIDI channel 2, not 3"]
             [16 {[:midi 15 7] 0.8} "Channel 16 follows MIDI channel 16"]
             [1 {[:midi 0 7] 0.8 [:midi 1 7] 0.3} "Channel 1 follows MIDI channel 1, not 2"]
             [0 {[:midi 0 7] 0.8} "a hand-made :channel 0 reads MIDI channel 1, so old files still work"]]]
      (is (approx= 0.8 (eval-midi (cc channel) {:input-values input}) 1e-9) why))
    (testing "nothing on its own channel: its :min, whatever another channel sends"
      (is (approx= 0.0 (eval-midi (cc 2) {:input-values {[:midi 2 7] 0.8 [:midi 0 7] 0.8}}) 1e-9))
      (is (approx= 0.0 (eval-midi (cc 16) {:input-values {[:midi 16 7] 0.8}}) 1e-9)))))

(deftest osc-modulator-evaluation-test
  (testing "OSC modulator evaluation with path and channel/control routing"
    (let [eval-osc (get mod-eval/modulator-evaluators :osc)
          config {:type :osc :path "/fader1" :min -1.0 :max 1.0}]
      ;; Min bound (0.0 -> -1.0)
      (is (approx= -1.0 (eval-osc config {:input-values {[:osc "/fader1"] 0.0}})))
      ;; Midpoint (0.5 -> 0.0)
      (is (approx= 0.0 (eval-osc config {:input-values {[:osc "/fader1"] 0.5}})))
      ;; Max bound (1.0 -> 1.0)
      (is (approx= 1.0 (eval-osc config {:input-values {[:osc "/fader1"] 1.0}})))
      ;; Missing input falls back to :min
      (is (approx= -1.0 (eval-osc config {:input-values {}})))
      (is (approx= -1.0 (eval-osc config {})))

      ;; Fallback to [:osc channel control]
      (let [config-ctrl {:type :osc :channel 0 :control 5 :min 0.0 :max 100.0}]
        (is (approx= 75.0 (eval-osc config-ctrl {:input-values {[:osc 0 5] 0.75}})))))))


;; Parameter Resolution & Effect Binding Tests


(deftest resolve-param-modulation-test
  (testing "Static numeric values pass through unchanged"
    (let [ctx (mod/make-context {})]
      (is (= 42.0 (mod/resolve-param 42.0 ctx)))
      (is (= 0 (mod/resolve-param 0 ctx)))))

  (testing "Inactive modulators return static :value or midpoint without evaluating context"
    (let [ctx (mod/make-context {:input-values {[:midi 0 1] 1.0}})
          config-with-val {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? false :value 25.0}
          config-without-val {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? false}]
      ;; Returns explicit :value even if MIDI input is at max (1.0 -> 50.0)
      (is (= 25.0 (mod/resolve-param config-with-val ctx)))
      ;; Returns midpoint when :value is omitted
      (is (approx= 30.0 (mod/resolve-param config-without-val ctx)))))

  (testing "Active modulators resolve according to context input-values"
    (let [ctx (mod/make-context {:input-values {[:midi 0 1] 0.5
                                                [:osc "/fader1"] 0.8}})
          midi-config {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? true}
          osc-config {:type :osc :path "/fader1" :min 0.0 :max 10.0 :active? true}]
      (is (approx= 30.0 (mod/resolve-param midi-config ctx)))
      (is (approx= 8.0 (mod/resolve-param osc-config ctx))))))

(deftest param-resolver-fn-test
  (testing "effects/resolve-param-fn and effects/make-param-resolver return constant fn for static & global modulators"
    ;; Static parameter
    (let [resolver (effects/resolve-param-fn :amount {:amount 5.0} 0 120 {})]
      (is (= 5.0 (resolver 0.0 0.0 0)))
      (is (= 5.0 (resolver 1.0 1.0 99))))

    ;; Active MIDI modulator evaluated once at frame level, returning constant fn
    (let [params {:amount {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0}}
          ctx {:timing-ctx {:input-values {[:midi 0 1] 0.5}}}
          resolver (effects/resolve-param-fn :amount params 0 120 ctx)]
      (is (approx= 30.0 (resolver 0.1 0.2 0)))
      (is (approx= 30.0 (resolver 0.9 0.9 99))))

    ;; Inactive MIDI modulator returns static :value
    (let [params {:amount {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0 :active? false :value 15.0}}
          ctx {:timing-ctx {:input-values {[:midi 0 1] 1.0}}}
          resolver (effects/resolve-param-fn :amount params 0 120 ctx)]
      (is (= 15.0 (resolver 0.0 0.0 0)))
      (is (= 15.0 (resolver 1.0 1.0 10))))))



;; Tap reactions: presses reach modulators (plans/2026-11-18-vibe-mode/04@f4139d43 §7)

(defn- with-press
  "ctx with source pressed (or switched) beats ago, the count-th time."
  [ctx source beats & {:keys [count] :or {count 1}}]
  (assoc-in ctx [:pulses source] {:count count :beats beats :ms (* 500.0 beats) :held? false
                                  :since-release beats :recent [beats]}))

(def ^:private cue-ctx
  "A cue 9 beats into its run."
  (ct/get-cue-timing-context {:accumulated-beats 9.0 :accumulated-ms 4500.0} 120.0))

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
            grid (ct/get-global-timing-context {:accumulated-beats 8.0 :accumulated-ms 4000.0} 120.0)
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
        restarted (ct/get-cue-timing-context {:accumulated-beats 0.0 :accumulated-ms 0.0} 120.0)]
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


;; The faders (plans/2026-11-18-vibe-mode/05@f4139d43 §7): a Fader follows a slot of
;; the input store, which the input mapper writes for the control learned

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
    (is (= 1.0 (at {:type :macro :slot :slider-1 :min 0.0 :max 1.0 :default 1.0} {})) "no input values at all")
    (is (= 0.0 ((get mod-eval/modulator-evaluators :macro) {:slot :slider-2 :min 0.0 :max 1.0} {}))
        "the evaluator alone, without the registry's defaults")))

(deftest macro-is-registered-and-listed-test
  (is (some #{:macro} (map :id (mod-reg/all-ui-modulators))) "a choice on every modulatable parameter")
  (let [{:keys [name category per-point? retrigger?]} (mod-reg/get-modulator :macro)
        params (into {} (map (juxt :key identity)) (mod-reg/get-params :macro))]
    (is (= ["Fader" :external false false] [name category per-point? retrigger?]))
    (is (= [:slider-1 :slider-2] (get-in params [:slot :choices])))
    (is (= :slider-1 (get-in params [:slot :default])))
    (is (= [0.0 1.0 0.0] ((juxt :min :max :default) (:default params))) "where it sits until moved, on the fader's 0..1")
    (is (= [:slot :min :max :default] (mapv :key (mod-reg/get-params :macro))))))


;; Zones plan Z5: the Zone step key is a source like the others

(deftest zone-step-is-a-source-test
  (doseq [type [:envelope :step :energy]]
    (let [{:keys [choices labels]} (some #(when (= :source (:key %)) %) (mod-reg/get-params type))]
      (is (= [:hit :accent :flash :vibe :any :cue :zone-step] choices) (str type "'s Follows"))
      (is (= "Zone step key" (get labels :zone-step)))))
  (doseq [type [:sine :square :triangle :sawtooth :random :decay]]
    (let [{:keys [choices labels]} (some #(when (= :restart-on (:key %)) %) (mod-reg/get-params type))]
      (is (= [:own :hit :accent :flash :vibe :any :cue :zone-step] choices) (str type "'s Restart on"))
      (is (= "Zone step key" (get labels :zone-step)))))
  (testing "a Step following it steps on each of its presses"
    (is (= 2.0 (mod/resolve-param {:type :step :active? true :source :zone-step :min 0.0 :max 3.0 :steps 4}
                                  (mod/make-context {:time-ms 0.0 :bpm 120.0 :pulses {:zone-step {:count 2 :beats 0.1}}}))))))


;; A parameter's declared range (modulation/within, modulation/bounded)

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
    (is (= 5.0 ((mod/compile-per-point-modulator (mod/bounded {:type :pos-x :min 0.0 :max 10.0} 0.0 5.0) 1) 0.5 0.0 0))
        "compiled per point: pos-x 7.5 at x 0.5")))

(deftest defaults-are-cached-when-a-modulator-registers-test
  (let [sine (mod-reg/get-modulator :sine)
        defaults (fn [params] (into {} (keep #(when (some? (:default %)) [(:key %) (:default %)])) params))]
    (try
      (is (= (defaults (:params sine)) (mod-reg/get-defaults :sine)))
      (is (seq (mod-reg/get-defaults :sine)))
      (mod-reg/register-modulator! (update sine :params conj {:key :hr-a-extra :default 3.0}))
      (is (= 3.0 (:hr-a-extra (mod-reg/get-defaults :sine))) "registered again: the new defaults")
      (is (= (mod-reg/get-modulator :sine) (update sine :params conj {:key :hr-a-extra :default 3.0}))
          "the cache isn't part of the registration")
      (is (nil? (meta (:sine (:modulators (registries/descriptors))))) "nor published")
      (is (nil? (mod-reg/get-defaults :no-such-type)))
      (finally
        (mod-reg/register-modulator! sine)))))

(deftest compiled-spatial-keyframes-at-a-nan-position-test
  (let [cfg {:param-key :a :keyframe-mod {:driver :pos-x
                                          :keyframes [{:position 0.0 :params {:a 0.0}}
                                                      {:position 0.5 :params {:a 1.0}}
                                                      {:position 1.0 :params {:a 0.5}}]}}
        f (mod-eval/compile-unified-keyframe-param cfg 10)]
    (is (== 1.0 (f 0.0 0.0 0)) "x 0 is position 0.5")
    (is (== 0.75 (f 0.5 0.0 0)) "between the last two")
    (is (Double/isNaN (f ##NaN 0.0 0)) "a NaN position reads between the last keyframe and the first, and stays NaN")))
