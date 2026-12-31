(ns laser-show.timeline.waves-test
  "What the timeline draws of a modulator is what it plays, or a band where the show can't
   know. WAVES_FUZZ_SEED=<seed> one seed, WAVES_FUZZ_SEEDS=<n> 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape]
            [laser-show.animation.modulator-defs :as mod-defs]
            [laser-show.animation.modulator-registry :as reg]
            [laser-show.animation.param-curves :as curves]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.waves :as waves])
  (:import [java.util SplittableRandom]))

(def ^:private x-scale (:x-scale (effects/number-specs :scale)))

(defn- fx [param & [more]] (merge {:id :e :effect-id :scale :enabled? true :params {:x-scale param :y-scale 1.0}} more))

(defn- wave [param] (:x-scale (waves/waves (fx param))))

(def ^:private clip {:id :c :timeline/start 8.0 :timeline/duration 16.0 :timeline/offset 1.0})

(defn- played
  [effect own bpm]
  (let [ctx (playback/clip-timing-ctx {:effective-beats (+ 7.0 (double own)) :tempos nil} clip bpm)]
    (:x-scale (effects/resolve-effect-params effect ctx))))

(def ^:private drawn-types [:sine :triangle :sawtooth :square :ease-in :ease-out :ease-in-out :random :decay])

(defn- random-wave
  [^SplittableRandom rng]
  (let [pick (fn [xs] (nth xs (.nextInt rng (count xs))))
        between (fn [lo hi] (+ lo (* (.nextDouble rng) (- hi lo))))]
    (merge (mod-defs/build-default-modulator (pick drawn-types) x-scale)
           {:min (between -8.0 8.0) :max (between -8.0 8.0) :period (between 0.1 6.0) :duration (between 0.1 9.0)
            :time-unit (pick [:beats :seconds]) :loop-mode (pick [:loop :once]) :once-periods (between 0.2 3.0)
            :phase (pick [0.0 (between 0.0 1.0) {:type :triangle :active? true :min 0.0 :max 1.0 :period 3.0}])})))

(deftest waves-are-what-plays-test
  (doseq [seed (walk/seeds "WAVES_FUZZ" [20261228 7 42])
          :let [rng (SplittableRandom. (long seed))]
          _ (range 60)
          :let [param (random-wave rng)
                bpm (+ 60.0 (* 100.0 (.nextDouble rng)))
                w (wave param)
                value (waves/player w bpm)]]
    (is (false? (:band? w)) (pr-str seed param))
    (doseq [_ (range 12)
            :let [own (* 16.0 (.nextDouble rng))]]
      (is (< (abs (- (curves/unscaled (played (fx param) own bpm) x-scale) (value own))) 1e-9)
          (pr-str seed own bpm param)))))

