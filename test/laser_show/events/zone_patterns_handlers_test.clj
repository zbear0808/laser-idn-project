(ns laser-show.events.zone-patterns-handlers-test
  "The zone patterns' and the pattern pads' events (zones plan Z5, 07 §6,
   §7.3): a cue's pattern from its chip, a new pattern cell, a pad's press on
   the beat or the bar, the STEP pad, and a cue's pattern edited as a chain."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.zone-patterns :as zone-patterns-handlers]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.pipeline :as pipeline]))

(defn- fresh
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-effects)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:playback :playing?] true)
      (history/mark-clean)))

(defn- patterns [state col row] (get-in state [:chains :cue-chains [col row] :zone-patterns]))

(defn- clock [beats & {:as more}] (merge {:beats beats :running? true :now-ms 10000} more))

(defn- schedule [state pad clock & {:as more}]
  (:state (zone-patterns-handlers/handle (merge {:event/type :pattern-pads/schedule :pad pad :clock clock :state state} more))))

(defn- pads [state] (select-keys (:pattern-pads state) [:style :pending]))

(deftest set-cue-pattern-adds-a-preset-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})
        [p :as ps] (patterns s 0 0)]
    (is (= 1 (count ps)) "a cue keeps one pattern (v1)")
    (is (= (:params (zone-patterns/preset-instance :alternate :cue)) (:params p)) "the style's preset, on the cue's clock")
    (is (= :zone-pattern (:effect-id p)))
    (is (uuid? (:id p)))
    (is (true? (:enabled? p)))
    (is (= "Change Zone Pattern" (history/undo-label (:history s))) "an undo step")
    (is (true? (get-in s [:project :dirty?])) "unsaved")
    (testing "None takes it away"
      (is (nil? (patterns (pipeline/run-event s {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style nil}) 0 0))))
    (testing "an empty cell has no cue to give one to; a style that isn't one changes nothing"
      (let [s0 (fresh)]
        (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/set-cue-pattern :cue-key [7 3] :style :chase}))))
        (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :spin}))))))))

(deftest set-cue-pattern-keeps-zones-test
  (let [s (-> (fresh)
              (pipeline/run-event {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})
              (assoc-in [:chains :cue-chains [0 0] :zone-patterns 0 :params :zones] [:auto/left :auto/center])
              (assoc-in [:chains :cue-chains [0 0] :zone-patterns 0 :params :rate] 2.0))
        before (first (patterns s 0 0))
        after (first (patterns (pipeline/run-event s {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :chase}) 0 0))]
    (is (= :chase (get-in after [:params :style])) "the style changes")
    (is (= (dissoc (:params before) :style) (dissoc (:params after) :style)) "the zones, the rate and the rest stay, as a pad switches it")
    (is (= (:id before) (:id after)) "the same pattern")))

(deftest set-cue-pattern-edits-the-zone-pattern-not-item-0-test
  (let [other {:id :o :effect-id :test-other-stage :enabled? true :params {:keep 1}}
        with-other (fn [s] (assoc-in s [:chains :cue-chains [0 0] :zone-patterns] [other]))
        added (pipeline/run-event (with-other (fresh)) {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})
        [o p :as ps] (patterns added 0 0)]
    (is (= 2 (count ps)) "a pattern joins the other stage effect")
    (is (= other o) "which stays as it was")
    (is (= :zone-pattern (:effect-id p)))
    (testing "a second pick changes that pattern's style"
      (let [[o2 p2 :as ps2] (patterns (pipeline/run-event added {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :chase}) 0 0)]
        (is (= 2 (count ps2)))
        (is (= other o2))
        (is (= (:id p) (:id p2)))
        (is (= :chase (get-in p2 [:params :style])))))
    (testing "None takes the pattern away and leaves the other"
      (is (= [other] (patterns (pipeline/run-event added {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style nil}) 0 0))))))

