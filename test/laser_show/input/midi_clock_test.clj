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

(deftest beat-from-start-continue-and-song-position-test
  (let [tick 20.8333
        beat-after (fn [d n t0] (clock/beat (clocks d n tick t0) (last-clock-ns n tick t0)))
        near? (fn [a b] (< (Math/abs (- (double a) (double b))) 1e-3))
        joined (clocks clock/initial-decoder 30 tick 0)
        t1 (* 1000 ms)
        started (-> joined (clock/step :start (* 610 ms)) (clocks 37 tick (* 620 ms)))]
    (testing "an app that joins mid-song has no downbeat, and no beat before a tempo"
      (is (nil? (clock/beat (clocks clock/initial-decoder 23 tick 0) (last-clock-ns 23 tick 0))))
      (is (false? (:downbeat? (clock/beat joined (last-clock-ns 30 tick 0))))))
    (testing "MIDI 1.0: the first Timing Clock after Start is the song's start, 24 to a quarter note"
      (let [at (last-clock-ns 37 tick (* 620 ms))
            b (clock/beat started at)]
        (is (true? (:downbeat? b)))
        (is (near? 1.5 (:beats b)) "36 clocks after the first")
        (is (near? 1.6 (:beats (clock/beat started (+ at (* 50 ms))))) "between clocks, by the tempo")
        (is (not= (:grid started) (:grid joined)))
        (is (nil? (clock/beat started (+ at (* 500 ms)))) "stopped")))
    (testing "Continue goes on from where Stop was, whatever clocks came between"
      (let [b (-> started
                  (clock/step :stop (* 1380 ms)) (clocks 31 tick (* 1390 ms))
                  (clock/step :continue (* 2030 ms)) (beat-after 6 (* 2040 ms)))]
        (is (true? (:downbeat? b)))
        (is (near? (/ (+ 37 5) 24.0) (:beats b)) "clock 37 is the next one")))
    (testing "MIDI 1.0: a Song Position of 5 sixteenths is 30 clocks in, where Continue plays from"
      (let [b (-> joined (clock/step-song-position 5) (clock/step :continue (* 640 ms)) (beat-after 3 (* 650 ms)))]
        (is (true? (:downbeat? b)))
        (is (near? (/ (+ 30 2) 24.0) (:beats b)))))
    (testing "an MMC command between Start and its first clock takes its place, not the song's start"
      (let [d (-> joined (clock/step :start (* 640 ms)) (clock/step-mmc :play) (clocks 1 tick (* 650 ms)))]
        (is (= [1 :mmc-play] (:command (clock/position d (* 650 ms)))))
        (is (= {:downbeat? true :beats 0.0} (clock/beat d (* 650 ms))))))
    (testing "a Song Position while the song plays is ignored"
      (is (= started (clock/step-song-position started 5))))
    (testing "Continue with no place known, and clocks after a gap, have no downbeat"
      (is (false? (:downbeat? (-> joined (clock/step :continue (* 640 ms)) (beat-after 3 (* 650 ms))))))
      (is (false? (:downbeat? (beat-after started 25 (+ t1 (* 2000 ms)))))))))

(deftest another-inputs-clock-starts-a-beat-of-its-own-test
  (let [tick 20.8333
        from (fn [d input] (clock/heard-from d input))
        a (-> clock/initial-decoder (from "A") (clock/step :start 0) (clocks 37 tick 0))
        t1 (+ (last-clock-ns 37 tick 0) (* 10 ms))
        song (fn [d] ((juxt :downbeat? :ticks) d))]
    (is (= [true 36] (song a)))
    (testing "clocks from B within 500 ms of A's: not A's song, nor its tempo; the command keeps its number"
      (let [b (-> a (from "B") (clocks 5 tick t1))]
        (is (= [false 4] (song b)))
        (is (not= (:grid a) (:grid b)))
        (is (= [1 :start] (:command (clock/position b t1))))
        (is (nil? (:bpm (clock/position b t1))))
        (testing "nor is where A was a place for B's Continue"
          (is (false? (:downbeat? (-> b (clock/step :stop t1) (clock/step :continue t1) (clocks 1 tick t1))))))))
    (testing "where A stopped isn't B's place either, but B's own Song Position and Start are"
      (let [stopped (clock/step a :stop t1)]
        (is (= [false 0] (song (-> stopped (from "B") (clock/step :continue t1) (clocks 1 tick t1)))))
        (is (= [true 30] (song (-> stopped (from "B") (clock/step-song-position 5) (clock/step :continue t1) (clocks 1 tick t1)))))
        (is (= [true 30] (song (-> a (from "B") (clock/step-song-position 5) (clock/step :continue t1) (clocks 1 tick t1))))
            "A's song never stopped, as when the input is changed while it plays")
        (is (= [true 0] (song (-> a (from "B") (clock/step :start t1) (clocks 1 tick t1)))))))
    (testing "a Start sent by an input with no clock of its own starts the song of the one that has"
      (let [d (-> clock/initial-decoder (from "B") (clocks 30 tick 0) (from "Pad") (clock/step :start t1) (from "B") (clocks 3 tick t1))]
        (is (= [true 2] (song d)))
        (is (= [1 :start] (:command (clock/position d t1))))))))