(deftest what-cannot-be-known-is-a-band-test
  (let [of (fn [type & more] (wave (merge (mod-defs/build-default-modulator type x-scale) (apply hash-map more))))]
    (is (= ["follows CC 7 on channel 2" "follows OSC /x" "follows fader 2" "plays on HIT" "plays on ACCENT" "restarts on FLASH" "across the shape"
            "its settings follow a control"]
           (mapv :note [(of :midi :cc 7 :channel 2) (of :osc :path "/x") (of :macro :slot :slider-2) (of :envelope) (of :step :source :accent)
                        (of :sine :restart-on :flash) (of :radial) (of :sine :max {:type :midi :active? true :cc 1 :channel 1})])))
    (is (= [false "spreads across Radius"] ((juxt :band? :note) (of :sine :spread 2.0 :across :radius))))
    (is (= [0.55 0.7] ((juxt :lo :hi) (of :midi :min 2.0 :max 0.5))) "from its lower end to its higher")
    (testing "every type a card offers is drawn one way or the other, and says why when it is a band"
      (doseq [{:keys [id category]} (vals @reg/!modulators) :when (not= :internal category)]
        (is (= (not (some #{id} drawn-types)) (:band? (of id)) (some? (:note (of id)))) (str id))))))

(deftest what-is-listed-test
  (let [sine (mod-defs/build-default-modulator :sine x-scale)
        listed (fn [effect] (update-vals (waves/waves effect) :name))]
    (is (= {:x-scale "Sine"} (listed (fx sine))))
    (is (= {} (listed (fx (assoc sine :active? false))) (listed (fx 1.0))))
    (is (= {} (listed (fx sine {:automation {:x-scale [[0.0 0.5]]}}))))
    (is (= {:x-scale "Sine"} (listed (fx sine {:automation {:x-scale [[0.0 0.5]]} :automation-off #{:x-scale}}))))
    (let [km {:enabled? true :driver :time :time-unit :beats :period 4.0 :keyframes [{:position 0.0 :params {:x-scale 1.0}}]}
          note (fn [more] (get-in (waves/waves (fx sine {:keyframe-modulator (merge km more)})) [:keyframes :note]))]
      (is (= {} (waves/waves (fx sine {:keyframe-modulator km}))) "a pose lane shows them")
      (is (= ["across Position X" "across Point Index" "restart on HIT" "timed in seconds"]
             (mapv note [{:driver :pos-x} {:driver :point-index} {:restart-on :hit} {:time-unit :seconds}]))))))

(deftest movers-test
  (let [sine (mod-defs/build-default-modulator :sine x-scale)
        km {:enabled? true :driver :time :time-unit :beats :period 4.0 :keyframes [{:position 0.0 :params {:x-scale 1.0}}]}
        curves {:x-scale [[0.0 0.5]] :y-scale [[0.0 0.5]] :no-such [[0.0 0.5]]}
        of (juxt :curves :overridden :keyframes? :modulators)]
    (doseq [[why expected effect] [["nothing" [0 0 false 0] (fx 1.0)]
                                   ["two curves" [2 0 false 0] (fx 1.0 {:automation curves})]
                                   ["one of them overridden" [1 1 false 0] (fx 1.0 {:automation curves :automation-off #{:y-scale}})]
                                   ["poses" [0 0 true 0] (fx 1.0 {:keyframe-modulator km})]
                                   ["keyframes across X, no modulator beside them" [0 0 true 0] (fx sine {:keyframe-modulator (assoc km :driver :pos-x)})]
                                   ["keyframes off" [0 0 false 0] (fx 1.0 {:keyframe-modulator (assoc km :enabled? false)})]
                                   ["a modulator" [0 0 false 1] (fx sine)]
                                   ["one a curve plays over" [1 0 false 0] (fx sine {:automation {:x-scale [[0.0 0.5]]}})]
                                   ["an effect from a missing add-on" [0 0 false 0] (assoc (fx sine {:automation curves}) :effect-id :no-such)]
                                   ["a group" [0 0 false 0] {:id :g :type :group :items [(fx sine)]}]]]
      (is (= expected (of (waves/movers effect))) why))))

(deftest bad-values-draw-nothing-that-throws-test
  (doseq [bad [##NaN "abc" nil {} ##Inf {:type :no-such} {:type :sine :active? true :period "abc"} 7]
          k [:min :max :period :phase :spread :duration :duty-cycle :once-periods :across :time-unit :values :source]
          type (conj drawn-types :step :midi :envelope)
          :let [w (wave (assoc (mod-defs/build-default-modulator type x-scale) k bad))]]
    (is (every? #(<= 0.0 (double %) 1.0) [(:lo w) (:hi w)]) (pr-str type k bad))
    (when-not (:band? w)
      (is (every? #(or (nil? %) (<= 0.0 (double %) 1.0)) (map (waves/player w 120.0) [0.0 1.3 9.0])) (pr-str type k bad))
      (is (or (nil? (waves/cycle-beats w 120.0)) (pos? (double (waves/cycle-beats w 120.0)))) (pr-str type k bad)))))

(deftest ends-and-cycles-test
  (let [of (fn [type & more] (wave (merge (mod-defs/build-default-modulator type x-scale) (apply hash-map more))))]
    (is (= [0.1 0.9] ((juxt :lo :hi) (of :step :values [-4 4] :min 0.0 :max 1.0))) "a palette's own")
    (is (= [2.0 1.0 nil nil] (map #(waves/cycle-beats % 120.0) [(of :sine :period 2.0) (of :sine :period 0.5 :time-unit :seconds) (of :decay) (of :sine :loop-mode :once)]))
        "played once, there is no cycle to draw as a band")))
