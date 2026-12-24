(ns laser-show.animation.idle-keys-test
  "The params an editor hides (a preset's :idle-keys) change nothing in its frame."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(defn- idle-pick [^SplittableRandom rng xs]
  (nth xs (.nextInt rng (count xs))))

(defn- idle-value
  [^SplittableRandom rng {:keys [type min max choices]}]
  (case type
    :float (+ (double min) (* (.nextDouble rng) (- (double max) (double min))))
    :int (+ (long min) (.nextInt rng (inc (- (long max) (long min)))))
    :choice (idle-pick rng choices)
    :boolean (.nextBoolean rng)))

(defn- idle-params
  [^SplittableRandom rng parameters]
  (into {} (for [{:keys [key default min max] :as spec} parameters]
             [key (case (.nextInt rng 3)
                    0 (idle-value rng spec)
                    1 default
                    (if (and min (<= (double min) 0.0 (double max))) 0 (idle-value rng spec)))])))

(defn- idle-frame [id params ctx]
  (frame/->vectors (presets/generate-frame-with-params id params ctx)))

(defn- opens-a-multiplier?
  [params k]
  (let [[_ generator field] (re-matches #"(b\d-[xyz])-(ofs)" (name k))]
    (and field
         (zero? (double (params k)))
         (contains? #{:multiplier :fixed-multiplier} (params (keyword (str generator "-mode")))))))

(deftest hidden-params-draw-nothing-test
  (doseq [seed (walk/seeds "IDLE_FUZZ" (range 1 9))
          {:keys [id parameters idle-keys]} (filter :idle-keys presets/all-presets)]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 20]
        (let [params (assoc (idle-params rng parameters) :num-points 40)
              ctx {:time-ms (* 5000.0 (.nextDouble rng)) :effective-beats (* 10.0 (.nextDouble rng))}
              drawn (idle-frame id params ctx)
              specs (into {} (map (juxt :key identity)) parameters)]
          (doseq [k (idle-keys params)
                  :when (not (opens-a-multiplier? params k))
                  :let [changed (assoc params k (idle-value rng (specs k)))]]
            (is (= drawn (idle-frame id changed ctx))
                (str "IDLE_FUZZ_SEED=" seed " " id " " k " " (pr-str (k changed)) " in " (pr-str params)))))))))

(defn- shown-keys [id params]
  (let [{:keys [parameters idle-keys]} (presets/presets-by-id id)
        params (merge (presets/get-default-params id) params)]
    (into #{} (comp (map :key) (remove (idle-keys params))) parameters)))

(deftest defaults-show-few-rows-test
  (testing "Loops hides its second loop until it is mixed in"
    (is (not-any? (shown-keys :abstract {}) [:x2-freq :y2-freq :phase-2 :phase-2-speed]))
    (is (every? (shown-keys :abstract {:mix 0.2}) [:x2-freq :y2-freq :phase-2 :phase-2-speed])))
  (testing "Layered Waves shows less than half of its 99 params"
    (is (> 49 (count (shown-keys :abstraction {}))))
    (is (every? (shown-keys :abstraction {}) [:b1-x-amp :b1-x-wave :b1-m-amp :b2-x-amp :b2-x-mode]))
    (is (not-any? (shown-keys :abstraction {}) [:b1-z-amp :b2-x-wave :b2-m-amp])))
  (testing "a width shows its wave and its layer's pinch"
    (is (every? (shown-keys :abstraction {:b2-x-amp 0.3}) [:b2-x-wave :b2-x-per :b2-x-phase :b2-x-speed :b2-m-amp])))
  (testing "a direction that only pinches shows how it joins, and nothing else"
    (let [shown (shown-keys :abstraction {:b2-x-mode :modulator :b2-x-amp 0.3})]
      (is (contains? shown :b2-x-mode))
      (is (not-any? shown [:b2-x-amp :b2-x-ofs :b2-x-wave :b2-x-per]))))
  (testing "a multiplier's offset hides at 0, and shows when it has one"
    (is (not (contains? (shown-keys :abstraction {:b2-x-mode :multiplier}) :b2-x-ofs)))
    (is (contains? (shown-keys :abstraction {:b2-x-mode :multiplier :b2-x-ofs 0.2}) :b2-x-ofs)))
  (testing "a bad value reads as its default, so the editor doesn't throw"
    (is (= (shown-keys :abstraction {}) (shown-keys :abstraction {:b2-x-amp ##NaN :b2-x-mode "add" :use-z? nil})))))