(defn- rand-nth* [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- walk-step
  [^SplittableRandom rng]
  (case (.nextInt rng 7)
    0 [:clocks (+ 1 (.nextInt rng 48)) (+ 10.0 (* 30.0 (.nextDouble rng))) (.nextDouble rng)]
    1 [:gap (+ 100 (.nextInt rng 900))]
    2 [:rt (rand-nth* rng [:start :continue :stop])]
    3 [:mmc (rand-nth* rng [:play :stop :pause :deferred-play :locate :record-strobe])]
    4 [:clocks 24 20.8333 0.0]
    5 [:gap 10]
    6 [:song-position (.nextInt rng 64)]))

(defn- song-step
  [{:keys [armed playing? at last-ns] :as song} kind now-ns]
  (case kind
    (:start :continue) (assoc song :armed kind)
    :stop (cond-> (assoc song :armed nil :playing? false)
            (= :start armed) (assoc :at 0))
    :timing-clock (let [lost? (and playing? last-ns (>= (- now-ns last-ns) (* 500 ms)))
                        at (cond (= :start armed) 0 lost? nil :else at)
                        playing? (or playing? (some? armed))]
                    (assoc song :armed nil :playing? playing? :last-ns now-ns
                           :heard at :at (if (and playing? at) (inc at) at)))))

(defn- song-problem
  [{:keys [playing? heard]} {:keys [ticks downbeat?]}]
  (when (and playing? (not= [(some? heard) (or heard ticks)] [downbeat? ticks]))
    (str "the song is at clock " heard ", the decoder at " ticks (when-not downbeat? ", unknown"))))

(defn- run-walk
  [steps]
  (reduce (fn [{:keys [d t] :as w} [kind a b jitter]]
            (case kind
              :clocks (let [n (long a)]
                        (loop [d d t t i 0 w w]
                          (if (= i n)
                            (assoc w :d d :t t)
                            (let [t (+ t (long (* (+ (double b) (* (double jitter) (- (mod (* 7 i) 3) 1))) ms)))
                                  d (clock/step d :timing-clock t)
                                  song (song-step (:song w) :timing-clock t)]
                              (recur d t (inc i) (-> w
                                                     (assoc :song song)
                                                     (update :problem #(or % (song-problem song d)))
                                                     (update :seen conj (clock/position d t))))))))
              :gap (assoc w :t (+ t (* (long a) ms)) :seen (conj (:seen w) (clock/position d (+ t (* (long a) ms)))))
              :song-position (-> (assoc w :d (clock/step-song-position d a))
                                 (update :song #(cond-> % (not (:playing? %)) (assoc :at (* 6 (long a))))))
              :rt (let [d (clock/step d a t)] (assoc w :d d :song (song-step (:song w) a t) :seen (conj (:seen w) (clock/position d t))))
              :mmc (let [d (clock/step-mmc d a)] (assoc w :d d :seen (conj (:seen w) (clock/position d t))))))
          {:d clock/initial-decoder :t 0 :seen [] :song {}}
          steps))

(defn- walk-problem
  [steps]
  (let [{:keys [seen problem]} (run-walk steps)
        seqs (keep (comp first :command) seen)]
    (cond
      problem problem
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
