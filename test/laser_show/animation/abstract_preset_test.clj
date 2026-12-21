(ns laser-show.animation.abstract-preset-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t]))

(defn- abstract-at [params beats]
  (frame/->vectors (presets/generate-frame-with-params :abstract params {:effective-beats beats :time-ms 0.0})))

(defn- abstract-lit [frame]
  (mapv #(subvec % 0 2) (rest frame)))

(defn- abstract-close? [tolerance a b]
  (and (= (count a) (count b))
       (every? true? (map (fn [p q] (every? #(<= (Math/abs (- (double (p %)) (double (q %)))) tolerance) (range (count p)))) a b))))

(def ^:private abstract-base {:size 0.5 :mix 0.0 :decay 0.0 :phase-speed 0.0 :phase-2 0.0 :phase-2-speed 0.0 :x2-freq 0 :y2-freq 0})

(def ^:private abstract-figures
  [["circle" {:x-freq 1 :y-freq 1 :phase 0.25 :num-points 5} 0.0
    [[0 0.5] [0.5 0] [0 -0.5] [-0.5 0] [0 0.5]]]
   ["the circle edge-on at beat 1" {:x-freq 1 :y-freq 1 :phase 0.25 :phase-speed 0.25 :num-points 5} 1.0
    [[0 0] [0.5 -0.5] [0 0] [-0.5 0.5] [0 0]]]
   ["figure eight" {:x-freq 1 :y-freq 2 :phase 0.0 :num-points 9} 0.0
    [[0 0] [0.3536 0.5] [0.5 0] [0.3536 -0.5] [0 0]]]
   ["3-petal rose" {:x-freq 4 :y-freq 4 :x2-freq -2 :y2-freq -2 :mix 0.5 :phase 0.25 :num-points 13} 0.0
    [[0 0.5] [0 0] [-0.4330 -0.25]]]
   ["harmonograph spiral" {:x-freq 1 :y-freq 1 :phase 0.25 :decay (Math/log 2.0) :num-points 5} 0.0
    [[0 0.5] [0.4204 0] [0 -0.3536] [-0.2973 0] [0 0.25]]]])

(deftest figures-match-their-closed-form-test
  (doseq [[figure params beats expected] abstract-figures
          :let [n (long (:num-points params))
                every (long (Math/ceil (/ 15.0 (dec n))))
                fine (inc (* every (dec n)))]]
    (testing figure
      (let [frame (abstract-at (merge abstract-base params {:num-points fine}) beats)
            lit (abstract-lit frame)]
        (is (= (inc fine) (count frame)))
        (is (abstract-close? 1e-4 expected (mapv #(lit (* every (long %))) (range (count expected))))
            (pr-str lit))))))

(deftest drift-is-a-phase-shift-test
  (doseq [[v w beats] [[0.25 0.0 1.0] [0.0625 -0.3 2.5] [-1.0 0.7 3.3] [0.4 0.4 13.75]]]
    (testing [v w beats]
      (let [params (merge abstract-base {:x-freq 3 :y-freq 2 :x2-freq -5 :y2-freq 7 :mix 0.4 :phase 0.1 :phase-2 0.6})
            moved (abstract-at (assoc params :phase-speed v :phase-2-speed w) beats)
            shifted (abstract-at (assoc params
                                        :phase (mod (+ 0.1 (* v beats)) 1.0)
                                        :phase-2 (mod (+ 0.6 (* w beats)) 1.0))
                                 0.0)]
        (is (abstract-close? 1e-9 shifted moved))))))

(deftest figure-closes-without-decay-test
  (doseq [params [{} {:x-freq 5 :y-freq 4 :phase 0.3}
                  {:x-freq 7 :y-freq 3 :x2-freq -11 :y2-freq 12 :mix 0.65 :phase-2 0.2 :phase-speed 0.3 :size 1.0}
                  {:x-freq 1 :y-freq 12 :num-points 16 :size 0.1}]]
    (testing (pr-str params)
      (let [full (merge (presets/get-default-params :abstract) params)
            frame (abstract-at params 1.7)
            size (double (:size full))
            lit (rest frame)]
        (is (= (inc (long (:num-points full))) (count frame)))
        (is (t/blanked? (first frame)))
        (is (= (subvec (first frame) 0 2) (subvec (first lit) 0 2)) "the blanked point sits at point 0")
        (is (abstract-close? 1e-9 [(first lit)] [(last lit)]) "the last lit point is the first")
        (is (every? (fn [[x y]] (and (<= (Math/abs (double x)) (+ size 1e-12)) (<= (Math/abs (double y)) (+ size 1e-12)))) lit)
            "inside size"))))
  (testing "a black colour lights nothing"
    (is (every? t/blanked? (abstract-at {:red 0.0 :green 0.0 :blue 0.0 :mix 0.5 :x2-freq 3} 2.0)))))

(deftest bad-numbers-read-as-defaults-test
  (let [default (abstract-at {} 0.0)]
    (doseq [k [:x-freq :y-freq :phase :phase-speed :x2-freq :y2-freq :mix :phase-2 :phase-2-speed
               :decay :size :num-points :red :green :blue]
            bad [##NaN ##Inf ##-Inf "7" nil :x]]
      (is (= default (abstract-at {k bad} 0.0)) (str k " " (pr-str bad))))
    (testing "a bad beat reads as beat 0"
      (doseq [bad [##NaN ##Inf "7" nil]]
        (is (= default (abstract-at {} bad)))))
    (testing "out of range clamps to the range"
      (is (= (abstract-at {:x-freq 12} 0.0) (abstract-at {:x-freq 99} 0.0)))
      (is (= (abstract-at {:y2-freq -12} 0.0) (abstract-at {:y2-freq -40} 0.0)))
      (is (= (abstract-at {:size 1.0} 0.0) (abstract-at {:size 3.0} 0.0)))
      (is (= (abstract-at {:mix 0.0} 0.0) (abstract-at {:mix -2.0} 0.0)))
      (is (= 513 (count (abstract-at {:num-points 5000} 0.0))))
      (is (= 17 (count (abstract-at {:num-points 2} 0.0)))))
    (testing "a fractional frequency rounds to a whole one, so the figure still closes"
      (is (= (abstract-at {:x-freq 4} 0.0) (abstract-at {:x-freq 3.7} 0.0))))))
