(ns laser-show.services.show-clock-replay-test
  "A recorded show's replay on the show clock: its presses reach only its
   frames, its look keeps the live FX set off them, its BLACKOUT darkens
   only it, and an operator's input hands look and bed back until Back to
   show. Fixture: test-resources/recorded-shows/replay-show.edn."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.multi-engine :as me]
            [laser-show.events.core :as events]
            [laser-show.input.timecode-hub :as timecode-hub]
            [laser-show.input.store :as store]
            [laser-show.routing.targets :as targets]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.rig-shows :as rig-shows]
            [laser-show.test-support.starter :as starter]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.faders :as faders]
            [laser-show.vibes.library :as library]))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005f1")
(def ^:private k1 (shows/play-key s1))

(defn- fixture [] (model/normalize-timeline-cue (edn/read-string (slurp "test-resources/recorded-shows/replay-show.edn"))))

(defn- punch-scale
  [source]
  {:id (random-uuid) :effect-id :scale :enabled? true
   :params {:x-scale {:type :envelope :active? true :source source :min 1.0 :max 1.5 :attack 0.0 :release 2.0
                      :curve :linear :hold? false}
            :y-scale 1.0 :uniform? false}})

(defn- grid-cue []
  {:items [{:id :g :type :preset :preset-id :square :enabled? true :params {:num-points 8} :effects [(punch-scale :hit)]}]})

(defn- init!
  [shows cues]
  (state/init-state! (-> (domains/build-initial-state)
                         (assoc-in [:timing :bpm] 120.0)
                         (tg/set-cues cues)
                         (assoc-in [:chains :shows] shows)))
  (show-time/reset-runtime!))

(use-fixtures :each (fn [f]
                      (output-errors/clear!)
                      (try (with-redefs [timecode-hub/resolve-position (constantly {:state :stopped :source :mtc})]
                             (f))
                           (finally
                             (store/clear-continuous-values!)
                             (show-clock/stop!)
                             (show-time/reset-runtime!)
                             (output-errors/clear!)))))

(defn- play!
  [id beat]
  (state/swap-state! update :playback cue-timing/activate-cue (shows/play-key id) (random-uuid)
                     {:timeline? true :start-beat (double beat)}))

(defn- trigger! [cell]
  (state/swap-state! update :playback cue-timing/activate-cue cell (random-uuid) {}))

(def ^:private tick-ns 16666667)

(defn- wall-at [wall0 j] (+ (double wall0) (/ (* (double j) tick-ns) 1e6)))

(defn- ticks!
  ([i n] (last (for [j (range i (+ i n))] (show-clock/tick! (* j tick-ns)))))
  ([wall0 i n] (last (for [j (range i (+ i n))] (show-clock/tick! (* j tick-ns) (wall-at wall0 j))))))