(deftest set-cue-pattern-on-a-show-test
  (let [u #uuid "6f1c0000-0000-0000-0000-000000000001"
        u2 #uuid "6f1c0000-0000-0000-0000-000000000002"
        s0 (history/mark-clean (assoc-in (fresh) [:chains :shows u] {:editor-type :timeline :items [] :name "Intro"}))
        s (pipeline/run-event s0 {:event/type :zone-patterns/set-cue-pattern :cue-key [:show u] :style :chase})
        [p :as ps] (get-in s [:chains :shows u :zone-patterns])]
    (is (= 1 (count ps)) "the show gets the style's preset")
    (is (= (:params (zone-patterns/preset-instance :chase :cue)) (:params p)))
    (is (= (:chains s0) (update-in (:chains s) [:shows u] dissoc :zone-patterns)) "only the show changes, never a grid cell")
    (is (= "Change Zone Pattern" (history/undo-label (:history s))))
    (is (= :alternate (get-in (pipeline/run-event s {:event/type :zone-patterns/set-cue-pattern :cue-key [:show u] :style :alternate})
                              [:chains :shows u :zone-patterns 0 :params :style]))
        "a style on a show with one changes the style only")
    (is (nil? (get-in (pipeline/run-event s {:event/type :zone-patterns/set-cue-pattern :cue-key [:show u] :style nil}) [:chains :shows u :zone-patterns]))
        "None takes it away")
    (testing "a show that isn't there changes nothing, and is not made"
      (let [after (pipeline/run-event s0 {:event/type :zone-patterns/set-cue-pattern :cue-key [:show u2] :style :chase})]
        (is (= (:chains s0) (:chains after)))
        (is (not (contains? (get-in after [:chains :shows]) u2)))))
    (testing "an event that names no cue changes nothing"
      (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/set-cue-pattern :style :chase})))))))

(deftest new-cell-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/new-cell :col 2 :row 1 :style :chase})
        cell (get-in s [:chains :effect-chains [2 1]])
        [fx] (:items cell)]
    (is (= (:params (zone-patterns/preset-instance :chase :cell)) (:params fx)) "the style's preset, counting the show's beats")
    (is (false? (:active? cell)) "it starts off: a pattern moves pictures at once")
    (is (some? (:id fx)))
    (is (= "New Zone Pattern" (history/undo-label (:history s))))
    (is (true? (get-in s [:ui :dialogs :effect-chain-editor :open?])) "its editor opens")
    (is (= [2 1] ((juxt :col :row) (get-in s [:ui :dialogs :effect-chain-editor]))))
    (testing "a style that is none: nothing"
      (is (nil? (get-in (pipeline/run-event (fresh) {:event/type :zone-patterns/new-cell :col 2 :row 1 :style :no-such-style})
                        [:chains :effect-chains [2 1]]))))
    (testing "a cell that has effects is left as it is (the Master at [0 3])"
      (let [s0 (fresh)]
        (is (= (get-in s0 [:chains :effect-chains [0 3]])
               (get-in (pipeline/run-event s0 {:event/type :zone-patterns/new-cell :col 0 :row 3 :style :chase}) [:chains :effect-chains [0 3]])))))))

