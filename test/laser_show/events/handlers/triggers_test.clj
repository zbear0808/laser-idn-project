(ns laser-show.events.handlers.triggers-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.triggers :as triggers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.input.devices :as devices]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.gamepad :as gamepad]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.timeline.shows :as shows]
            [laser-show.triggers.bindings :as bindings]
            [laser-show.vibes.watchdog :as watchdog])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(deftest cue-binding-triggers-the-cell-test
  (let [input {:type :trigger :source :keyboard :id :space :timestamp 1000}
        state {:config {:input {:trigger-map
                                {{:source :keyboard :id :space}
                                 {:type :trigger-cue :target (tg/ck 2 1)}}}}
               :trigger-runtime {}}
        result (triggers/handle {:event/type :trigger/input
                                 :state state
                                 :input-event input
                                 :time 1000})]
    (is (= {:event/type :grid/trigger-key :key (tg/ck 2 1)} (select-keys (:dispatch result) [:event/type :key])))
    (is (= #{{:source :keyboard :id :space}}
           (get-in result [:state :trigger-runtime :held-inputs])))))

(deftest bound-agrees-with-handle-input-test
  (let [state {:config {:input {:trigger-map {{:source :keyboard :id :a} {:type :tap-tempo}
                                              {:source :keyboard :id :b} {:type :tap-tempo}
                                              {:source :keyboard :id :c} {:type :tap-tempo}}}}}]
    (doseq [[id expected] [[:a :timing/tap-tempo]
                           [:b :timing/tap-tempo]
                           [:c :timing/tap-tempo]
                           [:d nil]
                           [:e nil]]]
      (testing (str id)
        (let [event (input-events/trigger :keyboard id :pressed)]
          (is (= (some? expected) (bindings/bound? state event)))
          (is (= expected (get-in (triggers/handle-input {:state state :input-event event :time 1})
                                  [:dispatch :event/type]))))))))

