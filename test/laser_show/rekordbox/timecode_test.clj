(ns laser-show.rekordbox.timecode-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.timecode :as rtc]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.shows :as shows]
            [laser-show.timeline.timecode :as tc]))

(defn- show
  [seconds & {:as kv}]
  (merge {:editor-type :timeline :items [] :tracks []
          :timeline/tempo-bpm 120.0 :timeline/length (* 2.0 seconds)}
         kv))

(defn- row [i k & [title artist]]
  {:index i :choice {:show-id k} :track {:title (or title (str k)) :artist (or artist "deadmau5")}})

(defn- tc-text [s] (tc/format-tc (tc/seconds->tc s 30)))

(def m (fn [mins secs] (+ (* 60 mins) secs)))

(deftest hour-per-track-test
  (let [shows {:a (show (m 6 12) :show/anchor-ms 120.0)
               :b (show (m 4 0))
               :c (show (m 5 0) :show/anchor-ms 0.0)}
        rows [(row 0 :a) {:index 1 :choice :skip :track {:title "b"}} (row 2 :c)]
        {:keys [assignments refused]} (rtc/assign rows shows {:scheme :hour-per-track :fps 30 :gap-s 0})]
    (is (= #{:a :c} (set (keys assignments))))
    (is (close? 3600.12 (assignments :a)))
    (is (= "01:00:00:03" (tc-text (assignments :a))))
    (is (close? 10800.0 (assignments :c)))
    (is (= "03:00:00:00" (tc-text (assignments :c))) "set-list position 3 keeps its hour though 2 is skipped")
    (is (= [] refused))
    (testing ":none and an unknown scheme assign nothing"
      (is (= {:assignments {} :refused []} (rtc/assign rows shows {:scheme :none})))
      (is (= {:assignments {} :refused []} (rtc/assign rows shows {}))))))

(deftest back-to-back-rounds-to-minute-test
  (let [shows {:a (show (m 6 12))
               :b (show (m 4 30) :show/anchor-ms 80.0)
               :c (show (m 2 0))}
        rows [(row 0 :a) (row 1 :b) (row 2 :c)]
        {:keys [assignments refused]} (rtc/assign rows shows {:scheme :back-to-back :gap-s 5 :fps 30})]
    (is (= [] refused))
    (is (close? 3600.0 (assignments :a)) "from 01:00:00:00")
    (testing "01:06:12 + 5 s gap = 01:06:17, rounded up to 01:07:00, plus the 80 ms anchor"
      (is (close? 4020.08 (assignments :b)))
      (is (= "01:07:00:02" (tc-text (assignments :b)))))
    (testing "b ends at 01:07:00.08 + 4:30 = 01:11:30.08; + 5 s rounds up to 01:12:00"
      (is (close? 4320.0 (assignments :c)))))
  (testing "an end exactly on a minute with no gap isn't pushed a minute later"
    (let [{:keys [assignments]} (rtc/assign [(row 0 :a) (row 1 :b)]
                                            {:a (show (m 7 0)) :b (show 60)}
                                            {:scheme :back-to-back :fps 30 :gap-s 0})]
      (is (close? (+ 3600 420) (assignments :b)))))
  (testing "skipped rows take no slot"
    (let [{:keys [assignments]} (rtc/assign [(row 0 :a) {:index 1 :choice :skip} (row 2 :b)]
                                            {:a (show 30) :b (show 30)}
                                            {:scheme :back-to-back :fps 30 :gap-s 0})]
      (is (close? 3660.0 (assignments :b))))))

(deftest refuses-past-24h-test
  (testing "hour per track: position 24 is refused, with the sentence that says why"
    (let [shows (into {} (for [i (range 24)] [i (show 60)]))
          rows (mapv #(row % %) (range 24))
          {:keys [assignments refused]} (rtc/assign rows shows {:scheme :hour-per-track :fps 30 :gap-s 0})]
      (is (= 23 (count assignments)))
      (is (close? (* 23 3600) (assignments 22)))
      (is (= [{:index 23 :reason "Timecode stops at 23:59:59. Use back to back for sets over 23 tracks."}]
             refused))))
  (testing "a show that would run past 24:00:00:00"
    (let [{:keys [refused]} (rtc/assign [(row 22 :a)] {:a (show (m 61 0))} {:scheme :hour-per-track :fps 30 :gap-s 0})]
      (is (= [{:index 22 :reason rtc/runs-past-24h}] refused))))
  (testing "back to back: 23 one-hour shows fill 01:00 to 24:00; the 24th is refused"
    (let [shows (into {} (for [i (range 24)] [i (show 3600)]))
          rows (mapv #(row % %) (range 24))
          {:keys [assignments refused]} (rtc/assign rows shows {:scheme :back-to-back :fps 30 :gap-s 0})]
      (is (= 23 (count assignments)))
      (is (close? 82800.0 (assignments 22)))
      (is (= [{:index 23 :reason rtc/past-24h-back-to-back}] refused)))))

(deftest refuses-overlap-test
  (testing "a 1:04:00 show at hour 1 overlaps track 2, and is the one refused"
    (let [{:keys [assignments refused]} (rtc/assign [(row 0 :a) (row 1 :b)]
                                                    {:a (show (m 64 0)) :b (show (m 5 0))}
                                                    {:scheme :hour-per-track :fps 30 :gap-s 0})]
      (is (= {:b 7200.0} assignments))
      (is (= [{:index 0 :reason "Overlaps track 2 (02:00:00:00–02:05:00:00)"}] refused))))
  (testing "an enabled show outside the import keeps its place"
    (let [shows {:a (show 60)
                 :x (show (m 5 0) :name "Around the World" :timeline/chase :mtc
                          :timeline/tc-start 7230.0 :timeline/tc-fps 25)}
          {:keys [assignments refused]} (rtc/assign [(row 1 :a)] shows {:scheme :hour-per-track :fps 30 :gap-s 0})]
      (is (= {} assignments))
      (is (= [{:index 1 :reason "Overlaps 'Around the World' (02:00:30:00–02:05:30:00)"}] refused)
          "at the other show's fps")))
  (testing "a show the import moves doesn't block itself, and a disabled one blocks nothing"
    (let [shows {:a (show 60 :timeline/chase :mtc :timeline/tc-start 3600.0)
                 :y (show 60 :timeline/tc-start 3600.0)}]
      (is (= {:a 3600.0} (:assignments (rtc/assign [(row 0 :a)] shows {:scheme :hour-per-track :gap-s 0 :fps 30}))))))
  (testing "a refused show that follows timecode counts where it stays, and what that puts back counts too"
    (let [follows (fn [secs start] (show secs :timeline/chase :mtc :timeline/tc-start start))
          shows {:a (show 60) :b (follows 60 3600.0) :c (follows 60 7200.0) :d (show 60)}
          {:keys [assignments refused]} (rtc/assign [(row 0 :a) (row 1 :b) (row 23 :c) (row 3 :d)] shows
                                                    {:scheme :hour-per-track :gap-s 0 :fps 30})]
      (is (= {:d 14400.0} assignments) "c is past 24 h, so b can't have hour 2 and stays on hour 1, so a can't have that")
      (is (= [0 1 23] (mapv :index refused)))))
  (testing "back to back refuses an overlap with an enabled show, and goes on after it"
    (let [shows {:a (show 60) :b (show 60)
                 :x (show 30 :timeline/chase :mtc :timeline/tc-start 3610.0)}
          {:keys [assignments refused]} (rtc/assign [(row 0 :a) (row 1 :b)] shows {:scheme :back-to-back :gap-s 0 :fps 30})]
      (is (= [0] (mapv :index refused)))
      (is (str/starts-with? (:reason (first refused)) "Overlaps '"))
      (is (= {:b 3660.0} assignments))))
  (testing "no BPM, no length, and a show chosen twice"
    (let [shows {:a (dissoc (show 60) :timeline/tempo-bpm)
                 :b (show 0)
                 :c (show 60)}
          {:keys [assignments refused]} (rtc/assign [(row 0 :a) (row 1 :b) (row 2 :c) (row 3 :c)]
                                                    shows {:scheme :hour-per-track :gap-s 0 :fps 30})]
      (is (= {:c 10800.0} assignments))
      (is (= [{:index 0 :reason "Needs a BPM."}
              {:index 1 :reason "The show is empty."}
              {:index 3 :reason "Another row has this show."}]
             refused)))))

(deftest slot-is-tc-start-minus-anchor-test
  (let [rnd (java.util.Random. 42)
        shows (into {} (for [i (range 20)]
                         [[:show i] (show (+ 30 (.nextInt rnd 600)) :show/anchor-ms (double (.nextInt rnd 900)))]))
        rows (mapv #(row % [:show %]) (range 20))]
    (doseq [scheme [:hour-per-track :back-to-back]]
      (let [{:keys [assignments refused]} (rtc/assign rows shows {:scheme scheme :gap-s 3 :fps 25})
            slots (for [r rows :let [k (get-in r [:choice :show-id])]]
                    (- (assignments k) (/ (:show/anchor-ms (shows k)) 1000.0)))]
        (is (= [] refused) (str scheme))
        (doseq [s slots]
          (is (close? 0.0 (mod (Math/round (* 1000 s)) (if (= scheme :hour-per-track) 3600000 60000)))
              (str scheme " slot " s)))
        (is (apply < slots) "slots increase in set-list order")))))

(def ^:private seeds (walk/seeds "REKORDBOX_TIMECODE_FUZZ" [1 2 20261230]))

(defn- random-track [^java.util.Random rnd]
  {:id (.nextLong rnd)
   :minutes (+ 5 (.nextInt rnd 125))
   :anchor-ms (double (.nextInt rnd 900))
   :old-start (when (pos? (.nextInt rnd 3)) (* 600.0 (+ 6 (.nextInt rnd 54))))
   :chosen? (pos? (.nextInt rnd 5))})

(defn- library-of
  [tracks]
  (reduce (fn [library {:keys [id minutes anchor-ms old-start]}]
            (let [s (show (m minutes 0) :show/anchor-ms anchor-ms)
                  following (assoc library id (assoc s :timeline/chase :mtc :timeline/tc-start old-start))]
              (if (and old-start (nil? (shows/timecode-problem following id)))
                following
                (assoc library id s))))
          {}
          tracks))

(defn- slot-starts
  [scheme tracks]
  (:starts (reduce (fn [{:keys [next-slot] :as acc} [i {:keys [id minutes anchor-ms]}]]
                     (let [slot (if (= :hour-per-track scheme) (* 3600.0 (inc i)) next-slot)
                           start (+ slot (/ anchor-ms 1000.0))]
                       (-> acc
                           (assoc-in [:starts id] start)
                           (assoc :next-slot (* 60.0 (Math/ceil (/ (+ start (m minutes 0)) 60.0)))))))
                   {:next-slot 3600.0 :starts {}}
                   (filter (comp :chosen? second) (map-indexed vector tracks)))))

(defn- follow-from [library starts]
  (reduce-kv (fn [library id start] (update library id assoc :timeline/chase :mtc :timeline/tc-start start))
             library
             starts))

(defn- import-failure
  [scheme tracks]
  (let [library (library-of tracks)
        rows (vec (map-indexed (fn [i {:keys [id chosen?]}] (if chosen? (row i id) {:index i :choice :skip})) tracks))
        {:keys [assignments refused]} (rtc/assign rows library {:scheme scheme :gap-s 0 :fps 30})
        slots (slot-starts scheme tracks)
        applied (follow-from library assignments)
        overlaps (shows/invariant-violations applied)
        fits (filterv (fn [{:keys [index]}]
                        (let [id (:id (nth tracks index))]
                          (nil? (shows/timecode-problem (follow-from applied (select-keys slots [id])) id))))
                      refused)]
    (cond
      (seq overlaps) {:why :assigned-over-a-taken-range :overlaps overlaps}
      (seq fits) {:why :refused-a-free-slot :refused fits}
      (and (seq refused) (empty? (shows/invariant-violations (follow-from library slots))))
      {:why :refused-though-every-slot-fits :refused refused}
      (not= (count slots) (+ (count assignments) (count refused))) {:why :a-row-with-no-answer})))

(deftest assigned-starts-fit-beside-the-old-ones-that-stay-test
  (doseq [seed seeds
          :let [rnd (java.util.Random. seed)]
          _ (range 100)
          :let [tracks (vec (repeatedly (+ 2 (.nextInt rnd 9)) #(random-track rnd)))]
          scheme [:hour-per-track :back-to-back]
          :when (import-failure scheme tracks)]
    (let [{:keys [steps failure]} (walk/shrink tracks #(import-failure scheme %) {:budget 2000})]
      (is false (str "REKORDBOX_TIMECODE_FUZZ_SEED=" seed " " scheme ": " (pr-str failure) " " (pr-str steps))))))

(deftest offset-list-format-test
  (let [rows [(row 0 :a "Strobe" "deadmau5")
              {:index 1 :choice :skip :track {:title "Skipped"}}
              (row 2 :c "Ghosts 'n' Stuff" "deadmau5")
              {:index 3 :choice {:show-id :d} :track {:title "No Artist"}}]
        assignments {:a 3600.12 :c 10800.0 :d 14400.0}]
    (is (= (str "01:00:00:03  Strobe — deadmau5\n"
                "03:00:00:00  Ghosts 'n' Stuff — deadmau5\n"
                "04:00:00:00  No Artist")
           (rtc/offset-list rows assignments 30)))
    (is (= "01:00:00;03  Strobe — deadmau5" (rtc/offset-list [(first rows)] {:a 3600.12} 29.97))
        "drop-frame")
    (is (= "" (rtc/offset-list rows {} 30)))))

(deftest a-start-that-cant-be-read-is-given-a-new-one-test
  (doseq [bad ["1:00" ##NaN ##Inf]]
    (is (= {:assignments {:a 3600.0} :refused []}
           (rtc/assign [(row 0 :a)] {:a (show 60 :timeline/tc-start bad)} {:scheme :hour-per-track :gap-s 0 :fps 30}))
        (pr-str bad))
    (is (= 60.0 (rtc/length-s (show 60 :timeline/tc-start bad))) (pr-str bad)))
  (is (= [{:index 0 :reason "The show is empty."}]
         (:refused (rtc/assign [(row 0 :a)] {:a (show 0 :timeline/tc-start "1:00")} {:scheme :hour-per-track :gap-s 0 :fps 30})))
      "an empty one is still empty"))