(deftest add-cue-reroute-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
        [rr :as ps] (patterns s 0 0)]
    (is (= 1 (count ps)))
    (is (= :reroute (:effect-id rr)))
    (is (= {:table {}} (:params rr)) "an empty table: it moves nothing yet")
    (is (uuid? (:id rr)))
    (is (true? (:enabled? rr)))
    (is (= "Add Reroute" (history/undo-label (:history s))) "an undo step")
    (is (true? (get-in s [:project :dirty?])))
    (is (= {:open? true :cue-key [0 0] :effect-id :reroute} (get-in s [:ui :dialogs :zone-pattern-editor])) "the effect window opens on it")
    (testing "a cue that has one: it opens, and none is added"
      (let [s2 (pipeline/run-event (assoc-in s [:ui :dialogs :zone-pattern-editor :open?] false) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})]
        (is (= ps (patterns s2 0 0)))
        (is (true? (get-in s2 [:ui :dialogs :zone-pattern-editor :open?])))))
    (testing "a Reroute goes after the cue's pattern, and a pattern picked later goes before it"
      (let [pattern-first (-> (fresh)
                              (pipeline/run-event {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})
                              (pipeline/run-event {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]}))
            reroute-first (pipeline/run-event s {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})]
        (is (= [:zone-pattern :reroute] (mapv :effect-id (patterns pattern-first 0 0))))
        (is (= [:zone-pattern :reroute] (mapv :effect-id (patterns reroute-first 0 0))))
        (is (= [:reroute] (mapv :effect-id (patterns (pipeline/run-event reroute-first {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style nil}) 0 0)))
            "None takes the pattern, not the Reroute")))
    (testing "remove takes it away, and leaves the pattern"
      (let [both (pipeline/run-event s {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})
            after (pipeline/run-event both {:event/type :zone-patterns/remove-cue-reroute :cue-key [0 0]})]
        (is (= [:zone-pattern] (mapv :effect-id (patterns after 0 0))))
        (is (= "Remove Reroute" (history/undo-label (:history after))))
        (is (nil? (patterns (pipeline/run-event s {:event/type :zone-patterns/remove-cue-reroute :cue-key [0 0]}) 0 0)) "the last one: the key goes")))
    (testing "on a show"
      (let [u #uuid "6f1c0000-0000-0000-0000-000000000003"
            s0 (assoc-in (fresh) [:chains :shows u] {:editor-type :timeline :items [] :name "Intro"})]
        (is (= [:reroute] (mapv :effect-id (get-in (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute :cue-key [:show u]}) [:chains :shows u :zone-patterns]))))))
    (testing "no cue there, or none named: nothing"
      (let [s0 (fresh)]
        (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute :cue-key [7 3]}))))
        (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute}))))
        (is (not (get-in (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute :cue-key [7 3]}) [:ui :dialogs :zone-pattern-editor :open?])))))))

(deftest new-reroute-cell-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/new-cell :col 2 :row 1 :style :reroute})
        cell (get-in s [:chains :effect-chains [2 1]])
        [fx] (:items cell)]
    (is (= :reroute (:effect-id fx)))
    (is (= {:table {}} (:params fx)))
    (is (false? (:active? cell)))
    (is (= "New Zone Pattern" (history/undo-label (:history s))))
    (is (true? (get-in s [:ui :dialogs :effect-chain-editor :open?])))))

(deftest press-reads-the-clock-then-schedules-test
  (is (= {:show-clock/read {:on-read {:event/type :pattern-pads/schedule :pad :chase :bar? false :input-time 1234}}}
         (zone-patterns-handlers/handle {:event/type :pattern-pads/press :pad :chase :input-time 1234 :src :input :state (fresh)}))
      "no handler reads the clock: the inline effect hands it the beats")
  (testing "the effect continues the press with the clock: here no clock thread runs, so at once"
    (state/init-state! (fresh))
    (events/event-handler {:event/type :pattern-pads/press :pad :chase})
    (is (= {:style :chase :pending nil} (pads (state/get-raw-state)))))
  (testing "an unknown pad: nothing"
    (let [s0 (fresh)]
      (is (= {:state s0} (zone-patterns-handlers/handle {:event/type :pattern-pads/press :pad :spin :state s0}))))))

(deftest press-within-50-ms-switches-now-test
  (is (= {:style :off :pending nil} (pads (schedule (fresh) :off (clock 16.04)))) "40 ms after beat 16")
  (let [s (schedule (fresh) :off (clock 16.5))]
    (is (nil? (get-in s [:pattern-pads :style])) "As set until it lands")
    (is (= {:style :off :at-beat 17.0 :bar? false} (dissoc (get-in s [:pattern-pads :pending]) :id)) "otherwise the next beat")
    (is (some? (get-in s [:pattern-pads :pending :id])) "named, for the commit")
    (testing "As set's pad is nil, as the pads' style is"
      (is (= {:style nil :pending nil} (pads (schedule s :as-set (clock 16.6)))) "pressing the active one cancels the wait"))))

