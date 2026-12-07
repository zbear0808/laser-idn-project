(ns laser-show.rekordbox.apply-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.rekordbox.apply :as apply]
            [laser-show.rekordbox.match :as match]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def strobe
  {:title "Strobe (Original Mix)" :artist "deadmau5" :album "For Lack of a Better Name"
   :genre "Progressive House" :key "Fm" :bpm 128.0 :duration-ms 637000
   :isrc "CAU120900112" :signature "a3f9c0" :usb-path "/Contents/deadmau5/Strobe.mp3"
   :file-size 15300112 :first-beat-ms 120.0 :id 875})

(def ghosts
  {:title "Ghosts 'n' Stuff" :artist "deadmau5" :bpm 128.0 :duration-ms 300000 :first-beat-ms 40.0})

(def clip {:id :c1 :type :preset :preset-id :circle :track-id :t1
           :timeline/start 0.0 :timeline/duration 16.0})

(def aligned-show
  {:name "Opener — strobes" :editor-type :timeline
   :tracks [{:id :t1 :type :track :name "Track 1"}]
   :items [clip]
   :timeline/tc-start 3600.12})

(defn- row [i track choice & [m]]
  {:index i :track-key (str "t" i) :track track :choice choice :match (or m {:status :none})})

(defn- keys-from [n] [:new n])

