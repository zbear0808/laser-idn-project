(ns laser-show.services.cdj-follow-test
  "Shows follow the CDJs, end to end (rekordbox plan R5): simulated decks
   (input.djlink-sim) send their events into app state and write their
   positions, the show clock ticks by hand (show-clock/tick!), and its
   published snapshot says which show plays, at which beat, driven by
   which deck."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects.shape]
            [laser-show.animation.show-time :as show-time]
            [laser-show.djlink.decks :as decks]
            [laser-show.events.core :as events]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.djlink-sim :as sim]
            [laser-show.rekordbox.apply :as apply]
            [laser-show.rekordbox.match :as match]
            [laser-show.rekordbox.read :as read]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.timeline.shows :as shows]))

(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})
(def ^:private opus {:title "Opus" :artist "Eric Prydz" :duration-ms 543000})

(def ^:private sa #uuid "00000000-0000-0000-0000-00000000cd01")
(def ^:private sb #uuid "00000000-0000-0000-0000-00000000cd02")
(def ^:private SA (shows/play-key sa))
(def ^:private SB (shows/play-key sb))

(defn- cdj-show
  "00 §7's show for track: 128 BPM, beat 0 at 120 ms, 512 beats, one
   circle clip all through, following the CDJs."
  [track]
  {:name (:title track)
   :editor-type :timeline
   :destination-zone {:zone-group-id :all}
   :tracks [{:id :t :type :track}]
   :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
            :timeline/start 0.0 :timeline/duration 512.0}]
   :timeline/chase :djlink :timeline/tempo-bpm 128.0 :show/anchor-ms 120 :show/track track
   :timeline/length 512.0})

(defn- init! []
  (state/init-state! (-> (domains/build-initial-state)
                         (assoc-in [:timing :bpm] 120.0)
                         (assoc-in [:project :document-id] (random-uuid))
                         (assoc-in [:chains :shows] {sa (cdj-show strobe) sb (cdj-show opus)})))
  (show-time/reset-runtime!))

(use-fixtures :each
  (fn [t]
    (sim/stop!)
    (djlink/set-simulated! false)
    (djlink/reset-positions!)
    (init!)
    (try (t)
         (finally
           (sim/stop!)
           (djlink/reset-positions!)
           (show-time/reset-runtime!)))))

(defn- entry [player] (get (djlink/positions) player))

(defn- tick-after!
  "Tick the clock ms after player's position entry was last written, twice
   (the first tick's report puts the chase marker in app state, which
   plays the transport; the second renders it). The snapshot."
  [player ms]
  (let [at (+ (long (:at-ns (entry player))) (long (* ms 1e6)))]
    (show-clock/tick! at)
    (show-clock/tick! (inc at))))

(defn- beat-at
  "00 §7: where show beat is for the entry of player ms after it was written."
  [player ms pitch]
  (let [{track-ms :ms} (entry player)]
    (/ (* (- (+ (double track-ms) (* ms pitch)) 120.0) 128.0) 60000.0)))

(defn- close? [expected actual]
  (and (number? actual) (< (Math/abs (- (double expected) (double actual))) 1e-3)))

(defn- drawn [snapshot] (set (map :cell (:cues snapshot))))

