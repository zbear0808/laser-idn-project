(ns laser-show.views.components.now-playing-test
  "The now-playing bar: its three times, as the show clock's tick draws
   them, and what it shows for a state, as descriptions (test-support.desc).
   The clock and the seek bar are laser-show.ui-test.now-playing-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.now-playing :as now-playing]))

(def ^:private np {:length 64.0 :bpm 120.0 :approx? false :tc-start 0.0 :fps 25.0 :loop? false})

(deftest clock-texts-test
  (testing "at 120 BPM, two beats a second"
    (is (= ["00:00" "-00:32" "00:00:00:00"] (now-playing/clock-texts 0.0 np)))
    (is (= ["00:01" "-00:31" "00:00:01:00"] (now-playing/clock-texts 2.0 np)))
    (is (= ["00:02" "-00:30" "00:00:02:00"] (now-playing/clock-texts 4.0 np)))
    (is (= ["00:32" "-00:00" "00:00:32:00"] (now-playing/clock-texts 64.0 np)) "at the end")
    (is (= "-00:00" (second (now-playing/clock-texts 80.0 np))) "never less than nothing left"))
  (testing "a show that loops has no end"
    (is (= ["00:01" "loop" "00:00:01:00"] (now-playing/clock-texts 2.0 (assoc np :loop? true)))))
    (is (= "loop 9–12" (second (now-playing/clock-texts 2.0 (assoc np :loop? true :loop-bars "9–12"))))
        "one that loops a part says which")
  (testing "the timecode counts from the show's start, ≈ while the tempo isn't locked"
    (is (= "00:00:11:00" (peek (now-playing/clock-texts 2.0 (assoc np :tc-start 10.0)))))
    (is (= "00:00:01:00" (peek (now-playing/clock-texts 2.0 (assoc np :tc-start nil))))
        "a start that is no number (tc/tc-start's nil): from 0")
    (is (= "≈00:00:01:00" (peek (now-playing/clock-texts 2.0 (assoc np :approx? true)))))
    (is (= "00:00:00:12" (peek (now-playing/clock-texts 1.0 np))) "half a second at 25 fps"))
  (testing "at 60 BPM, a beat a second"
    (is (= ["00:04" "-01:00" "00:00:04:00"] (now-playing/clock-texts 4.0 (assoc np :bpm 60.0))))))

