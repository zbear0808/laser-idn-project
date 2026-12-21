(ns laser-show.animation.abstraction-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.abstraction :as abstraction]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t])
  (:import [java.util SplittableRandom]))

(defn- abn-raw [params seconds]
  (presets/generate-frame-with-params :abstraction params {:time-ms (* 1000.0 (double seconds)) :effective-beats 0.0}))

(defn- abn-frame [params seconds]
  (frame/->vectors (abn-raw params seconds)))

(defn- abn-xy [pt] [(double (pt 0)) (double (pt 1))])

(defn- abn-near? [tolerance [ax ay] [bx by]]
  (and (<= (Math/abs (- (double ax) (double bx))) tolerance)
       (<= (Math/abs (- (double ay) (double by))) tolerance)))

(defn- abn-point [frame i]
  (abn-xy (nth frame (inc (long i)))))

(def ^:private abn-quiet {:b1-x-amp 0.0 :b1-y-amp 0.0 :b1-x-speed 0.0 :b1-y-speed 0.0})

(def ^:private abn-circle (merge abn-quiet {:b1-x-per 1.0 :b1-x-amp 0.5 :b1-y-per 1.0 :b1-y-amp 0.5}))

(deftest closed-form-examples-test
  (testing "the defaults are Abstracts 1 cue 45: X 0.731 sin 2π(2s + 0.1t), Y 0.731 sin 2π(s + 0.25 + 0.44t), s = i/100"
    (let [cue-45 (fn [i seconds]
                   (let [s (/ (double i) 100.0)]
                     [(* 0.731 (Math/sin (* 2 Math/PI (+ (* 2 s) (* 0.1 seconds)))))
                      (* 0.731 (Math/sin (* 2 Math/PI (+ s 0.25 (* 0.44 seconds)))))]))]
      (is (abn-near? 1e-4 [0.69522 -0.70803] (abn-point (abn-frame {} 1.0) 10)))
      (is (abn-near? 1e-4 [-0.04590 -0.71805] (abn-point (abn-frame {} 2.5) 37)))
      (doseq [seconds [0.0 1.37 7.25]
              :let [frame (abn-frame {} seconds)]]
        (is (= 101 (count frame)) "a lead point, then N = 100")
        (is (t/blanked? (first frame)))
        (is (= (abn-xy (first frame)) (abn-point frame 0)) "the lead sits on point 0")
        (is (every? #(abn-near? 1e-4 (cue-45 % seconds) (abn-point frame %)) (range 100)) (str seconds " s"))
        (is (not (abn-near? 1e-3 (abn-point frame 0) (abn-point frame 99))) "s = i/N: the figure doesn't close"))))
  (testing "a bank's MOD oscillator scales its generators by k = 1 − (amp + g)"
    (let [modded (merge abn-circle {:b1-m-amp 0.25 :b1-m-per 1.0})]
      (is (abn-near? 1e-4 [0.25 0.0] (abn-point (abn-frame modded 0.0) 25)) "k 0.5 at s = ¼")
      (testing "a Modulator in bank 2 multiplies by bank 2's k"
        (is (abn-near? 1e-4 [0.125 0.0]
                       (abn-point (abn-frame (merge modded {:b2-x-mode :modulator :b2-m-amp 0.5 :b2-m-per 0.0}) 0.0) 25))))))
  (testing "a Multiplier multiplies by Ofs + W at unit amplitude, Ofs in native units"
    (let [base (abn-point (abn-frame abn-circle 0.0) 2)
          times (fn [params] (abn-point (abn-frame (merge abn-circle {:b2-x-mode :multiplier :b2-x-per 0.0} params) 0.0) 2))]
      (is (abn-near? 1e-4 [(* 0.5 (first base)) (second base)] (times {:b2-x-wave :saw :b2-x-phase 0.75})))
      (is (abn-near? 1e-4 [(* 3.7767 (first base)) (second base)] (times {:b2-x-wave :saw :b2-x-phase 0.75 :b2-x-ofs 0.0001})))
      (is (abn-near? 1e-4 [(- (first base)) (second base)] (times {:b2-x-wave :step :b2-x-phase 0.25})))))
  (testing "a Fixed Multiplier is the sine at s = 1, unit amplitude, one factor for the frame"
    (let [base (abn-frame abn-circle 0.0)
          fixed (abn-frame (merge abn-circle {:b2-y-mode :fixed-multiplier :b2-y-phase 0.0 :b2-y-per (+ 1.0 (/ 1.0 12.0)) :b2-y-ofs 0.3}) 0.0)]
      (doseq [i (range 100)
              :let [[x y] (abn-point base i)]]
        (is (abn-near? 1e-4 [x (* 0.5 y)] (abn-point fixed i))))))
  (testing "the wave shapes at q = frac(|u|)"
    (doseq [[wave phase w] [[:triangle 0.125 -0.5] [:triangle 0.75 0.0] [:square 0.125 1.0] [:square 0.375 0.0]
                            [:square 0.625 -1.0] [:square 0.875 0.0] [:saw 0.25 -0.5] [:step 0.25 -1.0] [:step 0.75 1.0]
                            [:sine 0.25 1.0]]]
      (is (abn-near? 1e-4 [(* 0.5 w) 0.0]
                     (abn-point (abn-frame (merge abn-quiet {:b1-x-wave wave :b1-x-per 0.0 :b1-x-phase phase :b1-x-amp 0.5}) 0.0) 0))
          (str wave " " phase)))
    (testing "negative u reads |u|"
      (is (abn-near? 1e-4 [(* 0.5 -0.5) 0.0]
                     (abn-point (abn-frame (merge abn-quiet {:b1-x-wave :saw :b1-x-per 0.0 :b1-x-speed -0.25 :b1-x-amp 0.5}) 1.0) 0))))
    (testing "the single-phase sawtooth runs 2s − 1 across the points, whatever Per, Phase and Speed"
      (let [frame (abn-frame (merge abn-quiet {:b1-x-wave :single-saw :b1-x-per 7.0 :b1-x-phase 0.3 :b1-x-speed 1.5 :b1-x-amp 0.5}) 3.0)]
        (is (every? #(abn-near? 1e-9 [(* 0.5 (- (* 2.0 (/ (double %) 100.0)) 1.0)) 0.0] (abn-point frame %)) (range 100))))))
  (testing "bank 1's X and Y always add; a Z generator draws nothing without Use Z"
    (is (= (abn-frame abn-circle 0.0) (abn-frame (merge abn-circle {:b1-x-mode :off :b1-y-mode :multiplier}) 0.0)))
    (is (= (abn-frame abn-circle 0.0) (abn-frame (merge abn-circle {:b1-z-amp 0.5 :swap-xz? false}) 0.0)))))

(deftest abstraction-builds-a-frame-test
  (doseq [params [{} {:mirror-x? true} {:red 1.5 :green -0.2 :blue 0.3}]]
    (let [f (abn-raw params 1.0)]
      (is (true? (frame/frame? f)) (pr-str params))
      (is (every? (fn [[_ _ r g b]] (every? #(<= 0.0 (double %) 1.0) [r g b])) (frame/->vectors f))))))

(deftest add-bound-test
  (let [rng (SplittableRandom. 6)
        pick (fn [xs] (nth xs (.nextInt rng (count xs))))
        between (fn [lo hi] (+ (double lo) (* (- (double hi) (double lo)) (.nextDouble rng))))]
    (dotimes [_ 60]
      (let [params (into {:num-points (+ 4 (.nextInt rng 300))}
                         (for [b [1 2 3] a ["x" "y"] [k v] [["wave" (pick abstraction/waves)] ["per" (between 0 100)]
                                                            ["phase" (between 0 1)] ["speed" (between -2 2)]
                                                            ["amp" (between -1 1)] ["ofs" (between -1 1)]]]
                           [(keyword (str "b" b "-" a "-" k)) v]))
            bound (fn [a] (reduce + (for [b [1 2 3]] (+ (Math/abs (double (params (keyword (str "b" b "-" a "-amp")))))
                                                        (Math/abs (double (params (keyword (str "b" b "-" a "-ofs")))))))))
            seconds (between 0 60)]
        (doseq [[x y] (map abn-xy (abn-frame params seconds))]
          (is (<= (Math/abs (double x)) (+ (double (bound "x")) 1e-9)) (pr-str params seconds))
          (is (<= (Math/abs (double y)) (+ (double (bound "y")) 1e-9)) (pr-str params seconds)))))))

(defn- abn-shifted [params delta]
  (let [full (merge (presets/get-default-params :abstraction) params)]
    (reduce-kv (fn [m k v]
                 (let [n (name k)]
                   (if (.endsWith n "-speed")
                     (let [base (subs n 0 (- (count n) 6))
                           at (keyword (if (.startsWith n "rot-") base (str base "-phase")))]
                       (update m at #(+ (double %) (* (double v) (double delta)))))
                     m)))
               full full)))

(deftest time-shift-is-phase-shift-test
  (doseq [[delta params] [[2.0 {:b1-x-phase 0.1 :b1-x-speed 0.2 :b1-y-phase 0.25 :b1-y-speed -0.1 :b1-x-wave :triangle}]
                          [1.5 {:b1-x-phase 0.0 :b1-x-speed 0.5 :b1-y-phase 0.3 :b1-y-speed 0.2 :b1-y-wave :square
                                :b2-x-amp 0.2 :b2-x-per 3.0 :b2-x-phase 0.2 :b2-x-speed 0.4
                                :b1-m-amp 0.3 :b1-m-phase 0.1 :b1-m-speed 0.2 :rot-z 10.0 :rot-z-speed 30.0}]
                          [0.5 {:b1-x-speed 1.0 :b1-y-speed 1.5 :rot-x-speed 90.0 :use-z? true
                                :b1-z-amp 0.4 :b1-z-speed 0.5}]]]
    (testing (pr-str params)
      (let [later (abn-frame params (+ 1.0 (double delta)))
            shifted (abn-frame (abn-shifted params delta) 1.0)]
        (is (= (count later) (count shifted)))
        (is (every? true? (map #(abn-near? 1e-9 (abn-xy %1) (abn-xy %2)) later shifted)))))))

(deftest mirror-copies-test
  (let [params (merge abn-circle {:num-points 20 :b1-x-phase 0.1 :use-z? true :b1-z-amp 0.3 :b1-z-per 2.0})
        plain (abn-frame params 0.0)
        points (mapv #(abn-point plain %) (range 20))
        z-of (fn [i] (* 0.3 (Math/sin (* 2 Math/PI 2.0 (/ (double i) 20.0)))))]
    (doseq [[bits copies] [[{:mirror-x?  true} [(fn [_ [x y]] [(- x) y])]]
                           [{:mirror-y? true :mirror-xy? true} [(fn [_ [x y]] [x (- y)]) (fn [_ [x y]] [(- x) (- y)])]]
                           [{:swap-xz? true} [(fn [i [_ y]] [(z-of i) y])]]
                           [{:swap-yz? true :swap-xy? true} [(fn [i [x _]] [x (z-of i)]) (fn [_ [x y]] [y x])]]
                           [{:mirror-x? true :mirror-y? true :mirror-xy? true :swap-xz? true :swap-yz? true :swap-xy? true}
                            (repeat 6 nil)]]]
      (testing (pr-str bits)
        (let [frame (abn-frame (merge params bits) 0.0)
              per-copy 21]
          (is (= (* per-copy (inc (count copies))) (count frame)) "(1 + bits)·(N + 1) points")
          (doseq [c (range (inc (count copies)))
                  :let [copy (subvec frame (* c per-copy) (* (inc c) per-copy))]]
            (is (t/blanked? (first copy)))
            (is (t/blanked? (peek copy)))
            (is (not-any? t/blanked? (subvec copy 1 20)))
            (when-let [f (if (zero? c) (fn [_ p] p) (nth copies (dec c)))]
              (doseq [i (range 21)
                      :let [j (min i 19)]]
                (is (abn-near? 1e-9 (f j (points j)) (abn-xy (copy i))) (str "copy " c " point " i))))))))))

(deftest rotation-test
  (let [params (merge abn-circle {:b1-x-phase 0.1 :b1-y-per 2.0 :use-z? true :b1-z-amp 0.3 :b1-z-per 3.0})
        z-of (fn [i] (* 0.3 (Math/sin (* 2 Math/PI 3.0 (/ (double i) 100.0)))))
        flat (abn-frame params 0.0)]
    (doseq [[turn seconds f] [[{:rot-z 90.0} 0.0 (fn [_ [x y]] [(- y) x])]
                              [{:rot-z-speed 45.0} 2.0 (fn [_ [x y]] [(- y) x])]
                              [{:rot-x 90.0} 0.0 (fn [i [x _]] [x (- (z-of i))])]
                              [{:rot-y 90.0} 0.0 (fn [i [_ y]] [(z-of i) y])]
                              [{:rot-x 90.0 :rot-z 90.0} 0.0 (fn [i [x _]] [(z-of i) x])]]]
      (testing (pr-str turn)
        (let [frame (abn-frame (merge params turn) seconds)
              unturned (abn-frame params seconds)]
          (doseq [i (range 100)]
            (is (abn-near? 1e-9 (f i (abn-point unturned i)) (abn-point frame i)) (str "point " i))))))
    (testing "a flat frame turned about X shows the projection: y · cos"
      (let [frame (abn-frame (merge params {:use-z? false :rot-x 60.0}) 0.0)]
        (doseq [i (range 100)
                :let [[x y] (abn-point flat i)]]
          (is (abn-near? 1e-9 [x (* 0.5 (double y))] (abn-point frame i))))))))

(deftest blank-by-mod-test
  (let [k (fn [i] (- 1.0 (+ 0.25 (* 0.25 (Math/sin (* 2 Math/PI (/ (double i) 100.0)))))))]
    (doseq [[blank dark?] [[:falling (fn [i] (< (double (k i)) (double (if (zero? i) 0.0 (k (dec i))))))]
                           [:rising (fn [i] (> (double (k i)) (double (if (zero? i) 0.0 (k (dec i))))))]
                           [:none (constantly false)]]]
      (testing blank
        (let [frame (abn-frame (merge abn-circle {:b1-m-amp 0.25 :b1-blank blank}) 0.0)]
          (is (= (mapv dark? (range 100)) (mapv #(t/blanked? (nth frame (inc (long %)))) (range 100))))))))
  (testing "a dark point stays dark in every mirror copy"
    (let [frame (abn-frame (merge abn-circle {:b1-m-amp 0.25 :b1-blank :falling :mirror-x? true}) 0.0)]
      (is (= (subvec (mapv t/blanked? frame) 0 101) (subvec (mapv t/blanked? frame) 101 202))))))

(deftest bad-numbers-read-as-defaults-test
  (let [default (abn-frame {} 1.0)
        specs abstraction/parameters]
    (doseq [{:keys [key type]} specs
            bad (if (= :choice type) [:nonsense "sine" nil 3] [##NaN ##Inf ##-Inf "7" nil :x])]
      (is (= default (abn-frame {key bad} 1.0)) (str key " " (pr-str bad))))
    (testing "a bad colour reads as white, a bad time as 0 s"
      (doseq [bad [##NaN "7" nil]]
        (is (= default (abn-frame {:red bad} 1.0)))
        (is (= (abn-frame {} 0.0)
               (frame/->vectors (presets/generate-frame-with-params :abstraction {} {:time-ms bad :effective-beats 0.0}))))))
    (testing "out of range clamps to the range"
      (is (= (abn-frame {:b1-x-per 100.0} 1.0) (abn-frame {:b1-x-per 500.0} 1.0)))
      (is (= (abn-frame {:b2-m-amp 2.0} 1.0) (abn-frame {:b2-m-amp 9.0} 1.0)))
      (is (= 1001 (count (abn-frame {:num-points 5000} 1.0))))
      (is (= 5 (count (abn-frame {:num-points 1} 1.0)))))
    (testing "every param has a finite default, and the colour lights nothing when black"
      (is (every? #(some? (:default %)) specs))
      (is (every? t/blanked? (abn-frame {:red 0.0 :green 0.0 :blue 0.0} 1.0))))))