(deftest apply-keeps-clips-test
  (let [shows {[0 0] aligned-show}
        rows [(row 0 strobe {:show-id [0 0]} {:status :matched :show-id [0 0] :by :isrc})]
        out (apply/apply-import shows rows {:new-key-fn keys-from
                                            :timecode {:scheme :hour-per-track :fps 30}})
        s (get-in out [:shows [0 0]])]
    (is (identical? (:items aligned-show) (:items s)))
    (is (identical? (:tracks aligned-show) (:tracks s)))
    (is (= "Opener — strobes" (:name s)) "the display title is yours")
    (is (= (match/track-identity strobe) (:show/track s)))
    (is (not-any? #{875} (vals (:show/track s))) "never the rekordbox id")
    (is (= {:matched 1 :created 0 :skipped 0} (:counts out)))))

(deftest new-show-from-track-test
  (let [out (apply/apply-import {} [(row 0 strobe :new) (row 1 ghosts :new)] {:new-key-fn keys-from})
        s (get-in out [:shows [:new 0]])]
    (is (= [[:new 0] [:new 1]] (:created out)))
    (is (= {:matched 0 :created 2 :skipped 0} (:counts out)))
    (is (= "Strobe (Original Mix)" (:name s)))
    (is (= {:artist "deadmau5" :album "For Lack of a Better Name" :key "Fm" :genre "Progressive House"}
           (:show/info s)))
    (is (= 128.0 (:timeline/tempo-bpm s)))
    (is (= 120.0 (:show/anchor-ms s)) "beat 0 on the first downbeat")
    (testing "length: the beats from the anchor to the track's end"
      (is (< (Math/abs (- (* (/ (- 637000 120) 60000.0) 128.0) (:timeline/length s))) 1e-9))
      (is (< (Math/abs (- 1358.6773 (:timeline/length s))) 1e-3)))
    (is (= (match/track-identity strobe) (:show/track s)))
    (is (= [] (:items s)))
    (is (= 1 (count (model/leaf-track-ids (:tracks s)))) "one track to put clips on")
    (testing "made as the Shows tab's New Show makes one, but for its name and the track's keys"
      (is (= (update (shows/new-show {:name "x"}) :tracks count)
             (-> (select-keys s [:items :tracks :editor-type])
                 (assoc :name "x")
                 (update :tracks count)))))
    (is (cue-chains/timeline-cue? s))
    (is (identical? s (model/normalize-timeline-cue s)))
    (is (not (contains? s :id)) "a show's id is only its key")
    (is (not (contains? s :timeline/tc-start)))
    (is (= {:artist "deadmau5"} (:show/info (get-in out [:shows [:new 1]]))) "blank info is left out")
    (testing "fallbacks: no title, no BPM"
      (let [s (apply/new-show {:usb-path "/Contents/x/Untitled 4.mp3" :duration-ms 1000})]
        (is (= "Untitled 4.mp3" (:name s)))
        (is (= 0.0 (:show/anchor-ms s)))
        (is (not-any? #(contains? s %) [:timeline/tempo-bpm :timeline/length :show/info]))))
    (testing "no :new-key-fn"
      (is (thrown? clojure.lang.ExceptionInfo (apply/apply-import {} [(row 0 strobe :new)] {}))))
    (testing "a key already in use"
      (is (thrown? clojure.lang.ExceptionInfo
                   (apply/apply-import {[:new 0] aligned-show} [(row 0 strobe :new)] {:new-key-fn keys-from}))))))

(deftest existing-tempo-kept-test
  (let [shows {:locked (assoc aligned-show :timeline/tempo-bpm 126.0)
               :free aligned-show}
        out (apply/apply-import shows [(row 0 strobe {:show-id :locked}) (row 1 ghosts {:show-id :free})] {})]
    (is (= 126.0 (get-in out [:shows :locked :timeline/tempo-bpm])) "never overwritten")
    (is (= 128.0 (get-in out [:shows :free :timeline/tempo-bpm])) "set when unset")
    (is (= {:show-bpm 126.0 :track-bpm 128.0} (apply/tempo-difference (:locked shows) strobe)))
    (is (nil? (apply/tempo-difference (get-in out [:shows :free]) ghosts)))
    (is (nil? (apply/tempo-difference (:free shows) strobe)) "no locked tempo, no difference")
    (testing "a track with no BPM leaves the tempo unset"
      (is (nil? (get-in (apply/apply-import {:free aligned-show} [(row 0 (dissoc ghosts :bpm) {:show-id :free})] {})
                        [:shows :free :timeline/tempo-bpm]))))))

(deftest track-bpm-is-a-tempo-a-show-can-lock-to-test
  ;; A show's tempo is finite, 20 to 999 BPM, as :set-tempo keeps it
  ;; (plans/2026-12-03-improvement-review/lane-e-views.md § 5 #2): the
  ;; readers pass an XML's AverageBpm="Infinity" on as ##Inf
  ;; (rekordbox/xml.clj), and it is positive
  (testing "finite, and clamped as :set-tempo clamps"
    (is (= 128.0 (apply/track-bpm {:bpm 128.0})))
    (is (= 128.0 (apply/track-bpm {:bpm 128})))
    (is (= 999.0 (apply/track-bpm {:bpm 5000.0})))
    (is (= 20.0 (apply/track-bpm {:bpm 10.0}))))
  (testing "none: NaN, an infinity, not positive, not a number"
    (doseq [b [##Inf ##-Inf ##NaN 0 -5.0 "128" nil]]
      (is (nil? (apply/track-bpm {:bpm b})) (pr-str b))))
  (testing "an import of a track whose BPM is infinite: no tempo, and no length from it"
    (let [infinite (assoc strobe :bpm ##Inf)
          created (get-in (apply/apply-import {} [(row 0 infinite :new)] {:new-key-fn keys-from}) [:shows [:new 0]])
          updated (get-in (apply/apply-import {:free aligned-show} [(row 0 infinite {:show-id :free})] {})
                          [:shows :free])]
      (is (not-any? #(contains? created %) [:timeline/tempo-bpm :timeline/length]))
      (is (not (contains? updated :timeline/tempo-bpm)))
      (is (nil? (apply/tempo-difference (assoc aligned-show :timeline/tempo-bpm 126.0) infinite))))))

(deftest anchor-for-hand-aligned-show-test
  (testing "Q-3: tc-start minus its whole hour"
    (let [out (apply/apply-import {:s aligned-show} [(row 0 strobe {:show-id :s})] {})]
      (is (= 120.0 (get-in out [:shows :s :show/anchor-ms])))
      (is (= 3600.12 (get-in out [:shows :s :timeline/tc-start])) "tc-start untouched without a scheme")))
  (testing "the order: own anchor, tc-start, first downbeat, 0"
    (is (= 250.0 (apply/anchor-ms {:show/anchor-ms 250.0 :timeline/tc-start 7200.5} strobe)))
    (is (= 500.0 (apply/anchor-ms {:timeline/tc-start 7200.5} strobe)))
    (is (= 0.0 (apply/anchor-ms {:timeline/tc-start 7200.0} strobe)))
    (is (= 120.0 (apply/anchor-ms {} strobe)))
    (is (= 120.0 (apply/anchor-ms nil strobe)))
    (is (= 0.0 (apply/anchor-ms {} (dissoc strobe :first-beat-ms))))))

(deftest apply-with-timecode-test
  (let [radio (assoc strobe :title "Strobe (Radio Edit)" :duration-ms 214000 :isrc "OTHER" :signature "b00")
        shows {:s aligned-show
               :old (assoc aligned-show :name "Old" :show/track {:signature "a3f9c0" :isrc "CAU120900112" :master-id "1:2"})}
        rows [(row 0 strobe {:show-id :old} {:status :matched :show-id :old :by :signature})
              (row 1 ghosts :new)
              (row 2 radio nil {:status :suggested :show-id :s :by :name})
              (row 3 radio {:show-id :old})
              (row 4 radio :skip)]
        out (apply/apply-import shows rows {:new-key-fn keys-from
                                            :timecode {:scheme :hour-per-track :fps 25}})
        old (get-in out [:shows :old])
        made (get-in out [:shows [:new 0]])]
    (is (= {:matched 1 :created 1 :skipped 3} (:counts out)) "a show chosen twice is applied once")
    (is (= [{:show-id :old} {:show-id [:new 0]} :skip :skip :skip] (mapv :choice (:rows out))))
    (testing "tc-start = slot + anchor, chase on, the import's fps"
      (is (< (Math/abs (- 3600.12 (:timeline/tc-start old))) 1e-9))
      (is (= :mtc (:timeline/chase old)))
      (is (= 25 (:timeline/tc-fps old)))
      (is (< (Math/abs (- 7200.04 (:timeline/tc-start made))) 1e-9))
      (is (= :mtc (:timeline/chase made))))
    (is (= {:old (:timeline/tc-start old) [:new 0] (:timeline/tc-start made)}
           (get-in out [:timecode :assignments])))
    (is (= [] (get-in out [:timecode :refused])))
    (testing "the same recording keeps identity fields this source lacks"
      (is (= "1:2" (get-in old [:show/track :master-id]))))
    (is (= aligned-show (get-in out [:shows :s])) "an unchosen show is untouched")
    (testing "a refused row's show keeps its timecode"
      (let [long-show (assoc aligned-show :timeline/tempo-bpm 120.0 :timeline/length (* 2 3900.0))
            out (apply/apply-import {:a long-show :b aligned-show}
                                    [(row 0 strobe {:show-id :a}) (row 1 ghosts {:show-id :b})]
                                    {:timecode {:scheme :hour-per-track :fps 30}})]
        (is (= [0] (mapv :index (get-in out [:timecode :refused]))))
        (is (= 3600.12 (get-in out [:shows :a :timeline/tc-start])))
        (is (nil? (get-in out [:shows :a :timeline/chase])))
        (is (< (Math/abs (- 7200.12 (get-in out [:shows :b :timeline/tc-start]))) 1e-9)
            "b keeps its hand alignment (anchor 120 ms, not the 40 ms downbeat)")))
    (testing ":none leaves timecode alone"
      (let [out (apply/apply-import shows [(row 0 strobe {:show-id :s})] {:timecode {:scheme :none}})]
        (is (= 3600.12 (get-in out [:shows :s :timeline/tc-start])))
        (is (not (contains? (get-in out [:shows :s]) :timeline/chase)))))))

(deftest follow-the-cdjs-test
  (let [shows {:s (assoc aligned-show :timeline/tempo-bpm 126.0 :timeline/chase :mtc)
               :free aligned-show}
        rows [(row 0 strobe {:show-id :s})
              (row 1 ghosts :new)
              (row 2 (dissoc ghosts :bpm) {:show-id :free})
              (row 3 strobe :skip)]
        out (apply/apply-import shows rows {:new-key-fn keys-from :timecode {:scheme :djlink}})]
    (testing "RK-8: the chosen shows with a track and a BPM follow the CDJs"
      (is (= :djlink (get-in out [:shows :s :timeline/chase])))
      (is (= :djlink (get-in out [:shows [:new 0] :timeline/chase])))
      (is (= 3600.12 (get-in out [:shows :s :timeline/tc-start])) "the TC start is kept"))
    (testing "a show without a BPM is refused, and keeps its sync"
      (is (= [{:index 2 :reason "Needs a BPM."}] (get-in out [:timecode :refused])))
      (is (not (contains? (get-in out [:shows :free]) :timeline/chase))))
    (is (= [:s [:new 0]] (get-in out [:timecode :followers])))
    (is (= {} (get-in out [:timecode :assignments]))))
  (testing "a show with no track can't follow: follow-djlink on its own"
    (is (= {:followers [] :refused [{:index 0 :reason apply/needs-track}]}
           (apply/follow-djlink [(row 0 strobe {:show-id :s})] {:s (assoc aligned-show :timeline/tempo-bpm 120.0)})))))

(deftest anchor-skips-numbers-that-are-not-finite-test
  (testing "a bad anchor or tc-start from a show file falls to the next rule"
    (is (= 500.0 (apply/anchor-ms {:show/anchor-ms ##NaN :timeline/tc-start 7200.5} strobe)))
    (is (= 120.0 (apply/anchor-ms {:timeline/tc-start ##Inf} strobe)))
    (is (= 120.0 (apply/anchor-ms {:timeline/tc-start ##NaN} strobe))))
  (testing "a bad first downbeat from the track counts as none"
    (is (= 0.0 (apply/anchor-ms {} (assoc strobe :first-beat-ms ##NaN))))
    (is (= 0.0 (apply/anchor-ms {} (assoc strobe :first-beat-ms ##-Inf))))))
