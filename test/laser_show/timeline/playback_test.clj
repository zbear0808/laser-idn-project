(ns laser-show.timeline.playback-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.playback :as playback]))

(deftest clip-timing-ctx-test
  (testing "BPM 120, absolute beat 18, clip start 16"
    (let [ctx (playback/clip-timing-ctx {:accumulated-beats 18.0 :effective-beats 18.0 :phase-offset 0.0
                                         :accumulated-ms 9000.0 :time-ms 9000.0}
                                        {:timeline/start 16.0} 120.0)]
      (is (= {:accumulated-beats 2.0 :effective-beats 2.0 :phase-offset 0.0
              :accumulated-ms 1000.0 :time-ms 1000.0 :bpm 120.0
              :window-beats 18.0 :clip-own-beats 2.0}
             ctx)
          "local time")))
  (testing "the window position stays absolute (looping cues pass :window-beats)"
    (is (= 2.0 (:window-beats (playback/clip-timing-ctx {:effective-beats 18.5 :window-beats 2.0}
                                                        {:timeline/start 0.0} 120.0)))))
  (testing "before the clip starts, its own time is below 0, where it isn't drawn"
    (is (= -5.0 (:effective-beats (playback/clip-timing-ctx {:effective-beats 3.0} {:timeline/start 8.0} 120.0))))))

(deftest clip-timing-ctx-offset-test
  (let [ctx (playback/clip-timing-ctx {:effective-beats 3.0} {:timeline/start 2.0 :timeline/offset 2.0} 120.0)]
    (is (= 3.0 (:effective-beats ctx)) "beat 3 of a clip at 2 with offset 2: own beat 3")
    (is (= 3.0 (:accumulated-beats ctx)))
    (is (= 1500.0 (:time-ms ctx)))
    (is (= 3.0 (:window-beats ctx)) "the window stays absolute"))
  (is (= -0.5 (:effective-beats (playback/clip-timing-ctx {:effective-beats 0.5} {:timeline/start 0.0 :timeline/offset -1.0} 120.0)))
      "a negative offset: empty space before the content"))

(deftest clip-timing-ctx-carries-the-own-beat-test
  (testing "C-4: a clip's effects read their envelopes at its own beat, beats − start + offset"
    (is (= 3.0 (:clip-own-beats (playback/clip-timing-ctx {:effective-beats 3.0} {:timeline/start 2.0 :timeline/offset 2.0} 120.0))))
    (is (= 6.0 (:clip-own-beats (playback/clip-timing-ctx {:effective-beats 3.0 :window-beats 14.0} {:timeline/start 8.0} 120.0)))
        "a looping cue's window beat")
    (is (= -5.0 (:clip-own-beats (playback/clip-timing-ctx {:effective-beats 3.0} {:timeline/start 8.0} 120.0))))))

(deftest cue-bpm-locked-vs-follow-test
  (is (= 100.0 (playback/cue-bpm {:editor-type :timeline :timeline/tempo-bpm 100.0} 140.0)))
  (is (= 140.0 (playback/cue-bpm {:editor-type :timeline} 140.0)) "follows the global BPM")
  (is (= 140.0 (playback/cue-bpm {:editor-type :cue-chain :timeline/tempo-bpm 100.0} 140.0))
      "only timeline cues lock their tempo"))

