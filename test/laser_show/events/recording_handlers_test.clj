(ns laser-show.events.recording-handlers-test
  "The :recording/* events through the real
   pipeline, with :show-clock/read answered from a clock given to run and
   what an event dispatches run inline, as the app runs them."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]
            [laser-show.timeline.recording-capture :as recording-capture]))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005e1")
(def ^:private s2 #uuid "00000000-0000-4000-8000-0000000005e2")
(def ^:private t-hit #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private t-vibe #uuid "00000000-0000-4000-8000-0000000000a2")

(defn- rh-world []
  (-> (vibe-starter/state)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
      (assoc-in [:chains :shows s1]
                (model/normalize-timeline-cue
                 {:name "S1" :editor-type :timeline
                  :tracks [{:id t-hit :type :track :name "HIT" :record {:input #{:hit}}}
                           {:id t-vibe :type :track :name "VIBE" :record {:input #{:vibe :blackout}}}]
                  :items [{:id #uuid "00000000-0000-4000-8000-000000000a00" :type :preset :preset-id :circle :enabled? true
                           :track-id t-vibe :timeline/start 0.0 :timeline/duration 32.0}]}))
      (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
      (assoc-in [:ui :timeline-editor s1 :cursor-beat] 8.0)
      (assoc-in [:recording :armed s1] #{t-hit t-vibe})
      (history/mark-clean)))

(def ^:private stopped-clock {:beats 63.4 :running? true})

(defn- rh-run
  ([state event] (rh-run state event 100000 stopped-clock))
  ([state event t clock]
   (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
         s (or (:state effects) state)]
     (cond
       (:show-clock/read effects) (rh-run s (assoc (get-in effects [:show-clock/read :on-read]) :clock (assoc clock :now-ms t)) t clock)
       (:dispatch effects) (rh-run s (:dispatch effects) t clock)
       :else s))))

(defn- intent [state] (get-in state [:playback :active-cues [:show s1]]))
(defn- notice [state] (get-in state [:ui :notice :text]))
(defn- record [state & [clock]] (rh-run state {:event/type :recording/toggle} 100000 (or clock stopped-clock)))

(deftest record-start-plan-test
  (testing "stopped, g 63.4, no count-in, cursor 8.0: on global 64.0"
    (let [s (record (assoc-in (rh-world) [:recording :settings :count-in] 0))]
      (is (= {:timeline? true :start-beat 8.0 :at-global-beat 64.0} (dissoc (intent s) :run)))
      (is (= 8.0 (get-in s [:recording :session :start :punch-in])))
      (is (= {:hit #{t-hit} :vibe #{t-vibe} :blackout #{t-vibe}} (get-in s [:recording :session :routes])))
      (is (true? (get-in s [:playback :playing?])))))
  (testing "a count-in of 1 bar from 62.4: 68.0"
    (is (= 68.0 (:at-global-beat (intent (record (assoc-in (rh-world) [:recording :settings :count-in] 1) {:beats 62.4 :running? true}))))))
  (testing "just after a bar line (window-s): that bar line"
    (is (= 64.0 (:at-global-beat (intent (record (assoc-in (rh-world) [:recording :settings :count-in] 0) {:beats 64.02 :running? true}))))))
  (testing "the cursor at 9.5: the show starts at its bar, the pass at the cursor"
    (let [s (record (-> (rh-world) (assoc-in [:recording :settings :count-in] 0) (assoc-in [:ui :timeline-editor s1 :cursor-beat] 9.5)))]
      (is (= 8.0 (:start-beat (intent s))))
      (is (= 9.5 (get-in s [:recording :session :start :punch-in])))))
  (testing "a loop [16 24) on, cursor 30, 2 bars: from the loop's start, on 72"
    (let [s (record (-> (rh-world) (assoc-in [:recording :settings :count-in] 2)
                        (assoc-in [:ui :timeline-editor s1 :cursor-beat] 30.0)
                        (assoc-in [:chains :shows s1 :loop] {:enabled? true :start 16.0 :duration 8.0})))]
      (is (= [16.0 72.0] ((juxt :start-beat :at-global-beat) (intent s))))))
  (testing "a loop that is on with :start ##Inf is no loop (AGENTS.md, Bad values): from the cursor's bar"
    (let [s (record (-> (rh-world) (assoc-in [:recording :settings :count-in] 0)
                        (assoc-in [:ui :timeline-editor s1 :cursor-beat] 9.5)
                        (assoc-in [:chains :shows s1 :loop] {:enabled? true :start ##Inf :duration 8.0})))]
      (is (= 8.0 (:start-beat (intent s))))
      (is (= 9.5 (get-in s [:recording :session :start :punch-in])))))
  (testing "no clock: at once"
    (is (not (contains? (intent (record (rh-world) {:beats 0.0 :running? false})) :at-global-beat))))
  (testing "held by the transport's Stop: a new run takes its place"
    (let [held (-> (rh-world) (rh-run {:event/type :timeline/play :show-id s1}) (rh-run {:event/type :transport/stop}))
          s (record held)]
      (is (not= (:run (intent held)) (:run (intent s))))
      (is (= 68.0 (:at-global-beat (intent s))) "the default count-in, a bar")))
  (testing "playing: no intent written; paused: it resumes"
    (let [playing (rh-run (rh-world) {:event/type :timeline/play :show-id s1})]
      (is (= (intent playing) (intent (record playing))))
      (is (= :playing (get-in (record playing) [:recording :session :start :mode])))
      (let [paused (rh-run playing {:event/type :timeline/toggle-play :show-id s1})]
        (is (false? (:paused? (intent (record paused))))))))
  (testing "Stop held other cues and shows: Record lights its show alone, from the cursor, paused before the Stop or not"
    (let [world (assoc-in (rh-world) [:chains :shows s2] (get-in (rh-world) [:chains :shows s1]))
          others [{:event/type :shows/toggle-run :show-id s2} {:event/type :grid/activate-key :key (tg/ck 0 0) :run (random-uuid)}]
          play {:event/type :timeline/play :show-id s1 :from 3.0}
          pause {:event/type :timeline/toggle-play :show-id s1}
          stop {:event/type :transport/stop}
          lit (fn [state] (when (get-in state [:playback :playing?]) (set (keys (get-in state [:playback :active-cues])))))]
      (doseq [[what events] [["not playing" others] ["playing" (conj others play)] ["paused" (conj others play pause)]]
              :let [held (reduce rh-run world (conj events stop))
                    s (record held)]]
        (is (< 1 (count (get-in held [:playback :active-cues]))) what)
        (is (= #{[:show s1]} (lit s)) what)
        (is (= {:timeline? true :start-beat 8.0 :at-global-beat 68.0} (dissoc (intent s) :run)) what)
        (is (= (:run (intent s)) (get-in s [:recording :session :run])) what))
      (let [dark (reduce rh-run world (conj others play pause {:event/type :vibe/press :role :blackout}))
            s (record dark)]
        (is (nil? (lit s)) "BLACKOUT: Record lights nothing")
        (is (= (set (keys (get-in dark [:playback :active-cues]))) (set (keys (get-in s [:playback :active-cues]))))
            "and Play brings back all it held"))))
  (testing "Record is Play by hand: it stops the show played by hand; into a show that plays, it changes neither"
    (let [play (fn [state id] (rh-run state {:event/type :shows/play :show-id id}))
          shows-of (fn [state] [(set (map second (keys (get-in state [:playback :active-cues])))) (get-in state [:ui :shows :manual])])
          world (assoc-in (rh-world) [:chains :shows s2] (get-in (rh-world) [:chains :shows s1]))
          key-play {:event/type :timeline/play :show-id s1}
          paused (reduce rh-run world [key-play {:event/type :timeline/toggle-play :show-id s1}])]
      (is (= [#{s1} s1] (shows-of (record (play world s2)))) "stopped")
      (is (= [#{s1} s1] (shows-of (record (play paused s2)))) "paused")
      (testing "another show played by hand ends the take, as ■ does"
        (let [recording (record world)
              ends (fn [event] (get-in (rh-run recording event) [:recording :session :stop]))]
          (is (nil? (get-in recording [:recording :session :stop])))
          (is (= (ends {:event/type :timeline/stop :show-id s1})
                 (ends {:event/type :timeline/toggle-play :show-id s2})))
          (is (some? (ends {:event/type :timeline/stop :show-id s1})))))
      (is (= [#{s1 s2} s2] (shows-of (record (rh-run (play world s2) key-play)))) "playing from a key")
      (is (false? (get-in (record (rh-run (play world s2) {:event/type :vibe/press :role :blackout})) [:playback :playing?]))
          "in BLACKOUT it stays dark")))
  (testing "stopped, BLACKOUT on: it counts in and runs undrawn; Record never lights the output"
    (let [dark (rh-run (rh-world) {:event/type :vibe/press :role :blackout})
          s (record dark)]
      (is (false? (get-in s [:playback :playing?])))
      (is (= 68.0 (:at-global-beat (intent s))))
      (is (true? (get-in s [:recording :session :dark?])))))
  (testing "chased: the session waits for the deck"
    (let [s (record (assoc-in (rh-world) [:chains :shows s1 :timeline/chase] :djlink))]
      (is (nil? (intent s)))
      (is (true? (get-in s [:recording :session :chased?]))))))

(deftest record-refusals-test
  (doseq [[why state text] [["nothing armed" (assoc-in (rh-world) [:recording :armed s1] #{})
                             "Arm a track or turn on Automation Arm to record (Record ▸ Add performance tracks)."]
                            ["no show" (assoc-in (rh-world) [:ui :dialogs :timeline-cue-editor :show-id] nil)
                             "Open a show in the timeline editor to record."]
                            ["a locked tempo" (assoc-in (rh-world) [:chains :shows s1 :timeline/tempo-bpm] 128.0)
                             "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to record."]
                            ["its target steps (Q8)" (assoc-in (rh-world) [:chains :shows s1 :target-steps]
                                                               {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]] :rate 1.0})
                             "This show moves its pictures with steps or a Reroute, so it can't be recorded into."]
                            ["its Reroute" (assoc-in (rh-world) [:chains :shows s1 :reroutes] [{:effect-id :reroute :enabled? true :params {:table {}}}])
                             "This show moves its pictures with steps or a Reroute, so it can't be recorded into."]
                            ["being written" (assoc-in (rh-world) [:recording :session] {:id :old :stop {:t 1 :why :toggle}})
                             "Finishing the last take."]]]
    (testing why
      (let [s (record state)]
        (is (= text (notice s)))
        (is (= (intent state) (intent s)))
        (is (= (get-in state [:recording :session]) (get-in s [:recording :session]))))))
  (testing "a locked tempo within 0.05 BPM records"
    (is (some? (get-in (record (assoc-in (rh-world) [:chains :shows s1 :timeline/tempo-bpm] 120.04)) [:recording :session])))))

(defn- rh-punch
  [loop cursor]
  (cond-> (-> (rh-world)
              (assoc-in [:recording :settings :punch?] true)
              (assoc-in [:recording :settings :count-in] 0)
              (assoc-in [:ui :timeline-editor s1 :cursor-beat] cursor))
    loop (assoc-in [:chains :shows s1 :loop] loop)))

(def ^:private past-brace
  "Punch records only inside the loop brace, and playback is past it: move the cursor before bar 7, or turn Punch off.")

(def ^:private no-brace
  "Punch records only inside the loop brace, and this show has none: set the loop, or turn Punch off.")

(deftest punch-that-could-record-nothing-is-refused-test
  (doseq [[why state text] [["the loop off, the cursor past the brace" (rh-punch {:enabled? false :start 16.0 :duration 8.0} 30.0) past-brace]
                            ["the loop off, the cursor at the brace's end" (rh-punch {:enabled? false :start 16.0 :duration 8.0} 24.0) past-brace]
                            ["no loop at all" (rh-punch nil 8.0) no-brace]
                            ["a zero-length brace" (rh-punch {:enabled? false :start 16.0 :duration 0.0} 8.0) no-brace]
                            ["a brace that isn't finite" (rh-punch {:enabled? false :start ##Inf :duration 8.0} 8.0) no-brace]
                            ["a loop that is on at ##Inf" (rh-punch {:enabled? true :start ##Inf :duration 8.0} 8.0) no-brace]]]
    (testing why
      (let [s (record state)]
        (is (= text (notice s)))
        (is (nil? (get-in s [:recording :session])) "no session")
        (is (= (intent state) (intent s)) "and the show not started"))))
  (testing "a playing show past the brace: Record reads its beat from the clock's runs, and refuses"
    (let [playing (rh-run (rh-punch {:enabled? false :start 16.0 :duration 8.0} 8.0) {:event/type :timeline/play :show-id s1})
          run (:run (intent playing))
          effects (events/handle-event-pipeline {:event/type :recording/toggle :state playing :time 100000})
          s (record playing (assoc stopped-clock :runs {run {:accumulated-beats 30.0}}))]
      (is (true? (get-in effects [:show-clock/read :capture?])) "the capture read, which has the runs")
      (is (= past-brace (notice s)))
      (is (nil? (get-in s [:recording :session])))
      (testing "before the brace it records, waiting for the brace"
        (let [s (record playing (assoc stopped-clock :runs {run {:accumulated-beats 12.0}}))]
          (is (= [16.0 24.0] (get-in s [:recording :session :punch])))
          (is (= 16.0 (get-in s [:recording :session :start :punch-in])))))))
  (testing "the cursor before the brace: Record starts, and the pass waits for the brace"
    (let [s (record (rh-punch {:enabled? false :start 16.0 :duration 8.0} 8.0))]
      (is (nil? (notice s)))
      (is (= [16.0 24.0] (get-in s [:recording :session :punch])))
      (is (= {:start-beat 8.0 :punch-in 16.0} (select-keys (get-in s [:recording :session :start]) [:start-beat :punch-in])))
      (is (= 8.0 (:start-beat (intent s))) "the show starts at the cursor's bar")))
  (testing "Punch off records from the cursor, whatever the brace"
    (is (some? (get-in (record (assoc-in (rh-punch {:enabled? false :start 16.0 :duration 8.0} 30.0) [:recording :settings :punch?] false))
                       [:recording :session]))))
  (testing "a show the CDJs drive ignores Punch, as before"
    (let [s (record (-> (rh-punch {:enabled? false :start 16.0 :duration 8.0} 30.0)
                        (assoc-in [:chains :shows s1 :timeline/chase] :djlink)))]
      (is (true? (get-in s [:recording :session :chased?])))
      (is (nil? (get-in s [:recording :session :punch]))))))

(deftest toggle-in-count-in-cancels-test
  (let [s (record (rh-world))
        again (rh-run s {:event/type :recording/toggle} 100100 {:beats 63.6 :running? true})]
    (is (some? (get-in again [:recording :session :stop])))
    (is (nil? (intent again)) "nothing starts at G"))
  (testing "a Stop in the count-in: :session-ended removes it"
    (let [s (rh-run (record (rh-world)) {:event/type :transport/stop})
          ended (rh-run s {:event/type :recording/session-ended :session (get-in s [:recording :session :id]) :count-in? true})]
      (is (= :stop (get-in s [:recording :session :stop :why])))
      (is (nil? (get-in ended [:recording :session])))
      (is (nil? (intent ended))))))

(deftest toggle-while-recording-punches-out-test
  (let [s (record (rh-world) {:beats 0.0 :running? false})
        again (rh-run s {:event/type :recording/toggle} 102000 {:beats 4.0 :running? true})]
    (is (= {:t 102000 :why :toggle} (get-in again [:recording :session :stop])))
    (is (= (intent s) (intent again)) "the show plays on")))

(deftest transport-stop-still-ends-the-session-test
  (let [s (record (rh-world) {:beats 0.0 :running? false})]
    (is (= :stop (get-in (rh-run s {:event/type :transport/stop}) [:recording :session :stop :why])) "Space's Stop")
    (testing "with no session, BLACKOUT's stop asks for today's restart"
      (let [dark (rh-run (rh-world) {:event/type :vibe/press :role :blackout})]
        (is (some? (get-in dark [:playback :requests :restart :id])))
        (is (not (contains? (get-in dark [:playback :requests :restart]) :keep)))))))

(defn- hit-pass
  []
  (let [s (-> (record (rh-world) {:beats 0.0 :running? false})
              (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock)
              (rh-run {:event/type :vibe/release :role :hit :input-time 100550} 100550 stopped-clock))
        sess (get-in s [:recording :session])
        stamps (into {} (map (fn [e] [(:seq e) 9.0])) (get-in s [:recording :log]))]
    [s {:event/type :recording/pass-ended :session (:id sess) :show-id s1 :pass 1 :span [8.0 12.0]
        :ended :stop :last? true :loop? false :stamps stamps :offsets {} :samples {}}]))

(deftest pass-ended-is-one-undo-step-test
  (let [[s report] (hit-pass)
        written (rh-run s report)]
    (is (= ["Record Take 1"] (pipeline/undo-labels written)) "one step, the pass handler's label")
    (is (true? (get-in written [:project :dirty?])))
    (let [undone (get-in (rh-run written {:event/type :edit/undo}) [:chains :shows s1])
          bare (fn [show] (update show :tracks (fn [ts] (mapv #(dissoc % :takes-shown?) ts))))]
      (is (= (bare (get-in s [:chains :shows s1])) (bare undone))
          "Undo gives the show back (the live :takes-shown? is grafted back, as T1's P-13 has it)"))))

(deftest pass-ended-twice-changes-nothing-test
  (let [[s report] (hit-pass)
        once (rh-run s report)]
    (is (identical? (:chains once) (:chains (rh-run once report))))
    (is (= (pipeline/undo-labels once) (pipeline/undo-labels (rh-run once report))))))

(deftest stale-session-report-changes-nothing-test
  (let [[s report] (hit-pass)]
    (is (identical? (:chains s) (:chains (rh-run s (assoc report :session (random-uuid))))))
    (is (identical? (:chains s) (:chains (rh-run s (assoc report :pass 2)))) "ahead of the pass the session waits for")))

(deftest pass-into-a-deleted-show-is-marked-written-test
  (let [[s report] (hit-pass)
        gone (update-in s [:chains :shows] dissoc s1)
        written (rh-run gone report)]
    (is (nil? (get-in written [:chains :shows s1])))
    (is (nil? (get-in written [:recording :session])) "the last pass: the session goes, and the clock stops resending")))

(deftest pass-from-a-learned-control-gets-an-undo-step-test
  (let [bound (assoc-in (rh-world) [:config :input :trigger-map {:source :osc :id :record}] {:type :record})
        s (rh-run bound {:event/type :trigger/input :input-event {:type :trigger :source :osc :id :record :timestamp 100000}}
                  100000 {:beats 0.0 :running? false})]
    (is (some? (get-in s [:recording :session])) "Record from the binding")
    (is (empty? (pipeline/undo-labels s)) "its own event gets no undo step (:source-trigger)")
    (let [s (-> s
                (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock)
                (rh-run {:event/type :vibe/release :role :hit :input-time 100550} 100550 stopped-clock))
          sess (get-in s [:recording :session])
          report {:event/type :recording/pass-ended :session (:id sess) :show-id s1 :pass 1 :span [8.0 12.0] :ended :stop
                  :last? true :stamps (into {} (map (fn [e] [(:seq e) 9.0])) (get-in s [:recording :log])) :offsets {}}]
      (is (= ["Record Take 1"] (pipeline/undo-labels (rh-run s report))) "but the pass does"))))

(deftest record-while-show-locked-test
  (let [locked (assoc-in (rh-world) [:ui :show-lock?] true)
        s (record locked {:beats 0.0 :running? false})]
    (is (some? (get-in s [:recording :session])) "Record goes through the lock")
    (let [[_ report] (hit-pass)
          s (-> s
                (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock)
                (rh-run {:event/type :vibe/release :role :hit :input-time 100550} 100550 stopped-clock))
          report (assoc report :session (get-in s [:recording :session :id])
                        :stamps (into {} (map (fn [e] [(:seq e) 9.0])) (get-in s [:recording :log])))
          written (rh-run s report)]
      (is (seq (:takes (model/find-track (get-in written [:chains :shows s1 :tracks]) t-hit))) "the pass is written")
      (is (= ["Record Take 1"] (pipeline/undo-labels written)))
      (is (= (get-in written [:chains :shows s1]) (get-in (rh-run written {:event/type :edit/undo}) [:chains :shows s1]))
          "and Undo is refused while the lock is on")
      (is (some #(= "Kept 1" (:name %)) (:takes (model/find-track (get-in written [:chains :shows s1 :tracks]) t-vibe)))
          "nothing replaced was lost: VIBE's clip went to a Kept take"))
    (testing "the lock switched on mid-pass"
      (let [s (-> (record (rh-world) {:beats 0.0 :running? false})
                  (assoc-in [:ui :show-lock?] true)
                  (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock))]
        (is (= [:press :vibe-change :voice-start] (map :kind (get-in s [:recording :log]))) "still logged")))))

(deftest automation-arm-option-test
  (let [s (rh-run (rh-world) {:event/type :recording/set-option :key :automation-arm? :value true})]
    (is (true? (get-in s [:recording :settings :automation-arm?])))
    (is (false? (get-in (rh-run s {:event/type :recording/set-option :key :automation-arm? :value nil})
                        [:recording :settings :automation-arm?]))
        "a boolean")
    (is (empty? (pipeline/undo-labels s)) "no undo step")
    (is (false? (boolean (get-in s [:project :dirty?]))) "not an unsaved change")
    (is (true? (get-in (rh-run s {:event/type :file/new-project :force? true}) [:recording :settings :automation-arm?]))
        "New keeps it")
    (let [files (persistent/project-files s)]
      (is (not-any? #(str/includes? (str %) "automation-arm") (vals files)) "never saved in a project")
      (is (true? (get-in (rh-run s {:event/type :file/project-loaded :file-path "x.zip" :contents files})
                         [:recording :settings :automation-arm?]))
          "Open keeps it"))))

(deftest record-toggles-flip-the-current-setting-test
  (doseq [k [:automation-arm? :overdub? :punch?]]
    (let [flip {:event/type :recording/set-option :key k :toggle? true}
          once (rh-run (rh-world) flip)
          twice (rh-run once flip)]
      (is (true? (get-in once [:recording :settings k])) (str k ": from its default, off"))
      (is (false? (get-in twice [:recording :settings k]))
          (str k ": the same queued event again reads the setting as it is now, not as it was drawn")))))

(def ^:private rh-sat #uuid "00000000-0000-4000-8000-0000000004e9")
(def ^:private rh-press #uuid "00000000-0000-4000-8000-0000000004d9")

(defn- rh-arm-world []
  (-> (rh-world)
      (assoc-in [:chains :shows s1 :tracks 0 :effects] [{:id rh-sat :effect-id :saturation :enabled? true :params {:amount 1.0}}])
      (assoc-in [:recording :armed s1] #{})
      (assoc-in [:recording :settings :automation-arm?] true)
      (history/mark-clean)))

(defn- rh-amount-edit [v & [g]]
  (cond-> {:event/type :chain/update-param :domain :timeline-tracks :entity-key [:show s1] :effect-path [0 :effects 0]
           :effect-instance-id rh-sat :owner-id t-hit :param-key :amount :value v}
    g (assoc :history/gesture-id g)))

(defn- rh-amount [s] (get-in s [:chains :shows s1 :tracks 0 :effects 0 :params :amount]))

(defn- rh-amount-report [s last?]
  {:event/type :recording/pass-ended :session (get-in s [:recording :session :id]) :show-id s1 :pass 1 :span [0.0 4.0]
   :ended (if last? :stop :wrap) :last? last? :loop? false :stamps {} :offsets {} :beat-offset 0.0 :samples {}
   :param-runs {[rh-sat :amount] [{:from 1.0 :points [[1.0 0.75] [2.0 0.9]] :open? false}]}})

(defn- rh-begin [s g] (rh-run s {:event/type :history/begin-transaction :label "Adjust Amount" :source-id [:test :amount]
                                 :history/gesture-id g}))

(defn- rh-commit [s g] (rh-run s {:event/type :history/commit-transaction :history/gesture-id g}))

(deftest hand-edits-fold-into-the-pass-step-test
  (let [s (record (rh-arm-world) {:beats 0.0 :running? false})
        s (-> s
              (rh-run (rh-amount-edit 1.5))
              (rh-begin rh-press) (rh-run (rh-amount-edit 1.8 rh-press)) (rh-commit rh-press))]
    (is (= {:gesture rh-press} (dissoc (get-in s [:recording :session :hand [rh-sat :amount]]) :n))
        "the session marks the hand move, with the press it was made in")
    (is (= 2 (count (pipeline/undo-labels s))) "each hand edit a step while the pass runs")
    (let [written (rh-run s (rh-amount-report s true))
          back (rh-run written {:event/type :edit/undo})]
      (is (= ["Record Automation"] (pipeline/undo-labels written)) "one recording, one undo step, as Live's")
      (is (= 1.0 (rh-amount back)) "Undo takes back the hand moves")
      (is (not-any? :param (get-in back [:chains :shows s1 :items])) "and the curve the pass wrote"))))

(deftest a-pass-write-keeps-an-open-press-test
  (let [s (-> (record (rh-arm-world) {:beats 0.0 :running? false})
              (rh-begin rh-press) (rh-run (rh-amount-edit 1.5 rh-press)))
        written (rh-run s (rh-amount-report s false))]
    (is (= rh-press (get-in written [:history :transaction :gesture-id])) "the write doesn't seal the press")
    (is (= ["Record Automation"] (pipeline/undo-labels written)) "its moves so far are in the pass's step")
    (let [after (-> written (rh-run (rh-amount-edit 1.8 rh-press)) (rh-commit rh-press))]
      (is (= 1.8 (rh-amount after)) "the press's later moves still go through")
      (is (= ["Record Automation" "Adjust Amount"] (pipeline/undo-labels after)))
      (is (= 1.5 (rh-amount (rh-run after {:event/type :edit/undo}))) "its step starts after the write"))))

(def ^:private rh-drag #uuid "00000000-0000-4000-8000-0000000004da")
(def ^:private rh-other-clip #uuid "00000000-0000-4000-8000-0000000004cc")

(defn- rh-drag-world []
  (-> (rh-world)
      (update-in [:chains :shows s1] model/apply-op {:op :add-track :track-id :t-other})
      (update-in [:chains :shows s1 :items] conj {:id rh-other-clip :type :preset :preset-id :circle :enabled? true
                                                  :track-id :t-other :timeline/start 20.0 :timeline/duration 4.0})
      (update-in [:chains :shows s1] model/normalize-timeline-cue)
      (history/mark-clean)))

(defn- rh-other-start [s]
  (:timeline/start (some #(when (= rh-other-clip (:id %)) %) (get-in s [:chains :shows s1 :items]))))

(defn- rh-taken? [s]
  (boolean (seq (:takes (model/find-track (get-in s [:chains :shows s1 :tracks]) t-hit)))))

(defn- rh-move [s]
  (rh-run s {:event/type :timeline/apply-op :show-id s1 :op {:op :move-clips :clip-ids [rh-other-clip] :delta 1.0}
             :history/gesture-id rh-drag}))

(deftest a-pass-write-seals-another-press-as-its-own-step-test
  (let [world (rh-drag-world)
        s (-> (record world {:beats 0.0 :running? false})
              (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock)
              (rh-run {:event/type :vibe/release :role :hit :input-time 100550} 100550 stopped-clock)
              (rh-run {:event/type :history/begin-transaction :label "Move Clip" :source-id [:canvas :clip]
                       :history/gesture-id rh-drag}))
        report {:event/type :recording/pass-ended :session (get-in s [:recording :session :id]) :show-id s1 :pass 1
                :span [8.0 12.0] :ended :stop :last? true :loop? false :offsets {} :samples {}
                :stamps (into {} (map (fn [e] [(:seq e) 9.0])) (get-in s [:recording :log]))}]
    (testing "a clip drag held across the write, the clip not moved yet (the canvas moves it at release)"
      (let [written (rh-run s report)]
        (is (= ["Record Take 1"] (pipeline/undo-labels written)) "the Record step alone")
        (is (= rh-drag (get-in written [:history :transaction :gesture-id])) "the press stays open")
        (is (= 20.0 (rh-other-start (rh-run written {:event/type :history/abort-transaction :history/gesture-id rh-drag})))
            "Escape: the clip where the drag started, the take kept")
        (let [released (-> written rh-move (rh-run {:event/type :history/commit-transaction :history/gesture-id rh-drag}))
              undo #(rh-run % {:event/type :edit/undo})]
          (is (= ["Record Take 1" "Move Clip"] (pipeline/undo-labels released)))
          (is (= [20.0 true] ((juxt rh-other-start rh-taken?) (undo released))) "Undo the move: the take stays")
          (is (= [20.0 false] ((juxt rh-other-start rh-taken?) (undo (undo released)))) "Undo Record: the document before the write"))))
    (testing "the press moved the document before the write: that half is its own step, under the Record step"
      (let [written (rh-run (rh-move s) report)
            undo #(rh-run % {:event/type :edit/undo})]
        (is (= ["Move Clip" "Record Take 1"] (pipeline/undo-labels written)))
        (is (= [21.0 false] ((juxt rh-other-start rh-taken?) (undo written))) "Undo Record takes back the write alone")
        (is (= 21.0 (rh-other-start (rh-run written {:event/type :history/abort-transaction :history/gesture-id rh-drag})))
            "Escape returns to just after the write")))))

(deftest arm-is-session-state-test
  (let [s (rh-run (rh-world) {:event/type :recording/arm :show-id s1 :track-id t-hit :armed? false})]
    (is (= #{t-vibe} (get-in s [:recording :armed s1])))
    (is (empty? (pipeline/undo-labels s)))
    (is (false? (boolean (get-in s [:project :dirty?]))) "not an unsaved change")
    (is (= {} (get-in (rh-run s {:event/type :file/new-project :force? true}) [:recording :armed])) "New clears it")
    (testing "New keeps the options"
      (let [s (rh-run s {:event/type :recording/set-option :key :count-in :value 4})]
        (is (= 4 (get-in (rh-run s {:event/type :file/new-project :force? true}) [:recording :settings :count-in])))))))

(deftest set-input-is-one-undo-step-test
  (let [s (rh-run (rh-world) {:event/type :recording/set-input :show-id s1 :track-id t-hit :role :accent :on? true})]
    (is (= #{:hit :accent} (get-in (model/find-track (get-in s [:chains :shows s1 :tracks]) t-hit) [:record :input])))
    (is (= ["Set Track Input"] (pipeline/undo-labels s)))
    (let [off (-> s
                  (rh-run {:event/type :recording/set-input :show-id s1 :track-id t-hit :role :accent :on? false})
                  (rh-run {:event/type :recording/set-input :show-id s1 :track-id t-hit :role :hit :on? false}))]
      (is (nil? (:record (model/find-track (get-in off [:chains :shows s1 :tracks]) t-hit))) "no role: no :record"))))

(deftest add-performance-tracks-test
  (let [s (rh-run (assoc-in (rh-world) [:recording :armed s1] #{}) {:event/type :recording/add-performance-tracks :show-id s1})
        tracks (get-in s [:chains :shows s1 :tracks])
        folder (last tracks)]
    (is (= "Performance" (:name folder)))
    (is (= [["HIT" #{:hit}] ["ACCENT" #{:accent}] ["FLASH" #{:flash}] ["VIBE" #{:vibe}] ["BLACKOUT" #{:blackout}]]
           (mapv (juxt :name (comp :input :record)) (:items folder))))
    (is (= (set (map :id (:items folder))) (get-in s [:recording :armed s1])) "all armed")
    (is (= ["Add Performance Tracks"] (pipeline/undo-labels s)) "one undo step")
    (is (= ["#E67E22" "#9B59B6" "#D9B84A" "#2EAD8F" "#D9577A"] (mapv :color (:items folder)))
        "each role its own palette colour, not the next ones after the show's two tracks")))

(deftest clear-record-control-test
  (let [bound (-> (rh-world) (assoc-in [:config :input :trigger-map {:source :osc :id :record}] {:type :record}) history/mark-clean)
        s (rh-run bound {:event/type :recording/clear-control})]
    (is (empty? (get-in s [:config :input :trigger-map])))
    (is (= ["Clear Record Control"] (pipeline/undo-labels s)))
    (is (= {{:source :osc :id :record} {:type :record}}
           (get-in (rh-run (assoc-in bound [:ui :show-lock?] true) {:event/type :recording/clear-control}) [:config :input :trigger-map]))
        "refused under the lock")))

(deftest new-and-open-wait-for-the-take-test
  (let [s (record (rh-world) {:beats 0.0 :running? false})]
    (doseq [event [{:event/type :file/new-project :force? true} {:event/type :file/open}
                   {:event/type :file/project-loaded :file-path "x.zip" :contents {}}]]
      (let [after (rh-run s event)]
        (is (= "Stop recording first: the take isn't written yet." (notice after)) (str (:event/type event)))
        (is (= (:chains s) (:chains after)))
        (is (some? (get-in after [:recording :session])))))
    (testing "once it is gone they go through"
      (is (nil? (get-in (rh-run (assoc-in s [:recording :session] nil) {:event/type :file/new-project :force? true})
                        [:chains :shows s1]))))))

(deftest sync-turned-off-ends-the-session-test
  (let [cdj (-> (rh-world)
                (assoc-in [:chains :shows s1 :timeline/chase] :djlink)
                (assoc-in [:chains :shows s1 :timeline/tempo-bpm] 128.0)
                (assoc-in [:chains :shows s1 :show/track] {:title "Strobe" :artist "deadmau5" :duration-ms 637000}))
        s (record cdj)
        _ (is (true? (get-in s [:recording :session :chased?])))
        off (rh-run s {:event/type :timeline/apply-op :show-id s1 :op {:op :set-tempo :bpm nil}})]
    (is (nil? (get-in off [:chains :shows s1 :timeline/chase])) "normalizing turned its sync off (it needs a BPM)")
    (is (= :stop (get-in off [:recording :session :stop :why])) "wrap-capture sees it")))

(deftest wrap-capture-logs-for-capture-without-a-session-test
  (let [w (rh-world)
        s (rh-run w {:event/type :vibe/press :role :hit :input-time 100500})
        settled (rh-run s {:event/type :timeline/set-cursor-beat :show-id s1 :beat 4.0})]
    (is (nil? (recording/session s)))
    (is (= [:press :vibe-change :voice-start] (mapv :kind (get-in s [:recording :log])))
        "R2: the always-on log keeps what was played, for Capture")
    (is (identical? (get-in s [:recording :log]) (get-in settled [:recording :log]))
        "an event that touches neither the playback nor the vibe engine logs nothing")))

(deftest exit-waits-for-the-take-test
  (let [s (record (rh-world) {:beats 0.0 :running? false})
        effects (events/handle-event-pipeline {:event/type :file/exit :force? true :state s :time 100000})]
    (is (not (:system/exit effects)) "Exit (and closing the main window, which sends it) waits")
    (is (= "Stop recording first: the take isn't written yet." (get-in effects [:state :ui :notice :text])))
    (is (:system/exit (events/handle-event-pipeline {:event/type :file/exit :force? true
                                                     :state (assoc-in s [:recording :session] nil) :time 100000}))
        "once the session is gone it goes")))

(deftest record-quantization-runs-with-the-lock-on-test
  (let [[s report] (hit-pass)
        s (-> s
              (assoc-in [:recording :session :quantize] 0.25)
              (assoc-in [:ui :show-lock?] true))
        report (update report :stamps update-vals (constantly 9.1))
        written (rh-run s report)
        hit-lane (filter #(and (= t-hit (:track-id %)) (:take-id %)) (get-in written [:chains :shows s1 :items]))]
    (is (= ["Record Take 1" "Record Quantization"] (pipeline/undo-labels written))
        "the show lock lets :timeline/apply-op through (only Undo is refused): its own step after the take")
    (is (seq hit-lane))
    (is (every? #(= 9.0 (:timeline/start %)) hit-lane) "9.1 on the 1/16 grid")))

(defn- cap-g ^double [t] (/ (- (double t) 80000.0) 500.0))

(defn- cap-play
  [state steps]
  (reduce (fn [[s cap] [t event]]
            (let [s' (rh-run s (assoc event :input-time t) t stopped-clock)]
              [s' (recording-capture/capture-step cap s' {:global {:effective-beats (cap-g t)}} t t)]))
          [state (recording-capture/capture-step nil state {:global {:effective-beats (cap-g 89000)}} 89000 89000)]
          steps))

(defn- cap-taps [& ts]
  (mapcat (fn [t] [[t {:event/type :vibe/press :role :hit}] [(+ t 100) {:event/type :vibe/release :role :hit}]]) ts))

(defn- capture!
  ([sc t] (capture! sc t {:event/type :recording/capture :show-id s1} {}))
  ([[state cap] t event runs]
   (let [effects (events/handle-event-pipeline (assoc event :state state :time t))
         read (:show-clock/read effects)]
     (is (true? (:capture? read)) "it reads the capture stamps")
     (if read
       (rh-run (or (:state effects) state)
               (assoc (:on-read read) :clock (recording-capture/capture-clock {:capture cap :global {:effective-beats (cap-g t)} :runs runs}))
               t stopped-clock)
       (or (:state effects) state)))))

(defn- lane-presses [state]
  (mapv :timeline/start (filter #(and (= :press (:type %)) (:take-id %) (= t-hit (:track-id %))) (get-in state [:chains :shows s1 :items]))))

(deftest capture-stopped-is-one-undo-step-test
  (let [sc (cap-play (rh-world) (cap-taps 100750 101500))
        before (first sc)
        s (capture! sc 102000)]
    (is (= [9.5 11.0] (lane-presses s)) "global 41.5 and 43.0, their bar 40 at the cursor's bar 8")
    (is (= ["Capture"] (pipeline/undo-labels s)))
    (is (= (:playback before) (:playback s)) "the show isn't started: Capture lights nothing")
    (is (= (:vibe-runtime before) (:vibe-runtime s)))
    (is (= (:timing before) (:timing s)) "nor changes the BPM")
    (is (= (get-in before [:chains :shows s1 :items]) (get-in (rh-run s {:event/type :edit/undo}) [:chains :shows s1 :items]))
        "Undo takes it back (the takes shown stay shown: a live field)")))

(deftest capture-playing-at-the-shows-beat-test
  (let [run #uuid "00000000-0000-4000-8000-0000000000c1"
        [state cap] (cap-play (rh-world) (cap-taps 100750 101500))
        state (-> state
                  (assoc-in [:playback :active-cues [:show s1]] {:run run :timeline? true :start-beat 0.0})
                  (assoc-in [:playback :playing?] true))
        s (capture! [state cap] 102000 {:event/type :recording/capture :show-id s1} {run {:accumulated-beats 21.0}})]
    (is (= [18.5 20.0] (lane-presses s)) "the show at 21.0 while the global clock is at 44: 41.5 and 43.0 at 18.5 and 20.0")
    (is (= (:playback state) (:playback s)) "the show plays on as it was")))

(deftest capture-overdub-keeps-the-looks-and-curves-it-never-recorded-test
  (let [fx {:id #uuid "00000000-0000-4000-8000-0000000000f1" :type :fx :name "Look" :effects []
            :track-id t-hit :timeline/start 8.0 :timeline/duration 8.0}
        master {:automation {:slider-1 [[8.0 1.0] [16.0 0.5]]}}
        w (-> (rh-world)
              (assoc-in [:chains :shows s1 :tracks 0 :record :input] #{:hit :fx :fader-1})
              (update-in [:chains :shows s1 :items] conj fx)
              (assoc-in [:chains :shows s1 :master] master)
              (assoc-in [:recording :settings :overdub?] true))
        s (capture! (cap-play w (cap-taps 100750 101500)) 102000)
        main (remove :take-id (get-in s [:chains :shows s1 :items]))
        at-9 (fn [type] (some #(and (= type (:type %)) (model/active-at? % 9.0)) main))
        takes (:takes (model/find-track (get-in s [:chains :shows s1 :tracks]) t-hit))]
    (is (= [9.5 11.0] (lane-presses s)) "the presses are captured")
    (is (at-9 :fx) "Capture logs no look, so the show's own look was heard: the main lane still plays it")
    (is (= master (get-in s [:chains :shows s1 :master])) "nor does it sample a fader, so the Master's curve plays on")
    (is (= ["Capture"] (mapv :name takes)) "and nothing went to a Kept take")))

(deftest capture-with-record-quantization-and-the-lock-test
  (let [sc (cap-play (-> (rh-world)
                         (assoc-in [:ui :timeline-prefs :quantize :record] 1.0)
                         (assoc-in [:ui :show-lock?] true))
                     (cap-taps 100750 101500))
        s (capture! sc 102000)]
    (is (= ["Capture" "Record Quantization"] (pipeline/undo-labels s)) "Record Quantization as its own step, the lock on")
    (is (= [10.0 11.0] (lane-presses s)) "9.5 to the beat grid (a half goes up)")))

(deftest capture-with-record-quantization-leaves-the-quantized-show-to-recover-test
  (let [[state cap] (cap-play (-> (rh-world)
                                  (assoc-in [:rig-file :path] "/r/rig.edn")
                                  (assoc-in [:ui :timeline-prefs :quantize :record] 1.0))
                              (cap-taps 100750 101500))
        clock (recording-capture/capture-clock {:capture cap :global {:effective-beats (cap-g 102000)} :runs {}})
        turn (fn turn [[s written] event]
               (reduce (fn [[s written] [k v]]
                         (case k
                           :state [v written]
                           :recovery/write [s (:files v)]
                           :dispatch (turn [s written] v)
                           [s written]))
                       [s written]
                       (events/ordered-pipeline (assoc event :state s :time 102000))))
        [s written] (turn [state nil] {:event/type :recording/capture :show-id s1 :clock clock :input-time 102000})]
    (is (= [10.0 11.0] (lane-presses s)) "captured, then quantized")
    (is (= (persistent/project-files s) written) "the last copy handed over is the show as it is now")))

(deftest capture-from-a-learned-control-test
  (let [k {:source :osc :id :capture}
        sc (cap-play (assoc-in (rh-world) [:config :input :trigger-map k] {:type :capture}) (cap-taps 100750 101500))
        trigger {:event/type :trigger/input :input-event {:type :trigger :source :osc :id :capture :timestamp 102000}}
        effects (events/handle-event-pipeline (assoc trigger :state (first sc) :time 102000))
        s (capture! [(or (:state effects) (first sc)) (second sc)] 102000 (:dispatch effects) {})]
    (is (= :recording/capture (:event/type (:dispatch effects))))
    (is (= [9.5 11.0] (lane-presses s)) "the editor's show")
    (is (= ["Capture"] (pipeline/undo-labels s)) "its continuation is a new event, so it gets its undo step")))

(deftest capture-refused-while-recording-test
  (let [[state cap] (cap-play (rh-world) (cap-taps 100750))
        s (capture! [(record state) cap] 102000)]
    (is (= "Stop recording first: Capture keeps what you played without Record." (notice s)))))

(deftest clear-capture-control-test
  (let [k {:source :osc :id :capture}
        s (rh-run (-> (rh-world) (assoc-in [:config :input :trigger-map k] {:type :capture})
                      (assoc-in [:config :input :trigger-map {:source :osc :id :record}] {:type :record}))
                  {:event/type :recording/clear-control :action :capture})]
    (is (= {{:source :osc :id :record} {:type :record}} (get-in s [:config :input :trigger-map])))
    (is (= ["Clear Capture Control"] (pipeline/undo-labels s)))))

(defn- rh-with-show
  [state]
  (let [w (rh-world)]
    (-> state
        (assoc-in [:chains :shows s1] (get-in w [:chains :shows s1]))
        (assoc-in [:ui :dialogs :timeline-cue-editor] {:open? true :show-id s1})
        (assoc-in [:ui :timeline-editor s1 :cursor-beat] 8.0)
        (assoc-in [:recording :armed s1] #{t-hit t-vibe}))))

(deftest capture-after-new-test
  (let [[state cap] (cap-play (rh-world) (cap-taps 100750 101500))
        seq-before (get-in state [:recording :next-seq])
        fresh (rh-run state {:event/type :file/new-project :force? true})
        _ (is (<= seq-before (get-in fresh [:recording :next-seq])) "seqs keep counting across New")
        [s2 cap2] (reduce (fn [[s c] [t event]]
                            (let [s' (rh-run s (assoc event :input-time t) t stopped-clock)]
                              [s' (recording-capture/capture-step c s' {:global {:effective-beats (cap-g t)}} t t)]))
                          [(rh-with-show fresh) cap]
                          (cap-taps 104750))
        s (capture! [s2 cap2] 106000)]
    (is (= [9.5] (lane-presses s)) "global 49.5, its bar 48 at the cursor's bar 8")))

(deftest capture-again-after-undo-test
  (let [sc (cap-play (rh-world) (cap-taps 100750 101500))
        s (capture! sc 102000)
        undone (rh-run s {:event/type :edit/undo})
        again (capture! [undone (second sc)] 102100)]
    (is (= [] (lane-presses undone)))
    (is (= [9.5 11.0] (lane-presses again)) "the undone take's mark no longer counts")))
