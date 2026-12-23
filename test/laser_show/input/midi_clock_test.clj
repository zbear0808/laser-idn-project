(ns laser-show.input.midi-clock-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.input.midi-clock :as clock]
            [laser-show.test-support.retained :as retained]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private ms 1000000)

(defn- clocks
  [decoder n interval-ms t0-ns]
  (reduce (fn [d i] (clock/step d :timing-clock (+ t0-ns (long (* i interval-ms ms)))))
          decoder
          (range n)))

(defn- last-clock-ns [n interval-ms t0-ns]
  (+ t0-ns (long (* (dec n) interval-ms ms))))

(deftest tempo-from-ticks-test
  (testing "24 clocks 20.833 ms apart are 120 BPM (MIDI 1.0: 24 clocks a quarter note)"
    (let [d (clocks clock/initial-decoder 24 20.8333 0)]
      (is (= {:state :running :bpm 120.0 :command nil}
             (clock/position d (last-clock-ns 24 20.8333 0))))))
  (testing "20.80 ms apart: 120.2, rounded to 0.1 BPM"
    (is (= 120.2 (:bpm (clock/position (clocks clock/initial-decoder 24 20.80 0) (last-clock-ns 24 20.80 0))))))
  (testing "the mean of the last 24 intervals: a slower beat later wins"
    (let [d (-> clock/initial-decoder (clocks 24 20.8333 0) (clocks 25 25.0 (* 520 ms)))]
      (is (= 100.0 (:bpm (clock/position d (last-clock-ns 25 25.0 (* 520 ms))))))))
  (testing "fewer than 24 clocks: no tempo yet"
    (is (nil? (:bpm (clock/position (clocks clock/initial-decoder 23 20.8333 0) (last-clock-ns 23 20.8333 0))))))
  (testing "no clock for 500 ms: stopped, the tempo kept"
    (let [d (clocks clock/initial-decoder 24 20.8333 0)
          at (last-clock-ns 24 20.8333 0)]
      (is (= :running (:state (clock/position d (+ at (* 499 ms))))))
      (is (= {:state :stopped :bpm 120.0 :command nil} (clock/position d (+ at (* 500 ms)))))
      (testing "and clocks after the gap start a new tempo"
        (let [d2 (clocks d 2 25.0 (+ at (* 900 ms)))]
          (is (nil? (:bpm (clock/position d2 (+ at (* 925 ms)))))))))))

(deftest a-clock-that-never-stops-keeps-one-beat-test
  (let [d (clocks clock/initial-decoder 1000 20.8333 0)]
    (is (= 120.0 (:bpm (clock/position d (last-clock-ns 1000 20.8333 0)))))
    (is (= 25 (count (:clocks d)) (retained/held (:clocks d))) "25 ticks, 24 intervals: the older ones can be collected")))

(deftest start-waits-for-the-next-clock-test
  (testing "MIDI 1.0 (Start or Continue): the sequence starts at the next Timing Clock"
    (let [d (-> clock/initial-decoder (clocks 24 20.8333 0) (clock/step :start (* 500 ms)))]
      (is (nil? (:command (clock/position d (* 500 ms)))) "pending")
      (is (= [1 :start] (:command (clock/position (clock/step d :timing-clock (* 502 ms)) (* 502 ms)))))))
  (testing "Continue too"
    (let [d (-> clock/initial-decoder (clock/step :continue 0) (clock/step :timing-clock ms))]
      (is (= [1 :continue] (:command (clock/position d ms))))))
  (testing "Stop is at once (MIDI 1.0: playback should stop immediately), and numbered after the start"
    (let [d (-> clock/initial-decoder
                (clock/step :start 0) (clock/step :timing-clock ms) (clock/step :stop (* 2 ms)))]
      (is (= [2 :stop] (:command (clock/position d (* 2 ms)))))))
  (testing "a Stop before the next clock cancels a pending Start"
    (let [d (-> clock/initial-decoder (clock/step :start 0) (clock/step :stop ms) (clock/step :timing-clock (* 2 ms)))]
      (is (= [1 :stop] (:command (clock/position d (* 2 ms))))))))

(deftest mmc-commands-are-numbered-with-the-clock-test
  (let [d (-> clock/initial-decoder
              (clock/step-mmc :play)
              (clock/step-mmc :pause)
              (clock/step-mmc :locate)
              (clock/step-mmc :fast-forward))]
    (is (= [2 :mmc-pause] (:command (clock/position d (* 3 ms))))
        "Play, then Pause; Locate and the others are ignored")
    (is (= [3 :mmc-stop] (:command (clock/position (clock/step-mmc d :stop) (* 4 ms)))))
    (is (= [3 :mmc-play] (:command (clock/position (clock/step-mmc d :deferred-play) (* 4 ms))))
        "RP-013 §5 03 DEFERRED PLAY: if the device does not support LOCATE, it should immediately enter playback mode")))

(defn- rand-nth* [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- walk-step
  [^SplittableRandom rng]
  (case (.nextInt rng 6)
    0 [:clocks (+ 1 (.nextInt rng 48)) (+ 10.0 (* 30.0 (.nextDouble rng))) (.nextDouble rng)]
    1 [:gap (+ 100 (.nextInt rng 900))]
    2 [:rt (rand-nth* rng [:start :continue :stop])]
    3 [:mmc (rand-nth* rng [:play :stop :pause :deferred-play :locate :record-strobe])]
    4 [:clocks 24 20.8333 0.0]
    5 [:gap 10]))

(defn- run-walk
  [steps]
  (reduce (fn [{:keys [d t] :as w} [kind a b jitter]]
            (case kind
              :clocks (let [n (long a)]
                        (loop [d d t t i 0 w w]
                          (if (= i n)
                            (assoc w :d d :t t)
                            (let [t (+ t (long (* (+ (double b) (* (double jitter) (- (mod (* 7 i) 3) 1))) ms)))
                                  d (clock/step d :timing-clock t)]
                              (recur d t (inc i) (update w :seen conj (clock/position d t)))))))
              :gap (assoc w :t (+ t (* (long a) ms)) :seen (conj (:seen w) (clock/position d (+ t (* (long a) ms)))))
              :rt (let [d (clock/step d a t)] (assoc w :d d :seen (conj (:seen w) (clock/position d t))))
              :mmc (let [d (clock/step-mmc d a)] (assoc w :d d :seen (conj (:seen w) (clock/position d t))))))
          {:d clock/initial-decoder :t 0 :seen []}
          steps))

(defn- walk-problem
  [steps]
  (let [seen (:seen (run-walk steps))
        seqs (keep (comp first :command) seen)]
    (cond
      (some #(when-let [b (:bpm %)] (not (and (Double/isFinite b) (pos? b)))) seen) "a bpm not finite and positive"
      (not= seqs (sort seqs)) "command numbers went back"
      (some (fn [[a b]] (and (= (first (:command a)) (first (:command b))) (not= (:command a) (:command b))))
            (partition 2 1 seen)) "one number, two commands"
      (some #(not (#{:running :stopped} (:state %))) seen) "a state that isn't :running or :stopped")))

(deftest clock-decoder-walk-test
  (let [seeds (walk/seeds "MIDI_CLOCK_FUZZ" (range 1 21))]
    (doseq [seed seeds]
      (let [rng (SplittableRandom. (long seed))
            steps (vec (repeatedly 40 #(walk-step rng)))]
        (when-let [problem (walk-problem steps)]
          (let [{shrunk :steps} (walk/shrink steps walk-problem)]
            (is false (str "MIDI_CLOCK_FUZZ_SEED=" seed ": " problem " " (pr-str shrunk)))))))))
