(ns laser-show.routing.pad-timing-test
  "When a live pad press lands (06 §8.4): the window after a beat, a learned
   key's press dated by its input, and the slot rule the map pads and the
   pattern pads share."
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

(deftest schedule-slot-test
  (let [clock (fn [beats & {:as more}]
                (merge {:beats beats :running? true :playing? true :bpm 120.0 :now-ms 0 :id :p1} more))
        slot {:active :alternate :pending nil :key :style}
        press (fn [slot value & [bar? c]] (pad-timing/schedule-slot slot value bar? (or c (clock 16.5))))]
    (testing "within 50 ms of a beat: it lands at once"
      (is (= {:active :chase :pending nil :landed [:chase]} (press slot :chase false (clock 16.04)))))
    (testing "otherwise it waits for the next beat, under the slot's key"
      (is (= {:active :alternate :pending {:id :p1 :style :chase :at-beat 17.0 :bar? false} :landed []}
             (press slot :chase))))
    (testing "or the next bar"
      (is (= {:id :p1 :style :off :at-beat 20.0 :bar? true} (:pending (press slot :off true (clock 17.0))))))
    (let [waiting (press slot :chase)]
      (testing "another press replaces the waiting one"
        (is (= {:active :alternate :pending {:id :p2 :style :swap :at-beat 17.0 :bar? false} :landed []}
               (press (assoc waiting :key :style) :swap false (clock 16.6 :id :p2)))))
      (testing "pressing the value in use cancels it"
        (is (= {:active :alternate :pending nil :landed []} (press (assoc waiting :key :style) :alternate false (clock 16.6)))))
      (testing "one already due lands first"
        (is (= {:active :chase :pending {:id :p1 :style :swap :at-beat 18.0 :bar? false} :landed [:chase]}
               (press (assoc waiting :key :style) :swap false (clock 17.5))))
        (is (= {:active :chase :pending nil :landed [:chase]} (press (assoc waiting :key :style) :chase false (clock 17.5)))
            "and then it is the value in use: nothing more")))
    (testing "nil is a value like any other (the pattern pads' As set)"
      (is (= {:active nil :pending nil :landed []} (press {:active nil :key :style} nil)))
      (is (= {:active nil :pending nil :landed [nil]} (press slot nil false (clock 16.5 :running? false)))))
    (testing "no clock thread, the transport stopped, no tempo: at once"
      (doseq [c [(clock 16.5 :running? false) (clock 16.5 :playing? false) (clock 16.5 :bpm 0.0) (clock 16.5 :bpm nil)]]
        (is (= {:active :chase :pending nil :landed [:chase]} (press slot :chase false c)))))
    (testing "a learned key's press counts from when it was played"
      (is (= [:chase] (:landed (press slot :chase false (clock 16.2 :now-ms 1100 :input-time 1000))))))
    (testing "a waiting switch is named: the clock's :id, else a new one"
      (is (uuid? (get-in (press slot :chase false (dissoc (clock 16.5) :id)) [:pending :id]))))))