(deftest cue-bpm-ignores-a-tempo-that-isnt-a-number-test
  (testing "review 03 #4: a locked tempo that isn't a positive finite number plays at the global BPM"
    (doseq [bad ["fast" "120" :fast [120.0] {} 0 0.0 -120.0 ##NaN ##Inf ##-Inf]]
      (is (= 140.0 (playback/cue-bpm {:editor-type :timeline :timeline/tempo-bpm bad} 140.0)) (pr-str bad))))
  (testing "a number that is one is the tempo, as a double"
    (is (= 100.0 (playback/cue-bpm {:editor-type :timeline :timeline/tempo-bpm 100} 140.0)))
    (is (= 0.5 (playback/cue-bpm {:editor-type :timeline :timeline/tempo-bpm 1/2} 140.0))))
  (testing "and so the chase and the CDJ beat play it at the global BPM too: a minute is 140 beats"
    (is (< (Math/abs (- 140.0 (playback/chase-beat {:editor-type :timeline :timeline/tempo-bpm "fast"} 60.0 140.0))) 1e-9))
    (is (< (Math/abs (- 140.0 (playback/djlink-beat {:editor-type :timeline :timeline/tempo-bpm ##NaN} 60000 0 140.0))) 1e-9))))

(deftest timeline-cfg-test
  (is (= {:length 6.0} (playback/timeline-cfg {:items [{:timeline/start 2.0 :timeline/duration 4.0}]})))
  (is (= {:length 32.0} (playback/timeline-cfg {:timeline/length 32.0 :items []}))))

(deftest seek-beat-test
  (let [cue {:items [{:timeline/start 2.0 :timeline/duration 4.0}]}]
    (is (= [3.0 6.0 6.0 0.0] (mapv #(playback/seek-beat cue %) [3 6.0 9.5 -1.0]))
        "inside [0, 6], its last clip's end")
    (is (= 32.0 (playback/seek-beat {:timeline/length 32.0 :items []} 40.0)) "a set length")
    (is (= 0.0 (playback/seek-beat {:items []} 2.0)) "an empty show is 0 beats long")
    (doseq [bad [##NaN ##Inf "32"]]
      (is (= 0.0 (playback/seek-beat {:timeline/length bad :items []} 2.0))
          (str "a length that isn't a finite number is 0 beats long (shows/length-beats): " (pr-str bad))))))

(deftest editor-and-renderer-agree-test
  (testing "for timeline cues the playhead (accumulated beats) is the rendered position (effective beats)"
    (let [rnd (java.util.Random. 11)]
      (dotimes [_ 50]
        (let [bpm (+ 60.0 (* 120.0 (.nextDouble rnd)))
              t0 (cue-timing/start-timing 0 (* 10 (.nextDouble rnd)) {:timeline? true :start-beat 0.0})
              steps (reductions + (repeatedly 20 #(+ 5 (.nextInt rnd 40))))
              t (reduce (fn [t now] (cue-timing/update-cue-timing t now bpm 4.0 {:enabled? false} {:length 1000.0}))
                        t0 steps)
              ctx (cue-timing/get-cue-timing-context t bpm)]
          (is (= (:accumulated-beats t) (:effective-beats ctx))))))))

(def ^:private chasing-cue
  {:editor-type :timeline :timeline/chase :mtc :timeline/tc-start 3600.0 :timeline/tempo-bpm 120.0
   :timeline/length 64.0 :items []})

(defn- chase [playback pos]
  (playback/apply-chase playback {(tg/ck 0 0) chasing-cue} pos 140.0 1000))

(defn- beats [pb] (get-in pb [:active-cues (tg/ck 0 0) :accumulated-beats]))

(deftest apply-chase-examples-test
  (testing "timecode chased, active from beat 0 (on the show clock's chase map, which has no :playing?)"
    (is (nil? (beats (chase {} {:state :running :seconds 3599.0}))) "before beat 0: inactive")
    (let [pb (chase {} {:state :running :seconds 3605.48})]
      (is (< (Math/abs (- 10.96 (beats pb))) 1e-9))
      (is (true? (get-in pb [:active-cues (tg/ck 0 0) :timeline?])))
      (is (true? (get-in pb [:active-cues (tg/ck 0 0) :chasing?])))
      (is (= 11.0 (beats (chase pb {:state :freewheel :seconds 3605.5}))) "freewheel keeps it active")
      (is (nil? (beats (chase pb {:state :stopped :seconds 3605.5}))) "stopped: deactivated")
      (is (= {:active-cues {}} (chase pb {:state :stopped :seconds 3605.5}))
          "only the chase entry goes: the :show-clock/chase handler sets :playing?"))
    (is (= 40.0 (beats (chase {} {:state :running :seconds 3620.0}))) "located to 01:00:20:00, then running")
    (is (nil? (beats (chase (chase {} {:state :running :seconds 3620.0}) {:state :running :seconds 3632.0})))
        "beat 64 = the end: deactivated")))

(deftest a-start-that-isnt-a-finite-number-never-chases-test
  (doseq [bad [##NaN ##Inf ##-Inf "3600"]]
    (let [cue (assoc chasing-cue :timeline/tc-start bad)]
      (is (nil? (playback/chase-beat cue 3605.0 140.0)) (pr-str bad))
      (is (= {} (playback/apply-chase {} {[0 0] cue} {:state :running :seconds 3605.0} 140.0 1000)) (pr-str bad)))))

(deftest a-length-that-isnt-a-finite-number-never-chases-test
  (doseq [bad [##NaN ##Inf "64"]]
    (let [cue (assoc chasing-cue :timeline/length bad)]
      (is (= {} (playback/apply-chase {} {[0 0] cue} {:state :running :seconds 3605.0} 140.0 1000)) (pr-str bad)))))

(deftest apply-chase-follows-global-bpm-without-lock-test
  (is (< (Math/abs (- (* 5.0 (/ 140.0 60.0))
                      (beats (playback/apply-chase {} {(tg/ck 0 0) (dissoc chasing-cue :timeline/tempo-bpm)}
                                                   {:state :running :seconds 3605.0} 140.0 0))))
         1e-9)))

(deftest apply-chase-ignores-other-cues-test
  (let [pb {:playing? true :active-cues {[1 0] {:accumulated-beats 3.0}}}
        cues {[1 0] (dissoc chasing-cue :timeline/chase)
              [2 0] {:editor-type :cue-chain :timeline/chase :mtc :items []}}]
    (is (= pb (playback/apply-chase pb cues {:state :running :seconds 3605.0} 120.0 0)))
    (is (= pb (playback/apply-chase pb cues {:state :stopped :seconds nil} 120.0 0)))))

(deftest intent-owner-and-source-version-test
  (testing "who holds a cell, in the words the chase reports and their handler share"
    (is (= :none (playback/intent-owner nil)))
    (is (= [:run :r] (playback/intent-owner {:run :r :timeline? true :start-beat 0.0})))
    (is (= [:chase :k] (playback/intent-owner {:chasing? true :timeline? true :chase-id :k})))
    (is (= [:chase nil] (playback/intent-owner {:chasing? true :timeline? true})) "a marker with no episode")
    (is (= [:other {:timeline? true}] (playback/intent-owner {:timeline? true})) "anything else isn't :none"))
  (testing "a cue's version while it follows timecode"
    (let [state (tg/placed {:chains {:cue-chains {[0 0] chasing-cue
                                                  [1 0] (dissoc chasing-cue :timeline/chase)
                                                  [2 0] chasing-cue}}
                            :playback {:chase-sources {:next 8 :cells {(tg/ck 0 0) 7 (tg/ck 1 0) 6}}}})]
      (is (= [7 nil 0 nil] (map #(playback/source-version state %) [(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0) (tg/ck 3 0)]))
          "its own; none for an ordinary cue or an empty cell; 0 for a follower no edit versioned"))))

(deftest source-version-reads-show-keys-test
  (testing "a show's version, by its playback key"
    (let [u #uuid "00000000-0000-0000-0000-000000000001"
          u2 #uuid "00000000-0000-0000-0000-000000000002"
          state {:chains {:shows {u chasing-cue}}
                 :playback {:chase-sources {:cells {[:show u] 5}}}}]
      (is (= 5 (playback/source-version state [:show u])))
      (is (= 0 (playback/source-version (assoc-in state [:playback :chase-sources :cells] {}) [:show u]))
          "a follower no edit versioned")
      (is (nil? (playback/source-version (update-in state [:chains :shows u] dissoc :timeline/chase) [:show u]))
          "not following")
      (is (nil? (playback/source-version state [:show u2])) "no such show")
      (is (nil? (playback/source-version (assoc-in state [:chains :cue-chains [:show u]] chasing-cue) [:show u2]))
          "a show key never reads the grid's cues"))))

(def ^:private s1 #uuid "00000000-0000-0000-0000-0000000000c1")
(def ^:private s2 #uuid "00000000-0000-0000-0000-0000000000c2")

(def ^:private cdj-show
  {:editor-type :timeline :timeline/chase :djlink :timeline/tempo-bpm 128.0 :show/anchor-ms 120
   :show/track {:title "Strobe" :artist "deadmau5"} :timeline/length 512.0 :items []})

(def ^:private t-ns 5000000000)

(defn- djlink
  ([pos] (djlink pos t-ns 0))
  ([pos now-ns latency-ms]
   {:positions {2 pos} :driving 2 :show-key [:show s1] :latency-ms latency-ms :now-ns now-ns}))

(defn- dj-chase
  ([pb inputs] (dj-chase pb {[:show s1] cdj-show} inputs))
  ([pb cues inputs] (playback/apply-djlink-chase pb cues inputs 120.0 1000)))

(defn- show-beats [pb id] (get-in pb [:active-cues [:show id] :accumulated-beats]))

(defn- near? [expected actual]
  (and (number? actual) (< (Math/abs (- (double expected) (double actual))) 1e-3)))

(deftest djlink-beat-with-nan-anchor-test
  (doseq [bad [##NaN ##Inf "x"]]
    (is (near? 128.0 (playback/djlink-beat (assoc cdj-show :show/anchor-ms bad) 60000 0 120.0))
        (str (pr-str bad) " reads as no anchor: beat 0 at the track's start, as the Sync panel shows it"))))

(deftest djlink-beat-test
  (testing "a deck's position as a show beat: bpm 128, anchor 120 ms, length 512"
    (is (near? 128.0 (playback/djlink-beat cdj-show 60120 0 120.0)) "{:ms 60120 :playing? true}, latency 0")
    (let [entry {:ms 60120 :at-ns t-ns :pitch 1.06 :playing? true}
          inputs (djlink entry (+ t-ns 100000000) 0)]
      (is (near? 60226.0 (playback/djlink-position inputs)) "100 ms after t at +6 %: 106 ms on")
      (is (near? 128.226 (playback/djlink-beat cdj-show (playback/djlink-position inputs) 0 120.0)))
      (is (near? 128.226 (show-beats (dj-chase {} inputs) s1)) "the chase sets it there"))
    (is (near? 128.085 (playback/djlink-beat cdj-show 60120 40 120.0)) "latency 40 ms plays ahead")
    (is (near? -0.149 (playback/djlink-beat cdj-show 50 0 120.0)) "before beat 0")
    (is (nil? (playback/djlink-position (djlink {:ms 90000 :at-ns t-ns :playing? false}))) "paused: no position"))
  (testing "no locked tempo: the global BPM, as any cue"
    (is (near? 120.0 (playback/djlink-beat (dissoc cdj-show :timeline/tempo-bpm) 60120 0 120.0))))
  (testing "no anchor: beat 0 at the track's start"
    (is (near? 128.0 (playback/djlink-beat (dissoc cdj-show :show/anchor-ms) 60000 0 120.0))))
  (is (nil? (playback/djlink-beat cdj-show nil 0 120.0)) "no position, no beat"))

(deftest djlink-before-beat-zero-inactive-test
  (is (nil? (show-beats (dj-chase {} (djlink {:ms 50 :at-ns t-ns :playing? true})) s1)) "beat −0.149")
  (let [pb (dj-chase {} (djlink {:ms 60120 :at-ns t-ns :playing? true}))]
    (is (near? 128.0 (show-beats pb s1)))
    (is (true? (get-in pb [:active-cues [:show s1] :chasing?])))
    (is (= {:active-cues {}} (dj-chase pb (djlink {:ms 100 :at-ns t-ns :playing? true})))
        "a jump back before beat 0 lets go")
    (is (= {:active-cues {}} (dj-chase pb (djlink {:ms (+ 120 240000) :at-ns t-ns :playing? true})))
        "beat 512, the end: inactive"))
  (is (near? 0.0 (show-beats (dj-chase {} (djlink {:ms 120 :at-ns t-ns :playing? true})) s1)) "beat 0 is inside"))

(deftest djlink-paused-inactive-test
  (let [pb (dj-chase {} (djlink {:ms 60120 :at-ns t-ns :playing? true}))]
    (is (some? (show-beats pb s1)))
    (testing "paused, cueing or stopped is dark"
      (is (= {:active-cues {}} (dj-chase pb (djlink {:ms 60120 :at-ns t-ns :playing? false}))))
      (is (= {:active-cues {}} (dj-chase pb (assoc (djlink nil) :positions {}))) "no position entry")
      (is (= {:active-cues {}} (dj-chase pb (assoc (djlink {:ms 60120 :at-ns t-ns :playing? true}) :driving nil :show-key nil)))
          "no deck drives")
      (is (= {:active-cues {}} (dj-chase pb nil)) "no CDJ inputs at all"))))

(deftest only-driving-deck-show-active-test
  (let [cues {[:show s1] cdj-show [:show s2] (assoc cdj-show :show/track {:title "Other"})}
        playing {:ms 60120 :at-ns t-ns :playing? true}
        on-2 {:positions {1 playing 2 playing} :driving 2 :show-key [:show s1] :latency-ms 0 :now-ns t-ns}
        pb (dj-chase {} cues on-2)]
    (is (= #{[:show s1]} (set (keys (:active-cues pb)))) "only the driving deck's show, though both decks play")
    (testing "the master moves to deck 1, whose show is s2"
      (let [pb' (dj-chase pb cues (assoc on-2 :driving 1 :show-key [:show s2]))]
        (is (= #{[:show s2]} (set (keys (:active-cues pb')))))))
    (testing "the driving deck's show doesn't follow the CDJs: nothing"
      (is (empty? (:active-cues (dj-chase {} {[:show s1] (assoc cdj-show :timeline/chase :mtc)} on-2))))))
  (testing "other cues are untouched, the timecode ones too"
    (let [pb {:active-cues {[0 0] {:accumulated-beats 3.0} [:show s2] {:accumulated-beats 4.0}}}]
      (is (= pb (dj-chase pb {[0 0] chasing-cue [:show s2] (dissoc cdj-show :timeline/chase)}
                          (djlink {:ms 60120 :at-ns t-ns :playing? true})))))))

(deftest latency-test
  (let [entry {:ms 60120 :at-ns t-ns :playing? true}]
    (is (near? 128.085 (show-beats (dj-chase {} (djlink entry t-ns 40)) s1)) "+40 ms: ahead")
    (is (near? (- 128.0 (/ (* 40 128.0) 60000)) (show-beats (dj-chase {} (djlink entry t-ns -40)) s1)) "−40 ms: behind")
    (is (near? 128.0 (show-beats (dj-chase {} (djlink entry t-ns nil)) s1)) "none set: 0")
    (doseq [bad [##NaN ##Inf ##-Inf "40"]]
      (is (near? 128.0 (show-beats (dj-chase {} (djlink entry t-ns bad)) s1)) (str (pr-str bad) " from a file: 0")))))

(deftest chases-test
  (is (every? playback/chases? [chasing-cue cdj-show]))
  (is (not (playback/chases? (dissoc cdj-show :timeline/chase))))
  (is (not (playback/chases? {:editor-type :cue-chain :timeline/chase :djlink})) "only timelines")
  (is (playback/chases-djlink? cdj-show))
  (is (not (playback/chases-djlink? chasing-cue)))
  (is (not (playback/chases-mtc? cdj-show)))
  (testing "a CDJ show has a version, as a timecode one"
    (is (= 3 (playback/source-version {:chains {:shows {s1 cdj-show}}
                                       :playback {:chase-sources {:cells {[:show s1] 3}}}}
                                      [:show s1])))))

(deftest start-cue-test
  (let [r (random-uuid)
        preset {:editor-type :cue-chain :items [{:type :preset :preset-id :circle}]}
        timeline {:editor-type :timeline :items []}
        state (tg/placed {:chains {:cue-chains {[0 0] preset [1 0] timeline [2 0] chasing-cue}}
                          :playback {:pulses {:cue {:id 4}}}})]
    (testing "a cue starts as a new run, with a :cue pulse"
      (let [s (playback/start-cue state (tg/ck 0 0) {:run r :decay-beats 2 :hold? true})]
        (is (= {(tg/ck 0 0) {:run r :decay-beats 2.0 :hold? true}} (get-in s [:playback :active-cues])))
        (is (true? (get-in s [:playback :playing?])))
        (is (= (tg/ck 0 0) (get-in s [:playback :active-cell])))
        (is (= 5 (get-in s [:playback :pulses :cue :id])))))
    (testing "a timeline starts from the top"
      (is (= {:run r :timeline? true :start-beat 0.0}
             (get-in (playback/start-cue state (tg/ck 1 0) {:run r}) [:playback :active-cues (tg/ck 1 0)]))))
    (testing "without a :run, a new random one; the first pulse is 1"
      (let [s (playback/start-cue (dissoc state :playback) (tg/ck 0 0))]
        (is (uuid? (get-in s [:playback :active-cues (tg/ck 0 0) :run])))
        (is (= 1 (get-in s [:playback :pulses :cue :id])))))
    (testing "a cue that follows timecode isn't started: the timecode drives it"
      (is (= state (playback/start-cue state (tg/ck 2 0) {:run r}))))))

(def ^:private pc-circle {:editor-type :cue-chain :items [{:type :preset :preset-id :circle}]})

(defn- pc-world
  [active]
  (-> (tg/placed {:chains {:cue-chains {[2 0] pc-circle [2 1] pc-circle [2 2] pc-circle [5 0] pc-circle [5 1] pc-circle}}
                  :grid {:one-at-a-time #{2}}})
      (assoc :playback {:playing? true :active-cues active})))

(deftest press-cue-lets-go-of-its-column-test
  (let [a (tg/ck 2 0) b (tg/ck 2 1) c (tg/ck 2 2) x (tg/ck 5 0)]
    (testing "a press in a one-at-a-time column: the others there go in the same step; another column's stay"
      (let [s (playback/press-cue (pc-world {a {:run :r1} c {:run :r3} x {:run :r9}}) b {:run :r2})]
        (is (= {x {:run :r9} b {:run :r2}} (get-in s [:playback :active-cues])))
        (is (= b (get-in s [:playback :active-cell])))
        (is (true? (get-in s [:playback :playing?])))))
    (testing "held cues in the column go too; one in another column comes back with a BLACKOUT start"
      (let [s (playback/press-cue (assoc-in (pc-world {b {:run :r2} x {:run :r9}}) [:playback :playing?] false)
                                  a {:run :r6 :resume? true})]
        (is (= {x {:run :r9} a {:run :r6}} (get-in s [:playback :active-cues])))))
    (testing "a chased column-mate is stopped for its episode"
      (let [s (playback/press-cue (pc-world {c {:chasing? true :timeline? true :chase-id 4}}) a {:run :r10})]
        (is (= {a {:run :r10}} (get-in s [:playback :active-cues])))
        (is (= {c 4} (get-in s [:playback :chase-stopped])))))
    (testing "a press on a cue that follows timecode starts nothing, so it lets go of nothing"
      (let [state (-> (pc-world {a {:run :r1}})
                      (assoc-in [:chains :cue-chains (tg/cid 2 2)]
                                {:editor-type :timeline :items [] :timeline/chase :mtc :timeline/tc-start 0.0}))]
        (is (= state (playback/press-cue state c {:run :r3})))))
    (testing "one-at-a-time? reads the column set"
      (is (playback/one-at-a-time? (pc-world {}) 2))
      (is (not (playback/one-at-a-time? (pc-world {}) 5)))
      (is (not (playback/one-at-a-time? (pc-world {}) nil))))))

(deftest press-cue-in-a-plain-column-is-start-cue-test
  (let [x (tg/ck 5 0) y (tg/ck 5 1) a (tg/ck 2 0)
        state (pc-world {x {:run :r9} a {:run :r1}})]
    (is (= (playback/start-cue state y {:run :r13}) (playback/press-cue state y {:run :r13})))
    (is (= {x {:run :r9} a {:run :r1} y {:run :r13}} (get-in (playback/press-cue state y {:run :r13}) [:playback :active-cues])))
    (testing "a cue placed nowhere is in no column"
      (let [stray (tg/ck 7 25)
            state (-> state
                      (assoc-in [:chains :cue-chains (tg/cid 7 25)] pc-circle))]
        (is (= (playback/start-cue state stray {:run :r}) (playback/press-cue state stray {:run :r})))))))

(deftest press-cue-never-touches-a-show-test
  (let [a (tg/ck 2 0) b (tg/ck 2 1) show [:show #uuid "00000000-0000-0000-0000-00000000005e"]
        s (playback/press-cue (pc-world {show {:run :r11} b {:run :r2}}) a {:run :r12})]
    (is (= {show {:run :r11} a {:run :r12}} (get-in s [:playback :active-cues])) "a show is in no column")
    (testing "a show key pressed is start-cue alone"
      (let [state (pc-world {a {:run :r1}})]
        (is (= (playback/start-cue state show {:run :r}) (playback/press-cue state show {:run :r})))))))

(deftest press-cue-retrigger-restarts-alone-test
  (let [b (tg/ck 2 1) c (tg/ck 2 2)
        once (playback/press-cue (pc-world {b {:run :r2}}) c {:run :r3})
        twice (playback/press-cue once c {:run :r4})]
    (is (= {c {:run :r3}} (get-in once [:playback :active-cues])))
    (is (= {c {:run :r4}} (get-in twice [:playback :active-cues])) "a new run, alone")))
