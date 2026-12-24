(ns laser-show.timeline.recording-test
  "laser-show.timeline.recording: the log the
   event side writes, the stamps, the passes and their takes. The world is
   the starter cues and vibes with a bed for each vibe, and a show with
   a 32-beat intro, a Performance folder with HIT (#{:hit}) and VIBE
   (#{:vibe :blackout}), both armed."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.timeline.model :as model]
[laser-show.timeline.takes :as takes]
            [laser-show.timeline.param-recording :as param-recording]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.recording-capture :as recording-capture]
            [laser-show.timeline.recording-takes :as recording-takes]))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005e1")
(def ^:private t-intro #uuid "00000000-0000-4000-8000-0000000000f0")
(def ^:private f-perf #uuid "00000000-0000-4000-8000-0000000000f9")
(def ^:private t-hit #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private t-vibe #uuid "00000000-0000-4000-8000-0000000000a2")

(def ^:private shape
  {:items [{:type :preset :preset-id :circle :enabled? true}]})

(def ^:private show
  {:name "S1" :editor-type :timeline
   :tracks [{:id t-intro :type :track :name "Intro"}
            {:id f-perf :type :group :name "Performance"
             :items [{:id t-hit :type :track :name "HIT" :record {:input #{:hit}}}
                     {:id t-vibe :type :track :name "VIBE" :record {:input #{:vibe :blackout}}}]}]
   :items [{:id #uuid "00000000-0000-4000-8000-000000000a00" :type :preset :preset-id :circle :enabled? true
            :track-id t-intro :timeline/start 0.0 :timeline/duration 32.0}]})

(defn- a-fresh-world
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
      (tg/with-cue [0 1] (assoc shape :name "Pad"))
      (tg/with-cue [1 1] (assoc shape :name "Wash"))
      (tg/assoc-cue-in [2 0] [:target] :auto/left)
      (assoc-in [:grid :column-targets 0] :auto/right)
      (assoc-in [:config :vibes :library :vibe-1 :bed] (tg/ck 0 1))
      (assoc-in [:config :vibes :library :vibe-2 :bed] (tg/ck 1 1))
      (assoc-in [:chains :shows s1] (model/normalize-timeline-cue show))
      (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
      (assoc-in [:recording :armed s1] #{t-hit t-vibe})))

(defn- a-run
  [state event t]
  (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
        s (or (:state effects) state)]
    (if-let [d (:dispatch effects)]
      (a-run s d t)
      s)))

(defn- a-world
  []
  (a-run (a-fresh-world) {:event/type :vibe/select :vibe :vibe-1} 99000))

(defn- a-recording
  ([world] (a-recording world 100000))
  ([world t]
   (:state (recording/start-plan world s1 {:beats 63.4 :running? false :now-ms t} {:input-time t}))))

(defn- a-log [state] (get-in state [:recording :log]))

(defn- kinds [state] (mapv (juxt :seq :kind) (a-log state)))

(defn- a-press [state role t] (a-run state {:event/type :vibe/press :role role :input-time t} t))
(defn- a-release [state role t] (a-run state {:event/type :vibe/release :role role :input-time t} t))

(deftest hit-press-logs-press-and-voice-test
  (let [s (a-press (a-recording (a-world)) :hit 100550)
        [press start] (a-log s)
        cell (:cell start)
        slot (tg/->slot cell)]
    (is (= [[3 :press] [4 :voice-start]] (kinds s)))
    (is (= {:seq 3 :t 100550 :kind :press :role :hit :src :input :vibe :vibe-1} press))
    (is (= {:seq 4 :t 100550 :kind :voice-start :voice :hit :role :hit :mode :decay :vibe :vibe-1 :cause 3}
           (select-keys start [:seq :t :kind :voice :role :mode :vibe :cause])))
    (is (identical? (get-in s (tg/cue-path s cell)) (:cue start)) "the cue, a reference")
    (is (= (if (= [2 0] slot) :auto/left (if (zero? (first slot)) :auto/right :all)) (:target start))
        "its resolved target: its own, else its column's, else :all")
    (is (= cell (get-in s [:recording :session :live (:run start)])) "the session's open voices")
    (testing "without a session the press goes to Capture's always-on log (R2), and the session is still none"
      (let [w (a-world)
            s (a-press w :hit 100550)]
        (is (= [[1 :vibe-change] [2 :voice-start] [3 :press] [4 :voice-start]] (kinds s)))
        (is (nil? (recording/session s)))))))

(deftest tap-then-decay-end-logs-voice-end-test
  (let [s (-> (a-recording (a-world)) (a-press :hit 100550) (a-release :hit 100610))
        {:keys [cell run]} (get-in s [:vibe-runtime :voices :hit])
        s (a-run s {:event/type :show-clock/cue-ended :cell cell :run run
                    :position-ids {:restart nil :seek nil}} 101068)]
    (is (= [[3 :press] [4 :voice-start] [5 :release] [6 :voice-end]] (kinds s)))
    (is (= {:seq 6 :t 101068 :kind :voice-end :run run} (last (a-log s))))
    (is (not (contains? (get-in s [:recording :session :live]) run)))))

(deftest vibe-tap-logs-change-and-beds-test
  (let [s (-> (a-world)
              (a-recording)
              (a-run {:event/type :vibe/press :role :vibe :src :pad} 101300)
              (a-run {:event/type :vibe/release :role :vibe :src :pad} 101400))
        [change end start] (a-log s)]
    (is (= {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad} (select-keys change [:kind :to :from :src :pulse?])))
    (is (= :voice-end (:kind end)) "the old bed")
    (is (= {:kind :voice-start :voice :bed :role :vibe :cell (tg/ck 1 1) :cause (:seq change)}
           (select-keys start [:kind :voice :role :cell :cause])))
    (is (= 101400 (:t change)) "a VIBE key's press makes no entry; its change does")))

(deftest solo-flash-ducks-and-restores-test
  (let [s (-> (a-world)
              (a-recording)
              (a-press :flash 100000)
              (a-release :flash 100500))
        ks (map :kind (a-log s))]
    (is (= [:press :voice-end :voice-start :release :voice-end :voice-start] ks)
        "the flash ducks the bed, and its release starts it again")
    (is (= :flash (:role (nth (a-log s) 2))))
    (is (= [:bed :vibe] ((juxt :voice :role) (last (a-log s)))))
    (is (= (:seq (nth (a-log s) 3)) (:cause (last (a-log s)))) "the bed's return is the release's")))

(declare c-world c-record c-for c-event c-stop passes spans-close?)

(deftest blackout-keeps-the-pass-test
  (let [s (-> (a-world)
              (a-recording)
              (a-press :blackout 102300))]
    (is (nil? (get-in s [:recording :session :stop])) "BLACKOUT doesn't end the session")
    (is (= [:blackout] (map :kind (a-log s))) "the bed is held with the transport: no voice ends")
    (is (true? (:on? (first (a-log s)))))
    (is (false? (get-in s [:playback :playing?])) "dark at once")
    (is (= :all (get-in s [:playback :requests :restart :keep])) "its restart resets no clock")
    (testing "a second press, or a release, in the dark adds nothing"
      (is (= [:blackout] (map :kind (a-log (-> s (a-press :blackout 103300) (a-release :blackout 104300)))))))
    (let [played (a-run s {:event/type :transport/play} 104300)]
      (testing "Play ends the dark"
        (is (= [:blackout :blackout] (map :kind (a-log played))))
        (is (false? (:on? (second (a-log played)))))
        (is (nil? (get-in played [:recording :session :stop])) "and ends no session")))
    (testing "a HIT after it ends the dark too, and the session goes on"
      (let [hit (a-press s :hit 104300)]
        (is (= [:blackout :press :blackout :voice-start] (take 4 (map :kind (a-log hit)))))
        (is (nil? (get-in hit [:recording :session :stop])))))
    (testing "the transport's Stop in the dark ends the session"
      (is (= :stop (get-in (a-run s {:event/type :transport/stop} 102900) [:recording :session :stop :why]))))
    (testing "and its pass holds the dark, the bed playing on under it"
      (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 1000)
                  (c-event {:event/type :vibe/press :role :blackout})
                  (c-for 1000) (c-event {:event/type :transport/play}) (c-for 1000) c-stop (c-for 400))
            cue (get-in w [:state :chains :shows s1])
            lane (filter #(and (= t-vibe (:track-id %)) (:take-id %)) (:items cue))
            [d] (filter #(= :blackout (:type %)) lane)]
        (is (spans-close? [[1 [8.0 14.0] :stop false]] (passes w)) (pr-str (passes w)))
        (is (< (Math/abs (- 10.0 (:timeline/start d))) 0.05))
        (is (< (Math/abs (- 2.0 (:timeline/duration d))) 0.05) "the show counted on undrawn: no clock reset")
        (is (some #(and (= :group (:type %)) (< (:timeline/start %) 10.0) (< 12.0 (+ (:timeline/start %) (:timeline/duration %)))) lane)
            "the bed's clip runs through the dark")))))

(deftest blackout-across-a-loop-wrap-test
  (let [w (-> (c-world (assoc-in (a-world) [:chains :shows s1 :loop] {:enabled? true :start 16.0 :duration 8.0}))
              (c-record 16.0) (c-for 3000)
              (c-event {:event/type :vibe/press :role :blackout}) (c-for 2000)
              (c-event {:event/type :transport/play}) (c-for 500) c-stop (c-for 400))
        cue (get-in w [:state :chains :shows s1])
        darks (sort-by (juxt (comp :pass :recorded) :timeline/start)
                       (filter #(and (= :blackout (:type %)) (:take-id %)) (:items cue)))]
    (is (spans-close? [[1 [16.0 24.0] :wrap true] [2 [16.0 19.0] :stop false]] (passes w)) (pr-str (passes w)))
    (is (= 2 (count darks)) (pr-str (map (juxt :timeline/start :timeline/duration) darks)))
    (let [[a b] darks]
      (is (< (Math/abs (- 22.0 (:timeline/start a))) 0.05))
      (is (< (Math/abs (- 24.0 (+ (:timeline/start a) (:timeline/duration a)))) 1e-9) "cut at the wrap")
      (is (= 16.0 (:timeline/start b)) "and on from the next pass's start")
      (is (< (Math/abs (- 18.0 (+ (:timeline/start b) (:timeline/duration b)))) 0.05)))))

(deftest vibe-change-pulse-test
  (testing "a VIBE tap's change pulses, the session's first too (:from nil)"
    (let [s (-> (a-recording (a-fresh-world))
                (a-run {:event/type :vibe/press :role :vibe} 101000)
                (a-run {:event/type :vibe/release :role :vibe} 101050))
          change (first (filter #(= :vibe-change (:kind %)) (a-log s)))]
      (is (= {:to :vibe-2 :from nil} (select-keys change [:to :from]))
          "no vibe current: VIBE goes from the first of :order's (current-id) to the next")
      (is (not (contains? change :pulse?)))))
  (testing "the vibe a HIT press makes current pulses nothing live"
    (let [s (a-press (a-recording (a-fresh-world)) :hit 100500)
          vc (first (filter #(= :vibe-change (:kind %)) (a-log s)))]
      (is (= [:vibe-1 nil false] ((juxt :to :from :pulse?) vc)))))
  (testing "a select during E-STOP pulses nothing"
    (let [dark (-> (a-world) (a-recording) (a-press :estop 100000))
          s (a-run dark {:event/type :vibe/select :vibe :vibe-2} 100500)]
      (is (= :vibe-2 (get-in s [:vibe-runtime :current])))
      (is (= (get-in dark [:playback :pulses :vibe]) (get-in s [:playback :pulses :vibe]))))))

(defn- look-cause-world
  []
  (-> (a-fresh-world)
      (tg/with-fx [0 3] {:name "Scale" :items [{:effect-id :scale}] :active? false})
      (tg/with-fx [1 3] {:name "Hue" :items [{:effect-id :hue-shift}] :active? false})
      (tg/with-fx [2 3] {:name "Strobe" :items [{:effect-id :intensity}] :active? false})
      (tg/with-fx [3 3] {:name "Spin" :items [{:effect-id :rotation}] :active? false})
      (assoc-in [:config :vibes :library :vibe-1 :fx] [(tg/fk 1 3)])
      (assoc-in [:config :vibes :library :vibe-1 :flash :fx] [(tg/fk 2 3)])
      (assoc-in [:config :vibes :library :vibe-2 :fx] [(tg/fk 0 3)])
      (assoc-in [:chains :shows s1 :tracks 1 :items 1 :record :input] #{:vibe :fx})))

(defn- look-logged
  [state event t]
  (let [new (drop (count (a-log state)) (a-log (a-run state event t)))
        by-seq (into {} (map (juxt :seq identity)) new)]
    (vec (for [e new :when (#{:fx-on :fx-off} (:kind e))]
           [(:kind e) (:cell e) (:by e) (:vibe e) (:vibe-name e)
            (if (= (:cause e) (:seq e)) :self (:kind (by-seq (:cause e))))]))))

(deftest look-set-changes-logged-test
  (let [w (a-run (look-cause-world) {:event/type :vibe/select :vibe :vibe-1} 99000)
        rec (a-recording w)
        flash-held (a-press rec :flash 100500)]
    (testing "the look set when Record starts, each cell with its chain then"
      (is (= {(tg/fk 1 3) {:by :set :chain (get-in w (tg/fx-path w [1 3])) :label "D2" :vibe :vibe-1 :vibe-name "Shapes"}}
             (get-in rec [:recording :session :look]))))
    (testing "what switches a look cell on or off, each entry naming the vibe the event left current"
      (doseq [[cause state event expected]
              [["HIT, which makes the first vibe current" (a-recording (look-cause-world))
                {:event/type :vibe/press :role :hit :input-time 100500}
                [[:fx-on (tg/fk 1 3) :set :vibe-1 "Shapes" :press]]]
               ["FLASH held" rec {:event/type :vibe/press :role :flash :input-time 100500}
                [[:fx-on (tg/fk 2 3) :flash :vibe-1 "Shapes" :press]]]
               ["FLASH let go" flash-held {:event/type :vibe/release :role :flash :input-time 100700}
                [[:fx-off (tg/fk 2 3) nil :vibe-1 "Shapes" :release]]]
               ["VIBE" (a-run rec {:event/type :vibe/press :role :vibe} 101950) {:event/type :vibe/release :role :vibe}
                [[:fx-off (tg/fk 1 3) nil :vibe-2 "Lines" :vibe-change] [:fx-on (tg/fk 0 3) :set :vibe-2 "Lines" :vibe-change]]]
               ["select" rec {:event/type :vibe/select :vibe :vibe-2}
                [[:fx-off (tg/fk 1 3) nil :vibe-2 "Lines" :vibe-change] [:fx-on (tg/fk 0 3) :set :vibe-2 "Lines" :vibe-change]]]
               ["auto-advance" (update rec :vibe-runtime assoc :rotation :armed :auto? true)
                {:event/type :vibe/advance :reason :flash :from :vibe-1}
                [[:fx-off (tg/fk 1 3) nil :vibe-2 "Lines" :vibe-change] [:fx-on (tg/fk 0 3) :set :vibe-2 "Lines" :vibe-change]]]
               ["release-all" flash-held {:event/type :vibe/release-all}
                [[:fx-off (tg/fk 2 3) nil :vibe-1 "Shapes" :release]]]
               ["the watchdog" flash-held
                {:event/type :vibe/release :role :flash :reason :watchdog :pulse (get-in flash-held [:playback :pulses :flash :id])}
                [[:fx-off (tg/fk 2 3) nil :vibe-1 "Shapes" :release]]]
               ["reconcile, after an edit of the vibe's FX set" rec {:event/type :vibe/toggle-fx :vibe :vibe-1 :slot :fx :cell (tg/fk 3 3)}
                [[:fx-on (tg/fk 3 3) :set :vibe-1 "Shapes" :self]]]
               [":effects/toggle-cell off" rec {:event/type :effects/toggle-cell :col 1 :row 3}
                [[:fx-off (tg/fk 1 3) nil :vibe-1 "Shapes" :self]]]
               [":effects/toggle-cell on again" (a-run rec {:event/type :effects/toggle-cell :col 1 :row 3} 101000)
                {:event/type :effects/toggle-cell :col 1 :row 3}
                [[:fx-on (tg/fk 1 3) :set :vibe-1 "Shapes" :self]]]
               ["BLACKOUT, which holds the look" rec {:event/type :vibe/press :role :blackout} []]
               ["Play after BLACKOUT" (a-press rec :blackout 100000) {:event/type :transport/play} []]
               ["E-STOP" rec {:event/type :vibe/press :role :estop}
                [[:fx-off (tg/fk 1 3) nil :vibe-1 "Shapes" :self]]]]]
        (is (= expected (look-logged state event 102000)) cause))))
  (testing "without a route that takes :fx, no look entries"
    (let [s (-> (a-recording (a-run (assoc-in (a-fresh-world) [:config :vibes :library :vibe-2 :fx] [(tg/fk 0 3)])
                                    {:event/type :vibe/select :vibe :vibe-1} 99000))
                (a-run {:event/type :vibe/press :role :vibe} 101000)
                (a-run {:event/type :vibe/release :role :vibe} 101050))]
      (is (not-any? #(#{:fx-on :fx-off} (:kind %)) (a-log s))))))

(defn- a-rec
  []
  {:session :rec-1 :current 1 :passes {1 {:start 8.0 :start-ms 52300.0 :anchors [[52300.0 8.0 0.002]]}}})

(deftest stamp-examples-test
  (let [o 48000.0
        at (fn [rec t now] (recording/stamp rec t o now))]
    (is (= {:beat 8.5 :pass 1} (at (a-rec) 100550 52566.7)))
    (is (< (Math/abs (- 8.52 (:beat (at (a-rec) 100560 52566.7)))) 1e-9))
    (is (< (Math/abs (- 8.0333 (:beat (at (a-rec) (- 100566.7 400) 52566.7)))) 1e-4) "dated at most 250 ms back")
    (is (< (Math/abs (- 8.5334 (:beat (at (a-rec) (+ 100566.7 5) 52566.7)))) 1e-4) "never ahead")
    (testing "at a wrap: the closing pass, then rule 4"
      (let [rec (-> (a-rec)
                    (assoc-in [:passes 1] {:start 8.0 :start-ms 52300.0 :end 16.0 :end-ms 56300.0 :closing? true
                                           :anchors [[52300.0 8.0 0.002]]})
                    (assoc-in [:passes 2] {:start 8.0 :start-ms 56300.0 :anchors [[56300.0 8.0 0.002]]})
                    (assoc :current 2 :closed-ms [[52300.0 56300.0]]))]
        (is (< (Math/abs (- 15.99 (:beat (at rec 104295 56300.0)))) 1e-9))
        (is (= 1 (:pass (at rec 104295 56300.0))))
        (is (= {:beat 8.0 :pass 2} (at (update-in rec [:passes 1] dissoc :closing?) 104295 56316.7))
            "reported at an earlier tick: the open pass's start")))
    (testing "a tempo change re-anchors"
      (let [rec (assoc-in (a-rec) [:passes 1 :anchors] [[52300.0 8.0 0.002] [53000.0 9.4 (/ 128.0 60000.0)]])]
        (is (< (Math/abs (- 10.4667 (:beat (at rec 101500 53516.7)))) 1e-4))))
    (is (= {:beat nil :pass nil} (at (assoc (a-rec) :current nil :passes {}) 99900 51916.7)) "the count-in")))

(def ^:private rec-1 #uuid "00000000-0000-4000-8000-0000000000e1")

(defn- entry [seq t m]
  (merge {:seq seq :t t} m))

(defn- section-7-2
  []
  (let [w (a-world)
        bed0 (recording/voice-entry w :bed {:cell (tg/ck 0 1) :run :r0})
        hit (-> (recording/voice-entry w :hit {:cell (tg/ck 2 0) :run :r1 :mode :decay}) (assoc :vibe :vibe-1 :vibe-name "Shapes"))
        bed2 (assoc (recording/voice-entry w :bed {:cell (tg/ck 1 1) :run :r2}) :vibe :vibe-2 :vibe-name "Lines")
        bed3 (assoc bed2 :run :r3)
        sess {:id rec-1 :show-id s1 :key [:show s1] :mode :replace
              :routes {:hit #{t-hit} :vibe #{t-vibe} :blackout #{t-vibe}}
              :open {:r0 (assoc bed0 :vibe :vibe-1 :vibe-name "Shapes")} :open-press {} :dark? false :next-pass 1}
        log [(entry 1 100550 {:kind :press :role :hit :src :input :vibe :vibe-1})
             (entry 2 100550 (assoc hit :kind :voice-start :cause 1))
             (entry 3 100610 {:kind :release :role :hit})
             (entry 4 101068 {:kind :voice-end :run :r1})
             (entry 5 101400 {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad})
             (entry 6 101400 {:kind :voice-end :run :r0})
             (entry 7 101400 (assoc bed2 :kind :voice-start :cause 5))
             (entry 8 102300 {:kind :blackout :on? true})
             (entry 9 102300 {:kind :voice-end :run :r2})
             (entry 10 103300 {:kind :blackout :on? false})
             (entry 11 103300 (assoc bed3 :kind :voice-start :cause 10))]
        report {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 1
                :span [8.0 16.0] :loop? false :ended :stop :last? true
                :stamps {1 8.5 2 8.5 3 8.62 4 9.536 5 10.2 6 10.2 7 10.2 8 12.0 9 12.0 10 14.0 11 14.0}
                :offsets {:r0 37.25} :beat-offset 56.0 :samples {}}]
    {:world (-> w (assoc-in [:recording :session] sess) (assoc-in [:recording :log] log))
     :sess sess :log log :report report}))

(defn- timing [item] [(:type item) (:timeline/start item) (:timeline/duration item)])

(deftest pass-takes-two-tracks-test
  (let [{:keys [sess log report]} (section-7-2)
        {:keys [by-role carry]} (recording-takes/pass-takes sess log report)
        [v1 p1] (sort-by :type (:hit by-role))
        vibe (sort-by :timeline/start (:vibe by-role))
        [b1 b2 c1 b3] (sort-by (juxt :timeline/start :type) vibe)
        [d1] (:blackout by-role)]
    (is (= [:group 8.5] [(:type v1) (:timeline/start v1)]))
    (is (close? 1.036 (:timeline/duration v1)) "durations to 1e-9: 9.536 − 8.5")
    (is (= "Shapes · A3" (:name v1)) "an unnamed cell is named as the grid names it, u/cell-label")
    (is (= :auto/left (:target v1)))
    (is (= {:role :hit :voice :hit :cell (tg/ck 2 0) :vibe :vibe-1 :session rec-1 :pass 1 :allow-audience? false} (:recorded v1)))
    (is (= [:press 8.5] [(:type p1) (:timeline/start p1)]))
    (is (close? 0.12 (:timeline/duration p1)))
    (is (= {:src :input :vibe :vibe-1} (:press p1)))
    (is (= {:session rec-1 :pass 1} (:recorded p1)))
    (is (= [:group 8.0 37.25 :auto/right "Shapes · Pad"] [(:type b1) (:timeline/start b1) (:timeline/offset b1) (:target b1) (:name b1)])
        "open at the pass's start, its offset the report's")
    (is (close? 2.2 (:timeline/duration b1)))
    (is (= [:press 10.2 0.0625 {:to :vibe-2 :from :vibe-1 :src :pad}] [(:type c1) (:timeline/start c1) (:timeline/duration c1) (:press c1)]))
    (is (= [:group 10.2 :all "Lines · Wash"] [(:type b2) (:timeline/start b2) (:target b2) (:name b2)]))
    (is (close? 1.8 (:timeline/duration b2)) "BLACKOUT stopped it at 12.0")
    (is (= [:blackout 12.0 2.0] (timing d1)))
    (is (= {:session rec-1 :pass 1} (:recorded d1)))
    (is (= [:group 14.0 2.0] (timing b3)) "back at the release, cut at the Stop")
    (is (= {:open [:r3] :dark? false} {:open (keys (:open carry)) :dark? (:dark? carry)}) "the bed still open")
    (testing "written: one take each, named alike, copies on the main lane, one label"
      (let [{:keys [world]} (section-7-2)
            {:keys [state label quantize]} (recording-takes/write-pass world report)
            cue (get-in state [:chains :shows s1])
            track (fn [id] (model/find-track (:tracks cue) id))]
        (is (= "Record Take 1" label))
        (is (nil? quantize) "Record Quantization off")
        (is (= [["Take 1" [[8.0 16.0]] {:session rec-1 :pass 1 :ended :stop}]]
               (mapv (juxt :name :spans :recorded) (:takes (track t-hit)))
               (mapv (juxt :name :spans :recorded) (:takes (track t-vibe)))))
        (is (true? (:takes-shown? (track t-hit))))
        (is (= 2 (count (filter #(and (= t-hit (:track-id %)) (:take-id %)) (:items cue)))))
        (is (= 2 (count (filter #(and (= t-hit (:track-id %)) (:take/source %)) (:items cue)))))
        (is (= 5 (count (filter #(and (= t-vibe (:track-id %)) (:take/source %)) (:items cue)))))
        (is (= 32.0 (model/effective-length cue)) "16.0 < 32: the length stays")
        (is (nil? (get-in state [:recording :session])) "the last pass: the session goes")
        (is (empty? (get-in state [:recording :log])))
        (is (nil? (recording-takes/write-pass state report)) "handled again: nothing")))))

(deftest pass-takes-make-fx-items-test
  (testing "the look's cells become :fx items, from their switch-on's stamp to their switch-off's, or the pass's end"
    (let [chain (fn [name effect-id] {:name name :active? true :items [{:id (keyword name) :effect-id effect-id :enabled? true :params {}}]})
          sess {:id rec-1 :show-id s1 :key [:show s1] :mode :replace :routes {:fx #{t-vibe}}
                :open {} :open-press {} :dark? false :next-pass 1
                :look {[0 3] {:by :set :chain (chain "Punch" :scale) :vibe :vibe-1 :vibe-name "Shapes"}}}
          log [(entry 1 101400 {:kind :vibe-change :to :vibe-2 :from :vibe-1 :src :pad})
               (entry 2 101400 {:kind :fx-off :cell [0 3] :vibe :vibe-2 :vibe-name "Lines" :cause 1})
               (entry 3 101400 {:kind :fx-on :cell [1 3] :by :set :chain (chain "Hue" :hue-shift) :vibe :vibe-2 :vibe-name "Lines" :cause 1})
               (entry 4 102300 {:kind :press :role :flash :src :pad :vibe :vibe-2})
               (entry 5 102300 {:kind :fx-on :cell [2 1] :by :flash :chain (chain "Strobe" :intensity) :vibe :vibe-2 :vibe-name "Lines" :cause 4})
               (entry 6 102800 {:kind :release :role :flash})
               (entry 7 102800 {:kind :fx-off :cell [2 1] :vibe :vibe-2 :vibe-name "Lines" :cause 6})]
          report {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 1 :span [8.0 16.0] :ended :wrap
                  :stamps {1 10.2 2 10.2 3 10.25 4 12.0 5 12.0 6 13.0 7 13.0} :offsets {} :beat-offset 56.0 :samples {}}
          {:keys [by-role carry]} (recording-takes/pass-takes sess log report)
          fx (:fx by-role)]
      (is (= [["Shapes · Punch" [0 3] 8.0 :set :vibe-1] ["Lines · Hue" [1 3] 10.2 :set :vibe-2] ["Lines · Strobe" [2 1] 12.0 :flash :vibe-2]]
             (mapv (juxt :name :fx/cell :timeline/start (comp :by :recorded) (comp :vibe :recorded)) fx))
          "on at its cause's stamp: the vibe change's 10.2, not its own 10.25")
      (is (every? true? (map close? [2.2 5.8 1.0] (map :timeline/duration fx))))
      (is (every? #(and (= 56.0 (:fx/beat-offset %)) (= {:session rec-1 :pass 1} (select-keys (:recorded %) [:session :pass]))) fx))
      (is (= #{[1 3]} (set (keys (:look carry)))) "the look still on carries into the next pass")
      (testing "written onto the track that takes :fx"
        (let [w (-> (a-world)
                    (assoc-in [:chains :shows s1 :tracks 1 :items 1 :record :input] #{:fx})
                    (assoc-in [:recording :session] (assoc sess :next-pass 1))
                    (assoc-in [:recording :log] log))
              cue (get-in (:state (recording-takes/write-pass w report)) [:chains :shows s1])]
          (is (= 3 (count (filter #(and (= :fx (:type %)) (= t-vibe (:track-id %)) (:take/source %)) (:items cue))))
              "the main lane's copies"))))))

(deftest pass-takes-make-automation-items-test
  (testing "a pass's fader samples become :automation items, one per fader that moved, written on its track"
    (let [sess {:id rec-1 :show-id s1 :key [:show s1] :mode :replace :routes {:fader-1 #{t-vibe} :fader-2 #{t-vibe}}
                :open {} :open-press {} :dark? false :next-pass 1}
          report {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 1 :span [8.0 16.0] :ended :wrap
                  :stamps {} :offsets {} :beat-offset 0.0
                  :samples {:slider-1 [[8.0 1.0] [9.0 0.5] [16.0 0.5]] :slider-2 [[8.0 0.3] [16.0 0.3]]}}
          {:keys [by-role]} (recording-takes/pass-takes sess [] report)
          [a] (:fader-1 by-role)]
      (is (nil? (:fader-2 by-role)) "fader 2 never moved: no item")
      (is (= {:type :automation :slot :slider-1 :timeline/start 8.0 :timeline/duration 8.0 :recorded {:session rec-1 :pass 1}
              :points [[0.0 1.0] [1.0 0.5] [8.0 0.5]]}
             (select-keys a [:type :slot :timeline/start :timeline/duration :recorded :points])))
      (let [w (-> (a-world)
                  (assoc-in [:chains :shows s1 :tracks 1 :items 1 :record :input] #{:fader-1 :fader-2})
                  (assoc-in [:recording :session] sess)
                  (assoc-in [:recording :log] []))
            cue (get-in (:state (recording-takes/write-pass w report)) [:chains :shows s1])]
        (is (= 1 (count (filter #(and (= :automation (:type %)) (= t-vibe (:track-id %)) (:take/source %)) (:items cue))))
            "the main lane's copy")))))

(deftest record-quantization-keeps-groups-test
  (let [{:keys [world report]} (section-7-2)
        world (assoc-in world [:recording :session :quantize] 0.25)
        {:keys [state quantize]} (recording-takes/write-pass world report)
        cue (model/apply-op (get-in state [:chains :shows s1]) quantize)
        at (fn [pred] (sort (map :timeline/start (filter pred (:items cue)))))
        vibe-lane? #(and (= t-vibe (:track-id %)) (:take-id %))]
    (is (= "Record Quantization" (model/op-label quantize)) "its own step")
    (is (= {:span [8.0 16.0] :loop? false} (:pass quantize)))
    (is (= [8.0 10.25 10.25 12.0 14.0] (at vibe-lane?)) "the change and the bed it started move together")
    (is (= [8.5 8.5] (at #(and (= t-hit (:track-id %)) (:take-id %)))) "8.5 is on the 1/16 grid")
    (is (= (at vibe-lane?) (at #(and (= t-vibe (:track-id %)) (:take/source %)))) "and their copies")))

(deftest takes-reuse-only-when-they-line-up-test
  (let [{:keys [world report]} (section-7-2)
        report (assoc report :last? false :ended :jump :span [8.0 12.0]
                      :stamps (select-keys (:stamps report) [1 2 3 4 5 6 7 8 9]))
        one (:state (recording-takes/write-pass world report))
        names (fn [state t] (mapv :name (:takes (model/find-track (get-in state [:chains :shows s1 :tracks]) t))))]
    (is (= ["Take 1"] (names one t-hit) (names one t-vibe)))
    (testing "the next pass starts at 4, before both: new takes, one name"
      (let [r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [4.0 6.0]
                :ended :stop :last? true :stamps {} :offsets {}}
            two (:state (recording-takes/write-pass one r2))]
        (is (= ["Take 1" "Take 2"] (names two t-vibe)) "the open bed recorded on VIBE")
        (is (= ["Take 1"] (names two t-hit)) "nothing on HIT: no take")))
    (let [r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [20.0 24.0]
              :ended :stop :last? true :stamps {} :offsets {}}
          busy (fn [state] (-> state
                               (assoc-in [:recording :session :open-press] {:hit {:src :input}})
                               (assoc-in [:recording :session :open] {:r9 (recording/voice-entry state :bed {:cell (tg/ck 1 1) :run :r9})})))]
      (testing "both tracks' takes came from pass 1 and end before 20: the pass reuses them"
        (let [two (:state (recording-takes/write-pass (busy one) r2))]
          (is (= ["Take 1"] (names two t-hit) (names two t-vibe)))
          (is (= [[8.0 12.0] [20.0 24.0]] (:spans (first (:takes (model/find-track (get-in two [:chains :shows s1 :tracks]) t-vibe))))))))
      (testing "one track's take reusable and the other's not (VIBE's deleted): new ones for both, one name"
        (let [vibe-take (:id (first (:takes (model/find-track (get-in one [:chains :shows s1 :tracks]) t-vibe))))
              hand (update-in one [:chains :shows s1] model/apply-op {:op :delete-take :track-id t-vibe :take-id vibe-take})
              two (:state (recording-takes/write-pass (busy hand) r2))]
          (is (= ["Take 2"] (names two t-vibe)))
          (is (= ["Take 1" "Take 2"] (names two t-hit))))))))

(deftest open-voice-offset-test
  (let [{:keys [sess log report]} (section-7-2)
        b1 (first (sort-by :timeline/start (:vibe (:by-role (recording-takes/pass-takes sess log (assoc report :offsets {:r0 8.346}))))))]
    (is (= 8.346 (:timeline/offset b1)) "accumulated plus phase offset (review probe 2): its own beats at the start")))

(deftest voice-cut-continues-next-pass-test
  (let [{:keys [world report]} (section-7-2)
        r1 (assoc report :last? false :ended :wrap :span [8.0 9.0] :stamps {1 8.5 2 8.5 3 8.62})
        s (:state (recording-takes/write-pass world r1))
        open (get-in s [:recording :session :open])
        r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [8.0 16.0] :ended :stop :last? true
            :stamps (select-keys (:stamps report) [4]) :offsets {:r1 0.5 :r0 38.25}}
        {:keys [by-role]} (recording-takes/pass-takes (get-in s [:recording :session]) (get-in s [:recording :log]) (assoc r2 :stamps {4 8.536}))]
    (is (= #{:r0 :r1} (set (keys open))) "the bed and the HIT still open at the wrap")
    (let [[clip & more] (filter #(= :group (:type %)) (:hit by-role))]
      (is (nil? more))
      (is (= [8.0 0.5] ((juxt :timeline/start :timeline/offset) clip)) "the HIT goes on from the next pass's start, its offset that pass's")
      (is (close? 0.536 (:timeline/duration clip))))
    (is (= 2 (get-in s [:recording :session :next-pass])))))

(deftest held-press-continues-test
  (let [{:keys [world report]} (section-7-2)
        r1 (assoc report :last? false :ended :wrap :span [8.0 8.55] :stamps {1 8.5 2 8.5})
        s (:state (recording-takes/write-pass world r1))
        p (first (filter #(= :press (:type %)) (:items (get-in s [:chains :shows s1]))))
        r2 {:event/type :recording/pass-ended :session rec-1 :show-id s1 :pass 2 :span [8.0 16.0] :ended :stop :last? true
            :stamps {3 8.07} :offsets {}}
        {:keys [by-role]} (recording-takes/pass-takes (get-in s [:recording :session]) (get-in s [:recording :log]) r2)
        cont (first (filter #(= :press (:type %)) (:hit by-role)))]
    (is (= [8.5 takes/min-clip-length] ((juxt :timeline/start :timeline/duration) p)) "cut at the pass's end, at least 1/16")
    (is (= {:hit {:src :input :vibe :vibe-1}} (get-in s [:recording :session :open-press])))
    (is (= [8.0 {:continued? true :src :input} {:session rec-1 :pass 2}]
           ((juxt :timeline/start :press :recorded) cont)))
    (is (close? 0.07 (:timeline/duration cont)))))

(deftest silent-track-gets-no-take-test
  (let [{:keys [world report]} (section-7-2)
        world (assoc-in world [:recording :session :open] {})
        r (assoc report :stamps {1 8.5 2 8.5 3 8.62 4 9.536})
        cue (get-in (:state (recording-takes/write-pass world r)) [:chains :shows s1])]
    (is (seq (:takes (model/find-track (:tracks cue) t-hit))))
    (is (nil? (:takes (model/find-track (:tracks cue) t-vibe))) "nothing played on VIBE: left alone")))

(deftest deleted-track-drops-its-role-test
  (let [{:keys [world report]} (section-7-2)
        world (update-in world [:chains :shows s1] model/apply-op {:op :delete-tracks :track-ids [t-hit]})
        {:keys [state notice]} (recording-takes/write-pass world report)
        cue (get-in state [:chains :shows s1])]
    (is (= "Recorded nothing for HIT: its track is gone." notice))
    (is (seq (:takes (model/find-track (:tracks cue) t-vibe))) "VIBE still records")))

(deftest a-pass-notice-names-the-gone-track-and-the-skipped-cues-test
  (testing "a pass that drops a role and skips a cue says both"
    (let [{:keys [world report]} (section-7-2)
          world (-> world
                    (update-in [:chains :shows s1] model/apply-op {:op :delete-tracks :track-ids [t-hit]})
                    (assoc-in [:recording :log 6 :cue] (assoc shape :reroutes [{:effect-id :reroute :enabled? true :params {:table {}}}])))
          {:keys [notice]} (recording-takes/write-pass world report)]
      (is (= (str "Recorded nothing for HIT: its track is gone. "
                  "1 cue couldn't be copied (steps, a Reroute or a timeline); its presses are kept.")
             notice)))))

(deftest voice-clip-moves-nested-windows-test
  (let [c #uuid "00000000-0000-4000-8000-0000000000cc"
        cue {:items [{:type :group :id #uuid "00000000-0000-4000-8000-0000000000cb" :items [{:type :preset :preset-id :circle :id c
                                                     :timeline/start 1.0 :timeline/duration 2.0}]}]}
        clip (recording-takes/voice-clip {:cue cue :cell [0 0] :role :hit :voice :hit :target :all} 10.0 14.0 3.0 {:session :s :pass 1})
        child (get-in clip [:items 0 :items 0])]
    (is (= 8.0 (:timeline/start child)) "its window moved to the clip's origin, 10 − 3 + 1 (D5)")
    (is (not= c (:id child)) "a deep copy")
    (is (= 3.0 (:timeline/offset clip)))))

(deftest reroute-and-timeline-voices-make-no-clip-test
  (let [base {:cell [0 0] :role :hit :voice :hit :target :all}]
    (is (nil? (recording-takes/voice-clip (assoc base :cue (assoc shape :reroutes [{:effect-id :reroute :enabled? true :params {:table {}}}]))
                                    1.0 2.0 0.0 {})))
    (is (nil? (recording-takes/voice-clip (assoc base :cue {:editor-type :timeline :items [] :tracks []}) 1.0 2.0 0.0 {})))
    (is (nil? (recording-takes/voice-clip (assoc base :cue (assoc shape :target-steps {:rows [:auto/left] :steps [[:auto/left] []]}))
                                    1.0 2.0 0.0 {}))
        "a cue with target steps: a clip has one fixed target (Q8)")
    (is (some? (recording-takes/voice-clip (assoc base :cue (assoc shape :target-steps "x")) 1.0 2.0 0.0 {}))
        "steps that aren't a map are no steps: the cue copies")
    (is (some? (recording-takes/voice-clip (assoc base :cue (assoc shape :reroutes [{:effect-id :reroute :enabled? false :params {:table {}}}]))
                                     1.0 2.0 0.0 {})))
    (testing "the press is kept, and the notice counts the cue"
      (let [{:keys [world report]} (section-7-2)
            world (assoc-in world [:recording :log 1 :cue] (assoc shape :reroutes [{:effect-id :reroute :enabled? true :params {:table {}}}]))
            {:keys [state notice]} (recording-takes/write-pass world (assoc report :stamps (select-keys (:stamps report) [1 2 3 4])))
            hit-lane (filter #(and (= t-hit (:track-id %)) (:take-id %)) (:items (get-in state [:chains :shows s1])))]
        (is (= [:press] (map :type hit-lane)))
        (is (re-find #"^1 cue couldn't be copied" notice))))))

(def ^:private o-ms
  1.0e6)

(def ^:private tick-ms (/ 1000.0 60))

(defn- apply-report [[state labels] report]
  (case (:event/type report)
    :recording/pass-ended (if-let [{written :state :keys [label]} (recording-takes/write-pass state report)]
                            [written (cond-> labels label (conj label))]
                            [state labels])
    :recording/session-ended [(recording/end-session state report) labels]
    [state labels]))

(defn- c-tick
  [{:keys [state rt now] :as w}]
  (let [now (+ (double now) tick-ms)
        {:keys [runtime reports]} (show-time/step rt state {:wall-ms (+ now o-ms) :live state :faders (:faders w)} now)
        mine (filter #(#{:recording/pass-ended :recording/session-ended} (:event/type %)) reports)
        [state labels] (reduce apply-report [state (:labels w [])] mine)]
    (assoc w :state state :labels labels :rt runtime :now now
           :reports (into (:reports w []) mine))))

(defn- c-for [w ms] (nth (iterate c-tick w) (long (Math/round (/ (double ms) tick-ms)))))

(defn- c-event [w event] (update w :state a-run event (+ (:now w) o-ms)))

(defn- c-world
  [state]
  (c-tick {:state state :rt show-time/initial-runtime :now 0.0}))

(defn- c-record
  [w cursor]
  (let [state (-> (:state w)
                  (assoc-in [:ui :timeline-editor s1 :cursor-beat] cursor)
                  (update :playback update :active-cues dissoc [:show s1]))]
    (assoc w :state (:state (recording/start-plan state s1 {:beats 0.0 :running? false :now-ms (+ (:now w) o-ms)}
                                                  {:input-time (+ (:now w) o-ms)})))))

(defn- c-stop [w] (update w :state recording/stop-session {} (+ (:now w) o-ms)))

(defn- c-record-now
  [w running?]
  (assoc w :state (:state (recording/start-plan (:state w) s1
                                                {:beats (show-time/global-beats (:rt w)) :running? running?
                                                 :now-ms (+ (:now w) o-ms) :runs (:runs (:rt w))}
                                                {:input-time (+ (:now w) o-ms)}))))

(defn- passes [w] (mapv (juxt :pass :span :ended :loop?) (filter #(= :recording/pass-ended (:event/type %)) (:reports w))))

(defn- spans-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [[n [s e] ended lp] [n' [s' e'] ended' lp']]
                            (and (= n n') (= ended ended') (= lp lp')
                                 (< (Math/abs (- s s')) 0.05) (< (Math/abs (- e e')) 0.05)))
                          expected actual))))

(deftest pass-boundaries-test
  (testing "no loop: Record from 8.0, Stop 2 s later"
    (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 2000) c-stop (c-for 400))]
      (is (spans-close? [[1 [8.0 12.0] :stop false]] (passes w)) (pr-str (passes w)))
      (is (nil? (get-in w [:state :recording :session])) "the last pass written, the session goes")
      (is (nil? (:recording (:rt w))) "and the clock forgets it")))
  (testing "a loop [16 24), cursor at 18: two wraps, then Stop at 19"
    (let [w (-> (c-world (assoc-in (a-world) [:chains :shows s1 :loop] {:enabled? true :start 16.0 :duration 8.0}))
                (c-record 18.0) (c-for 9500) c-stop (c-for 400))]
      (is (spans-close? [[1 [18.0 24.0] :wrap false] [2 [16.0 24.0] :wrap true] [3 [16.0 19.0] :stop false]] (passes w))
          (pr-str (passes w)))
      (is (= 3 (count (filter #(= :recording/pass-ended (:event/type %)) (:reports w)))) "each pass written once")))
  (testing "a seek is a jump"
    (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 2000)
                (c-event {:event/type :timeline/seek :show-id s1 :beat 4.0}) (c-for 1000) c-stop (c-for 400))]
      (is (spans-close? [[1 [8.0 12.0] :jump false] [2 [4.0 6.0] :stop false]] (passes w)) (pr-str (passes w)))))
  (testing "a loop switched on under the playhead is a jump (review probe 3)"
    (let [w (-> (c-world (a-world)) (c-record 28.0) (c-for 1000)
                (c-event {:event/type :timeline/apply-op :show-id s1 :op {:op :set-loop :enabled? true :start 16.0 :duration 8.0}})
                (c-for 1500) c-stop (c-for 400))
          [[_ [_ e1] ended1] [_ [s2] ended2 lp2] [_ _ _ lp3]] (passes w)]
      (is (= [:jump :wrap false false] [ended1 ended2 lp2 lp3]) (pr-str (passes w)))
      (is (< (Math/abs (- 30.0 e1)) 0.05))
      (is (< 22.0 s2 22.1) "the clock wrapped it into the loop: 22.03")))
  (testing "no loop, Punch on, brace [16 24); Record from 8.0: [16 24] :punch-out, then nothing until Stop ends the session"
    (let [w (-> (c-world (-> (a-world)
                             (assoc-in [:chains :shows s1 :loop] {:enabled? false :start 16.0 :duration 8.0})
                             (assoc-in [:recording :settings :punch?] true)))
                (c-record 8.0) (c-for 10000))]
      (is (spans-close? [[1 [16.0 24.0] :punch-out false]] (passes w)) (pr-str (passes w)))
      (is (some? (get-in w [:state :recording :session])) "the session waits for Stop")
      (let [w (-> w c-stop (c-for 400))]
        (is (= 1 (count (passes w))) "no pass after the punch-out")
        (is (= [false] (map :count-in? (filter #(= :recording/session-ended (:event/type %)) (:reports w))))
            "Stop ends the session")
        (is (nil? (get-in w [:state :recording :session]))))))
  (testing "the loop [16 24) on, Punch on, cursor at 18: each cycle a :wrap pass from the brace's start"
    (let [w (-> (c-world (-> (a-world)
                             (assoc-in [:chains :shows s1 :loop] {:enabled? true :start 16.0 :duration 8.0})
                             (assoc-in [:recording :settings :punch?] true)))
                (c-record 18.0) (c-for 9500) c-stop (c-for 400))]
      (is (spans-close? [[1 [16.0 24.0] :wrap true] [2 [16.0 24.0] :wrap true] [3 [16.0 19.0] :stop false]] (passes w))
          (pr-str (passes w)))))
  (let [punch-world #(c-world (-> (a-world)
                                  (assoc-in [:chains :shows s1 :loop] {:enabled? false :start 16.0 :duration 8.0})
                                  (assoc-in [:recording :settings :punch?] true)
                                  (assoc-in [:ui :timeline-editor s1 :cursor-beat] %)))
        play #(c-event % {:event/type :timeline/play :show-id s1})]
    (testing "Punch, the loop off: Record while playing before the brace waits for it"
      (let [w (-> (punch-world 8.0) play (c-for 1000) (c-record-now false) (c-for 8000))]
        (is (spans-close? [[1 [16.0 24.0] :punch-out false]] (passes w)) (pr-str (passes w)))))
    (testing "Record while playing inside the brace records from there"
      (let [w (-> (punch-world 16.0) play (c-for 1000) (c-record-now false) (c-for 4000))]
        (is (spans-close? [[1 [18.0 24.0] :punch-out false]] (passes w)) (pr-str (passes w)))))
    (testing "a count-in into the brace: the show starts on the bar line after it, the pass at the brace"
      (let [w (-> (punch-world 8.0) (update :state assoc-in [:recording :settings :count-in] 1) (c-record-now true))
            G (get-in w [:state :recording :session :start :at-global-beat])
            w (c-for w 14000)]
        (is (number? G) "it counts in")
        (is (spans-close? [[1 [16.0 24.0] :punch-out false]] (passes w)) (pr-str (passes w)))))
    (testing "the loop switched on mid-pass: the pass wraps at the brace, each cycle a pass"
      (let [w (-> (punch-world 8.0) (c-record 8.0) (c-for 6000)
                  (c-event {:event/type :timeline/toggle-loop :show-id s1}) (c-for 7000) c-stop (c-for 400))]
        (is (spans-close? [[1 [16.0 24.0] :wrap false] [2 [16.0 24.0] :wrap true] [3 [16.0 18.0] :stop false]] (passes w))
            (pr-str (passes w)))))
    (testing "a seek in a Punch session (the reviewer's A3): the pass after the jump opens at the brace, never at the seek's 10"
      (let [w (-> (punch-world 16.0) (c-record 16.0) (c-for 2000)
                  (c-event {:event/type :timeline/seek :show-id s1 :beat 10.0}) (c-for 8000))]
        (is (spans-close? [[1 [16.0 20.0] :jump false] [2 [16.0 24.0] :punch-out false]] (passes w)) (pr-str (passes w)))))
    (testing "a seek back after the punch-out arms it again: the next pass opens at the brace"
      (let [w (-> (punch-world 8.0) (c-record 8.0) (c-for 9000)
                  (c-event {:event/type :timeline/seek :show-id s1 :beat 12.0}) (c-for 7000))]
        (is (spans-close? [[1 [16.0 24.0] :punch-out false] [2 [16.0 24.0] :punch-out false]] (passes w)) (pr-str (passes w)))))
    (testing "Stop after the show passed the brace's end but before the tick that sees it: the pass punches out at the brace's end, as that tick would have, not at Stop's beat past it"
      (let [pos #(get-in % [:rt :runs (get-in % [:state :playback :active-cues [:show s1] :run]) :accumulated-beats])
            end (+ 16.0 7.99)
            w (-> (punch-world 8.0) (update :state assoc-in [:chains :shows s1 :loop :duration] 7.99) (c-record 8.0))
            w (last (take-while #(< (double (or (pos %) 0.0)) end) (iterate c-tick w)))
            gap (/ (- end (double (pos w))) (/ 120.0 60000.0))
            w (-> (update w :state recording/stop-session {} (+ (:now w) o-ms (/ (+ gap tick-ms) 2.0))) (c-for 400))
            [[_ [_ e] ended]] (passes w)]
        (is (< 4.0 gap (- tick-ms 4.0)) "Stop lands well between the brace's end and the next tick")
        (is (= :punch-out ended) (pr-str (passes w)))
        (is (< (Math/abs (- (double e) end)) 1e-9) (pr-str (passes w)))
        (is (= 1 (count (passes w))))
        (is (nil? (get-in w [:state :recording :session])) "and Stop ends the session")))
    (testing "the loop on, Stop after the show passed the loop's end but before the tick that wraps it (RECORD_FUZZ seed 127): the pass ends at the loop's end, never past the brace"
      (let [pos #(get-in % [:rt :runs (get-in % [:state :playback :active-cues [:show s1] :run]) :accumulated-beats])
            end (+ 16.0 7.99)
            w (-> (punch-world 16.0)
                  (update :state assoc-in [:chains :shows s1 :loop] {:enabled? true :start 16.0 :duration 7.99})
                  (c-record 16.0))
            w (some (fn [[a b]] (when (< (double (or (pos b) 0.0)) (double (or (pos a) 0.0))) a))
                    (partition 2 1 (take 1000 (iterate c-tick w))))
            gap (/ (- end (double (pos w))) (/ 120.0 60000.0))
            w (-> (update w :state recording/stop-session {} (+ (:now w) o-ms (/ (+ gap tick-ms) 2.0))) (c-for 400))
            [[_ [s e] ended]] (passes w)]
        (is (< 4.0 gap (- tick-ms 4.0)) "Stop lands well between the loop's end and the next tick")
        (is (= [16.0 :stop] [s ended]) (pr-str (passes w)))
        (is (< (Math/abs (- (double e) end)) 1e-9) (pr-str (passes w)))
        (is (= 1 (count (passes w))))
        (is (nil? (get-in w [:state :recording :session])) "and Stop ends the session")))
    (testing "a brace behind the cursor, a zero-length one, or none: Record refuses (start-plan, recording-handlers-test)"
      (doseq [[cursor brace] [[30.0 {:enabled? false :start 16.0 :duration 8.0}]
                              [8.0 {:enabled? false :start 16.0 :duration 0.0}]
                              [8.0 nil]]]
        (let [state (-> (a-world)
                        (assoc-in [:chains :shows s1 :loop] brace)
                        (assoc-in [:recording :settings :punch?] true)
                        (assoc-in [:ui :timeline-editor s1 :cursor-beat] cursor))]
          (is (string? (:refusal (recording/start-plan state s1 {:beats 0.0 :running? false :now-ms 0.0} {})))
              (pr-str [cursor brace]))))))
  (testing "Stop before the pass opens (a count-in): no pass, the session ends"
    (let [w (-> (c-world (a-world))
                (update :state assoc-in [:recording :settings :count-in] 1)
                (as-> w (assoc w :state (:state (recording/start-plan (:state w) s1 {:beats 63.4 :running? true :now-ms (+ (:now w) o-ms)}
                                                                      {:input-time (+ (:now w) o-ms)}))))
                (c-for 200) c-stop (c-for 400))]
      (is (empty? (passes w)))
      (is (= [true] (map :count-in? (filter #(= :recording/session-ended (:event/type %)) (:reports w)))))
      (is (nil? (get-in w [:state :recording :session])))
      (is (nil? (get-in w [:state :playback :active-cues [:show s1]])) "nothing starts at G"))))

(deftest report-resent-until-written-test
  (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 1000) c-stop)
        state (:state w)
        reports-at (fn [rt now] (second (recording/clock-step (:recording rt) state rt {:wall-ms (+ now o-ms) :now-ms now :bpm 120.0})))
        at (fn [rec dt] (recording/clock-step rec state (:rt w) {:wall-ms (+ (:now w) o-ms dt) :now-ms (+ (:now w) dt) :bpm 120.0}))
        [rec0 held] (at (:recording (:rt w)) 16.7)
        [rec1 [r1]] (at rec0 300.0)
        [_ [r2]] (at rec1 316.7)]
    (is (empty? held) "held max-age-ms after the pass closes, for inputs dated back into it")
    (is (= :recording/pass-ended (:event/type r1)))
    (is (identical? r1 r2) "the same object, tick after tick")
    (is (empty? (second (recording/clock-step rec1 (update-in state [:recording :written] (fnil conj #{}) [(:session r1) 1])
                                              (:rt w) {:wall-ms 0 :now-ms (:now w) :bpm 120.0})))
        "dropped once [:recording :written] has it")
    (is (empty? (second (recording/clock-step rec1 (assoc-in state [:recording :session] nil) (:rt w) {:wall-ms 0 :now-ms 0.0 :bpm 120.0})))
        "a session gone: no runtime, no reports")
    (is (some? (reports-at (:rt w) (:now w))))))

(deftest a-quiet-tick-keeps-the-recording-runtime-test
  (testing "a tick with no boundary, no new entry and no sample changes the recording runtime only by its observation of the show (:last)"
    (let [[w1 w2] (rest (iterate c-tick (-> (c-world (a-world)) (c-record 8.0) (c-for 1000))))
          rec1 (:recording (:rt w1))
          rec2 (:recording (:rt w2))]
      (is (some? (:current rec2)) "a pass open")
      (is (not= (:last rec1) (:last rec2)) "the show moved")
      (is (= #{:last} (set (remove #(identical? (get rec1 %) (get rec2 %)) (keys rec2)))))))
  (testing "the same with fader 1 recorded and still: its one sample, then nothing new"
    (let [[w1 w2] (rest (iterate c-tick (-> (c-world (assoc-in (a-world) [:chains :shows s1 :tracks 1 :items 0 :record :input] #{:hit :fader-1}))
                                            (c-record 8.0) (c-for 1000))))
          rec1 (:recording (:rt w1))
          rec2 (:recording (:rt w2))]
      (is (= 1 (count (get-in rec2 [:passes (:current rec2) :samples :slider-1]))))
      (is (= #{:last} (set (remove #(identical? (get rec1 %) (get rec2 %)) (keys rec2)))))))
  (testing "an unwritten report and the list of them are the same objects from tick to tick"
    (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 1000))
          state (:state w)
          run (get-in state [:playback :active-cues [:show s1] :run])
          report {:event/type :recording/pass-ended :session (get-in state [:recording :session :id]) :pass 7 :stamps {}}
          at (fn [rec i]
               (recording/clock-step rec state (update-in (:rt w) [:runs run :accumulated-beats] + (* 0.002 tick-ms i))
                                     {:wall-ms (+ (:now w) (* tick-ms i) o-ms) :now-ms (+ (:now w) (* tick-ms i)) :bpm 120.0}))
          [rec1 reports1] (at (assoc-in (:recording (:rt w)) [:reports 7] report) 1)
          [rec2 reports2] (at rec1 2)]
      (is (= [report] reports1))
      (is (identical? reports1 reports2))
      (is (identical? (:reports rec1) (:reports rec2))))))

(deftest chase-episode-change-is-no-boundary-test
  (let [K [:show s1]
        state (-> (a-world)
                  (assoc-in [:chains :shows s1 :timeline/chase] :djlink)
                  (assoc-in [:recording :session] {:id :rec-1 :show-id s1 :key K :chased? true :routes {:hit #{t-hit}}
                                                   :mode :replace :start {:mode :waiting} :seq0 1}))
        at (fn [rec pos chase-id now]
             (recording/clock-step rec state {:chase {K {:accumulated-beats pos :chase-id chase-id}}}
                                   {:wall-ms (+ now o-ms) :now-ms now :bpm 128.0}))
        r 0.0021333333
        [rec] (at nil 8.0 [:doc K 0] 0.0)
        [rec] (at rec (+ 8.0 (* r 16.7)) [:doc K 0] 16.7)
        [rec reports] (at rec (+ 8.0 (* r 33.4)) [:doc K 1] 33.4)]
    (is (= 1 (:current rec)) "the pass written gave the show a new chase version: no boundary")
    (is (empty? reports))
    (let [[rec] (at rec 40.0 [:doc K 1] 50.1)
          [_ reports] (at rec (+ 40.0 (* r 300.0)) [:doc K 1] 350.1)]
      (is (= :jump (get-in rec [:passes 1 :ended])) "a deck's jump back is one")
      (is (= 2 (:current rec)))
      (is (= [[1 :jump]] (map (juxt :pass :ended) reports)) "reported max-age-ms later"))
    (let [[rec'] (recording/clock-step rec state {:chase {}} {:wall-ms (+ 50.1 o-ms) :now-ms 50.1 :bpm 128.0})]
      (is (= :paused (get-in rec' [:passes 1 :ended])) "the deck stopped playing it"))))

(deftest a-chased-show-ignores-punch-test
  (testing "the reviewer's two cases: Punch on and a brace the loop left, on a show the CDJs drive; its deck decides, as before Punch read a brace with the loop off"
    (let [K [:show s1]
          base (-> (a-world)
                   (assoc-in [:chains :shows s1 :timeline/chase] :djlink)
                   (assoc-in [:recording :settings :punch?] true))
          plan (fn [state] (:state (recording/start-plan state s1 {:beats 0.0 :running? false :now-ms 0.0} {})))
          r 0.0021333333
          deck (fn [state from n]
                 (reduce (fn [[rec _] i]
                           (let [now (* 16.7 i)]
                             (recording/clock-step rec state {:chase {K {:accumulated-beats (+ from (* r now)) :chase-id [:doc K 0]}}}
                                                   {:wall-ms (+ now o-ms) :now-ms now :bpm 128.0})))
                         [nil []]
                         (range n)))]
      (testing "a brace [0 8) and the deck at 32: one pass from 32 that stays open"
        (let [state (plan (assoc-in base [:chains :shows s1 :loop] {:enabled? false :start 0.0 :duration 8.0}))
              [rec reports] (deck state 32.0 60)]
          (is (nil? (get-in state [:recording :session :punch])))
          (is (= 1 (:current rec)))
          (is (= 32.0 (get-in rec [:passes 1 :start])))
          (is (empty? reports) "no :punch-out")))
      (testing "a brace [16 24) and the deck playing from 8 through it: the pass goes on past 24"
        (let [state (plan (assoc-in base [:chains :shows s1 :loop] {:enabled? false :start 16.0 :duration 8.0}))
              [rec reports] (deck state 8.0 600)]
          (is (= 1 (:current rec)) "still the first pass, past 24")
          (is (< 28.0 (double (get-in rec [:last :pos]))))
          (is (empty? reports)))))))

(deftest beat-offset-at-pass-start-test
  (let [w (-> (c-world (a-world)) (c-for 1000) (c-record 8.0) (c-for 500))
        p (get-in w [:rt :recording :passes 1])]
    (is (< (Math/abs (- (:beat-offset p) (- (get-in w [:rt :global :effective-beats]) (* 0.002 (- (:now w) (:start-ms p))) 8.0))) 1e-6)
        "the global clock's beats less the show's at the start")
    (testing "open-voice-offset: the bed's own beats at the start, accumulated plus phase offset"
      (let [run (get-in w [:state :vibe-runtime :voices :bed :run])
            timing (get-in w [:rt :runs run])]
        (is (< (Math/abs (- (get-in p [:offsets run])
                            (- (+ (:accumulated-beats timing) (:phase-offset timing)) (* 0.002 (- (:now w) (:start-ms p))))))
               1e-3))))))

(deftest record-with-only-automation-arm-test
  (let [bare (assoc-in (a-world) [:recording :armed s1] #{})]
    (is (= "Arm a track or turn on Automation Arm to record (Record ▸ Add performance tracks)."
           (:refusal (recording/start-plan bare s1 {:beats 63.4 :running? false :now-ms 100000} {:input-time 100000})))
        "nothing armed and the arm off: nothing to record")
    (let [sess (get-in (recording/start-plan (assoc-in bare [:recording :settings :automation-arm?] true) s1
                                             {:beats 63.4 :running? false :now-ms 100000} {:input-time 100000})
                       [:state :recording :session])]
      (is (some? sess) "with Automation Arm on, Record records automation only, as Ableton does with no track armed")
      (is (= {} (:routes sess)) "it adds no route"))))

(deftest fader-samples-test
  (let [w0 (-> (c-world (-> (a-world)
                            (tg/with-fx [0 3] {:items [] :active? false})
                            (assoc-in [:chains :shows s1 :tracks 1 :items 0 :record :input] #{:hit :fader-1 :fader-2})))
               (c-record 8.0))
        w0 (assoc-in w0 [:state :recording :session :master-cell] (tg/fk 0 3))
        step (fn [w faders] (let [now (+ (:now w) tick-ms)
                                  {:keys [runtime reports]} (show-time/step (:rt w) (:state w) {:wall-ms (+ now o-ms) :faders faders} now)]
                              (-> (assoc w :rt runtime :now now)
                                  (update :passes-ended (fnil into []) (filter #(= :recording/pass-ended (:event/type %))) reports))))
        w (reduce step w0 (concat (repeat 10 {:slider-1 0.2 :slider-2 0.5}) (repeat 10 {:slider-1 0.2 :slider-2 0.7})))
        samples (get-in w [:rt :recording :passes 1 :samples])]
    (is (= [1.0] (map second (:slider-1 samples))) "slot 1 samples 1.0 while the Master is off, and a still fader once")
    (is (= [0.5 0.7] (map second (:slider-2 samples))))
    (is (nil? (get-in w [:state :recording :samples])) "nothing in app state")
    (testing "the pass closed: each slot ends with its last value at the span's end, a still one with its first and last only"
      (let [w (reduce step (c-stop w) (repeat 20 {:slider-1 0.2 :slider-2 0.7}))
            {[_ end] :span ended-samples :samples} (first (:passes-ended w))]
        (is (number? end) "the pass was reported")
        (is (= [[1.0 1.0] end] [(map second (:slider-1 ended-samples)) (first (last (:slider-1 ended-samples)))]))
        (is (= [[0.5 0.7 0.7] end] [(map second (:slider-2 ended-samples)) (first (last (:slider-2 ended-samples)))]))))))

(def ^:private e-hue #uuid "00000000-0000-4000-8000-0000000004e7")
(def ^:private g-press #uuid "00000000-0000-4000-8000-0000000004d1")

(defn- arm-world
  [armed]
  (-> (a-world)
      (assoc-in [:chains :shows s1 :tracks 0 :effects] [{:id e-hue :effect-id :set-hue :enabled? true :params {:hue 0.0}}])
      (assoc-in [:recording :armed s1] armed)
      (assoc-in [:recording :settings :automation-arm?] true)))

(defn- c-hue [w v]
  (-> w
      (assoc-in [:state :chains :shows s1 :tracks 0 :effects 0 :params :hue] v)
      (update :state param-recording/mark-hand-moves e-hue [:hue] (get-in w [:state :history :transaction :gesture-id]))))

(defn- c-press [w g]
  (assoc-in w [:state :history :transaction] (when g {:gesture-id g})))

(defn- hue-curves [w]
  (filter #(= {:effect e-hue :key :hue} (:param %)) (get-in w [:state :chains :shows s1 :items])))

(defn- touched-world
  [armed]
  (-> (c-world (arm-world armed)) (c-record 8.0) (c-for 500)
      (c-press g-press) (c-hue 90.0) (c-for 250) (c-hue 180.0) (c-for 250)
      (c-press nil) (c-for 500) c-stop (c-for 400)))

(deftest write-pass-writes-param-curves-test
  (let [w (touched-world #{})
        [curve :as curves] (hue-curves w)
        show (get-in w [:state :chains :shows s1])
        track (some #(when (= (:track-id curve) (:id %)) %) (:tracks show))]
    (is (= 1 (count curves)) "a curve for the touched Hue")
    (is (uuid? (:id curve)))
    (is (= {:effect e-hue :key :hue} (:curve-of track)) "on a curve track of its own")
    (is (= [0.0 0.0] (first (:points curve))) "from the value before the touch")
    (let [[[b0 v0] [b1 v1] :as pts] (rest (:points curve))]
      (is (< 8.9 b0 9.1) "the touch began half a second in, at beat 9")
      (is (= b0 b1) "a jump there")
      (is (= [0.0 0.25] [v0 v1]))
      (is (= 0.5 (second (last pts))) "and holds the value left after it")
      (is (< 9.9 (first (last pts)) 10.1) "the release, a beat later"))
    (is (= ["Record Automation"] (:labels w)) "one step, no take")
    (is (every? empty? (map :takes (rest (tree-seq #(= :group (:type %)) :items {:type :group :items (:tracks show)})))))))

(deftest automation-arm-quiets-nothing-and-lays-no-take-test
  (let [w (-> (c-world (arm-world #{})) (c-record 8.0) (c-for 500))
        before (get-in (arm-world #{}) [:chains :shows s1 :items 0])]
    (is (= {} (get-in w [:state :recording :session :routes])) "no route")
    (is (= :replace (get-in w [:state :recording :session :mode])) "Overdub off")
    (is (empty? (:tracks (recording/open-pass-quiet (:state w) (:recording (:rt w))))) "the pass quiets no track")
    (let [w (-> w (c-press g-press) (c-hue 90.0) (c-for 250) (c-press nil) (c-for 250) c-stop (c-for 400))
          show (get-in w [:state :chains :shows s1])]
      (is (= before (some #(when (= (:id before) (:id %)) %) (:items show))) "the intro's clip plays on, untaken")
      (is (not-any? :take-id (:items show)) "no take is laid")
      (is (= ["Record Automation"] (:labels w))))))

(deftest faders-still-record-by-their-roles-test
  (let [world (-> (arm-world #{t-vibe})
                  (assoc-in [:chains :shows s1 :tracks 1 :items 1 :record :input] #{:fader-2}))
        w (-> (c-world world) (assoc :faders {:slider-2 0.2}) (c-record 8.0) (c-for 500)
              (c-press g-press) (c-hue 90.0) (assoc :faders {:slider-2 0.8}) (c-for 250) (c-press nil) (c-for 250)
              c-stop (c-for 400))
        show (get-in w [:state :chains :shows s1])]
    (is (= 1 (count (hue-curves w))) "the touch's curve")
    (is (some #(and (= t-vibe (:track-id %)) (:take-id %) (= :slider-2 (:slot %))) (:items show))
        "and fader 2's take on its armed track, by its role")
    (is (= ["Record Take 1"] (:labels w)) "one step")))

(deftest loop-passes-write-their-touches-test
  (let [w (-> (c-world (assoc-in (arm-world #{}) [:chains :shows s1 :loop] {:enabled? true :start 16.0 :duration 8.0}))
              (c-record 20.0) (c-for 1500)
              (c-press g-press) (c-hue 90.0) (c-for 1500) (c-press nil) (c-for 500) c-stop (c-for 400))
        [curve] (hue-curves w)
        pts (:points curve)
        at (fn [b] (some #(when (< (Math/abs (- b (first %))) 0.05) %) pts))]
    (is (spans-close? [[1 [20.0 24.0] :wrap false] [2 [16.0 19.0] :stop false]] (passes w)) (pr-str (passes w)))
    (is (= ["Record Automation" "Record Automation"] (:labels w)) "each pass its own step")
    (is (some? (at 23.0)) "pass 1 wrote from the touch, at 23, to the wrap")
    (is (= 0.25 (second (at 24.0))) "held to the loop's end")
    (is (some #(= [16.0 0.25] %) pts) "pass 2 from the loop's start")
    (is (some #(and (< 17.9 (first %) 18.1) (= 0.0 (second %))) pts)
        "and back to what pass 1 left there at the release, at 18 (touch)")))

(deftest entries-before-the-first-tick-are-the-first-pass-carry-test
  (testing "a press between Record and the first tick (RECORD_FUZZ seed 85): its ends close the voices open at Record"
    (let [w (-> {:state (a-world) :rt (:rt (c-world (a-world))) :now 16.7}
                (c-record 8.0)
                (c-event {:event/type :vibe/press :role :flash :src :pad})
                (c-for 1000) c-stop (c-for 400))
          cue (get-in w [:state :chains :shows s1])
          beds (filter #(and (= :bed (get-in % [:recorded :voice])) (:take-id %)) (:items cue))]
      (is (spans-close? [[1 [8.0 10.0] :stop false]] (passes w)) (pr-str (passes w)))
      (is (empty? beds) "the flash ducked the bed before the pass opened: no bed clip"))))

(deftest a-seek-before-the-run-starts-opens-where-the-show-is-test
  (testing "RECORD_FUZZ seed 57: Record from 8.0, a seek to 22 before the first tick"
    (let [w (-> {:state (a-world) :rt (:rt (c-world (a-world))) :now 16.7}
                (c-record 8.0)
                (c-event {:event/type :timeline/seek :show-id s1 :beat 22.0})
                (c-for 1000) c-stop (c-for 400))
          [[_ [s e] ended]] (passes w)]
      (is (= :stop ended))
      (is (< 21.9 s 22.1) "the pass opens at 22, not back-dated to the cursor")
      (is (< 23.9 e 24.1)))))

(deftest count-in-beat-follows-the-pads-rule-test
  (let [state (assoc-in (a-world) [:recording :settings :count-in] 1)
        g (fn [clock opts] (get-in (recording/start-plan state s1 (merge {:running? true :now-ms 100000.0} clock) opts)
                                   [:state :recording :session :start :at-global-beat]))]
    (is (= 120.0 (get-in state [:timing :bpm])))
    (testing "the next bar line, then the count-in's bar"
      (is (= 68.0 (g {:beats 63.4} {})))
      (is (= 72.0 (g {:beats 64.2} {})) "past the 50 ms window after a bar line")
      (is (= 68.0 (g {:beats 64.02} {})) "within it: that bar line"))
    (testing "a press's input time backs the beats off, at most 250 ms, never ahead"
      (is (= 68.0 (g {:beats 64.2} {:input-time 99800.0})))
      (is (= 72.0 (g {:beats 65.0} {:input-time 99000.0})) "a second back counts as 250 ms")
      (is (= 72.0 (g {:beats 64.2} {:input-time 100500.0})) "an input time after now is now"))
    (testing "no clock, or no beats: no count-in beat"
      (is (nil? (g {:beats 63.4 :running? false} {})))
      (is (nil? (g {:beats nil} {})))
      (is (nil? (g {} {:input-time 99800.0}))))))

(deftest count-in-label-test
  (is (= ["-1.4" "-1.3" "-1.2" "-1.1" "-0.4" "-0.3" "-0.2" "-0.1"]
         (mapv recording/count-in-label [8.0 6.5 5.6 4.2 4.0 2.9 1.5 0.01]))
      "the bar drops with its first beat: 8 beats left is the 4th beat of the bar before the last")
  (is (= "-2.1" (recording/count-in-label 8.4)))
  (is (= "-0.1" (recording/count-in-label 0.0)) "at G itself, the last beat"))

(deftest a-late-input-before-a-jump-lands-in-the-pass-it-was-played-in-test
  (testing "a press played before a seek but handled after the clock saw the jump goes to the closing pass, at its beat"
    (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 1000)
                (c-event {:event/type :timeline/seek :show-id s1 :beat 4.0})
                c-tick c-tick)
          played (- (+ (:now w) o-ms) 100.0)
          w (-> w
                (update :state a-run {:event/type :vibe/press :role :hit :input-time played} (+ (:now w) o-ms))
                (update :state a-run {:event/type :vibe/release :role :hit :input-time (+ played 50)} (+ (:now w) o-ms))
                (c-for 1000) c-stop (c-for 400))
          cue (get-in w [:state :chains :shows s1])
          presses (filter #(and (= :press (:type %)) (:take-id %) (= t-hit (:track-id %))) (:items cue))
          [p] presses]
      (is (= 1 (count presses)) (pr-str (passes w)))
      (is (= 1 (get-in p [:recorded :pass])) "the pass it was played in, not the next one's start")
      (is (< 9.7 (:timeline/start p) 10.0) (str "at its beat, just before the seek at about 10: " (:timeline/start p))))))

(defn- sp-hits
  [cue]
  (filter #(and (= :press (:type %)) (:take-id %) (= :hit (:role %))) (:items cue)))

(deftest a-press-in-a-pass-under-a-sixteenth-is-kept-test
  (let [{:keys [world report]} (section-7-2)
        short-report (assoc report :span [8.49 8.54] :stamps {1 8.5 2 8.5})
        written (fn [world report] (recording-takes/write-pass world report))
        cue-of #(get-in % [:state :chains :shows s1])
        takes-of-track (fn [cue t] (:takes (model/find-track (:tracks cue) t)))]
    (testing "a pass of 0.05 beats with a HIT in it: the HIT is in a take, at its beat"
      (let [out (written world short-report)
            cue (cue-of out)
            [p & more] (sp-hits cue)]
        (is (nil? more))
        (is (= [8.5 takes/min-clip-length] ((juxt :timeline/start :timeline/duration) p)))
        (is (= {:session rec-1 :pass 1} (:recorded p)))
        (is (= "Record Take 1" (:label out)))
        (is (some #(and (= :press (:type %)) (nil? (:take-id %)) (= 8.5 (:timeline/start %))) (:items cue)) "and it plays, on the main lane")
        (is (nil? (takes-of-track cue t-vibe)) "a track nothing was pressed on keeps no sliver")))
    (testing "whatever beat it starts at, rounding included"
      (is (empty? (remove (fn [s]
                            (let [b (+ s 0.005)]
                              (= [b] (map :timeline/start (sp-hits (cue-of (written world (assoc short-report :span [s (+ s 0.01)] :stamps {1 b 2 b}))))))))
                          (map #(* 0.37 %) (range 200))))))
    (testing "at a show's end: the show isn't made longer"
      (let [cue (cue-of (written (assoc-in world [:chains :shows s1 :timeline/length] 16.0)
                                 (assoc report :span [15.97 16.0] :stamps {1 15.98 2 15.98})))]
        (is (= [15.98] (map :timeline/start (sp-hits cue))))
        (is (= 16.0 (:timeline/length cue)))))
    (testing "nothing pressed in it: the show is as it was"
      (let [out (written world (assoc short-report :stamps {}))]
        (is (= (get-in world [:chains :shows s1]) (cue-of out)))
        (is (nil? (:label out)))
        (is (= 2 (get-in (written world (assoc short-report :last? false :stamps {})) [:state :recording :session :next-pass])))))))

(deftest a-press-just-before-a-seek-is-in-the-pass-it-ended-test
  (let [w (-> (c-world (a-world)) (c-record 8.0) (c-for 1000))
        t (+ (:now w) o-ms 5.0)
        w (-> (assoc w :state (a-run (:state w) {:event/type :vibe/press :role :hit :input-time t} t))
              (as-> w (assoc w :state (a-run (:state w) {:event/type :timeline/seek :show-id s1 :beat 4.0} (+ t 5.0))))
              (c-for 500) c-stop (c-for 400))
        played (remove #(get-in % [:press :continued?]) (sp-hits (get-in w [:state :chains :shows s1])))]
    (is (= [1] (map #(get-in % [:recorded :pass]) played)) (pr-str (passes w)))))

(deftest a-late-input-before-a-wrap-lands-in-the-pass-it-was-played-in-test
  (testing "at a loop's wrap (RECORD_FUZZ seed 106): a FLASH dated 18 ms back, handled just after the wrap, lands at the end of the pass it was played in"
    (let [w (-> (c-world (-> (a-world)
                             (assoc-in [:chains :shows s1 :loop] {:enabled? true :start 0.0 :duration 4.0})
                             (assoc-in [:chains :shows s1 :tracks 1 :items 0 :record :input] #{:hit :flash})))
                (c-record 0.0) c-tick)
          run (get-in w [:state :playback :active-cues [:show s1] :run])
          pos #(get-in % [:rt :runs run :accumulated-beats])
          wrapped (first (filter #(< (double (pos (c-tick %))) (double (pos %))) (iterate c-tick w)))
          w (c-tick wrapped)
          after-wrap (double (pos w))
          played (- (+ (:now w) o-ms) 18.0)
          w (-> w
                (update :state a-run {:event/type :vibe/press :role :flash :input-time played} (+ (:now w) o-ms))
                (c-for 500)
                (update :state a-run {:event/type :vibe/release :role :flash :input-time (+ (:now w) o-ms 500.0)} (+ (:now w) o-ms 500.0))
                (c-for 500) c-stop (c-for 400))
          flash (filter #(and (= :press (:type %)) (= :flash (:role %)) (:take-id %)) (get-in w [:state :chains :shows s1 :items]))
          [p :as presses] (remove #(get-in % [:press :continued?]) flash)
          [held] (filter #(get-in % [:press :continued?]) flash)]
      (is (< after-wrap (* 0.002 18.0)) "the wrap came less than 18 ms before the tick")
      (is (= 1 (count presses)) (pr-str (passes w)))
      (is (= 1 (get-in p [:recorded :pass])) "the pass it was played in, not the one the wrap opened")
      (is (< 3.96 (:timeline/start p) 4.0) (str "at its beat, just before the loop's end: " (:timeline/start p)))
      (is (= [2 0.0] [(get-in held [:recorded :pass]) (:timeline/start held)]) "held over the wrap, it goes on from pass 2's start"))))

(deftest a-late-input-never-goes-to-a-pass-before-one-logged-ahead-of-it-test
  (testing "RECORD_FUZZ seed 34: after a wrap a pad's ACCENT goes into pass 2, then, in the same tick, an input's ACCENT dated back across the wrap; by rule 4 alone it went into pass 1, which then held two ACCENT voices at once"
    (let [w (-> (c-world (-> (a-world)
                             (assoc-in [:chains :shows s1 :loop] {:enabled? true :start 0.0 :duration 4.0})
                             (assoc-in [:chains :shows s1 :tracks 1 :items 0 :record :input] #{:hit :accent})))
                (c-record 0.0) c-tick)
          run (get-in w [:state :playback :active-cues [:show s1] :run])
          pos #(get-in % [:rt :runs run :accumulated-beats])
          w (-> w (c-for 1000) (c-event {:event/type :vibe/press :role :accent :src :pad}))
          wrapped (first (filter #(< (double (pos (c-tick %))) (double (pos %))) (iterate c-tick w)))
          w (-> (c-tick wrapped) c-tick c-tick)
          now (+ (:now w) o-ms)
          w (-> w
                (update :state a-run {:event/type :vibe/press :role :accent :src :pad} now)
                (update :state a-run {:event/type :vibe/press :role :accent :input-time (- now 120.0)} now)
                (c-for 600) c-stop (c-for 400))
          clips (filter #(and (= :accent (get-in % [:recorded :voice])) (:take-id %)) (get-in w [:state :chains :shows s1 :items]))]
      (doseq [[n cs] (group-by #(get-in % [:recorded :pass]) clips)
              :let [sorted (sort-by :timeline/start cs)]
              [a b] (map vector sorted (rest sorted))]
        (is (<= (+ (:timeline/start a) (:timeline/duration a)) (+ (:timeline/start b) 1e-9))
            (str "pass " n ": " (pr-str (mapv (juxt :timeline/start :timeline/duration) sorted)))))
      (is (= 1 (count (filter #(= 1 (get-in % [:recorded :pass])) clips))) "pass 1: the first ACCENT only, to the loop's end")
      (is (seq (filter #(= 2 (get-in % [:recorded :pass])) clips)) "the later two in pass 2")))
  (testing "seed 34 again: Record while playing, a pad's ACCENT in the pass, then an input's ACCENT dated back before the pass began; as the pass's carry it went before the first, which never ended"
    (let [w (-> (c-world (-> (a-world)
                             (assoc-in [:chains :shows s1 :tracks 1 :items 0 :record :input] #{:hit :accent})
                             (assoc-in [:ui :timeline-editor s1 :cursor-beat] 8.0)))
                (c-event {:event/type :timeline/play :show-id s1}) (c-for 1000)
                (c-record-now false))
          now (+ (:now w) o-ms)
          w (-> w
                (update :state a-run {:event/type :vibe/press :role :accent :src :pad} now)
                (update :state a-run {:event/type :vibe/press :role :accent :input-time (- now 300.0)} now)
                (c-for 600) c-stop (c-for 400))
          clips (sort-by :timeline/start (filter #(and (= :accent (get-in % [:recorded :voice])) (:take-id %))
                                                 (get-in w [:state :chains :shows s1 :items])))]
      (is (seq clips))
      (doseq [[a b] (map vector clips (rest clips))]
        (is (<= (+ (:timeline/start a) (:timeline/duration a)) (+ (:timeline/start b) 1e-9))
            (pr-str (mapv (juxt :timeline/start :timeline/duration) clips)))))))

(deftest a-voice-never-starts-before-its-last-ended-test
  (testing "RECORD_FUZZ seed 4: a solo flash's release from a late input, dated before the pad's press that ducked the bed"
    (let [{:keys [sess log report]} (section-7-2)
          report (assoc report :stamps (assoc (:stamps report) 5 10.0 6 10.2 7 10.0))
          beds (sort-by :timeline/start (filter #(= :bed (get-in % [:recorded :voice])) (:vibe (:by-role (recording-takes/pass-takes sess log report)))))
          [b1 b2] beds]
      (is (close? 10.2 (+ (:timeline/start b1) (:timeline/duration b1))))
      (is (= 10.2 (:timeline/start b2)) "it starts where the last bed ended, so the two never overlap"))))

(defn- cp-g
  ^double [t]
  (/ (- (double t) 80000.0) 500.0))

(defn- cp-play
  [world steps]
  (reduce (fn [[state cap] [t event]]
            (let [event (if (fn? event) (event state) event)
                  s (a-run state (cond-> event (#{:vibe/press :vibe/release} (:event/type event)) (assoc :input-time t)) t)]
              [s (recording-capture/capture-step cap s {:global {:effective-beats (cp-g t)}} t t)]))
          [world (recording-capture/capture-step nil world {:global {:effective-beats (cp-g 89000)}} 89000 89000)]
          steps))

(defn- cp-taps
  [role held & ts]
  (mapcat (fn [t] [[t {:event/type :vibe/press :role role}] [(+ t held) {:event/type :vibe/release :role role}]]) ts))

(defn- cp-capture
  ([sc t] (cp-capture sc t {}))
  ([[state cap] t runs]
   (recording-takes/capture-plan state s1 (recording-capture/capture-clock {:capture cap :global {:effective-beats (cp-g t)} :runs runs})
                           {:t t :id :cap-1})))

(defn- cp-lane [state track]
  (sort-by :timeline/start (filter #(and (= track (:track-id %)) (:take-id %)) (get-in state [:chains :shows s1 :items]))))

(defn- cp-takes [state track]
  (:takes (model/find-track (get-in state [:chains :shows s1 :tracks]) track)))

(defn- cp-hit-ends
  [state]
  (let [{:keys [cell run]} (get-in state [:vibe-runtime :voices :hit])]
    {:event/type :show-clock/cue-ended :cell cell :run run :position-ids {:restart nil :seek nil}}))

(def ^:private cp-steps
  (concat [[90000 {:event/type :vibe/select :vibe :vibe-1}]]
          (cp-taps :hit 100 95000)
          [[96000 cp-hit-ends]]
          (cp-taps :hit 125 100750)
          (cp-taps :hit 50 101500)))

(deftest capture-stopped-lands-at-the-cursors-bar-test
  (let [[state :as sc] (cp-play (assoc-in (a-fresh-world) [:ui :timeline-editor s1 :cursor-beat] 9.0) cp-steps)
        {:keys [refusal label quantize] written :state} (cp-capture sc 102000)
        hits (cp-lane written t-hit)
        presses (filter #(= :press (:type %)) hits)
        [k] (cp-takes written t-hit)]
    (is (nil? refusal) refusal)
    (is (= "Capture" label))
    (is (nil? quantize) "Record Quantization off")
    (is (= [9.5 11.0] (mapv :timeline/start presses))
        "the phrase after two bars without a press: global 41.5's bar (40) at the cursor's bar (8), each press keeping its place in the bar")
    (is (close? 0.25 (:timeline/duration (first presses))))
    (is (= {:session :cap-1 :pass 1} (:recorded (first presses))))
    (is (= "Capture" (:name k)) "one take named Capture")
    (is (= [[8.0 12.0]] (:spans k)) "from the phrase's bar to the capture (global 44)")
    (is (= {:session :cap-1 :pass 1} (:recorded k)))
    (is (= [[9.5 1.5] [11.0 1.0]] (mapv (juxt :timeline/start :timeline/duration) (filter #(= :group (:type %)) hits)))
        "the voices: the first cut by the second, the second cut at the capture")
    (testing "the bed, open since the select at 20, from the take's start, its own time 20 beats in"
      (let [[bed] (cp-lane written t-vibe)]
        (is (= [8.0 4.0] [(:timeline/start bed) (:timeline/duration bed)]))
        (is (close? 20.0 (:timeline/offset bed)))
        (is (= :bed (get-in bed [:recorded :voice])))))
    (is (= (dissoc state :chains :recording) (dissoc written :chains :recording))
        "nothing but the show and the log's mark: no transport, no vibe engine, no BPM")
    (is (nil? (get-in written [:playback :active-cues [:show s1]])) "the show isn't started")
    (testing "a second Capture with nothing new played takes nothing"
      (is (= "Nothing to capture yet: play the pads, then Capture."
             (:refusal (cp-capture [written (second sc)] 102500)))))))

(deftest capture-playing-lands-at-the-shows-beat-test
  (let [run #uuid "00000000-0000-4000-8000-0000000000c1"
        [state cap] (cp-play (a-fresh-world) cp-steps)
        state (-> state
                  (assoc-in [:playback :active-cues [:show s1]] {:run run :timeline? true :start-beat 0.0})
                  (assoc-in [:playback :playing?] true))
        {written :state} (cp-capture [state cap] 102000 {run {:accumulated-beats 5.0}})
        presses (filter #(= :press (:type %)) (cp-lane written t-hit))
        [k] (cp-takes written t-hit)]
    (is (= [2.5 4.0] (mapv :timeline/start presses))
        "global 41.5 and 43.0 at the show's beat: the show at 5.0 when the global clock is at 44, an offset of -39")
    (is (= [[1.0 5.0]] (:spans k)) "from the global bar line 40 (show 1.0) to now (5.0)")))

(deftest capture-empty-window-test
  (testing "nothing played: a notice, and nothing changes"
    (let [[state cap] (cp-play (a-fresh-world) [])]
      (is (= "Nothing to capture yet: play the pads, then Capture." (:refusal (cp-capture [state cap] 102000))))))
  (testing "played before the clock's last restart (a Stop): the stamps are on the old count, so none are kept"
    (let [[state cap] (cp-play (a-fresh-world) (cp-taps :hit 100 100750))
          state' (assoc-in state [:playback :requests :restart] {:id (random-uuid)})
          cap' (recording-capture/capture-step cap state' {:global {:effective-beats 0.5}} 101000 101000)]
      (is (empty? (:stamps cap')))
      (is (= "Nothing to capture yet: play the pads, then Capture." (:refusal (cp-capture [state' cap'] 101000))))))
  (testing "refusals"
    (let [[state cap] (cp-play (a-fresh-world) cp-steps)]
      (is (= "Arm a track to capture into (Record ▸ Add performance tracks)."
             (:refusal (cp-capture [(assoc-in state [:recording :armed s1] #{}) cap] 102000))))
      (is (= "Stop recording first: Capture keeps what you played without Record."
             (:refusal (cp-capture [(a-recording state) cap] 102000))))
      (is (= "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to capture."
             (:refusal (cp-capture [(assoc-in state [:chains :shows s1 :timeline/tempo-bpm] 128.0) cap] 102000)))))))

(deftest a-bad-locked-tempo-is-no-lock-test
  (let [[state cap] (cp-play (a-fresh-world) cp-steps)]
    (doseq [bad [##Inf 0.0 "128"]]
      (let [st (assoc-in state [:chains :shows s1 :timeline/tempo-bpm] bad)]
        (is (not (re-find #"tempo is locked" (str (:refusal (cp-capture [st cap] 102000))))) (pr-str bad))
        (is (not (re-find #"tempo is locked" (str (:refusal (recording/start-plan st s1 {:beats 0.0 :running? false :now-ms 0.0} {})))))
            (pr-str bad))))))

(deftest a-bad-bpm-reads-as-the-default-test
  (let [[state cap] (cp-play (a-fresh-world) cp-steps)
        locked (assoc-in state [:chains :shows s1 :timeline/tempo-bpm] 128.0)]
    (doseq [bad [##NaN ##Inf "128" nil]]
      (let [st (assoc-in locked [:timing :bpm] bad)]
        (is (= "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to capture."
               (:refusal (cp-capture [st cap] 102000)))
            (pr-str bad))
        (is (= "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to record."
               (:refusal (recording/start-plan st s1 {:beats 0.0 :running? false :now-ms 0.0} {})))
            (pr-str bad))))))

(deftest capture-the-windows-end-test
  (let [ts (range 100000 250000 1000)
        [state cap] (cp-play (a-fresh-world) (apply cp-taps :hit 100 ts))
        tc 250000
        oldest (:t (first (get-in state [:recording :log])))
        {written :state} (cp-capture [state cap] tc)
        presses (filter #(= :press (:type %)) (cp-lane written t-hit))
        [k] (cp-takes written t-hit)]
    (is (<= (- tc recording-capture/capture-window-ms 10000) oldest)
        "the always-on log keeps the window, cut back once its oldest is 10 s past it")
    (is (= 120 (count presses)) "only the window's 120 presses")
    (is (= (- (cp-g 130000) (* 4.0 (Math/floor (/ (cp-g 130000) 4.0)))) (:timeline/start (first presses)))
        "the first press in the window, in its place in the bar from the cursor's bar 0")
    (is (= 0.0 (ffirst (:spans k))))))

(deftest capture-step-allocates-nothing-without-news-test
  (let [[state cap] (cp-play (a-fresh-world) (cp-taps :hit 100 100750))]
    (is (= (count (get-in state [:recording :log])) (count (:stamps cap))) "every entry stamped")
    (is (identical? cap (recording-capture/capture-step cap state {:global {:effective-beats 99.0}} 101500 101500))
        "a tick with nothing new gives the runtime itself")
    (is (nil? (recording-capture/capture-step cap (a-recording state) {} 101500 101500)) "a session's log is the session's")))

(deftest capture-takes-what-came-after-the-last-tick-test
  (testing "RECORD_FUZZ seed 82: a press logged after the clock's last tick is at that tick's beat (the capture's end), so the voice it replaced ends there and is no carry over the whole take"
    (let [[state cap] (cp-play (a-fresh-world) (cp-taps :hit 100 100750))
          state (a-run state {:event/type :vibe/press :role :hit :input-time 101500} 101500)
          {written :state} (cp-capture [state cap] 101500)
          clips (filter #(= :group (:type %)) (cp-lane written t-hit))
          presses (filter #(= :press (:type %)) (cp-lane written t-hit))]
      (is (= [[1.5 1.5]] (mapv (juxt :timeline/start :timeline/duration) clips))
          "the first voice from its press (41.5, its bar 40 at the cursor's 0) to the second press at the capture (43.0): one clip, not two over the take")
      (is (= [1.5] (mapv :timeline/start presses)) "the press at the capture's own moment lies at the take's end, outside it"))))

(deftest capture-step-starts-fresh-when-the-log-went-back-test
  (testing "a log whose seqs are below what the runtime stamped (a new document's) is stamped afresh, not skipped"
    (let [cap {:stamps (sorted-map 40 1.0 41 2.0) :stamped-to 41 :restart-id nil}
          state (-> (a-fresh-world)
                    (assoc-in [:recording :log] [{:seq 1 :t 100000 :kind :press :role :hit}])
                    (assoc-in [:recording :next-seq] 2))
          cap' (recording-capture/capture-step cap state {:global {:effective-beats 40.0}} 100010 100010)]
      (is (= [1] (keys (:stamps cap'))))
      (is (close? 39.98 (get (:stamps cap') 1)) "10 ms before the tick at 40, at 120 BPM")
      (is (= 1 (:stamped-to cap'))))))

(deftest capture-step-clamps-a-restart-ticks-stamps-test
  (testing "on the tick a restart reset the global clock, an entry dated back before it is at the reset beat, never below"
    (let [[state cap] (cp-play (a-fresh-world) (cp-taps :hit 100 100750))
          state (-> state
                    (assoc-in [:playback :requests :restart] {:id (random-uuid)})
                    (a-run {:event/type :vibe/press :role :hit :input-time 101400} 101500))
          cap' (recording-capture/capture-step cap state {:global {:effective-beats 0.0333}} 101500 101500)
          new (filter #(> (long (key %)) (long (:stamped-to cap))) (:stamps cap'))]
      (is (seq new))
      (is (every? #(<= 0.0 (double (val %))) new) (pr-str new)))))

(deftest record-start-clears-the-always-on-log-test
  (let [w (a-press (a-world) :hit 100550)
        s (a-recording w)]
    (is (seq (get-in w [:recording :capture-live])))
    (is (= [] (get-in s [:recording :log])))
    (is (nil? (get-in s [:recording :capture-live])) "the session keeps its own :live")
    (is (= (get-in w [:recording :next-seq]) (get-in s [:recording :next-seq])) "seqs keep counting")))

(deftest capture-mark-is-what-the-take-holds-test
  (testing "a press at the capture's own moment lies outside its take, so the next Capture still takes it"
    (let [[state cap] (cp-play (a-fresh-world) (cp-taps :hit 100 100750))
          state (a-run state {:event/type :vibe/press :role :hit :input-time 101500} 101500)
          {written :state} (cp-capture [state cap] 101500)
          cap (recording-capture/capture-step cap written {:global {:effective-beats (cp-g 101500)}} 101500 101500)
          written (a-run written {:event/type :vibe/release :role :hit :input-time 101600} 101600)
          cap (recording-capture/capture-step cap written {:global {:effective-beats (cp-g 101600)}} 101600 101600)
          {again :state refusal :refusal} (cp-capture [written cap] 102000)]
      (is (nil? refusal) refusal)
      (is (= 2 (count (filter #(= "Capture" (:name %)) (cp-takes again t-hit))))))))

(deftest capture-refuses-across-a-loop-wrap-test
  (let [run #uuid "00000000-0000-4000-8000-0000000000c1"
        [state cap] (cp-play (a-fresh-world) cp-steps)
        state (-> state
                  (assoc-in [:chains :shows s1 :loop] {:enabled? true :start 0.0 :duration 8.0})
                  (assoc-in [:playback :active-cues [:show s1]] {:run run :timeline? true :start-beat 0.0})
                  (assoc-in [:playback :playing?] true))]
    (testing "the show at 2.0 in its loop [0 8) when the global clock is at 44: the phrase from 41.5 began before the loop's last wrap"
      (let [{:keys [refusal] written :state} (cp-capture [state cap] 102000 {run {:accumulated-beats 2.0}})]
        (is (= "Capture with the loop off, or Record: what you played crosses the loop's wrap." refusal))
        (is (nil? written))))
    (testing "inside one cycle it lands as with the loop off"
      (let [{written :state} (cp-capture [state cap] 102000 {run {:accumulated-beats 7.5}})]
        (is (= [5.0 6.5] (mapv :timeline/start (filter #(= :press (:type %)) (cp-lane written t-hit)))))))))

(deftest capture-refuses-after-a-seek-test
  (let [[state cap] (cp-play (assoc-in (a-fresh-world) [:ui :timeline-editor s1 :cursor-beat] 0.0)
                             (concat [[100000 {:event/type :timeline/play :show-id s1}]]
                                     (cp-taps :hit 100 100750 101500)
                                     [[101800 {:event/type :timeline/seek :show-id s1 :beat 20.0}]]))
        run (get-in state [:playback :active-cues [:show s1] :run])
        {:keys [refusal]} (cp-capture [state cap] 102000 {run {:accumulated-beats 20.1}})]
    (is (some? run))
    (is (= "The show jumped since you played this: stop it and Capture, or Record." refusal))))
