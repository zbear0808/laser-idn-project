(ns laser-show.vibes.engine-test
  "laser-show.vibes.engine: one test per row of the press-and-release table,
   then the beyond-vibe cases. States are
   the starter cues and vibes; times are the events' own (ms)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.events.handlers :as handlers]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.vibes.engine :as engine]
            [laser-show.vibes.library :as library]
            [laser-show.vibes.watchdog :as watchdog]))

(def ^:private shape
  {:items [{:type :preset :preset-id :circle}]})

(defn- starter
  []
  (-> (vibe-starter/state)
      (tg/with-cue (tg/ck 0 1) shape)
      (tg/with-cue (tg/ck 1 1) shape)
      (tg/with-fx [0 3] {:items [{:effect-id :scale}] :active? false})
      (tg/with-fx [1 3] {:items [{:effect-id :hue-shift}] :active? false})))

(defn- with-vibe
  [state id m]
  (update-in state [:config :vibes :library id] merge m))

(defn- press [state role t] (:state (engine/press state {:role role :time t})))
(defn- release [state role t] (:state (engine/release state {:role role :time t})))
(defn- tap [state role t] (-> state (press role t) (release role (+ t 50))))
(defn- estop-clear [state t] (-> state (press :estop t) (release :estop (+ t engine/clear-hold-ms))))
(defn- play-back [state] (-> state (assoc-in [:playback :playing?] true) (assoc-in [:vibe-runtime :blackout?] false)))

(defn- rt [state & ks] (get-in state (into [:vibe-runtime] ks)))
(defn- intent [state cell] (get-in state [:playback :active-cues cell]))
(defn- playing [state] (set (keys (get-in state [:playback :active-cues]))))
(defn- fx-on? [state k] (true? (:active? (tg/fx-at state k))))