(defn- frames [snapshot k] (some #(when (= k (:cell %)) (:zone-frames %)) (:cues snapshot)))

(defn- width [frame]
  (let [xs (map first (remove (fn [[_ _ r g b]] (= 0.0 r g b)) (frame/->vectors frame)))]
    (if (seq xs) (- (apply max xs) (apply min xs)) 0.0)))

(defn- without-presses [show] (update show :items (fn [items] (filterv #(not= :press (:type %)) items))))

(defn- with-h1-punch [show]
  (update show :items (fn [items] (mapv #(cond-> % (= :h1 (:id %)) (assoc :effects [(punch-scale :hit)])) items))))

(defn- quiet [f] (with-redefs [events/dispatch! (fn [_])] (f)))

(deftest show-presses-reach-only-the-show-test
  (testing "F's HIT at 1.0 punches F's own clip, not a grid cue beside it, which has a HIT punch too"
    (let [run (fn [show]
                (init! {s1 show} {[0 0] (grid-cue)})
                (play! s1 1.0)
                (trigger! (tg/ck 0 0))
                (quiet #(ticks! 0 3)))
          with (run (with-h1-punch (fixture)))
          without (run (without-presses (with-h1-punch (fixture))))]
      (is (< (* 1.3 (width (:all (frames without k1)))) (width (:all (frames with k1))))
          "F's circle punches at its own press")
      (is (= (frames without (tg/ck 0 0)) (frames with (tg/ck 0 0))) "the grid cue sees no show press")
      (is (empty? (:pulses with)) "the snapshot's presses are the live ones: none"))))

(deftest a-grid-reaction-follows-show-presses-on-the-show-only-test
  (testing "the effects grid's HIT punch on F's frames follows F's presses; on the grid cue's, only live ones"
    (let [run (fn [show]
                (init! {s1 show} {[0 0] (grid-cue)})
                (state/swap-state! tg/with-fx [3 3] {:active? true :items [(punch-scale :hit)]})
                (play! s1 1.0)
                (trigger! (tg/ck 0 0))
                (quiet #(ticks! 0 3)))
          with (run (fixture))
          without (run (without-presses (fixture)))]
      (is (< (* 1.3 (width (:all (frames without k1)))) (width (:all (frames with k1)))))
      (is (= (frames without (tg/ck 0 0)) (frames with (tg/ck 0 0)))))))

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

(defn- static-cell [effect-id params]
  {:active? true :items [{:id (random-uuid) :effect-id effect-id :enabled? true :params params}]})

(defn- master-at
  [level]
  (assoc-in (assoc (faders/master-cell) :active? true) [:items 0 :params :amount :default] level))

(defn- run-f
  [show beat n & {:keys [chains vr extra-shows]}]
  (init! (merge {s1 show} extra-shows) {[0 0] (grid-cue)})
  (state/swap-state! #(cond-> (tg/set-fxs % (or chains {}))
                        vr (assoc :vibe-runtime (merge (:vibe-runtime %) vr))))
  (play! s1 beat)
  (doseq [id (keys extra-shows)] (play! id beat))
  (trigger! (tg/ck 0 0))
  (quiet #(ticks! 0 n)))

(def ^:private fx-set
  {[0 1] (static-cell :scale {:x-scale 1.5 :y-scale 1.0 :uniform? false})
   [5 5] {:active? true :items [{:id :rr :effect-id :reroute :enabled? true :params {:table {:all :auto/left}}}]}})

(defn- without [show & ids] (update show :items (fn [items] (filterv #(not (contains? (set ids) (:id %))) items))))

(deftest show-look-keeps-the-fx-set-off-its-frames-test
  (testing "the FX set's Scale stays off F's frames, its Reroute stays on them; the grid cue beside F gets both"
    (let [on (run-f (fixture) 2.0 2 :chains fx-set :vr {:fx-on [(tg/fk 0 1) (tg/fk 5 5)]})
          hop-only (run-f (fixture) 2.0 2 :chains (update fx-set [0 1] assoc :active? false) :vr {:fx-on [(tg/fk 5 5)]})
          off (run-f (fixture) 2.0 2 :chains (update-vals fx-set #(assoc % :active? false)) :vr {:fx-on []})]
      (is (seq (frames on k1)))
      (is (= (frames hop-only k1) (frames on k1)) "F: as if only the FX set's Reroute were on")
      (is (not= (frames off (tg/ck 0 0)) (frames on (tg/ck 0 0))) "the grid cue: the FX set applies")))
  (testing "a show with no FX item gets the whole live grid, as today"
    (let [plain (without (fixture) :f1 :f2 :f3 :f4)
          on (run-f plain 2.0 2 :chains fx-set :vr {:fx-on [(tg/fk 0 1) (tg/fk 5 5)]})
          off (run-f plain 2.0 2 :chains (update-vals fx-set #(assoc % :active? false)) :vr {:fx-on []})]
      (is (not= (frames off k1) (frames on k1)))))
  (testing "a cell the FX set names that was switched on by hand is no different: the FX set is what the vibe owns"
    (let [on (run-f (fixture) 2.0 2 :chains {[6 0] (static-cell :scale {:x-scale 1.5 :y-scale 1.0 :uniform? false})} :vr {:fx-on []})
          off (run-f (fixture) 2.0 2 :chains {} :vr {:fx-on []})]
      (is (not= (frames off k1) (frames on k1)) "a cell switched on by hand reaches F"))))

(deftest a-live-reroute-still-narrows-a-replayed-show-test
  (testing "a show playing its own look keeps the live FX set's Reroute, so it never reaches more zones than live"
    (let [rig (select-keys (rig-shows/rig-state) [:projectors :virtual-projectors :rig])
          keys-of (fn [hop?]
                    (init! {s1 (fixture)} {})
                    (state/swap-state! #(cond-> (merge % rig)
                                          hop? (-> (tg/with-fx [5 5] (get fx-set [5 5]))
                                                   (assoc-in [:vibe-runtime :fx-on] [(tg/fk 5 5)]))))
                    (play! s1 2.0)
                    (set (keys (frames (quiet #(ticks! 0 2)) k1))))
          free (keys-of false)
          hopped (keys-of true)]
      (is (= #{:all} free) "without the Reroute, F draws to All")
      (is (= #{:auto/left} hopped) "with it, the Reroute takes F's All picture to Left"))))

(deftest held-flash-reaches-a-show-that-plays-its-look-test
  (let [flash {[7 7] (static-cell :scale {:x-scale 1.5 :y-scale 1.0 :uniform? false})}
        on (run-f (fixture) 2.0 2 :chains flash :vr {:voices {:flash {:fx-on [(tg/fk 7 7)]}}})
        off (run-f (fixture) 2.0 2 :chains {} :vr {})]
    (is (not= (frames off k1) (frames on k1)) "the held flash's cells reach F")))

(deftest a-cell-applies-once-to-a-frame-test
  (testing "at 4.5 f3's cell [2 1] is on live (the held flash's), so f3 is left out"
    (let [live {[2 1] (static-cell :scale {:x-scale 1.5 :y-scale 1.0 :uniform? false})}
          vr {:voices {:flash {:fx-on [(tg/fk 2 1)]}}}
          f (update (fixture) :items (fn [items] (mapv #(cond-> % (= :f3 (:id %))
                                                          (assoc :effects [{:id :f3-s :effect-id :rotation :enabled? true
                                                                            :params {:angle 45.0}}]))
                                                       items)))]
      (is (= (frames (run-f (without f :f3) 4.5 2 :chains live :vr vr) k1)
             (frames (run-f f 4.5 2 :chains live :vr vr) k1))
          "with the cell live: F with f3 draws as F without it")
      (is (not= (frames (run-f (without f :f3) 4.5 2) k1)
                (frames (run-f f 4.5 2) k1))
          "with the cell off, f3 plays"))))

(defn- max-channel [frames-by-key]
  (reduce max 0.0 (for [[_ frame] frames-by-key [_ _ r g b] (frame/->vectors frame)] (max r g b))))

(deftest live-master-caps-a-replayed-show-test
  (testing "with only the Master live at 0.3, no channel of F's frame is above 0.3, its look's Intensity at 3.0 too"
    (let [hot (update (update (fixture) :master dissoc :automation) :items conj
                      {:id :f9 :type :fx :fx/cell (tg/fk 3 1) :fx/beat-offset 0.0 :track-id :t-look
                       :effects [{:id :f9-e :effect-id :intensity :enabled? true :params {:amount 3.0}}]
                       :timeline/start 0.0 :timeline/duration 16.0})
          free (max-channel (frames (run-f hot 2.0 2) k1))
          capped (max-channel (frames (run-f hot 2.0 2 :chains {[0 3] (master-at 0.3)}) k1))
          in-set (max-channel (frames (run-f hot 2.0 2 :chains {[0 3] (master-at 0.3)} :vr {:fx-on [(tg/fk 0 3)]}) k1))]
      (is (< 0.9 free) "without a Master, F's look brightens")
      (is (<= capped (+ 0.3 1e-9)) (str capped))
      (is (< 0.25 capped) "and the Master dims rather than darkens")
      (is (<= in-set (+ 0.3 1e-9)) (str "the Master's cell in the FX set, which switched it on, is never left out: " in-set)))))

(deftest a-recorded-blackout-darkens-its-show-test
  (let [at (fn [show beat] (run-f show beat 2))
        no-b1 (without (fixture) :b1)]
    (is (= {} (frames (at (fixture) 5.5) k1)) "inside b1, F draws nothing")
    (doseq [beat [4.9 6.0]]
      (is (seq (frames (at (fixture) beat) k1)))
      (is (= (frames (at no-b1 beat) k1) (frames (at (fixture) beat) k1)) (str "at " beat ", as without b1")))
    (is (= (:pulses (at no-b1 5.5)) (:pulses (at (fixture) 5.5))) "the snapshot's presses: unchanged, nothing pulses for it")
    (testing "b1's track muted: as without it"
      (let [muted (update (fixture) :tracks (fn [ts] (mapv #(cond-> % (= :t-dark (:id %)) (assoc :muted? true)) ts)))]
        (is (= (frames (at no-b1 5.5) k1) (frames (at muted 5.5) k1)))))))

(def ^:private s2 #uuid "00000000-0000-4000-8000-0000000005f2")

(deftest a-recorded-blackout-leaves-other-cues-lit-test
  (let [other {s2 (without (fixture) :b1)}
        with (run-f (fixture) 5.5 2 :extra-shows other)
        none (run-f (without (fixture) :b1) 5.5 2 :extra-shows other)]
    (is (= {} (frames with k1)))
    (is (seq (frames with (tg/ck 0 0))))
    (is (= (frames none (tg/ck 0 0)) (frames with (tg/ck 0 0))) "the grid cue as without b1")
    (is (= (frames none (shows/play-key s2)) (frames with (shows/play-key s2))) "the second show as without b1")))

(deftest an-fx-items-reroute-never-plays-at-replay-test
  (testing "T1's review: cue-refs counts no :fx item, and nothing checks an FX item against the audience at replay; so its Reroute, which the live rule would refuse in its cell, never plays"
    (let [rig (rig-shows/rig-state)
          hop {:active? false :items [{:id :rr :effect-id :reroute :enabled? true :params {:table {:all :crowd}}}]}
          show (update (fixture) :items conj {:id :f8 :type :fx :fx/cell (tg/fk 5 5) :track-id :t-look
                                               :effects (:items hop) :timeline/start 0.0 :timeline/duration 16.0})
          state (tg/with-fx rig [5 5] hop)]
      (is (true? (library/audience-fx? state (tg/fk 5 5) (library/audience-groups state)))
          "live, the audience rule refuses its cell's Reroute to the crowd")
      (is (= #{} (targets/cue-refs {:items [(last (:items show))]} nil nil)) "cue-refs counts none of it")
      (is (not-any? #(= :reroute (:effect-id %))
                    (mapcat :effects (replay/look-at (replay/index show (model/playing-items show {}) nil) 2.0 #{}))))
      (init! {s1 show} {})
      (state/swap-state! merge (select-keys rig [:projectors :virtual-projectors :rig]))
      (play! s1 2.0)
      (is (= #{:all} (set (keys (frames (quiet #(ticks! 0 2)) k1)))) "F's frames stay where its clips draw"))))

(deftest replay-writes-only-the-status-test
  (testing "2 s of F write app state only on the status paths"
    (let [paths (vals show-time/status-paths)
          writes (atom [])
          strip #(reduce (fn [m p] (assoc-in m p nil)) % paths)]
      (init! {s1 (fixture)} {})
      (play! s1 0.0)
      (add-watch (state/get-context-atom) ::w
                 (fn [_ _ old new]
                   (let [o (state/root-context->snapshot old) n (state/root-context->snapshot new)]
                     (swap! writes conj (not= (strip o) (strip n))))))
      (try (ticks! 0 121) (finally (remove-watch (state/get-context-atom) ::w)))
      (is (<= (count @writes) 14) (str (count @writes) " writes"))
      (is (not-any? true? @writes) "nothing but the status"))))

(defn- fire! [event] (events/event-handler event))

(defn- overridden [] (get-in @show-time/!runtime [:automation :overridden]))

(defn- look-world!
  ([] (look-world! (fixture)))
  ([show]
   (init! {s1 show} {})
   (state/swap-state! #(-> %
                           (starter/apply-starter-cue-chains)
                           (starter/apply-starter-vibes)
                           (tg/with-cue [0 0] (grid-cue))
                           (tg/with-fx [0 1] (assoc (get fx-set [0 1]) :active? false))
                           (tg/with-cue [3 3] (grid-cue))
                           (assoc-in [:config :vibes :library :vibe-1 :bed] (tg/ck 3 3))
                           (assoc-in [:config :vibes :library :vibe-1 :fx] [(tg/fk 0 1)])))
   (fire! {:event/type :vibe/select :vibe :vibe-1})
   (play! s1 2.0)))

(deftest an-operator-input-hands-the-look-back-test
  (look-world!)
  (let [before (quiet #(ticks! 0 2))]
    (is (= [(tg/fk 0 1)] (get-in (state/get-raw-state) [:vibe-runtime :fx-on])) "the vibe's FX set is on")
    (is (= {} (overridden)))
    (fire! {:event/type :vibe/press :role :hit :src :pad})
    (fire! {:event/type :vibe/release :role :hit :src :pad})
    (quiet #(ticks! 2 2))
    (is (= {} (overridden)) "#30: a HIT plays its pulse over the show and hands nothing back")
    (fire! {:event/type :vibe/press :role :flash :src :pad})
    (fire! {:event/type :vibe/release :role :flash :src :pad})
    (quiet #(ticks! 4 2))
    (is (= {k1 #{:look}} (overridden)) "a FLASH press from a pad hands F's look back")
    (let [s (ticks! 6 20)]
      (is (= {k1 #{:look}} (get-in (state/get-raw-state) [:playback :automation])) "the status copy, for the button")
      (is (seq (frames s k1))))
    (fire! {:event/type :automation/re-enable})
    (quiet #(ticks! 26 2))
    (is (= {} (overridden)) "Back to show")
    (fire! {:event/type :vibe/select :vibe :vibe-2})
    (quiet #(ticks! 28 2))
    (is (= {k1 #{:look}} (overridden)) "a vibe select hands it back too")
    (play! s1 2.0)
    (quiet #(ticks! 30 2))
    (is (= {} (overridden)) "a new run: F's look again")
    (fire! {:event/type :vibe/press :role :vibe :src :input})
    (quiet #(ticks! 32 2))
    (is (= {k1 #{:look}} (overridden)) "a VIBE press from an input")
    (state/swap-state! update :playback cue-timing/deactivate-cue k1)
    (quiet #(ticks! 34 2))
    (is (= {} (overridden)) "F stopped: its entry dropped, the vibe has its look")
    (is (seq before))))

(deftest the-handed-back-look-is-the-live-grid-test
  (testing "once handed back, F's frames get the live FX set, as a show without a look does"
    (let [run (fn [show touch?]
                (look-world! show)
                (quiet #(ticks! 0 2))
                (is (= [(tg/fk 0 1)] (get-in (state/get-raw-state) [:vibe-runtime :fx-on])))
                (when touch? (fire! {:event/type :vibe/press :role :vibe :src :pad}))
                (frames (quiet #(ticks! 2 2)) k1))]
      (is (not= (run (fixture) false) (run (fixture) true)))
      (is (= (run (without (fixture) :f1 :f2 :f3 :f4) true) (run (fixture) true)) "everything live, as today"))))

(deftest auto-advance-and-blackout-dont-hand-the-look-back-test
  (look-world!)
  (quiet #(ticks! 0 2))
  (is (= {} (overridden)))
  (doseq [[label event] [["auto-advance" {:event/type :vibe/advance :reason :gap :from :vibe-1}]
                         ["release-all" {:event/type :vibe/release-all}]
                         ["the watchdog's release" {:event/type :vibe/release :role :flash :reason :watchdog}]
                         ["BLACKOUT" {:event/type :vibe/press :role :blackout}]
                         ["E-STOP" {:event/type :vibe/press :role :estop}]
                         ["a FLASH during E-STOP" {:event/type :vibe/press :role :flash :src :pad}]
                         ["E-STOP's hold" {:event/type :vibe/press :role :estop :input-time 0}]
                         ["E-STOP's release" {:event/type :vibe/release :role :estop :input-time 1000}]]]
    (fire! event)
    (quiet #(ticks! 4 2))
    (is (= {} (overridden)) label))
  (is (= {} (get-in (state/get-raw-state) [:playback :automation])))
  (testing "with the look handed back, BLACKOUT and Play leave it handed back: its restart is no new run"
    (look-world!)
    (quiet #(ticks! 0 2))
    (fire! {:event/type :vibe/press :role :flash :src :pad})
    (fire! {:event/type :vibe/release :role :flash :src :pad})
    (quiet #(ticks! 2 2))
    (is (= {k1 #{:look}} (overridden)) "a FLASH hands F's look back")
    (let [vr #(get-in (state/get-raw-state) [:vibe-runtime %])
          look (vr :fx-on)
          bed (:cell (:bed (vr :voices)))]
      (is (= [(tg/fk 0 1)] look) "the vibe's FX set, which F's frames now take")
      (fire! {:event/type :vibe/press :role :blackout})
      (quiet #(ticks! 4 2))
      (is (= {k1 #{:look}} (overridden)) "BLACKOUT")
      (is (= look (vr :fx-on)) "the look held in the dark")
      (fire! {:event/type :transport/play})
      (let [s (quiet #(ticks! 6 2))]
        (is (= {k1 #{:look}} (overridden)) "Play")
        (testing "after Play, what was there before is there again"
          (is (= look (vr :fx-on)))
          (is (every? #(true? (:active? (tg/fx-at (state/get-raw-state) %))) look))
          (is (= bed (:cell (:bed (vr :voices)))) "the bed's cell")
          (is (seq (frames s k1)) "and F draws"))))
    (ticks! 8 20)
    (is (= {k1 #{:look}} (get-in (state/get-raw-state) [:playback :automation])) "the status copy, for the button")))

(deftest a-recorded-bed-keeps-the-live-bed-off-test
  (testing "while F plays its bed clip bd, the live bed's run is off the lasers, and keeps its place"
    (look-world!)
    (let [{:keys [cell]} (get-in (state/get-raw-state) [:vibe-runtime :voices :bed])
          s (quiet #(ticks! 0 3))]
      (is (some? cell) "the vibe's bed plays")
      (is (nil? (frames s cell)) "but not on the lasers")
      (is (some? (get-in s [:positions cell])) "its run keeps its position")
      (fire! {:event/type :vibe/press :role :vibe :src :pad})
      (is (seq (frames (quiet #(ticks! 3 2)) cell)) "an operator's press brings it back")
      (fire! {:event/type :automation/re-enable})
      (is (nil? (frames (quiet #(ticks! 5 2)) cell)) "Back to show takes it off again")
      (state/swap-state! update :playback cue-timing/deactivate-cue k1)
      (is (seq (frames (quiet #(ticks! 7 2)) cell)) "F stopped: the vibe's bed again"))))

(deftest a-pass-recording-the-look-leaves-it-on-test
  (testing "a pass that records F's look: a FLASH and a VIBE tap during it hand back only F's bed, which it doesn't record; its end clears :look"
    (state/init-state! (-> (domains/build-initial-state)
                           (starter/apply-starter-cue-chains)
                           (starter/apply-starter-vibes)
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:chains :shows s1] (fixture))
                           (tg/set-fxs (select-keys fx-set [[0 1]]))
                           (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
                           (assoc-in [:recording :armed s1] #{:t-look})))
    (show-time/reset-runtime!)
    (state/swap-state! assoc-in [:vibe-runtime :fx-on] [(tg/fk 0 1)])
    (let [wall0 (System/currentTimeMillis)
          fire-at! (fn [j event] (fire! (assoc event :input-time (wall-at wall0 j))))]
      (fire-at! 0 {:event/type :timeline/play :show-id s1})
      (ticks! wall0 0 3)
      (fire-at! 3 {:event/type :recording/toggle})
      (ticks! wall0 3 3)
      (is (some? (get-in (state/get-raw-state) [:recording :session])) "recording")
      (is (false? (get-in @show-time/!runtime [:replay k1 :index :look?])) "the pass quiets F's look")
      (fire-at! 6 {:event/type :vibe/press :role :flash :src :pad})
      (fire-at! 6 {:event/type :vibe/release :role :flash :src :pad})
      (fire-at! 6 {:event/type :vibe/press :role :vibe :src :pad})
      (fire-at! 6 {:event/type :vibe/release :role :vibe :src :pad})
      (ticks! wall0 6 2)
      (is (= {k1 #{:look}} (overridden)) "they hand back the bed the pass doesn't record")
      (fire-at! 8 {:event/type :recording/toggle})
      (ticks! wall0 8 40))
    (is (nil? (get-in (state/get-raw-state) [:recording :session])) "the pass is written")
    (is (some #(and (= :fx (:type %)) (= :t-look (:track-id %)) (:take/source %))
              (get-in (state/get-raw-state) [:chains :shows s1 :items]))
        "the look it recorded, as FX items on the Look track's main lane")
    (is (= {} (overridden)) "its end cleared :look")
    (is (true? (get-in @show-time/!runtime [:replay k1 :index :look?])) "F plays its recorded look")
    (is (= {} (get-in (state/get-raw-state) [:playback :automation])))))

(def ^:private fader-keys {:slider-1 [:midi 0 7] :slider-2 [:midi 0 8]})

(defn- faders!
  [levels]
  (state/swap-state! assoc-in [:config :input :macro-map] (into {} (map (fn [[s k]] [k s])) fader-keys))
  (doseq [[slot v] levels] (store/set-continuous-value! (fader-keys slot) v)))

(defn- run-faders
  [show beat n levels & {:keys [chains overridden vr]}]
  (init! {s1 show} {[0 0] (grid-cue)})
  (state/swap-state! #(cond-> (tg/set-fxs % (or chains {}))
                        vr (assoc :vibe-runtime (merge (:vibe-runtime %) vr))))
  (faders! levels)
  (play! s1 beat)
  (trigger! (tg/ck 0 0))
  (quiet #(ticks! 0 1))
  (when overridden (swap! show-time/!runtime assoc-in [:automation :overridden k1] overridden))
  (quiet #(ticks! 1 n)))

(defn- curves-only
  []
  (without (fixture) :p1 :p2 :p3 :m1 :c0 :c1 :f1 :f2 :f3 :f4 :b1 :v1 :v2 :v3 :bd))

(def ^:private live-master {[0 3] (master-at 1.0)})

(defn- near? [want got] (< (Math/abs (- (double want) (double got))) 1e-6))

(defn- without-slot [show & slots]
  (let [auto (apply dissoc (get-in show [:master :automation]) slots)]
    (if (seq auto)
      (assoc-in show [:master :automation] auto)
      (update show :master dissoc :automation))))

(deftest fader-automation-dims-the-show-test
  (testing "a lit point ends at the curve × the live Master"
    (store/clear-continuous-values!)
    (let [at (fn [show beat & opts] (max-channel (frames (apply run-faders show beat 1 {:slider-1 0.8} :chains live-master opts) k1)))]
      (is (near? 0.4 (at (curves-only) 5.0)) "live 0.8, F's 0.5: 0.4")
      (is (near? 0.8 (at (without-slot (curves-only) :slider-1) 5.0)) "no curve on slot 1: the live Master alone")
      (is (near? 0.8 (at (curves-only) 5.0 :overridden #{:slider-1})) "slot 1 handed back: its curve ignored")
      (is (near? 0.16 (at (fixture) 7.0)) "F's whole show at 7.0: 0.2 after its look")
      (is (near? 0.16 (at (fixture) 7.0 :overridden #{:look})) "the look handed back: the dimmer still runs, with no look before it")
      (is (= (frames (run-faders (without-slot (curves-only) :slider-1) 13.0 1 {:slider-1 0.8} :chains live-master) k1)
             (frames (run-faders (curves-only) 13.0 1 {:slider-1 0.8} :chains live-master) k1))
          "at 1.0 (after last point) F draws as without a curve: 1.0 dims nothing")))
  (testing "the curve reaches only F: the grid cue beside it, and the snapshot's live faders, as without it"
    (let [with (run-faders (curves-only) 5.0 1 {:slider-1 0.8} :chains live-master)
          none (run-faders (without-slot (curves-only) :slider-1) 5.0 1 {:slider-1 0.8} :chains live-master)]
      (is (= (frames none (tg/ck 0 0)) (frames with (tg/ck 0 0))))
      (is (= {:slider-1 0.8 :slider-2 nil} (select-keys (merge {:slider-2 nil} (:faders with)) [:slider-1 :slider-2])))
      (is (near? 0.5 (get-in with [:automation :slider-1])) "the meters' show value")
      (is (nil? (get-in none [:automation :slider-1])) "slot 2 still plays there"))))

(deftest fader-1-has-the-last-word-over-live-colours-test
  (store/clear-continuous-values!)
  (let [white (static-cell :set-color {:red 1.0 :green 1.0 :blue 1.0})
        bright (static-cell :intensity {:amount 3.0})
        master (get live-master [0 3])
        mixed (update master :items into (:items white))
        run (fn [show beat chains & opts] (apply run-faders show beat 1 {:slider-1 0.8} :chains chains opts))
        no-curve (without-slot (curves-only) :slider-1)]
    (doseq [[what want show beat chains opts]
            [["a colour cell after the Master" 0.4 (curves-only) 5.0 {[0 3] master [1 3] white} nil]
             ["further down the curve" 0.16 (curves-only) 7.0 {[0 3] master [1 3] white} nil]
             ["a brightening cell after the Master" 0.4 (curves-only) 5.0 {[0 3] master [1 3] bright} nil]
             ["the Master and the colour in one cell" 0.4 (curves-only) 5.0 {[0 3] mixed} nil]
             ["under the show's own look" 0.16 (fixture) 7.0 {[0 3] master [1 3] white} nil]
             ["no curve: the live fader alone" 0.8 no-curve 5.0 {[0 3] mixed} nil]
             ["the curve handed back: the live fader alone" 0.8 (curves-only) 5.0 {[0 3] mixed} [:overridden #{:slider-1}]]
             ["the Master off: the curve alone" 0.5 (curves-only) 5.0 {[0 3] (assoc master :active? false) [1 3] white} nil]
             ["no effect cell: the curve alone" 0.5 (curves-only) 5.0 {} nil]]]
      (is (near? want (max-channel (frames (apply run show beat chains opts) k1)))
          (str what ": the curve and the live fader, each once")))
    (is (near? 0.8 (max-channel (frames (run (curves-only) 5.0 {[0 3] mixed}) (tg/ck 0 0))))
        "the grid cue beside it: the live fader alone")
    (testing "the preview shows what is sent"
      (init! {s1 (curves-only)} {})
      (state/swap-state! #(-> (merge % (select-keys (rig-shows/rig-state) [:projectors :virtual-projectors :rig]))
                              (tg/set-fxs {[0 3] mixed})))
      (faders! {:slider-1 0.8})
      (play! s1 5.0)
      (let [s (quiet #(ticks! 0 2))
            preview (deref (:preview s))
            brightest (fn [frame] (max-channel {:all frame}))
            drawn (into {} (keep (fn [[pid d]] (when-let [{:keys [frame]} @d] [pid (brightest frame)]))) (:projector-frames preview))]
        (is (near? 0.4 (brightest (:points preview))))
        (is (< 1 (count drawn)))
        (doseq [[pid shown] drawn]
          (is (near? 0.4 shown) (str pid))
          (is (near? shown (brightest (me/projector-frame pid s))) (str pid)))))))

(defn- morph-size
  []
  {:id :m1 :type :fx :name "Morph: Size" :fx/cell (tg/fk 3 1) :fx/beat-offset 0.0 :track-id :t-look
   :effects (:items (faders/morph-cell :size nil))
   :timeline/start 0.0 :timeline/duration 16.0 :recorded {:vibe :v-1 :by :set :session :rec-1 :pass 2}})

(deftest morph-automation-reaches-the-look-test
  (testing "Master slot 2 drives F's look's Morph; a grid Morph on the grid cue follows the live fader"
    (let [show (update (curves-only) :items conj (morph-size))
          grid-morph {[3 2] (assoc (faders/morph-cell :size nil) :active? true)}
          run (fn [show] (run-faders show 6.5 1 {:slider-2 0.0} :chains grid-morph))
          with (run show)
          none (run (without-slot show :slider-2))]
      (is (< (* 2.5 (width (:all (frames none k1)))) (width (:all (frames with k1))))
          "at 6.5 Master Morph is at 1.0 (1.5x) where the live fader is at 0 (0.5x)")
      (is (= (frames none (tg/ck 0 0)) (frames with (tg/ck 0 0))) "the grid cue's Morph follows the live fader")
      (is (near? 1.0 (get-in with [:automation :slider-2]))))))

(deftest live-master-caps-fader-automation-test
  (testing "live Master 0.3, F's curve at 1.0, its look's Intensity at 3.0: at most 0.3"
    (let [hot (update (fixture) :items conj {:id :f9 :type :fx :fx/cell (tg/fk 3 1) :fx/beat-offset 0.0 :track-id :t-look
                                              :effects [{:id :f9-e :effect-id :intensity :enabled? true :params {:amount 3.0}}]
                                              :timeline/start 0.0 :timeline/duration 16.0})
          capped (max-channel (frames (run-faders hot 13.0 1 {:slider-1 0.3} :chains live-master) k1))]
      (is (<= capped (+ 0.3 1e-9)) (str capped))
      (is (< 0.25 capped))))
  (testing "a show's content that follows fader 1 never reads it above the live fader, whatever its curve"
    (let [hot (-> (curves-only)
                  (update :items (fn [items] (mapv #(cond-> % (= :h1 (:id %))
                                                      (assoc :effects [{:id :h1-i :effect-id :intensity :enabled? true
                                                                        :params {:amount {:type :macro :active? true :slot :slider-1
                                                                                          :min 0.0 :max 3.0 :default 1.0}}}]))
                                                   items))))
          live (max-channel (frames (run-faders (without-slot hot :slider-1) 13.0 1 {:slider-1 0.3}) k1))
          replayed (max-channel (frames (run-faders hot 13.0 1 {:slider-1 0.3}) k1))]
      (is (near? 0.9 live) "live, the clip's own Intensity at 0.3 × 3")
      (is (near? live replayed) "F's curve at 1.0 reads as the live 0.3, no brighter"))))

(defn- fader! [slot v] (store/set-continuous-value! (fader-keys slot) v))

(deftest moving-a-fader-overrides-its-automation-test
  (testing "a fader moved more than 0.02 from where it was when F began hands F's curve on it back"
    (store/clear-continuous-values!)
    (let [s (run-faders (curves-only) 5.0 2 {:slider-1 0.8 :slider-2 0.3} :chains live-master)]
      (is (near? 0.4 (max-channel (frames s k1))))
      (is (= {} (overridden)))
      (fader! :slider-1 0.815)
      (quiet #(ticks! 3 2))
      (is (= {} (overridden)) "0.015: within 0.02")
      (fader! :slider-1 0.85)
      (let [s (quiet #(ticks! 5 2))]
        (is (= {k1 #{:slider-1}} (overridden)) "fader 1's curve handed back, fader 2's not")
        (is (near? 0.85 (max-channel (frames s k1))) "no dimmer: the live Master alone")
        (is (nil? (get-in s [:automation :slider-1])) "the meter says no show value on it")
        (is (some? (get-in s [:automation :slider-2]))))
      (fader! :slider-1 0.8)
      (quiet #(ticks! 7 2))
      (is (= {k1 #{:slider-1}} (overridden)) "back where it was: still handed back, until Back to show")
      (ticks! 9 20)
      (is (= {k1 #{:slider-1}} (get-in (state/get-raw-state) [:playback :automation])) "the status copy lights Back to show")))
  (testing "two shows that began at different fader values each keep their own ref"
    (store/clear-continuous-values!)
    (init! {s1 (curves-only) s2 (curves-only)} {})
    (faders! {:slider-1 0.5})
    (play! s1 0.0)
    (quiet #(ticks! 0 2))
    (fader! :slider-1 0.515)
    (play! s2 0.0)
    (quiet #(ticks! 2 2))
    (fader! :slider-1 0.53)
    (quiet #(ticks! 4 2))
    (is (= {k1 #{:slider-1}} (overridden)) "F's ref 0.5: moved 0.03; the second show's 0.515: moved 0.015"))
  (testing "a fader with no value yet takes its first one as its ref"
    (store/clear-continuous-values!)
    (init! {s1 (curves-only)} {})
    (faders! {})
    (play! s1 0.0)
    (quiet #(ticks! 0 2))
    (fader! :slider-1 0.2)
    (quiet #(ticks! 2 2))
    (is (= {} (overridden)))
    (fader! :slider-1 0.3)
    (quiet #(ticks! 4 2))
    (is (= {k1 #{:slider-1}} (overridden))))
  (testing "a new run of F gives it its curves back"
    (play! s1 0.0)
    (quiet #(ticks! 6 2))
    (is (= {} (overridden)))))

(deftest re-enable-restores-automation-test
  (store/clear-continuous-values!)
  (run-faders (curves-only) 5.0 2 {:slider-1 0.8} :chains live-master)
  (fader! :slider-1 0.9)
  (quiet #(ticks! 3 2))
  (is (= {k1 #{:slider-1}} (overridden)))
  (fire! {:event/type :automation/re-enable})
  (let [s (quiet #(ticks! 5 2))]
    (is (= {} (overridden)) "Back to show")
    (is (near? 0.45 (max-channel (frames s k1))) "F's 0.5 under the live 0.9"))
  (fader! :slider-1 0.91)
  (quiet #(ticks! 7 2))
  (is (= {} (overridden)) "the ref is where the fader was at Back to show: 0.01 moves nothing")
  (fader! :slider-1 0.95)
  (quiet #(ticks! 9 2))
  (is (= {k1 #{:slider-1}} (overridden))))

(deftest a-recorded-slot-is-never-overridden-test
  (testing "a pass that records F's faders: moving them never hands their curves back; its end writes the curves and takes the refs again"
    (store/clear-continuous-values!)
    (state/init-state! (-> (domains/build-initial-state)
                           (assoc-in [:timing :bpm] 120.0)
                           (assoc-in [:chains :shows s1] (curves-only))
                           (tg/set-fxs live-master)
                           (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
                           (assoc-in [:recording :armed s1] #{:t-faders})))
    (show-time/reset-runtime!)
    (faders! {:slider-1 0.8 :slider-2 0.3})
    (fire! {:event/type :timeline/play :show-id s1})
    (ticks! 0 3)
    (fire! {:event/type :recording/toggle})
    (ticks! 3 3)
    (is (some? (get-in (state/get-raw-state) [:recording :session])) "recording")
    (is (empty? (get-in @show-time/!runtime [:replay k1 :index :slots])) "the pass quiets F's curves")
    (doseq [[i v] (map vector (range) [0.6 0.4 0.2 0.5])]
      (fader! :slider-1 v)
      (fader! :slider-2 (- 1.0 v))
      (ticks! (+ 6 (* 4 i)) 4))
    (is (= {} (overridden)) "never overridden while the pass records them")
    (fire! {:event/type :recording/toggle})
    (ticks! 30 40)
    (is (nil? (get-in (state/get-raw-state) [:recording :session])) "the pass is written")
    (let [auto (get-in (state/get-raw-state) [:chains :shows s1 :master :automation])]
      (is (= #{:slider-1 :slider-2} (set (keys auto))) "both curves on Master automation")
      (is (some #(near? 0.2 (second %)) (:slider-1 auto))))
    (is (= #{:slider-1 :slider-2} (get-in @show-time/!runtime [:replay k1 :index :slots])) "F plays its new curves")
    (is (= {} (overridden)))
    (fader! :slider-1 0.51)
    (ticks! 70 2)
    (is (= {} (overridden)) "the ref taken again after the pass: where the fader was then")
    (is (= {} (get-in (state/get-raw-state) [:playback :automation])))))

(deftest live-slots-are-never-written-test
  (testing "F's curves never write the input store or the snapshot's live :faders"
    (store/clear-continuous-values!)
    (let [s (run-faders (fixture) 5.0 30 {:slider-1 0.8 :slider-2 0.3} :chains live-master)]
      (is (= {[:midi 0 7] 0.8 [:midi 0 8] 0.3} (store/get-all-continuous-values)))
      (is (= {:slider-1 0.8 :slider-2 0.3} (:faders s)))
      (is (some? (:automation s)) "F's curves play"))))

(deftest live-master-caps-a-dimmed-replay-test
  (testing "the curve below 1: F whole, a look Intensity at 3.0, the live Master at 0.3: at most 0.3 × the curve, the FX set on or off"
    (store/clear-continuous-values!)
    (let [hot (update (fixture) :items conj {:id :f9 :type :fx :fx/cell (tg/fk 3 1) :fx/beat-offset 0.0 :track-id :t-look
                                              :effects [{:id :f9-e :effect-id :intensity :enabled? true :params {:amount 3.0}}]
                                              :timeline/start 0.0 :timeline/duration 16.0})
          master {[0 3] (master-at 1.0)}]
      (doseq [[beat curve] [[2.0 0.75] [7.0 0.2]]
              [label chains vr] [["no FX set" master nil]
                                 ["the FX set on" (merge master fx-set) {:fx-on [(tg/fk 0 1) (tg/fk 5 5)]}]
                                 ["the Master's cell in the FX set" (merge master fx-set) {:fx-on [(tg/fk 0 1) (tg/fk 5 5) (tg/fk 0 3)]}]]]
        (let [m (max-channel (frames (run-faders hot beat 1 {:slider-1 0.3} :chains chains :vr vr) k1))]
          (is (<= m (+ (* 0.3 curve) 1e-6)) (str label " at " beat ": " m))
          (is (pos? m) (str label " at " beat ": lit"))))
      (testing "a look but no fader curve"
        (let [m (max-channel (frames (run-faders (update hot :master dissoc :automation) 2.0 1 {:slider-1 0.3} :chains master) k1))]
          (is (< 0.0 m (+ 0.3 1e-6)) (str m))))))
  (testing "a ##NaN point in fader 1's curve dims as if it weren't there"
    (is (near? 0.4 (max-channel (frames (run-faders (assoc-in (curves-only) [:master :automation :slider-1] [[0.0 1.0] [4.0 0.5] [5.0 ##NaN] [8.0 0.5] [12.0 1.0]])
                                                    5.0 1 {:slider-1 0.8} :chains live-master) k1))))))