(deftest shift-waits-for-the-bar-test
  (is (= 20.0 (get-in (schedule (fresh) :random (clock 17.0) :bar? true) [:pattern-pads :pending :at-beat])) "Shift: the next bar")
  (let [s (assoc-in (fresh) [:config :pattern-pads :random :bar?] true)]
    (is (= 20.0 (get-in (schedule s :random (clock 17.0)) [:pattern-pads :pending :at-beat])) "the pad's Switch on the bar, for a key too")
    (is (= 18.0 (get-in (schedule s :chase (clock 17.5)) [:pattern-pads :pending :at-beat])) "another pad's isn't")))

(deftest no-clock-switches-at-once-test
  (doseq [[label s c] [["the clock thread off" (fresh) (clock 16.5 :running? false)]
                       ["the transport stopped" (assoc-in (fresh) [:playback :playing?] false) (clock 16.5)]]]
    (testing label
      (is (= {:style :swap :pending nil} (pads (schedule s :swap c))))))
  (testing "a tempo of 0 or ##NaN in app state reads as the default (ex/bpm): the next beat; switch-at's own no-tempo case is pad-timing-test's"
    (doseq [bad [0.0 ##NaN]]
      (is (= 17.0 (get-in (schedule (assoc-in (fresh) [:timing :bpm] bad) :swap (clock 16.5)) [:pattern-pads :pending :at-beat]))
          (pr-str bad)))))

(deftest input-time-backs-the-beats-off-test
  (is (= {:style :chase :pending nil} (pads (schedule (fresh) :chase (clock 16.32 :now-ms 10150) :input-time 10000)))
      "16.32 now, 16.02 when the key was played: within 50 ms of beat 16")
  (is (= 17.0 (get-in (schedule (fresh) :chase (clock 16.32 :now-ms 10000)) [:pattern-pads :pending :at-beat])) "a pad press: from now"))

(deftest pattern-switch-is-live-test
  (let [s0 (fresh)]
    (doseq [[label event] [["at once" {:event/type :pattern-pads/schedule :pad :chase :clock (clock 16.04)}]
                           ["waiting" {:event/type :pattern-pads/schedule :pad :chase :clock (clock 16.5)}]
                           ["a due commit" {:event/type :show-clock/pattern-due :id :x :style :off}]]]
      (testing label
        (let [s (pipeline/run-event (assoc-in s0 [:pattern-pads :pending] (when (= "a due commit" label) {:id :x :style :off :at-beat 1.0 :bar? false}))
                     event)]
          (is (not= (pads s0) (pads s)))
          (is (empty? (get-in s [:history :undo-stack])) "no undo step")
          (is (false? (get-in s [:project :dirty?])) "not unsaved"))))
    (testing "the clock's report lands it only while it is the one waiting"
      (let [w (schedule s0 :off (clock 16.5))
            id (get-in w [:pattern-pads :pending :id])]
        (is (= {:style :off :pending nil} (pads (pipeline/run-event w {:event/type :show-clock/pattern-due :id id :style :off}))))
        (is (= (pads w) (pads (pipeline/run-event w {:event/type :show-clock/pattern-due :id :older :style :chase}))) "one replaced since: nothing")))))

(deftest step-pulses-and-blackout-ignores-test
  (let [s (pipeline/run-event (fresh) {:event/type :pattern-pads/step :src :pad})]
    (is (= {:id 1} (get-in s [:playback :pulses :zone-step])) "a press of the Zone step key, as a cue start pulses :cue")
    (is (= {:id 2} (get-in (pipeline/run-event s {:event/type :pattern-pads/step :src :input :input-time 5}) [:playback :pulses :zone-step])))
    (is (empty? (get-in s [:history :undo-stack])) "a press, no edit")
    (is (false? (get-in s [:project :dirty?]))))
  (testing "during blackout no press pulses (vibe Phase 4's invariant 9)"
    (let [dark (-> (fresh) (assoc-in [:vibe-runtime :blackout?] true) (assoc-in [:playback :playing?] false))]
      (is (= (:playback dark) (:playback (pipeline/run-event dark {:event/type :pattern-pads/step})))))))

(deftest stop-commits-the-pending-switch-test
  (let [w (schedule (fresh) :off (clock 16.5))]
    (doseq [type [:transport/stop :transport/retrigger]]
      (is (= {:style :off :pending nil} (pads (pipeline/run-event w {:event/type type}))) (str type ": the beat it waits for belongs to the old count")))
    (is (= {:style nil :pending nil} (pads (pipeline/run-event (fresh) {:event/type :transport/stop}))) "nothing waiting: As set stays")))

(deftest pad-pointer-and-settings-test
  (let [mouse (fn [shift?] (javafx.scene.input.MouseEvent. javafx.scene.input.MouseEvent/MOUSE_PRESSED 1.0 1.0 1.0 1.0
                                                          javafx.scene.input.MouseButton/PRIMARY 1 (boolean shift?) false false false
                                                          true false false false false true nil))]
    (is (= {:event/type :pattern-pads/press :pad :chase :bar? false :src :pad}
           (:dispatch (zone-patterns-handlers/handle {:event/type :pattern-pads/pointer :pad :chase :fx/event (mouse false) :state (fresh)}))))
    (is (true? (get-in (zone-patterns-handlers/handle {:event/type :pattern-pads/pointer :pad :chase :fx/event (mouse true) :state (fresh)})
                       [:dispatch :bar?]))
        "Shift: the bar")
    (is (= {:event/type :pattern-pads/step :src :pad}
           (:dispatch (zone-patterns-handlers/handle {:event/type :pattern-pads/pointer :pad :step :fx/event (mouse false) :state (fresh)})))
        "STEP's press presses the Zone step key: at once, no beat to wait for"))
  (let [s (pipeline/run-event (fresh) {:event/type :pattern-pads/set-pad-bar :pad :random :bar? true})]
    (is (= {:random {:bar? true}} (get-in s [:config :pattern-pads])))
    (is (= "Change Pad Timing" (history/undo-label (:history s))))
    (is (= {} (get-in (pipeline/run-event s {:event/type :pattern-pads/set-pad-bar :pad :random :bar? false}) [:config :pattern-pads]))))
  (let [k1 {:source :midi :channel 0 :note 40}
        k2 {:source :midi :channel 0 :note 41}
        s (-> (fresh)
              (assoc-in [:config :input :trigger-map k1] {:type :pattern-pad :target :chase})
              (assoc-in [:config :input :trigger-map k2] {:type :zone-step})
              (history/mark-clean))]
    (is (= {k2 {:type :zone-step}} (get-in (pipeline/run-event s {:event/type :pattern-pads/clear-control :pad :chase}) [:config :input :trigger-map]))
        "its key goes, STEP's stays")
    (is (= {k1 {:type :pattern-pad :target :chase}} (get-in (pipeline/run-event s {:event/type :pattern-pads/clear-control :pad :step}) [:config :input :trigger-map]))
        "STEP's control")
    (is (= "Clear Control" (history/undo-label (:history (pipeline/run-event s {:event/type :pattern-pads/clear-control :pad :chase})))))))

(deftest cue-pattern-domain-edits-params-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :chase})
        edited (pipeline/run-event s {:event/type :chain/update-param :domain :cue-zone-patterns :entity-key [0 0]
                       :effect-path [0] :param-key :rate :value 2.0})]
    (is (= 2.0 (get-in (patterns edited 0 0) [0 :params :rate])) "params, modulators and keyframes edit it with no new event")
    (is (= (get-in (patterns s 0 0) [0 :params :zones]) (get-in (patterns edited 0 0) [0 :params :zones])))
    (is (seq (get-in edited [:history :undo-stack])) "an undo step")
    (testing "a modulator on its Offset"
      (let [m (pipeline/run-event s {:event/type :modulator/toggle :domain :cue-zone-patterns :entity-key [0 0]
                      :effect-instance-id (:id (first (patterns s 0 0)))
                      :param-key :offset :param-spec {:min -64.0 :max 64.0} :fx/event true})]
        (is (= :sine (get-in (patterns m 0 0) [0 :params :offset :type])))))
    (testing "the cue's items are untouched"
      (is (= (get-in s [:chains :cue-chains [0 0] :items]) (get-in edited [:chains :cue-chains [0 0] :items]))))))

