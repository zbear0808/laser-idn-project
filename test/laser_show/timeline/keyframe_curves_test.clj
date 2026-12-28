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
            [laser-show.timeline.keyframe-curves :as keyframe-curves])
  (:import [java.util SplittableRandom]))

(defn- scale-fx
  [km]
  {:id :e :effect-id :scale :enabled? true :params {:x-scale 4.0 :y-scale 4.0}
   :keyframe-modulator (merge kf/default-config {:enabled? true} km)})

(def ^:private rise
  [{:position 0.0 :params {:x-scale 1.0 :y-scale 1.5} :interpolation :ease-in-out}
   {:position 1.0 :params {:x-scale 3.0 :y-scale 1.5} :interpolation :linear}])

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
                             ["far too many cycles" {:period 0.001} 120.0 :fast]]]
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

(deftest a-group-clip-converts-all-through-test
  (let [fx (scale-fx {:keyframes rise})
        clip {:id :c :type :group :timeline/start 4.0 :timeline/duration 4.0
              :items [{:id :i :type :preset :effects [{:id :g :type :group :items [fx]}]}]
              :effects [(assoc fx :id :own)]}
        {:keys [item notes]} (keyframe-curves/item-converted clip 120.0)]
    (is (= #{} notes))
    (is (= [2 2] (map #(count (get-in % [:automation :x-scale])) (automation/effects-in item))))
    (is (identical? item (automation/normal-item item)) "in normal form")
    (is (= {:item {:id :p :type :press} :notes #{}} (keyframe-curves/item-converted {:id :p :type :press} 120.0)))))

(deftest notice-text-test
  (is (nil? (keyframe-curves/notice-text #{} 120.0)))
  (is (= "Keyframes timed in seconds became beats at 120 BPM." (keyframe-curves/notice-text #{:seconds} 120.0)))
  (is (str/includes? (keyframe-curves/notice-text #{:spatial :seconds} 127.5) "127.5 BPM"))
  (is (= "Some keyframes stayed keyframes: they run across the shape, not over time; they restart on a press."
         (keyframe-curves/notice-text #{:press :spatial} 120.0))))

(def ^:private modes [:linear :exp-decay :exp-grow :ease-in-out :step nil])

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

(defn- mismatch
  [{:keys [km end]}]
  (let [fx (scale-fx km)
        {:keys [effect notes]} (keyframe-curves/converted fx end 120.0)
        specs (effects/automatable-specs :scale)
        defaults (effects/get-default-params :scale)
        close (if (= :wrap (:edge-behavior km)) 0.06 1e-9)
        near-jump? (fn [beat]
                     (let [p (/ (mod beat (:period km)) (:period km))]
                       (some #(< (Math/abs (- p (double %))) 1e-6) (into [0.0 1.0] (map :position (:keyframes km))))))]
    (when-not (contains? notes :wrap)
      (or (when (contains? effect :keyframe-modulator) {:left effect})
          (some (fn [beat]
                  (let [ctx {:accumulated-beats beat :effective-beats beat :accumulated-ms (* 500.0 beat)}
                        was (merge defaults (kf/eval-keyframe (:keyframe-modulator fx) ctx))
                        now (merge defaults (:params effect)
                                   (into {} (map (fn [[k pts]] [k (curves/scaled (curves/value-at pts beat) (specs k))]))
                                         (:automation effect)))]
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
