(ns laser-show.services.show-clock-replay-test
  "A recorded show's replay on the show clock (plans/2026-12-02-performance-
   recording/04-replay-and-automation.md §8): its presses reach only its own
   frames, its look keeps the live FX set off them, a recorded BLACKOUT
   darkens only it, and an operator's input hands its look and bed back
   until Back to show. Fixture F is test-resources/recorded-shows/
   replay-show.edn; every test ticks the clock by hand."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.input.mtc :as mtc]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005f1")
(def ^:private k1 (shows/play-key s1))

(defn- fixture [] (model/normalize-timeline-cue (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn"))))

(defn- punch-scale
  "A Scale whose x follows source's presses: 1.0 at rest, 1.5 at a press,
   back over two beats."
  [source]
  {:id (random-uuid) :effect-id :scale :enabled? true
   :params {:x-scale {:type :envelope :active? true :source source :min 1.0 :max 1.5 :attack 0.0 :release 2.0
                      :curve :linear :hold? false}
            :y-scale 1.0 :uniform? false}})

(defn- grid-cue []
  {:destination-zone {:zone-group-id :all}
   :items [{:id :g :type :preset :preset-id :square :enabled? true :params {:num-points 8} :effects [(punch-scale :hit)]}]})

(defn- init!
  "A fresh state at 120 BPM with shows {id show} and grid cues {cell cue}."
  [shows cues]
  (state/init-state! (-> (domains/build-initial-state)
                         (assoc-in [:timing :bpm] 120.0)
                         (assoc-in [:chains :cue-chains] cues)
                         (assoc-in [:chains :shows] shows)))
  (show-time/reset-runtime!))

(use-fixtures :each (fn [f]
                      (output-errors/clear!)
                      (try (with-redefs [mtc/current (constantly {:state :stopped})]
                             (f))
                           (finally
                             (show-clock/stop!)
                             (show-time/reset-runtime!)
                             (output-errors/clear!)))))

(defn- play!
  "Play show id from beat."
  [id beat]
  (state/swap-state! update :playback cue-timing/activate-cue (shows/play-key id) (random-uuid)
                     {:timeline? true :start-beat (double beat)}))

(defn- trigger! [cell]
  (state/swap-state! update :playback cue-timing/activate-cue cell (random-uuid) {}))

(def ^:private tick-ns 16666667)

(defn- ticks!
  "n ticks one interval apart from tick i (a fake clock); the last snapshot."
  [i n]
  (last (for [j (range i (+ i n))] (show-clock/tick! (* j tick-ns)))))

(defn- frames [snapshot k] (some #(when (= k (:cell %)) (:zone-frames %)) (:cues snapshot)))

(defn- width [frame]
  (let [xs (map first (remove (fn [[_ _ r g b]] (= 0.0 r g b)) frame))]
    (if (seq xs) (- (apply max xs) (apply min xs)) 0.0)))

(defn- without-presses [show] (update show :items (fn [items] (filterv #(not= :press (:type %)) items))))

(defn- with-h1-punch [show]
  (update show :items (fn [items] (mapv #(cond-> % (= :h1 (:id %)) (assoc :effects [(punch-scale :hit)])) items))))

(defn- quiet [f] (with-redefs [events/dispatch! (fn [_])] (f)))


;; P1.3: presses

(deftest show-presses-reach-only-the-show-test
  (testing "invariant 4: F's HIT at 1.0 punches F's own clip, not a grid cue beside it, which has a HIT punch too"
    (let [run (fn [show]
                (init! {s1 show} {[0 0] (grid-cue)})
                (play! s1 1.0)
                (trigger! [0 0])
                (quiet #(ticks! 0 3)))
          with (run (with-h1-punch (fixture)))
          without (run (without-presses (with-h1-punch (fixture))))]
      (is (< (* 1.3 (width (:all (frames without k1)))) (width (:all (frames with k1))))
          "F's circle punches at its own press")
      (is (= (frames without [0 0]) (frames with [0 0])) "the grid cue sees no show press")
      (is (empty? (:pulses with)) "the snapshot's presses are the live ones: none"))))

(deftest a-grid-reaction-follows-show-presses-on-the-show-only-test
  (testing "the effects grid's HIT punch on F's frames follows F's presses; on the grid cue's, only live ones"
    (let [run (fn [show]
                (init! {s1 show} {[0 0] (grid-cue)})
                (state/swap-state! assoc-in [:chains :effect-chains [3 3]] {:active? true :items [(punch-scale :hit)]})
                (play! s1 1.0)
                (trigger! [0 0])
                (quiet #(ticks! 0 3)))
          with (run (fixture))
          without (run (without-presses (fixture)))]
      (is (< (* 1.3 (width (:all (frames without k1)))) (width (:all (frames with k1)))))
      (is (= (frames without [0 0]) (frames with [0 0]))))))

(deftest live-press-still-reaches-a-show-test
  (testing "a live HIT reaches F's frames as any cue's, joined with F's own presses"
    (init! {s1 (without-presses (with-h1-punch (fixture)))} {})
    (play! s1 10.0)
    (let [rest (quiet #(ticks! 0 3))]
      (state/swap-state! assoc-in [:playback :pulses :hit] {:id 1 :held? true})
      (let [pressed (quiet #(ticks! 3 1))]
        (is (< (* 1.3 (width (:all (frames rest k1)))) (width (:all (frames pressed k1)))))))))

(deftest snapshot-pulses-stay-live-test
  (testing "the pads' bars and the watchdog read the snapshot's :pulses: the live view, never F's"
    (init! {s1 (fixture)} {})
    (play! s1 2.0)
    (let [s (quiet #(ticks! 0 6))]
      (is (seq (frames s k1)) "F plays, inside p3's FLASH hold")
      (is (= {} (:pulses s)) "no live press: none, F's held FLASH included"))))

(deftest a-seek-replays-as-playing-there-test
  (testing "F sought to 4.5 draws what F played to 4.5 draws"
    (let [show (with-h1-punch (fixture))
          played (do (init! {s1 show} {})
                     (play! s1 0.0)
                     (quiet #(ticks! 0 136)))
          beat (get-in played [:positions k1])
          sought (do (init! {s1 show} {})
                     (play! s1 beat)
                     (quiet #(ticks! 0 1)))]
      (is (< 4.4 beat 4.6) (str "at " beat))
      (is (= (frames played k1) (frames sought k1)))))
  (testing "in a loop, a seek's view is the first time round's"
    (let [show (assoc (with-h1-punch (fixture)) :loop {:enabled? true :start 0.0 :duration 4.0})
          once (do (init! {s1 show} {}) (play! s1 0.5) (quiet #(ticks! 0 1)))
          wrapped (do (init! {s1 show} {}) (play! s1 3.5) (quiet #(ticks! 0 31)))]
      (is (true? (get-in @show-time/!runtime [:runs (get-in (state/get-raw-state) [:playback :active-cues k1 :run]) :wrapped?])))
      (is (< 0.45 (get-in wrapped [:positions k1]) 0.55))
      (is (not= (frames once k1) (frames wrapped k1)) "wrapped, 3.0's HIT still decays across the seam"))))
