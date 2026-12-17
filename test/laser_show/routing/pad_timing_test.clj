(ns laser-show.routing.pad-timing-test
  "When a live press lands (06 §8.4): the window after a beat, and a learned
   key's press dated by its input."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.pad-timing :as pad-timing]))

(deftest switch-at-test
  (testing "06 §8.4 at 120 BPM: the window is 0.1 beat, 0.025 bar"
    (doseq [[beats bar? at] [[16.04 false nil]
                             [16.50 false 17.0]
                             [16.93 false 17.0]
                             [16.04 true nil]
                             [17.00 true 20.0]
                             [19.95 true 20.0]]]
      (is (= at (pad-timing/switch-at {:beats beats :bpm 120.0 :bar? bar? :clock? true}))
          (str beats (if bar? " bar" " beat")))))
  (testing "no clock, no tempo: at once"
    (is (nil? (pad-timing/switch-at {:beats 16.5 :bpm 120.0 :clock? false})))
    (is (nil? (pad-timing/switch-at {:beats 16.5 :bpm 0.0 :clock? true})))
    (is (nil? (pad-timing/switch-at {:beats 16.5 :bpm nil :clock? true})))
    (doseq [bpm [##NaN ##Inf ##-Inf -120.0 "120"]]
      (is (nil? (pad-timing/switch-at {:beats 16.5 :bpm bpm :clock? true})) (str "a tempo of " (pr-str bpm))))
    (doseq [beats [##NaN ##Inf ##-Inf nil "16.5"]]
      (is (nil? (pad-timing/switch-at {:beats beats :bpm 120.0 :clock? true})) (str "beats of " (pr-str beats))))
    (is (= 17.0 (pad-timing/switch-at {:beats 33/2 :bpm 120 :clock? true})) "a ratio and a long read as doubles"))
  (testing "the window follows the tempo: 0.2 beat at 240 BPM"
    (is (nil? (pad-timing/switch-at {:beats 16.15 :bpm 240.0 :clock? true})))
    (is (= 17.0 (pad-timing/switch-at {:beats 16.25 :bpm 240.0 :clock? true})))))

(deftest press-beats-test
  (testing "a press dated by its input counts from then, at most 250 ms back"
    (let [close? (fn [a b] (< (Math/abs (- (double a) (double b))) 1e-9))]
      (is (close? 16.0 (pad-timing/press-beats {:beats 16.3 :now-ms 1150 :input-time 1000} 120.0)) "150 ms: 0.3 beat")
      (is (close? 15.8 (pad-timing/press-beats {:beats 16.3 :now-ms 5000 :input-time 1000} 120.0)) "never more than 250 ms")
      (is (= 16.3 (pad-timing/press-beats {:beats 16.3 :now-ms 1000} 120.0)) "a pad press: now")
      (is (= 16.3 (pad-timing/press-beats {:beats 16.3 :now-ms 1000 :input-time 2000} 120.0)) "never ahead"))))