(deftest trigger-release-removes-held-input
  (let [input {:type :trigger-release :source :keyboard :id :space :timestamp 1100}
        state {:config {:input {:trigger-map {}}}
               :trigger-runtime {:held-inputs #{{:source :keyboard :id :space}}}}
        result (triggers/handle {:event/type :trigger/input
                                 :state state
                                 :input-event input
                                 :time 1100})]
    (is (empty? (get-in result [:state :trigger-runtime :held-inputs])))))

(def ^:private note-key {:source :midi :channel 0 :note 60})

(def ^:private P {:type :preset :preset-id :circle})

(defn- momentary-state [action-type]
  (tg/placed {:config {:input {:trigger-map
                               {note-key {:type action-type :target (if (= :trigger-cue action-type) (tg/ck 0 0) (tg/fk 0 0))
                                          :behavior :momentary}}}}
              :chains {:cue-chains {[0 0] {:items [P]}}
                       :effect-chains {[0 0] {:items [P] :active? false}}}
              :playback {:active-cues {}}
              :trigger-runtime {}}))

(defn- input [state type]
  (triggers/handle {:event/type :trigger/input
                    :state state
                    :input-event {:type type :source :midi :channel 0 :note 60 :timestamp 1}
                    :time 1}))

(defn- routed
  [state input-event]
  (let [{s :state dispatch :dispatch} (triggers/handle {:event/type :trigger/input :state state
                                                        :input-event input-event :time 1})]
    (cond dispatch (:state (handlers/handle-event (assoc dispatch :state s)))
          s s
          :else state)))

(defn- note
  ([type] (note type 60))
  ([type n] {:type type :source :midi :channel 0 :note n :timestamp 1}))

(defn- grid-outcome
  [state]
  {:selected (get-in state [:grid :selected-cell])
   :intents (update-vals (get-in state [:playback :active-cues] {}) #(cond-> % (uuid? (:run %)) (assoc :run :run)))
   :active-cell (get-in state [:playback :active-cell])
   :playing? (get-in state [:playback :playing?])
   :pulse (get-in state [:playback :pulses :cue])})

(defn- keyboard-edge [state id edge]
  (let [at (if (= :pressed edge) 1000 1400)]
    (triggers/handle-input {:state state :time at
                            :input-event (assoc (input-events/trigger :keyboard id edge) :timestamp at)})))

(defn- no-trigger-holds? [{:keys [trigger-runtime]}]
  (every? empty? ((juxt :activations :held-inputs) trigger-runtime)))

(deftest keyboard-release-balances-a-momentary-cue-press-test
  (let [cue {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary}
        state (tg/placed {:chains {:cue-chains {[0 0] {:items [P]}}}
                          :config {:input {:trigger-map {{:source :keyboard :id :j} cue}}}})
        press (keyboard-edge state :j :pressed)
        playing (:state (handlers/handle-event (assoc (:dispatch press) :state (:state press))))
        release (keyboard-edge playing :j :released)
        stopped (:state (handlers/handle-event (assoc (:dispatch release) :state (:state release))))]
    (is (contains? (get-in playing [:playback :active-cues]) (tg/ck 0 0)))
    (is (bindings/bound? playing (input-events/trigger :keyboard :j :released)))
    (is (= [:grid/release-key cue] [(get-in release [:dispatch :event/type])
                                     (dissoc (get-in release [:dispatch :source-trigger]) :at :run)]))
    (is (not (contains? (get-in stopped [:playback :active-cues]) (tg/ck 0 0))))
    (is (no-trigger-holds? stopped))))

(deftest keyboard-release-survives-remap-or-removal-test
  (let [effect {:type :trigger-effect :behavior :momentary :target (tg/fk 2 1)}
        vibe {:type :vibe :role :hit}
        state {:config {:input {:trigger-map {{:source :keyboard :id :a} effect
                                              {:source :keyboard :id :b} vibe}}}}
        a-down (:state (keyboard-edge state :a :pressed))
        b-down (:state (keyboard-edge a-down :b :pressed))
        changed (assoc-in b-down [:config :input :trigger-map] {{:source :keyboard :id :a} vibe})
        a-up (keyboard-edge changed :a :released)
        b-up (keyboard-edge (:state a-up) :b :released)]
    (is (= {:event/type :effects/toggle-key :key (tg/fk 2 1) :fx/event false :source-trigger effect}
           (update (dissoc (:dispatch a-up) :source-input) :source-trigger dissoc :at)) "release the effect, not the new role")
    (is (= {:event/type :vibe/release :role :hit :input-time 1400 :source-trigger vibe}
           (dissoc (:dispatch b-up) :source-input)) "release the role even though it is no longer mapped")
    (is (no-trigger-holds? (:state b-up)))
    (is (= :vibe/press (get-in (keyboard-edge (:state b-up) :a :pressed) [:dispatch :event/type]))
        "the next press uses the new binding")))

(deftest keyboard-release-without-activation-test
  (let [key {:source :keyboard :id :a}
        bound {:config {:input {:trigger-map {key {:type :vibe :role :accent}}}}}
        unbound-down (:state (keyboard-edge {} :a :pressed))]
    (doseq [[label state] [["learn captured the press" bound]
                           ["no action matched the press" (merge unbound-down bound)]]]
      (testing label
        (let [release (keyboard-edge state :a :released)]
          (is (false? (bindings/bound? state (input-events/trigger :keyboard :a :released))))
          (is (nil? (:dispatch release)))
          (is (no-trigger-holds? (:state release))))))))

(deftest new-or-open-forgets-previous-shows-keyboard-activations-test
  (let [key {:source :keyboard :id :a}
        show (assoc-in (domains/build-initial-state) [:config :input :trigger-map]
                       {key {:type :trigger-cue :behavior :momentary :target (tg/ck 0 0)}
                        note-key {:type :tap-tempo}})
        midi-held (:state (input show :note-on))
        both-held (:state (keyboard-edge midi-held :a :pressed))
        files (persistent/project-files both-held)]
    (is (= (persistent/project-files show) files) "holds don't change the saved show")
    (doseq [next-show [(persistent/default-show-state both-held)
                       (persistent/apply-loaded-project both-held files "held.zip")]]
      (is (no-trigger-holds? next-show) "every source's holds were dropped")
      (is (nil? (:dispatch (keyboard-edge next-show :a :released))))
      (is (nil? (:dispatch (input next-show :note-off)))))))

(deftest momentary-cue-press-and-release
  (let [state (momentary-state :trigger-cue)
        pressed (input state :note-on)
        press (:dispatch pressed)
        release (:dispatch (input (:state pressed) :note-off))]
    (is (= :grid/activate-key (:event/type press)))
    (is (= :grid/release-key (:event/type release)))
    (is (nil? (:dispatch (input state :note-off))) "a release whose press nobody saw ends nothing")
    (testing "press then release through the routed grid handler starts then stops the cue"
      (let [started (:state (handlers/handle-event (assoc press :state state)))
            stopped (:state (handlers/handle-event (assoc release :state started)))]
        (is (contains? (get-in started [:playback :active-cues]) (tg/ck 0 0)))
        (is (not (contains? (get-in stopped [:playback :active-cues]) (tg/ck 0 0))))))
    (testing "press on an already playing cue keeps it playing (no toggle-off)"
      (let [started (:state (handlers/handle-event (assoc press :state state)))
            again (:state (handlers/handle-event (assoc press :state started)))]
        (is (contains? (get-in again [:playback :active-cues]) (tg/ck 0 0)))))
    (testing "a name and an empty group aren't a cue: a press leaves the selection and playback alone"
      (let [draft (-> state
                      (assoc-in [:config :input :trigger-map note-key :target] (tg/ck 2 1))
                      (tg/set-cues {[2 1] {:name "Draft" :items [{:type :group :items []}]}})
                      (assoc-in [:grid :selected-cell] [0 0]))]
        (is (= :grid/activate-key (get-in (input draft :note-on) [:dispatch :event/type])))
        (is (= (grid-outcome draft) (grid-outcome (routed draft (note :note-on)))))))
    (testing "held twice, emptied, let go twice: a release ends the intent that is there"
      (let [run #(get-in % [:playback :active-cues (tg/ck 0 0) :run])
            two-keys (-> state
                         (tg/assoc-cue-in [0 0] [:trigger-mode] :toggle)
                         (assoc-in [:config :input :trigger-map (assoc note-key :note 61)]
                                   {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary}))
            s1 (routed two-keys (note :note-on))
            s2 (routed s1 (note :note-on 61))
            emptied (:state (handlers/handle-event {:event/type :chain/set-items :domain :cue-chains
                                                    :entity-key (tg/cid 0 0) :items [] :state s2}))
            let-go (routed emptied (note :note-off))
            let-go-again (routed let-go (note :note-off 61))]
        (is (every? uuid? [(run s1) (run s2)]))
        (is (not= (run s1) (run s2)) "a momentary press starts it again, whatever its :toggle says")
        (is (= [{:id 1} {:id 2}] (map #(get-in % [:playback :pulses :cue]) [s1 s2])))
        (is (= {(tg/ck 0 0) {:run (run s2)}} (get-in emptied [:playback :active-cues])) "its items gone, its intent not")
        (is (= {} (get-in let-go [:playback :active-cues])) "the release ends it, though the cell has no cue now")
        (is (= (:playback let-go) (:playback let-go-again)) "the second release does nothing")
        (is (= {:id 2} (get-in let-go-again [:playback :pulses :cue])) "nor does either pulse")
        (testing "cleared first: the release has nothing to end"
          (let [cleared (:state (handlers/handle-event {:event/type :grid/clear-cell :col 0 :row 0 :state s2}))]
            (is (= {} (get-in cleared [:playback :active-cues])))
            (is (= (:playback cleared) (:playback (routed cleared (note :note-off)))))))))))

(deftest momentary-effect-press-and-release
  (let [state (momentary-state :trigger-effect)
        pressed (input state :note-on)
        press (:dispatch pressed)
        release (:dispatch (input (:state pressed) :note-off))]
    (is (= [:effects/toggle-key (tg/fk 0 0) true] [(:event/type press) (:key press) (:fx/event press)]))
    (is (= [:effects/toggle-key (tg/fk 0 0) false] [(:event/type release) (:key release) (:fx/event release)]))))

(deftest non-momentary-release-does-nothing
  (let [state (assoc-in (momentary-state :trigger-cue)
                        [:config :input :trigger-map note-key :behavior] :follow)]
    (is (= :grid/trigger-key (:event/type (:dispatch (input state :note-on)))))
    (is (nil? (:dispatch (input state :note-off)))))
  (testing "a bound MIDI note and OSC button press A as a click on A does, by what A holds when handled"
    (let [A [2 1]
          K (tg/ck 2 1)
          sources {:midi [(midi/midi-msg->event (input-fixtures/note-on 0 60 100))
                          (midi/midi-msg->event (input-fixtures/note-off 0 60))]
                   :osc [(first (osc/osc-msg->events (input-fixtures/osc-msg "/1/push1" (float 1.0)) {}))
                         (first (osc/osc-msg->events (input-fixtures/osc-msg "/1/push1" (float 0.0)) {}))]}
          show (fn [cue]
                 (tg/placed {:config {:cue {:trigger-mode :default}
                                      :input {:trigger-map {note-key {:type :trigger-cue :target K}
                                                            {:source :osc :id "/1/push1"} {:type :trigger-cue :target K}}}}
                             :chains {:cue-chains (cond-> {[0 0] {:items [P]}} cue (assoc A cue))}
                             :grid {:selected-cell [0 0]}
                             :playback {:active-cues {} :active-cell nil :playing? false}
                             :trigger-runtime {}}))]
      (doseq [[what cue plays?] [["a preset" {:items [P]} true]
                                 ["a preset in a disabled group" {:items [{:type :group :enabled? false :items [P]}]} true]
                                 ["a timeline without clips" {:editor-type :timeline :items []} true]
                                 ["a name and an empty group" {:name "Draft" :items [{:type :group :items []}]} false]
                                 ["no cue" nil false]]]
        (testing what
          (let [s0 (show cue)
                clicked (grid-outcome (:state (handlers/handle-event {:event/type :grid/trigger-cell :col 2 :row 1 :state s0})))]
            (is (= (if plays?
                     {:selected A :intents {K (cond-> {:run :run} (:editor-type cue) (assoc :timeline? true :start-beat 0.0))}
                      :active-cell K :playing? true :pulse {:id 1}}
                     (assoc (grid-outcome s0) :selected A))
                   clicked))
            (doseq [[source [on off]] sources]
              (testing (name source)
                (let [pressed (routed s0 on)]
                  (is (= (if cue clicked (grid-outcome s0)) (grid-outcome pressed))
                      "a binding to no cue does nothing")
                  (is (nil? (:dispatch (triggers/handle {:event/type :trigger/input :state pressed
                                                         :input-event off :time 2})))
                      "its release does nothing"))))))))))

(deftest show-targets-play-and-toggle-test
  (let [u #uuid "00000000-0000-0000-0000-0000000000a1"
        k (shows/play-key u)
        bound (fn [action] {:config {:input {:trigger-map {note-key action}}}
                            :chains {:shows {u {:name "One More Time" :editor-type :timeline :items []}}}
                            :playback {:active-cues {}}
                            :trigger-runtime {}})
        dispatched #(some-> % :dispatch (dissoc :source-trigger :source-input))]
    (testing ":toggle-show: a press toggles the show's run, its release does nothing"
      (let [s (bound {:type :toggle-show :target k})
            pressed (input s :note-on)]
        (is (= {:event/type :shows/toggle-run :show-id u} (dispatched pressed)))
        (is (some? (get-in pressed [:dispatch :source-trigger])) "a trigger's: no undo step")
        (is (nil? (dispatched (input (:state pressed) :note-off))))
        (testing "through the routed handlers: starts it from beat 0, then stops it"
          (let [started (routed s (note :note-on))
                stopped (routed (routed started (note :note-off)) (note :note-on))]
            (is (= {:timeline? true :start-beat 0.0} (dissoc (get-in started [:playback :active-cues k]) :run)))
            (is (not (contains? (get-in stopped [:playback :active-cues]) k)))))))
    (testing "a momentary :toggle-show plays while held"
      (let [s (bound {:type :toggle-show :target k :behavior :momentary})
            pressed (input s :note-on)]
        (is (= {:event/type :timeline/play :show-id u :from 0.0} (dispatched pressed)))
        (is (= {:event/type :timeline/stop :show-id u} (dispatched (input (:state pressed) :note-off))))
        (is (nil? (dispatched (input s :note-off))) "a release whose press nobody saw ends nothing")))
    (testing "a :toggle-show at a cell, or no target: nothing"
      (doseq [target [[0 0] nil :x]]
        (is (nil? (dispatched (input (bound {:type :toggle-show :target target}) :note-on))))
        (is (nil? (dispatched (input (bound {:type :toggle-show :target target :behavior :momentary}) :note-on))))))))

(def ^:private pad-key {:source :midi :channel 0 :note 36})

(defn- pad-state [action]
  {:config {:input {:trigger-map {pad-key action}}}
   :trigger-runtime {:held-inputs #{}}})

(defn- pad [state type timestamp]
  (triggers/handle {:event/type :trigger/input
                    :state state
                    :input-event {:type type :source :midi :channel 0 :note 36 :timestamp timestamp}
                    :time 99999}))

(deftest unknown-action-plays-nothing-test
  (testing "a hand-edited binding of a :type the app doesn't know plays nothing, press or release"
    (doseq [action [{:type :no-such-type} {:type :no-such-type :behavior :momentary}]]
      (let [state (pad-state action)
            pressed (pad state :note-on 1000)
            released (pad (:state pressed) :note-off 1090)]
        (is (nil? (:dispatch pressed)) (pr-str action))
        (is (nil? (:dispatch released)) (pr-str action))))))

(deftest capture-binding-captures-test
  (let [state (pad-state {:type :capture})
        pressed (pad state :note-on 1000)
        released (pad (:state pressed) :note-off 1090)]
    (is (= {:event/type :recording/capture :input-time 1000}
           (select-keys (:dispatch pressed) [:event/type :input-time :show-id]))
        "a press captures, timed by the input")
    (is (nil? (:dispatch released)) "its release does nothing")))

(deftest record-binding-toggles-test
  (let [[input] (osc/osc-msg->events {:path "/record" :args [1.0]} osc/default-mappings)
        state {:config {:input {:trigger-map {{:source :osc :id :record} {:type :record}}}}
               :trigger-runtime {:held-inputs #{}}}
        pressed (triggers/handle-input {:state state :input-event input :time 99999})]
    (is (= {:event/type :recording/toggle :input-time (:timestamp input)}
           (select-keys (:dispatch pressed) [:event/type :input-time]))
        "OSC /record, as the library delivers it: Record, timed by the input")
    (is (= {:type :record} (get-in pressed [:dispatch :source-trigger])) "so its own event gets no undo step")
    (is (empty? (get-in pressed [:state :trigger-runtime :held-inputs])) "no held-input bookkeeping")))

(deftest vibe-action-maps-press-and-release-test
  (let [state (pad-state {:type :vibe :role :hit})
        pressed (pad state :note-on 1000)
        press (:dispatch pressed)
        release (:dispatch (pad (:state pressed) :note-off 1090))]
    (is (= {:event/type :vibe/press :role :hit :input-time 1000} (select-keys press [:event/type :role :input-time])))
    (is (= {:event/type :vibe/release :role :hit :input-time 1090} (select-keys release [:event/type :role :input-time]))
        "every role hears its release")
    (is (= {:type :vibe :role :hit} (:source-trigger press)) "so history skips it"))
  (testing "a binding that selects a vibe does so on its press"
    (let [state (pad-state {:type :vibe-select :vibe :vibe-2})
          pressed (pad state :note-on 1000)]
      (is (= {:event/type :vibe/select :vibe :vibe-2 :input-time 1000}
             (select-keys (:dispatch pressed) [:event/type :vibe :input-time])))
      (is (nil? (:dispatch (pad (:state pressed) :note-off 1090)))))))

(defn- bookkeeping
  [state]
  (dissoc (:trigger-runtime state) :activations))

(deftest vibe-action-skips-runtime-bookkeeping-test
  (let [state (pad-state {:type :vibe :role :hit})
        pressed (:state (pad state :note-on 1000))
        released (:state (pad pressed :note-off 1090))]
    (is (= (bookkeeping state) (bookkeeping pressed)) "no held input, tap or active trigger")
    (is (= {pad-key {:type :vibe :role :hit}} (get-in pressed [:trigger-runtime :activations]))
        "only what the key holds, for its release")
    (is (= (bookkeeping state) (bookkeeping released)))
    (is (empty? (get-in released [:trigger-runtime :activations]))))
  (testing "other bindings keep it"
    (is (= #{pad-key} (get-in (pad (pad-state {:type :tap-tempo}) :note-on 1000) [:state :trigger-runtime :held-inputs])))))

(deftest vibe-action-carries-the-input-timestamp-test
  (state/init-state! (-> (vibe-starter/state)
                         (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
                         (assoc-in [:config :input :trigger-map pad-key] {:type :vibe :role :hit})))
  (let [input (fn [type timestamp]
                (events/event-handler {:event/type :trigger/input
                                       :input-event {:type type :source :midi :channel 0 :note 36 :timestamp timestamp}
                                       :time timestamp})
                (state/get-raw-state))
        pressed (input :note-on 1000)
        cell (get-in pressed [:vibe-runtime :voices :hit :cell])]
    (is (= 1000 (get-in pressed [:vibe-runtime :held :hit :at]))
        "the pipeline's :time is when the event was handled; the press is timed by the input")
    (is (nil? (get-in (input :note-off 1400) [:playback :active-cues cell]))
        "held 400 ms by the input's clock (a few by the handler's): a hold, so it is cut")))

(deftest tap-tempo-binding-taps-at-the-input-time-test
  (let [state (pad-state {:type :tap-tempo})
        tap (:dispatch (pad state :note-on 1000))]
    (is (= {:event/type :timing/tap-tempo :input-time 1000} (select-keys tap [:event/type :input-time]))
        "handled at 99999: a bound key taps at its input's time, as HIT does")
    (is (nil? (:dispatch (pad (:state (pad state :note-on 1000)) :note-off 1090))) "its release taps nothing")
    (is (not (contains? (:trigger-runtime (:state (pad state :note-on 1000))) :tap-history))
        "the trigger runtime keeps no taps of its own")))

(deftest zone-step-action-steps-test
  (let [state (pad-state {:type :zone-step})
        press (pad state :note-on 1000)]
    (is (= {:event/type :zone-step/press :src :input :input-time 1000}
           (select-keys (:dispatch press) [:event/type :src :input-time]))
        "the Zone step key steps the cues that step on it")
    (is (nil? (:dispatch (pad (:state press) :note-off 1090))))
    (is (= (bookkeeping state) (bookkeeping (:state press))))))

(def ^:private a1 {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
(def ^:private b1 {:type :trigger-cue :target (tg/ck 1 0) :behavior :momentary})
(def ^:private note-60 {:source :midi :channel 0 :note 60})
(def ^:private push {:source :osc :id "/1/push1"})

(defn- world
  [bindings]
  (let [fx-cell (fn [effect-id] {:items [{:type :effect :effect-id effect-id :id (random-uuid) :enabled? true}]})]
    (-> (vibe-starter/state)
        (assoc-in [:config :vibes :settings :hit-taps-tempo?] false)
        (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 3 0)])
        (tg/with-fx [1 3] (fx-cell :scale))
        (tg/with-fx [2 3] (fx-cell :rotation))
        (assoc-in [:config :input :trigger-map] bindings))))

(defn- played
  [state & events]
  (state/init-state! state)
  (with-redefs [devices/submit! (constantly true)]
    (run! events/event-handler events))
  (state/get-raw-state))

(defn- key-event
  [input-event]
  {:event/type :trigger/input :input-event input-event :time (:timestamp input-event)})

(defn- midi-note
  [n velocity]
  (key-event (midi/midi-msg->event (input-fixtures/note-on 0 n velocity))))

(defn- osc-button
  [address v]
  (key-event (first (osc/osc-msg->events (input-fixtures/osc-msg address (float v)) {}))))

(defn- pad-button
  [button down?]
  (key-event (first (gamepad/diff-controller-states {0 {:buttons {button (not down?)} :axes {}}}
                                                    {0 {:buttons {button down?} :axes {}}}))))

(defn- keyboard [id edge] (key-event (input-events/trigger :keyboard id edge)))

(defn- playing [s cell] (get-in s [:playback :active-cues (tg/k cell)]))
(defn- effect-on? [s cell] (true? (:active? (tg/fx-at s cell))))
(defn- held-role [s role] (get-in s [:vibe-runtime :held role :src]))
(defn- activations [s] (update-vals (get-in s [:trigger-runtime :activations]) #(dissoc % :at :run)))
(defn- expiry [s k] {:event/type :trigger/expire :key k :at (get-in s [:trigger-runtime :activations k :at])})

(deftest midi-release-after-its-binding-is-cleared-ends-what-it-played-test
  (let [pressed (played (world {note-60 a1}) (midi-note 60 100))
        cleared (played pressed {:event/type :input/remove-trigger :trigger-key note-60})
        released (played cleared (midi-note 60 0))]
    (is (some? (playing pressed [0 0])))
    (is (= {note-60 a1} (activations pressed)) "the press keeps what it played, by the key")
    (is (empty? (get-in cleared [:config :input :trigger-map])))
    (is (some? (playing cleared [0 0])) "held still")
    (is (nil? (playing released [0 0])) "the note-off (a note-on at velocity 0) lets go of A1, though the note is bound to nothing now")
    (is (empty? (activations released)))))

(deftest midi-release-after-rebinding-ends-the-original-not-the-new-binding-test
  (let [s0 (played (world {note-60 a1}) {:event/type :grid/activate-key :key (tg/ck 1 0)})
        b1-run (playing s0 [1 0])
        pressed (played s0 (midi-note 60 100))
        released (played (assoc-in pressed [:config :input :trigger-map note-60] b1) (midi-note 60 0))]
    (is (some? b1-run) "B1 plays, from a click")
    (is (some? (playing pressed [0 0])))
    (is (nil? (playing released [0 0])) "A1, which the press played, lets go")
    (is (= b1-run (playing released [1 0])) "B1, the note's binding now, plays on")
    (testing "the next press plays the new binding"
      (let [again (played released (midi-note 60 100))]
        (is (not= b1-run (playing again [1 0])) "B1 started again")
        (is (= {note-60 b1} (activations again)))))))

(deftest osc-release-after-rebinding-ends-the-original-test
  (let [fx-b4 {:type :trigger-effect :target (tg/fk 1 3) :behavior :momentary}
        fx-c4 {:type :trigger-effect :target (tg/fk 2 3) :behavior :momentary}
        s0 (played (world {push fx-b4}) {:event/type :effects/toggle-cell :col 2 :row 3})
        pressed (played s0 (osc-button "/1/push1" 1.0))
        released (played (assoc-in pressed [:config :input :trigger-map push] fx-c4) (osc-button "/1/push1" 0.0))]
    (is (effect-on? s0 [2 3]) "C4 on, from a click")
    (is (effect-on? pressed [1 3]))
    (is (not (effect-on? released [1 3])) "B4, which the press switched on, goes off")
    (is (effect-on? released [2 3]) "C4, the button's binding now, stays on")
    (testing "cleared instead: B4 goes off all the same"
      (let [cleared (played pressed {:event/type :input/remove-trigger :trigger-key push})]
        (is (not (effect-on? (played cleared (osc-button "/1/push1" 0.0)) [1 3])))))))

(deftest gamepad-release-after-rebinding-ends-the-original-role-test
  (let [button {:source :gamepad :id [0 :a]}
        pressed (played (world {button {:type :vibe :role :hit}}) (pad-button :a true))
        rebound (assoc-in pressed [:config :input :trigger-map button] {:type :vibe :role :accent})
        released (played rebound (pad-button :a false))]
    (is (= :input (held-role pressed :hit)))
    (is (nil? (held-role released :hit)) "HIT, which the press held, lets go")
    (is (nil? (held-role released :accent)) "ACCENT, the button's binding now, was never pressed")
    (testing "the gamepad switched off, or its controller gone: the poll thread sends the held button's release (input/gamepad.clj), which ends HIT too"
      (let [[release] (gamepad/diff-controller-states {0 {:buttons {:a true} :axes {}}} {})
            off (played rebound {:event/type :input/gamepad-disable} (key-event release))]
        (is (= {:type :trigger-release :source :gamepad :id [0 :a]} (select-keys release [:type :source :id])))
        (is (nil? (held-role off :hit)))
        (is (nil? (held-role off :accent)))
        (is (empty? (activations off)))))))

(deftest a-repeated-press-while-held-keeps-the-first-activation-test
  (let [pressed (played (world {note-60 a1}) (midi-note 60 100))
        a1-run (playing pressed [0 0])
        again (played (assoc-in pressed [:config :input :trigger-map note-60] b1) (midi-note 60 100))
        released (played again (midi-note 60 0))]
    (is (= a1-run (playing again [0 0])) "a second note-on, no note-off between, starts A1 again no more")
    (is (nil? (playing again [1 0])) "nor plays the new binding")
    (is (= {note-60 a1} (activations again)) "one activation, the first press's")
    (is (nil? (playing released [0 0])) "the release lets go of A1")
    (is (nil? (playing released [1 0])))
    (is (empty? (activations released))))
  (testing "a press that holds nothing (a toggled cue) plays each time, a bang's too"
    (let [bang (map key-event (osc/osc-msg->events (input-fixtures/osc-msg "/go") {}))
          on (apply played (world {{:source :osc :id "/go"} {:type :trigger-cue :target (tg/ck 2 0)}}) bang)
          off (apply played on bang)]
      (is (some? (playing on [2 0])))
      (is (nil? (playing off [2 0])) "the second bang toggles C1 off"))))

(deftest a-press-after-the-watchdog-let-go-plays-test
  (let [k {:source :midi :channel 0 :note 36}
        t0 1000000
        note-on #(key-event (assoc (midi/midi-msg->event (input-fixtures/note-on 0 36 100)) :timestamp %))
        pulse #(get-in % [:playback :pulses :hit :id])
        pressed (played (world {k {:type :vibe :role :hit}}) (note-on t0))
        again (played pressed (note-on (+ t0 1000)))
        reports (watchdog/due pressed (+ t0 61000) {:hit {:held? true :ms 61000.0}})
        let-go (apply played pressed (map #(assoc % :input-time (+ t0 61000)) reports))
        after (played let-go (note-on (+ t0 62000)))]
    (is (= :input (held-role pressed :hit)))
    (testing "a press again, no release since: ignored"
      (is (= (pulse pressed) (pulse again)))
      (is (= (activations pressed) (activations again))))
    (testing "the watchdog lets go of HIT, and the key's activation stays"
      (is (= [:hit] (mapv :role reports)))
      (is (nil? (held-role let-go :hit)))
      (is (= {:role :hit :why :stuck-key} (get-in let-go [:vibe-runtime :problem])))
      (is (= {k {:type :vibe :role :hit}} (activations let-go))))
    (testing "the next press plays: a new press, and HIT is held again"
      (is (= (inc (pulse let-go)) (pulse after)))
      (is (= :input (held-role after :hit)))
      (is (= {k {:type :vibe :role :hit}} (activations after))))))

(deftest a-press-after-a-click-stopped-the-cell-plays-test
  (testing "a While-held cue: a click stops A1, the note-off is lost, the next note-on starts A1 again"
    (let [pressed (played (world {note-60 a1}) (midi-note 60 100))
          clicked (played pressed {:event/type :grid/trigger-cell :col 0 :row 0})
          again (played clicked (midi-note 60 100))
          released (played again (midi-note 60 0))]
      (is (some? (playing pressed [0 0])))
      (is (nil? (playing clicked [0 0])) "the click stopped A1")
      (is (= {note-60 a1} (activations clicked)) "the key's activation stays: no note-off came")
      (is (some? (playing again [0 0])) "the press plays A1 again")
      (is (not= (playing pressed [0 0]) (playing again [0 0])) "as a new run")
      (is (= {note-60 a1} (activations again)))
      (is (nil? (playing released [0 0])) "and its note-off lets go of it")
      (is (empty? (activations released)))))
  (testing "a While-held effect cell: a click switches B4 off, the 0.0 is lost, the next 1.0 switches B4 on"
    (let [b4 {:type :trigger-effect :target (tg/fk 1 3) :behavior :momentary}
          pressed (played (world {push b4}) (osc-button "/1/push1" 1.0))
          clicked (played pressed {:event/type :effects/toggle-cell :col 1 :row 3})
          again (played clicked (osc-button "/1/push1" 1.0))]
      (is (effect-on? pressed [1 3]))
      (is (not (effect-on? clicked [1 3])))
      (is (effect-on? again [1 3]))
      (is (not (effect-on? (played again (osc-button "/1/push1" 0.0)) [1 3]))))))

(deftest a-press-that-played-nothing-holds-its-pulse-test
  (let [k {:source :midi :channel 0 :note 36}
        note-on #(key-event (assoc (midi/midi-msg->event (input-fixtures/note-on 0 36 100)) :timestamp %))
        pulse #(select-keys (get-in % [:playback :pulses :hit]) [:id :held? :src])
        empty-pool #(assoc-in % [:config :vibes :library :vibe-1 :hit :cells] [])
        s0 (world {k {:type :vibe :role :hit}})]
    (testing "HIT's pool empty: the key's press plays nothing but pulses, and a press again after its lost note-off is a repeat"
      (let [pressed (played (empty-pool s0) (note-on 1000))
            again (played pressed (note-on 2000))]
        (is (nil? (held-role pressed :hit)))
        (is (= {:id 1 :held? true :src :input} (pulse pressed)))
        (is (= (pulse pressed) (pulse again)) "it neither plays nor pulses")
        (is (= (activations pressed) (activations again)))))
    (testing "a Perform pad holds HIT, then the key's press plays nothing: the key's own pulse makes its next press a repeat"
      (let [pad (played s0 {:event/type :vibe/press :role :hit :src :pad :input-time 500})
            pressed (played (empty-pool pad) (note-on 1000))
            again (played pressed (note-on 2000))
            refilled (played (assoc-in again [:config :vibes :library :vibe-1 :hit :cells] [(tg/ck 3 0)]) (note-on 3000))]
        (is (= :pad (held-role pressed :hit)) "the pad's hold stays")
        (is (= {:id 2 :held? true :src :input} (pulse pressed)) "the pulse is the key's")
        (is (= (pulse pressed) (pulse again)) "the repeat neither plays nor pulses")
        (is (= (pulse pressed) (pulse refilled)) "nor once the pool has a cue again")
        (is (= :pad (held-role refilled :hit)) "so the pad's hold stays the pad's, for its release")
        (is (= {k {:type :vibe :role :hit}} (activations refilled)))))))

(deftest a-bang-bound-to-a-while-held-cue-leaves-it-off-test
  (let [bang #(map key-event (osc/osc-msg->events (input-fixtures/osc-msg "/go") {}))
        s0 (world {{:source :osc :id "/go"} a1})
        once (apply played s0 (bang))
        later (apply played once (bang))
        cue-pulse #(get-in % [:playback :pulses :cue :id] 0)]
    (doseq [[what before s] [["a bang (no arguments)" s0 once] ["another, later" once later]]]
      (testing what
        (is (= (inc (cue-pulse before)) (cue-pulse s)) "A1 started")
        (is (nil? (playing s [0 0])) "and let go of at once: a bang is a tap")
        (is (empty? (activations s)))))))

(defn- disconnected
  [state stale?]
  (let [latest (random-uuid)]
    (played (assoc-in state [:backend :input :midi :requests :connections] latest)
            {:event/type :input/midi-disconnected :request-id (if stale? (random-uuid) latest) :connected-devices #{}})))

(deftest a-source-that-cannot-send-its-releases-retires-its-holds-test
  (let [hit-key {:source :midi :channel 0 :note 36}
        toggle-key {:source :midi :channel 0 :note 62}
        h {:source :keyboard :id :h}
        j {:source :keyboard :id :j}
        held (played (world {note-60 a1
                             hit-key {:type :vibe :role :hit}
                             toggle-key {:type :trigger-cue :target (tg/ck 2 0)}
                             push {:type :trigger-effect :target (tg/fk 1 3) :behavior :momentary}
                             h b1
                             j {:type :vibe :role :accent}})
                     (midi-note 60 100) (midi-note 36 100) (midi-note 62 100) (osc-button "/1/push1" 1.0)
                     (keyboard :h :pressed) (keyboard :j :pressed))
        midi-gone? (fn [s]
                     (is (nil? (playing s [0 0])) "A1 lets go, as its note-off would have")
                     (is (nil? (held-role s :hit)) "so does HIT")
                     (is (some? (playing s [2 0])) "C1, toggled on, isn't toggled off: nothing is played")
                     (is (some? (playing s [1 0])) "the keyboard's B1 holds on: its release still comes")
                     (is (= :input (held-role s :accent)) "and its ACCENT")
                     (is (effect-on? s [1 3]) "OSC's B4 too")
                     (is (= #{push h j} (set (keys (activations s)))) "MIDI's activations are gone"))]
    (is (every? #(some? (playing held %)) [[0 0] [1 0] [2 0]]))
    (is (= [:input :input] [(held-role held :hit) (held-role held :accent)]))
    (is (effect-on? held [1 3]))
    (is (= 6 (count (activations held))))
    (testing "the MIDI inputs disconnected (the device worker's answer to the latest request)"
      (let [s (disconnected held false)]
        (midi-gone? s)
        (testing "and a note-off that comes later ends nothing, whatever the note is bound to now"
          (let [later (played (assoc-in s [:config :input :trigger-map note-60] {:type :trigger-cue :target (tg/ck 5 0) :behavior :momentary})
                              {:event/type :grid/activate-key :key (tg/ck 5 0)}
                              (midi-note 60 0) (midi-note 36 0))]
            (is (some? (playing later [5 0])))
            (is (= :input (held-role later :accent)))))))
    (testing "an earlier disconnect's answer, superseded: nothing lets go"
      (let [s (disconnected held true)]
        (is (some? (playing s [0 0])))
        (is (= :input (held-role s :hit)))
        (is (= 6 (count (activations s))))))
    (testing "MIDI switched off: its note-offs can't come in"
      (midi-gone? (played held {:event/type :input/midi-disable})))
    (let [event {:event/type :input/osc-stop-server}]
      (testing (str (:event/type event) ": OSC's holds only")
        (let [s (played held event)]
          (is (not (effect-on? s [1 3])) "B4 goes off")
          (is (some? (playing s [0 0])) "MIDI's A1 holds on")
          (is (= [:input :input] [(held-role s :hit) (held-role s :accent)]))
          (is (= #{note-60 hit-key toggle-key h j} (set (keys (activations s))))))))
    (testing "nothing of the source held: no commit"
      (let [none (played (world {}) (midi-note 60 100))]
        (is (= {} (events/handle-event-pipeline {:event/type :trigger/retire :source :osc :state none :time 0})))))))

(defn- osc-start
  [state port]
  (let [asked (played state {:event/type :input/osc-set-port :port port} {:event/type :input/osc-start-server})]
    [asked (get-in asked [:backend :input :osc :requests :server])]))

(defn- osc-started
  [state id port]
  (played state {:event/type :input/osc-started :request-id id :server-running? true :port port}))

(defn- osc-listening
  [state port]
  (let [[asked id] (osc-start state port)]
    (osc-started asked id port)))

(deftest an-osc-server-moved-to-another-port-retires-its-holds-test
  (let [b4 {:type :trigger-effect :target (tg/fk 1 3) :behavior :momentary}
        listening (osc-listening (world {push b4 note-60 a1}) 9000)
        held (played listening (osc-button "/1/push1" 1.0) (midi-note 60 100))
        osc-port #(get-in % [:backend :input :osc :listening-port])]
    (is (= 9000 (osc-port listening)))
    (is (effect-on? held [1 3]))
    (is (= #{push note-60} (set (keys (activations held)))))
    (testing "Start again on the port it listens on: the button's release still comes there"
      (let [s (osc-listening held 9000)]
        (is (effect-on? s [1 3]))
        (is (= #{push note-60} (set (keys (activations s)))))))
    (testing "moved to another port: OSC's holds let go, as their releases can't come in"
      (let [s (osc-listening held 9100)]
        (is (= 9100 (osc-port s)))
        (is (not (effect-on? s [1 3])) "B4 goes off")
        (is (some? (playing s [0 0])) "MIDI's A1 holds on")
        (is (= #{note-60} (set (keys (activations s)))))
        (testing "and the button's release, if it still comes, ends nothing"
          (let [s (played s {:event/type :effects/toggle-cell :col 1 :row 3} (osc-button "/1/push1" 0.0))]
            (is (effect-on? s [1 3]) "B4, on again from a click, stays on")))))
    (testing "an earlier Start's answer, superseded, retires nothing; the latest one, on the new port, does"
      (let [[asked first-id] (osc-start held 9100)
            [asked latest-id] (osc-start asked 9100)
            s (osc-started asked first-id 9100)]
        (is (effect-on? s [1 3]))
        (is (= 9000 (osc-port s)) "still the port of the last answer it took")
        (let [s (osc-started s latest-id 9100)]
          (is (= 9100 (osc-port s)))
          (is (not (effect-on? s [1 3]))))))))

(deftest new-or-open-retires-every-hold-test
  (let [bindings {note-60 a1
                  push {:type :trigger-effect :target (tg/fk 1 3) :behavior :momentary}
                  {:source :gamepad :id [0 :a]} {:type :vibe :role :hit}
                  {:source :keyboard :id :h} b1}
        held (played (world bindings) (midi-note 60 100) (osc-button "/1/push1" 1.0) (pad-button :a true) (keyboard :h :pressed))
        files (persistent/project-files held)]
    (is (= 4 (count (activations held))))
    (doseq [[label next-show] [["New" (persistent/default-show-state held)]
                               ["Open" (persistent/apply-loaded-project held files "held.zip")]]]
      (testing label
        (is (every? empty? ((juxt :activations :held-inputs) (:trigger-runtime next-show)))
            "no key holds anything in the new show")
        (testing "and the old show's keys' releases play nothing in it"
          (let [s (played (world {note-60 b1
                                  push {:type :trigger-effect :target (tg/fk 2 3) :behavior :momentary}
                                  {:source :keyboard :id :h} b1})
                          {:event/type :grid/activate-key :key (tg/ck 1 0)}
                          {:event/type :effects/toggle-cell :col 2 :row 3})
                s (played (merge s (select-keys next-show [:trigger-runtime]))
                          (midi-note 60 0) (osc-button "/1/push1" 0.0) (pad-button :a false) (keyboard :h :released))]
            (is (some? (playing s [1 0])) "B1 plays on")
            (is (effect-on? s [2 3]) "C4 stays on")))))))

(def ^:private c-performer-events
  #{:grid/trigger-key :grid/activate-key :grid/release-key :effects/toggle-key
    :timeline/play :timeline/stop :shows/toggle-run
    :vibe/press :vibe/release :vibe/select :vibe/release-all
    :zone-step/press
    :timing/tap-tempo
    :recording/toggle :recording/capture})

(defn- c-forbidden?
  [type]
  (or (contains? #{"ui" "file" "dev" "history" "projectors" "zone-groups" "rig"} (namespace type))
      (contains? show-lock/safety-edits type)
      (= :vibe/set-show-lock type)))

(defn- c-source-event-types
  []
  (let [forms (with-open [r (java.io.PushbackReader. (io/reader (io/resource "laser_show/events/handlers/triggers.clj")))]
                (binding [*read-eval* false]
                  (doall (take-while #(not= ::eof %) (repeatedly #(read {:eof ::eof} r))))))]
    (for [m (tree-seq coll? seq forms)
          :when (and (map? m) (contains? m :event/type))
          :let [v (:event/type m)]
          t (if (and (seq? v) (= 'if (first v)) (= 4 (count v))) (drop 2 v) [v])]
      t)))

(defn- c-actions
  []
  (let [targets [nil [2 1] (tg/ck 2 1) (tg/fk 2 1) [:show #uuid "00000000-0000-0000-0000-0000000000a2"] :chase :x]]
    (concat
     (for [type [:trigger-cue :trigger-effect :toggle-show :zone-step
                 :tap-tempo :record :capture :no-such-type]
           target targets
           behavior [nil :momentary :follow]]
       (cond-> {:type type :target target} behavior (assoc :behavior behavior)))
     (for [role [:hit :accent :flash :vibe :blackout nil]
           behavior [nil :momentary]]
       (cond-> {:type :vibe :role role} behavior (assoc :behavior behavior)))
     [{:type :vibe-select :vibe :vibe-2} {:type :vibe-select} {}])))

(deftest trigger-actions-send-only-performer-events-test
  (is (not-any? c-forbidden? c-performer-events) "the list itself holds no dialog, file, dev, history or safety event")
  (let [keys+edges [[{:source :midi :channel 0 :note 60}
                     (assoc (input-events/note-on :midi 0 60 0.8) :timestamp 1)
                     (assoc (input-events/note-off :midi 0 60) :timestamp 2)]
                    [{:source :keyboard :id :k}
                     (assoc (input-events/trigger :keyboard :k :pressed) :timestamp 1)
                     (assoc (input-events/trigger :keyboard :k :released) :timestamp 2)]]
        sent (for [action (c-actions)
                   [k press release] keys+edges
                   :let [pressed (triggers/handle-input {:state {:config {:input {:trigger-map {k action}}}}
                                                         :input-event press :time 1})
                         released (triggers/handle-input {:state (:state pressed) :input-event release :time 2})
                         retired (triggers/handle {:event/type :trigger/retire :source (:source k)
                                                   :state (:state pressed) :time 3})]
                   event (concat (keep :dispatch [pressed released]) (:dispatch-n retired))]
               [(:event/type event) action])
        by-type (group-by first sent)]
    (doseq [[type [[_ action]]] by-type]
      (is (contains? c-performer-events type)
          (str (pr-str action) " sends " type ": put it in the list only if a performer may play it")))
    (is (= c-performer-events (set (keys by-type))) "every event in the list is one some action sends")
    (testing "the handler's source names only those: every :event/type a keyword of the list"
      (let [in-source (c-source-event-types)]
        (is (every? keyword? in-source) (str "a type the table works out: " (pr-str (remove keyword? in-source))))
        (is (= c-performer-events (set (filter keyword? in-source))))))))

(defn- held-world
  [bindings]
  (tg/assoc-cue-in (world bindings) [0 0] [:trigger-mode] :held))

(def ^:private a1-follow {:type :trigger-cue :target (tg/ck 0 0)})

(deftest a-follow-binding-on-a-held-cue-plays-while-held-test
  (let [pad-key {:source :gamepad :id [0 :a]}
        h {:source :keyboard :id :h}
        sources [["a key" h (keyboard :h :pressed) (keyboard :h :released)]
                 ["a MIDI note" note-60 (midi-note 60 100) (midi-note 60 0)]
                 ["an OSC button" push (osc-button "/1/push1" 1.0) (osc-button "/1/push1" 0.0)]
                 ["a gamepad button" pad-key (pad-button :a true) (pad-button :a false)]]]
    (doseq [[what k press release] sources]
      (testing what
        (let [s0 (held-world {k a1-follow})
              pressed (played s0 press)
              again (played pressed press)
              released (played again release)]
          (is (some? (playing pressed [0 0])) "the press plays A1")
          (is (= {k (assoc a1-follow :behavior :momentary)} (activations pressed))
              "and holds it as a momentary key's")
          (is (= (playing pressed [0 0]) (playing again [0 0])) "a repeat, no release between, plays nothing")
          (is (nil? (playing released [0 0])) "the release stops A1")
          (is (empty? (activations released))))))
    (testing "the cue set back to Toggle mid-press: the press's release still stops it"
      (let [pressed (played (held-world {note-60 a1-follow}) (midi-note 60 100))
            released (played (tg/assoc-cue-in pressed [0 0] [:trigger-mode] :toggle) (midi-note 60 0))]
        (is (nil? (playing released [0 0])))))
    (testing "a bang (OSC with no argument) is a tap: A1 starts and stops"
      (let [s0 (held-world {{:source :osc :id "/go"} a1-follow})
            s (apply played s0 (map key-event (osc/osc-msg->events (input-fixtures/osc-msg "/go") {})))]
        (is (= (inc (get-in s0 [:playback :pulses :cue :id] 0)) (get-in s [:playback :pulses :cue :id])))
        (is (nil? (playing s [0 0])))
        (is (empty? (activations s)))))
    (testing "MIDI disconnected mid-press: A1 stops, as its note-off would have"
      (let [pressed (played (held-world {note-60 a1-follow}) (midi-note 60 100))
            latest (random-uuid)
            gone (played (assoc-in pressed [:backend :input :midi :requests :connections] latest)
                         {:event/type :input/midi-disconnected :request-id latest :connected-devices #{}})]
        (is (nil? (playing gone [0 0])))))
    (testing "the show's Toggle over a :held cue: a press toggles, its release does nothing"
      (let [s0 (assoc-in (held-world {note-60 a1-follow}) [:config :cue :trigger-mode] :toggle)
            released (played s0 (midi-note 60 100) (midi-note 60 0))]
        (is (some? (playing released [0 0])))))))

(deftest a-while-held-cell-held-too-long-switches-off-test
  (let [pad-key {:source :gamepad :id [0 :a]}
        h {:source :keyboard :id :h}]
    (doseq [[what k press release] [["a key" h (keyboard :h :pressed) (keyboard :h :released)]
                                    ["a MIDI note" note-60 (midi-note 60 100) (midi-note 60 0)]
                                    ["an OSC button" push (osc-button "/1/push1" 1.0) (osc-button "/1/push1" 0.0)]
                                    ["a gamepad button" pad-key (pad-button :a true) (pad-button :a false)]]]
      (testing what
        (let [pressed (played (world {k a1}) press)
              ended (played pressed (expiry pressed k))
              clicked (played ended {:event/type :grid/activate-key :key (tg/ck 0 0)})]
          (is (some? (playing pressed [0 0])))
          (is (nil? (playing ended [0 0])) "the limit switches A1 off")
          (is (empty? (activations ended)))
          (is (= (playing clicked [0 0]) (playing (played clicked release) [0 0])) "the later release does nothing")
          (is (some? (playing (played ended press) [0 0])) "the next press plays")
          (is (= ended (played ended (expiry pressed k))) "a second report of the same hold changes nothing"))))
    (testing "a report of an earlier press leaves the new one"
      (let [pressed (played (world {h a1}) (keyboard :h :pressed))]
        (is (some? (playing (played pressed (update (expiry pressed h) :at dec)) [0 0])))))
    (testing "a held show"
      (let [id #uuid "00000000-0000-0000-0000-0000000000a5"
            k (shows/play-key id)
            pressed (played (assoc-in (world {push {:type :toggle-show :target k :behavior :momentary}})
                                      [:chains :shows id] {:name "Encore" :editor-type :timeline :tracks [] :items []})
                            (osc-button "/1/push1" 1.0))
            ended (played pressed (expiry pressed push))]
        (is (contains? (get-in pressed [:playback :active-cues]) k))
        (is (not (contains? (get-in ended [:playback :active-cues]) k)))
        (is (= "Encore was held for 60 s: switched off" (get-in ended [:ui :notice :text])))))
    (testing "the release was lost, and a click stopped A1 and started it again: that run plays on"
      (let [pressed (played (world {h a1}) (keyboard :h :pressed))
            again (played pressed {:event/type :grid/trigger-cell :col 0 :row 0} {:event/type :grid/trigger-cell :col 0 :row 0})
            ended (played again (expiry pressed h))]
        (is (some? (playing again [0 0])))
        (is (= (playing again [0 0]) (playing ended [0 0])))
        (is (nil? (get-in ended [:ui :notice])) "nothing went off, so nothing is said")
        (is (empty? (activations ended)) "the old hold is over")))))

(deftest a-pulled-midi-input-lets-go-of-its-own-holds-test
  (let [pad {:source :midi :device "Pad" :channel 0 :note 60}
        apc {:source :midi :device "APC40" :channel 0 :note 61}
        note (fn [{:keys [device note]} velocity] (assoc-in (midi-note note velocity) [:input-event :device] device))
        held (played (assoc-in (world {pad a1 apc b1}) [:backend :input :midi :connected-devices] #{"Pad" "APC40"})
                     (note pad 100) (note apc 100))
        gone (played (assoc-in held [:config :midi :devices] #{"Pad" "APC40"})
                     {:event/type :input/midi-plugged :gone ["Pad"] :connected-devices #{"APC40"} :pulled-devices #{"Pad"}
                      :available-devices ["APC40"]})]
    (is (every? #(some? (playing held %)) [[0 0] [1 0]]))
    (is (nil? (playing gone [0 0])) "Pad's A1 stops")
    (is (some? (playing gone [1 0])) "APC40's B1 is still held")
    (is (= #{apc} (set (keys (activations gone)))))
    (is (= {:connected-devices #{"APC40"} :pulled-devices #{"Pad"} :available-devices ["APC40"]}
           (select-keys (get-in gone [:backend :input :midi]) [:connected-devices :pulled-devices :available-devices])))
    (is (= #{"Pad" "APC40"} (get-in gone [:config :midi :devices])) "still saved, for the next start")
    (is (= {:text "MIDI input Pad is gone: what it held was let go of" :level :warning}
           (dissoc (get-in gone [:ui :notice]) :id)))
    (testing "back again: connected, and nothing let go of"
      (let [back (played gone {:event/type :input/midi-plugged :gone [] :connected-devices #{"Pad" "APC40"}
                               :available-devices ["APC40" "Pad"]})]
        (is (= #{"Pad" "APC40"} (get-in back [:backend :input :midi :connected-devices])))
        (is (some? (playing back [1 0])))))))

(defn- pad-event
  [type]
  {:event/type :grid/pointer :col 0 :row 0
   :fx/event (MouseEvent. type 10.0 10.0 10.0 10.0 MouseButton/PRIMARY 1 false false false false
                          true false false false false true nil)})

(deftest a-blurred-window-lets-go-of-a-held-pad-test
  (let [pressed (played (held-world {{:source :keyboard :id :h} b1})
                        (pad-event MouseEvent/MOUSE_PRESSED) (keyboard :h :pressed))
        blurred (played pressed {:event/type :trigger/window-focus :fx/event false})
        later (played blurred {:event/type :grid/activate-key :key (tg/ck 0 0)} (pad-event MouseEvent/MOUSE_RELEASED))]
    (is (some? (playing pressed [0 0])))
    (is (= #{{:source :pad :id [0 0]} {:source :keyboard :id :h}} (set (keys (activations pressed)))))
    (is (nil? (playing blurred [0 0])) "the window lost the focus: A1 stops, as the release would have")
    (is (some? (playing blurred [1 0])) "the key's hold isn't the pad's: the keyboard lets go of its own")
    (is (= #{{:source :keyboard :id :h}} (set (keys (activations blurred)))))
    (is (some? (playing later [0 0])) "the release, if it still comes, ends nothing")
    (testing "held too long: A1 stops, and the release then ends nothing"
      (let [ended (played pressed (expiry pressed {:source :pad :id [0 0]}))]
        (is (nil? (playing ended [0 0])))
        (is (some? (playing ended [1 0])))
        (is (= ended (played ended (pad-event MouseEvent/MOUSE_RELEASED))))))
    (testing "MIDI gone: the pad still holds"
      (let [latest (random-uuid)
            gone (played (assoc-in pressed [:backend :input :midi :requests :connections] latest)
                         {:event/type :input/midi-disconnected :request-id latest :connected-devices #{}})]
        (is (some? (playing gone [0 0])))))))