(deftest cdj-show-plays-from-simulated-deck-test
  (sim/start! {:dispatch events/event-handler})
  (sim/add-deck! 1 {:track strobe :bpm 128.0 :master? true})
  (is (= sa (get-in (state/get-raw-state) [:backend :djlink :decks 1 :show-id])) "the track found its show")
  (testing "loaded, paused: dark (Q-6)"
    (let [snap (tick-after! 1 0)]
      (is (= {} (:chase-sources snap)))
      (is (empty? (drawn snap)))))
  (sim/seek! 1 60120)
  (sim/play! 1)
  (is (= 1 (get-in (state/get-raw-state) [:backend :djlink :driving])))
  (testing "playing: the show's key is in the clock's active runs, at the deck's beat"
    (let [snap (tick-after! 1 100)]
      (is (close? (beat-at 1 100 1.0) (show-time/cue-beats snap SA)) "(60120 + 100 − 120) × 128 / 60000")
      (is (close? 128.213 (show-time/cue-beats snap SA)))
      (is (= {SA :djlink} (:chase-sources snap)))
      (is (= 1 (:djlink-player snap)) "the bar can say CDJ 1")
      (is (= #{SA} (drawn snap)))
      (is (= #{SA} (set (map :cell (show-time/active-runs (state/get-raw-state))))))
      (is (:chasing? (get-in (state/get-raw-state) [:playback :active-cues SA])) "app state's marker")
      (is (true? (get-in (state/get-raw-state) [:playback :playing?])))))
  (testing "pitch 1.06: the beat advances 6 % faster"
    (sim/set-pitch! 1 1.0)
    (let [b0 (show-time/cue-beats (tick-after! 1 0) SA)
          b1 (show-time/cue-beats (tick-after! 1 1000) SA)
          _ (sim/set-pitch! 1 1.06)
          p0 (show-time/cue-beats (tick-after! 1 0) SA)
          p1 (show-time/cue-beats (tick-after! 1 1000) SA)]
      (is (close? (/ (* 1000.0 128.0) 60000.0) (- b1 b0)) "1 s at 0 %: 2.133 beats")
      (is (close? (* 1.06 (- b1 b0)) (- p1 p0)) "1 s at +6 %: 6 % more")))
  (testing "the master moves to deck 2: its show plays, the first goes dark (Q-1)"
    (sim/add-deck! 2 {:track opus :bpm 128.0})
    (sim/seek! 2 30120)
    (sim/play! 2)
    (is (= 1 (get-in (state/get-raw-state) [:backend :djlink :driving])) "deck 1 is still the master")
    (sim/set-master! 2)
    (is (= 2 (get-in (state/get-raw-state) [:backend :djlink :driving])))
    (let [snap (tick-after! 2 0)]
      (is (= {SB :djlink} (:chase-sources snap)))
      (is (close? (beat-at 2 0 1.0) (show-time/cue-beats snap SB)))
      (is (nil? (show-time/cue-beats snap SA)))
      (is (= 2 (:djlink-player snap)))
      (is (= #{SB} (drawn snap)))
      (is (= #{SB} (set (keys (get-in (state/get-raw-state) [:playback :active-cues]))))
          "the first show's marker went")))
  (testing "deck 2 pauses: dark at once, though app state's deck rule hasn't moved yet"
    (sim/pause! 2)
    (let [snap (tick-after! 2 10)]
      (is (not (contains? (:chase-sources snap) SB)))))
  (testing "the show turned Off: no longer followed"
    (sim/play! 2)
    (is (= #{SB} (drawn (tick-after! 2 0))))
    (events/event-handler {:event/type :shows/set-sync :show-ids #{sb} :sync nil})
    (let [snap (tick-after! 2 10)]
      (is (= {} (:chase-sources snap)))
      (is (nil? (:djlink-player snap))))))

(deftest show-deleted-while-its-deck-plays-test
  (sim/start! {:dispatch events/event-handler})
  (sim/add-deck! 1 {:track strobe :bpm 128.0 :master? true})
  (sim/seek! 1 60120)
  (sim/play! 1)
  (is (= #{SA} (drawn (tick-after! 1 0))))
  (events/event-handler {:event/type :shows/delete :show-ids [sa]})
  (is (nil? (get-in (state/get-raw-state) [:backend :djlink :driving])) "it stops driving")
  (let [snap (tick-after! 1 10)]
    (is (empty? (drawn snap)))
    (is (= {} (:chase-sources snap)))))

(deftest latency-plays-ahead-test
  (sim/start! {:dispatch events/event-handler})
  (sim/add-deck! 1 {:track strobe :bpm 128.0 :master? true})
  (sim/seek! 1 60120)
  (sim/play! 1)
  (events/event-handler {:event/type :djlink/set-latency :ms 40})
  (is (close? (+ (beat-at 1 0 1.0) (/ (* 40 128.0) 60000.0)) (show-time/cue-beats (tick-after! 1 0) SA))))

(deftest positions-are-read-at-the-tick-test
  ;; The clock reads position entries and app state only: the tick's now-ns
  ;; moves a playing deck on, at its pitch (decks/position-at)
  (sim/start! {:dispatch events/event-handler})
  (sim/add-deck! 1 {:track strobe :bpm 128.0 :master? true})
  (sim/seek! 1 60120)
  (sim/play! 1)
  (let [e (entry 1)]
    (is (close? (+ (:ms e) 250.0) (decks/position-at e (+ (:at-ns e) 250000000))))
    (is (close? (beat-at 1 250 1.0) (show-time/cue-beats (tick-after! 1 250) SA)))))

(deftest imported-playlist-follows-simulated-deck-test
  ;; The whole way, as the user meets it: a rekordbox playlist (the XML
  ;; fixture) read, matched against an empty library and applied with
  ;; "Follow the CDJs"; then a deck loads one of its tracks, as a CDJ
  ;; reports it (title, artist, whole seconds), and plays: the new show
  ;; follows it from the track's first downbeat
  (let [library (read/read-source {:kind :xml :path "test-resources/rekordbox/collection.xml"})
        friday (some (fn walk [p] (if (= "Friday" (:name p)) (:id p) (some walk (:children p))))
                     (:playlists library))
        rows (match/match-playlist {} library friday)
        ids (vec (repeatedly (count rows) random-uuid))
        {:keys [shows created]} (apply/apply-import {} rows {:new-key-fn ids :timecode {:scheme :djlink}})
        strobe-id (some (fn [[id s]] (when (= "Strobe (Original Mix)" (:name s)) id)) shows)
        k (shows/play-key strobe-id)]
    (is (= 3 (count created)))
    (is (every? #(= :djlink (:timeline/chase %)) (vals shows)) "every imported show follows the CDJs")
    (is (== 120 (get-in shows [strobe-id :show/anchor-ms])) "beat 0 on the first downbeat")
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc-in [:project :document-id] (random-uuid))
                           (assoc-in [:chains :shows] shows)))
    (show-time/reset-runtime!)
    (sim/start! {:dispatch events/event-handler})
    (sim/add-deck! 2 {:track {:title "Strobe (Original Mix)" :artist "deadmau5" :duration-ms 637000}
                      :bpm 128.0 :master? true})
    (is (= strobe-id (get-in (state/get-raw-state) [:backend :djlink :decks 2 :show-id])))
    (sim/seek! 2 60120)
    (sim/play! 2)
    (let [snap (tick-after! 2 0)]
      (is (= {k :djlink} (:chase-sources snap)))
      (is (= 2 (:djlink-player snap)))
      (is (close? 128.0 (show-time/cue-beats snap k)) "(60120 − 120) × 128 / 60000"))))