(def ^:private u #uuid "00000000-0000-0000-0000-0000000005d1")
(def ^:private v #uuid "00000000-0000-0000-0000-0000000005d2")

(def ^:private a-show
  {:name "One More Time" :editor-type :timeline :show/info {:artist "Daft Punk"}
   :timeline/tempo-bpm 120.0 :timeline/length 64.0 :tracks [] :items []})

(defn- bar [state]
  (desc/render (desc/context state) {:fx/type now-playing/now-playing-bar}))

(defn- disabled? [tree id] (true? (:disable (desc/by-id tree id))))

(deftest timecode-show-disables-transport-test
  (let [s0 (assoc-in (desc/starter-state) [:chains :shows]
                     {u a-show v (assoc a-show :name "Strobe" :timeline/chase :mtc)})
        idle (bar s0)
        chased (bar (update s0 :playback assoc
                            :active-cues {(shows/play-key v) {:chasing? true :timeline? true}}
                            :playing? true))]
    (is (desc/visible? idle "now-playing-toggle"))
    (is (not (desc/visible? idle "now-playing-tc-chip")))
    (is (= "Strobe" (:text (desc/by-id chased "now-playing-title"))))
    (is (desc/visible? chased "now-playing-tc-chip"))
    (is (not (desc/visible? chased "now-playing-nudges")) "the CDJs' only")
    (is (not (desc/visible? chased "now-playing-toggle")) "the TC chip stands in for ⏯")
    (doseq [id ["now-playing-seek" "now-playing-to-start" "now-playing-next" "now-playing-stop" "now-playing-loop"]]
      (is (disabled? chased id) (str id " is disabled")))
    (is (= "Timecode drives this show" (desc/tooltip chased "now-playing-loop")))
    (is (not (disabled? chased "now-playing-edit")))))

(deftest cdj-show-names-its-deck-and-nudges-test
  (let [s0 (-> (desc/starter-state)
               (assoc-in [:chains :shows] {u (assoc a-show :timeline/chase :djlink)})
               (assoc-in [:backend :djlink] {:state :online :driving 2
                                             :decks {2 {:player 2 :loaded? true :show-id u :playing? true}}}))
        tree (bar s0)]
    (is (= ["CDJ 2" "One More Time"] (map #(:text (desc/by-id tree %)) ["now-playing-cdj-chip" "now-playing-title"])))
    (is (= [true true false false]
           (map #(desc/visible? tree %) ["now-playing-cdj-chip" "now-playing-nudges" "now-playing-tc-chip" "now-playing-toggle"])))
    (doseq [id ["now-playing-seek" "now-playing-to-start" "now-playing-next" "now-playing-stop" "now-playing-loop"]]
      (is (disabled? tree id) (str id " is disabled")))
    (is (= "Follows the CDJs" (desc/tooltip tree "now-playing-to-start")))
    (is (not (disabled? tree "now-playing-edit")))))

(deftest loop-and-back-to-start-test
  (let [stopped (-> (desc/starter-state)
                    (assoc-in [:chains :shows] {u a-show})
                    (assoc-in [:ui :shows :manual] u))
        playing (desc/run stopped {:event/type :shows/toggle-play})
        looping (assoc-in playing [:chains :shows u :loop] {:enabled? true :start 32.0 :duration 16.0})
        empty-show (assoc-in playing [:chains :shows u] (dissoc a-show :timeline/length))
        loop-button #(desc/by-id (bar %) "now-playing-loop")]
    (is (= {:event/type :timeline/toggle-loop :show-id u} (:on-action (loop-button playing))))
    (is (= [false true] (map (comp :selected loop-button) [playing looping])))
    (is (= ["Loop bars 1–16 (off)" "Loop bars 9–12 (on)"]
           (map #(desc/tooltip (bar %) "now-playing-loop") [playing looping])))
    (is (not (disabled? (bar stopped) "now-playing-loop")) "a stopped show can be looped before it plays")
    (is (= [true "Nothing to loop yet"]
           [(disabled? (bar empty-show) "now-playing-loop") (desc/tooltip (bar empty-show) "now-playing-loop")]))
    (is (disabled? (bar (desc/starter-state)) "now-playing-loop") "with no show")
    (is (= {:event/type :shows/seek :show-id u :beat 0.0} (:on-action (desc/by-id (bar playing) "now-playing-to-start"))))
    (is (not (disabled? (bar playing) "now-playing-to-start")))
    (is (disabled? (bar stopped) "now-playing-to-start") "a stopped show starts from 0 anyway")))

(deftest held-chip-while-stopped-test
  (let [playing (desc/run (assoc-in (desc/starter-state) [:chains :shows] {u a-show})
                  {:event/type :shows/toggle-play})
        stopped (desc/run playing {:event/type :transport/stop})]
    (is (= "One More Time" (:text (desc/by-id (bar playing) "now-playing-title"))))
    (is (not (desc/visible? (bar playing) "now-playing-held")))
    (is (desc/visible? (bar stopped) "now-playing-held"))
    (is (= ["Pause" "Play"] (map #(desc/tooltip (bar %) "now-playing-toggle") [playing stopped])) "▶ while held")
    (is (= "Stopped: Space resumes it." (desc/tooltip (bar stopped) "now-playing-held")))
    (is (= "E-STOP holds it, and lets it go when E-STOP clears."
           (desc/tooltip (bar (assoc-in stopped [:vibe-runtime :estop?] true)) "now-playing-held")))
    (is (some? (get-in stopped [:playback :active-cues (shows/play-key u)])) "Stop holds the show")
    (is (not (desc/visible? (bar (desc/run stopped {:event/type :transport/play})) "now-playing-held")))))
