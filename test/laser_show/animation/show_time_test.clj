(ns laser-show.animation.show-time-test
  "show-time/step: the clock's pure step from app state's intents and requests.
   App state is built by the real
   handlers through events/event-handler, so intents have their real shape."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.show-time :as show-time]
            [laser-show.djlink.decks :as decks]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.modulator :as modulator]
            [laser-show.input.mtc :as mtc]
            [laser-show.input.timecode-hub :as timecode-hub]
            [laser-show.input.mtc-test :as mtc-test]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.replay :as replay]
            [laser-show.timeline.shows :as shows]))

(def ^:private circle
  {:items [{:type :preset :preset-id :circle :enabled? true}]})

(defn- timeline [extra]
  (merge {:editor-type :timeline
          :tracks [{:id :t :type :track}]
          :items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                   :timeline/start 0.0 :timeline/duration 16.0}]}
         extra))

(def ^:private tl
  #uuid "00000000-0000-0000-0000-0000000000a0")

(def ^:private TL (shows/play-key tl))

(def ^:private doc-id
  #uuid "00000000-0000-0000-0000-00000000d0c1")

(defn- init!
  ([chains] (init! chains nil))
  ([chains shows]
   (state/init-state! (cond-> (-> (domains/build-initial-state)
                                  (tg/set-cues chains)
                                  (assoc-in [:timing :bpm] 120.0)
                                  (assoc-in [:project :document-id] doc-id))
                        (some? shows) (assoc-in [:chains :shows] shows)))
   (show-time/reset-runtime!)))

(use-fixtures :each (fn [f] (init! {}) (f)))

(defn- handle! [event]
  (events/event-handler event)
  (state/get-raw-state))

(defn- step
  ([runtime now-ms] (step runtime now-ms nil))
  ([runtime now-ms mtc-pos] (show-time/step runtime (state/get-raw-state) {:timecode mtc-pos} now-ms)))

(defn- run-at
  [runtime & now-mss]
  (reduce #(:runtime (step %1 %2)) runtime now-mss))

(defn- run-id [cell]
  (get-in (state/get-raw-state) [:playback :active-cues cell :run]))

(defn- run-of [runtime cell]
  (get-in runtime [:runs (run-id cell)]))

(defn- beats [runtime cell]
  (:accumulated-beats (run-of runtime cell)))

(defn- close? [expected actual]
  (and (number? actual) (< (Math/abs (- (double expected) (double actual))) 1e-6)))

(def ^:private tick-ms (/ 1000.0 60))

(def ^:private start (show-time/step show-time/initial-runtime {} nil 0.0))

(deftest new-run-starts-at-its-start-beat-test
  (init! {[0 0] circle} {tl (timeline {})})
  (let [global {:accumulated-beats 7.25 :accumulated-ms 3625.0 :phase-offset 0.0
                :phase-offset-target 0.0 :effective-beats 7.25 :last-frame-time 1000.0}
        rt0 (assoc show-time/initial-runtime :global global)]
    (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
    (is (= {:run (run-id (tg/ck 0 0))} (get-in (state/get-raw-state) [:playback :active-cues (tg/ck 0 0)]))
        "the intent names a run and holds no position")
    (is (uuid? (run-id (tg/ck 0 0))))
    (let [rt1 (run-at rt0 1000.0)
          r1 (run-of rt1 (tg/ck 0 0))]
      (is (= [0.0 1000.0 (tg/ck 0 0)] ((juxt :accumulated-beats :last-frame-time :cell) r1)))
      (is (close? 0.25 (:phase-offset-target r1)) "toward the global beat phase, (mod 7.25 1)")
      (let [r1' (run-of (run-at rt1 (+ 1000.0 tick-ms)) (tg/ck 0 0))]
        (is (close? (/ 1.0 30) (:accumulated-beats r1')) "one tick at 120 BPM is 1/30 beat")
        (is (< 0.0 (:phase-offset r1') 0.25) "gliding toward 0.25")))
    (testing "a timeline starts at its start beat, with no glide"
      (handle! {:event/type :timeline/play :show-id tl :from 3.0})
      (is (= {:run (run-id TL) :timeline? true :start-beat 3.0}
             (get-in (state/get-raw-state) [:playback :active-cues TL])))
      (let [r2 (run-of (run-at rt0 1000.0) TL)]
        (is (= [true 3.0 0.0 0.0] ((juxt :timeline? :accumulated-beats :phase-offset :phase-offset-target) r2)))))))

(deftest removed-intent-drops-the-run-test
  (init! {[0 0] circle [1 0] circle})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (handle! {:event/type :grid/trigger-cell :col 1 :row 0})
  (let [rt (run-at (:runtime start) 0.0 500.0)]
    (is (= 2 (count (:runs rt))))
    (testing "untriggered"
      (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
      (is (= #{(tg/ck 1 0)} (set (map :cell (vals (:runs (run-at rt 516.0))))))))
    (testing "cleared"
      (handle! {:event/type :grid/clear-cell :col 1 :row 0})
      (is (empty? (:runs (run-at rt 516.0)))))))

(deftest moved-cue-keeps-its-position-test
  (init! {[0 0] circle})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (let [r (run-id (tg/ck 0 0))
        rt (run-at (:runtime start) 0.0 500.0 1000.0 1500.0 1750.0)]
    (is (close? 3.5 (beats rt (tg/ck 0 0))))
    (handle! {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 1 :to-row 1})
    (is (= r (run-id (tg/ck 0 0))) "the intent keeps its key, its cue's")
    (let [rt' (run-at rt (+ 1750.0 tick-ms))]
      (is (= (tg/ck 0 0) (:cell (get-in rt' [:runs r]))))
      (is (close? (+ 3.5 (/ 1.0 30)) (get-in rt' [:runs r :accumulated-beats])))
      (is (= {(tg/ck 0 0) (get-in rt' [:runs r :accumulated-beats])} (show-time/positions rt'))))))

(deftest paused-run-holds-test
  (init! {} {tl (timeline {})})
  (handle! {:event/type :timeline/play :show-id tl :from 2.0})
  (let [rt (run-at (:runtime start) 0.0)]
    (is (close? 2.0 (beats rt TL)))
    (handle! {:event/type :timeline/toggle-play :show-id tl})
    (let [rt (run-at rt 500.0)]
      (is (close? 2.0 (beats rt TL)) "held")
      (handle! {:event/type :timeline/play :show-id tl})
      (is (close? 3.0 (beats (run-at rt 1000.0) TL)) "resumed from where it paused"))))

(deftest a-paused-show-made-shorter-moves-to-its-new-end-test
  (init! {} {tl (timeline {})})
  (handle! {:event/type :timeline/play :show-id tl :from 10.0})
  (handle! {:event/type :timeline/toggle-play :show-id tl})
  (let [r (run-id TL)
        op! #(handle! {:event/type :timeline/apply-op :show-id tl :op %})
        rt (run-at (:runtime start) 0.0 100.0)
        _ (is (close? 10.0 (beats rt TL)) "paused at 10 of its 16 beats")
        _ (op! {:op :set-length :beats 6.0})
        rt (run-at rt 200.0)]
    (testing "its end handle drawn in to 6: at 6, still paused, the same run"
      (is (close? 6.0 (beats rt TL)))
      (is (= [true r] [(:paused? (run-of rt TL)) (run-id TL)])))
    (let [_ (handle! {:event/type :edit/undo})
          rt (run-at rt 300.0)
          _ (is (close? 6.0 (beats rt TL)) "16 beats again by Undo: it stays where it was")
          _ (op! {:op :delete-clips :clip-ids #{:a}})
          rt (run-at rt 400.0)]
      (testing "its only clip deleted: the show ends at 0, and so does the playhead"
        (is (close? 0.0 (beats rt TL))))
      (let [_ (handle! {:event/type :edit/undo})
            _ (op! {:op :set-length :beats 30.0})
            _ (handle! {:event/type :timeline/seek :show-id tl :beat 25.0})
            rt (run-at rt 500.0)
            _ (is (close? 25.0 (beats rt TL)))
            _ (handle! {:event/type :edit/undo})
            rt (run-at rt 600.0)]
        (testing "made 30 beats long, seeked to 25, then Undo: back at its clip's end, 16"
          (is (close? 16.0 (beats rt TL)))
          (is (true? (:paused? (run-of rt TL)))))))))

(deftest seek-request-applies-once-test
  (init! {} {tl (timeline {})})
  (handle! {:event/type :timeline/play :show-id tl :from 3.0})
  (let [rt (run-at (:runtime start) 0.0)]
    (handle! {:event/type :timeline/seek :show-id tl :beat 9.0})
    (let [{:keys [id beat]} (get-in (state/get-raw-state) [:playback :active-cues TL :seek])]
      (is (uuid? id))
      (is (= 9.0 beat)))
    (let [rt1 (run-at rt tick-ms)
          rt2 (run-at rt1 (* 2 tick-ms))]
      (is (close? (+ 9.0 (/ 1.0 30)) (beats rt1 TL)) "seeked, then advanced")
      (is (close? (+ 9.0 (/ 2.0 30)) (beats rt2 TL)) "the same intent again: a seek applies once"))))

(defn- anim-global-clock
  [clock]
  (let [c (merge (:global show-time/initial-runtime) clock)]
    (assoc c :effective-beats (+ (:accumulated-beats c) (:phase-offset c)))))

(defn- with-runs
  [runtime cell->timing]
  (reduce-kv (fn [rt cell timing] (update-in rt [:runs (run-id cell)] merge timing))
             runtime cell->timing))

(deftest restart-request-resets-everything-once-test
  (init! {[0 0] circle [1 0] circle})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (handle! {:event/type :grid/trigger-cell :col 1 :row 0})
  (let [rt (-> (run-at (:runtime start) 0.0 1000.0)
               (assoc :global (anim-global-clock {:accumulated-beats 10.0 :accumulated-ms 5000.0 :phase-offset 0.0
                                                  :phase-offset-target 0.0 :last-frame-time 1000.0}))
               (with-runs {(tg/ck 0 0) {:accumulated-beats 5.0 :accumulated-ms 2500.0 :phase-offset 0.3
                                  :phase-offset-target 0.5 :last-frame-time 1000.0}
                           (tg/ck 1 0) {:accumulated-beats 3.0 :accumulated-ms 1500.0 :phase-offset 0.2
                                  :phase-offset-target 0.4 :last-frame-time 1000.0}}))]
    (handle! {:event/type :transport/stop})
    (is (false? (get-in (state/get-raw-state) [:playback :playing?])))
    (is (uuid? (get-in (state/get-raw-state) [:playback :requests :restart :id])))
    (let [rt1 (run-at rt 1000.0)]
      (is (= [0.0 0.0] ((juxt :accumulated-beats :accumulated-ms) (:global rt1))))
      (doseq [cell [(tg/ck 0 0) (tg/ck 1 0)]]
        (is (= [0.0 0.0 0.0 0.0]
               ((juxt :accumulated-beats :accumulated-ms :phase-offset :phase-offset-target) (run-of rt1 cell)))
            (str cell)))
      (testing "it applies once: the next tick advances"
        (let [rt2 (run-at rt1 1500.0)]
          (is (close? 1.0 (beats rt2 (tg/ck 0 0))) "the runs keep counting, as today")
          (testing "retrigger is the same request"
            (handle! {:event/type :transport/retrigger})
            (is (= 0.0 (beats (run-at rt2 1500.0) (tg/ck 0 0))))))))))

(deftest align-request-targets-the-nearest-beat-test
  (init! {[0 0] circle} {tl (timeline {})})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (handle! {:event/type :timeline/play :show-id tl :from 4.35})
  (let [rt (-> (run-at (:runtime start) 1000.0)
               (assoc :global (anim-global-clock {:accumulated-beats 12.35 :accumulated-ms 6175.0 :phase-offset 0.0
                                                  :phase-offset-target 0.0 :last-frame-time 1000.0}))
               (with-runs {(tg/ck 0 0) {:accumulated-beats 4.35 :phase-offset 0.0 :phase-offset-target 0.0}}))]
    (handle! {:event/type :timing/tap-tempo :time 2000})
    (let [rt1 (run-at rt 1000.0)]
      (is (= 0.0 (:phase-offset (:global rt1))) "no snap at the tap")
      (is (close? -0.35 (:phase-offset-target (:global rt1))) "12.35 → 12.0, the shorter way")
      (is (close? -0.35 (:phase-offset-target (run-of rt1 (tg/ck 0 0)))))
      (is (= 0.0 (:phase-offset-target (run-of rt1 TL))) "a timeline doesn't move")
      (is (close? 4.35 (beats rt1 TL))))
    (testing "past the half beat it pulls forward"
      (handle! {:event/type :timing/tap-tempo :time 2500})
      (is (close? 0.2 (:phase-offset-target (:global (run-at (update rt :global assoc :accumulated-beats 12.8 :effective-beats 12.8)
                                                             1000.0))))))))

(deftest shift-request-adds-the-offset-test
  (init! {[0 0] circle} {tl (timeline {})})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (handle! {:event/type :timeline/play :show-id tl :from 2.0})
  (let [rt (-> (run-at (:runtime start) 1000.0)
               (assoc-in [:global :phase-offset] 0.1)
               (assoc-in [:global :phase-offset-target] 0.1)
               (with-runs {(tg/ck 0 0) {:phase-offset 0.05 :phase-offset-target 0.05}}))]
    (events/write-state! update-in [:backend :link] assoc
                         :carabiner-connected? true :link-enabled? true :sync-enabled? true :beat-sync? true)
    (handle! {:event/type :timing/align-to-link-beat :offset 0.25})
    (is (= 0.25 (get-in (state/get-raw-state) [:playback :requests :shift :offset])))
    (let [rt1 (run-at rt 1000.0)]
      (is (close? 0.35 (:phase-offset-target (:global rt1))))
      (is (close? 0.30 (:phase-offset-target (run-of rt1 (tg/ck 0 0)))))
      (is (= 0.0 (:phase-offset-target (run-of rt1 TL))) "timelines keep their position"))))

(deftest shift-keeps-a-glide-to-the-beat-test
  (init! {[0 0] circle})
  (let [clock (fn [phase target] {:accumulated-beats 8.0 :accumulated-ms 4000.0 :last-frame-time 1000.0
                                  :phase-offset phase :phase-offset-target target :effective-beats (+ 8.0 phase)})
        rt (assoc show-time/initial-runtime
                  :global (clock 0.0 0.0)
                  :runs {:gliding (clock 0.0 0.5) :settled (clock 0.0 0.0)
                         :timeline (assoc (clock 0.0 0.0) :timeline? true)})
        targets (fn [rt] (into {:global (get-in rt [:global :phase-offset-target])}
                               (update-vals (:runs rt) :phase-offset-target)))
        moved? (fn [expected rt] (every? (fn [[k v]] (close? v (get (targets rt) k))) expected))]
    (testing "a correction moves every target alike: one still gliding to the beat gets there, moved"
      (is (moved? {:global 0.03 :gliding 0.53 :settled 0.03 :timeline 0.0} (show-time/shift-beats rt 0.03))))
    (testing "the offset is from the global clock's phase now, so the same one twice, or a newer one mid-glide, isn't added up"
      (is (moved? {:global 0.3 :gliding 0.8 :settled 0.3 :timeline 0.0}
                  (-> rt (show-time/shift-beats 0.3) (show-time/shift-beats 0.3))))
      (let [half-way (-> (show-time/shift-beats rt 0.3)
                         (assoc-in [:global :phase-offset] 0.1)
                         (assoc-in [:runs :settled :phase-offset] 0.1)
                         (assoc-in [:runs :gliding :phase-offset] 0.35))]
        (is (moved? {:global 0.25 :gliding 0.75 :settled 0.25 :timeline 0.0} (show-time/shift-beats half-way 0.15)))))
    (testing "asked for as :shift, a cue started off the beat, corrected three times in its glide, ends on the global clock's"
      (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
      (let [started (run-at (assoc rt :global (clock 0.5 0.5) :runs {}) 1000.0)
            corrected (reduce (fn [rt [id offset now-ms]]
                                (state/swap-state! assoc-in [:playback :requests :shift] {:id id :offset offset})
                                (run-at rt now-ms (+ now-ms tick-ms)))
                              started
                              [[:s1 0.2 1100.0] [:s2 -0.1 1200.0] [:s3 0.05 1300.0]])
            end (reduce #(run-at %1 %2) corrected (range 1400.0 30000.0 100.0))
            phase (fn [{:keys [accumulated-beats phase-offset]}] (+ accumulated-beats phase-offset))
            apart (- (phase (:global end)) (phase (run-of end (tg/ck 0 0))))]
        (is (close? 0.5 (:phase-offset-target (run-of started (tg/ck 0 0)))) "it begins half a beat off")
        (is (close? apart (Math/rint apart)) (str "whole beats apart: " apart))))))

(deftest a-cue-started-in-a-glide-aims-where-it-settles-test
  (init! {[0 0] circle})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (let [k (tg/ck 0 0)
        at (fn [phase target] (assoc show-time/initial-runtime
                                     :global {:accumulated-beats 8.0 :accumulated-ms 4000.0 :last-frame-time 1000.0
                                              :phase-offset phase :phase-offset-target target :effective-beats (+ 8.0 phase)}))
        apart (fn [rt]
                (let [end (reduce run-at rt (range 1100.0 40000.0 100.0))
                      phase (fn [{:keys [accumulated-beats phase-offset]}] (+ accumulated-beats phase-offset))
                      d (- (phase (:global end)) (phase (run-of end k)))]
                  (- d (Math/rint d))))
        restart! #(state/swap-state! update-in [:playback :active-cues k] cue-timing/request-restart %)]
    (testing "started half way through the global clock's glide"
      (is (close? 0.0 (apart (run-at (at 0.1 0.4) 1000.0)))))
    (testing "started just after Link's shift, or in the tick that applies it"
      (is (close? 0.0 (apart (run-at (show-time/shift-beats (at 0.0 0.0) -0.45) 1000.0))))
      (state/swap-state! assoc-in [:playback :requests :shift] {:id :s :offset 0.3})
      (is (close? 0.0 (apart (run-at (at 0.0 0.0) 1000.0))))
      (state/swap-state! update-in [:playback :requests] dissoc :shift))
    (testing "restarted alone in a glide"
      (let [playing (run-at (at 0.1 0.4) 1000.0)]
        (restart! :again)
        (is (close? 0.0 (apart (run-at playing 1000.0))))))
    (testing "with no glide, its start and its restart aim at the beat it is at, bit for bit"
      (doseq [phase [0.0 0.1 -0.3 (/ 1.0 3)]]
        (let [started (run-at (at phase phase) 1000.0)
              aim (mod (+ 8.0 phase) 1.0)]
          (is (= aim (:phase-offset-target (run-of started k))))
          (restart! [:alone phase])
          (is (= aim (:phase-offset-target (run-of (run-at started 1000.0) k)))))))))

(deftest nil-request-ids-never-apply-test
  (init! {[0 0] circle})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (let [rt (run-at (:runtime start) 0.0 500.0)
        unchanged? (fn [rt']
                     (and (close? 3.0 (beats rt' (tg/ck 0 0)))
                          (= 0.0 (:phase-offset-target (run-of rt' (tg/ck 0 0))))
                          (= 0.0 (get-in rt' [:global :phase-offset-target]))))]
    (testing "a request without an id"
      (state/swap-state! assoc-in [:playback :requests] {:restart {:id nil} :align {} :shift {:offset 0.5}})
      (is (unchanged? (run-at rt 1000.0 1500.0))))
    (testing "a new document has no requests, and what was applied before stays applied"
      (state/swap-state! assoc-in [:playback :requests] {})
      (is (unchanged? (run-at (assoc-in rt [:applied :restart] (random-uuid)) 1000.0 1500.0)))))
  (testing "restarting the clock doesn't apply a request it already applied"
    (handle! {:event/type :transport/retrigger})
    (show-time/reset-runtime! (state/get-raw-state))
    (is (= (show-time/request-ids (state/get-raw-state)) (:applied @show-time/!runtime)))
    (let [ten-beats (anim-global-clock {:accumulated-beats 10.0 :accumulated-ms 5000.0 :last-frame-time 0.0})]
      (is (close? 11.0 (get-in (run-at (assoc @show-time/!runtime :global ten-beats) 500.0)
                               [:global :accumulated-beats])))
      (testing "(a runtime reset without the state applies it)"
        (show-time/reset-runtime!)
        (is (close? 1.0 (get-in (run-at (assoc @show-time/!runtime :global ten-beats) 500.0)
                                [:global :accumulated-beats])))))))

(deftest timeline-end-reports-until-the-intent-goes-test
  (init! {} {tl (timeline {})})
  (handle! {:event/type :timeline/play :show-id tl :from 15.9})
  (let [r2 (run-id TL)
        report {:event/type :show-clock/cue-ended :cell TL :run r2 :position-ids {:restart nil :seek nil}}
        {rt1 :runtime reports1 :reports} (step (run-at (:runtime start) 0.0) 100.0)]
    (is (= [true 16.0] ((juxt :ended? :accumulated-beats) (run-of rt1 TL))) "held at its end")
    (is (= [report] reports1))
    (is (empty? (show-time/active-runs (state/get-raw-state) rt1)) "an ended run isn't rendered")
    (let [{rt2 :runtime reports2 :reports} (step rt1 200.0)
          {rt3 :runtime reports3 :reports} (step rt2 350.0)]
      (is (empty? reports2) "at most once every 250 ms")
      (is (= [report] reports3) "sent again while the intent is still there")
      (run! events/event-handler reports3)
      (is (nil? (get-in (state/get-raw-state) [:playback :active-cues TL])))
      (is (false? (get-in (state/get-raw-state) [:playback :playing?])))
      (let [{rt4 :runtime reports4 :reports} (step rt3 400.0)]
        (is (empty? reports4))
        (is (empty? (:runs rt4)))))))

(deftest report-for-an-old-run-changes-nothing-test
  (init! {} {tl (timeline {})})
  (handle! {:event/type :timeline/play :show-id tl})
  (let [r2 (run-id TL)]
    (handle! {:event/type :timeline/stop :show-id tl})
    (handle! {:event/type :timeline/play :show-id tl})
    (is (not= r2 (run-id TL)) "started again: a new run")
    (let [before (state/get-raw-state)]
      (events/event-handler {:event/type :show-clock/cue-ended :cell TL :run r2 :position-ids {:restart nil :seek nil}})
      (is (= (:playback before) (:playback (state/get-raw-state)))))))

(deftest due-reports-keeps-separate-memories-test
  (testing "a report goes at most every 250 ms by the memory it is given"
    (let [r {:event/type :vibe/arm :from :vibe-1}
          [sent reports] (show-time/due-reports {} [r] 0.0)]
      (is (= [{r 0.0} [r]] [sent reports]))
      (is (= [{r 0.0} []] (show-time/due-reports sent [r] 100.0)) "100 ms later: not again")
      (is (= [{r 300.0} [r]] (show-time/due-reports sent [r] 300.0)) "300 ms later: again")
      (is (= [{} []] (show-time/due-reports sent [] 100.0)) "no longer pending: forgotten, so it goes at once if it comes back")))
  (testing "the step keeps its own (:sent) and leaves the rotation's (:vibe-sent, show-clock/tick!) alone"
    (init! {} {tl (timeline {})})
    (handle! {:event/type :timeline/play :show-id tl :from 15.9})
    (let [ended {:event/type :show-clock/cue-ended :cell TL :run (run-id TL) :position-ids {:restart nil :seek nil}}
          vibe-sent {{:event/type :vibe/arm :from :vibe-1} 50.0}
          {rt1 :runtime r1 :reports} (step (assoc (run-at (:runtime start) 0.0) :vibe-sent vibe-sent) 100.0)
          {rt2 :runtime r2 :reports} (step rt1 200.0)]
      (is (= [ended] r1))
      (is (empty? r2) "its own report waits its 250 ms")
      (is (= {ended 100.0} (:sent rt2)))
      (is (= vibe-sent (:vibe-sent rt1) (:vibe-sent rt2)))))
  (is (= [{} {}] ((juxt :sent :vibe-sent) show-time/initial-runtime)) "a reset runtime has both, empty"))

(def ^:private short-timeline
  (timeline {:items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                      :timeline/start 0.0 :timeline/duration 0.25}]}))

(defn- ended
  [cell run restart seek]
  {:event/type :show-clock/cue-ended :cell cell :run run :position-ids {:restart restart :seek seek}})

(defn- transport
  []
  (let [{:keys [playing? active-cues active-cell]} (:playback (state/get-raw-state))]
    [playing? (update-vals active-cues :run) active-cell]))

(defn- restart-id [] (get-in (state/get-raw-state) [:playback :requests :restart :id]))

(defn- seek-of [cell] (get-in (state/get-raw-state) [:playback :active-cues cell :seek]))

(deftest stop-fences-old-ends-and-holds-survivors-test
  (init! {[1 0] circle} {tl short-timeline})
  (handle! {:event/type :grid/trigger-cell :col 1 :row 0})
  (handle! {:event/type :timeline/play :show-id tl :from 0.2})
  (let [[a b] [TL (tg/ck 1 0)]
        [r rb] [(run-id a) (run-id b)]
        b-intent (get-in (state/get-raw-state) [:playback :active-cues b])
        before (state/get-raw-state)
        {rt1 :runtime old :reports} (step (run-at (:runtime start) 0.0) 50.0)]
    (is (= [true {a r b rb} a] (transport)))
    (is (false? (get-in before [:project :dirty?])) "a clean project")
    (is (= [(ended a r nil nil)] old) "0.2 + 0.1 beats: past its end")
    (testing "example 1: an end seen before Stop leaves both cues held"
      (handle! {:event/type :transport/stop})
      (run! handle! old)
      (is (= [false {a r b rb} a] (transport))))
    (let [k1 (restart-id)
          {rt2 :runtime restarted :reports} (step rt1 50.0)
          {rt3 :runtime again :reports} (step rt2 175.0)]
      (is (= [0.0 0.0] [(beats rt2 a) (beats rt2 b)]) "the restart, at the same 50 ms")
      (is (empty? restarted))
      (is (= [(ended a r k1 nil)] again) "the restarted run's own end, 0.25 beats on")
      (testing "example 2: that end takes A out and leaves B held; only Play plays B"
        (run! handle! again)
        (is (= [false {b rb} b] (transport)))
        (is (= b-intent (get-in (state/get-raw-state) [:playback :active-cues b])) "B's whole intent")
        (run! handle! again)
        (is (= [false {b rb} b] (transport)) "a duplicate changes nothing")
        (handle! {:event/type :transport/play})
        (is (= [true {b rb} b] (transport)))
        (is (= [b] (map :cell (show-time/active-runs (state/get-raw-state) (run-at rt3 200.0)))) "B plays on"))
      (is (= [(:history before) false] [(:history (state/get-raw-state)) (get-in (state/get-raw-state) [:project :dirty?])])
          "no undo step, still clean"))))

(deftest seek-fences-an-end-on-the-same-run-test
  (init! {} {tl (timeline {})})
  (handle! {:event/type :timeline/play :show-id tl :from 0.0})
  (handle! {:event/type :transport/retrigger})
  (let [a TL
        r (run-id a)
        k1 (restart-id)
        rt0 (run-at (:runtime start) 0.0)]
    (testing "example 4, by :timeline/seek: the end before a seek is no end of where it went"
      (handle! {:event/type :timeline/seek :show-id tl :beat 15.9})
      (let [s1 (:id (seek-of a))
            {rt1 :runtime queued :reports} (step (run-at rt0 0.0) 100.0)]
        (is (= [(ended a r k1 s1)] queued))
        (handle! {:event/type :timeline/seek :show-id tl :beat 2.0})
        (run! handle! queued)
        (is (= [true {a r} a] (transport)))
        (is (= 2.0 (:beat (seek-of a))) "still asked for")
        (is (not= s1 (:id (seek-of a))))
        (let [rt2 (run-at rt1 100.0)]
          (is (= r (run-id a)) "the same run")
          (is (close? 2.0 (beats rt2 a)) "at beat 2 on a step that adds no time")
          (testing "by Play :from on the playing timeline, then a seek to the same beat: each its own"
            (handle! {:event/type :timeline/play :show-id tl :from 15.9})
            (let [s3 (:id (seek-of a))
                  {rt3 :runtime queued :reports} (step (run-at rt2 100.0) 200.0)]
              (is (= [(ended a r k1 s3)] queued))
              (handle! {:event/type :timeline/seek :show-id tl :beat 15.9})
              (run! handle! queued)
              (is (= [true {a r} a] (transport)))
              (let [s4 (:id (seek-of a))
                    rt4 (run-at rt3 200.0)
                    {final :reports} (step rt4 300.0)]
                (is (not= s3 s4) "the same beat, another seek")
                (is (close? 15.9 (beats rt4 a)) "the run that ended runs again from 15.9")
                (is (= [(ended a r k1 s4)] final))
                (run! handle! final)
                (is (= [false {} nil] (transport)) "the end of where it is now")))))))))

(deftest a-modulators-retrigger-restarts-its-own-cue-test
  (let [a (tg/ck 0 0) b (tg/ck 1 0)
        retrigger (fn [domain entity-key]
                    {:event/type :modulator/retrigger :domain domain :entity-key entity-key
                     :effect-instance-id (random-uuid) :param-key :amount})
        play! (fn []
                (init! {[0 0] circle [1 0] circle} {tl (timeline {})})
                (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
                (handle! {:event/type :grid/trigger-cell :col 1 :row 0})
                (handle! {:event/type :timeline/play :show-id tl :from 4.0})
                (run-at (:runtime start) 0.0 500.0 1000.0 1250.0))]
    (testing "a grid cue: from its first beat, gliding onto the beat as a press's start does"
      (let [rt (play!)
            run (run-id a)]
        (handle! (retrigger :cue-chains (tg/cid 0 0)))
        (is (= run (run-id a)) "the same run, so what holds it still lets it go")
        (is (nil? (restart-id)) "nothing asked of the other cues")
        (let [rt1 (run-at rt 1250.0)]
          (is (= [0.0 0.0 0.0] ((juxt :accumulated-beats :accumulated-ms :phase-offset) (run-of rt1 a))))
          (is (close? 0.5 (:phase-offset-target (run-of rt1 a))) "the global clock is half a beat in")
          (is (close? 2.5 (beats rt1 b)) "the other cue plays on")
          (is (close? 6.5 (beats rt1 TL)))
          (is (close? 2.5 (:accumulated-beats (:global rt1))) "and so does the beat")
          (is (close? 1.0 (beats (run-at rt1 1750.0) a)) "it applies once")
          (is (= {:restart nil :seek (:id (seek-of a))} (cue-timing/position-ids (:playback (state/get-raw-state)) a))
              "an end reported before it names another position"))))
    (testing "a show, from a clip's or a track's effect: from its top"
      (doseq [domain [:timeline-items :timeline-tracks]]
        (let [rt (play!)]
          (handle! (retrigger domain TL))
          (let [rt1 (run-at rt 1250.0)]
            (is (= [0.0 0.0 0.0] ((juxt :accumulated-beats :accumulated-ms :phase-offset-target) (run-of rt1 TL))))
            (is (close? 2.5 (beats rt1 a)))))))
    (testing "a cue that isn't playing: nothing starts"
      (play!)
      (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
      (let [before (state/get-raw-state)]
        (is (= (:playback before) (:playback (handle! (retrigger :cue-chains (tg/cid 0 0))))))))
    (testing "an effect cell's or a projector's effects have no cue: everything restarts"
      (play!)
      (doseq [[domain k] [[:effect-chains (tg/fid 0 0)] [:projector-effects :p1]]]
        (is (= {:dispatch {:event/type :transport/retrigger}}
               (modulator/handle (assoc (retrigger domain k) :state (assoc (state/get-raw-state) :projectors {:p1 {}}))))
            (str domain))))))

(deftest retrigger-fences-an-end-on-the-same-run-test
  (init! {} {tl short-timeline})
  (handle! {:event/type :timeline/play :show-id tl :from 0.0})
  (handle! {:event/type :transport/retrigger})
  (handle! {:event/type :timeline/seek :show-id tl :beat 0.2})
  (let [a TL
        r (run-id a)
        [k1 s1] [(restart-id) (:id (seek-of a))]
        rt0 (run-at (:runtime start) 0.0)
        {rt1 :runtime [e1 :as queued] :reports} (step rt0 50.0)]
    (is (close? 0.2 (beats rt0 a)) "the seek applied")
    (is (= [(ended a r k1 s1)] queued))
    (handle! {:event/type :transport/retrigger})
    (let [k2 (restart-id)
          {[e2 :as reports] :reports} (step rt1 175.0)]
      (is (true? (get-in (state/get-raw-state) [:playback :playing?])) "still playing")
      (is (= [(ended a r k2 s1)] reports) "ended again 125 ms after the first: a report of its own, sent at once")
      (is (not= e1 e2))
      (is (= [r s1] [(:run e2) (get-in e2 [:position-ids :seek])]) "the same run and seek")
      (is (not= k1 k2) "a new restart")
      (testing "example 5"
        (handle! e1)
        (is (= [true {a r} a] (transport)) "the end from before Retrigger")
        (handle! e2)
        (is (= [false {} nil] (transport)) "the restarted run's own end"))))
  (testing "a new document asks for no restart, though the clock applied one before: an end names app state's"
    (init! {} {tl short-timeline})
    (handle! {:event/type :timeline/play :show-id tl :from 0.2})
    (is (nil? (restart-id)))
    (let [rt (run-at (assoc-in (:runtime start) [:applied :restart] (random-uuid)) 0.0)
          {:keys [reports]} (step rt 50.0)]
      (is (= [(ended TL (run-id TL) nil nil)] reports))
      (run! handle! reports)
      (is (= [false {} nil] (transport))))))

(defn- init-vibes!
  []
  (state/init-state! (-> (vibe-starter/state)
                         (assoc-in [:timing :bpm] 120.0)
                         (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)))
  (show-time/reset-runtime!))

(defn- hit-voice []
  (get-in (state/get-raw-state) [:vibe-runtime :voices :hit]))

(defn- ticks
  [n]
  (let [rt (apply run-at (:runtime start) (map #(* % tick-ms) (range n)))]
    (step rt (* n tick-ms))))

(deftest decayed-run-reports-cue-ended-test
  (init-vibes!)
  (handle! {:event/type :vibe/press :role :hit :input-time 1000})
  (handle! {:event/type :vibe/release :role :hit :input-time 1090})
  (let [{:keys [cell run]} (hit-voice)
        report {:event/type :show-clock/cue-ended :cell cell :run run :position-ids {:restart nil :seek nil}}]
    (is (= {:run run :decay-beats 1.0 :hold? false} (get-in (state/get-raw-state) [:playback :active-cues cell]))
        "a tap: the intent lets the run go after its beat")
    (let [{rt29 :runtime reports29 :reports} (ticks 29)]
      (is (not (:ended? (get-in rt29 [:runs run]))))
      (is (empty? reports29))
      (is (= [cell] (map :cell (show-time/active-runs (state/get-raw-state) rt29))) "still rendered"))
    (let [{rt30 :runtime reports30 :reports} (ticks 30)]
      (is (true? (:ended? (get-in rt30 [:runs run]))) "30 ticks of 1/60 s at 120 BPM: 1.0 beat")
      (is (= [report] reports30))
      (is (empty? (show-time/active-runs (state/get-raw-state) rt30)) "an ended run isn't rendered")
      (run! events/event-handler reports30)
      (is (nil? (get-in (state/get-raw-state) [:playback :active-cues cell])))
      (is (false? (get-in (state/get-raw-state) [:playback :playing?]))))))

(deftest release-before-decay-lets-the-run-finish-test
  (init-vibes!)
  (handle! {:event/type :vibe/press :role :hit :input-time 1000})
  (let [{:keys [cell run]} (hit-voice)
        rt (run-at (:runtime start) 0.0 250.0 400.0)]
    (is (= true (get-in (state/get-raw-state) [:playback :active-cues cell :hold?])))
    (is (close? 0.8 (get-in rt [:runs run :accumulated-beats])))
    (testing "held past its beat, it plays on"
      (is (not (:ended? (get-in (run-at rt 600.0 1000.0) [:runs run])))))
    (handle! {:event/type :vibe/release :role :hit :input-time 1090})
    (is (= false (get-in (state/get-raw-state) [:playback :active-cues cell :hold?])) "a tap at 0.8 beats")
    (let [rt' (run-at rt 450.0)]
      (is (not (:ended? (get-in rt' [:runs run]))) "0.9 beats: the release didn't cut it")
      (let [{rt'' :runtime reports :reports} (step rt' 500.0)]
        (is (true? (:ended? (get-in rt'' [:runs run]))) "it ends at its beat")
        (is (= [{:event/type :show-clock/cue-ended :cell cell :run run :position-ids {:restart nil :seek nil}}] reports))))))

(def ^:private C (tg/ck 2 0))
(def ^:private B (tg/ck 1 0))

(def ^:private cs #uuid "00000000-0000-0000-0000-0000000000c0")

(def ^:private CS
  (shows/play-key cs))

(def ^:private follower
  (timeline {:timeline/chase :mtc :timeline/tc-start 3600.0 :timeline/tempo-bpm 120.0 :timeline/length 64.0}))

(def ^:private ms 1000000)

(def ^:private qf-decoder
  (mtc-test/feed mtc/initial-decoder [0x0c 0x10 0x25 0x30 0x40 0x50 0x61 0x72] 25 0))

(defn- mtc-at
  ([t] (mtc-at qf-decoder t))
  ([decoder t] (timecode-hub/position decoder (long (* t ms)) {:freewheel-ms 500.0})))

(defn- running [seconds] {:state :running :seconds seconds :fps 25})

(def ^:private stopped {:state :stopped :seconds nil :fps nil})

(defn- chase-id [rt cell] (get-in rt [:chase cell :chase-id]))

(defn- chase-at [rt cell] (get-in rt [:chase cell :accumulated-beats]))

(defn- intent [cell] (get-in (state/get-raw-state) [:playback :active-cues cell]))

(defn- version [cell] (get-in (state/get-raw-state) [:playback :chase-sources :cells cell]))

(defn- marker [k] {:chasing? true :timeline? true :chase-id k})

(defn- on-report
  [cell version owner k start]
  {:event/type :show-clock/chase :cell cell :active? true :document-id doc-id
   :source-version version :expected-owner owner :chase-id k :start start})

(defn- off-report [cell version owner]
  {:event/type :show-clock/chase :cell cell :active? false :document-id doc-id
   :source-version version :expected-owner owner})

(defn- deliver!
  [rt reports]
  (with-redefs [show-time/!runtime (atom rt)]
    (run! events/event-handler reports))
  (state/get-raw-state))

(defn- follow!
  [k on?]
  (handle! {:event/type :timeline/apply-op :show-id (shows/key-show-id k)
            :op {:op :set-chase :source (when on? :mtc)}}))

(defn- drawn
  [rt]
  (frequencies (map :cell (show-time/active-runs (state/get-raw-state) rt))))

(deftest chase-activates-and-reports-test
  (init! {C follower})
  (testing "example 1's samples, decoded"
    (is (= [:running :freewheel :stopped] (map (comp :state mtc-at) [70 370 670])))
    (is (every? true? (map #(close? %1 (:seconds (mtc-at %2))) [3605.55 3605.85 3605.55] [70 370 670]))))
  (let [{rt1 :runtime reports1 :reports} (step (:runtime start) 70.0 (mtc-at 70))
        k1 (chase-id rt1 C)]
    (is (close? 11.10 (chase-at rt1 C)))
    (is (true? (get-in rt1 [:chase C :chasing?])))
    (is (= [doc-id C 0 nil (:tick rt1)] k1)
        "the episode: the show, the cell, its cue's version, the clock's origin (none in a pure step) and its first tick")
    (is (= [(on-report C 0 :none k1 {:restart nil :allowed? true})] reports1))
    (is (= [C] (map :cell (show-time/active-runs (assoc-in (state/get-raw-state) [:playback :playing?] true) rt1)))
        "rendered before app state hears of it")
    (testing "the first On, held across a stopped tick before any marker: the transport stays idle"
      (let [{rt :runtime reports :reports} (step rt1 670.0 (mtc-at 670))
            before (state/get-raw-state)]
        (is (= [{} []] [(:chase rt) reports]) "nothing to retire")
        (is (identical? before (deliver! rt reports1)))))
    (deliver! rt1 reports1)
    (is (= (marker k1) (intent C)))
    (is (= [true {C nil} C] (transport)) "the first On from idle plays")
    (let [installed (state/get-raw-state)]
      (is (identical? installed (deliver! rt1 reports1)) "a duplicate changes nothing"))
    (let [{rt2 :runtime reports2 :reports} (step rt1 370.0 (mtc-at 370))
          {rt3 :runtime reports3 :reports} (step rt2 400.0 (mtc-at 370))]
      (testing "freewheel, then the same position again: the same episode and no other activation"
        (is (close? 11.70 (chase-at rt2 C)))
        (is (close? 11.70 (chase-at rt3 C)))
        (is (= k1 (chase-id rt2 C) (chase-id rt3 C)))
        (is (= [] reports2 reports3)))
      (testing "timecode stops: one Off at once, which takes the cue out and, the last, stops the transport"
        (let [{rt4 :runtime reports4 :reports} (step rt3 670.0 (mtc-at 670))]
          (is (= {} (:chase rt4)))
          (is (= [(off-report C 0 [:chase k1])] reports4))
          (deliver! rt4 reports4)
          (is (= [false {} nil] (transport)))
          (is (identical? (state/get-raw-state) (deliver! rt4 reports4)) "the duplicate changes nothing")
          (testing "; timecode again is another episode"
            (let [{rt5 :runtime reports5 :reports} (step rt4 1000.0 (running 3610.0))
                  k2 (chase-id rt5 C)]
              (is (close? 20.0 (chase-at rt5 C)))
              (is (not= k1 k2))
              (is (= [(on-report C 0 :none k2 {:restart nil :allowed? true})] reports5)))))))))

(deftest sixty-hz-ticks-match-thirty-hz-ticks-test
  (init! {[0 0] circle})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (let [at-hz (fn [hz] (apply run-at (:runtime start) (map #(* % (/ 1000.0 hz)) (range (inc hz)))))
        rt60 (at-hz 60)
        rt30 (at-hz 30)]
    (is (< (Math/abs (- 2.0 (beats rt60 (tg/ck 0 0)))) 1e-9) "1 s at 120 BPM")
    (is (< (Math/abs (- (beats rt60 (tg/ck 0 0)) (beats rt30 (tg/ck 0 0)))) 1e-9))
    (is (< (Math/abs (- (get-in rt60 [:global :accumulated-beats]) (get-in rt30 [:global :accumulated-beats]))) 1e-9))
    (is (= 61 (- (:tick rt60) (:tick (:runtime start)))) "one tick per step")))

(deftest a-bad-bpm-plays-at-the-default-test
  (doseq [bad [##NaN ##Inf "140" 0.0 nil]]
    (init! {[0 0] circle})
    (state/swap-state! assoc-in [:timing :bpm] bad)
    (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
    (let [rt (apply run-at (:runtime start) (map #(* % tick-ms) (range 61)))]
      (is (close? 2.0 (beats rt (tg/ck 0 0))) (str (pr-str bad) ": 1 s at domains/default-bpm, 120"))
      (is (close? 2.0 (get-in rt [:global :accumulated-beats])) (pr-str bad)))))

(deftest timeline-cue-stops-at-end-test
  (init! {} {tl (timeline {:items [{:id :a :type :preset :preset-id :circle :track-id :t :enabled? true
                                    :effects [] :timeline/start 0.0 :timeline/duration 4.0}]})})
  (handle! {:event/type :timeline/play :show-id tl :from 3.5})
  (let [{:keys [runtime reports]} (step (run-at (:runtime start) 1000.0) 1500.0)]
    (is (true? (:ended? (run-of runtime TL))) "past the last clip end (4 beats)")
    (is (= [:show-clock/cue-ended] (map :event/type reports)))
    (run! events/event-handler reports)
    (is (false? (get-in (state/get-raw-state) [:playback :playing?]))))
  (testing "with the loop on it keeps going"
    (state/swap-state! assoc-in [:chains :shows tl :loop] {:enabled? true :start 0.0 :duration 4.0})
    (handle! {:event/type :timeline/play :show-id tl :from 3.5})
    (is (close? 0.5 (beats (run-at (:runtime start) 1000.0 1500.0) TL)))))

(deftest locked-tempo-ignores-global-bpm-test
  (init! {} {tl (timeline {:timeline/tempo-bpm 60.0 :timeline/length 100.0})})
  (state/swap-state! assoc-in [:timing :bpm] 180.0)
  (handle! {:event/type :timeline/play :show-id tl :from 0.0})
  (is (close? 1.0 (beats (run-at (:runtime start) 1000.0 2000.0) TL))
      "1 s at the locked 60 BPM = 1 beat, not 3"))

(deftest a-malformed-cue-stops-only-itself-test
  (let [odd #uuid "00000000-0000-0000-0000-0000000000a9"
        ODD (shows/play-key odd)
        play-both! (fn [odd-show]
                     (init! {} {tl (timeline {}) odd odd-show})
                     (handle! {:event/type :timeline/play :show-id tl})
                     (handle! {:event/type :timeline/play :show-id odd}))
        text-length! #(state/swap-state! assoc-in [:chains :shows odd :timeline/length] "16")]
    (testing "review 03 #4: a string tempo plays at the global BPM, a loop with no start as no loop: both move, nothing is reported"
      (doseq [odd-show [(timeline {:timeline/tempo-bpm "fast"})
                        (timeline {:loop {:enabled? true :start nil :duration 4.0}})]]
        (play-both! odd-show)
        (let [{rt :runtime reports :reports} (step (run-at (:runtime start) 0.0) 1000.0)]
          (is (close? 2.0 (beats rt TL)))
          (is (close? 2.0 (beats rt ODD)) "1 s at the global 120 BPM")
          (is (empty? reports))
          (is (nil? (:failed rt))))))
    (testing "a value no coercion knows (its length as text): that run stays where it is and is reported by its key, the good one moves on"
      (play-both! (timeline {}))
      (text-length!)
      (let [{rt1 :runtime r1 :reports} (step (run-at (:runtime start) 0.0) 500.0)
            {rt2 :runtime r2 :reports} (step rt1 600.0)
            {rt3 :runtime r3 :reports} (step rt2 800.0)
            [failed] r1]
        (is (close? 1.0 (beats rt1 TL)) "the good show moved on")
        (is (close? 0.0 (beats rt1 ODD)) "the odd one stays at its start")
        (is (= [:show-clock/run-failed ODD] ((juxt :event/type :cell) failed)))
        (is (re-find #"ClassCastException" (str (:message failed))))
        (is (= [{ODD (:message failed)} 1] [(:failed rt1) (count r1)]))
        (is (empty? r2) "at most every 250 ms while it fails")
        (is (= [failed] r3) "and then again")
        (is (= #{TL ODD} (set (map :cell (show-time/active-runs (state/get-raw-state) rt3)))) "both are still drawn")
        (testing "mended, it moves on from where it stayed, and the report says it runs again, once"
          (state/swap-state! assoc-in [:chains :shows odd :timeline/length] 16.0)
          (let [{rt4 :runtime r4 :reports} (step rt3 900.0)
                {r5 :reports} (step rt4 1200.0)]
            (is (close? 0.2 (beats rt4 ODD)) "the 100 ms since its last tick, not the 900 ms since it started")
            (is (= [{:event/type :show-clock/run-failed :cell ODD :message nil}] r4))
            (is (empty? r5))
            (is (nil? (:failed rt4)))))))
    (testing "a failing run that stops says so too"
      (play-both! (timeline {}))
      (text-length!)
      (let [rt1 (run-at (:runtime start) 0.0)]
        (handle! {:event/type :timeline/stop :show-id odd})
        (let [{rt2 :runtime r2 :reports} (step rt1 100.0)]
          (is (= [{:event/type :show-clock/run-failed :cell ODD :message nil}] r2))
          (is (= [nil [TL]] [(:failed rt2) (keys (show-time/positions rt2))])))))))

(deftest chasing-timeline-follows-mtc-test
  (init! {[0 0] (timeline {:timeline/chase :mtc :timeline/tc-start 3600.0 :timeline/tempo-bpm 120.0
                           :timeline/length 64.0})})
  (let [chase-beats (fn [rt] (get-in rt [:chase (tg/ck 0 0) :accumulated-beats]))
        rt1 (:runtime (step (:runtime start) 1000.0 {:state :running :seconds 3599.0 :fps 25}))
        rt2 (:runtime (step rt1 1033.0 {:state :running :seconds 3605.48 :fps 25}))]
    (is (nil? (chase-beats rt1)) "before beat 0")
    (is (close? 10.96 (chase-beats rt2)))
    (testing "the cue's own clock doesn't move it between timecode updates"
      (is (close? 10.96 (chase-beats (:runtime (step rt2 1500.0 {:state :running :seconds 3605.48 :fps 25}))))))
    (is (nil? (chase-beats (:runtime (step rt2 1600.0 {:state :stopped :seconds 3605.48 :fps 25})))))
    (testing "its window is [0, 64) beats: 3,600 s is in, 3,632 s (beat 64) is out"
      (is (= [false true true false]
             (map #(some? (chase-beats (:runtime (step (:runtime start) 0.0 (running %)))))
                  [3599.99 3600.0 3631.99 3632.0]))))
    (testing "a locate alone doesn't start it"
      (let [located (mtc/step-full-frame mtc/initial-decoder [0x7F 0x7F 0x01 0x01 (bit-or 0x20 1) 0 20 0 0xF7] 0)
            pos (timecode-hub/position located (* 1000 ms) {:freewheel-ms 500.0})]
        (is (= [:stopped 3620.0] ((juxt :state :seconds) pos)) "known (beat 40), not running")
        (is (= {} (:chase (:runtime (step (:runtime start) 0.0 pos)))))))
    (testing "a locate back while timecode runs: the same episode, where timecode went"
      (let [back (-> qf-decoder
                     (mtc/step-full-frame [0x7F 0x7F 0x01 0x01 (bit-or 0x20 1) 0 2 0 0xF7] (* 80 ms))
                     (mtc-test/feed (mtc-test/qf-bytes {:h 1 :m 0 :s 2 :f 0} 25) 25 (* 90 ms)))
            ra (:runtime (step (:runtime start) 70.0 (mtc-at 70)))
            rb (:runtime (step ra 160.0 (mtc-at back 160)))]
        (is (close? 11.10 (chase-beats ra)))
        (is (= :running (:state (mtc-at back 160))))
        (is (close? 4.14 (chase-beats rb)) "3,602.07 s")
        (is (= (chase-id ra (tg/ck 0 0)) (chase-id rb (tg/ck 0 0))))))
    (testing "through that jump, at every tick: one episode, lit; one a press stopped stays stopped"
      (let [k (tg/ck 0 0)
            locate [0x7F 0x7F 0x01 0x01 (bit-or 0x20 1) 0 2 0 0xF7]
            pieces (mtc-test/qf-bytes {:h 1 :m 0 :s 2 :f 0} 25)
            jumping (fn [ms-now]
                      (let [heard (count (filter #(<= (+ 90 (* 10 %)) ms-now) (range 8)))]
                        (cond-> qf-decoder
                          (<= 80 ms-now) (mtc/step-full-frame locate (* 80 ms))
                          (pos? heard) (mtc-test/feed (take heard pieces) 25 (* 90 ms)))))
            ticks (range 70 200 4)
            through (fn [rt] (rest (reductions (fn [rt t] (:runtime (step rt (double t) (mtc-at (jumping t) t)))) rt ticks)))
            lit (through (:runtime start))
            episode (chase-id (first lit) k)
            jumped (map chase-beats (drop-while #(> (chase-beats %) 10.0) lit))]
        (is (some? episode))
        (is (= #{episode} (set (map #(chase-id % k) lit))))
        (is (every? some? (map chase-beats lit)))
        (is (<= 28 (count jumped)))
        (is (apply <= jumped) "it never steps back after the jump")
        (is (every? #(<= 4.0 % 4.3) jumped))
        (state/swap-state! assoc-in [:playback :chase-stopped k] episode)
        (is (= #{{}} (set (map drawn (through (first lit))))))))))

(deftest non-chasing-cues-ignore-mtc-test
  (init! {} {tl (timeline {:timeline/length 100.0})})
  (handle! {:event/type :timeline/play :show-id tl :from 2.0})
  (let [mtc {:state :running :seconds 50.0 :fps 25}
        rt (:runtime (step (:runtime (step (:runtime start) 1000.0 mtc)) 1500.0 mtc))]
    (is (close? 3.0 (beats rt TL)) "advanced by its own clock (+1 beat), not set to 100")
    (is (empty? (:chase rt)))))

(deftest chase-takes-over-a-playing-cue-test
  (testing "a cue playing when Follow is switched on stops when no timecode runs"
    (init! {} {tl (timeline {:timeline/length 64.0 :timeline/tempo-bpm 120.0})})
    (handle! {:event/type :timeline/play :show-id tl :from 2.0})
    (let [r1 (run-id TL)
          rt (run-at (:runtime start) 0.0)]
      (follow! TL true)
      (let [v (version TL)
            {rt' :runtime reports :reports} (step rt 16.0 stopped)]
        (is (pos-int? v) "the edit gave the follower a version")
        (is (= r1 (:run (intent TL))) "and left the run for the clock to settle")
        (is (empty? (:runs rt')) "the timecode drives it now")
        (is (empty? (show-time/active-runs (state/get-raw-state) rt')))
        (is (= [(off-report TL v [:run r1])] reports))
        (deliver! rt' reports)
        (is (nil? (intent TL)))
        (is (false? (get-in (state/get-raw-state) [:playback :playing?])) "its last cue"))))
  (testing "while timecode runs inside it, timecode takes it over"
    (init! {} {tl (timeline {:timeline/length 64.0 :timeline/tempo-bpm 120.0})})
    (handle! {:event/type :timeline/play :show-id tl :from 2.0})
    (let [r1 (run-id TL)
          rt (run-at (:runtime start) 0.0)]
      (follow! TL true)
      (let [v (version TL)
            {rt' :runtime reports :reports} (step rt 16.0 (running 10.0))
            k (chase-id rt' TL)]
        (is (close? 20.0 (chase-at rt' TL)))
        (is (empty? (:runs rt')))
        (is (= {TL 1} (drawn rt')) "drawn once, at the timecode, before app state hears of it")
        (is (= [(on-report TL v [:run r1] k {:restart nil :allowed? true})] reports))
        (deliver! rt' reports)
        (is (= (marker k) (intent TL)))
        (is (= [true {TL nil} TL] (transport)))
        (is (= [] (:reports (step rt' 32.0 (running 10.016)))) "app state agrees")))))

(deftest active-runs-keep-the-intents-order-test
  (init! {[0 0] circle [1 0] circle [2 0] circle})
  (doseq [col [1 0 2]] (handle! {:event/type :grid/trigger-cell :col col :row 0}))
  (state/swap-state! tg/assoc-cue-in [2 0] [:items] [])
  (let [state (state/get-raw-state)
        rt (run-at (:runtime start) 0.0)]
    (is (= [(tg/ck 1 0) (tg/ck 0 0) (tg/ck 2 0)] (keys (get-in state [:playback :active-cues])))
        "every cell has an intent, [2 0]'s with no items")
    (is (= (keep #(when (seq (get-in state (tg/cue-path state % :items))) %)
                 (keys (get-in state [:playback :active-cues])))
           (map :cell (show-time/active-runs state rt)))
        "app state's order, without the chain that has no items")
    (is (= #{:cell :run :cue-chain :cue-timing} (set (keys (first (show-time/active-runs state rt))))))
    (testing "an intent the clock hasn't started yet isn't rendered"
      (state/swap-state! tg/with-cue [3 0] circle)
      (handle! {:event/type :grid/trigger-cell :col 3 :row 0})
      (is (some? (run-id (tg/ck 3 0))))
      (is (not-any? #{(tg/ck 3 0)} (map :cell (show-time/active-runs (state/get-raw-state) rt)))))))

(deftest step-stamps-pulses-test
  (init-vibes!)
  (let [rt0 (run-at (:runtime start) 0.0 500.0)]
    (is (= [{} {}] [(:pulses rt0) (show-time/pulse-view rt0)]) "no press yet")
    (is (close? 1.0 (get-in rt0 [:pulse-clock :accumulated-beats])) "the pulse clock runs at the global BPM")
    (handle! {:event/type :vibe/press :role :hit :input-time 1000})
    (let [rt1 (run-at rt0 1000.0)
          {:keys [run]} (hit-voice)]
      (is (= {:id 1 :count 1 :press-beat 2.0 :press-ms 1000.0 :held? true :release-beat nil :recent [2.0]}
             (get-in rt1 [:pulses :hit]))
          "stamped at the tick after the press")
      (is (= [0.0 0.0] [(get-in rt1 [:runs run :accumulated-beats]) (get-in (show-time/pulse-view rt1) [:hit :beats])])
          "the press and the cue it starts reach the render at the same tick")
      (is (= 1 (get-in (show-time/pulse-view rt1) [:any :count])) "and :any")
      (handle! {:event/type :vibe/release :role :hit :input-time 1250})
      (let [rt2 (run-at rt1 1250.0)
            {:keys [beats ms held? since-release]} (:hit (show-time/pulse-view rt2))]
        (is (= [2.5 false] ((juxt :release-beat :held?) (get-in rt2 [:pulses :hit]))))
        (is (close? 0.5 beats))
        (is (close? 250.0 ms))
        (is (= [false 0.0] [held? since-release])))
      (testing "a clock that starts again doesn't replay the presses app state has"
        (show-time/reset-runtime! (state/get-raw-state))
        (let [rt (run-at @show-time/!runtime 2000.0 2500.0)]
          (is (= {} (show-time/pulse-view rt)))
          (handle! {:event/type :vibe/press :role :hit :input-time 3000})
          (is (= 1 (get-in (show-time/pulse-view (run-at rt 3000.0)) [:hit :count])) "the next press is new"))))))

(deftest restart-request-keeps-pulses-test
  (testing "Stop and Retrigger restart every clock but the pulse clock, and leave every stamp as it was"
    (init-vibes!)
    (let [rt0 (run-at (:runtime start) 0.0 500.0)
          _ (handle! {:event/type :vibe/press :role :flash :input-time 1000})
          rt1 (run-at rt0 1000.0)
          stamps (:pulses rt1)]
      (is (= 1 (get-in stamps [:flash :count])))
      (handle! {:event/type :transport/stop})
      (let [rt2 (run-at rt1 1250.0)]
        (is (close? 0.5 (get-in rt2 [:global :accumulated-beats])) "the global clock started again")
        (is (close? 2.5 (get-in rt2 [:pulse-clock :accumulated-beats])) "the pulse clock didn't")
        (is (= stamps (:pulses rt2)))
        (is (close? 0.5 (get-in (show-time/pulse-view rt2) [:flash :beats]))))
      (handle! {:event/type :transport/retrigger})
      (is (= stamps (:pulses (run-at rt1 1250.0 1500.0)))))))

(defn- b-and-c-playing!
  ([] (b-and-c-playing! C))
  ([c]
   (if (shows/play-key? c)
     (init! {B circle} {(shows/key-show-id c) follower})
     (init! {c follower B circle}))
   (handle! {:event/type :grid/trigger-cell :col 1 :row 0})
   (let [{rt :runtime reports :reports} (step (:runtime start) 70.0 (mtc-at 70))]
     (deliver! rt reports)
     rt)))

(deftest follow-off-and-replace-prune-chase-test
  (let [rt1 (b-and-c-playing! CS)
        k1 (chase-id rt1 CS)
        b (run-id B)
        playing (state/get-raw-state)]
    (is (= [true {B b CS nil} CS] (transport)) "C:k1, B:b")
    (testing "example 2: Follow off while timecode runs, then Play from beat 3 before the next tick"
      (follow! CS false)
      (is (= [true {B b} B] (transport)) "only B is left, and plays on")
      (is (nil? (version CS)))
      (handle! {:event/type :timeline/play :show-id cs :from 3.0})
      (let [r2 (run-id CS)
            {rt :runtime reports :reports} (step rt1 100.0 (mtc-at 100))]
        (is (= {:run r2 :timeline? true :start-beat 3.0} (intent CS)) "C has just r2")
        (is (= [{} #{b r2}] [(:chase rt) (set (keys (:runs rt)))]))
        (is (close? 3.0 (get (show-time/positions rt) CS)) "at its start")
        (is (= [B CS] (map :cell (show-time/active-runs (state/get-raw-state) rt))))
        (is (= {B 1 CS 1} (drawn rt)))
        (is (= [] reports))
        (let [before (state/get-raw-state)]
          (is (identical? before (deliver! rt [(off-report CS nil [:chase k1])]))
              "an old Off for k1 leaves both"))))
    (testing "example 4: C's follower X replaced by Y, beat 0 at 3,604 s, while timecode runs at 3,605.55 s"
      (state/swap-state! (constantly playing))
      (let [{rt-x :runtime x-reports :reports} (step rt1 100.0 stopped)]
        (is (= [(off-report CS 0 [:chase k1])] x-reports) "X's Off, held")
        (handle! {:event/type :timeline/apply-op :show-id cs :op {:op :set-tc-start :seconds 3604.0}})
        (let [v (version CS)
              {rt :runtime reports :reports} (step rt1 100.0 (running 3605.55))
              k2 (chase-id rt CS)]
          (is (pos-int? v) "Y is another version")
          (is (= (marker k1) (intent CS)) "the marker stays for the clock to rebind")
          (is (close? 3.10 (chase-at rt CS)) "one Y, at beat 3.10")
          (is (= [doc-id CS v] (subvec k2 0 3)) "a fresh episode")
          (is (not= k1 k2))
          (is (= {B 1 CS 1} (drawn rt)) "C drawn once, in its marker's place")
          (is (= [(on-report CS v [:chase k1] k2 {:restart nil :allowed? true})] reports))
          (let [before (state/get-raw-state)]
            (is (identical? before (deliver! rt-x x-reports)) "X's Off fails the version guard"))
          (deliver! rt reports)
          (is (= (marker k2) (intent CS)))
          (is (= [true {B b CS nil} CS] (transport)) "rebound: the focus and the transport as they were"))))
    (testing "Follow off, then Undo and Redo: one edit; timecode takes C again only while it runs; reports aren't edits"
      (state/swap-state! (constantly playing))
      (let [undos (count (get-in (state/get-raw-state) [:history :undo-stack]))]
        (follow! CS false)
        (is (= (inc undos) (count (get-in (state/get-raw-state) [:history :undo-stack]))))
        (is (= "Set Sync" (history/undo-label (:history (state/get-raw-state)))))
        (handle! {:event/type :edit/undo})
        (let [v (version CS)
              undone (state/get-raw-state)]
          (is (pos-int? v) "the follower back, as another version")
          (is (= [true {B b} B] (transport)))
          (is (= [] (:reports (step rt1 100.0 stopped))) "timecode stopped: nothing to take")
          (let [{rt :runtime reports :reports} (step rt1 100.0 (mtc-at 100))
                k (chase-id rt CS)]
            (is (not= k1 k))
            (is (= [(on-report CS v :none k {:restart nil :allowed? true})] reports))
            (deliver! rt reports)
            (is (= (marker k) (intent CS)))
            (is (= ((juxt :history :project) undone) ((juxt :history :project) (state/get-raw-state)))
                "the report changed neither the history nor the unsaved flag")
            (handle! {:event/type :edit/redo})
            (is (= [true {B b} B] (transport)) "Redo is Follow off again")
            (is (nil? (version CS)))))))))

(deftest clear-paste-and-move-prune-chase-test
  (let [rt1 (b-and-c-playing!)
        k1 (chase-id rt1 C)
        b (run-id B)
        playing (state/get-raw-state)
        positioned (fn [rt] (set (keys (show-time/positions rt))))]
    (is (= [true {B b C nil} C] (transport)) "C:k1, B:b")
    (testing "a snapshot that lost C's cue but kept its marker: the Off for that marker"
      (is (= [(off-report C nil [:chase k1])]
             (:reports (show-time/step rt1 (update-in playing [:chains :cue-chains] dissoc (tg/cid 2 0)) {:timecode (mtc-at 100)} 100.0)))))
    (testing "clearing C instead: no C position, nothing drawn there, no Off"
      (state/swap-state! (constantly playing))
      (handle! {:event/type :grid/clear-cell :col 2 :row 0})
      (is (= [true {B b} B] (transport)))
      (let [{rt :runtime reports :reports} (step rt1 100.0 (mtc-at 100))]
        (is (= [{} #{b}] [(:chase rt) (set (keys (:runs rt)))]))
        (is (= #{B} (positioned rt)))
        (is (= {B 1} (drawn rt)))
        (is (= [] reports) "Clear took the marker already")))
    (testing "B's circle pasted over C: the follower's marker goes with it"
      (state/swap-state! (constantly playing))
      (handle! {:event/type :grid/copy-cell :col 1 :row 0})
      (handle! {:event/type :grid/paste-cell :col 2 :row 0})
      (is (= [:circle nil] ((juxt (comp :preset-id first :items) :timeline/chase)
                            (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) C)))))
      (is (= [true {B b} B] (transport)))
      (is (nil? (version C)))
      (let [{rt :runtime reports :reports} (step rt1 100.0 (mtc-at 100))]
        (is (= {} (:chase rt)))
        (is (= #{B} (positioned rt)))
        (is (= {B 1} (drawn rt)))
        (is (= [] reports))))
    (testing "C moved to another slot: its key, version and episode stay, so the chase goes on untouched"
      (state/swap-state! (constantly playing))
      (let [v (version C)]
        (handle! {:event/type :grid/move-cell :from-col 2 :from-row 0 :to-col 3 :to-row 0})
        (let [{rt :runtime reports :reports} (step rt1 100.0 (mtc-at 100))]
          (is (= C (tg/key-at (state/get-raw-state) [3 0])) "the cue sits at its new slot")
          (is (= [true {B b C nil} C] (transport)) "the move kept both cues and the transport")
          (is (= (marker k1) (intent C)))
          (is (= v (version C)))
          (is (= [#{C} #{B C}] [(set (keys (:chase rt))) (positioned rt)]))
          (is (= k1 (chase-id rt C)))
          (is (close? 11.16 (chase-at rt C)))
          (is (= {B 1 C 1} (drawn rt)))
          (is (= [] reports)))))
    (testing "the only cue, cleared: the transport stops, once"
      (init! {C follower})
      (let [{rt :runtime reports :reports} (step (:runtime start) 70.0 (mtc-at 70))]
        (deliver! rt reports)
        (is (= [true {C nil} C] (transport)))
        (handle! {:event/type :grid/clear-cell :col 2 :row 0})
        (is (= [false {} nil] (transport)))
        (let [{rt' :runtime reports' :reports} (step rt 100.0 (mtc-at 100))]
          (is (= [{} {} []] [(:chase rt') (show-time/positions rt') reports'])))))))

(deftest stale-chase-off-cannot-retire-a-restart-test
  (init! {} {cs (timeline {:timeline/length 64.0 :timeline/tempo-bpm 120.0})})
  (handle! {:event/type :timeline/play :show-id cs})
  (let [r1 (run-id CS)
        rt0 (run-at (:runtime start) 0.0)
        _ (follow! CS true)
        v1 (version CS)
        queued (state/get-raw-state)
        {rt1 :runtime reports :reports} (step rt0 16.0 stopped)]
    (is (= [(off-report CS v1 [:run r1])] reports) "example 3: Follow on while timecode is stopped")
    (testing "delivered now: r1 stops, and no C timing remains"
      (deliver! rt1 reports)
      (is (= [false {} nil] (transport)))
      (let [rt (:runtime (step rt1 32.0 stopped))]
        (is (= [{} {} {}] [(:runs rt) (:chase rt) (show-time/positions rt)]))))
    (testing "delivered after Follow off, timeline Stop and Play, and Follow on again: the new run survives"
      (state/swap-state! (constantly queued))
      (follow! CS false)
      (is (= r1 (:run (intent CS))) "Follow off leaves a run alone")
      (handle! {:event/type :timeline/stop :show-id cs})
      (handle! {:event/type :timeline/play :show-id cs})
      (follow! CS true)
      (let [r2 (run-id CS)
            before (state/get-raw-state)]
        (is (not= r1 r2))
        (is (= [true {CS r2} CS] (transport)))
        (is (< v1 (version CS)) "following again: another version")
        (is (identical? before (deliver! rt1 reports)) "its whole intent, the focus and the transport")))
    (testing "the owner guard alone: the same show, version and absent episode, another run in r1's place"
      (state/swap-state! (constantly (assoc-in queued [:playback :active-cues CS :run] (random-uuid))))
      (let [before (state/get-raw-state)]
        (is (identical? before (deliver! rt1 reports)))))
    (testing "nor once a later episode took the cell over"
      (state/swap-state! (constantly queued))
      (let [{rt2 :runtime ons :reports} (step rt1 300.0 (running 10.0))
            k (chase-id rt2 CS)]
        (is (= [(on-report CS v1 [:run r1] k {:restart nil :allowed? true})] ons))
        (deliver! rt2 ons)
        (is (= (marker k) (intent CS)) "taken over")
        (let [before (state/get-raw-state)]
          (is (identical? before (deliver! rt2 reports)) "the clock on that episode")
          (is (identical? before (deliver! rt1 reports)) "the clock on none"))))
    (testing "a missing owner is no :none"
      (state/swap-state! (constantly (update queued :playback cue-timing/deactivate-cue CS)))
      (let [{rt2 :runtime [on :as ons] :reports} (step rt1 300.0 (running 10.0))
            before (state/get-raw-state)]
        (is (= [:none {:restart nil :allowed? true}] ((juxt :expected-owner :start) on)))
        (is (identical? before (deliver! rt2 [(dissoc on :expected-owner)])))
        (deliver! rt2 ons)
        (is (= (marker (:chase-id on)) (intent CS)) "the same On, with its :none")
        (is (= [true {CS nil} CS] (transport)))))
    (testing "a pending report goes again after 250 ms, a changed owner's at once"
      (state/swap-state! (constantly queued))
      (let [{rt-a :runtime a :reports} (step rt0 16.0 stopped)
            {rt-b :runtime b :reports} (step rt-a 200.0 stopped)
            {rt-c :runtime c :reports} (step rt-b 266.0 stopped)
            r2 (random-uuid)
            _ (state/swap-state! (constantly (assoc-in queued [:playback :active-cues CS :run] r2)))
            {d :reports} (step rt-c 300.0 stopped)]
        (is (= [reports [] reports] [a b c]) "the same report, at 16 and 266 ms")
        (is (= [(off-report CS v1 [:run r2])] d) "34 ms later, for another run")))))

(deftest chase-reports-respect-explicit-stop-test
  (testing "example 5: B playing; C's first On held across Stop"
    (init! {B circle} {cs follower})
    (handle! {:event/type :grid/trigger-cell :col 1 :row 0})
    (let [b (run-id B)
          {rt1 :runtime ons :reports} (step (:runtime start) 70.0 (mtc-at 70))
          k1 (chase-id rt1 CS)]
      (is (= [(on-report CS 0 :none k1 {:restart nil :allowed? true})] ons)
          "the start authority as timecode entered: the transport played")
      (handle! {:event/type :transport/stop})
      (is (= [false {B b} B] (transport)))
      (let [{rt2 :runtime retry :reports} (step rt1 330.0 (mtc-at 330))]
        (is (= ons retry) "its retry, past 250 ms, is the same report")
        (deliver! rt2 (concat ons retry))
        (is (= [false {B b CS nil} CS] (transport)) "C is held, as B is: the gate stays closed")
        (is (= (marker k1) (intent CS)))
        (testing "; timecode running on past the retry interval reopens nothing"
          (let [{rt3 :runtime r3 :reports} (step rt2 600.0 (running 3606.0))
                {rt4 :runtime r4 :reports} (step rt3 900.0 (running 3606.3))]
            (is (= [] r3 r4))
            (is (= k1 (chase-id rt4 CS)))
            (testing "; a revision of C's cue rebinds its held marker, and the gate stays closed"
              (handle! {:event/type :timeline/apply-op :show-id cs :op {:op :set-tempo :bpm 100.0}})
              (let [{rt5 :runtime r5 :reports} (step rt4 950.0 (running 3606.35))
                    k2 (chase-id rt5 CS)]
                (is (= [(on-report CS (version CS) [:chase k1] k2 {:restart (restart-id) :allowed? false})] r5)
                    "authority frozen at its entry: Stop held B")
                (deliver! rt5 r5)
                (is (= (marker k2) (intent CS)))
                (is (= [false {B b CS nil} CS] (transport)))
                (testing "; timecode stops: its Off, twice, takes C out and leaves B held"
                  (let [{rt6 :runtime offs :reports} (step rt5 1500.0 stopped)]
                    (is (= [(off-report CS (version CS) [:chase k2])] offs))
                    (deliver! rt6 (concat offs offs))
                    (is (= [false {B b} B] (transport)))
                    (handle! {:event/type :transport/play})
                    (is (= [true {B b} B] (transport)))
                    (is (= [B] (map :cell (show-time/active-runs (state/get-raw-state) (run-at rt6 1516.0))))
                        "Play: exactly B"))))))))))
  (testing "the last cue: held, retired, then an empty Play"
    (init! {} {cs follower})
    (let [{rt1 :runtime ons :reports} (step (:runtime start) 70.0 (mtc-at 70))]
      (deliver! rt1 ons)
      (is (= [true {CS nil} CS] (transport)) "timecode entering an idle transport plays")
      (handle! {:event/type :transport/stop})
      (is (= [false {CS nil} CS] (transport)))
      (let [{rt2 :runtime offs :reports} (step rt1 670.0 (mtc-at 670))]
        (deliver! rt2 offs)
        (is (= [false {} nil] (transport)) "its removal, the last")
        (handle! {:event/type :transport/play})
        (is (= [true {} nil] (transport)) "Play opens the empty transport")
        (deliver! rt2 offs)
        (is (= [true {} nil] (transport)) "a stale Off leaves that open gate alone")
        (testing "; Stop again, then timecode again: a fresh entry from idle plays"
          (handle! {:event/type :transport/stop})
          (let [{rt3 :runtime ons' :reports} (step rt2 1000.0 (running 3610.0))]
            (is (= {:restart (restart-id) :allowed? true} (:start (first ons'))))
            (deliver! rt3 ons')
            (is (= [true {CS nil} CS] (transport)))))))))

(deftest stop-outlasts-an-old-end-and-a-chase-cleanup-test
  (testing "00-overview's 03 → 15 check: after Stop with two intents, an end from before it and a matching
            chase cleanup open nothing, and a newer run at the cleaned cell outlasts both"
    (init! {} {tl short-timeline cs follower})
    (handle! {:event/type :timeline/play :show-id tl :from 0.2})
    (let [a TL
          r (run-id a)
          {rt1 :runtime ons :reports} (step (:runtime start) 0.0 (running 3605.55))
          k1 (chase-id rt1 CS)]
      (deliver! rt1 ons)
      (let [{rt2 :runtime ends :reports} (step rt1 50.0 (running 3605.6))]
        (is (= [true {a r CS nil} CS] (transport)) "two intents")
        (is (= [(ended a r nil nil)] ends) "A's end, seen before Stop")
        (handle! {:event/type :transport/stop})
        (run! handle! ends)
        (is (= [false {a r CS nil} CS] (transport)) "the earlier completion: both held")
        (let [{rt3 :runtime cleanup :reports} (step rt2 60.0 stopped)]
          (is (= [(off-report CS 0 [:chase k1])] cleanup) "timecode stopped: C's cleanup")
          (deliver! rt3 cleanup)
          (is (= [false {a r} a] (transport)) "the matching cleanup takes C out, and A stays held")
          (testing "; a newer run at C (Follow off, Play) outlasts both, delivered again"
            (follow! CS false)
            (handle! {:event/type :timeline/play :show-id cs})
            (let [r2 (run-id CS)
                  playback (:playback (state/get-raw-state))]
              (is (= [true {CS r2} CS] (transport)) "a start after Stop plays alone, and the held A is let go (dark-means-dark R1)")
              (deliver! rt3 (concat ends cleanup))
              (is (= playback (:playback (state/get-raw-state)))))))))))

(deftest a-press-stops-a-chased-cue-until-timecode-enters-again-test
  (let [rt1 (b-and-c-playing!)
        k1 (chase-id rt1 C)
        b (run-id B)
        press! (fn [cell] (let [[col row] (tg/->slot cell)] (handle! {:event/type :grid/trigger-cell :col col :row row})))
        stopped-for #(get-in (state/get-raw-state) [:playback :chase-stopped])
        history-and-dirty #((juxt :history (comp :dirty? :project)) (state/get-raw-state))
        before-press (history-and-dirty)]
    (is (= [true {B b C nil} C] (transport)) "C:k1 follows timecode, B plays")
    (press! C)
    (let [pressed (state/get-raw-state)]
      (is (= [true {B b} B] (transport)) "pressed: C stops, B plays on")
      (is (= {C k1} (stopped-for)) "for k1, its episode")
      (is (= before-press (history-and-dirty)) "no edit: no undo step, nothing unsaved")
      (testing "timecode runs on: the same episode, which the clock neither reports nor draws"
        (let [{rt2 :runtime r2 :reports} (step rt1 370.0 (mtc-at 370))
              {rt3 :runtime r3 :reports} (step rt2 700.0 (running 3606.2))]
          (is (= k1 (chase-id rt2 C) (chase-id rt3 C)))
          (is (= [[] []] [r2 r3]))
          (is (= [{B 1} {B 1}] [(drawn rt2) (drawn rt3)]))
          (is (not-any? #(contains? (show-time/positions %) C) [rt2 rt3]))
          (is (identical? pressed (deliver! rt3 [(on-report C 0 :none k1 {:restart nil :allowed? true})]))
              "a late On for k1 changes nothing")))
      (testing "timecode stops, then runs again: a new episode, which plays"
        (state/swap-state! (constantly pressed))
        (let [{rt2 :runtime offs :reports} (step rt1 670.0 (mtc-at 670))
              {rt3 :runtime ons :reports} (step rt2 1000.0 (running 3610.0))
              k2 (chase-id rt3 C)]
          (is (= [] offs) "nothing to take out")
          (is (not= k1 k2))
          (is (= [(on-report C 0 :none k2 {:restart nil :allowed? true})] ons))
          (deliver! rt3 ons)
          (is (= (marker k2) (intent C)))
          (is (= [true {B b C nil} C] (transport)))
          (is (= {} (stopped-for)) "C's stop is over")
          (is (= {B 1 C 1} (drawn rt3)))))
      (testing "pressed again while stopped: it follows k1 again, from the next tick"
        (state/swap-state! (constantly pressed))
        (press! C)
        (is (= {} (stopped-for)))
        (is (= [true {B b} B] (transport)) "until the clock says where timecode is")
        (let [{rt2 :runtime ons :reports} (step rt1 370.0 (mtc-at 370))]
          (is (= [(on-report C 0 :none k1 {:restart nil :allowed? true})] ons))
          (deliver! rt2 ons)
          (is (= (marker k1) (intent C)))
          (is (= [true {B b C nil} C] (transport)))
          (is (= {B 1 C 1} (drawn rt2)))
          (is (= before-press (history-and-dirty)))))
      (testing "the only cue: its stop closes the transport, and k1 doesn't open it again"
        (state/swap-state! (constantly pressed))
        (press! B)
        (is (= [false {} nil] (transport)) "B stopped, the last")
        (is (= {C k1} (stopped-for)) "C's stop is C's")
        (let [{r2 :reports} (step rt1 370.0 (mtc-at 370))]
          (is (= [] r2))
          (is (= [false {} nil] (transport))))
        (press! B)
        (is (= [true {B (run-id B)} B] (transport)) "a cue that doesn't follow timecode toggles as before")
        (is (= {C k1} (stopped-for))))
      (testing "New and Open let go of it"
        (doseq [[label event] [["New" {:event/type :file/new-project}]
                               ["Open" {:event/type :file/project-loaded :file-path "/tmp/show.zip"
                                        :contents (persistent/project-files pressed)}]]]
          (state/swap-state! (constantly pressed))
          (handle! event)
          (is (= {} (stopped-for)) label))))))

(def ^:private u1 #uuid "00000000-0000-0000-0000-000000000001")
(def ^:private u2 #uuid "00000000-0000-0000-0000-000000000002")
(def ^:private S1 [:show u1])
(def ^:private S2 [:show u2])

(defn- start-show!
  [k r opts]
  (state/swap-state! update :playback cue-timing/activate-cue k r opts))

(defn- installed!
  []
  (init! {} {u1 follower})
  (let [{rt :runtime reports :reports} (step (:runtime start) 70.0 (mtc-at 70))]
    (deliver! rt reports)
    [rt (chase-id rt S1)]))

(deftest show-key-runs-and-ends-test
  (testing "E1: a manual show runs at its own tempo and ends at its length"
    (init! {} {u1 (timeline {:timeline/tempo-bpm 120.0 :timeline/length 8.0})})
    (let [r (random-uuid)]
      (start-show! S1 r {:timeline? true :start-beat 0.0})
      (let [{rt :runtime reports :reports} (step (run-at (:runtime start) 0.0 1000.0 2000.0 3000.0) 4000.0)
            run (get-in rt [:runs r])]
        (is (= [S1 true true 8.0] ((juxt :cell :timeline? :ended? :accumulated-beats) run)))
        (is (= [{:event/type :show-clock/cue-ended :cell S1 :run r :position-ids {:restart nil :seek nil}}]
               reports))
        (is (empty? (show-time/active-runs (state/get-raw-state) rt)) "an ended show isn't rendered")
        (run! events/event-handler reports)
        (is (= [false {} nil] (transport))))))
  (testing "the show's locked tempo, not the global BPM, and it renders"
    (init! {} {u1 (timeline {:timeline/tempo-bpm 60.0 :timeline/length 100.0})})
    (let [r (random-uuid)]
      (start-show! S1 r {:timeline? true :start-beat 0.0})
      (let [rt (run-at (:runtime start) 0.0 1000.0)]
        (is (close? 1.0 (get-in rt [:runs r :accumulated-beats])) "1 s at 60 BPM, the global 120 ignored")
        (is (= {S1 (get-in rt [:runs r :accumulated-beats])} (show-time/positions rt)))
        (is (= [[S1 r]] (map (juxt :cell :run) (show-time/active-runs (state/get-raw-state) rt))))
        (is (= (get-in (state/get-raw-state) [:chains :shows u1])
               (:cue-chain (first (show-time/active-runs (state/get-raw-state) rt))))))))
  (testing "a show key never reads the grid's cues"
    (init! {[0 0] (timeline {:timeline/tempo-bpm 60.0 :timeline/length 100.0})} {})
    (let [r (random-uuid)]
      (start-show! S1 r {:timeline? true :start-beat 0.0})
      (let [rt (run-at (:runtime start) 0.0 1000.0)]
        (is (close? 2.0 (get-in rt [:runs r :accumulated-beats])) "no show: the global BPM")
        (is (empty? (show-time/active-runs (state/get-raw-state) rt)) "nothing to draw")))))

(deftest show-key-chases-mtc-test
  (init! {} {u1 follower})
  (let [{rt1 :runtime reports1 :reports} (step (:runtime start) 70.0 (mtc-at 70))
        k1 (show-time/chase-id rt1 S1)]
    (testing "E2: On"
      (is (close? 11.10 (chase-at rt1 S1)))
      (is (= [doc-id S1 0 nil (:tick rt1)] k1) "version 0: no edit versioned it")
      (is (= [(on-report S1 0 :none k1 {:restart nil :allowed? true})] reports1))
      (is (= {S1 1} (drawn rt1)) "drawn before app state hears of it")
      (deliver! rt1 reports1)
      (is (= (marker k1) (intent S1)))
      (is (= [true {S1 nil} S1] (transport)))
      (is (= {S1 1} (drawn rt1)) "drawn once, in its marker's place")
      (is (= [] (:reports (step rt1 370.0 (mtc-at 370)))) "app state agrees"))
    (testing "E3: timecode stops: Off"
      (let [{rt2 :runtime reports2 :reports} (step rt1 670.0 (mtc-at 670))]
        (is (= {} (:chase rt2)))
        (is (= [(off-report S1 0 [:chase k1])] reports2))
        (deliver! rt2 reports2)
        (is (= [false {} nil] (transport)))))))

(deftest show-follower-takes-over-its-manual-run-test
  (testing "a show playing when it starts following stops when no timecode runs"
    (init! {} {u1 (timeline {:timeline/length 64.0})})
    (let [r1 (random-uuid)]
      (start-show! S1 r1 {:timeline? true :start-beat 2.0})
      (let [rt (run-at (:runtime start) 0.0)]
        (is (contains? (:runs rt) r1))
        (state/swap-state! assoc-in [:chains :shows u1] follower)
        (let [{rt' :runtime reports :reports} (step rt 16.0 stopped)]
          (is (empty? (:runs rt')) "timecode drives it now")
          (is (empty? (show-time/active-runs (state/get-raw-state) rt')))
          (is (= [(off-report S1 0 [:run r1])] reports))
          (deliver! rt' reports)
          (is (= [false {} nil] (transport)))))))
  (testing "while timecode runs inside it, timecode takes it over"
    (init! {} {u1 (timeline {:timeline/length 64.0})})
    (let [r1 (random-uuid)]
      (start-show! S1 r1 {:timeline? true :start-beat 2.0})
      (let [rt (run-at (:runtime start) 0.0)]
        (state/swap-state! assoc-in [:chains :shows u1] follower)
        (let [{rt' :runtime reports :reports} (step rt 16.0 (running 3610.0))
              k (chase-id rt' S1)]
          (is (close? 20.0 (chase-at rt' S1)))
          (is (empty? (:runs rt')))
          (is (= {S1 1} (drawn rt')))
          (is (= [(on-report S1 0 [:run r1] k {:restart nil :allowed? true})] reports))
          (deliver! rt' reports)
          (is (= (marker k) (intent S1)))
          (is (= [true {S1 nil} S1] (transport))))))))

(deftest mixed-keys-report-in-key-order-test
  (testing "E4: a grid follower and two show followers, no markers yet"
    (init! {C follower} {u2 follower u1 follower})
    (let [{rt :runtime reports :reports} (step (:runtime start) 70.0 (mtc-at 70))]
      (is (= [C S1 S2] (map :cell reports)) "grid cells first, then shows by id: no throw")
      (is (every? :active? reports))
      (is (= [C S1 S2] (map :cell (show-time/active-runs (state/get-raw-state) rt))))
      (deliver! rt (filter #(= S2 (:cell %)) reports))
      (is (= (marker (chase-id rt S2)) (intent S2)))
      (is (= [S2 C S1] (map :cell (show-time/active-runs (state/get-raw-state) rt)))
          "the installed one in its intent's place, the others chased later in key order")
      (is (= {C 1 S1 1 S2 1} (drawn rt)))
      (is (= [C S1] (map :cell (:reports (step rt 400.0 (mtc-at 370)))))
          "the two still to install, in key order"))))

(deftest removed-show-retires-its-chase-test
  (testing "E5: the show goes while its episode runs"
    (let [[rt1 k1] (installed!)]
      (is (= (marker k1) (intent S1)))
      (state/swap-state! update-in [:chains :shows] dissoc u1)
      (let [{rt :runtime reports :reports} (step rt1 100.0 (mtc-at 100))]
        (is (= {} (:chase rt)) "its episode is gone from this tick")
        (is (= [(off-report S1 nil [:chase k1])] reports) "one Off, for no version")
        (is (empty? (drawn rt)))
        (deliver! rt reports)
        (is (nil? (intent S1)))
        (is (= [false {} nil] (transport)))))))

(deftest a-stopped-show-stays-stopped-until-timecode-enters-again-test
  (let [[rt1 k1] (installed!)
        stopped-for #(get-in (state/get-raw-state) [:playback :chase-stopped])]
    (state/swap-state! #(-> %
                            (update :playback cue-timing/deactivate-cue S1)
                            (assoc-in [:playback :chase-stopped S1] k1)))
    (let [pressed (state/get-raw-state)]
      (is (= [false {} nil] (transport)))
      (testing "timecode runs on: the same episode, neither reported, drawn nor positioned"
        (let [{rt2 :runtime r2 :reports} (step rt1 370.0 (mtc-at 370))
              {rt3 :runtime r3 :reports} (step rt2 700.0 (running 3606.2))]
          (is (= k1 (chase-id rt2 S1) (chase-id rt3 S1)))
          (is (= [[] []] [r2 r3]))
          (is (= [{} {}] [(drawn rt2) (drawn rt3)]))
          (is (not-any? #(contains? (show-time/positions %) S1) [rt2 rt3]))
          (is (identical? pressed (deliver! rt3 [(on-report S1 0 :none k1 {:restart nil :allowed? true})]))
              "a late On for k1 changes nothing")))
      (testing "timecode stops, then runs again: a new episode, which plays"
        (let [{rt2 :runtime offs :reports} (step rt1 670.0 (mtc-at 670))
              {rt3 :runtime ons :reports} (step rt2 1000.0 (running 3610.0))
              k2 (chase-id rt3 S1)]
          (is (= [] offs))
          (is (not= k1 k2))
          (is (= [(on-report S1 0 :none k2 {:restart nil :allowed? true})] ons))
          (deliver! rt3 ons)
          (is (= (marker k2) (intent S1)))
          (is (= {} (stopped-for)) "the show's stop is over")
          (is (= {S1 1} (drawn rt3))))))))

(deftest turned-off-show-stops-next-tick-test
  (init! {} {u1 follower u2 (assoc follower :timeline/tc-start 3632.0)})
  (let [{rt1 :runtime reports1 :reports} (step (:runtime start) 70.0 (mtc-at 70))
        k1 (chase-id rt1 S1)]
    (is (= [S1] (map :cell reports1)) "u1 takes timecode at 3,605.55 s; u2 is outside it")
    (deliver! rt1 reports1)
    (is (= (marker k1) (intent S1)))
    (handle! {:event/type :timeline/apply-op :show-id u1 :op {:op :set-length :beats 66.0}})
    (testing "the edit turns u1's timecode off, and its marker and version go in the same event"
      (is (nil? (get-in (state/get-raw-state) [:chains :shows u1 :timeline/chase])))
      (is (= :mtc (get-in (state/get-raw-state) [:chains :shows u2 :timeline/chase])))
      (is (nil? (intent S1)))
      (is (nil? (version S1)))
      (is (= [false {} nil] (transport))))
    (testing "the next tick: no chase, no position and no report for u1"
      (let [{rt2 :runtime reports2 :reports} (step rt1 100.0 (mtc-at 100))]
        (is (not (contains? (:chase rt2) S1)))
        (is (not (contains? (show-time/positions rt2) S1)))
        (is (empty? (drawn rt2)))
        (is (= [] reports2))))))

(deftest looping-show-chases-without-looping-test
  (init! {} {u1 (timeline {:timeline/chase :mtc :timeline/tc-start 0.0 :timeline/tempo-bpm 120.0
                           :loop {:enabled? true :start 0.0 :duration 4.0}})})
  (let [rt6 (:runtime (step (:runtime start) 0.0 (running 6.0)))]
    (is (close? 12.0 (chase-at rt6 S1)) "beat 12, not wrapped into the loop's [0, 4)")
    (is (= {S1 1} (drawn rt6)))
    (let [rt8 (:runtime (step rt6 2000.0 (running 8.0)))]
      (is (not (contains? (:chase rt8) S1)) "8 s is beat 16: outside its window, the loop or not")
      (is (empty? (drawn rt8))))))

(deftest global-beats-at-runs-the-last-tick-on-test
  (let [t0 1000000000
        at-ms #(+ t0 (long (* % 1e6)))
        runtime (-> show-time/initial-runtime
                    (assoc :t0-ns t0)
                    (update :global assoc :accumulated-beats 8.0 :phase-offset 0.1 :phase-offset-target 0.25
                            :last-frame-time 4000.0))]
    (is (= {:current 8.1 :settled 8.25} (show-time/global-beats-at runtime 120.0 (at-ms 4000.0))) "at its last tick")
    (let [{:keys [current settled]} (show-time/global-beats-at runtime 120.0 (at-ms 4100.0))]
      (is (< (Math/abs (- 8.3 current)) 1e-9) "100 ms on at 120 BPM: 0.2 beats on")
      (is (< (Math/abs (- 8.45 settled)) 1e-9) "and where its glide ends with them"))
    (is (some? (show-time/global-beats-at runtime 120.0 (at-ms 4250.0))))
    (is (nil? (show-time/global-beats-at runtime 120.0 (at-ms 4300.0))) "its last tick too old: the clock isn't running")
    (is (nil? (show-time/global-beats-at show-time/initial-runtime 120.0 (at-ms 0.0))) "before its first tick")))

(def ^:private strobe {:title "Strobe" :artist "deadmau5" :duration-ms 637000})
(def ^:private opus {:title "Opus" :artist "Eric Prydz" :duration-ms 543000})

(defn- cdj-show
  [track]
  (timeline {:timeline/chase :djlink :timeline/tempo-bpm 128.0 :show/anchor-ms 120
             :show/track track :timeline/length 512.0}))

(def ^:private da #uuid "00000000-0000-0000-0000-0000000000da")
(def ^:private db #uuid "00000000-0000-0000-0000-0000000000db")
(def ^:private DA (shows/play-key da))
(def ^:private DB (shows/play-key db))

(def ^:private t-ns 7000000000)

(defn- deck [player track show-id & {:as more}]
  (merge {:player player :loaded? true :track track :show-id show-id :playing? true :on-air? true
          :master? false :caps {:precise? true :metadata? true :beats? true}}
         more))

(defn- decks! [ds]
  (state/swap-state! update-in [:backend :djlink] assoc
                     :decks ds :driving (decks/driving ds false)))

(defn- playing-at [ms] {:ms ms :at-ns t-ns :pitch 1.0 :playing? true})

(defn- cdj-inputs
  ([positions] (cdj-inputs positions nil))
  ([positions mtc-pos]
   {:timecode mtc-pos :djlink (show-time/djlink-inputs (state/get-raw-state) positions t-ns)}))

(defn- step-cdj [rt now-ms inputs]
  (show-time/step rt (state/get-raw-state) inputs now-ms))

(deftest djlink-inputs-test
  (init! {} {da (cdj-show strobe)})
  (is (= {:positions {} :driving nil :show-key nil :track nil :latency-ms 0 :now-ns t-ns}
         (show-time/djlink-inputs (state/get-raw-state) {} t-ns))
      "no decks")
  (decks! {2 (deck 2 strobe da)})
  (state/swap-state! assoc-in [:config :djlink :latency-ms] 25)
  (is (= {:positions {2 (playing-at 0)} :driving 2 :show-key DA :track strobe :latency-ms 25 :now-ns t-ns}
         (show-time/djlink-inputs (state/get-raw-state) {2 (playing-at 0)} t-ns))))

(deftest djlink-chase-episode-test
  (init! {} {da (cdj-show strobe)})
  (decks! {2 (deck 2 strobe da) 3 (deck 3 strobe da :playing? false)})
  (let [{rt1 :runtime reports1 :reports} (step-cdj (:runtime start) 100.0 (cdj-inputs {2 (playing-at 60120)}))
        k1 (chase-id rt1 DA)]
    (is (close? 128.0 (chase-at rt1 DA)) "60120 ms into the track, playing: beat 128 of the show")
    (is (= [doc-id DA 0 nil (:tick rt1)] k1) "the episode id keeps its shape")
    (is (= {:source :djlink :player 2 :deck [2 strobe]} (select-keys (get-in rt1 [:chase DA]) [:source :player :deck])))
    (is (= {DA :djlink} (show-time/chase-sources rt1)))
    (is (= 2 (show-time/djlink-player rt1)))
    (is (= [(on-report DA 0 :none k1 {:restart nil :allowed? true})] reports1))
    (deliver! rt1 reports1)
    (is (= (marker k1) (intent DA)) "the same marker as timecode's")
    (testing "a seek and a loop on the same deck: the same episode, where the deck is"
      (let [{rt2 :runtime r2 :reports} (step-cdj rt1 200.0 (cdj-inputs {2 (playing-at 120120)}))
            {rt3 :runtime r3 :reports} (step-cdj rt2 300.0 (cdj-inputs {2 (playing-at 60120)}))]
        (is (close? 256.0 (chase-at rt2 DA)))
        (is (close? 128.0 (chase-at rt3 DA)))
        (is (= k1 (chase-id rt2 DA) (chase-id rt3 DA)))
        (is (= [] r2 r3))))
    (testing "the same show on another deck that now drives: a new episode"
      (decks! {2 (deck 2 strobe da :playing? false) 3 (deck 3 strobe da)})
      (let [{rt :runtime reports :reports} (step-cdj rt1 400.0 (cdj-inputs {2 (playing-at 60120) 3 (playing-at 90120)}))
            k (chase-id rt DA)]
        (is (close? 192.0 (chase-at rt DA)) "deck 3's position")
        (is (not= k1 k))
        (is (= 3 (show-time/djlink-player rt)))
        (is (= [(on-report DA 0 [:chase k1] k {:restart nil :allowed? true})] reports)
            "rebinds the marker (the transport plays)")))
    (testing "another track on the driving deck finding the same show: a new episode"
      (decks! {2 (deck 2 (assoc strobe :signature "re-analysed") da)})
      (let [{rt :runtime} (step-cdj rt1 400.0 (cdj-inputs {2 (playing-at 60120)}))]
        (is (some? (chase-id rt DA)))
        (is (not= k1 (chase-id rt DA)))))
    (testing "paused: dark at once, off reported; playing again is another episode"
      (decks! {2 (deck 2 strobe da)})
      (let [{rt :runtime reports :reports} (step-cdj rt1 400.0 (cdj-inputs {2 (assoc (playing-at 60120) :playing? false)}))]
        (is (= {} (:chase rt)))
        (is (= [(off-report DA 0 [:chase k1])] reports))
        (let [{rt' :runtime} (step-cdj rt 500.0 (cdj-inputs {2 (playing-at 60120)}))]
          (is (not= k1 (chase-id rt' DA))))))))

(deftest mtc-and-djlink-shows-coexist-test
  (init! {} {da (cdj-show strobe) u1 follower})
  (decks! {1 (deck 1 strobe da)})
  (let [{rt :runtime reports :reports} (step-cdj (:runtime start) 70.0 (cdj-inputs {1 (playing-at 60120)} (mtc-at 70)))]
    (is (close? 11.10 (chase-at rt S1)) "the timecode show at the timecode's beat")
    (is (close? 128.0 (chase-at rt DA)) "the CDJ show at its deck's")
    (is (= {S1 :mtc DA :djlink} (show-time/chase-sources rt)))
    (is (= #{S1 DA} (set (map :cell reports))))
    (is (= {S1 1 DA 1} (drawn rt)))
    (testing "timecode stopping leaves the CDJ show playing, and the deck pausing the timecode show"
      (let [rt' (:runtime (step-cdj rt 670.0 (cdj-inputs {1 (playing-at 60120)} (mtc-at 670))))]
        (is (= #{DA} (set (keys (:chase rt'))))))
      (let [rt' (:runtime (step-cdj rt 370.0 (cdj-inputs {1 (assoc (playing-at 60120) :playing? false)} (mtc-at 370))))]
        (is (= #{S1} (set (keys (:chase rt'))))))))
  (testing "a CDJ show isn't moved by timecode, nor a timecode show by a deck"
    (init! {} {da (cdj-show strobe) u1 follower})
    (is (= {} (:chase (:runtime (step-cdj (:runtime start) 70.0 {:timecode (running 3700.0) :djlink nil})))))))

(deftest driving-deck-switch-test
  (init! {} {da (cdj-show strobe) db (cdj-show opus)})
  (let [sid (random-uuid)
        decks-event (fn [ds] (handle! {:event/type :djlink/decks :session sid :mixer? false :decks ds}))
        positions {1 (playing-at 60120) 2 (playing-at 30120)}]
    (state/swap-state! assoc-in [:backend :djlink :session] sid)
    (decks-event {1 (dissoc (deck 1 strobe nil :master? true) :show-id) 2 (dissoc (deck 2 opus nil) :show-id)})
    (is (= [1 da db] [(get-in (state/get-raw-state) [:backend :djlink :driving])
                      (get-in (state/get-raw-state) [:backend :djlink :decks 1 :show-id])
                      (get-in (state/get-raw-state) [:backend :djlink :decks 2 :show-id])])
        "each deck's track found its show; the master drives")
    (let [{rt1 :runtime r1 :reports} (step-cdj (:runtime start) 100.0 (cdj-inputs positions))]
      (is (= #{DA} (set (keys (:chase rt1)))) "only the master's show")
      (deliver! rt1 r1)
      (decks-event {1 (dissoc (deck 1 strobe nil) :show-id) 2 (dissoc (deck 2 opus nil :master? true) :show-id)})
      (is (= 2 (get-in (state/get-raw-state) [:backend :djlink :driving])))
      (let [{rt2 :runtime r2 :reports} (step-cdj rt1 200.0 (cdj-inputs positions))]
        (is (= #{DB} (set (keys (:chase rt2)))) "the other show, at its deck's position")
        (is (close? 64.0 (chase-at rt2 DB)))
        (is (= 2 (show-time/djlink-player rt2)))
        (is (= #{[DA false] [DB true]} (set (map (juxt :cell :active?) r2))) "A off, B on")
        (deliver! rt2 r2)
        (is (= [{DB nil} DB] ((juxt #(update-vals (:active-cues %) :run) :active-cell) (:playback (state/get-raw-state)))))))))

(defn- with-bad-anchor-throwing
  [f]
  (let [beat playback/djlink-beat]
    (with-redefs [playback/djlink-beat (fn [cue & args]
                                         (if (string? (:show/anchor-ms cue))
                                           (throw (ClassCastException. "an anchor typed as text"))
                                           (apply beat cue args)))]
      (f))))

(deftest a-malformed-follower-stops-only-itself-test
  (let [failures (fn [reports] (filterv #(= :show-clock/run-failed (:event/type %)) reports))
        cdj-at (fn [ms] (cdj-inputs {1 (playing-at ms)}))]
    (testing "review Q2, the timecode chase: a timecode start typed as text is no timecode start, so it stays dark and nothing throws; the good follower beside it chases timecode"
      (init! {} {u1 follower u2 (assoc follower :timeline/tc-start "01:00:00:00")})
      (let [{rt :runtime reports :reports} (step (:runtime start) 70.0 (mtc-at 70))]
        (is (close? 11.10 (chase-at rt S1)))
        (is (not (contains? (:chase rt) S2)))
        (is (nil? (:failed rt)))
        (is (empty? (failures reports)))
        (is (= {S1 1} (drawn rt)))
        (testing "mended, it chases"
          (state/swap-state! assoc-in [:chains :shows u2 :timeline/tc-start] 3600.0)
          (let [{rt2 :runtime r2 :reports} (step rt 100.0 (mtc-at 100))]
            (is (some? (chase-at rt2 S2)))
            (is (empty? (failures r2)))))))
    (testing "an anchor typed as text is no anchor (timeline.model/anchor-ms): beat 0 at the track's start, and nothing fails"
      (init! {} {da (assoc (cdj-show strobe) :show/anchor-ms "0:00.120")})
      (decks! {1 (deck 1 strobe da)})
      (let [{rt :runtime reports :reports} (step-cdj (:runtime start) 70.0 (cdj-at 60120))]
        (is (close? (/ (* 60120.0 128.0) 60000.0) (chase-at rt DA)))
        (is (nil? (:failed rt)))
        (is (empty? (failures reports)))))
    (testing "review 03 #4, the CDJ chase: a follower whose beat throws goes dark and is reported by its key"
      (init! {} {da (assoc (cdj-show strobe) :show/anchor-ms "0:00.120")})
      (decks! {1 (deck 1 strobe da)})
      (let [{rt :runtime reports :reports} (with-bad-anchor-throwing #(step-cdj (:runtime start) 70.0 (cdj-at 60120)))]
        (is (not (contains? (:chase rt) DA)))
        (is (= [DA] (keys (:failed rt))))
        (is (= [DA] (map :cell (failures reports))))
        (is (re-find #"ClassCastException" (str (:message (first (failures reports))))))
        (testing "mended, it chases, and the report says it goes on again, once"
          (state/swap-state! assoc-in [:chains :shows da :show/anchor-ms] 120)
          (let [{rt2 :runtime r2 :reports} (with-bad-anchor-throwing #(step-cdj rt 100.0 (cdj-at 60150)))
                {r3 :reports} (with-bad-anchor-throwing #(step-cdj rt2 200.0 (cdj-at 60250)))]
            (is (some? (chase-at rt2 DA)))
            (is (= [{:event/type :show-clock/run-failed :cell DA :message nil}] (failures r2)))
            (is (empty? (failures r3)))
            (is (nil? (:failed rt2)))))))
    (testing "documented, not fixed (second review of lane D, 1): reported while its source runs; its deck paused, no beat is read from it, so its report says it goes on again, and the deck playing again reports it afresh"
      (init! {} {da (assoc (cdj-show strobe) :show/anchor-ms "0:00.120")})
      (decks! {1 (deck 1 strobe da)})
      (let [rt1 (:runtime (with-bad-anchor-throwing #(step-cdj (:runtime start) 70.0 (cdj-at 60120))))
            {rt2 :runtime r2 :reports} (with-bad-anchor-throwing #(step-cdj rt1 100.0 (cdj-inputs {1 (assoc (playing-at 60120) :playing? false)})))
            {r3 :reports} (with-bad-anchor-throwing #(step-cdj rt2 200.0 (cdj-at 60220)))]
        (is (= [{:event/type :show-clock/run-failed :cell DA :message nil}] (failures r2)))
        (is (not (contains? (:chase rt2) DA)))
        (is (= [DA] (map :cell (failures r3))))
        (is (some? (:message (first (failures r3)))))))
    (testing "review Q1: a length that is text is 0 beats long, so it stays dark and nothing throws"
      (init! {} {u1 follower u2 (assoc follower :timeline/length "64")})
      (let [{rt :runtime reports :reports} (step (:runtime start) 70.0 (mtc-at 70))]
        (is (= [#{S1} []] [(set (keys (:chase rt))) (map :cell (failures reports))]))))
    (testing "chased, then its timecode start made text: dark from the next tick, not held where it was"
      (init! {} {u1 follower u2 follower})
      (let [rt1 (:runtime (step (:runtime start) 70.0 (mtc-at 70)))]
        (is (= #{S1 S2} (set (keys (:chase rt1)))))
        (state/swap-state! assoc-in [:chains :shows u2 :timeline/tc-start] "01:00:00:00")
        (let [{rt2 :runtime} (step rt1 100.0 (mtc-at 100))]
          (is (= #{S1} (set (keys (:chase rt2))))))))
    (testing "a CDJ show whose beat throws: dark and reported, the timecode show beside it chases"
      (init! {} {da (assoc (cdj-show strobe) :show/anchor-ms "0:00.120") u1 follower})
      (decks! {1 (deck 1 strobe da)})
      (let [{rt :runtime reports :reports} (with-bad-anchor-throwing #(step-cdj (:runtime start) 70.0 (cdj-inputs {1 (playing-at 60120)} (mtc-at 70))))]
        (is (= #{S1} (set (keys (:chase rt)))))
        (is (= [DA] (map :cell (failures reports))))))
    (testing "with a run that throws at the same tick, both are reported, in key order"
      (init! {} {da (assoc (cdj-show strobe) :show/anchor-ms "0:00.120") u2 (timeline {})})
      (decks! {1 (deck 1 strobe da)})
      (handle! {:event/type :timeline/play :show-id u2})
      (state/swap-state! assoc-in [:chains :shows u2 :timeline/length] "16")
      (let [{rt :runtime reports :reports} (with-bad-anchor-throwing #(step-cdj (:runtime start) 70.0 (cdj-at 60120)))]
        (is (= (sort (shows/key-order (state/get-raw-state)) [DA S2]) (map :cell (failures reports))))
        (is (= #{DA S2} (set (keys (:failed rt)))))))))

(def ^:private b-show #uuid "00000000-0000-0000-0000-0000000000b1")

(defn- b-state
  [extra intents]
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:chains :shows b-show] (timeline extra))
      (assoc-in [:playback :active-cues] intents)
      (assoc-in [:playback :playing?] true)))

(defn- b-ticks
  [runtime state from-ms to-ms]
  (reduce (fn [rt t] (:runtime (show-time/step rt state nil t)))
          runtime
          (range from-ms (+ to-ms 1e-9) (/ 1000.0 60))))

(deftest at-global-beat-starts-on-the-grid-test
  (let [K (shows/play-key b-show)
        idle (b-ticks show-time/initial-runtime (b-state {} {}) 0.0 31700.0)
        g (show-time/global-beats idle)
        state (b-state {} {K {:run :r9 :timeline? true :start-beat 8.0 :at-global-beat 64.0}})]
    (is (< 63.0 g 64.0) (str "global " g))
    (let [waiting (b-ticks idle state 31716.7 31950.0)]
      (is (nil? (get-in waiting [:runs :r9])) "no run before the global clock reaches G")
      (let [rt (b-ticks waiting state 31966.7 33000.0)
            run (get-in rt [:runs :r9])
            frac (fn [x] (- x (Math/floor x)))]
        (is (some? run))
        (is (< (Math/abs (- (frac (:accumulated-beats run)) (frac (show-time/global-beats rt)))) 1e-6)
            "the show's beats minus the global beats' fraction is constant: it sits on the grid")
        (is (< (Math/abs (- (- (:accumulated-beats run) 8.0) (- (show-time/global-beats rt) 64.0))) 1e-6))))))

(deftest recorded-show-plays-past-its-end-test
  (let [K (shows/play-key b-show)
        state (b-state {:items [] :timeline/length nil} {K {:run :r1 :timeline? true :start-beat 0.0}})
        session {:id :rec-1 :show-id b-show :key K :run :r1 :routes {:hit #{:t}} :mode :replace :start {:t 0 :mode :playing}}
        without (b-ticks show-time/initial-runtime state 0.0 500.0)
        with (b-ticks show-time/initial-runtime (assoc-in state [:recording :session] session) 0.0 500.0)]
    (is (:ended? (get-in without [:runs :r1])) "probe 7: an empty show ends on its first tick")
    (is (not (:ended? (get-in with [:runs :r1]))) "recording, it plays on past its end")
    (is (< 0.9 (get-in with [:runs :r1 :accumulated-beats])))
    (testing "a loop switched on with a ##NaN or text start doesn't loop (model/loop-of): it plays on too"
      (doseq [start [##NaN "0"]]
        (let [bad (assoc-in state [:chains :shows b-show :loop] {:enabled? true :start start :duration 4.0})
              rt (b-ticks show-time/initial-runtime (assoc-in bad [:recording :session] session) 0.0 500.0)]
          (is (not (:ended? (get-in rt [:runs :r1]))) (pr-str start))
          (is (< 0.9 (get-in rt [:runs :r1 :accumulated-beats])) (pr-str start)))))))

(deftest blackout-restart-resets-no-clock-test
  (let [K (shows/play-key b-show)
        state (b-state {} {K {:run :r1 :timeline? true :start-beat 4.0}})
        rt (b-ticks show-time/initial-runtime state 0.0 1000.0)
        pos (get-in rt [:runs :r1 :accumulated-beats])
        g (show-time/global-beats rt)
        kept (b-ticks rt (assoc-in state [:playback :requests :restart] {:id :x1 :keep :all}) 1016.7 1016.7)
        reset (b-ticks rt (assoc-in state [:playback :requests :restart] {:id :x2}) 1016.7 1016.7)]
    (is (< pos (get-in kept [:runs :r1 :accumulated-beats])) "the show counts on")
    (is (< g (show-time/global-beats kept)) "and the global clock")
    (is (= :x1 (get-in kept [:applied :restart])) "its id counts as applied")
    (is (< (get-in reset [:runs :r1 :accumulated-beats]) 0.1) "one without :keep: probe 5, back to 0")
    (testing "its new id still refuses an end decided before it"
      (let [s (assoc-in state [:playback :requests :restart] {:id :x1 :keep :all})]
        (is (not= (cue-timing/position-ids (:playback state) K) (cue-timing/position-ids (:playback s) K)))))))

(deftest no-session-step-is-unchanged-test
  (let [K (shows/play-key b-show)
        state (b-state {} {K {:run :r1 :timeline? true :start-beat 0.0}})
        rt (b-ticks show-time/initial-runtime state 0.0 500.0)
        {:keys [runtime reports]} (show-time/step rt state {:wall-ms 1e12 :faders {:slider-1 0.3}} 516.7)]
    (is (nil? (:recording runtime)))
    (is (= (:runtime (show-time/step rt state nil 516.7)) runtime) "the new inputs change nothing without a session")
    (is (empty? reports))))

(deftest a-keep-all-restart-keeps-the-wrap-test
  (testing "BLACKOUT's restart while recording resets nothing, so a show that wrapped stays wrapped"
    (let [K (shows/play-key b-show)
          state (b-state {:loop {:enabled? true :start 0.0 :duration 1.0}} {K {:run :r1 :timeline? true :start-beat 0.0}})
          rt (b-ticks show-time/initial-runtime state 0.0 1000.0)]
      (is (true? (get-in rt [:runs :r1 :wrapped?])))
      (is (true? (get-in (b-ticks rt (assoc-in state [:playback :requests :restart] {:id :x1 :keep :all}) 1016.7 1016.7)
                         [:runs :r1 :wrapped?])))
      (is (nil? (get-in (b-ticks rt (assoc-in state [:playback :requests :restart] {:id :x2}) 1016.7 1016.7)
                        [:runs :r1 :wrapped?]))
          "a plain restart forgets it"))))

(def ^:private hit-press
  {:id :p1 :type :press :role :hit :track-id :t :timeline/start 1.0 :timeline/duration 0.25
   :press {:src :input} :recorded {:session :rec-1 :pass 1}})

(deftest an-index-is-built-once-per-show-version-test
  (testing "a show's replay index is rebuilt only when its cue map or its playing items change"
    (let [K (shows/play-key b-show)
          built (atom 0)
          index replay/index]
      (with-redefs [replay/index (fn [cue playing] (swap! built inc) (index cue playing))]
        (let [show (timeline {:items (conj (:items (timeline {})) hit-press)})
              state (-> (b-state {} {K {:run :r1 :timeline? true :start-beat 0.0}})
                        (assoc-in [:chains :shows b-show] show))
              rt (b-ticks show-time/initial-runtime state 0.0 500.0)]
          (is (= 1 @built) "once for 30 ticks")
          (is (some? (get-in rt [:replay K :index])))
          (is (= :r1 (get-in rt [:replay K :owner])))
          (let [edited (assoc-in state [:chains :shows b-show :items 1 :timeline/start] 2.0)
                rt (b-ticks rt edited 516.7 1000.0)]
            (is (= 2 @built) "again when the show changes, then not")
            (is (= [2.0] (vec (get-in rt [:replay K :index :presses :hit :starts]))))
            (let [muted (assoc-in edited [:chains :shows b-show :tracks 0 :muted?] true)
                  rt (b-ticks rt muted 1016.7 1100.0)]
              (is (= 3 @built))
              (is (nil? (get-in rt [:replay K :index])) "muted: nothing replays")
              (let [rt (b-ticks rt (assoc-in muted [:playback :active-cues] {}) 1116.7 1116.7)]
                (is (= {} (:replay rt)) "a show that stops is dropped")))))))))

(deftest a-shows-end-is-worked-out-once-per-show-version-test
  (let [K (shows/play-key b-show)
        worked-out (atom 0)
        effective-length model/effective-length
        state (b-state {} {K {:run :r1 :timeline? true :start-beat 0.0}})]
    (with-redefs [model/effective-length (fn [cue] (swap! worked-out inc) (effective-length cue))]
      (let [rt (b-ticks show-time/initial-runtime state 0.0 500.0)]
        (is (<= @worked-out 2) "on the first tick and for the index, not on each of 30")
        (testing "an edit moves the end at once"
          (let [short (assoc-in state [:chains :shows b-show :timeline/length] 0.5)
                run (get-in (b-ticks rt short 516.7 516.7) [:runs :r1])]
            (is (= [true 0.5] ((juxt :ended? :accumulated-beats) run)))))))))

(deftest a-show-with-nothing-recorded-has-no-replay-on-its-entry-test
  (testing "a show with nothing recorded has a plain entry"
    (let [K (shows/play-key b-show)
          state (b-state {} {K {:run :r1 :timeline? true :start-beat 0.0}})
          rt (b-ticks show-time/initial-runtime state 0.0 100.0)]
      (is (nil? (get-in rt [:replay K :index])))
      (is (= #{:cell :run :cue-chain :cue-timing} (set (keys (first (show-time/active-runs state rt)))))))))

(def ^:private look-item
  {:id :f1 :type :fx :fx/cell (tg/fk 0 1) :fx/beat-offset 0.0 :track-id :t :timeline/start 0.0 :timeline/duration 16.0
   :effects [{:id :e :effect-id :scale :enabled? true :params {:x-scale 1.2}}]})

(deftest a-new-run-clears-its-overrides-test
  (testing "a touch hands a playing show's look back until Re-Enable or a new run"
    (let [K (shows/play-key b-show)
          show (timeline {:items (conj (:items (timeline {})) look-item)})
          state (-> (b-state {} {K {:run :r1 :timeline? true :start-beat 0.0}})
                    (assoc-in [:chains :shows b-show] show))
          rt (b-ticks show-time/initial-runtime state 0.0 100.0)
          touched (b-ticks rt (assoc-in state [:playback :requests :look-touch] {:id :t1}) 116.7 116.7)]
      (is (= {} (get-in rt [:automation :overridden])))
      (is (= {K #{:look}} (get-in touched [:automation :overridden])))
      (is (= #{:look} (get-in (first (show-time/active-runs state touched)) [:replay :overridden])))
      (is (= {K #{:look}} (get-in (b-ticks touched (assoc-in state [:playback :requests :look-touch] {:id :t1}) 133.3 200.0)
                                  [:automation :overridden]))
          "kept, the request applied once")
      (testing "Re-Enable"
        (is (= {} (get-in (b-ticks touched (-> state
                                                (assoc-in [:playback :requests :look-touch] {:id :t1})
                                                (assoc-in [:playback :requests :re-enable] {:id :r1}))
                                   133.3 133.3)
                          [:automation :overridden]))))
      (testing "a new run at the key"
        (is (= {} (get-in (b-ticks touched (-> state
                                                (assoc-in [:playback :requests :look-touch] {:id :t1})
                                                (assoc-in [:playback :active-cues K] {:run :r2 :timeline? true :start-beat 0.0}))
                                   133.3 150.0)
                          [:automation :overridden]))))
      (testing "a show with nothing to hand back takes no override"
        (let [plain (b-state {} {K {:run :r1 :timeline? true :start-beat 0.0}})
              rt (b-ticks show-time/initial-runtime plain 0.0 100.0)]
          (is (= {} (get-in (b-ticks rt (assoc-in plain [:playback :requests :look-touch] {:id :t1}) 116.7 116.7)
                            [:automation :overridden]))))))))

(deftest stale-by-either-clock-test
  (let [snap {:at-ns 1000000000 :engine-inputs {:wall-ms 50000}}]
    (is (false? (show-time/stale? snap 1016000000 50016)) "16 ms on both clocks")
    (is (true? (show-time/stale? snap 1016000000 230016)) "a Mac asleep 3 min: nano time stopped, the wall clock didn't")
    (is (true? (show-time/stale? snap 1300000000 50300)) "a stalled clock, as before")
    (is (true? (show-time/stale? snap 1300000000 50016)) "the nano age alone")
    (is (false? (show-time/stale? snap 1016000000 48000)) "a wall clock stepped back counts as fresh")
    (is (false? (show-time/stale? snap 1016000000 50250)) "250 ms is not over STALE_MS")
    (is (true? (show-time/stale? snap 1016000000 50251))))
  (testing "no :wall-ms, or one that isn't a finite number: the nano age only"
    (doseq [inputs [{} {:wall-ms nil} {:wall-ms ##NaN} {:wall-ms "50000"}]]
      (is (false? (show-time/stale? {:at-ns 1000000000 :engine-inputs inputs} 1016000000 230016)) (pr-str inputs)))
    (is (false? (show-time/stale? {:at-ns 1000000000} 1016000000 230016)))))

(deftest woke-test
  (is (= 5000 show-time/WAKE_GAP_MS))
  (is (false? (show-time/woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 16000000 :wall-ms 16})) "a tick apart")
  (is (true? (show-time/woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 16000000 :wall-ms 192000})) "a Mac asleep: nano time stopped")
  (is (true? (show-time/woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 6000000000 :wall-ms 6000})) "both clocks ran: a sleep elsewhere, or a hang")
  (is (false? (show-time/woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 4900000000 :wall-ms 4900})) "under the gap")
  (is (true? (show-time/woke? {:nano-ns 0 :wall-ms 0} {:nano-ns 5000000000 :wall-ms 16})) "the gap itself")
  (is (false? (show-time/woke? {:nano-ns 0 :wall-ms 10000} {:nano-ns 16000000 :wall-ms 0})) "a wall clock stepped back")
  (is (false? (show-time/woke? nil {:nano-ns 0 :wall-ms 0})) "the first iteration"))

(defn- stm-speed-run [speed now-mss & {:keys [inputs]}]
  (init! {[0 0] (cond-> circle (some? speed) (assoc :speed speed))})
  (handle! {:event/type :grid/trigger-cell :col 0 :row 0})
  (reduce (fn [rt now-ms] (:runtime (show-time/step rt (state/get-raw-state) (inputs now-ms) now-ms)))
          (:runtime start)
          now-mss))

(defn- stm-ticks [seconds] (map #(* % tick-ms) (range (inc (* 60 seconds)))))

(deftest cue-speed-scales-its-clock-test
  (let [rt (stm-speed-run 2.0 (stm-ticks 1) :inputs (constantly nil))]
    (is (close? 4.0 (beats rt (tg/ck 0 0))) "1 s at 120 BPM, twice as fast: 4 beats")
    (is (close? 2000.0 (:accumulated-ms (run-of rt (tg/ck 0 0)))) "and its seconds too")
    (is (close? 2.0 (get-in rt [:global :accumulated-beats])) "the global clock as it was"))
  (doseq [[speed expected] [[0.25 0.5] [4.0 8.0] [0.1 0.5] [9.0 8.0] [1.0 2.0]]]
    (is (close? expected (beats (stm-speed-run speed (stm-ticks 1) :inputs (constantly nil)) (tg/ck 0 0)))
        (str "Speed " speed ", read in 0.25..4")))
  (is (= (show-time/cue-speed circle nil) 1.0) "a cue without one: 1"))

(deftest cue-speed-follows-a-knob-smoothly-test
  (let [knob {:type :midi :channel 1 :cc 22 :min 0.25 :max 4.0}
        cc (fn [now-ms] {:input-values {[:midi 0 22] (if (< now-ms 500.0) 0.0 0.5)}})]
    (is (close? 2.125 (show-time/cue-speed {:speed knob} {[:midi 0 22] 0.5})) "CC at 0.5: 0.25 + 0.5 x 3.75")
    (is (< (Math/abs (- 2.375 (beats (stm-speed-run knob (stm-ticks 1) :inputs cc) (tg/ck 0 0)))) 0.07)
        "a quarter speed for half a second, then 2.125 for the next: 0.25 + 2.125 beats")
    (let [per-tick (->> (range 1 61)
                        (map #(beats (stm-speed-run knob (stm-ticks (/ % 60)) :inputs cc) (tg/ck 0 0)))
                        (partition 2 1)
                        (map (fn [[a b]] (- b a))))]
      (is (every? #(<= 0.0 % (+ (/ 2.125 30.0) 1e-9)) per-tick)
          "turning it changes how fast the beats come from that tick on: no tick jumps"))))

(deftest a-timeline-cue-ignores-speed-test
  (init! {} {tl (assoc (timeline {}) :speed 3.0)})
  (handle! {:event/type :timeline/play :show-id tl :from 0.0})
  (is (close? 2.0 (beats (apply run-at (:runtime start) (stm-ticks 1)) TL)) "1 s at 120 BPM, as before"))

(deftest a-bad-speed-reads-as-one-test
  (doseq [bad [##NaN ##Inf ##-Inf "2" {:type :sine :min 1.0 :max 2.0} {:type :midi :cc 1 :min ##NaN :max 1.0}]]
    (is (= 1.0 (show-time/cue-speed {:speed bad} nil)) (pr-str bad)))
  (is (close? 2.0 (beats (stm-speed-run ##NaN (stm-ticks 1) :inputs (constantly nil)) (tg/ck 0 0)))))

(def ^:private cs-late {:id :late :type :preset :preset-id :circle :track-id :t :enabled? true :effects []
                        :timeline/start 8.0 :timeline/duration 56.0})

(defn- cs-play! [extra from]
  (init! {} {tl (timeline (merge {:items [cs-late] :timeline/length 64.0} extra))})
  (handle! {:event/type :timeline/play :show-id tl :from from})
  (run-at (:runtime start) 0.0))

(defn- cs-tempo! [bpm] (handle! {:event/type :timing/set-bpm :bpm bpm}))

(defn- cs-now [rt] (get-in rt [:global :last-frame-time]))

(defn- cs-on [rt ms]
  (let [t (cs-now rt)]
    (reduce #(run-at %1 (+ t (* 250.0 %2))) rt (range 1 (inc (long (/ ms 250.0)))))))

(defn- cs-ctx [rt]
  (let [cue (shows/show-at (state/get-raw-state) tl)
        timing (some #(when (= TL (:cell %)) (:cue-timing %)) (show-time/active-runs (state/get-raw-state) rt))]
    (cue-timing/get-cue-timing-context timing (playback/cue-bpm cue (get-in (state/get-raw-state) [:timing :bpm])))))

(defn- cs-clip
  ([rt] (cs-clip rt cs-late))
  ([rt clip]
   (let [ctx (cs-ctx rt)
         own (playback/clip-timing-ctx ctx clip (:bpm ctx))]
     (is (= (:time-ms own) (:accumulated-ms own)))
     [(:effective-beats own) (:time-ms own)])))

(defn- cs-close? [[beat ms] [beat' ms']]
  (and (close? beat beat') (close? ms ms')))

(deftest a-clips-seconds-keep-their-place-when-the-tempo-changes-test
  (testing "a tempo set mid-clip: the same place, then real time on"
    (let [rt (cs-on (cs-play! {} 0.0) 20000.0)
          _ (is (cs-close? [32.0 16000.0] (cs-clip rt)))
          _ (cs-tempo! 128.0)
          rt (run-at rt (cs-now rt))
          _ (is (cs-close? [32.0 16000.0] (cs-clip rt)))
          rt (cs-on rt 3750.0)]
      (is (cs-close? [40.0 19750.0] (cs-clip rt)) "beat 48: 8 beats at 128 later")))
  (testing "set before the clip starts: only the tempo it plays at counts"
    (let [rt (cs-on (cs-play! {} 0.0) 2000.0)
          _ (cs-tempo! 60.0)]
      (is (cs-close? [2.0 2000.0] (cs-clip (cs-on rt 6000.0))))))
  (testing "Link's nudges"
    (let [rt (cs-on (cs-play! {} 0.0) 20000.0)
          nudged (reduce (fn [rt bpm]
                           (state/swap-state! update-in [:backend :link] assoc :link-enabled? true :sync-enabled? true)
                           (handle! {:event/type :timing/link-bpm-changed :bpm bpm})
                           (is (= bpm (get-in (state/get-raw-state) [:timing :bpm])))
                           (cs-on rt 250.0))
                         rt
                         [120.1 119.9 120.0 121.0])]
      (is (close? 17000.0 (second (cs-clip nudged))) "a second later, a second on")))
  (testing "taps"
    (let [rt (cs-on (cs-play! {} 0.0) 20000.0)]
      (doseq [ms [0 400 800 1200]] (handle! {:event/type :timing/tap-tempo :input-time ms}))
      (is (close? 150.0 (get-in (state/get-raw-state) [:timing :bpm])))
      (is (cs-close? [32.0 16000.0] (cs-clip (run-at rt (cs-now rt)))))))
  (testing "a locked show: the global tempo is nothing to it, a new lock is a tempo change"
    (let [rt (cs-on (cs-play! {:timeline/tempo-bpm 100.0} 0.0) 6000.0)
          _ (cs-tempo! 60.0)
          rt (cs-on rt 500.0)
          _ (is (close? 1700.0 (second (cs-clip rt))) "10.83 beats in")
          _ (state/swap-state! assoc-in [:chains :shows tl :timeline/tempo-bpm] 200.0)]
      (is (close? 2200.0 (second (cs-clip (cs-on rt 500.0))))))))

(deftest a-clips-seconds-after-a-pause-a-seek-a-wrap-and-a-restart-test
  (testing "paused, the tempo changes: held, then real time on"
    (let [rt (cs-on (cs-play! {} 0.0) 20000.0)
          _ (handle! {:event/type :timeline/toggle-play :show-id tl})
          _ (cs-tempo! 60.0)
          rt (cs-on rt 5000.0)
          _ (is (cs-close? [32.0 16000.0] (cs-clip rt)))
          _ (handle! {:event/type :timeline/play :show-id tl})]
      (is (cs-close? [33.0 17000.0] (cs-clip (cs-on rt 1000.0))))))
  (testing "a seek: from its beats, at the tempo then"
    (let [rt (cs-on (cs-play! {} 0.0) 20000.0)
          _ (cs-tempo! 128.0)
          rt (cs-on rt 250.0)
          _ (handle! {:event/type :timeline/seek :show-id tl :beat 24.0})]
      (is (cs-close? [16.0 7500.0] (cs-clip (run-at rt (cs-now rt)))))))
  (testing "a seek while paused, then the tempo changes: held"
    (let [rt (cs-on (cs-play! {} 0.0) 5000.0)
          _ (handle! {:event/type :timeline/toggle-play :show-id tl})
          _ (handle! {:event/type :timeline/seek :show-id tl :beat 24.0})
          rt (cs-on rt 250.0)
          _ (cs-tempo! 60.0)
          rt (cs-on rt 250.0)]
      (is (cs-close? [16.0 8000.0] (cs-clip rt)))))
  (testing "a loop wrap: from its beats, at the tempo then"
    (let [rt (cs-on (cs-play! {:loop {:enabled? true :start 0.0 :duration 16.0}} 0.0) 6000.0)
          _ (cs-tempo! 60.0)]
      (is (cs-close? [2.0 2000.0] (cs-clip (cs-on rt 14000.0))))))
  (testing "a wrap to the middle of a clip"
    (let [rt (cs-on (cs-play! {:loop {:enabled? true :start 16.0 :duration 16.0}} 16.0) 2000.0)
          _ (cs-tempo! 60.0)
          rt (cs-on rt 11750.0)
          _ (is (cs-close? [23.75 (+ 6000.0 11750.0)] (cs-clip rt)))]
      (is (cs-close? [8.0 8000.0] (cs-clip (cs-on rt 250.0))))))
  (testing "Retrigger, then the show's own restart: from its top"
    (doseq [event [{:event/type :modulator/retrigger :domain :timeline-items :entity-key TL
                    :effect-instance-id (random-uuid) :param-key :amount}
                   {:event/type :transport/retrigger}]]
      (let [rt (cs-on (cs-play! {} 0.0) 6000.0)
            _ (cs-tempo! 60.0)
            rt (cs-on rt 250.0)
            _ (handle! event)
            rt (run-at rt (cs-now rt))]
        (is (cs-close? [0.0 0.0] (cs-clip (cs-on rt 8000.0))) (:event/type event))
        (is (cs-close? [2.0 2000.0] (cs-clip (cs-on rt 10000.0))) (:event/type event)))))
  (testing "a paused show made shorter: from its new end's beats"
    (let [rt (cs-on (cs-play! {} 0.0) 5000.0)
          _ (cs-tempo! 60.0)
          rt (cs-on rt 10000.0)
          _ (handle! {:event/type :timeline/toggle-play :show-id tl})
          _ (handle! {:event/type :timeline/apply-op :show-id tl :op {:op :set-length :beats 9.0}})
          rt (cs-on rt 250.0)]
      (is (cs-close? [1.0 1000.0] (cs-clip rt)))))
  (testing "a clip moved or trimmed while it plays: the time since its new first beat"
    (let [rt (cs-on (cs-play! {} 0.0) 6000.0)
          _ (cs-tempo! 60.0)
          rt (cs-on rt 4000.0)]
      (is (cs-close? [6.0 5000.0] (cs-clip rt (assoc cs-late :timeline/start 10.0))))
      (is (cs-close? [10.0 7000.0] (cs-clip rt (assoc cs-late :timeline/offset 2.0)))))))

(deftest a-chased-clips-seconds-are-its-beats-at-the-shows-tempo-test
  (doseq [lock [120.0 nil]]
    (init! {} {tl (assoc follower :items [cs-late] :timeline/tempo-bpm lock)})
    (let [at (fn [rt now-ms seconds] (:runtime (step rt now-ms (running (+ 3600.0 seconds)))))
          rt (at (:runtime start) 0.0 10.0)]
      (is (cs-close? [12.0 6000.0] (cs-clip rt)))
      (is (cs-close? [2.0 1000.0] (cs-clip (at rt 20.0 5.0))) "a jump back")
      (cs-tempo! 60.0)
      (is (cs-close? (if lock [2.0 1000.0] [1.0 1000.0]) (cs-clip (at rt 40.0 (if lock 5.0 9.0))))
          "the position is the timecode's, set each tick"))))

(deftest a-shows-look-keeps-its-seconds-when-the-tempo-changes-test
  (let [look (fn [rt] ((juxt :effective-beats :accumulated-ms :time-ms) (replay/look-ctx (cs-ctx rt) 4.0)))
        near? (fn [expected actual] (every? true? (map close? expected actual)))
        rt (cs-on (cs-play! {} 0.0) 4000.0)
        _ (is (near? [12.0 6000.0 6000.0] (look rt)))
        _ (cs-tempo! 60.0)
        rt (run-at rt (cs-now rt))
        _ (is (near? [12.0 6000.0 6000.0] (look rt)))
        rt (cs-on rt 1000.0)
        _ (is (near? [13.0 7000.0 7000.0] (look rt)))
        _ (handle! {:event/type :timeline/seek :show-id tl :beat 2.0})]
    (is (near? [6.0 6000.0 6000.0] (look (run-at rt (cs-now rt)))) "a seek: from its beats")))

(deftest a-shows-beats-and-steady-seconds-are-as-its-beats-say-bit-for-bit-test
  (let [rt (cs-play! {} 0.0)
        steady (reduce #(run-at %1 (* tick-ms %2)) rt (range 1 700))
        b (beats steady TL)]
    (is (= [(- b 8.0) (* (- b 8.0) 500.0)] (cs-clip steady)) "one tempo: its beats at it")
    (let [tempos (cycle [120.0 97.3 128.0 128.0 60.1])
          walked (reduce (fn [[rt sum] [i bpm]]
                           (cs-tempo! bpm)
                           (let [t (* tick-ms i)]
                             [(run-at rt t) (+ sum (* (- t (cs-now rt)) (/ bpm 60000.0)))]))
                         [rt 0.0]
                         (map vector (range 1 900) tempos))]
      (is (= (second walked) (beats (first walked) TL)) "however the tempo moves, the beats are the ticks' sum")
      (is (close? (:accumulated-ms (run-of (first walked) TL))
                  (second (cs-clip (first walked) (assoc cs-late :timeline/start 0.0))))
          "and a clip from the top has played as long as the show"))))