(deftest edit-ref-table-reads-the-current-table-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
        edit (fn [state e] (pipeline/run-event state {:event/type :chain/edit-ref-table :domain :cue-zone-patterns :entity-key [0 0]
                                       :effect-path [0] :param-key :table :edit e}))
        table #(get-in (patterns % 0 0) [0 :params :table])
        added (-> s
                  (edit {:op :add :refs [:auto/left :auto/right]})
                  (edit {:op :add :refs [:auto/left :auto/right]}))]
    (is (= {:auto/left :auto/left :auto/right :auto/right} (table added)) "two edits sent from one render both land")
    (is (= {:auto/left :auto/odd :auto/right :auto/right} (table (edit added {:op :to :from :auto/left :put :auto/odd}))))
    (is (= "Edit Reroute" (history/undo-label (:history added))))))

(deftest edit-ref-list-reads-the-current-list-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/set-cue-pattern :cue-key [0 0] :style :alternate})
        edit (fn [state e] (pipeline/run-event state {:event/type :chain/edit-ref-list :domain :cue-zone-patterns :entity-key [0 0]
                                                      :effect-path [0] :param-key :zones :edit e}))
        zones #(get-in (patterns % 0 0) [0 :params :zones])]
    (is (= [:auto/left :auto/right] (zones s)))
    (testing "two places put in from one render's + menu both land"
      (is (= [:auto/left :auto/right :auto/center :auto/odd]
             (zones (-> s (edit {:op :toggle :ref :auto/center}) (edit {:op :toggle :ref :auto/odd}))))))
    (testing "two × from one render both take their place out"
      (is (= [] (zones (-> s (edit {:op :remove :ref :auto/left}) (edit {:op :remove :ref :auto/right}))))))
    (testing "a ticked place in the + menu comes out"
      (is (= [:auto/right] (zones (edit s {:op :toggle :ref :auto/left})))))
    (testing "the pair's two pickers from one render both land"
      (is (= [:auto/odd :auto/even]
             (zones (-> s (edit {:op :set-pair :index 0 :ref :auto/odd}) (edit {:op :set-pair :index 1 :ref :auto/even})))))
      (is (= [:auto/odd :auto/right] (zones (-> s (edit {:op :remove :ref :auto/left}) (edit {:op :remove :ref :auto/right})
                                                (edit {:op :set-pair :index 0 :ref :auto/odd}))))
          "an empty lane's pickers show Left and Right, and pick from those"))
    (testing "an op it doesn't know, or a ref that isn't a keyword, changes nothing"
      (is (= [:auto/left :auto/right] (zones (edit s {:op :shuffle}))))
      (is (= [:auto/left :auto/right] (zones (edit s {:op :toggle :ref "center"})))))
    (is (= "Edit Places" (history/undo-label (:history (edit s {:op :toggle :ref :auto/center})))) "an undo step")))

(deftest place-list-reads-a-bad-saved-value-as-the-default-test
  (let [default [:auto/left :auto/right]]
    (doseq [bad [##NaN ##Inf "left" nil {:a 1}]]
      (is (= default (zone-patterns/place-list bad default)) (pr-str bad)))
    (is (= [:auto/odd :auto/left] (zone-patterns/place-list [:auto/odd "x" ##NaN :auto/left :auto/odd] default))
        "keywords only, each once")
    (is (= [:auto/center :auto/right] (zone-patterns/edit-place-list (zone-patterns/place-list "junk" default) {:op :set-pair :index 0 :ref :auto/center})))))
