(ns laser-show.animation.cue-timing-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]))

(def ^:private no-loop {:enabled? false :start 0.0 :duration 4.0})

(deftest tempo-is-a-finite-positive-bpm-or-nil-test
  (is (= 128.0 (cue-timing/tempo 128.0)))
  (is (= 90.0 (cue-timing/tempo 90)) "a long, as a double")
  (doseq [bad [nil ##NaN ##Inf ##-Inf "128" 0.0 -40.0]]
    (is (nil? (cue-timing/tempo bad)) (pr-str bad))))

(deftest positive-is-a-finite-number-above-0-or-nil-test
  (is (= 0.5 (cue-timing/positive 0.5)))
  (is (= 3.0 (cue-timing/positive 3)) "a long, as a double")
  (is (instance? Double (cue-timing/positive 3)))
  (doseq [bad [nil ##NaN ##Inf ##-Inf "3" 0 0.0 -0.0 -1.0]]
    (is (nil? (cue-timing/positive bad)) (pr-str bad))))

(deftest finite-in-clamps-a-finite-number-or-gives-the-default-test
  (is (= 0.25 (cue-timing/finite-in 0.25 0.0 1.0 1.0)))
  (is (= 1.0 (cue-timing/finite-in 7 0.0 1.0 0.5)) "a long past the top: the top")
  (is (= 0.0 (cue-timing/finite-in -3.0 0.0 1.0 0.5)) "past the bottom: the bottom")
  (is (= 9.0 (cue-timing/finite-in ##NaN 0.0 1.0 9.0)) "the default is not clamped")
  (doseq [bad [nil ##NaN ##Inf ##-Inf "0.5"]]
    (is (= 0.5 (cue-timing/finite-in bad 0.0 1.0 0.5)) (pr-str bad))))

(deftest finite-or-is-a-finite-number-or-the-default-test
  (is (= 30.0 (cue-timing/finite-or 30 45.0)) "a long as a double")
  (is (= -2.5 (cue-timing/finite-or -2.5 45.0)))
  (doseq [bad [nil ##NaN ##Inf ##-Inf "30"]]
    (is (= 45.0 (cue-timing/finite-or bad 45.0)) (pr-str bad))))

(defn- timeline-at [beats]
  {:timeline? true :accumulated-beats beats :accumulated-ms 0.0
   :phase-offset 0.0 :phase-offset-target 0.0 :last-frame-time 0})

(defn- tick
  ([t delta-beats cfg loop] (tick t delta-beats cfg loop 120.0))
  ([t delta-beats cfg loop bpm]
   (cue-timing/update-cue-timing t (long (* delta-beats (/ 60000.0 bpm))) bpm 4.0 loop cfg)))

(deftest timeline-update-examples-test
  (testing "a timeline at 15.9 beats, 0.2 on: it ends at its length, or loops instead"
    (let [r (tick (timeline-at 15.9) 0.2 {:length 16.0} no-loop)]
      (is (= 16.0 (:accumulated-beats r)))
      (is (true? (:ended? r))))
    (let [r (tick (timeline-at 15.9) 0.2 {:length 32.0} {:enabled? true :start 0.0 :duration 16.0})]
      (is (< (Math/abs (- 0.1 (:accumulated-beats r))) 1e-9) "loops instead of ending")
      (is (not (:ended? r))))
    (let [r (tick (assoc (timeline-at 7.0) :paused? true) 0.5 {:length 32.0} no-loop)]
      (is (= 7.0 (:accumulated-beats r)) "paused cues don't move"))
    (let [t (assoc (timeline-at 3.3) :phase-offset-target 0.4)]
      (is (= 0.0 (:phase-offset (tick t 0.5 {:length 32.0} no-loop))) "no phase glide"))
    (testing "a locked tempo is the bpm the cue advances at"
      (let [r (cue-timing/update-cue-timing (timeline-at 0.0) 500 120.0 4.0 no-loop {:length 32.0})]
        (is (< (Math/abs (- 1.0 (:accumulated-beats r))) 1e-9)))))
  (testing "an ended cue stays put"
    (let [r (tick (assoc (timeline-at 16.0) :ended? true) 1.0 {:length 16.0} no-loop)]
      (is (= 16.0 (:accumulated-beats r))))))

(deftest a-loop-that-isnt-numbers-is-off-test
  (let [step (fn [lp] (:accumulated-beats (tick (timeline-at 3.0) 1.0 {:length 16.0} lp)))]
    (is (== 0.0 (step {:enabled? true :start 0.0 :duration 4.0})) "a loop over beats 0-4 takes 3 + 1 back to 0")
    (testing "review 03 #4: one whose start or duration isn't a finite number counts as switched off: 3 + 1 is 4"
      (doseq [lp [{:enabled? true :start nil :duration 4.0}
                  {:enabled? true :start "0" :duration 4.0}
                  {:enabled? true :start 0.0}
                  {:enabled? true :start 0.0 :duration :four}
                  {:enabled? true :start 0.0 :duration ##NaN}
                  {:enabled? true :start ##-Inf :duration 4.0}
                  {:enabled? true :start 0.0 :duration ##Inf}]]
        (is (== 4.0 (step lp)) (pr-str lp))))
    (testing "whole numbers and ratios are numbers"
      (is (== 0.0 (step {:enabled? true :start 0 :duration 4})))
      (is (== 0.5 (step {:enabled? true :start 1/2 :duration 7/2})) "3 + 1 reaches its end at 4: back at its start"))))

(deftest a-held-timeline-past-its-length-moves-to-it-test
  (testing "its show made shorter under it: a paused one moves to the new end, still paused"
    (let [r (tick (assoc (timeline-at 10.0) :paused? true) 0.5 {:length 6.0} no-loop)]
      (is (= [6.0 true] ((juxt :accumulated-beats :paused?) r)))))
  (testing "an ended one, its end not handled yet, too"
    (is (= 6.0 (:accumulated-beats (tick (assoc (timeline-at 16.0) :ended? true) 0.5 {:length 6.0} no-loop)))))
  (testing "a playing one ends there, as it did"
    (is (= [6.0 true] ((juxt :accumulated-beats :ended?) (tick (timeline-at 10.0) 0.5 {:length 6.0} no-loop)))))
  (testing "a playing one in a loop that reaches past the end plays on to the loop's end, as it did"
    (is (= 7.5 (:accumulated-beats (tick (timeline-at 7.0) 0.5 {:length 6.0} {:enabled? true :start 4.0 :duration 4.0})))))
  (testing "a cue that isn't a timeline has no end"
    (is (= 10.0 (:accumulated-beats (tick {:paused? true :accumulated-beats 10.0 :last-frame-time 0} 0.5 {:length 6.0} no-loop))))))

(deftest timeline-cue-ignores-phase-alignment-test
  (let [t (assoc (timeline-at 3.3) :phase-offset 0.0)]
    (is (identical? t (cue-timing/align-cue-timing-phase t))))
  (is (not= 0.0 (:phase-offset-target (cue-timing/align-cue-timing-phase
                                       {:accumulated-beats 3.3 :phase-offset 0.0 :phase-offset-target 0.0})))
      "other cues still align"))

(deftest timing-context-is-relative-test
  (let [t0 (System/currentTimeMillis)
        t (-> (cue-timing/start-timing t0 0.0 {})
              (cue-timing/update-cue-timing t0 120.0 4.0 no-loop)
              (cue-timing/update-cue-timing (+ t0 1000) 120.0 4.0 no-loop))
        ctx (cue-timing/get-cue-timing-context t 120.0)]
    (is (not (contains? ctx :trigger-time)) "no wall-clock time in a timing context")
    (is (= 1000.0 (:accumulated-ms ctx)))
    (is (< (Math/abs (- 2.0 (:accumulated-beats ctx))) 1e-9))
    (is (not (contains? (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 120.0)
                        :trigger-time)))))

(deftest phase-glide-is-the-same-for-both-clocks-test
  (let [start {:accumulated-beats 0.0 :accumulated-ms 0.0 :phase-offset 0.0
               :phase-offset-target 0.25 :last-frame-time 0}
        expected (+ 0.25 (* -0.25 (Math/exp -0.25)))]
    (testing "1 beat with a resync rate of 4 beats: exponential decay toward the target"
      (is (< (Math/abs (- expected (:phase-offset (cue-timing/update-cue-timing start 500 120.0 4.0 no-loop)))) 1e-12))
      (is (< (Math/abs (- expected (:phase-offset (cue-timing/update-global-clock start 500 120.0 4.0)))) 1e-12)))
    (testing "within 0.02 beats of the target it snaps"
      (let [near (assoc start :phase-offset 0.24)]
        (is (= 0.25 (:phase-offset (cue-timing/update-cue-timing near 500 120.0 4.0 no-loop))))
        (is (= 0.25 (:phase-offset (cue-timing/update-global-clock near 500 120.0 4.0))))))))

(deftest align-phase-targets-test
  (testing "the target moves the phase to the nearest whole beat, the shorter way"
    (doseq [[timing target] [[{:accumulated-beats 3.3 :phase-offset 0.0} -0.3]
                             [{:accumulated-beats 4.7 :phase-offset 0.1} 0.3]
                             [{:effective-beats 2.25 :accumulated-beats 9.0 :phase-offset 0.05} -0.2]]]
      (is (< (Math/abs (- target (:phase-offset-target (cue-timing/align-cue-timing-phase timing)))) 1e-9) (pr-str timing))
      (is (< (Math/abs (- target (:phase-offset-target (cue-timing/align-global-clock-phase timing)))) 1e-9) (pr-str timing)))))

(deftest non-timeline-cue-unchanged-test
  (let [t (cue-timing/create-cue-timing-state 0 2.25)
        r (-> t
              (cue-timing/update-cue-timing 0 120.0 4.0 no-loop)
              (cue-timing/update-cue-timing 500 120.0 4.0 no-loop))]
    (is (= 0.25 (:phase-offset-target t)))
    (is (< (Math/abs (- 1.0 (:accumulated-beats r))) 1e-9))
    (is (< 0.0 (:phase-offset r) 0.25) "glides toward the global phase")
    (is (not (:ended? r))))
  (testing "the 5-arity (no timeline cfg) still works and never ends"
    (let [r (cue-timing/update-cue-timing {:accumulated-beats 100.0 :accumulated-ms 0.0 :phase-offset 0.0
                                           :phase-offset-target 0.0 :last-frame-time 0}
                                          500 120.0 4.0 no-loop)]
      (is (not (:ended? r))))))

(deftest activate-deactivate-match-grid-behaviour-test
  (let [r (random-uuid)
        p (cue-timing/activate-cue {:active-cues {}} [1 2] r {:timeline? false})]
    (is (true? (:playing? p)))
    (is (= [1 2] (:active-cell p)))
    (is (= {:run r} (get-in p [:active-cues [1 2]])) "an intent: the show clock starts the run")
    (let [p2 (cue-timing/deactivate-cue p [1 2])]
      (is (false? (:playing? p2)))
      (is (empty? (:active-cues p2)))))
  (testing "timeline intents say where to start"
    (is (= {:run :r :timeline? true :start-beat 8.0}
           (get-in (cue-timing/activate-cue {} [0 0] :r {:timeline? true :start-beat 8}) [:active-cues [0 0]]))))
  (testing "deactivating one of two keeps playing"
    (let [p (-> {} (cue-timing/activate-cue [0 0] :r1 {}) (cue-timing/activate-cue [1 0] :r2 {}) (cue-timing/deactivate-cue [1 0]))]
      (is (true? (:playing? p)))
      (is (= [0 0] (:active-cell p))))))

(deftest deactivation-never-starts-transport-test
  (let [a [0 0]
        b [1 0]
        ia {:run :ra :timeline? true :start-beat 0.0 :seek {:id :s :beat 2.0}}
        ib {:run :rb :decay-beats 1.0 :hold? false}
        two (fn [playing? focus] {:playing? playing? :active-cell focus :active-cues {a ia b ib}})]
    (testing "one of two goes: the gate stays as it was (Stop holds the other), the other intent as it was"
      (doseq [playing? [true false]]
        (is (= {:playing? playing? :active-cell b :active-cues {b ib}} (cue-timing/deactivate-cue (two playing? a) a))
            (str "the focused cell, playing? " playing?))
        (is (= {:playing? playing? :active-cell a :active-cues {a ia}} (cue-timing/deactivate-cue (two playing? a) b))
            (str "another cell keeps the focus, playing? " playing?))))
    (testing "the last one goes: the gate closes, and nothing has the focus"
      (doseq [playing? [true false]]
        (is (= {:playing? false :active-cell nil :active-cues {}}
               (-> (two playing? a) (cue-timing/deactivate-cue b) (cue-timing/deactivate-cue a)))
            (str "playing? " playing?))))
    (testing "no intent at the cell: nothing changes"
      (let [empty-play {:playing? true :active-cell nil :active-cues {}}
            held (two false a)]
        (is (identical? empty-play (cue-timing/deactivate-cue empty-play a)) "Play with no cue stays on")
        (is (identical? held (cue-timing/deactivate-cue held [5 5])) "held cues stay held")
        (is (identical? held (cue-timing/deactivate-cue held nil)))))))

(deftest position-ids-test
  (testing "the ids of the requests that put the cue at cell where it is: the restart's and its own seek's"
    (is (= {:restart nil :seek nil} (cue-timing/position-ids {} [0 0])) "nil before each, never left out")
    (is (= {:restart nil :seek nil} (cue-timing/position-ids {:active-cues {[0 0] {:run :r}}} [0 0])))
    (let [pb {:requests {:restart {:id :k} :align {:id :al} :shift {:id :sh :offset 0.5}}
              :active-cues {[0 0] {:run :r :seek {:id :s1 :beat 2.0}}
                            [1 0] {:run :b :seek {:id :s2 :beat 4.0}}}}]
      (is (= {:restart :k :seek :s1} (cue-timing/position-ids pb [0 0])) "align and shift don't move a timeline")
      (is (= {:restart :k :seek :s2} (cue-timing/position-ids pb [1 0])) "each cell its own seek")
      (is (= {:restart :k :seek nil} (cue-timing/position-ids pb [2 0]))))))

(deftest start-after-stop-lets-the-held-cues-go-test
  (let [a [0 0] b [1 0] k [2 0]]
    (testing "a stopped transport holding cues: only the start plays (dark-means-dark R3)"
      (is (= {:playing? true :active-cell k :active-cues {k {:run :rk}}}
             (cue-timing/activate-cue {:playing? false :active-cues {a {:run :ra} b {:run :rb}}} k :rk {}))))
    (testing "a held show timecode drives is stopped for its episode, as a Toggle stops it"
      (let [s [:show :s]]
        (is (= {:playing? true :active-cell k :active-cues {k {:run :rk}} :chase-stopped {s :e}}
               (cue-timing/activate-cue {:playing? false :active-cues {s {:chasing? true :timeline? true :chase-id :e}}}
                                        k :rk {})))))
    (testing "starting a held cue again restarts it alone"
      (is (= {:playing? true :active-cell a :active-cues {a {:run :ra2}}}
             (cue-timing/activate-cue {:playing? false :active-cell b :active-cues {a {:run :ra} b {:run :rb}}} a :ra2 {}))))
    (testing "a playing transport, or an empty one, as before"
      (is (= {:playing? true :active-cell k :active-cues {a {:run :ra} k {:run :rk}}}
             (cue-timing/activate-cue {:playing? true :active-cues {a {:run :ra}}} k :rk {})))
      (is (= {:playing? true :active-cell k :active-cues {k {:run :rk}}}
             (cue-timing/activate-cue {:playing? false :active-cues {}} k :rk {}))))))

(deftest let-go-stops-a-chase-for-its-episode-test
  (let [a [0 0] s [:show :s] k [2 0]]
    (testing "each key's intent goes; a chased one is stopped for its episode"
      (is (= {:playing? true :active-cell a :active-cues {k {:run :rk}} :chase-stopped {s :e}}
             (cue-timing/let-go {:playing? true :active-cell a
                                 :active-cues {a {:run :ra} k {:run :rk} s {:chasing? true :timeline? true :chase-id :e}}}
                                [a s]))))
    (testing "a chased intent with no episode, and a key that isn't there, stop nothing more"
      (is (= {:active-cues {}}
             (cue-timing/let-go {:active-cues {s {:chasing? true}}} [s a]))))
    (testing "no keys: playback as it was"
      (is (= {:playing? false :active-cues {a {:run :ra}}}
             (cue-timing/let-go {:playing? false :active-cues {a {:run :ra}}} []))))))

(deftest start-in-the-dark-joins-the-held-cues-test
  (let [a [0 0] k [2 0]]
    (is (= {:playing? false :active-cell k :active-cues {a {:run :ra} k {:run :rk}}}
           (cue-timing/activate-cue {:playing? false :active-cues {a {:run :ra}}} k :rk {:dark? true}))
        "BLACKOUT: the start waits with the held cues, and the transport stays stopped (R8)")
    (is (= {:playing? false :active-cell k :active-cues {k {:run :rk}}}
           (cue-timing/activate-cue {:playing? false :active-cues {}} k :rk {:dark? true}))
        "with nothing held too")))

(deftest activate-cue-writes-decay-keys-test
  (is (= {:run :r :decay-beats 1.0 :hold? true}
         (get-in (cue-timing/activate-cue {} [1 0] :r {:decay-beats 1 :hold? true}) [:active-cues [1 0]])))
  (is (= {:run :r :hold? true}
         (get-in (cue-timing/activate-cue {} [6 0] :r {:hold? true}) [:active-cues [6 0]]))
      "a held flash: no decay")
  (is (= {:run :r} (get-in (cue-timing/activate-cue {} [0 0] :r {:decay-beats nil :hold? nil}) [:active-cues [0 0]]))
      "nil keys leave the intent as before"))

(defn- plain-at
  [beats extra]
  (merge {:accumulated-beats beats :accumulated-ms 0.0 :phase-offset 0.0
          :phase-offset-target 0.0 :last-frame-time 0}
         extra))

(defn- after
  ([t delta-beats] (after t delta-beats 120.0))
  ([t delta-beats bpm]
   (cue-timing/update-cue-timing t (+ (:last-frame-time t) (* delta-beats (/ 60000.0 bpm))) bpm 4.0 no-loop)))

(deftest decay-ends-a-plain-run-test
  (testing "a plain run counted beats for ever; with :decay-beats it ends once let go"
    (let [r (after (plain-at 0.9 {:decay-beats 1.0 :hold? false}) 0.2)]
      (is (true? (:ended? r)))
      (is (< (Math/abs (- 1.1 (:accumulated-beats r))) 1e-9) "not moved back, unlike a timeline's end"))
    (is (not (:ended? (after (plain-at 0.5 {:decay-beats 1.0 :hold? false}) 0.2))) "not there yet")
    (testing "an ended run stays put"
      (let [r (after (plain-at 1.0 {:decay-beats 1.0 :hold? false :ended? true}) 1.0)]
        (is (= 1.0 (:accumulated-beats r)))))))

(deftest hold-suspends-decay-test
  (let [held (plain-at 0.0 {:decay-beats 1.0 :hold? true})
        r (reduce (fn [t _] (after t 0.4)) held (range 8))]
    (is (< (Math/abs (- 3.2 (:accumulated-beats r))) 1e-9))
    (is (not (:ended? r)) "held: never ends by decay")
    (is (true? (:ended? (after (assoc r :hold? false) 0.01)))
        ":hold? false at beat 3.2: the next tick ends it")))

(deftest decay-follows-tempo-test
  (let [r (after (plain-at 0.0 {:decay-beats 1.0 :hold? false}) 0.5 120.0)]
    (is (not (:ended? r)))
    (is (not (:ended? (after r 0.25 60.0))) "a quarter beat at 60 BPM")
    (is (true? (:ended? (after (after r 0.25 60.0) 0.25 60.0)))
        "0.5 more beats at the slower tempo: 500 ms, not the 250 ms they took at 120")))

(deftest start-timing-test
  (testing "a grid cue starts at 0 and glides toward the global beat phase"
    (is (= {:trigger-time 1000 :accumulated-beats 0.0 :accumulated-ms 0.0 :phase-offset 0.0
            :phase-offset-target 0.5 :last-frame-time 1000}
           (cue-timing/start-timing 1000 3.5 {:timeline? false}))))
  (testing "timeline cues start where asked with no glide"
    (let [t (cue-timing/start-timing 1000 3.5 {:timeline? true :start-beat 8.0})]
      (is (= [true 8.0 0.0 0.0 false]
             ((juxt :timeline? :accumulated-beats :phase-offset :phase-offset-target :paused?) t))))))

(deftest request-seek-test
  (is (= {:run :r :seek {:id :s :beat 4.0}} (cue-timing/request-seek {:run :r} 4 :s)))
  (is (= 0.0 (get-in (cue-timing/request-seek {:run :r} -2.0 :s) [:seek :beat])) "never before beat 0"))

(deftest seek-test
  (let [t (cue-timing/seek (assoc (timeline-at 16.0) :ended? true) 4.0)]
    (is (= 4.0 (:accumulated-beats t)))
    (is (not (contains? t :ended?)))))

(deftest a-wrap-marks-the-run-test
  (let [lp {:enabled? true :start 0.0 :duration 4.0}
        t (tick (timeline-at 3.5) 0.25 nil lp)]
    (is (nil? (:wrapped? t)) "inside the loop: not yet")
    (let [w (tick t 0.5 nil lp)]
      (is (true? (:wrapped? w)) "it crossed the loop's end")
      (is (< (:accumulated-beats w) 1.0))
      (is (true? (:wrapped? (tick w 0.5 nil lp))) "and stays marked"))))

(deftest seek-and-restart-forget-the-wrap-test
  (let [w (assoc (timeline-at 1.0) :wrapped? true)]
    (is (nil? (:wrapped? (cue-timing/seek w 2.0))))
    (is (nil? (:wrapped? (cue-timing/reset-cue-timing w))))))

(deftest played-ms-test
  (let [tempos [{:beat 0.0 :ms 0.0 :ms-per-beat 500.0}
                {:beat 8.0 :ms 4000.0 :ms-per-beat 1000.0}
                {:beat 10.0 :ms 6000.0 :ms-per-beat 250.0}]]
    (doseq [[expected beat ago] [[1000.0 4.0 2.0] [3000.0 4.0 6.0] [4000.0 8.0 8.0] [1000.0 9.0 1.0]
                                 [2000.0 9.0 3.0] [3000.0 12.0 5.0] [6500.0 12.0 12.0] [0.0 8.0 0.0]
                                 [-250.0 12.0 -1.0] [-500.0 2.0 -1.0]]]
      (is (= expected (cue-timing/played-ms tempos 99.0 beat ago)) (str ago " beats up to beat " beat))))
  (is (= 1500.0 (cue-timing/played-ms nil 120.0 12.0 3.0)) "no tempos kept: bpm throughout"))
