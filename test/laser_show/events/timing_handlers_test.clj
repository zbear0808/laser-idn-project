(ns laser-show.events.timing-handlers-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.timing :as timing]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.shows :as shows]
            [laser-show.triggers.tap-tempo :as tap])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(deftest timing-set-bpm-test
  (testing "Set BPM updates state"
    (let [state {:timing {:bpm 120.0}}
          event {:event/type :timing/set-bpm
                 :bpm 140
                 :state state}
          result (timing/handle event)]
      (is (= 140.0 (get-in result [:state :timing :bpm])))
      (is (double? (get-in result [:state :timing :bpm])))))
  (testing "While the app follows Link's tempo a typed BPM changes nothing; Link on without Sync BPM, or Sync BPM kept with Link off, it sets"
    (let [state {:timing {:bpm 128.0}
                 :config {:tempo-source :link}
                 :backend {:link {:carabiner-connected? true :link-enabled? true}}}
          set-bpm #(:state (timing/handle {:event/type :timing/set-bpm :bpm 140 :state %}))]
      (is (identical? state (set-bpm state)))
      (doseq [[off value] [[[:config :tempo-source] :manual] [[:backend :link :link-enabled?] false]]]
        (is (= 140.0 (get-in (set-bpm (assoc-in state off value)) [:timing :bpm])) (pr-str off))))))

(defn- taps
  [times]
  (reduce tap/tap (tap/make) times))

(deftest timing-tap-tempo-test
  (testing "one tap makes no tempo"
    (let [state {:timing {:bpm 90.0 :tap (tap/make)}}
          result (timing/handle {:event/type :timing/tap-tempo :state state :time 1000})]
      (is (= [1000] (get-in result [:state :timing :tap :taps])))
      (is (= 90.0 (get-in result [:state :timing :bpm])))
      (is (= [:state] (keys result)))))
  (testing "two taps set the BPM in the same state"
    (let [state {:timing {:bpm 90.0 :tap (taps [1000])}}
          result (timing/handle {:event/type :timing/tap-tempo :state state :time 1500})]
      (is (= [1000 1500] (get-in result [:state :timing :tap :taps])))
      (is (= 120.0 (get-in result [:state :timing :bpm])))))
  (testing "a tap after a pause keeps the BPM set since the last taps"
    (let [state {:timing {:bpm 90.0 :tap (taps [1000 1500])}}
          result (timing/handle {:event/type :timing/tap-tempo :state state :time 4000})]
      (is (= 90.0 (get-in result [:state :timing :bpm]))))))

(defn- tap [state t]
  (:state (timing/handle {:event/type :timing/tap-tempo :state state :time t})))

(deftest tap-pointer-taps-on-primary-press-test
  (let [mouse (fn [type button] (MouseEvent. type 1.0 1.0 1.0 1.0 button 1 false false false false
                                             true false false false false true nil))
        state {:timing {:bpm 90.0 :tap (tap/make)} :playback {}}
        handle #(:state (timing/handle {:event/type :timing/tap-pointer :fx/event %1 :state %2 :time %3}))
        s1 (handle (mouse MouseEvent/MOUSE_PRESSED MouseButton/PRIMARY) state 1000)]
    (is (= [1000] (get-in s1 [:timing :tap :taps])))
    (is (identical? s1 (handle (mouse MouseEvent/MOUSE_RELEASED MouseButton/PRIMARY) s1 1100)))
    (is (identical? s1 (handle (mouse MouseEvent/MOUSE_PRESSED MouseButton/SECONDARY) s1 1200)))))

(deftest bounced-tap-requests-no-align-test
  (let [s1 (tap {:timing {:tap (tap/make)} :playback {}} 2000)
        s2 (tap s1 2050)]
    (is (uuid? (get-in s1 [:playback :requests :align :id])))
    (is (identical? s1 s2) "50 ms after the last tap: a bounce, which moves neither the tempo nor the beat phase")
    (is (not= (get-in s1 [:playback :requests :align]) (get-in (tap s1 2100) [:playback :requests :align]))
        "100 ms after it: a tap, which aligns")))

(deftest input-time-wins-over-time-test
  (let [state {:timing {:bpm 90.0 :tap (tap/make)}}
        handle #(:state (timing/handle (assoc %2 :event/type :timing/tap-tempo :state %1)))
        s1 (handle state {:time 5000 :input-time 1000})
        s2 (handle s1 {:time 5100 :input-time 1500})]
    (is (= [1000 1500] (get-in s2 [:timing :tap :taps])) "the input's own time, not when the tap was handled")
    (is (= 120.0 (get-in s2 [:timing :bpm])) "handled 100 ms apart, pressed 500 ms apart")
    (is (= [1000 1500 2000] (get-in (handle s2 {:time 2000}) [:timing :tap :taps])) "with no input time, the pipeline's")))

(deftest taps-do-nothing-while-the-app-follows-link-test
  (let [state {:timing {:bpm 128.0 :tap (taps [1000])} :playback {}
               :config {:tempo-source :link}
               :backend {:link {:carabiner-connected? true :link-enabled? true}}}]
    (is (identical? state (tap state 1500))
        "following Link's tempo: no tap kept, no tempo from it, no realign of the beat")
    (is (identical? state (:state (timing/handle {:event/type :timing/tap-tempo :state state :time 1600 :input-time 1500})))
        "nor a mapped control's tap, at its own time")
    (testing "Link on without Sync BPM, or Sync BPM kept with Link off: taps work"
      (doseq [[off value] [[[:config :tempo-source] :manual] [[:backend :link :link-enabled?] false]]]
        (let [tapped (tap (assoc-in state off value) 1500)]
          (is (= [1000 1500] (get-in tapped [:timing :tap :taps])) (pr-str off))
          (is (= 120.0 (get-in tapped [:timing :bpm])))
          (is (uuid? (get-in tapped [:playback :requests :align :id]))))))))

(deftest transport-play-test
  (testing "Play sets playing? to true"
    (let [state {:playback {:playing? false}}
          event {:event/type :transport/play
                 :state state}
          result (timing/handle event)]
      (is (true? (get-in result [:state :playback :playing?]))))))

(deftest transport-stop-test
  (testing "Stop sets playing? false and asks the show clock to restart (its numbers: show-time-test)"
    (let [intents {[0 0] {:run #uuid "00000000-0000-0000-0000-000000000001"}
                   [1 0] {:run #uuid "00000000-0000-0000-0000-000000000002"}}
          state {:playback {:playing? true
                            :active-cues intents}}
          result (timing/handle {:event/type :transport/stop :state state})
          restart (get-in result [:state :playback :requests :restart])]
      (is (false? (get-in result [:state :playback :playing?])))
      (is (uuid? (:id restart)))
      (is (= intents (get-in result [:state :playback :active-cues])) "the cues keep running (and counting)")
      (is (not= restart (get-in (timing/handle {:event/type :transport/stop :state (:state result)})
                                [:state :playback :requests :restart]))
          "each Stop is a new request"))))

(deftest transport-retrigger-test
  (testing "Retrigger asks the show clock to restart, and changes nothing else"
    (let [state {:playback {:playing? true :active-cues {[0 0] {:run (random-uuid)}}}}
          result (timing/handle {:event/type :transport/retrigger :state state})]
      (is (uuid? (get-in result [:state :playback :requests :restart :id])))
      (is (= state (update (:state result) :playback dissoc :requests))))))

(deftest end-requires-a-current-run-and-position-test
  (let [u #uuid "00000000-0000-0000-0000-0000000000f1"
        a (shows/play-key u)
        b (tg/ck 1 0)
        r #uuid "00000000-0000-0000-0000-000000000001"
        rb #uuid "00000000-0000-0000-0000-000000000002"
        k #uuid "00000000-0000-0000-0000-00000000000a"
        s #uuid "00000000-0000-0000-0000-00000000000b"
        intent {:run r :timeline? true :start-beat 0.0 :seek {:id s :beat 2.0}}
        state {:chains {:cue-chains {(tg/sid b) {:items []}} :shows {u {:editor-type :timeline :items []}}}
               :grid {:cues {[1 0] (tg/sid b)}}
               :playback {:playing? true
                          :active-cell a
                          :active-cues {a intent b {:run rb}}
                          :requests {:restart {:id k}}}}
        end {:event/type :show-clock/cue-ended :cell a :run r :position-ids {:restart k :seek s}}
        handle (fn [state event] (timing/handle (assoc event :state state)))]
    (testing "the end of the run where it is now removes it, once"
      (let [{after :state} (handle state end)]
        (is (= {:playing? true :active-cell b :active-cues {b {:run rb}} :requests {:restart {:id k}}}
               (:playback after)))
        (is (= {:state after} (handle after end)) "a duplicate")))
    (testing "an initial position's end, its ids nil"
      (let [fresh (-> state
                      (update :playback dissoc :requests)
                      (update-in [:playback :active-cues a] dissoc :seek))]
        (is (= {b {:run rb}} (get-in (handle fresh (assoc end :position-ids {:restart nil :seek nil}))
                                     [:state :playback :active-cues])))))
    (testing "another cue's seek and the tap's align are no part of the position"
      (let [st (-> state
                   (assoc-in [:playback :active-cues b :seek] {:id #uuid "00000000-0000-0000-0000-00000000000c" :beat 1.0})
                   (assoc-in [:playback :requests :align] {:id #uuid "00000000-0000-0000-0000-00000000000d"}))]
        (is (= {b (get-in st [:playback :active-cues b])} (get-in (handle st end) [:state :playback :active-cues])))))
    (testing "after Stop the gate stays closed"
      (let [stopped (:state (timing/handle {:event/type :transport/stop :state state}))
            restarted (assoc-in end [:position-ids :restart] (get-in stopped [:playback :requests :restart :id]))]
        (is (= {:state stopped} (handle stopped end)) "an end from before Stop: both cues stay held")
        (is (= [false {b {:run rb}}]
               ((juxt :playing? :active-cues) (get-in (handle stopped restarted) [:state :playback])))
            "the restarted run's end: the other cue stays held")))
    (testing "anything else leaves state as it was"
      (doseq [[why st event]
              [["at another key" (-> state
                                             (update-in [:playback :active-cues] dissoc a)
                                             (assoc-in [:playback :active-cues (tg/ck 2 0)] intent))
                end]
               ["removed" (update-in state [:playback :active-cues] dissoc a) end]
               ["started again: another run at the key"
                (assoc-in state [:playback :active-cues a :run] #uuid "00000000-0000-0000-0000-000000000003") end]
               ["its timeline follows timecode now" (assoc-in state [:chains :shows u :timeline/chase] :mtc) end]
               ["restarted since" (assoc-in state [:playback :requests :restart :id] #uuid "00000000-0000-0000-0000-00000000000e")
                end]
               ["seeked since" (assoc-in state [:playback :active-cues a :seek :id] #uuid "00000000-0000-0000-0000-00000000000f")
                end]]]
        (let [result (handle st event)]
          (is (= {:state st} result) why)
          (is (identical? st (:state result)) why))))))

(deftest chase-transition-requires-show-version-owner-and-clock-test
  (let [u #uuid "00000000-0000-0000-0000-0000000000f1"
        c (shows/play-key u)
        b (tg/ck 1 0)
        d #uuid "00000000-0000-0000-0000-0000000000d1"
        rb #uuid "00000000-0000-0000-0000-000000000002"
        r #uuid "00000000-0000-0000-0000-000000000003"
        k-restart #uuid "00000000-0000-0000-0000-00000000000a"
        k [d c 3 1000 7]
        k2 [d c 3 1000 9]
        marker {:chasing? true :timeline? true :chase-id k}
        state {:project {:document-id d}
               :chains {:cue-chains {(tg/sid b) {:items []}}
                        :shows {u {:editor-type :timeline :timeline/chase :mtc :items []}}}
               :grid {:cues {[1 0] (tg/sid b)}}
               :playback {:playing? true
                          :active-cell b
                          :active-cues {b {:run rb}}
                          :chase-sources {:next 4 :cells {c 3}}
                          :requests {:restart {:id k-restart}}}}
        on {:event/type :show-clock/apply-chase :cell c :active? true :document-id d :source-version 3
            :expected-owner :none :chase-id k :start {:restart k-restart :allowed? true} :clock {:chase-id k}}
        off (-> on (assoc :active? false :expected-owner [:chase k] :clock {:chase-id nil}) (dissoc :chase-id :start))
        handle (fn [state event] (timing/handle (assoc event :state state)))
        playback-after (fn [state event] (:playback (:state (handle state event))))]
    (testing "the clock's report goes on with what the clock chases at the key now; another show's is dropped"
      (is (= {:show-clock/read {:chase-cell c :on-read (dissoc on :clock)}}
             (handle state (-> on (assoc :event/type :show-clock/chase) (dissoc :clock)))))
      (is (= {} (handle (assoc-in state [:project :document-id] #uuid "00000000-0000-0000-0000-0000000000d2")
                        (-> on (assoc :event/type :show-clock/chase) (dissoc :clock))))))
    (testing "an On for the episode the clock is on, with the owner it found still there, installs its marker"
      (is (= (-> (:playback state) (assoc-in [:active-cues c] marker) (assoc :active-cell c))
             (playback-after state on))))
    (testing "a closed transport opens only by the authority timecode entered with, with nothing held now"
      (let [idle (update state :playback assoc :playing? false :active-cues {} :active-cell nil)]
        (is (= [true marker] ((juxt :playing? #(get-in % [:active-cues c])) (playback-after idle on))))
        (doseq [[why st event] [["a Stop or Retrigger since" (assoc-in idle [:playback :requests :restart :id] r) on]
                                ["entered while Stop held cues" idle (assoc-in on [:start :allowed?] false)]
                                ["a cue held now" (assoc-in idle [:playback :active-cues b] {:run rb}) on]]]
          (is (= [false marker] ((juxt :playing? #(get-in % [:active-cues c])) (playback-after st event)))
              (str why ": held, as Stop holds")))))
    (testing "a rebound marker keeps the focus and the transport"
      (let [st (update state :playback assoc :playing? false :active-cell b
                       :active-cues {c (assoc marker :chase-id k2) b {:run rb}})]
        (is (= (assoc-in (:playback st) [:active-cues c] marker)
               (playback-after st (assoc on :expected-owner [:chase k2]))))))
    (testing "an Off the clock confirms takes a chase marker out, its show there or not"
      (let [st (assoc-in state [:playback :active-cues c] marker)]
        (is (= [true {b {:run rb}}] ((juxt :playing? :active-cues) (playback-after st off))) "the other cue plays on")
        (is (= {b {:run rb}} (:active-cues (playback-after (update-in st [:chains :shows] dissoc u)
                                                           (assoc off :source-version nil))))
            "no show left")
        (is (= [false {} nil] ((juxt :playing? :active-cues :active-cell)
                               (playback-after (update st :playback assoc :active-cues {c marker} :active-cell c) off)))
            "the last: the transport stops")))
    (testing "an Off takes a run out only while its show follows timecode"
      (let [st (assoc-in state [:playback :active-cues c] {:run r :timeline? true})
            run-off (assoc off :expected-owner [:run r])]
        (is (= {b {:run rb}} (:active-cues (playback-after st run-off))))
        (is (= {} (handle (update-in st [:chains :shows u] dissoc :timeline/chase) (assoc run-off :source-version nil)))
            "an ordinary show's run isn't timecode's")))
    (testing "anything else changes nothing, and commits nothing"
      (doseq [[why st event]
              [["another document" (assoc-in state [:project :document-id] #uuid "00000000-0000-0000-0000-0000000000d2") on]
               ["another version of the show" (assoc-in state [:playback :chase-sources :cells c] 4) on]
               ["it doesn't follow now" (update-in state [:chains :shows u] dissoc :timeline/chase) on]
               ["it is gone" (update-in state [:chains :shows] dissoc u) on]
               ["another owner there now" (assoc-in state [:playback :active-cues c] {:run r}) on]
               ["a duplicate On" (assoc-in state [:playback :active-cues c] marker) on]
               ["the clock on another episode" state (assoc on :clock {:chase-id k2})]
               ["the clock on none: timecode stopped" state (assoc on :clock {:chase-id nil})]
               ["an Off while the clock chases there" (assoc-in state [:playback :active-cues c] marker)
                (assoc off :clock {:chase-id k2})]
               ["an Off for another marker" (assoc-in state [:playback :active-cues c] (assoc marker :chase-id k2)) off]
               ["a duplicate Off: nothing at the key" state off]]]
        (is (= {} (handle st event)) why)))))

(deftest show-key-end-and-chase-guards-test
  (let [u #uuid "00000000-0000-0000-0000-0000000000f1"
        sk (shows/play-key u)
        r #uuid "00000000-0000-0000-0000-000000000001"
        k #uuid "00000000-0000-0000-0000-00000000000a"
        state {:chains {:cue-chains {} :shows {u {:editor-type :timeline :items []}}}
               :playback {:playing? true
                          :active-cell sk
                          :active-cues {sk {:run r :timeline? true :start-beat 0.0}}
                          :requests {:restart {:id k}}}}
        end {:event/type :show-clock/cue-ended :cell sk :run r :position-ids {:restart k :seek nil}}
        handle (fn [state event] (timing/handle (assoc event :state state)))]
    (testing "a show's run that ended where it is now stops, as a cell's does"
      (is (= [false {} nil] ((juxt :playing? :active-cues :active-cell)
                             (get-in (handle state end) [:state :playback])))))
    (testing "while the show follows timecode now, its end is the chase's to stop"
      (let [st (assoc-in state [:chains :shows u :timeline/chase] :mtc)
            result (handle st end)]
        (is (identical? st (:state result)))))
    (testing "the guard reads the show, never a cue under its id"
      (let [st (-> state
                   (assoc-in [:chains :cue-chains u] {:editor-type :timeline :timeline/chase :mtc :items []})
                   (assoc-in [:grid :cues [0 0]] u))]
        (is (= {} (get-in (handle st end) [:state :playback :active-cues])))))))

(deftest run-failed-reports-the-output-error-test
  (let [sk (shows/play-key #uuid "00000000-0000-0000-0000-0000000000f2")
        message "java.lang.ClassCastException: class java.lang.String cannot be cast to class java.lang.Number"
        failed {:event/type :show-clock/run-failed :cell sk :message message}
        runs-again (assoc failed :message nil)]
    (is (= {:output/error {:key [:run sk] :message message}} (timing/handle (assoc failed :state {})))
        "the run's key, and why")
    (is (= {:output/error {:key [:run sk] :message nil}} (timing/handle (assoc runs-again :state {}))) "it runs again")
    (testing "through the pipeline, the effect reports it, then clears it"
      (state/init-state! (domains/build-initial-state))
      (output-errors/clear!)
      (try
        (let [before (state/get-raw-state)]
          (events/event-handler failed)
          (is (= [message 1] ((juxt :message :count) (get (output-errors/snapshot) [:run sk]))))
          (events/event-handler failed)
          (is (= 2 (:count (get (output-errors/snapshot) [:run sk]))) "counted again, under the one key")
          (events/event-handler runs-again)
          (is (not (contains? (output-errors/snapshot) [:run sk])))
          (is (= before (state/get-raw-state)) "app state as it was"))
        (finally (output-errors/clear!))))))

(deftest timing-tap-tempo-phase-alignment-test
  (testing "Tap tempo asks the show clock to align to the nearest beat (its numbers: show-time-test)"
    (let [state {:timing {:tap (tap/make)} :playback {:active-cues {[0 0] {:run (random-uuid)}}}}
          result (timing/handle {:event/type :timing/tap-tempo :state state :time 2000})
          align (get-in result [:state :playback :requests :align])]
      (is (uuid? (:id align)))
      (is (= [2000] (get-in result [:state :timing :tap :taps])))
      (is (= (get-in state [:playback :active-cues]) (get-in result [:state :playback :active-cues])))
      (is (not= align (get-in (timing/handle {:event/type :timing/tap-tempo :state (:state result) :time 2500})
                              [:state :playback :requests :align]))
          "every tap aligns again"))))

(deftest re-enable-writes-its-request-test
  (testing "Back to show: a new [:playback :requests :re-enable] id each time, the same for the same state and time, and nothing in a document root"
    (let [s0 (domains/build-initial-state)
          s1 (:state (handlers/handle-event {:event/type :automation/re-enable :time 5 :state s0}))
          s2 (:state (handlers/handle-event {:event/type :automation/re-enable :time 5 :state s1}))]
      (is (= [5 1] (get-in s1 [:playback :requests :re-enable :id])))
      (is (= [5 2] (get-in s2 [:playback :requests :re-enable :id])) "a new id, though at the same time")
      (is (= s1 (:state (handlers/handle-event {:event/type :automation/re-enable :time 5 :state s0}))) "deterministic")
      (is (= (dissoc s0 :playback) (dissoc s1 :playback)) "only [:playback]")
      (is (= (update s0 :playback dissoc :requests) (update s1 :playback dissoc :requests)))))
  (testing "through the pipeline: no undo step, the show stays saved"
    (let [clean (-> (domains/build-initial-state) persistent/begin-document history/mark-clean)
          s (:state (events/handle-event-pipeline {:event/type :automation/re-enable :time 5 :state clean}))]
      (is (some? (get-in s [:playback :requests :re-enable :id])))
      (is (empty? (get-in s [:history :undo-stack])))
      (is (false? (get-in s [:project :dirty?]))))))

(defn- clock-status
  [state clock]
  (:state (timing/handle {:event/type :show-clock/status :status {:midi-clock clock} :state state})))

(defn- clocked
  [midi]
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 128.0)
      (update-in [:config :midi] merge midi)))

(defn- link-on
  [state]
  (-> state
      (assoc-in [:backend :link :link-enabled?] true)
      (assoc-in [:config :tempo-source] :link)))

(defn- clock-followed
  [state]
  (assoc-in state [:config :tempo-source] :midi-clock))

(deftest show-clock-status-follows-midi-clock-unless-link-test
  (testing "with Follow MIDI Clock on, the status's tempo sets the BPM"
    (let [s (clock-status (clock-followed (clocked {})) {:state :running :bpm 120.0 :command nil})]
      (is (= 120.0 (get-in s [:timing :bpm])))
      (is (= {:state :running :bpm 120.0 :command nil} (get-in s [:backend :input :midi :clock])) "the readout")))
  (testing "off, it doesn't"
    (is (= 128.0 (get-in (clock-status (clocked {}) {:state :running :bpm 120.0}) [:timing :bpm]))))
  (testing "a stopped clock keeps the BPM, and no tempo is no change"
    (is (= 128.0 (get-in (clock-status (clock-followed (clocked {})) {:state :stopped :bpm 120.0}) [:timing :bpm])))
    (is (= 128.0 (get-in (clock-status (clock-followed (clocked {})) {:state :running :bpm nil}) [:timing :bpm]))))
  (testing "with Link the source, the clock sets nothing"
    (let [linked (link-on (clocked {}))]
      (is (= 128.0 (get-in (clock-status linked {:state :running :bpm 120.0}) [:timing :bpm])))))
  (testing "while it follows, the BPM field and tap change nothing, as under Link"
    (let [s (clock-followed (clocked {}))]
      (is (= 128.0 (get-in (timing/handle {:event/type :timing/set-bpm :bpm 90 :state s}) [:state :timing :bpm])))
      (is (identical? s (:state (timing/handle {:event/type :timing/tap-tempo :state s :time 1000})))))))

(deftest a-transport-command-applies-once-test
  (let [stopped (assoc-in (clocked {:clock-transport? true :mmc? true}) [:playback :playing?] false)]
    (testing "Clock transport: Start plays and aligns the beat"
      (let [s (clock-status stopped {:state :running :bpm 120.0 :command [1 :start]})]
        (is (true? (get-in s [:playback :playing?])))
        (is (some? (get-in s [:playback :requests :align :id])))
        (testing "the same command again (a resent status) does nothing more"
          (let [s2 (clock-status (assoc-in s [:playback :playing?] false) {:state :running :bpm 120.0 :command [1 :start]})]
            (is (false? (get-in s2 [:playback :playing?])))))
        (testing "Stop stops"
          (is (false? (get-in (clock-status s {:state :running :bpm 120.0 :command [2 :stop]}) [:playback :playing?]))))))
    (testing "Start aligns nothing while the show clock keeps a followed clock's beat, but until the clock has a tempo it does"
      (let [aligned? (fn [more clock]
                       (some? (get-in (clock-status (more (clock-followed stopped))
                                                    (merge {:state :running :command [1 :start]} clock))
                                      [:playback :requests :align])))]
        (is (false? (aligned? identity {:bpm 120.0})))
        (is (true? (aligned? identity {:bpm nil})))
        (is (true? (aligned? link-on {:bpm 120.0}))
            "Link sync on: MIDI Clock isn't followed")))
    (testing "Continue plays without aligning"
      (let [s (clock-status stopped {:state :running :command [1 :continue]})]
        (is (true? (get-in s [:playback :playing?])))
        (is (nil? (get-in s [:playback :requests :align])))))
    (testing "MIDI 1.0 (Priority of Commands): a redundant command is ignored"
      (let [playing (assoc-in stopped [:playback :playing?] true)]
        (is (nil? (get-in (clock-status playing {:state :running :command [1 :start]}) [:playback :requests :align]))
            "Start while playing")
        (is (nil? (get-in (clock-status stopped {:state :running :command [1 :stop]}) [:playback :requests :restart]))
            "Stop while stopped")))
    (testing "MMC: Play plays, Stop and Pause stop"
      (is (true? (get-in (clock-status stopped {:state :stopped :command [1 :mmc-play]}) [:playback :playing?])))
      (doseq [k [:mmc-stop :mmc-pause]]
        (is (false? (get-in (clock-status (assoc-in stopped [:playback :playing?] true) {:state :stopped :command [1 k]})
                            [:playback :playing?]))
            (name k))))
    (testing "each switch off: its commands do nothing"
      (let [no-clock (assoc-in stopped [:config :midi :clock-transport?] false)
            no-mmc (assoc-in stopped [:config :midi :mmc?] false)]
        (is (false? (get-in (clock-status no-clock {:state :running :command [1 :start]}) [:playback :playing?])))
        (is (true? (get-in (clock-status no-clock {:state :running :command [1 :mmc-play]}) [:playback :playing?])))
        (is (false? (get-in (clock-status no-mmc {:state :running :command [1 :mmc-play]}) [:playback :playing?])))
        (is (true? (get-in (clock-status no-mmc {:state :running :command [1 :start]}) [:playback :playing?])))))))

(deftest one-tempo-source-is-chosen-test
  (let [linked (assoc-in (link-on (clocked {})) [:backend :link :link-bpm] 126.0)
        sync! (fn [s setting on?] (:state (timing/handle {:event/type :timing/midi-clock-sync :setting setting :enabled? on? :state s})))
        choose! (fn [s source on?] (:state (timing/handle {:event/type :timing/choose-tempo-source :source source :fx/event on? :state s})))
        from #(assoc-in linked [:config :tempo-source] %)]
    (doseq [[was what after chosen in-effect] [[:midi-clock "Sync BPM from Link, on" #(choose! % :link true) :link [:link :manual]]
                                               [:midi-clock "the toolbar's Link sync" #(:state (timing/handle {:event/type :timing/toggle-link-sync :state %}))
                                                :link [:link :manual]]
                                               [:link "Follow MIDI Clock, on" #(choose! % :midi-clock true) :midi-clock [:midi-clock :midi-clock]]
                                               [:midi-clock "Sync BPM from Link, off" #(choose! % :link false) :midi-clock [:midi-clock :midi-clock]]
                                               [:link "Follow MIDI Clock, off" #(choose! % :midi-clock false) :link [:link :manual]]
                                               [:link "Sync BPM from Link, off" #(choose! % :link false) :manual [:manual :manual]]
                                               [:midi-clock "Follow MIDI Clock, off" #(choose! % :midi-clock false) :manual [:manual :manual]]]
            :let [s (after (from was))]]
      (testing (str was ", then " what)
        (is (= chosen (get-in s [:config :tempo-source])))
        (is (= in-effect (mapv #(ex/tempo-source (assoc-in s [:backend :link :link-enabled?] %)) [true false])) "with Link on, and off")))
    (testing "Follow MIDI Clock takes the clock's tempo at once"
      (let [s (choose! (assoc-in (clocked {}) [:backend :input :midi :clock] {:state :running :bpm 121.5}) :midi-clock true)]
        (is (= 121.5 (get-in s [:timing :bpm])))))
    (testing "the transport switches leave the source alone, and an unknown setting or source changes nothing"
      (is (= :link (get-in (sync! linked :clock-transport? true) [:config :tempo-source])))
      (is (true? (get-in (sync! linked :mmc? true) [:config :midi :mmc?])))
      (is (= {} (timing/handle {:event/type :timing/midi-clock-sync :setting :enabled? :enabled? false :state linked})))
      (is (= {} (timing/handle {:event/type :timing/choose-tempo-source :source :mtc :fx/event true :state linked}))))))

(deftest remote-transport-cannot-relight-estop-test
  (testing "while E-STOP holds the light off, Clock Start and Continue and MMC Play don't play"
    (let [dark (-> (clocked {:clock-transport? true :mmc? true})
                   (assoc-in [:playback :playing?] false)
                   (assoc-in [:vibe-runtime :estop?] true))]
      (doseq [kind [:start :continue :mmc-play]]
        (let [s (clock-status dark {:state :running :bpm 120.0 :command [1 kind]})]
          (is (false? (get-in s [:playback :playing?])) (name kind))
          (is (nil? (get-in s [:playback :requests :align])) (name kind))
          (is (= [1 kind] (get-in s [:backend :input :midi :clock :command])) "the command is spent, not replayed later")))))
  (testing "Stop, MMC Stop and MMC Pause still stop during E-STOP"
    (let [playing-dark (-> (clocked {:clock-transport? true :mmc? true})
                           (assoc-in [:playback :playing?] true)
                           (assoc-in [:vibe-runtime :estop?] true))]
      (doseq [kind [:stop :mmc-stop :mmc-pause]]
        (is (false? (get-in (clock-status playing-dark {:state :running :command [1 kind]}) [:playback :playing?])) (name kind))))))

(deftest mmc-device-id-setting-test
  (let [set-id #(timing/handle {:event/type :timing/midi-mmc-device-id :value % :state (clocked {})})]
    (testing "an ID 0-126, or none (all-call 7F only)"
      (is (= 16 (get-in (set-id 16) [:state :config :midi :mmc-device-id])))
      (is (= 0 (get-in (set-id 0) [:state :config :midi :mmc-device-id])))
      (is (nil? (get-in (set-id nil) [:state :config :midi :mmc-device-id]))))
    (testing "anything else changes nothing"
      (doseq [bad [127 -1 1.5 ##NaN "16"]]
        (is (= {} (set-id bad)) (pr-str bad))))))

(deftest midi-clock-input-setting-test
  (let [set-input #(timing/handle {:event/type :timing/midi-clock-input :device % :state (clocked {})})]
    (is (= "Drum machine" (get-in (set-input "Drum machine") [:state :config :midi :clock-input])))
    (is (nil? (get-in (set-input nil) [:state :config :midi :clock-input])) "nil is any input")
    (is (= {} (set-input 7)))))
