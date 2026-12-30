(ns laser-show.timeline.keyframe-curves-test
  "Keyframes turned into automation play what the keyframes played: worked
   examples, what stays as keyframes, and a seeded property against
   eval-keyframe. KEYFRAME_CURVES_FUZZ_SEED=<seed> one seed,
   KEYFRAME_CURVES_FUZZ_SEEDS=<n> 1 to n."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.param-curves :as curves]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.keyframe-curves :as keyframe-curves]
            [laser-show.timeline.poses :as poses])
  (:import [java.util SplittableRandom]))

(defn- scale-fx
  [km]
  {:id :e :effect-id :scale :enabled? true :params {:x-scale 4.0 :y-scale 4.0}
   :keyframe-modulator (merge kf/default-config {:enabled? true} km)})

(def ^:private rise
  [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.5} :interpolation :ease-in-out}
   {:position 1.0 :params {:x-scale 3.0 :y-scale 1.5} :interpolation :linear}])

(defn- turning
  [km]
  {:id :e :effect-id :rotation :enabled? true :params {:angle 0.0}
   :keyframe-modulator (merge kf/default-config
                              {:enabled? true :keyframes [{:position 0.0 :params {:angle 0.0}} {:position 1.0 :params {:angle 90.0}}]} km)})

(defn- x-curve [result] (get-in result [:effect :automation :x-scale]))

(defn- same-points?
  [want got]
  (and (= (count want) (count got))
       (every? true? (map (fn [[b v s] [b' v' s']] (and (close? b b') (close? v v') (= s s'))) want got))))

