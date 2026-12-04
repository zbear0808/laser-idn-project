(ns laser-show.events.recording-handlers-test
  "The :recording/* events (02-record.md §8 R1.4) through the real
   pipeline, with :show-clock/read answered from a clock given to run and
   what an event dispatches run inline, as the app runs them."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.templates :as templates]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.recording :as recording]))

(def ^:private s1 #uuid "00000000-0000-4000-8000-0000000005e1")
(def ^:private t-hit #uuid "00000000-0000-4000-8000-0000000000a1")
(def ^:private t-vibe #uuid "00000000-0000-4000-8000-0000000000a2")

(defn- rh-world []
  (-> (domains/build-initial-state)
      (templates/apply-starter-cue-chains)
      (templates/apply-starter-vibes)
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
  "state after event through the pipeline at wall time t, :show-clock/read
   answered with clock (its :now-ms t) and :dispatch run inline."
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
(defn- undo-labels [state] (mapv :description (get-in state [:history :undo-stack])))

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
      (let [paused (rh-run playing {:event/type :timeline/pause :show-id s1})]
        (is (false? (:paused? (intent (record paused))))))))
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
                             "Arm a track to record (Record ▸ Add performance tracks)."]
                            ["no show" (assoc-in (rh-world) [:ui :dialogs :timeline-cue-editor :show-id] nil)
                             "Open a show in the timeline editor to record."]
                            ["a locked tempo" (assoc-in (rh-world) [:chains :shows s1 :timeline/tempo-bpm] 128.0)
                             "This show's tempo is locked at 128.0 BPM and the BPM is 120.0. Match them to record."]
                            ["its zone pattern" (assoc-in (rh-world) [:chains :shows s1 :zone-patterns] [{:effect-id :zone-chase :enabled? true}])
                             "This show moves its pictures with a zone pattern, so it can't be recorded into."]
                            ["being written" (assoc-in (rh-world) [:recording :session] {:id :old :stop {:t 1 :why :toggle}})
                             "Finishing the last take."]]]
    (testing why
      (let [s (record state)]
        (is (= text (notice s)))
        (is (= (intent state) (intent s)))
        (is (= (get-in state [:recording :session]) (get-in s [:recording :session]))))))
  (testing "a locked tempo within 0.05 BPM records"
    (is (some? (get-in (record (assoc-in (rh-world) [:chains :shows s1 :timeline/tempo-bpm] 120.04)) [:recording :session])))))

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
    (is (= :stop (get-in (rh-run s {:event/type :transport/stop}) [:recording :session :stop :why])) "the toolbar's Stop")
    (let [bound (-> s
                    (assoc-in [:config :input :trigger-map {:source :osc :id :b}] {:type :blackout})
                    (rh-run {:event/type :trigger/input :input-event {:type :trigger :source :osc :id :b :timestamp 100500}}))]
      (is (= :stop (get-in bound [:recording :session :stop :why])) "a {:type :blackout} binding: a plain Stop"))
    (let [dark (rh-run s {:event/type :vibe/press :role :blackout})]
      (is (nil? (get-in dark [:recording :session :stop])) "BLACKOUT's own stop doesn't")
      (is (= :all (get-in dark [:playback :requests :restart :keep])))
      (is (= :stop (get-in (rh-run dark {:event/type :transport/stop}) [:recording :session :stop :why])) "a Stop during BLACKOUT does"))
    (testing "with no session, BLACKOUT's stop asks for today's restart"
      (let [dark (rh-run (rh-world) {:event/type :vibe/press :role :blackout})]
        (is (some? (get-in dark [:playback :requests :restart :id])))
        (is (not (contains? (get-in dark [:playback :requests :restart]) :keep)))))))