(def ^:private pool-1 #{(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0) (tg/ck 3 0)})

(deftest a-bad-bpm-times-the-phrase-gap-at-the-default-test
  (doseq [bad [##NaN ##Inf "60" nil]]
    (let [armed (-> (starter)
                    (assoc-in [:timing :bpm] bad)
                    (update :vibe-runtime merge {:current :vibe-1 :entered-at 0 :rotation :armed :auto? true
                                                 :last-hit-at 10000}))
          at (fn [t] (rt (:state (engine/advance armed {:reason :gap :from :vibe-1 :input-time t})) :current))]
      (is (= :vibe-1 (at 10900)) (pr-str bad))
      (is (= :vibe-2 (at 11000)) (str (pr-str bad) ": two beats at domains/default-bpm, 1 s")))))

(deftest a-bad-hold-setting-reads-as-its-default-test
  (doseq [bad [nil "200" :x ##NaN ##Inf]]
    (testing (pr-str bad)
      (let [state (update-in (starter) [:config :vibes :settings] assoc :quick-tap-ms bad :lock-hold-ms bad)
            hit (press state :hit 1000)
            cell (rt hit :voices :hit :cell)
            vibe-key (press state :vibe 1000)]
        (is (some? (intent (release hit :hit 1149) cell)) "under 150 ms: a tap, its cue decays")
        (is (nil? (intent (release hit :hit 1150) cell)) "150 ms: held, its cue ends")
        (is (= :vibe-2 (rt (release vibe-key :vibe 1599) :current)) "under 600 ms: the next vibe")
        (is (= :locked (rt (release vibe-key :vibe 1600) :rotation)) "600 ms: the lock")))))

(deftest hit-press-starts-a-pool-cue-test
  (let [{:keys [state dispatch]} (engine/press (starter) {:role :hit :time 1000})
        {:keys [cell run]} (rt state :voices :hit)]
    (is (= [:vibe-1 1000] [(rt state :current) (rt state :entered-at)]) "no vibe current: the first")
    (is (contains? pool-1 cell))
    (is (= {:run run :decay-beats 1.0 :hold? true} (intent state cell)))
    (is (true? (get-in state [:playback :playing?])))
    (is (= {:hit {:at 1000 :src :input}} (rt state :held)))
    (is (= 1000 (rt state :last-hit-at)))
    (let [bag (rt state :bags [:vibe-1 :hit])]
      (is (= pool-1 (set (:items bag))) "made from the 4 playable cells")
      (is (= (disj pool-1 cell) (set (:remaining bag))))
      (is (= [cell 1000 1] ((juxt :last :seed :n) bag)) "seeded by the press's time; one refill so far"))
    (is (= {:event/type :timing/tap-tempo :input-time 1000} dispatch) "the tap, at the press's own time")
    (testing "no tap without the setting, nor while Link sync is on (V3)"
      (is (nil? (:dispatch (engine/press (assoc-in (starter) [:config :vibes :settings :hit-taps-tempo?] false)
                                         {:role :hit :time 1000}))))
      (is (nil? (:dispatch (engine/press (update-in (starter) [:backend :link] assoc :link-enabled? true :sync-enabled? true)
                                         {:role :hit :time 1000})))))
    (testing "the input's own time, and a pad's press says so"
      (let [s (:state (engine/press (starter) {:role :hit :time 5000 :input-time 1000 :src :pad}))]
        (is (= {:at 1000 :src :pad} (rt s :held :hit)))))))

(deftest quick-tap-keeps-decaying-test
  (let [s1 (press (starter) :hit 1000)
        {:keys [cell run] :as voice} (rt s1 :voices :hit)
        s2 (release s1 :hit 1090)]
    (is (= {:run run :decay-beats 1.0 :hold? false} (intent s2 cell)) "the clock ends the run at 1 beat")
    (is (nil? (rt s2 :held :hit)))
    (is (= voice (rt s2 :voices :hit)))))

(deftest long-hold-cuts-on-release-test
  (let [s1 (press (starter) :hit 1000)
        {:keys [cell]} (rt s1 :voices :hit)
        s2 (release s1 :hit 1400)]
    (is (nil? (intent s2 cell)))
    (is (nil? (rt s2 :voices :hit)))
    (is (false? (get-in s2 [:playback :playing?])) "no other cue plays")
    (testing "150 ms is already a hold"
      (is (nil? (intent (release s1 :hit 1150) cell)))
      (is (some? (intent (release s1 :hit 1149) cell))))))

(deftest new-press-stops-the-old-cue-test
  (let [s1 (-> (starter) (press :hit 1000) (release :hit 1090))
        {c1 :cell} (rt s1 :voices :hit)
        s2 (press s1 :hit 1500)
        {c2 :cell r2 :run} (rt s2 :voices :hit)]
    (is (= (first (rt s1 :bags [:vibe-1 :hit] :remaining)) c2) "the next from the bag")
    (is (not= c1 c2))
    (is (nil? (intent s2 c1)) "its run was still the voice's: stopped")
    (is (= {:run r2 :decay-beats 1.0 :hold? true} (intent s2 c2)))
    (is (= #{c2} (playing s2)))))

(deftest accent-has-its-own-voice-test
  (let [s1 (press (starter) :hit 1000)
        {:keys [state dispatch]} (engine/press s1 {:role :accent :time 1520})
        {:keys [cell run]} (rt state :voices :accent)]
    (is (= (tg/ck 4 0) cell))
    (is (= {:run run :decay-beats 2.0 :hold? true} (intent state (tg/ck 4 0))))
    (is (= (rt s1 :voices :hit) (rt state :voices :hit)) "HIT untouched")
    (is (= (intent s1 (rt s1 :voices :hit :cell)) (intent state (rt s1 :voices :hit :cell))))
    (is (nil? dispatch) "only HIT taps the tempo")))

(deftest role-without-beats-test
  (let [old (update-in (starter) [:config :vibes :library :vibe-1] #(-> %
                                                                         (update :hit dissoc :mode :beats)
                                                                         (update :accent dissoc :mode :beats)))
        opened (persistent/apply-loaded-project (domains/build-initial-state) (persistent/project-files old) "old.zip")
        hit (press opened :hit 1000)
        accent (press hit :accent 1520)]
    (is (= {:run (rt hit :voices :hit :run) :decay-beats 1.0 :hold? true} (intent hit (rt hit :voices :hit :cell)))
        "HIT without a mode or a length decays over 1 beat, as a new vibe's")
    (is (= {:run (rt accent :voices :accent :run) :decay-beats 2.0 :hold? true} (intent accent (tg/ck 4 0)))
        "ACCENT over 2, as a new vibe's")))

(defn- sustained-hit
  []
  (-> (starter)
      (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0)] :select :shuffle :mode :sustain}})
      (tap :hit 1000)
      (tap :accent 1100)))

(deftest solo-flash-ducks-and-restores-test
  (let [s1 (sustained-hit)
        hit-run (rt s1 :voices :hit :run)
        s2 (press s1 :flash 1200)
        flash-run (rt s2 :voices :flash :run)]
    (is (= #{(tg/ck 0 0) (tg/ck 4 0)} (playing s1)))
    (is (nil? (intent s2 (tg/ck 4 0))) "a decaying voice is dropped, not restored")
    (is (nil? (rt s2 :voices :accent)))
    (is (nil? (intent s2 (tg/ck 0 0))) "the sustained hit steps aside")
    (is (= {:hit {:cell (tg/ck 0 0) :mode :sustain}} (rt s2 :duck)))
    (is (= {:run flash-run :hold? true} (intent s2 (tg/ck 6 0))))
    (is (= #{(tg/ck 6 0)} (playing s2)))
    (testing "row 7: the release"
      (let [s3 (release s2 :flash 1800)
            {:keys [cell run]} (rt s3 :voices :hit)]
        (is (nil? (intent s3 (tg/ck 6 0))))
        (is (= (tg/ck 0 0) cell))
        (is (not= hit-run run) "started again as a new run")
        (is (= {:run run} (intent s3 (tg/ck 0 0))))
        (is (empty? (rt s3 :duck)))
        (is (= #{(tg/ck 0 0)} (playing s3)) "the accent doesn't come back")
        (is (nil? (rt s3 :voices :flash)))
        (is (nil? (rt s3 :held :flash)))))))

(deftest flash-fx-switches-and-restores-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-1 {:flash {:cue (tg/ck 6 0) :fx [(tg/fk 0 3) (tg/fk 1 3)] :solo? false}})
               (tg/assoc-fx-in [1 3] [:active?] true)
               (tap :hit 1000))
        hit (rt s0 :voices :hit)
        s1 (press s0 :flash 1200)]
    (is (fx-on? s1 (tg/fk 0 3)))
    (is (= [(tg/fk 0 3)] (rt s1 :voices :flash :fx-on)) "(tg/fk 1 3) was on already: not the flash's")
    (is (= hit (rt s1 :voices :hit)) "not solo: the hit plays on")
    (is (= #{(:cell hit) (tg/ck 6 0)} (playing s1)))
    (let [s2 (release s1 :flash 1500)]
      (is (not (fx-on? s2 (tg/fk 0 3))) "what it switched on is switched off")
      (is (fx-on? s2 (tg/fk 1 3)) "what was on stays on")
      (is (nil? (intent s2 (tg/ck 6 0)))))
    (testing "a flash of effect cells only"
      (let [s (with-vibe (starter) :vibe-1 {:flash {:cue nil :fx [(tg/fk 0 3)] :solo? true}})
            s1 (press s :flash 1000)]
        (is (fx-on? s1 (tg/fk 0 3)))
        (is (empty? (playing s1)))
        (is (not (fx-on? (release s1 :flash 1300) (tg/fk 0 3))))))))

(defn- two-looks
  []
  (-> (starter)
      (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0)] :select :shuffle :mode :sustain} :bed (tg/ck 0 1) :fx [(tg/fk 0 3)]})
      (with-vibe :vibe-2 {:bed (tg/ck 1 1) :fx [(tg/fk 1 3)]})))

(deftest vibe-tap-next-wraps-test
  (let [s1 (-> (two-looks) (tap :hit 1000) (tap :accent 1100))
        bags (rt s1 :bags)]
    (is (= :vibe-1 (rt s1 :current)))
    (is (= #{(tg/ck 0 0) (tg/ck 4 0) (tg/ck 0 1)} (playing s1)) "the first press entered vibe-1: its bed plays")
    (is (fx-on? s1 (tg/fk 0 3)))
    (let [s2 (-> s1 (press :vibe 1000) (release :vibe 1200))]
      (is (= [:vibe-2 1200] [(rt s2 :current) (rt s2 :entered-at)]))
      (is (= #{(tg/ck 4 0) (tg/ck 1 1)} (playing s2)) "old bed and sustain voices stop, the decaying accent plays on, the new bed starts")
      (is (= (tg/ck 1 1) (rt s2 :voices :bed :cell)))
      (is (not (fx-on? s2 (tg/fk 0 3))) "old FX set off")
      (is (fx-on? s2 (tg/fk 1 3)) "new FX set on")
      (is (= [(tg/fk 1 3)] (rt s2 :fx-on)))
      (is (= bags (rt s2 :bags)) "bags kept")
      (testing "it wraps"
        (let [s3 (-> s2 (press :vibe 2000) (release :vibe 2100))]
          (is (= :vibe-1 (rt s3 :current)))
          (is (= #{(tg/ck 4 0) (tg/ck 0 1)} (playing s3)))
          (is (= [true false] [(fx-on? s3 (tg/fk 0 3)) (fx-on? s3 (tg/fk 1 3))])))))))

(deftest vibe-hold-locks-test
  (let [s1 (-> (starter) (tap :hit 900) (press :vibe 1000) (release :vibe 1700))]
    (is (= :locked (rt s1 :rotation)))
    (is (= :vibe-1 (rt s1 :current)) "the vibe doesn't change")
    (is (= :active (rt (-> s1 (press :vibe 2000) (release :vibe 2600)) :rotation)) "600 ms or more: unlock")))

(deftest estop-is-sticky-test
  (let [s0 (-> (two-looks)
               (with-vibe :vibe-1 {:flash {:cue (tg/ck 6 0) :fx [(tg/fk 1 3)] :solo? false}})
               (press :hit 1000)
               (tap :accent 1100)
               (press :flash 1200))
        {:keys [state dispatch]} (engine/press s0 {:role :estop :time 1300})]
    (is (= #{(tg/ck 0 0) (tg/ck 4 0) (tg/ck 6 0) (tg/ck 0 1)} (playing s0)))
    (is (empty? (playing state)) "every voice stopped")
    (is (= [{} {} {} []] [(rt state :held) (rt state :voices) (rt state :duck) (rt state :fx-on)]))
    (is (not-any? #(fx-on? state %) [(tg/fk 0 3) (tg/fk 1 3)]) "the FX set and the flash's effect cells off")
    (is (true? (rt state :estop?)))
    (is (= {:event/type :transport/stop :reason :estop} dispatch))
    (is (= {} (get-in (:state (engine/press (update s0 :playback cue-timing/activate-cue (tg/ck 5 5) :a-grid-run {})
                                            {:role :estop :time 1300}))
                      [:playback :active-cues]))
        "a grid cue the vibe doesn't own is let go too")
    (testing "HIT, ACCENT, FLASH, VIBE and BLACKOUT presses change nothing"
      (doseq [role [:hit :accent :flash :vibe :blackout]]
        (is (= {:state state} (engine/press state {:role role :time 1400})) (str role)))
      (is (= {:state state} (engine/release state {:role :hit :time 1500})) "nothing is held"))
    (testing "held for a second and let go, HIT plays"
      (let [s (-> state (estop-clear 1600) (press :hit 2700))]
        (is (some? (rt s :voices :hit)))))))

(deftest clearing-estop-brings-nothing-back-test
  (let [s1 (-> (two-looks) (tap :hit 1000))
        s2 (-> s1 (press :estop 1100) (press :estop 1200))
        {:keys [state dispatch]} (engine/release s2 {:role :estop :time 2200})]
    (is (false? (rt state :estop?)))
    (is (true? (rt state :blackout?)) "dark as after BLACKOUT, so nothing starts by itself")
    (is (nil? dispatch) "no Play")
    (is (= {} (rt state :voices)) "no bed")
    (is (empty? (playing state)))
    (is (false? (get-in state [:playback :playing?])))
    (is (not (fx-on? state (tg/fk 0 3))) "no FX set")
    (is (= 2200 (rt state :entered-at)) "the vibe's time counts from here")))

(deftest blackout-stops-all-light-at-every-press-test
  (let [s0 (-> (two-looks) (press :hit 1000) (tap :accent 1100))
        grid (update s0 :playback cue-timing/activate-cue (tg/ck 5 5) :a-grid-run {})
        {:keys [state dispatch]} (engine/press grid {:role :blackout :time 1300})]
    (is (true? (rt state :blackout?)))
    (is (not (rt state :estop?)) "not E-STOP")
    (is (= {:event/type :transport/stop :reason :blackout} dispatch)
        "its reason: while a recording session exists its restart resets no clock")
    (is (= #{(tg/ck 5 5) (tg/ck 0 1)} (playing state)) "HIT and ACCENT stop; the bed and a grid cue the vibe doesn't own stay, held")
    (is (false? (get-in state [:playback :playing?])) "the transport stops in the press's own state")
    (is (= [{} {} #{:bed}] [(rt state :held) (rt state :duck) (set (keys (rt state :voices)))]))
    (is (fx-on? state (tg/fk 0 3)) "the FX set stays, held with the look")
    (testing "every press does it again, and a release or a hold brings nothing back"
      (let [again (engine/press state {:role :blackout :time 1400})]
        (is (true? (rt (:state again) :blackout?)))
        (is (= (:playback state) (:playback (:state again))))
        (is (= {:state (:state again)} (engine/release (:state again) {:role :blackout :time 9000})))))
    (testing "a HIT after it brings the held cues back with it"
      (let [s (press state :hit 2000)]
        (is (some? (rt s :voices :hit)))
        (is (true? (get-in s [:playback :playing?])))
        (is (= #{(rt s :voices :hit :cell) (tg/ck 5 5) (tg/ck 0 1)} (playing s)))))
    (testing "VIBE goes on to the next vibe, its look lights, and the held grid cue with it"
      (let [s (-> state (press :vibe 2000) (release :vibe 2100))]
        (is (= :vibe-2 (rt s :current)))
        (is (true? (get-in s [:playback :playing?])))
        (is (= #{(tg/ck 5 5) (tg/ck 1 1)} (playing s)))))
    (testing "a solo FLASH's ducked bed comes back, held with the rest"
      (let [s (-> (two-looks)
                  (with-vibe :vibe-1 {:flash {:cue (tg/ck 6 0) :fx [] :solo? true}})
                  (tap :hit 1000)
                  (press :flash 1100)
                  (press :blackout 1200))]
        (is (= (tg/ck 0 1) (rt s :voices :bed :cell)))
        (is (contains? (playing s) (tg/ck 0 1)))
        (is (not (contains? (playing s) (tg/ck 6 0))) "the flash's cue stops")
        (is (false? (get-in s [:playback :playing?])))))
    (testing "Play: everything held plays again"
      (let [s (play-back state)]
        (is (= (tg/ck 0 1) (rt s :voices :bed :cell)))
        (is (fx-on? s (tg/fk 0 3)))
        (is (= #{(tg/ck 5 5) (tg/ck 0 1)} (playing s)))))))

(deftest estop-on-is-idempotent-test
  (let [s0 (-> (two-looks) (tap :hit 1000))
        on (engine/estop-on s0 {})]
    (is (= (engine/press s0 {:role :estop :time 1100}) on) "off: the same as a press")
    (is (true? (rt (:state on) :estop?)))
    (is (= {:state (:state on)} (engine/estop-on (:state on) {})) "on: nothing, never off")))

(deftest estop-on-for-a-wake-says-why-test
  (let [s0 (-> (two-looks) (tap :hit 1000))
        {:keys [state dispatch dispatch-later]} (engine/estop-on s0 {:reason :wake :gap-ms 192000})
        notice (get-in state [:ui :notice])]
    (is (true? (rt state :estop?)))
    (is (= {:event/type :transport/stop :reason :estop} dispatch) "dark as any E-STOP")
    (is (= {:level :warning
            :text "The computer was asleep for 3 min 12 s: E-STOP is on. Hold E-STOP for 1 s to clear it."}
           (select-keys notice [:level :text])))
    (is (= {:event/type :ui/clear-notice :id (:id notice)} (:event dispatch-later)))
    (testing "the gap in words"
      (doseq [[gap-ms words] [[7400 "7 s"] [60000 "1 min"] [192000 "3 min 12 s"] [3725000 "1 h 2 min"]]]
        (is (= (str "The computer was asleep for " words ": E-STOP is on. Hold E-STOP for 1 s to clear it.")
               (get-in (engine/estop-on s0 {:reason :wake :gap-ms gap-ms}) [:state :ui :notice :text])))))
    (testing "on already: nothing"
      (is (= {:state state} (engine/estop-on state {:reason :wake :gap-ms 9000}))))
    (testing "any other reason: no notice"
      (is (nil? (get-in (engine/estop-on s0 {}) [:state :ui :notice]))))))

(deftest a-press-while-on-starts-a-hold-test
  (let [dark (-> (two-looks) (tap :hit 1000) (press :estop 1100))
        {:keys [state dispatch]} (engine/press dark {:role :estop :time 9500 :src :pad})]
    (is (= {:estop {:at 9500 :src :pad}} (rt state :held)) "the hold, timed from the press")
    (is (true? (rt state :estop?)) "still on")
    (is (= (:playback dark) (:playback state)))
    (is (nil? dispatch))))

(deftest a-hold-of-a-second-clears-estop-test
  (let [dark (-> (two-looks) (tap :hit 1000) (press :estop 1100) (press :estop 9500))
        {:keys [state dispatch]} (engine/release dark {:role :estop :time (+ 9500 engine/clear-hold-ms)})]
    (is (= 1000 engine/clear-hold-ms))
    (is (false? (rt state :estop?)))
    (is (= {} (rt state :held)))
    (is (= 10500 (rt state :entered-at)))
    (is (nil? (rt state :voices :bed)) "no bed comes back")
    (is (nil? dispatch))))

(deftest a-short-or-lost-hold-never-clears-test
  (let [dark (-> (two-looks) (tap :hit 1000) (press :estop 1100))
        held (:state (engine/press dark {:role :estop :time 5000 :src :pad}))]
    (testing "a tap: nothing but the notice"
      (let [{:keys [state]} (engine/release held {:role :estop :time 5999})]
        (is (true? (rt state :estop?)))
        (is (= {} (rt state :held)))
        (is (= "E-STOP is on. Hold E-STOP for 1 s to clear it." (get-in state [:ui :notice :text])))))
    (testing "focus lost: the hold goes and it stays on"
      (doseq [event [{:only :pad :time 7000} {:only nil :time 7000}]]
        (let [state (:state (engine/release-all held event))]
          (is (true? (rt state :estop?)) (pr-str event))
          (is (= {} (rt state :held)) (pr-str event)))))
    (testing "the watchdog reports an E-STOP held past its limit, and its release only lets go"
      (is (some #{{:event/type :vibe/release :role :estop :reason :watchdog}} (watchdog/due held 66000 {})))
      (let [{:keys [state]} (engine/release held {:role :estop :reason :watchdog :time 66000})]
        (is (true? (rt state :estop?)))
        (is (= {} (rt state :held)))
        (is (= {:role :estop :why :stuck-key} (rt state :problem)))))))

(deftest empty-pool-reports-a-problem-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0) (tg/ck 2 0)] :select :shuffle :mode :decay :beats 1.0}})
               (update-in [:chains :cue-chains] dissoc (tg/cid 1 0))
               (tg/assoc-cue-in (tg/ck 2 0) [:items] []))]
    (is (= [(tg/ck 0 0)] (rt (tap s0 :hit 1000) :bags [:vibe-1 :hit] :items)) "the bag is over the one playable cell")
    (is (= #{(tg/ck 0 0)} (set (map #(rt % :voices :hit :cell) (rest (reductions #(tap %1 :hit %2) s0 [1000 2000 3000])))))
        "and plays it every time")
    (let [s1 (press s0 :accent 900)
          empty (update-in s1 [:chains :cue-chains] dissoc (tg/cid 0 0))
          s2 (press empty :hit 1000)]
      (is (= {:role :hit :why :empty-pool} (rt s2 :problem)))
      (is (= (-> empty
                 (assoc-in [:vibe-runtime :problem] {:role :hit :why :empty-pool})
                 (assoc-in [:vibe-runtime :last-hit-at] 1000)
                 (assoc-in [:playback :pulses :hit] {:id 1 :held? true :src :input}))
             s2)
          "nothing changes but :problem, HIT's pulse and :last-hit-at (the phrase gap): nothing plays, the engine holds nothing")
      (is (= {:event/type :timing/tap-tempo :input-time 1000} (:dispatch (engine/press empty {:role :hit :time 1000})))
          "and HIT still taps the tempo")
      (is (nil? (rt (press s2 :accent 1100) :problem)) "until the next good press"))
    (testing "a flash with neither a cue nor effect cells"
      (is (= {:role :flash :why :empty-pool}
             (rt (press (with-vibe s0 :vibe-1 {:flash {:cue nil :fx [] :solo? true}}) :flash 1000) :problem))))
    (testing "no vibes at all"
      (let [none (assoc-in s0 [:config :vibes] library/empty-library)]
        (is (= {:why :no-vibes} (rt (press none :hit 1000) :problem)))
        (is (empty? (playing (press none :hit 1000))))))))

(deftest gate-mode-stops-on-any-release-test
  (let [s1 (-> (starter)
               (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0)] :select :shuffle :mode :gate}})
               (press :hit 1000))
        {:keys [cell run]} (rt s1 :voices :hit)]
    (is (= {:run run} (intent s1 cell)) "no decay: it plays while held")
    (is (nil? (intent (release s1 :hit 1050) cell)) "even a quick tap stops it")))

(deftest sustain-mode-stays-until-replaced-test
  (let [s1 (-> (starter)
               (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0)] :select :shuffle :mode :sustain}})
               (press :hit 1000)
               (release :hit 1400))
        {c1 :cell r1 :run} (rt s1 :voices :hit)]
    (is (= {:run r1} (intent s1 c1)) "held 400 ms and let go: still on")
    (let [s2 (press s1 :hit 2000)
          {c2 :cell r2 :run} (rt s2 :voices :hit)]
      (is (nil? (intent s2 c1)) "replaced")
      (is (= {:run r2} (intent s2 c2))))))

(deftest releasing-hit-leaves-accent-playing-test
  (let [s (-> (starter)
              (press :hit 0)
              (press :accent 1000)
              (release :accent 1050)
              (release :hit 1100))]
    (is (nil? (rt s :voices :hit)) "held 1.1 s: cut")
    (is (= #{(tg/ck 4 0)} (playing s)) "beyond-vibe releasing_main_does_not_cut_sub_cue")
    (is (false? (:hold? (intent s (tg/ck 4 0)))))))

(deftest flash-release-stops-its-own-voice-after-a-vibe-change-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-2 {:flash {:cue nil :fx [(tg/fk 0 3)] :solo? false}})
               (tap :hit 0)
               (press :flash 100))
        s1 (-> s0 (press :vibe 200) (release :vibe 300))
        s2 (release s1 :flash 400)]
    (is (contains? (playing s0) (tg/ck 6 0)))
    (is (= :vibe-2 (rt s1 :current)))
    (is (nil? (intent s2 (tg/ck 6 0))) "vibe-1's solo flash stops, though vibe-2's flash is effect cells")
    (is (not (fx-on? s2 (tg/fk 0 3))) "and vibe-2's flash isn't touched")
    (is (nil? (rt s2 :voices :flash)))
    (is (empty? (rt s2 :duck)))))

(deftest vibe-tap-next-keeps-the-lock-test
  (let [s (-> (starter)
              (press :vibe 0) (release :vibe 800)
              (press :vibe 1000) (release :vibe 1100))]
    (is (= :vibe-2 (rt s :current)))
    (is (= :locked (rt s :rotation)))))

(deftest sequence-select-walks-in-order-test
  (let [s0 (with-vibe (starter) :vibe-1 {:hit {:cells [(tg/ck 3 0) (tg/ck 0 0) (tg/ck 2 0)] :select :sequence :mode :decay :beats 1.0}})
        cells (map #(rt % :voices :hit :cell) (rest (reductions #(tap %1 :hit %2) s0 (range 1000 8000 1000))))]
    (is (= [(tg/ck 3 0) (tg/ck 0 0) (tg/ck 2 0) (tg/ck 3 0) (tg/ck 0 0) (tg/ck 2 0) (tg/ck 3 0)] cells))))

(deftest never-stops-someone-elses-cue-test
  (let [s1 (-> (starter) (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0)] :select :sequence :mode :decay :beats 1.0}})
               (press :hit 1000))
        theirs (update s1 :playback cue-timing/activate-cue (tg/ck 0 0) :their-run {})]
    (testing "the release finds the voice's run gone"
      (let [s (release theirs :hit 1400)]
        (is (= {:run :their-run} (intent s (tg/ck 0 0))))
        (is (nil? (rt s :voices :hit)))))
    (testing "nor does the next press stop it"
      (let [s (-> theirs (release :hit 1050) (press :hit 2000))]
        (is (= {:run :their-run} (intent s (tg/ck 0 0))))
        (is (= (tg/ck 1 0) (rt s :voices :hit :cell)))))
    (testing "nor does BLACKOUT, which stops the keys' voices"
      (let [s (press theirs :blackout 1500)]
        (is (= {:run :their-run} (intent s (tg/ck 0 0))))
        (is (nil? (rt s :voices :hit)))))
    (testing "nor does leaving a vanished vibe's look, which stops its bed"
      (let [s0 (-> (starter) (with-vibe :vibe-2 {:bed (tg/ck 1 1)}) (press :vibe 0) (release :vibe 100))
            gone (-> s0
                     (update :playback cue-timing/activate-cue (tg/ck 1 1) :their-run {})
                     (update-in [:config :vibes :library] dissoc :vibe-2)
                     (assoc-in [:config :vibes :order] [:vibe-1]))
            s (press gone :hit 1000)]
        (is (= (tg/ck 1 1) (rt s0 :voices :bed :cell)))
        (is (= :vibe-1 (rt s :current)))
        (is (= {:run :their-run} (intent s (tg/ck 1 1))))))))

(deftest vanished-vibe-falls-back-test
  (let [s1 (-> (starter) (with-vibe :vibe-2 {:bed (tg/ck 1 1)}) (press :vibe 0) (release :vibe 100))
        gone (-> s1
                 (update-in [:config :vibes :library] dissoc :vibe-2)
                 (assoc-in [:config :vibes :order] [:vibe-1]))
        s2 (press gone :hit 1000)]
    (is (= [:vibe-2 (tg/ck 1 1)] [(rt s1 :current) (rt s1 :voices :bed :cell)]))
    (is (= [:vibe-1 1000] [(rt s2 :current) (rt s2 :entered-at)]) "the first of :order")
    (is (contains? pool-1 (rt s2 :voices :hit :cell)))
    (is (nil? (intent s2 (tg/ck 1 1))) "the gone vibe's bed stops")
    (testing "with no vibes left: a problem, no exception"
      (let [none (assoc-in gone [:config :vibes] library/empty-library)]
        (doseq [role [:hit :accent :flash]]
          (is (= {:why :no-vibes} (rt (press none role 2000) :problem)) (str role)))
        (is (= {:why :no-vibes} (rt (-> none (press :vibe 2000) (release :vibe 2100)) :problem)))))))

(deftest same-input-same-output-test
  (let [s (-> (two-looks) (tap :hit 1000) (press :flash 1100))
        events [[engine/press {:role :hit :time 2000}]
                [engine/press {:role :accent :time 2000}]
                [engine/release {:role :flash :time 2000}]
                [engine/press {:role :blackout :time 2000}]
                [engine/select {:vibe :vibe-2 :time 2000}]
                [engine/release-all {:only nil :time 2000}]]]
    (doseq [[f event] events]
      (is (= (f s event) (f s event)) (pr-str event)))
    (let [s (starter)]
      (is (= (press s :hit 1000) (press s :hit 1000)) "picks and run ids alike")
      (is (not= (rt (press s :hit 1000) :bags) (rt (press s :hit 1001) :bags))
          "the bag's seed is the press's time"))))

(deftest stale-voices-are-forgotten-test
  (let [s1 (tap (starter) :hit 1000)
        {:keys [cell run]} (rt s1 :voices :hit)
        ended (:state (handlers/handle-event {:event/type :show-clock/cue-ended :cell cell :run run
                                              :position-ids {:restart nil :seek nil} :state s1}))]
    (is (nil? (intent ended cell)) "the clock ended its run")
    (is (nil? (rt (press ended :accent 1500) :voices :hit)) "the next event forgets the voice")
    (testing "a flash whose cue went keeps its effect cells to switch off"
      (let [s (-> (with-vibe (starter) :vibe-1 {:flash {:cue (tg/ck 6 0) :fx [(tg/fk 0 3)] :solo? false}})
                  (press :flash 1000)
                  (update :playback cue-timing/deactivate-cue (tg/ck 6 0)))
            s' (press s :hit 1100)]
        (is (= {:fx [(tg/fk 0 3)] :fx-on [(tg/fk 0 3)] :solo? false} (rt s' :voices :flash)))
        (is (not (fx-on? (release s' :flash 1200) (tg/fk 0 3))))))))

(deftest hit-during-a-solo-flash-waits-for-its-release-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0)] :select :sequence :mode :sustain}})
               (press :flash 1000))
        {:keys [state dispatch]} (engine/press s0 {:role :hit :time 1100})]
    (is (= #{(tg/ck 6 0)} (playing state)) "the solo flash plays alone (beyond-vibe janitor.rs:27-40)")
    (is (= {:hit {:mode :sustain}} (rt state :duck)) "a :sustain press waits for the flash")
    (is (= (rt s0 :bags) (rt state :bags)) "and picks nothing yet: no cell loses its turn")
    (is (= {:at 1100 :src :input} (rt state :held :hit)))
    (is (= {:event/type :timing/tap-tempo :input-time 1100} dispatch) "the press still taps")
    (is (= {(tg/ck 0 0) [:sustain]} (let [s (release state :flash 1200)]
                                {(rt s :voices :hit :cell) [(rt s :voices :hit :mode)]}))
        "it picks and starts when the flash lets go")
    (testing "a :decay press is lost, and leaves the bag as it was"
      (let [s1 (-> (starter) (tap :hit 0) (press :flash 1000))
            {:keys [state dispatch]} (engine/press s1 {:role :hit :time 1100})
            s (-> state (release :hit 1150) (release :flash 1200))]
        (is (= (rt s1 :bags) (rt state :bags)))
        (is (= {:at 1100 :src :input} (rt state :held :hit)))
        (is (= {:event/type :timing/tap-tempo :input-time 1100} dispatch))
        (is (empty? (playing s)))
        (is (= (rt s1 :bags) (rt s :bags)))))
    (testing "a :gate press let go of before the flash plays nothing"
      (let [s (-> (starter)
                  (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0)] :select :sequence :mode :gate}})
                  (press :flash 1000) (press :hit 1100) (release :hit 1200) (release :flash 1300))]
        (is (empty? (playing s)))
        (is (nil? (rt s :bags [:vibe-1 :hit])))))))

(deftest flash-and-fx-set-share-an-effect-cell-test
  (let [flash {:cue nil :fx [(tg/fk 0 3)] :solo? false}
        s0 (-> (starter)
               (with-vibe :vibe-1 {:flash flash})
               (with-vibe :vibe-2 {:fx [(tg/fk 0 3)] :flash flash})
               (tap :hit 0))]
    (testing "switched on by the flash, then the vibe's FX set wants it: it stays on after the flash"
      (let [s (-> s0 (press :flash 100) (press :vibe 200) (release :vibe 300) (release :flash 400))]
        (is (= :vibe-2 (rt s :current)))
        (is (fx-on? s (tg/fk 0 3)))
        (is (= [(tg/fk 0 3)] (rt s :fx-on)))))
    (testing "the FX set's, and the held flash wants it: it stays on until the flash lets go"
      (let [s1 (-> s0 (press :vibe 100) (release :vibe 200) (press :flash 300) (press :vibe 400) (release :vibe 500))]
        (is (= :vibe-1 (rt s1 :current)))
        (is (fx-on? s1 (tg/fk 0 3)))
        (is (not (fx-on? (release s1 :flash 600) (tg/fk 0 3))))))))

(deftest release-all-lets-go-of-one-source-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-1 {:flash {:cue (tg/ck 6 0) :fx [] :solo? false}})
               (press :hit 1000)
               (#(:state (engine/press % {:role :flash :time 1010 :src :pad})))
               (press :vibe 1020))
        s1 (:state (engine/release-all s0 {:only :pad :time 1030}))]
    (is (= #{:hit :vibe} (set (keys (rt s1 :held)))) "only the pad's hold")
    (is (nil? (intent s1 (tg/ck 6 0))))
    (is (some? (rt s1 :voices :hit)))
    (let [s2 (:state (engine/release-all s1 {:only nil :time 1040}))]
      (is (empty? (rt s2 :held)))
      (is (empty? (playing s2)) "a held HIT is cut, however short")
      (is (= :vibe-1 (rt s2 :current)) "and VIBE neither switches nor locks")
      (is (= :active (rt s2 :rotation))))))

(deftest release-all-lets-go-of-some-roles-test
  (testing ":roles: the keys of an input that can't send their releases any more hold those (events/handlers/triggers.clj)"
    (let [s0 (-> (starter)
                 (press :hit 1000)
                 (press :accent 1005)
                 (press :vibe 1020))
          s1 (:state (engine/release-all s0 {:only :input :roles #{:hit :vibe} :time 1030}))]
      (is (= #{:accent} (set (keys (rt s1 :held)))) "ACCENT's key holds on")
      (is (nil? (rt s1 :voices :hit)) "HIT is cut")
      (is (some? (rt s1 :voices :accent)))
      (is (= [false true] (mapv #(get-in s1 [:playback :pulses % :held?]) [:hit :accent])) "the pulses with them")
      (is (= :vibe-1 (rt s1 :current)) "VIBE neither switches nor locks")
      (is (= :active (rt s1 :rotation)))
      (is (= s1 (:state (engine/release-all s1 {:only :input :roles #{:hit} :time 1040}))) "HIT again: nothing to let go"))))

(deftest a-pulse-goes-with-its-own-source-test
  (let [press-from (fn [s src t] (:state (engine/press s {:role :hit :time t :src src})))
        empty-pool #(assoc-in % [:config :vibes :library :vibe-1 :hit :cells] [])
        let-go-of-input (fn [s]
                          [["the input's keys retired" (:state (engine/release-all s {:only :input :roles #{:hit} :time 3000}))]
                           ["the input's key's binding gone"
                            (engine/release-unbound s {{:source :midi :channel 0 :note 36} {:type :vibe :role :hit}} 3000)]])
        pulse-src (fn [s] (select-keys (get-in s [:playback :pulses :hit]) [:held? :src]))]
    (testing "a pad holds HIT, then an input's press plays nothing: the pulse is the input's"
      (let [s (-> (starter) (press-from :pad 1000) empty-pool (press-from :input 2000))]
        (is (= :pad (rt s :held :hit :src)))
        (is (= {:held? true :src :input} (pulse-src s)))
        (doseq [[what s'] (let-go-of-input s)]
          (testing (str what ": the pad's hold stays, and so does the pulse, with that hold")
            (is (= :pad (rt s' :held :hit :src)))
            (is (= {:held? true :src :input} (pulse-src s')))))))
    (testing "an input holds HIT, then a pad's press plays nothing: the pulse is the pad's"
      (let [s (-> (starter) (press-from :input 1000) empty-pool (press-from :pad 2000))]
        (is (= :input (rt s :held :hit :src)))
        (is (= {:held? true :src :pad} (pulse-src s)))
        (doseq [[what s'] (let-go-of-input s)]
          (testing (str what ": the input's hold goes, the pad's pulse stays")
            (is (nil? (rt s' :held :hit)))
            (is (= {:held? true :src :pad} (pulse-src s')))
            (is (= {:held? false} (pulse-src (release s' :hit 4000))) "until the pad's release")))))))

(defn- edited
  [state t f & args]
  (let [was (get-in state [:config :vibes])]
    (engine/reconcile (assoc-in state [:config :vibes] (apply f was args)) was t)))

(defn- select [state id t] (:state (engine/select state {:vibe id :time t})))

(deftest removing-the-current-vibe-leaves-its-look-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-1 {:fx [(tg/fk 0 3)] :bed (tg/ck 0 1)})
               (with-vibe :vibe-2 {:fx [(tg/fk 1 3)] :bed (tg/ck 1 1)})
               (tap :hit 1000))
        hit (rt s0 :voices :hit)
        s1 (edited s0 2000 library/remove-vibe :vibe-1)]
    (is (and (fx-on? s0 (tg/fk 0 3)) (some? (intent s0 (tg/ck 0 1)))) "vibe-1's look: its FX set and its bed")
    (is (not (fx-on? s1 (tg/fk 0 3))) "its FX set goes off")
    (is (nil? (intent s1 (tg/ck 0 1))) "its bed stops")
    (is (= [:vibe-2 2000] [(rt s1 :current) (rt s1 :entered-at)]) "the first of :order takes over")
    (is (and (fx-on? s1 (tg/fk 1 3)) (= (tg/ck 1 1) (rt s1 :voices :bed :cell))) "with its look")
    (is (= (:run hit) (:run (intent s1 (:cell hit)))) "a decaying HIT plays out, as after a switch")
    (testing "the last vibe: its look goes, and nothing is current"
      (let [s2 (edited s1 3000 library/remove-vibe :vibe-2)]
        (is (not (fx-on? s2 (tg/fk 1 3))))
        (is (nil? (intent s2 (tg/ck 1 1))))
        (is (nil? (rt s2 :current)))))
    (testing "another vibe: nothing plays differently"
      (is (= (:vibe-runtime s0) (:vibe-runtime (edited s0 2000 library/remove-vibe :vibe-2)))))
    (testing "after BLACKOUT the next vibe is current with its FX set; its bed waits for a vibe change"
      (let [s (-> s0 (press :blackout 1500) (edited 2000 library/remove-vibe :vibe-1))]
        (is (= [:vibe-2 2000] [(rt s :current) (rt s :entered-at)]))
        (is (not (fx-on? s (tg/fk 0 3))))
        (is (fx-on? s (tg/fk 1 3)))
        (is (nil? (rt s :voices :bed)))
        (is (false? (get-in s [:playback :playing?])) "nothing lights")))
    (testing "during E-STOP the next vibe is current, and its look never starts by itself"
      (let [s (-> s0 (press :estop 1500) (edited 2000 library/remove-vibe :vibe-1))]
        (is (= :vibe-2 (rt s :current)))
        (is (not (fx-on? (estop-clear s 2500) (tg/fk 1 3))))))))

(deftest fx-set-edits-switch-the-playing-vibe-test
  (let [s0 (-> (starter) (with-vibe :vibe-1 {:fx [(tg/fk 0 3)]}) (tap :hit 1000))
        s1 (edited s0 2000 library/toggle-fx :vibe-1 :fx (tg/fk 1 3))
        s2 (edited s1 3000 library/toggle-fx :vibe-1 :fx (tg/fk 0 3))]
    (is (and (fx-on? s1 (tg/fk 1 3)) (= [(tg/fk 0 3) (tg/fk 1 3)] (rt s1 :fx-on))) "a cell the FX set gains switches on")
    (is (and (not (fx-on? s2 (tg/fk 0 3))) (= [(tg/fk 1 3)] (rt s2 :fx-on))) "one it loses switches off")
    (testing "a cell switched on by hand stays the user's: added, it isn't the set's to switch off"
      (let [by-hand (tg/assoc-fx-in s0 [1 3] [:active?] true)
            s (edited by-hand 2000 library/toggle-fx :vibe-1 :fx (tg/fk 1 3))]
        (is (= [(tg/fk 0 3)] (rt s :fx-on)))
        (is (fx-on? (edited s 3000 library/toggle-fx :vibe-1 :fx (tg/fk 1 3)) (tg/fk 1 3)))))
    (testing "another vibe's FX set and the flash's effects wait for their turn"
      (is (not (fx-on? (edited s0 2000 library/toggle-fx :vibe-2 :fx (tg/fk 1 3)) (tg/fk 1 3))))
      (is (not (fx-on? (edited s0 2000 library/toggle-fx :vibe-1 :flash-fx (tg/fk 1 3)) (tg/fk 1 3)))))
    (testing "nothing before the first press; after BLACKOUT the set follows at once, and nothing lights"
      (is (not (fx-on? (edited (with-vibe (starter) :vibe-1 {:fx [(tg/fk 0 3)]}) 2000 library/toggle-fx :vibe-1 :fx (tg/fk 1 3)) (tg/fk 1 3))))
      (let [s (-> s0 (press :blackout 1500) (edited 2000 library/toggle-fx :vibe-1 :fx (tg/fk 1 3)))]
        (is (fx-on? s (tg/fk 1 3)))
        (is (false? (get-in s [:playback :playing?])))))
    (testing "a held flash: a cell it switched on becomes the set's, one it asked for stays on until it lets go"
      (let [s (-> (starter)
                  (with-vibe :vibe-1 {:fx [(tg/fk 0 3)] :flash {:cue nil :fx [(tg/fk 0 3) (tg/fk 1 3)] :solo? false}})
                  (tap :hit 1000)
                  (press :flash 1100))
            s1 (edited s 1200 library/toggle-fx :vibe-1 :fx (tg/fk 1 3))
            s2 (edited s1 1300 library/toggle-fx :vibe-1 :fx (tg/fk 0 3))
            s3 (release s2 :flash 1400)]
        (is (= [[(tg/fk 0 3) (tg/fk 1 3)] []] [(rt s1 :fx-on) (rt s1 :voices :flash :fx-on)]))
        (is (= [[(tg/fk 1 3)] [(tg/fk 0 3)]] [(rt s2 :fx-on) (rt s2 :voices :flash :fx-on)]))
        (is (fx-on? s2 (tg/fk 0 3)))
        (is (and (not (fx-on? s3 (tg/fk 0 3))) (fx-on? s3 (tg/fk 1 3))))))))

(deftest bed-edits-restart-the-bed-test
  (let [s0 (-> (starter) (with-vibe :vibe-1 {:bed (tg/ck 0 1)}) (tap :hit 1000))
        bed (rt s0 :voices :bed)
        s1 (edited s0 2000 library/set-single :vibe-1 :bed (tg/ck 1 1))]
    (is (= (tg/ck 0 1) (:cell bed)))
    (is (nil? (intent s1 (tg/ck 0 1))) "the old bed stops")
    (is (and (= (tg/ck 1 1) (rt s1 :voices :bed :cell)) (some? (intent s1 (tg/ck 1 1)))) "the new one plays, as the bed")
    (testing "cleared, it stops"
      (let [s2 (edited s1 3000 library/set-single :vibe-1 :bed nil)]
        (is (nil? (intent s2 (tg/ck 1 1))))
        (is (nil? (rt s2 :voices :bed)))))
    (testing "an edit that leaves the bed as it is doesn't restart it"
      (is (= bed (rt (edited s0 2000 library/rename-vibe :vibe-1 "Calm") :voices :bed))))
    (testing "a bed cell the grid started again is the grid's: it plays on"
      (let [taken (:state (handlers/handle-event {:event/type :grid/activate-key :key (tg/ck 0 1) :time 1500 :state s0}))
            s (edited taken 2000 library/set-single :vibe-1 :bed (tg/ck 1 1))]
        (is (not= (:run bed) (:run (intent taken (tg/ck 0 1)))))
        (is (= (intent taken (tg/ck 0 1)) (intent s (tg/ck 0 1))))
        (is (= (tg/ck 1 1) (rt s :voices :bed :cell)))))
    (testing "Allow audience cues: an audience bed plays only while the vibe allows it"
      (let [crowd (-> s0
                      (tg/assoc-cue-in (tg/ck 1 1) [:target] :crowd)
                      (edited 2000 library/set-single :vibe-1 :bed (tg/ck 1 1)))
            allowed (edited crowd 3000 library/set-role-option :vibe-1 nil :allow-audience? true)]
        (is (nil? (intent crowd (tg/ck 0 1))))
        (is (nil? (intent crowd (tg/ck 1 1))) "not allowed: it doesn't start")
        (is (= (tg/ck 1 1) (rt allowed :voices :bed :cell)))
        (is (nil? (intent (edited allowed 4000 library/set-role-option :vibe-1 nil :allow-audience? false) (tg/ck 1 1))))))
    (testing "while a solo flash holds the bed back, the new bed waits for its release"
      (let [s (-> s0 (press :flash 1500) (edited 2000 library/set-single :vibe-1 :bed (tg/ck 1 1)))]
        (is (nil? (intent s (tg/ck 1 1))))
        (is (= {:cell (tg/ck 1 1)} (rt s :duck :bed)))
        (is (= (tg/ck 1 1) (rt (release s :flash 2500) :voices :bed :cell)))))))

(deftest pool-edits-wait-for-the-next-press-test
  (let [s0 (-> (starter)
               (with-vibe :vibe-1 {:hit {:cells [(tg/ck 0 0) (tg/ck 1 0)] :select :sequence :mode :sustain}})
               (tap :hit 1000))
        {:keys [cell run]} (rt s0 :voices :hit)
        s1 (edited s0 2000 library/toggle-cell :vibe-1 :hit (tg/ck 0 0))]
    (is (= (tg/ck 0 0) cell))
    (is (= run (:run (intent s1 cell))) "the cue a press started plays on")
    (is (= (:vibe-runtime s0) (:vibe-runtime s1)))
    (is (= (tg/ck 1 0) (rt (press s1 :hit 3000) :voices :hit :cell)) "the next press picks from the pool as it is now")))

(deftest edits-after-an-undo-converge-test
  (testing "an undo took the vibe that plays away (an undo runs no handler): the next edit leaves its look"
    (let [s0 (-> (starter) (with-vibe :vibe-2 {:fx [(tg/fk 1 3)]}) (select :vibe-2 1000))
          undone (-> s0 (update-in [:config :vibes :library] dissoc :vibe-2) (update-in [:config :vibes :order] pop))
          s1 (edited undone 2000 library/rename-vibe :vibe-1 "Calm")]
      (is (fx-on? undone (tg/fk 1 3)))
      (is (not (fx-on? s1 (tg/fk 1 3))))
      (is (= :vibe-1 (rt s1 :current)))))
  (testing "an id handed out again after an undo isn't taken for the vibe that played"
    (let [s0 (-> (starter) (edited 1000 library/add-vibe) (with-vibe :vibe-3 {:fx [(tg/fk 1 3)]}) (select :vibe-3 1500))
          undone (assoc-in s0 [:config :vibes] (get-in (starter) [:config :vibes]))
          s1 (edited undone 2000 library/add-vibe)]
      (is (fx-on? s0 (tg/fk 1 3)))
      (is (= :vibe-3 (peek (get-in s1 [:config :vibes :order]))) "the id comes back")
      (is (= :vibe-1 (rt s1 :current)) "but not as the vibe that played")
      (is (not (fx-on? s1 (tg/fk 1 3)))))))

(defn- pulse [state source] (get-in state [:playback :pulses source]))
(defn- pulse-of [state source] (select-keys (pulse state source) [:id :held?]))

(deftest role-press-and-release-write-pulses-test
  (let [s0 (assoc-in (starter) [:playback :pulses :hit] {:id 11 :held? false})
        s1 (press s0 :hit 1000)]
    (is (= {:id 12 :held? true :src :input} (pulse s1 :hit)) "HIT press, the count was 11")
    (is (= {:id 12 :held? false} (pulse (release s1 :hit 1090) :hit)) "its release")
    (is (= {:id 12 :held? false} (pulse (release s1 :hit 1400) :hit)) "a hold's release too")
    (is (= {:id 1 :held? true :src :pad} (pulse (:state (engine/press s0 {:role :accent :time 1000 :src :pad})) :accent)))
    (testing "FLASH, held 2 beats"
      (let [s2 (press s0 :flash 1000)]
        (is (= {:id 1 :held? true} (pulse-of s2 :flash)))
        (is (= {:id 1 :held? false} (pulse-of (release s2 :flash 2000) :flash)))))
    (testing "a release with nothing held changes nothing"
      (is (= s0 (release s0 :hit 1000))))
    (testing "release-all lets go of the pulses its source held, as of the holds"
      (let [s (-> s0 (press :hit 1000) (#(:state (engine/press % {:role :flash :time 1010 :src :pad}))))
            pad (:state (engine/release-all s {:only :pad :time 1030}))]
        (is (= [true false] [(:held? (pulse pad :hit)) (:held? (pulse pad :flash))]))
        (is (= [false false] (mapv #(:held? (pulse (:state (engine/release-all pad {:time 1040})) %)) [:hit :flash])))))))

(deftest every-vibe-switch-pulses-test
  (let [s0 (starter)]
    (testing "a VIBE tap"
      (let [s1 (-> s0 (press :vibe 1000) (release :vibe 1200))]
        (is (= :vibe-2 (rt s1 :current)))
        (is (= {:id 1} (pulse s1 :vibe)))
        (is (= {:id 2} (pulse (-> s1 (press :vibe 1300) (release :vibe 1400)) :vibe)) "and the next, which wraps")))
    (testing ":vibe/select, once per change"
      (let [s1 (:state (engine/select s0 {:vibe :vibe-2 :time 1000}))]
        (is (= {:id 1} (pulse s1 :vibe)))
        (is (= s1 (:state (engine/select s1 {:vibe :vibe-2 :time 1100}))) "the vibe playing: no change, no pulse")))
    (testing "the first press makes the first vibe current: not a change of the performer's"
      (is (nil? (pulse (press s0 :hit 1000) :vibe))))
    (testing "a tap with one vibe goes nowhere"
      (let [one (assoc-in s0 [:config :vibes :order] [:vibe-1])]
        (is (nil? (pulse (-> one (press :hit 900) (press :vibe 1000) (release :vibe 1100)) :vibe)))))))

(deftest lock-toggle-writes-no-pulse-test
  (let [s1 (-> (starter) (tap :hit 900))
        s2 (-> s1 (press :vibe 1000) (release :vibe 1700))]
    (is (= :locked (rt s2 :rotation)))
    (is (= (get-in s1 [:playback :pulses]) (get-in s2 [:playback :pulses])))))

(deftest blackout-and-estop-write-no-pulse-test
  (doseq [role [:blackout :estop]]
    (let [s0 (-> (starter) (tap :accent 900) (press :hit 1000) (press :flash 1100))
          {:keys [state]} (engine/press s0 {:role role :time 1200})]
      (is (= (update-vals (get-in s0 [:playback :pulses]) :id) (update-vals (get-in state [:playback :pulses]) :id))
          (str role " is no press"))
      (is (not-any? #(:held? (pulse state %)) [:hit :accent :flash]) "it lets go of every hold, as of the engine's")))
  (testing "no press pulses during E-STOP, nor a vibe change"
    (let [state (press (-> (starter) (tap :accent 900)) :estop 1200)
          s (-> state (press :hit 1300) (press :flash 1310) (press :vibe 1320) (release :vibe 1330)
                (#(:state (engine/select % {:vibe :vibe-2 :time 1340}))))]
      (is (= :vibe-2 (rt s :current)))
      (is (= (get-in state [:playback :pulses]) (get-in s [:playback :pulses])))
      (is (= (get-in state [:playback :pulses]) (get-in (estop-clear s 1400) [:playback :pulses]))
          "nor E-STOP clearing"))))

(deftest empty-pool-still-pulses-test
  (testing "a press that plays nothing still moves its reactions, and its release ends its hold"
    (let [s0 (-> (starter)
                 (with-vibe :vibe-1 {:hit {:cells [] :select :shuffle :mode :decay :beats 1.0}
                                     :flash {:cue nil :fx [] :solo? true}}))
          {:keys [state dispatch]} (engine/press s0 {:role :hit :time 1000})]
      (is (= {:role :hit :why :empty-pool} (rt state :problem)))
      (is (nil? (rt state :held :hit)) "the engine holds nothing")
      (is (= {:id 1 :held? true :src :input} (pulse state :hit)))
      (is (= {:event/type :timing/tap-tempo :input-time 1000} dispatch) "and HIT taps the tempo (V3)")
      (is (= {:id 1 :held? false} (pulse (release state :hit 1050) :hit)))
      (let [s (press s0 :flash 1000)]
        (is (= {:role :flash :why :empty-pool} (rt s :problem)))
        (is (= {:id 1 :held? false} (pulse (release s :flash 3000) :flash)) "FLASH the same")))))

(deftest no-vibes-still-pulses-test
  (testing "with no vibes at all, HIT still pulses and taps: a Grid-tab player can bind HIT to move effects"
    (let [none (assoc-in (starter) [:config :vibes] library/empty-library)
          {:keys [state dispatch]} (engine/press none {:role :hit :time 1000 :src :pad})]
      (is (= {:why :no-vibes} (rt state :problem)))
      (is (= {:id 1 :held? true :src :pad} (pulse state :hit)))
      (is (= {:event/type :timing/tap-tempo :input-time 1000} dispatch))
      (is (= {:id 1 :held? false} (pulse (release state :hit 1100) :hit)))
      (is (= {:id 1 :held? false} (pulse (release (press none :accent 1000) :accent 1100) :accent))))))

(deftest hit-skips-the-tap-while-link-sync-is-on-test
  (let [linked (update-in (starter) [:backend :link] assoc :link-enabled? true :sync-enabled? true)
        {:keys [state dispatch]} (engine/press linked {:role :hit :time 1000})
        button (fn [s t] (:state (handlers/handle-event {:event/type :timing/tap-tempo :time t :state s})))]
    (is (nil? dispatch) "with Link sync on the tempo is Link's, not the hits'")
    (is (= :timing/tap-tempo
           (get-in (engine/press (assoc-in linked [:backend :link :link-enabled?] false)
                                 {:role :hit :time 1000}) [:dispatch :event/type]))
        "turning Link off restores HIT tap tempo even with the sync preference still checked")
    (is (some? (rt state :voices :hit)) "the press plays as ever")
    (is (= {:id 1 :held? true :src :input} (pulse state :hit)))
    (is (= (:timing linked) (:timing (-> linked (button 1000) (button 1500))))
        "nor does the TAP button: following Link, a tap does nothing")
    (is (= [1000 1500] (get-in (-> linked (assoc-in [:backend :link :link-enabled?] false) (button 1000) (button 1500))
                               [:timing :tap :taps]))
        "with Link off it taps again")))

(deftest hit-skips-the-tap-when-the-setting-is-off-test
  (let [{:keys [state dispatch]} (engine/press (assoc-in (starter) [:config :vibes :settings :hit-taps-tempo?] false)
                                               {:role :hit :time 1000})]
    (is (nil? dispatch))
    (is (some? (rt state :voices :hit)) "the press plays as ever")
    (is (= {:event/type :timing/tap-tempo :input-time 1000} (:dispatch (engine/press (starter) {:role :hit :time 1000})))
        "on, the default, it taps")))

(defn- crowd-rig
  []
  (-> (starter)
      (assoc :projectors {:p1 {:name "P1" :host "10.0.0.1" :zone-groups [] :enabled? true}
                          :p5 {:name "P5" :host "10.0.0.5" :zone-groups [] :tags #{:crowd-scanning} :enabled? true
                               :exclude-from-all? true}})
      (tg/with-fx [2 3] {:active? false :items [{:id :rr :effect-id :reroute :enabled? true
                                                 :params {:table {:auto.laser/p1 :auto.laser/p5}}}]})))

(deftest audience-reroute-cell-is-not-switched-on-test
  (let [s (-> (crowd-rig)
              (with-vibe :vibe-1 {:fx [(tg/fk 0 3) (tg/fk 2 3)]})
              (tap :hit 1000))]
    (is (fx-on? s (tg/fk 0 3)) "the rest of the FX set comes on")
    (is (not (fx-on? s (tg/fk 2 3))) "the Reroute that can reach the crowd doesn't")
    (is (= [(tg/fk 0 3)] (rt s :fx-on)) "and isn't the set's")
    (testing "a vibe change to it, and back"
      (let [s (-> (crowd-rig)
                  (with-vibe :vibe-2 {:fx [(tg/fk 2 3)]})
                  (tap :hit 1000)
                  (tap :vibe 2000))]
        (is (= :vibe-2 (rt s :current)))
        (is (not (fx-on? s (tg/fk 2 3))))))))

(deftest allowed-audience-cell-switches-on-test
  (let [s (-> (crowd-rig)
              (with-vibe :vibe-1 {:fx [(tg/fk 0 3) (tg/fk 2 3)] :allow-audience? true})
              (tap :hit 1000))]
    (is (fx-on? s (tg/fk 2 3)))
    (is (= [(tg/fk 0 3) (tg/fk 2 3)] (rt s :fx-on)))
    (is (nil? (rt s :problem))))
  (testing "allowing it while the vibe plays switches it on; taking that back switches it off"
    (let [s0 (-> (crowd-rig) (with-vibe :vibe-1 {:fx [(tg/fk 2 3)]}) (tap :hit 1000))
          allow (fn [s v] (edited s 1500 assoc-in [:library :vibe-1 :allow-audience?] v))]
      (is (not (fx-on? s0 (tg/fk 2 3))))
      (let [s1 (allow s0 true)]
        (is (fx-on? s1 (tg/fk 2 3)))
        (is (not (fx-on? (allow s1 false) (tg/fk 2 3))))))))

(deftest refused-cell-is-reported-test
  (testing "the FX set's"
    (let [s (-> (crowd-rig) (with-vibe :vibe-1 {:fx [(tg/fk 2 3)]}) (tap :hit 1000))]
      (is (= {:why :audience-fx :cell (tg/fk 2 3)} (rt s :problem)))
      (is (some? (rt s :voices :hit)) "HIT played its cue all the same")))
  (testing "the flash's: its cue plays, the Reroute stays off, and no pad says it had nothing to play"
    (let [s (-> (crowd-rig)
                (with-vibe :vibe-1 {:flash {:cue (tg/ck 6 0) :fx [(tg/fk 0 3) (tg/fk 2 3)] :solo? true}})
                (press :flash 1000))]
      (is (some? (intent s (tg/ck 6 0))))
      (is (fx-on? s (tg/fk 0 3)))
      (is (not (fx-on? s (tg/fk 2 3))))
      (is (= {:why :audience-fx :cell (tg/fk 2 3)} (rt s :problem)))))
  (testing "a flash of the refused cell only: nothing to play, and why"
    (let [s (-> (crowd-rig)
                (with-vibe :vibe-1 {:flash {:cue nil :fx [(tg/fk 2 3)] :solo? true}})
                (press :flash 1000))]
      (is (not (fx-on? s (tg/fk 2 3))))
      (is (= {:why :audience-fx :cell (tg/fk 2 3)} (rt s :problem))))))

(deftest manual-toggle-is-not-blocked-test
  (let [s (-> (crowd-rig) (with-vibe :vibe-1 {:fx [(tg/fk 2 3)]}) (tap :hit 1000))
        on (:state (handlers/handle-event {:event/type :effects/toggle-cell :col 2 :row 3 :state s}))]
    (is (fx-on? on (tg/fk 2 3)) "a click on the Effects grid is a decision: it isn't blocked")))

(deftest hit-doesnt-tap-the-tempo-while-recording-test
  (let [s (assoc-in (starter) [:config :vibes :settings :hit-taps-tempo?] true)]
    (is (= :timing/tap-tempo (get-in (engine/press s {:role :hit :time 1000}) [:dispatch :event/type]))
        "no session: it taps, as hit-press-starts-a-pool-cue-test pins")
    (doseq [sess [{:id :rec-1} {:id :rec-1 :stop {:t 900 :why :toggle}}]]
      (let [{:keys [state dispatch]} (engine/press (assoc-in s [:recording :session] sess) {:role :hit :time 1000})]
        (is (nil? dispatch) (str "a session " (pr-str sess) ": no tap"))
        (is (some? (rt state :voices :hit)) "it still plays")
        (is (= 1 (get-in state [:playback :pulses :hit :id])) "pulses")
        (is (= 1000 (rt state :last-hit-at)))))))