(deftest keyframes-become-a-curve-test
  (testing "once: one cycle, held after it"
    (let [{:keys [effect notes] :as r} (keyframe-curves/converted (scale-fx {:loop-mode :once :keyframes rise}) 8.0 120.0)]
      (is (same-points? [[0.0 0.6 :ease-in-out] [4.0 0.8]] (x-curve r)))
      (is (not (contains? effect :keyframe-modulator)))
      (is (= {:x-scale 1.0 :y-scale 1.5} (:params effect)) "the first keyframe's values, not the unused old ones")
      (is (= #{:x-scale} (set (keys (:automation effect)))) "a parameter that never changes gets no curve")
      (is (= #{} notes))))
  (testing "a loop repeats to the clip's end, its last cycle whole"
    (is (same-points? [[0.0 0.6 :ease-in-out] [4.0 0.8] [4.0 0.6 :ease-in-out] [8.0 0.8]]
                      (x-curve (keyframe-curves/converted (scale-fx {:keyframes rise}) 8.0 120.0))))
    (is (same-points? [[0.0 0.6 :ease-in-out] [4.0 0.8] [4.0 0.6 :ease-in-out] [8.0 0.8]]
                      (x-curve (keyframe-curves/converted (scale-fx {:keyframes rise}) 6.0 120.0)))))
  (testing "a clamped loop holds its ends between cycles"
    (is (same-points? [[0.0 0.6] [1.0 0.6] [3.0 0.8] [4.0 0.8]]
                      (x-curve (keyframe-curves/converted
                                (scale-fx {:keyframes [{:position 0.75 :params {:x-scale 3.0}}
                                                       {:position 0.25 :params {:x-scale 1.0}}]})
                                4.0 120.0)))))
  (testing "seconds are read at the tempo, and said"
    (let [r (keyframe-curves/converted (scale-fx {:loop-mode :once :time-unit :seconds :period 2.0 :keyframes rise}) 8.0 120.0)]
      (is (same-points? [[0.0 0.6 :ease-in-out] [4.0 0.8]] (x-curve r)))
      (is (= #{:seconds} (:notes r))))))

(deftest what-a-curve-cannot-hold-stays-keyframes-test
  (doseq [[why km bpm note] [["a spatial driver" {:driver :pos-x} 120.0 :spatial]
                             ["a press restarts it" {:restart-on :hit} 120.0 :press]
                             ["seconds with no tempo" {:time-unit :seconds} nil :tempo]
                             ["far too many cycles" {:period 0.001} 120.0 :fast]
                             ["wrapped, played once" {:loop-mode :once :edge-behavior :wrap} 120.0 :wrap]]]
    (let [fx (scale-fx (assoc km :keyframes rise))]
      (is (= {:effect fx :notes #{note}} (keyframe-curves/converted fx 16.0 bpm)) why)))
  (testing "switched off, or with no parameters: untouched, nothing to say"
    (doseq [km [{:enabled? false :keyframes rise} {:keyframes []}]]
      (is (= {:effect (scale-fx km) :notes #{}} (keyframe-curves/converted (scale-fx km) 16.0 120.0)))))
  (testing "one value outside its range: that parameter stays, the others convert"
    (let [fx (scale-fx {:loop-mode :once
                        :keyframes [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.0}}
                                    {:position 1.0 :params {:x-scale 3.0 :y-scale 99.0}}]})
          {:keys [effect notes] :as r} (keyframe-curves/converted fx 8.0 120.0)]
      (is (= #{:values} notes))
      (is (same-points? [[0.0 0.6] [4.0 0.8]] (x-curve r)))
      (is (= [{:x-scale 1.0 :y-scale 1.0} {:x-scale 1.0 :y-scale 99.0}]
             (mapv :params (get-in effect [:keyframe-modulator :keyframes])))
          "the keyframes hold the converted one still")
      (is (= effect (:effect (keyframe-curves/converted effect 8.0 120.0))) "converting again changes nothing")))
  (testing "a curve it already has is kept"
    (let [fx (assoc (scale-fx {:keyframes rise}) :automation {:x-scale [[0.0 0.1]]})]
      (is (= {:x-scale [[0.0 0.1]]} (get-in (keyframe-curves/converted fx 8.0 120.0) [:effect :automation]))))))

(deftest a-still-value-plays-inside-its-range-test
  (let [km {:keyframes [{:position 0.0 :params {:x-scale 99.0}} {:position 1.0 :params {:x-scale 99.0}}]}]
    (is (= {:x-scale 5.0} (get-in (keyframe-curves/converted (scale-fx km) 8.0 120.0) [:effect :params]))
        "keyframes play it at the range's end, a plain parameter wouldn't")))

(deftest a-stale-override-does-not-silence-the-curve-test
  (let [fx (assoc (scale-fx {:keyframes rise}) :automation-off #{:x-scale :y-scale})]
    (is (= #{:y-scale} (get-in (keyframe-curves/converted fx 8.0 120.0) [:effect :automation-off])))))

(deftest a-clip-that-ends-before-its-content-converts-test
  (doseq [edge [:clamp :wrap]
          :let [clip {:id :c :type :preset :timeline/start 0.0 :timeline/duration 2.0 :timeline/offset -12.0
                      :effects [(turning {:edge-behavior edge})]}
                {:keys [item]} (keyframe-curves/item-converted clip 120.0)]]
    (is (seq (get-in item [:effects 0 :automation :angle])) (str edge))
    (is (identical? item (automation/normal-item item)))))

(deftest a-group-clip-converts-all-through-test
  (let [fx (turning {})
        clip {:id :c :type :group :timeline/start 4.0 :timeline/duration 4.0
              :items [{:id :i :type :preset :effects [{:id :g :type :group :items [fx]}]}]
              :effects [(assoc fx :id :own)]}
        {:keys [item notes]} (keyframe-curves/item-converted clip 120.0)]
    (is (= #{} notes))
    (is (= [2 2] (map #(count (get-in % [:automation :angle])) (automation/effects-in item))))
    (is (identical? item (automation/normal-item item)) "in normal form")
    (is (= {:item {:id :p :type :press} :notes #{}} (keyframe-curves/item-converted {:id :p :type :press} 120.0)))))

(deftest a-visual-editors-keyframes-come-in-as-poses-test
  (let [in (fn [km] (let [{:keys [item notes]} (keyframe-curves/item-converted
                                                {:id :c :type :preset :timeline/start 0.0 :timeline/duration 8.0 :effects [(scale-fx km)]} 120.0)]
                      [(first (:effects item)) notes]))]
    (let [[fx notes] (in {:keyframes rise})]
      (is (= (scale-fx {:keyframes rise}) fx) "as they were, looping")
      (is (= #{} notes)))
    (let [[fx notes] (in {:keyframes rise :time-unit :seconds :period 2.0 :loop-mode :once :edge-behavior :wrap})]
      (is (= [4.0 :beats] ((juxt :period :time-unit) (:keyframe-modulator fx))) "seconds read at the tempo")
      (is (poses/posed? fx))
      (is (= #{:seconds} notes)))
    (is (= #{:press} (second (in {:keyframes rise :restart-on :tap}))))
    (is (= #{:spatial} (second (in {:keyframes rise :driver :radial}))))
    (is (nil? (:keyframe-modulator (first (in {:keyframes [(first rise) (assoc (first rise) :position 1.0)]})))) "all one pose: its plain values")))

(deftest notice-text-test
  (is (nil? (keyframe-curves/notice-text #{} 120.0)))
  (is (= "Keyframes timed in seconds became beats at 120 BPM." (keyframe-curves/notice-text #{:seconds} 120.0)))
  (is (str/includes? (keyframe-curves/notice-text #{:spatial :seconds} 127.5) "127.5 BPM"))
  (is (= "Some keyframes stayed keyframes: they run across the shape, not over time; they restart on a press."
         (keyframe-curves/notice-text #{:press :spatial} 120.0))))

(def ^:private modes [:linear :exp-decay :exp-grow :ease-in-out :sine :step nil])

(defn- random-case
  [seed]
  (let [rng (SplittableRandom. (long seed))
        pick #(nth % (.nextInt rng (count %)))
        whole? (.nextBoolean rng)
        n (+ 2 (.nextInt rng 4))
        positions (cond->> (repeatedly n #(/ (.nextInt rng 17) 16.0))
                    whole? (concat [0.0 1.0]))]
    {:end (pick [4.0 6.5 16.0])
     :km {:period (pick [0.5 1.0 3.0 4.0 20.0])
          :loop-mode (pick [:loop :once])
          :edge-behavior (pick [:clamp :wrap])
          :keyframes (mapv (fn [p] {:position p
                                    :interpolation (pick modes)
                                    :params (cond-> {:y-scale (- (* 10.0 (.nextDouble rng)) 5.0)}
                                              (pos? (.nextInt rng 5)) (assoc :x-scale (- (* 10.0 (.nextDouble rng)) 5.0))
                                              true (assoc :uniform? (.nextBoolean rng)))})
                           positions)}}))

(defn- plays
  [fx beat]
  (#'effects/instance-params fx (effects/get-effect (:effect-id fx))
                             {:timing-ctx {:accumulated-beats beat :effective-beats beat :accumulated-ms (* 500.0 beat)
                                           :clip-own-beats beat}}))

(defn- mismatch
  [{:keys [km end]}]
  (let [fx (assoc (scale-fx km) :automation-off #{:x-scale})
        {:keys [effect notes]} (keyframe-curves/converted fx end 120.0)
        positions (map :position (:keyframes km))
        first-beat (* (double (:period km)) (double (apply min positions)))
        near-jump? (fn [beat]
                     (let [p (/ (mod beat (:period km)) (:period km))]
                       (some #(< (Math/abs (- p (double %))) 1e-6) (into [0.0 1.0] positions))))]
    (when-not (contains? notes :wrap)
      (or (when (contains? effect :keyframe-modulator) {:left effect})
          (some (fn [beat]
                  (let [was (plays fx beat)
                        now (plays effect beat)
                        close (if (and (= :wrap (:edge-behavior km)) (< beat first-beat)) 0.06 1e-9)]
                    (some (fn [k]
                            (let [a (was k) b (now k)]
                              (when-not (if (number? a) (< (Math/abs (- (double a) (double b))) close) (= a b))
                                {:beat beat :key k :keyframes a :curve b})))
                          [:x-scale :y-scale :uniform?])))
                (remove near-jump? (map #(* end (/ (+ % 0.5) 97.0)) (range 97))))))))

(deftest converted-curves-play-the-keyframes-property-test
  (doseq [seed (walk/seeds "KEYFRAME_CURVES_FUZZ" (range 1 61))]
    (let [c (random-case seed)]
      (is (nil? (mismatch c)) (str "KEYFRAME_CURVES_FUZZ_SEED=" seed " " (pr-str c))))))

(defn- colour-mismatch
  [seed]
  (let [rng (SplittableRandom. (long seed))
        {:keys [km end]} (random-case seed)
        channel #(nth [0.0 1.0 (.nextDouble rng)] (.nextInt rng 3))
        colours (mapv #(assoc % :params {:red (channel) :green (channel) :blue (channel)}) (:keyframes km))
        km (assoc km :edge-behavior :clamp :keyframes colours)
        fx {:id :e :effect-id :set-color :enabled? true :params {:red 1.0 :green 1.0 :blue 1.0}
            :keyframe-modulator (merge kf/default-config {:enabled? true} km)}
        {:keys [effect notes]} (keyframe-curves/converted fx end 120.0)
        near-jump? (fn [beat]
                     (let [p (/ (mod beat (:period km)) (:period km))]
                       (some #(< (Math/abs (- p (double %))) 1e-6) (into [0.0 1.0] (map :position) colours))))]
    (if (seq notes)
      (when (not= #{:fast} notes) {:notes notes})
      (first (for [beat (remove near-jump? (map #(* end (/ (+ % 0.5) 97.0)) (range 97)))
                   k [:red :green :blue]
                   :let [a (double (k (plays fx beat))) b (double (k (plays effect beat)))]
                   :when (< 0.02 (Math/abs (- a b)))]
               {:beat beat :key k :keyframes a :curve b})))))

(defn- colour-fx
  [effect-id km]
  {:id :e :effect-id effect-id :enabled? true :params {}
   :keyframe-modulator (merge kf/default-config {:enabled? true} km)})

(def ^:private red-to-blue
  [{:position 0.0 :params {:red 1.0 :green 0.0 :blue 0.0}} {:position 1.0 :params {:red 0.0 :green 0.0 :blue 1.0}}])

(deftest a-colour-converts-whole-or-not-at-all-test
  (testing "channels the effect doesn't have"
    (doseq [id [:no-such-effect :set-hue]
            :let [fx (colour-fx id {:keyframes red-to-blue})]]
      (is (= {:effect fx :notes #{:values}} (keyframe-curves/converted fx 4.0 120.0)) (str id))))
  (testing "one channel that can't be a curve keeps the others, whose mix it is part of"
    (let [fx (assoc (colour-fx :set-color {:keyframes red-to-blue}) :automation {:blue [[0.0 0.2]]} :automation-off #{:blue})]
      (is (= {:effect fx :notes #{:values}} (keyframe-curves/converted fx 4.0 120.0)))))
  (testing "poses brought in play once and need no curve, however many"
    (let [many (mapv (fn [i] {:position (/ i 79.0) :params {:red (double (mod i 2)) :green 0.0 :blue (double (mod (inc i) 2))}}) (range 80))
          {:keys [notes]} (keyframe-curves/item-converted
                           {:id :c :type :preset :timeline/start 0.0 :timeline/duration 8.0
                            :effects [(colour-fx :set-color {:keyframes many :time-unit :seconds})]} 120.0)]
      (is (= #{:seconds} notes)))))

(deftest a-colours-curves-play-its-mix-test
  (doseq [seed (walk/seeds "KEYFRAME_COLOUR_FUZZ" (range 1 61))]
    (is (nil? (colour-mismatch seed)) (str "KEYFRAME_COLOUR_FUZZ_SEED=" seed)))
  (testing "a channel equal at both ends still moves between them"
    (let [fx {:id :e :effect-id :set-color :params {}
              :keyframe-modulator (merge kf/default-config {:enabled? true :loop-mode :once
                                                            :keyframes [{:position 0.0 :params {:red 1.0 :green 0.0 :blue 0.0}}
                                                                        {:position 1.0 :params {:red 0.0 :green 0.0 :blue 1.0}}]})}
          green (get-in (keyframe-curves/converted fx 4.0 120.0) [:effect :automation :green])]
      (is (< (abs (- (/ 83.0 255.0) (curves/value-at green 2.0))) 0.01)))))

(defn- lane-mismatch
  [{:keys [km]}]
  (let [km (assoc km :driver :time :period 1.0 :loop-mode :loop)
        specs (effects/automatable-specs :scale)
        shown (into {} (map (fn [k] [k (keyframe-curves/shown-curve km k (specs k))])) [:x-scale :y-scale :uniform?])]
    (some (fn [i]
            (let [p (/ (+ i 0.3) 97.0)
                  played (merge (effects/get-default-params :scale) (kf/params-at km p))]
              (some (fn [[k pts]]
                      (let [v (curves/value-at pts p)
                            want (curves/unscaled (played k) (specs k))]
                        (when-not (< (Math/abs (- want v)) 1e-9) {:position p :key k :plays want :shown v})))
                    shown)))
          (range 97))))

(deftest shown-curve-is-what-plays-test
  (doseq [seed (walk/seeds "KEYFRAME_LANE_FUZZ" (range 1 61))]
    (let [c (random-case seed)]
      (is (nil? (lane-mismatch c)) (str "KEYFRAME_LANE_FUZZ_SEED=" seed " " (pr-str (:km c))))))
  (testing "across a shape: a missing number is its default, an on/off keeps its first"
    (let [specs (effects/automatable-specs :scale)
          km {:driver :pos-x :edge-behavior :clamp
              :keyframes [{:position 0.0 :params {:uniform? true}} {:position 1.0 :params {:x-scale 3.0 :uniform? false}}]}]
      (is (same-points? [[0.0 0.6] [1.0 0.8]] (keyframe-curves/shown-curve km :x-scale (specs :x-scale))))
      (is (every? #(= 1.0 (second %)) (keyframe-curves/shown-curve km :uniform? (specs :uniform?)))))))