(defn- hit-pass
  "rh-world recording a HIT tap, and the report of its pass [8 12]."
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
    (is (= ["Record Take 1"] (undo-labels written)) "one step, the pass handler's label")
    (is (true? (get-in written [:project :dirty?])))
    (let [undone (get-in (rh-run written {:event/type :edit/undo}) [:chains :shows s1])
          bare (fn [show] (update show :tracks (fn [ts] (mapv #(dissoc % :takes-shown?) ts))))]
      (is (= (bare (get-in s [:chains :shows s1])) (bare undone))
          "Undo gives the show back (the live :takes-shown? is grafted back, as T1's P-13 has it)"))))

(deftest pass-ended-twice-changes-nothing-test
  (let [[s report] (hit-pass)
        once (rh-run s report)]
    (is (identical? (:chains once) (:chains (rh-run once report))))
    (is (= (undo-labels once) (undo-labels (rh-run once report))))))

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
    (is (empty? (undo-labels s)) "its own event gets no undo step (:source-trigger)")
    (let [s (-> s
                (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock)
                (rh-run {:event/type :vibe/release :role :hit :input-time 100550} 100550 stopped-clock))
          sess (get-in s [:recording :session])
          report {:event/type :recording/pass-ended :session (:id sess) :show-id s1 :pass 1 :span [8.0 12.0] :ended :stop
                  :last? true :stamps (into {} (map (fn [e] [(:seq e) 9.0])) (get-in s [:recording :log])) :offsets {}}]
      (is (= ["Record Take 1"] (undo-labels (rh-run s report))) "but the pass does"))))

(deftest record-while-show-locked-test
  (let [locked (assoc-in (rh-world) [:ui :show-lock?] true)
        s (record locked {:beats 0.0 :running? false})]
    (is (some? (get-in s [:recording :session])) "Record goes through the lock (Q-R3)")
    (let [[_ report] (hit-pass)
          s (-> s
                (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock)
                (rh-run {:event/type :vibe/release :role :hit :input-time 100550} 100550 stopped-clock))
          report (assoc report :session (get-in s [:recording :session :id])
                        :stamps (into {} (map (fn [e] [(:seq e) 9.0])) (get-in s [:recording :log])))
          written (rh-run s report)]
      (is (seq (:takes (model/find-track (get-in written [:chains :shows s1 :tracks]) t-hit))) "the pass is written")
      (is (= ["Record Take 1"] (undo-labels written)))
      (is (= (get-in written [:chains :shows s1]) (get-in (rh-run written {:event/type :edit/undo}) [:chains :shows s1]))
          "and Undo is refused while the lock is on")
      (is (some #(= "Kept 1" (:name %)) (:takes (model/find-track (get-in written [:chains :shows s1 :tracks]) t-vibe)))
          "nothing replaced was lost: VIBE's clip went to a Kept take"))
    (testing "the lock switched on mid-pass"
      (let [s (-> (record (rh-world) {:beats 0.0 :running? false})
                  (assoc-in [:ui :show-lock?] true)
                  (rh-run {:event/type :vibe/press :role :hit :input-time 100500} 100500 stopped-clock))]
        (is (= [:press :vibe-change :voice-start] (map :kind (get-in s [:recording :log]))) "still logged")))))

(deftest arm-is-session-state-test
  (let [s (rh-run (rh-world) {:event/type :recording/arm :show-id s1 :track-id t-hit :armed? false})]
    (is (= #{t-vibe} (get-in s [:recording :armed s1])))
    (is (empty? (undo-labels s)))
    (is (false? (boolean (get-in s [:project :dirty?]))) "not an unsaved change")
    (is (= {} (get-in (rh-run s {:event/type :file/new-project :force? true}) [:recording :armed])) "New clears it")
    (testing "New keeps the options"
      (let [s (rh-run s {:event/type :recording/set-option :key :count-in :value 4})]
        (is (= 4 (get-in (rh-run s {:event/type :file/new-project :force? true}) [:recording :settings :count-in])))))))

(deftest set-input-is-one-undo-step-test
  (let [s (rh-run (rh-world) {:event/type :recording/set-input :show-id s1 :track-id t-hit :role :accent :on? true})]
    (is (= #{:hit :accent} (get-in (model/find-track (get-in s [:chains :shows s1 :tracks]) t-hit) [:record :input])))
    (is (= ["Set Track Input"] (undo-labels s)))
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
    (is (= ["Add Performance Tracks"] (undo-labels s)) "one undo step")))

(deftest clear-record-control-test
  (let [bound (-> (rh-world) (assoc-in [:config :input :trigger-map {:source :osc :id :record}] {:type :record}) history/mark-clean)
        s (rh-run bound {:event/type :recording/clear-control})]
    (is (empty? (get-in s [:config :input :trigger-map])))
    (is (= ["Clear Record Control"] (undo-labels s)))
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

(deftest wrap-capture-changes-nothing-without-a-session-test
  (let [w (rh-world)
        s (rh-run w {:event/type :vibe/press :role :hit :input-time 100500})]
    (is (identical? (:recording w) (:recording s)))
    (is (nil? (recording/session s)))))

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
    (is (= ["Record Take 1" "Record Quantization"] (undo-labels written))
        "the show lock lets :timeline/apply-op through (only Undo is refused): its own step after the take")
    (is (seq hit-lane))
    (is (every? #(= 9.0 (:timeline/start %)) hit-lane) "9.1 on the 1/16 grid")))
