(ns laser-show.events.history-handlers-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.starter :as starter]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.core :as events]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.test-support.pipeline :as pipeline]))

(def item-id #uuid "11111111-1111-1111-1111-111111111111")

(defn test-state []
  (-> (domains/build-initial-state)
      (assoc-in [:timing :bpm] 120.0)
      (tg/assoc-cue-in [0 0] [:items] [{:id item-id
                  :type :preset
                  :preset-id :test-preset
                  :enabled? true
                  :params {:size 1.0}}])
      (tg/with-fx [1 0] {:active? false :items []})
      (assoc :history {:undo-stack []
                       :redo-stack []
                       :transaction nil})))

(defn clean-state [] (history/mark-clean (test-state)))

(def pipeline events/handle-event-pipeline)

(def edit-size {:event/type :chain/update-param
                :domain :cue-chains :entity-key (tg/cid 0 0) :effect-path [0]
                :param-key :size :value 2.0})

(defn- size-of [s] (get-in s (tg/cue-path s [0 0] :items 0 :params :size)))

(def ^:private press-g #uuid "00000000-0000-0000-0000-0000000016c1")
(def ^:private press-h #uuid "00000000-0000-0000-0000-0000000016c2")

(defn- begin
  ([id] (begin id nil))
  ([id t] (cond-> {:event/type :history/begin-transaction :label "Adjust Size" :source-id [:slider :size]
                   :history/gesture-id id}
            t (assoc :time t))))

(defn- member
  ([id value] (member id value nil))
  ([id value t] (cond-> (assoc edit-size :value value :history/gesture-id id) t (assoc :time t))))

(defn- commit
  ([id] (commit id nil))
  ([id t] (cond-> {:event/type :history/commit-transaction :source-id [:slider :size] :history/gesture-id id}
            t (assoc :time t))))

(deftest discrete-event-automatic-history-test
  (testing "discrete event automatically captures pre-action snapshot on undo stack"
    (let [s0 (test-state)
          s1 (:state (pipeline {:event/type :grid/clear-cell :col 0 :row 0 :state s0}))
          h1 (:history s1)]
      (is (nil? (get-in s1 (tg/cue-path s1 [0 0]))))
      (is (true? (history/can-undo? h1)))
      (is (false? (history/can-redo? h1)))
      (is (= "Clear Cell" (history/undo-label h1)))

      (let [s2 (:state (pipeline {:event/type :edit/undo :state s1}))
            h2 (:history s2)]
        (is (= 1 (count (get-in s2 (tg/cue-path s2 [0 0] :items)))))
        (is (false? (history/can-undo? h2)))
        (is (true? (history/can-redo? h2)))
        (is (= "Clear Cell" (history/redo-label h2)))

        (let [s3 (:state (pipeline {:event/type :edit/redo :state s2}))
              h3 (:history s3)]
          (is (nil? (get-in s3 (tg/cue-path s3 [0 0]))))
          (is (true? (history/can-undo? h3)))
          (is (false? (history/can-redo? h3))))))))

(deftest continuous-transaction-lifecycle-test
  (testing "a press's begin and end group its own changes into one undo step"
    (let [s1 (pipeline/run-event (test-state) (begin press-g))
          _ (is (some? (get-in s1 [:history :transaction])))
          s2 (pipeline/run-event s1 (member press-g 1.5))
          s3 (pipeline/run-event s2 (member press-g 2.0))
          _ (is (= 0 (pipeline/undo-depth s3)) "no snapshots while the transaction is open")
          s4 (pipeline/run-event s3 (commit press-g))]
      (is (nil? (get-in s4 [:history :transaction])))
      (is (= 1 (pipeline/undo-depth s4)))
      (is (= "Adjust Size" (history/undo-label (:history s4))))
      (let [s5 (pipeline/run-event s4 {:event/type :edit/undo})]
        (is (= 1.0 (size-of s5)) "undo restores the value from before the drag")
        (is (true? (history/can-redo? (:history s5))))))))

(deftest continuous-transaction-abort-test
  (testing "abort-transaction reverts document back to baseline snapshot"
    (let [s1 (pipeline/run-event (test-state) (begin press-g))
          s2 (pipeline/run-event s1 (member press-g 2.0))
          s3 (pipeline/run-event s2 {:event/type :history/abort-transaction :history/gesture-id press-g})]
      (is (= 2.0 (size-of s2)))
      (is (nil? (get-in s3 [:history :transaction])))
      (is (= 1.0 (size-of s3)))
      (is (false? (history/can-undo? (:history s3))))
      (testing "another press's abort does nothing"
        (is (= s2 (pipeline/run-event s2 {:event/type :history/abort-transaction :history/gesture-id press-h})))))))

(deftest runtime-events-do-not-trigger-history-test
  (testing "runtime events such as selection do not push undo snapshots"
    (let [s1 (pipeline/run-event (test-state) {:event/type :ui/set-active-tab :tab-id :effects})]
      (is (= :effects (get-in s1 [:ui :active-tab])))
      (is (= 0 (pipeline/undo-depth s1))))))

(deftest bpm-changes-are-not-undoable-test
  (let [s0 (clean-state)
        s1 (pipeline/run-event s0 {:event/type :timing/set-bpm :bpm 128.0})]
    (is (= 128.0 (get-in s1 [:timing :bpm])))
    (is (= 0 (pipeline/undo-depth s1)))
    (is (false? (get-in s1 [:project :dirty?])) "BPM is live: not an unsaved change")
    (testing "a slider transaction with only a BPM change creates no step"
      (let [s (-> s0
                  (pipeline/run-event {:event/type :history/begin-transaction :label "x" :source-id :bpm :history/gesture-id press-g})
                  (pipeline/run-event {:event/type :timing/set-bpm :bpm 140.0})
                  (pipeline/run-event {:event/type :history/commit-transaction :source-id :bpm :history/gesture-id press-g}))]
        (is (= 0 (pipeline/undo-depth s)))
        (is (nil? (get-in s [:history :transaction])))))))

(deftest effect-toggle-is-not-undoable-test
  (let [s0 (clean-state)
        s1 (pipeline/run-event s0 {:event/type :effects/toggle-cell :col 1 :row 0})]
    (is (true? (get-in s1 (tg/fx-path s1 [1 0] :active?))))
    (is (= 0 (pipeline/undo-depth s1)))
    (is (false? (get-in s1 [:project :dirty?])))
    (testing "undoing a later content edit keeps the effect on"
      (let [s3 (-> s1 (pipeline/run-event edit-size) (pipeline/run-event {:event/type :edit/undo}))]
        (is (= 1.0 (size-of s3)))
        (is (true? (get-in s3 (tg/fx-path s3 [1 0] :active?))))))
    (testing "undoing an edit made before the toggle keeps the effect on, and BPM"
      (let [s (-> s0
                  (pipeline/run-event edit-size)
                  (pipeline/run-event {:event/type :effects/toggle-cell :col 1 :row 0})
                  (pipeline/run-event {:event/type :timing/set-bpm :bpm 99.0})
                  (pipeline/run-event {:event/type :edit/undo}))]
        (is (= 1.0 (size-of s)))
        (is (true? (get-in s (tg/fx-path s [1 0] :active?))))
        (is (= 99.0 (get-in s [:timing :bpm])))))))

(deftest preview-change-is-dirty-but-not-undoable-test
  (let [s1 (pipeline/run-event (clean-state) {:event/type :preview/set-grid-layout :fx/event "3x3"})]
    (is (= [3 3] (get-in s1 [:config :preview :grid-layout])))
    (is (= 0 (pipeline/undo-depth s1)))
    (is (true? (get-in s1 [:project :dirty?])))
    (testing "undo of a later edit keeps the preview layout"
      (let [s (-> s1 (pipeline/run-event edit-size) (pipeline/run-event {:event/type :edit/undo}))]
        (is (= [3 3] (get-in s [:config :preview :grid-layout])))))))

(deftest trigger-originated-events-skip-history-test
  (let [s1 (pipeline/run-event (clean-state) (assoc edit-size :source-trigger {:type :trigger-cue}))]
    (is (= 2.0 (size-of s1)))
    (is (= 0 (pipeline/undo-depth s1)))
    (testing ":history/skip? on the event also skips"
      (is (= 0 (pipeline/undo-depth (pipeline/run-event (clean-state) (assoc edit-size :history/skip? true))))))))

(deftest undo-to-saved-state-is-clean-test
  (let [s1 (pipeline/run-event (clean-state) edit-size)]
    (is (true? (get-in s1 [:project :dirty?])))
    (let [s2 (pipeline/run-event s1 {:event/type :edit/undo})]
      (is (false? (get-in s2 [:project :dirty?])) "back to the saved version")
      (is (true? (get-in (pipeline/run-event s2 {:event/type :edit/redo}) [:project :dirty?]))))))

(deftest save-and-load-set-the-baseline-test
  (let [edited (pipeline/run-event (clean-state) edit-size)
        saved (persistent/mark-saved edited "x.zip" 0)]
    (is (false? (get-in saved [:project :dirty?])))
    (is (true? (get-in (pipeline/run-event saved {:event/type :edit/undo}) [:project :dirty?]))
        "undo after saving moves away from the saved version"))
  (is (false? (get-in (persistent/default-show-state (pipeline/run-event (clean-state) edit-size)) [:project :dirty?]))))

(deftest scan-complete-backfills-clean-project-test
  (let [devices [{:address "10.0.0.5" :host-name "dac" :unit-id "u1" :port 7255 :services []}]
        s1 (pipeline/run-event (clean-state) {:event/type :projectors/scan-complete :devices devices})]
    (is (seq (:projectors s1)) "projectors were auto-created")
    (is (= 0 (pipeline/undo-depth s1)))
    (is (false? (get-in s1 [:project :dirty?])) "discovery doesn't make a clean project unsaved")
    (testing "on a dirty project, the project stays dirty"
      (let [s (-> (clean-state) (pipeline/run-event edit-size) (pipeline/run-event {:event/type :projectors/scan-complete :devices devices}))]
        (is (true? (get-in s [:project :dirty?])))))))

(deftest list-operation-labels-test
  (let [component-id [:cue-chain 0 0]
        base (-> (test-state)
                 (assoc-in [:list-ui component-id :selected-ids] #{item-id}))
        list-event (fn [type & {:as extra}]
                     (merge {:event/type type
                             :component-id component-id
                             :items-path [:chains :cue-chains (tg/cid 0 0) :items]
                             :item-id item-id
                             :on-change-event :chain/set-items
                             :on-change-params {:domain :cue-chains :entity-key (tg/cid 0 0)}}
                            extra))
        label-after #(history/undo-label (:history (pipeline/run-event base %)))]
    (is (= "Delete Item(s)" (label-after (list-event :list/delete-selected))))
    (is (= "Group Items" (label-after (list-event :list/group-selected))))
    (is (= "Rename Item" (label-after (list-event :list/commit-rename :new-name "x"))))
    (is (= "Enable/Disable Item" (label-after (list-event :list/set-enabled :enabled? false))))
    (testing "collapse is view state: no undo step"
      (let [grouped (pipeline/run-event base (list-event :list/group-selected))
            group-id (:id (first (get-in grouped (tg/cue-path grouped [0 0] :items))))
            collapsed (pipeline/run-event grouped (list-event :list/toggle-collapse :item-id group-id))]
        (is (true? (get-in collapsed (tg/cue-path collapsed [0 0] :items 0 :collapsed?))))
        (is (= (pipeline/undo-depth grouped) (pipeline/undo-depth collapsed)))))))

(deftest coalesced-events-form-one-undo-step-test
  (let [nudge (assoc edit-size :history/coalesce-key [:nudge])
        s (-> (test-state)
              (pipeline/run-event (assoc nudge :value 1.5 :time 1000))
              (pipeline/run-event (assoc nudge :value 2.0 :time 1200))
              (pipeline/run-event (assoc nudge :value 2.5 :time 1400)))]
    (is (= 1 (pipeline/undo-depth s)))
    (is (= 1.0 (size-of (pipeline/run-event s {:event/type :edit/undo}))))))

(deftest a-handlers-history-keys-win-over-its-events-test
  (let [widen (fn [s width t] (pipeline/run-event s {:event/type :rig/set-split-width :split-width width :time t
                                                     :history/coalesce-key [:press t]}))
        s (-> (test-state) (widen 0.6 1000) (widen 0.7 1200) (widen 0.8 1400))]
    (is (= 0.8 (get-in s [:rig :split-width])))
    (is (= 1 (pipeline/undo-depth s)) "the handler's key, the same each time, not the events'")))

(deftest undo-emits-engine-refresh-when-projectors-change-test
  (let [streaming (assoc-in (test-state) [:backend :streaming :running?] true)
        s1 (-> (pipeline/run-event streaming {:event/type :projectors/add-manual :name "P" :host "10.0.0.9" :port 7255})
               (update :projectors update-vals #(assoc % :enabled? true)))
        effects (pipeline {:event/type :edit/undo :state s1})]
    (is (seq (:projectors s1)))
    (is (= {} (get-in effects [:multi-engine/refresh :projectors]))
        "the output-sync middleware sees the restored projectors")
    (testing "no refresh when only content changed"
      (let [s (pipeline/run-event streaming edit-size)]
        (is (nil? (:multi-engine/refresh (pipeline {:event/type :edit/undo :state s}))))))
    (testing "no refresh while not streaming"
      (let [s (pipeline/run-event (test-state) {:event/type :projectors/add-manual :name "P" :host "10.0.0.9" :port 7255})]
        (is (nil? (:multi-engine/refresh (pipeline {:event/type :edit/undo :state s}))))))))

(deftest undo-prunes-active-cues-for-removed-cells-test
  (let [s0 (test-state)
        s1 (-> s0
               (pipeline/run-event {:event/type :cue-chain/add-preset :col 3 :row 3 :item-id :circle})
               (#(assoc-in % [:playback :active-cues (tg/key-at % [3 3])] {:trigger-time 1}))
               (assoc-in [:playback :active-cues (tg/ck 0 0)] {:trigger-time 1}))
        s2 (pipeline/run-event s1 {:event/type :edit/undo})]
    (is (nil? (get-in s2 (tg/cue-path s2 [3 3]))))
    (is (= #{(tg/ck 0 0)} (set (keys (get-in s2 [:playback :active-cues])))))))

(def ^:private show-u #uuid "00000000-0000-0000-0000-0000000005a1")

(def ^:private timeline-u
  #uuid "00000000-0000-0000-0000-0000000005b1")

(declare timeline-state)

(def ^:private a-show
  {:editor-type :timeline :tracks [] :items []})

(defn- play [s cell]
  (update s :playback cue-timing/activate-cue cell (random-uuid) {:timeline? true :start-beat 0.0}))

(deftest undo-removing-show-stops-it-test
  (testing "the undo takes the show away: its key goes, the grid cue plays on"
    (let [s0 (play (test-state) (tg/ck 0 0))
          s1 (pipeline/run-event s0 {:event/type :shows/create :title "Added"})
          id (first (get-in s1 [:ui :shows :selected]))
          s2 (pipeline/run-event (play s1 (shows/play-key id)) {:event/type :edit/undo})]
      (is (some? (get-in s1 [:chains :shows id])))
      (is (not (contains? (get-in s2 [:chains :shows]) id)))
      (is (= #{(tg/ck 0 0)} (set (keys (get-in s2 [:playback :active-cues])))))
      (is (true? (get-in s2 [:playback :playing?])))))
  (testing "the show was the only cue: the transport stops"
    (let [s1 (pipeline/run-event (test-state) {:event/type :shows/create :title "Added"})
          id (first (get-in s1 [:ui :shows :selected]))
          s2 (pipeline/run-event (play s1 (shows/play-key id)) {:event/type :edit/undo})]
      (is (= {} (get-in s2 [:playback :active-cues])))
      (is (false? (get-in s2 [:playback :playing?]))))))

(deftest undo-keeps-a-show-that-stays-test
  (let [s0 (-> (test-state)
               (assoc-in [:chains :shows show-u] a-show)
               (play (shows/play-key show-u)))
        intent (get-in s0 [:playback :active-cues (shows/play-key show-u)])
        s1 (pipeline/run-event s0 edit-size)
        s2 (pipeline/run-event s1 {:event/type :edit/undo})]
    (is (= 1.0 (size-of s2)) "the grid edit was undone")
    (is (= intent (get-in s2 [:playback :active-cues (shows/play-key show-u)])))))

(deftest meta-keys-do-not-reach-effects-test
  (doseq [[label effects]
          [["scan (backfill)" (pipeline {:event/type :projectors/scan-complete
                                         :devices [{:address "10.0.0.5" :host-name "dac" :unit-id "u1"
                                                    :port 7255 :services []}]
                                         :state (clean-state)})]
           ["new show from cue (description)" (pipeline {:event/type :shows/new-from-cue
                                                         :col 0 :row 0 :state (clean-state)})]
           ["nudge (coalesce)" (pipeline {:event/type :timeline/nudge-selection :show-id timeline-u
                                          :delta-beats 1.0 :state (timeline-state)})]]]
    (is (not-any? #{:history/skip? :history/coalesce-key :history/backfill :history/description}
                  (keys effects))
        label)))

(def ^:private grid-session #uuid "00000000-0000-0000-0000-0000000016d2")

(def ^:private scale-target
  {:domain :effect-chains :entity-key (tg/fid 1 0) :effect-instance-id #uuid "00000000-0000-0000-0000-0000000016d1"})

(defn- valid-events
  []
  (let [s (pipeline/run-event (test-state) {:event/type :target-steps/add :cue-key (tg/ck 0 0) :editor-id grid-session})
        press {:editor-id grid-session :cue-key (tg/ck 0 0) :history/gesture-id press-g}
        pressed (pipeline/run-event s (assoc press :event/type :step-grid/paint-start :row 0 :step 0))
        scaled (tg/with-fx (test-state) [1 0]
                         {:active? false :items [{:id (:effect-instance-id scale-target) :effect-id :scale :enabled? true
                                                  :params {:x-scale 1.0 :y-scale 1.0}}]})]
    {:step-grid/paint-start (assoc press :state s :row 0 :step 1)
     :step-grid/paint (assoc press :state pressed :row 0 :step 2)
     :step-grid/set-setting {:state s :cue-key (tg/ck 0 0) :param-key :rate :value 3.0}
     :target-steps/remove {:state s :cue-key (tg/ck 0 0)}
     :modulator/toggle (assoc scale-target :state scaled :param-key :x-scale :param-spec {:min -5.0 :max 5.0} :fx/event true)}))

(deftest history-labels-name-real-events-test
  (let [preset {:state (test-state) :col 0 :row 0 :item-id item-id}
        valid (assoc (valid-events)
                     :cue-chain/set-item-target {:state (test-state) :col 0 :row 0 :item-id item-id :target :auto/left}
                     :cue-chain/set-speed {:state (test-state) :col 0 :row 0 :value 2.0}
                     :cue-chain/update-preset-param (assoc preset :param-key :size :value 2.0)
                     :cue-chain/update-preset-param-from-text (assoc preset :param-key :size :min 0.0 :max 10.0 :is-int? false
                                                                     :text "2.0")
                     :cue-chain/update-preset-color (assoc preset :color [0.5 0.5 0.5])
                     :cue-chain/apply-look (assoc preset :look-id :star
                                                  :state (tg/assoc-cue-in (test-state) [0 0] [:items 0 :preset-id] :abstract))
                     :cue-chain/add-effect-from-bank {:state (test-state) :col 0 :row 0 :owner-id item-id :item-id :scale}
                     :input/update-cell-trigger-action
                     (let [s (-> (persistent/begin-document (test-state))
                                 (assoc-in [:ui :dialogs :trigger-editor] {:open? true :col 0 :row 0 :cell-mode :cue}))]
                       {:state s :target-action {:type :trigger-cue :target (tg/ck 0 0)}
                        :document-id (get-in s [:project :document-id]) :fx/event :momentary}))]
    (doseq [event-type (keys history-handlers/event-descriptions)]
      (let [event (get valid event-type {:state (test-state)})
            result (try (handlers/handle-event (assoc event :event/type event-type))
                        (catch Throwable _ ::threw))]
        (is (not= {} result)
            (str event-type " is not routed to a handler (unknown events return {})"))))))

(def devices [{:address "10.0.0.5" :host-name "dac" :unit-id "u1" :port 7255 :services []}])
(def scan {:event/type :projectors/scan-complete :devices devices})

(deftest drag-back-to-saved-value-is-clean-test
  (testing "clean -> drag away and back -> commit is clean"
    (let [s (-> (clean-state) (pipeline/run-event (begin press-g)) (pipeline/run-event (member press-g 2.0))
                (pipeline/run-event (member press-g 1.0)) (pipeline/run-event (commit press-g)))]
      (is (false? (get-in s [:project :dirty?])))
      (is (= 0 (pipeline/undo-depth s)))))
  (testing "dirty -> drag back to the saved value -> commit is clean"
    (let [s (-> (clean-state) (pipeline/run-event (assoc edit-size :value 3.0)) (pipeline/run-event (begin press-g))
                (pipeline/run-event (member press-g 1.0)) (pipeline/run-event (commit press-g)))]
      (is (false? (get-in s [:project :dirty?]))))))

(deftest long-drag-stays-one-step-test
  (let [t0 1000000
        s (reduce (fn [s n] (pipeline/run-event s (member press-g (+ 1.0 (* n 0.01)) (+ t0 (* n 1000)))))
                  (pipeline/run-event (clean-state) (begin press-g t0))
                  (range 1 100))
        s (pipeline/run-event s (commit press-g (+ t0 100000)))]
    (is (= 1 (pipeline/undo-depth s)) "a 100 s drag with activity is one step")))

(deftest stale-transaction-auto-commits-after-inactivity-test
  (let [t0 1000000
        s (-> (clean-state)
              (pipeline/run-event (begin press-g t0))
              (pipeline/run-event (member press-g 2.0 (+ t0 10))))
        s (pipeline/run-event s {:event/type :grid/clear-cell :col 0 :row 0 :time (+ t0 history/stale-transaction-ms 100)})]
    (is (nil? (get-in s [:history :transaction])))
    (is (= 2 (pipeline/undo-depth s)) "the stale drag, then the clear as its own step")))

(defn- beat-report
  [beat t]
  {:event/type :show-clock/status :time t
   :status {:timecode {:state :running :fps 25 :text (str "00:00:0" beat ":00")} :cue-warnings nil}})

(deftest only-owned-undoable-changes-renew-the-deadline-test
  (let [begun (-> (clean-state) (pipeline/run-event (begin press-g 0)) (pipeline/run-event (member press-g 2.0 0)))
        beats (fn [s from to] (reduce (fn [s t] (pipeline/run-event s (beat-report (mod (quot t 500) 4) t))) s (range from to 500)))]
    (testing "beats until 59,999 ms: status updates, the press's activity doesn't"
      (let [s (-> begun (beats 500 60000) (pipeline/run-event (beat-report 3 59999)))]
        (is (= "00:00:03:00" (get-in s [:backend :timecode :text])) "the status still shows")
        (is (= 0 (get-in s [:history :transaction :last-activity])) "the last activity is the press's own")
        (is (= press-g (history/gesture-id (:history s))) "still open")
        (is (= 0 (pipeline/undo-depth s)))
        (let [due (pipeline/run-event s (beat-report 0 60000))]
          (is (nil? (get-in due [:history :transaction])) "at 60,000 ms the press's step is sealed")
          (is (= 1 (pipeline/undo-depth due)))
          (is (= "00:00:00:00" (get-in due [:backend :timecode :text])) "and the report applied"))))
    (testing "an event that returns no state at the deadline still publishes the seal"
      (let [effects (pipeline {:event/type :ui/clear-notice :id (random-uuid) :state begun :time 60000})]
        (is (nil? (get-in effects [:state :history :transaction])))
        (is (= 1 (pipeline/undo-depth (:state effects))))
        (is (= {:cancel-id press-g} (:history/gesture-alarm effects)) "and its wake-up is cancelled")))
    (testing "the press's wake-up with nothing else happening seals it"
      (let [effects (pipeline {:event/type :history/gesture-timeout :history/gesture-id press-g :state begun :time 60000})]
        (is (nil? (get-in effects [:state :history :transaction])))
        (is (= 1 (pipeline/undo-depth (:state effects))))
        (is (= 2.0 (size-of (:state effects))) "the value it set stays")))
    (testing "an early wake-up after the press's own change waits the rest of its time, writing nothing"
      (let [later (pipeline/run-event begun (member press-g 2.5 50000))
            effects (pipeline {:event/type :history/gesture-timeout :history/gesture-id press-g :state later :time 60000})]
        (is (= 50000 (get-in later [:history :transaction :last-activity])))
        (is (= {:history/gesture-alarm {:arm {:gesture-id press-g :delay-ms 50000}}} effects))
        (let [held (-> later (pipeline/run-event (member press-g 3.0 100000)) (pipeline/run-event (commit press-g 100001)))]
          (is (= 1 (pipeline/undo-depth held)) "every value of the press is one step")
          (is (= 1.0 (size-of (pipeline/run-event held {:event/type :edit/undo})))))))
    (testing "a wake-up for an older press while H is held does nothing"
      (let [h (pipeline/run-event begun (begin press-h 1000))]
        (is (= press-h (history/gesture-id (:history h))) "H's begin sealed G")
        (is (= {} (pipeline {:event/type :history/gesture-timeout :history/gesture-id press-g :state h :time 60000})))
        (is (= {} (pipeline (assoc (member press-g 9.0 2000) :state h))) "nor an old press's edit")
        (is (= {} (pipeline (assoc (commit press-g 2000) :state h))) "nor its end")))
    (testing "the alarm follows the open press: armed on begin, cancelled on its end, handed over to the next"
      (is (= {:arm {:gesture-id press-g :delay-ms history/stale-transaction-ms}}
             (:history/gesture-alarm (pipeline (assoc (begin press-g 0) :state (clean-state))))))
      (is (= {:cancel-id press-g} (:history/gesture-alarm (pipeline (assoc (commit press-g 10) :state begun)))))
      (is (= {:cancel-id press-g :arm {:gesture-id press-h :delay-ms history/stale-transaction-ms}}
             (:history/gesture-alarm (pipeline (assoc (begin press-h 10) :state begun))))))
    (testing "a drag moved back to its saved value is no step, and the project is clean"
      (let [s (-> begun (pipeline/run-event (member press-g 1.0 10)) (pipeline/run-event (commit press-g 20)))]
        (is (= 0 (pipeline/undo-depth s)))
        (is (false? (get-in s [:project :dirty?])))))))

(deftest scan-backfill-survives-undo-and-redo-test
  (testing "edit -> undo -> scan -> redo keeps the projectors"
    (let [s (-> (clean-state) (pipeline/run-event edit-size) (pipeline/run-event {:event/type :edit/undo}) (pipeline/run-event scan)
                (pipeline/run-event {:event/type :edit/redo}))]
      (is (seq (:projectors s)))
      (is (= 2.0 (size-of s)))))
  (testing "edit -> save -> scan -> undo -> redo keeps projectors, and is clean back at the saved version"
    (let [saved (persistent/mark-saved (pipeline/run-event (clean-state) edit-size) "x.zip" 0)
          scanned (pipeline/run-event saved scan)
          undone (pipeline/run-event scanned {:event/type :edit/undo})
          redone (pipeline/run-event undone {:event/type :edit/redo})]
      (is (false? (get-in scanned [:project :dirty?])))
      (is (seq (:projectors undone)))
      (is (true? (get-in undone [:project :dirty?])))
      (is (false? (get-in redone [:project :dirty?])) "redo returns to the saved version"))))

(deftest timeline-editor-open-classification-test
  (testing "a new show from a cue is an undoable edit; the cue stays"
    (let [s (pipeline/run-event (clean-state) {:event/type :shows/new-from-cue :col 0 :row 0})
          [id show] (first (get-in s [:chains :shows]))]
      (is (= :timeline (:editor-type show)))
      (is (= (get-in (clean-state) [:chains :cue-chains]) (get-in s [:chains :cue-chains])))
      (is (= [true id] ((juxt :open? :show-id) (get-in s [:ui :dialogs :timeline-cue-editor]))))
      (is (= 1 (pipeline/undo-depth s)))
      (is (= "New Show from Cue" (history/undo-label (:history s))))
      (is (true? (get-in s [:project :dirty?])))))
  (testing "opening a normalized show doesn't touch the document"
    (let [s0 (pipeline/run-event (clean-state) {:event/type :shows/new-from-cue :col 0 :row 0})
          id (first (keys (get-in s0 [:chains :shows])))
          s1 (pipeline/run-event s0 {:event/type :shows/open-editor :show-id id})]
      (is (identical? (get-in s0 [:chains :shows]) (get-in s1 [:chains :shows])))
      (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s1)))))
  (testing "a show that skipped normalization is normalized on open as a backfill"
    (let [raw (-> (clean-state)
                  (assoc-in [:chains :shows timeline-u] {:editor-type :timeline
                                                          :items (get-in (clean-state) (tg/cue-path (clean-state) [0 0] :items))})
                  history/mark-clean)
          s0 (pipeline/run-event raw edit-size)
          s1 (pipeline/run-event s0 {:event/type :shows/open-editor :show-id timeline-u})
          s2 (pipeline/run-event s1 {:event/type :edit/undo})]
      (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s1)) "opening adds no step")
      (is (some? (get-in s2 [:chains :shows timeline-u :items 0 :timeline/start]))
          "undoing an earlier edit keeps the filled-in fields")
      (is (seq (get-in s2 [:chains :shows timeline-u :tracks])))
      (is (false? (get-in s2 [:project :dirty?]))))))

(deftest pipeline-normalizes-items-added-by-cue-chain-editor-test
  (let [s0 (-> (clean-state)
               (tg/update-cue-in [0 0] [] model/convert-to-timeline {})
               history/mark-clean)
        steps (pipeline/undo-depth s0)
        s1 (pipeline/run-event s0 {:event/type :cue-chain/add-preset :col 0 :row 0 :preset-id :circle})
        items (get-in s1 (tg/cue-path s1 [0 0] :items))
        leaf-ids (model/leaf-track-ids (get-in s1 (tg/cue-path s1 [0 0] :tracks)))]
    (is (= 2 (count items)))
    (is (every? #(number? (:timeline/start %)) items))
    (is (every? #(number? (:timeline/duration %)) items))
    (is (every? #(contains? leaf-ids (:track-id %)) items))
    (is (= (inc steps) (pipeline/undo-depth s1)) "one undo entry for the add, normalization included")))

(deftest empty-effect-cell-toggle-is-a-no-op-test
  (let [s (pipeline/run-event (clean-state) {:event/type :effects/toggle-cell :col 5 :row 3})]
    (is (nil? (get-in s (tg/fx-path s [5 3]))))
    (is (= 0 (pipeline/undo-depth s)))
    (is (false? (get-in s [:project :dirty?])))))

(deftest moved-effect-cell-keeps-on-state-after-undo-test
  (let [s (-> (clean-state)
              (tg/assoc-fx-in [1 0] [:items] [{:id #uuid "66666666-6666-6666-6666-666666666666" :effect-id :scale}])
              (pipeline/run-event {:event/type :effects/move-cell :from-col 1 :from-row 0 :to-col 2 :to-row 0})
              (pipeline/run-event {:event/type :effects/toggle-cell :col 2 :row 0})
              (pipeline/run-event {:event/type :edit/undo}))]
    (is (some? (get-in s (tg/fx-path s [1 0]))))
    (is (true? (get-in s (tg/fx-path s [1 0] :active?))))))

(deftest stored-effect-actions-use-the-current-cell-test
  (let [tree {:active? true
              :items [{:id #uuid "77777777-0000-0000-0000-000000000001" :type :group :name "Outer"
                       :items [{:id #uuid "77777777-0000-0000-0000-000000000002" :type :group :name "Off" :enabled? false
                                :items [{:id #uuid "77777777-0000-0000-0000-000000000003" :effect-id :reroute :enabled? true
                                         :params {:table {}}}
                                        {:id #uuid "77777777-0000-0000-0000-000000000004" :effect-id :scale}]}]}]}
        cell tg/fx-at
        kept (fn [s] {:cells (get-in s [:chains :effect-chains])
                      :selected (get-in s [:effects :selected-cell])
                      :editor (get-in s [:ui :dialogs :effect-chain-editor])
                      :history (select-keys (:history s) [:undo-stack :redo-stack])
                      :dirty? (get-in s [:project :dirty?])})
        reaction {:event/type :effects/new-reaction :col 2 :row 1 :kind :step-colour}
        reroute {:event/type :reroute/new-cell :col 2 :row 1}
        seeded #(history/mark-clean (tg/with-fx (clean-state) [2 1] %))]
    (testing "both New menus, chosen while [2 1] was empty, find a disabled tree there: nothing happens"
      (let [s0 (seeded tree)]
        (doseq [intent [reaction reroute]]
          (is (= (kept s0) (kept (pipeline/run-event s0 intent))) (str (:event/type intent))))))
    (testing "a named cell with no items is empty: each creates, in one step, and only the Reroute opens its editor"
      (let [s0 (seeded {:name "Old" :items []})
            reacted (pipeline/run-event s0 reaction)
            patterned (pipeline/run-event s0 reroute)]
        (is (= ["Step colour" 1] [(:name (cell reacted [2 1])) (pipeline/undo-depth reacted)]))
        (is (not (get-in reacted [:ui :dialogs :effect-chain-editor :open?])))
        (is (= [:reroute 1] [(get-in (cell patterned [2 1]) [:items 0 :effect-id]) (pipeline/undo-depth patterned)]))
        (is (true? (get-in patterned [:ui :dialogs :effect-chain-editor :open?])))))
    (testing "a move takes the whole stored tree, its ids and the vibe that names it, in one step"
      (let [fx #(tg/fx-slots % (get-in % [:config :vibes :library :vibe-1 :fx]))
            s0 (-> (clean-state)
                   (starter/apply-starter-vibes)
                   (tg/with-fx [2 1] tree)
                   (assoc-in [:config :vibes :library :vibe-1 :fx] [(tg/fk 2 1)])
                   (history/mark-clean))
            move {:event/type :effects/move-cell :from-col 2 :from-row 1 :to-col 3 :to-row 1}
            moved (pipeline/run-event s0 move)
            undone (pipeline/run-event moved {:event/type :edit/undo})]
        (is (= [nil tree [[3 1]] 1] [(cell moved [2 1]) (cell moved [3 1]) (fx moved) (pipeline/undo-depth moved)]))
        (is (= [tree nil [[2 1]]] [(cell undone [2 1]) (cell undone [3 1]) (fx undone)]) "Undo puts both back")
        (is (false? (get-in undone [:project :dirty?])) "the saved show again")
        (testing "; its source emptied before the drop, it moves nothing"
          (let [emptied (pipeline/run-event s0 {:event/type :chain/set-items :domain :effect-chains :entity-key (tg/fid 2 1) :items []})
                dropped (pipeline/run-event emptied move)]
            (is (= [] (:items (cell emptied [2 1]))))
            (is (= (kept emptied) (kept dropped)))
            (is (= (fx emptied) (fx dropped)) "the vibe still names [2 1]")))))))

(deftest modulator-toggle-is-one-undoable-edit-test
  (let [before {:id item-id :effect-id :intensity :enabled? true
                :params {:amount {:type :triangle :period 7.0 :min 0.2 :max 0.8 :value 0.6 :active? false}}
                :keyframe-modulator {:enabled? true :keyframes [{:position 0.0 :params {:amount 0.3}}
                                                                {:position 1.0 :params {:amount 0.9}}]}}
        after (-> before (assoc-in [:keyframe-modulator :enabled?] false)
                         (assoc-in [:params :amount :active?] true))
        path [:chains :effect-chains (tg/fid 1 0) :items 0]
        initial (assoc-in (test-state) path before)
        {:keys [state dispatch dispatch-later]}
        (pipeline {:event/type :modulator/toggle :state initial :domain :effect-chains :entity-key (tg/fid 1 0)
                   :effect-instance-id item-id :param-key :amount :param-spec {:min 0.0 :max 1.0}
                   :current-value 0.3 :fx/event true})
        toggled (cond-> (or state initial) dispatch (pipeline/run-event dispatch))
        undone (cond-> (pipeline/run-event toggled {:event/type :edit/undo})
                 dispatch-later (pipeline/run-event (:event dispatch-later)))]
    (is (= after (get-in toggled path)) "the stored modulator is active as soon as keyframes are off")
    (is (= 1 (pipeline/undo-depth toggled)))
    (is (= "Toggle Modulation" (history/undo-label (:history toggled))))
    (is (= before (get-in undone path)) "no late write reactivates modulation after Undo")
    (is (zero? (pipeline/undo-depth undone)))
    (is (= "Toggle Modulation" (history/redo-label (:history undone))))
    (is (= after (get-in (pipeline/run-event undone {:event/type :edit/redo}) path)))))

(deftest typed-number-is-one-undo-step-test
  (let [path [:chains :effect-chains (tg/fid 1 0) :items 0]
        field {:domain :effect-chains :entity-key (tg/fid 1 0) :effect-path [0] :param-key :amount
               :min 0.0 :max 3.0 :is-int? false}
        config {:type :sine :active? false :value 0.2 :min 0.0 :max 1.0 :period 1.0}
        effect {:id #uuid "77777777-7777-7777-7777-777777777777" :effect-id :intensity :enabled? true}]
    (doseq [[what params kf event read]
            [["a plain field" {:amount 0.5} nil
              (assoc field :event/type :chain/update-param-from-text)
              #(get-in % (conj path :params :amount))]
             ["a modulator's that is off" {:amount config} nil
              (assoc field :event/type :modulator/update-static-value :effect-instance-id (:id effect))
              #(get-in % (conj path :params :amount :value))]
             ["a keyframe's" {:amount 1.0} {:enabled? true :keyframes [{:position 0.0 :params {:amount 0.3}}
                                                                        {:position 1.0 :params {:amount 0.9}}]}
              (assoc field :event/type :keyframe/update-param :keyframe-idx 1)
              #(get-in % (conj path :keyframe-modulator :keyframes 1 :params :amount))]]]
      (testing what
        (let [initial (history/mark-clean (assoc-in (test-state) path (cond-> (assoc effect :params params)
                                                                         kf (assoc :keyframe-modulator kf))))
              typed (pipeline/run-event initial (assoc event :text "0.42"))
              undone (pipeline/run-event typed {:event/type :edit/undo})
              refused (pipeline/run-event undone (assoc event :text "abc"))]
          (is (= 0.42 (read typed)))
          (is (= 1 (pipeline/undo-depth typed)) "one undo step")
          (is (true? (get-in typed [:project :dirty?])))
          (is (= (read initial) (read undone)) "Undo takes back the typed number")
          (is (false? (get-in undone [:project :dirty?])))
          (is (= (:history undone) (:history refused)) "text that isn't a number adds no step and keeps Redo")
          (is (= 0.42 (read (pipeline/run-event refused {:event/type :edit/redo})))))))))

(deftest modulator-field-undo-boundaries-test
  (let [path [:chains :effect-chains (tg/fid 1 0) :items 0]
        id #uuid "88888888-8888-8888-8888-888888888888"
        triangle {:type :triangle :active? true :period 7.0 :min 0.2 :max 0.8}
        initial (history/mark-clean (assoc-in (test-state) path {:id id :effect-id :intensity :enabled? true
                                                                 :params {:amount triangle}}))
        field (fn [k v] {:event/type :modulator/update-param :domain :effect-chains :entity-key (tg/fid 1 0)
                         :effect-instance-id id :param-key :amount :mod-param-key k :fx/event v})
        amount #(get-in % (conj path :params :amount))
        edited (-> initial (pipeline/run-event (field :min 0.3)) (pipeline/run-event (field :max 0.9)))
        undo-max (pipeline/run-event edited {:event/type :edit/undo})
        undo-min (pipeline/run-event undo-max {:event/type :edit/undo})]
    (is (= (assoc triangle :min 0.3 :max 0.9) (amount edited)))
    (is (= 2 (pipeline/undo-depth edited)) "two edits, two steps")
    (is (true? (get-in edited [:project :dirty?])))
    (is (= (assoc triangle :min 0.3) (amount undo-max)) "Undo takes back Max; Min stays")
    (is (= (history/extract-document-state initial) (history/extract-document-state undo-min))
        "Undo again: the saved show")
    (is (false? (get-in undo-min [:project :dirty?])))
    (testing "an edit that changes nothing between Undo and Redo keeps Redo"
      (let [ignored (reduce pipeline/run-event undo-min [(field :min 0.2)
                                          (field :duty-cycle 0.3)
                                          (assoc (field :max 0.9) :effect-instance-id #uuid "99999999-9999-9999-9999-999999999999")])
            redone (-> ignored (pipeline/run-event {:event/type :edit/redo}) (pipeline/run-event {:event/type :edit/redo}))]
        (is (= undo-min ignored))
        (is (= (assoc triangle :min 0.3 :max 0.9) (amount redone)) "Redo puts both back")
        (is (true? (get-in redone [:project :dirty?])))))
    (testing "Min's changes inside one press and release are one step: each carries the press's id"
      (let [press #(assoc (field :min %) :history/gesture-id press-g)
            s (reduce pipeline/run-event initial [{:event/type :history/begin-transaction :label "Adjust Min" :source-id [:modulator-slider :min]
                                    :history/gesture-id press-g}
                                   (press 0.25) (press 0.3) (press 0.35)
                                   {:event/type :history/commit-transaction :source-id [:modulator-slider :min]
                                    :history/gesture-id press-g}])]
        (is (= (assoc triangle :min 0.35) (amount s)))
        (is (= 1 (pipeline/undo-depth s)))
        (is (nil? (get-in s [:history :transaction])))
        (is (= "Adjust Min" (history/undo-label (:history s))))
        (is (= triangle (amount (pipeline/run-event s {:event/type :edit/undo}))))
        (testing "and the Max set meanwhile, with no press, is a step of its own"
          (let [s (reduce pipeline/run-event initial [{:event/type :history/begin-transaction :label "Adjust Min" :source-id [:modulator-slider :min]
                                        :history/gesture-id press-g}
                                       (press 0.25) (field :max 0.9) (press 0.3)
                                       {:event/type :history/commit-transaction :source-id [:modulator-slider :min]
                                        :history/gesture-id press-g}])]
            (is (= (assoc triangle :min 0.25 :max 0.9) (amount s)) "the press's later change does nothing")
            (is (= 2 (pipeline/undo-depth s)))))))))

(deftest timeline-nudge-coalesces-test
  (let [base (assoc-in (timeline-state) [:ui :timeline-editor timeline-u :selection] #{item-id})
        nudge {:event/type :timeline/nudge-selection :show-id timeline-u :delta-beats 1.0}
        nudged (pipeline (assoc nudge :state base :time 1000))
        s (-> base (pipeline/run-event (assoc nudge :time 1000)) (pipeline/run-event (assoc nudge :time 1300)) (pipeline/run-event (assoc nudge :time 1600)))]
    (is (= [:timeline/nudge-selection timeline-u]
           (:coalesce-key (peek (get-in nudged [:state :history :undo-stack]))))
        "coalesced by show")
    (is (= 3.0 (get-in s [:chains :shows timeline-u :items 0 :timeline/start])))
    (is (= 1 (pipeline/undo-depth s)))))

(deftest learned-binding-is-undoable-and-unsaved-test
  (let [target {:type :trigger-cue :target (tg/ck 0 0)}
        input {:type :note-on :source :midi :channel 0 :note 60 :velocity 1.0}
        s0 (persistent/begin-document (clean-state))
        doc (get-in s0 [:project :document-id])
        learning (pipeline/run-event s0 {:event/type :input/start-learn :target-action target :document-id doc})
        capture {:event/type :input/learn-captured :input-event input :document-id doc
                 :learn-id (get-in learning [:ui :input-learn :active :learn-id])}
        s (pipeline/run-event learning capture)]
    (is (zero? (pipeline/undo-depth learning)) "starting a learn is no undo step")
    (is (false? (get-in learning [:project :dirty?])))
    (is (= target (get-in s [:config :input :trigger-map {:source :midi :channel 0 :note 60}])))
    (is (nil? (get-in s [:ui :input-learn :active])))
    (is (true? (get-in s [:project :dirty?])))
    (is (= "Learn Control" (history/undo-label (:history s))))
    (testing "Clear Control, as the menu item says, takes it off"
      (let [cleared (pipeline/run-event s {:event/type :input/clear-cell-triggers :target-action target})]
        (is (empty? (get-in cleared [:config :input :trigger-map])))
        (is (= "Clear Control" (history/undo-label (:history cleared))))))
    (testing "Remove Control, as the dialog's row takes one off"
      (let [removed (pipeline/run-event s {:event/type :input/remove-trigger :trigger-key {:source :midi :channel 0 :note 60}})]
        (is (empty? (get-in removed [:config :input :trigger-map])))
        (is (= "Remove Control" (history/undo-label (:history removed))))))
    (testing "Change Control Behavior, as the dialog's Behavior picker changes the binding"
      (let [editing (assoc-in s [:ui :dialogs :trigger-editor] {:open? true :col 0 :row 0 :cell-mode :cue})
            changed (pipeline/run-event editing {:event/type :input/update-cell-trigger-action :target-action target
                                  :document-id doc :fx/event :momentary})]
        (is (= :momentary (get-in changed [:config :input :trigger-map {:source :midi :channel 0 :note 60} :behavior])))
        (is (= "Change Control Behavior" (history/undo-label (:history changed))))))
    (testing "Undo takes the binding back, and leaves no learn waiting"
      (let [undone (pipeline/run-event s {:event/type :edit/undo})]
        (is (empty? (get-in undone [:config :input :trigger-map])))
        (is (nil? (get-in undone [:ui :input-learn :active])))))
    (testing "a capture after learn was cancelled is ignored"
      (let [cancelled (pipeline/run-event learning {:event/type :input/cancel-learn :learn-id (:learn-id capture) :document-id doc})
            s (pipeline/run-event cancelled capture)]
        (is (empty? (get-in s [:config :input :trigger-map])))
        (is (zero? (pipeline/undo-depth s)))))))

(deftest live-events-keep-the-dirty-flag-test
  (let [dirty (pipeline/run-event (clean-state) edit-size)]
    (is (true? (get-in (pipeline/run-event dirty {:event/type :timing/set-bpm :bpm 90.0}) [:project :dirty?])))
    (is (true? (get-in (pipeline/run-event dirty {:event/type :effects/toggle-cell :col 1 :row 0}) [:project :dirty?])))
    (is (false? (get-in (pipeline/run-event (clean-state) {:event/type :effects/toggle-cell :col 1 :row 0}) [:project :dirty?])))))

(deftest grid-press-keeps-document-history-test
  (let [kept (fn [s0 s]
               (is (= (get-in s0 [:chains :cue-chains]) (get-in s [:chains :cue-chains])) "the cues")
               (is (= (select-keys (:history s0) [:undo-stack :redo-stack])
                      (select-keys (:history s) [:undo-stack :redo-stack]))
                   "undo and redo")
               (is (= (get-in s0 [:project :dirty?]) (get-in s [:project :dirty?])) "unsaved or not"))]
    (doseq [[label s0] [["clean" (clean-state)]
                        ["unsaved, after an edit" (pipeline/run-event (clean-state) edit-size)]]]
      (testing label
        (let [started (pipeline/run-event s0 {:event/type :grid/trigger-cell :col 0 :row 0})
              stopped (pipeline/run-event started {:event/type :grid/trigger-cell :col 0 :row 0})
              selected (pipeline/run-event stopped {:event/type :grid/trigger-cell :col 1 :row 0})]
          (is (some? (get-in started [:playback :active-cues (tg/ck 0 0)])))
          (is (nil? (get-in stopped [:playback :active-cues (tg/ck 0 0)])))
          (is (= [1 0] (get-in selected [:grid :selected-cell])) "an empty neighbour, selected")
          (doseq [s [started stopped selected]]
            (kept s0 s)))))
    (testing "a press after Clear: nothing starts, nothing is recorded"
      (let [cleared (pipeline/run-event (clean-state) {:event/type :grid/clear-cell :col 0 :row 0})
            pressed (pipeline/run-event cleared {:event/type :grid/trigger-cell :col 0 :row 0})]
        (is (= 1 (pipeline/undo-depth cleared)))
        (is (true? (get-in cleared [:project :dirty?])))
        (is (= [0 0] (get-in pressed [:grid :selected-cell])))
        (is (= (:playback cleared) (:playback pressed)))
        (kept cleared pressed)))))
(defn- timeline-state
  []
  (-> (test-state)
      (assoc-in [:chains :shows timeline-u]
                {:editor-type :timeline
                 :tracks [{:id :f :type :group :collapsed? false
                           :items [{:id :t1 :type :track :name "T1"}]}]
                 :items [{:id item-id :type :preset :preset-id :circle :track-id :t1
                          :timeline/start 0.0 :timeline/duration 4.0}]})
      history/mark-clean))

(deftest track-mute-is-not-undoable-test
  (let [s0 (timeline-state)
        s1 (pipeline/run-event s0 {:event/type :timeline/apply-op :show-id timeline-u :op {:op :set-track-muted :track-id :t1 :muted? true}})]
    (is (true? (get-in s1 [:chains :shows timeline-u :tracks 0 :items 0 :muted?])))
    (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s1)))
    (is (false? (get-in s1 [:project :dirty?])))))

(deftest folder-collapse-is-not-undoable-test
  (let [s0 (timeline-state)
        tracks (get-in s0 [:chains :shows timeline-u :tracks])
        s1 (pipeline/run-event s0 {:event/type :timeline/update-tracks :show-id timeline-u
                    :items (assoc-in tracks [0 :collapsed?] true)})]
    (is (true? (get-in s1 [:chains :shows timeline-u :tracks 0 :collapsed?])))
    (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s1)))
    (is (false? (get-in s1 [:project :dirty?])))))

(deftest undo-does-not-unmute-test
  (let [s0 (timeline-state)
        s1 (pipeline/run-event s0 {:event/type :timeline/apply-op :show-id timeline-u :op {:op :set-track-muted :track-id :t1 :muted? true}})
        s2 (pipeline/run-event s1 {:event/type :timeline/apply-op :show-id timeline-u
                    :op {:op :move-clips :clip-ids #{item-id} :delta 8.0}})
        s3 (pipeline/run-event s2 {:event/type :edit/undo})]
    (is (== 8.0 (get-in s2 [:chains :shows timeline-u :items 0 :timeline/start])))
    (is (== 0.0 (get-in s3 [:chains :shows timeline-u :items 0 :timeline/start])) "the move is undone")
    (is (true? (get-in s3 [:chains :shows timeline-u :tracks 0 :items 0 :muted?])) "the mute stays")))

(deftest apply-op-single-undo-entry-test
  (let [s0 (timeline-state)
        s1 (pipeline/run-event s0 {:event/type :timeline/apply-op :show-id timeline-u
                    :op {:op :move-clips :clip-ids #{item-id} :delta 2.0}})]
    (is (== 2.0 (get-in s1 [:chains :shows timeline-u :items 0 :timeline/start])))
    (is (= (inc (pipeline/undo-depth s0)) (pipeline/undo-depth s1)))
    (is (= "Move Clip" (history/undo-label (:history s1))))
    (is (== 0.0 (get-in (pipeline/run-event s1 {:event/type :edit/undo}) [:chains :shows timeline-u :items 0 :timeline/start])))))

(deftest transport-events-create-no-undo-test
  (let [s0 (timeline-state)
        s (reduce pipeline/run-event s0 [{:event/type :timeline/play :show-id timeline-u}
                          {:event/type :timeline/seek :show-id timeline-u :beat 2.0}
                          {:event/type :timeline/toggle-play :show-id timeline-u}
                          {:event/type :timeline/stop :show-id timeline-u}
                          {:event/type :timeline/set-ruler-mode :mode :time}])]
    (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s)))
    (is (false? (get-in s [:project :dirty?])))))

(deftest timeline-pref-events-create-no-undo-test
  (let [pref-events [{:event/type :timeline/set-browser-category :category :ilda}
                     {:event/type :ui/set-panel-size :panel :timeline/detail :size 420.0}
                     {:event/type :ui/toggle-panel :place :timeline-cue-editor :slot :left}]]
    (testing "a clean project stays clean, with no undo entry"
      (let [s0 (timeline-state)
            s (reduce pipeline/run-event s0 pref-events)]
        (is (= 420.0 (get-in s [:config :window :panels :timeline/detail :size])))
        (is (= :ilda (get-in s [:ui :timeline-prefs :add-panel :category])))
        (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s)))
        (is (false? (get-in s [:project :dirty?])))))
    (testing "a dirty project stays dirty"
      (let [s0 (pipeline/run-event (timeline-state) {:event/type :timeline/apply-op :show-id timeline-u
                                      :op {:op :move-clips :clip-ids #{item-id} :delta 2.0}})
            s (reduce pipeline/run-event s0 pref-events)]
        (is (true? (get-in s0 [:project :dirty?])))
        (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s)))
        (is (true? (get-in s [:project :dirty?])))))))

(deftest undo-that-grows-a-live-zone-asks-test
  (let [live (-> (test-state)
                 (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :enabled? true
                                              :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
                 (assoc-in [:backend :streaming :running?] true))
        shrunk (pipeline/run-event live {:event/type :projectors/set-safety-coordinate :projector-id :p1 :path [:limit 0] :value -0.3})
        zone #(get-in % [:projectors :p1 :safety :limit])]
    (is (= [-0.3 -0.5 0.5 0.5] (zone shrunk)) "shrinking applied at once")
    (let [asked (pipeline {:event/type :edit/undo :state shrunk})]
      (is (= [-0.3 -0.5 0.5 0.5] (zone (:state asked))) "Undo would grow it, so it asks and changes nothing")
      (is (= "Allow light in a larger area?" (get-in asked [:state :ui :dialogs :confirm :title])))
      (is (= "Undo gives Laser L a larger area while it is on."
             (get-in asked [:state :ui :dialogs :confirm :message])))
      (is (= "Undo" (get-in asked [:state :ui :dialogs :confirm :confirm-label])))
      (testing "a confirmed Undo restores"
        (let [undone (pipeline/run-event (:state asked) {:event/type :ui/confirm
                                          :review-id (get-in asked [:state :ui :dialogs :confirm :safety-review :id])})]
          (is (= [-0.5 -0.5 0.5 0.5] (zone undone)))
          (testing "and Redo, which shrinks it again, doesn't ask"
            (is (= [-0.3 -0.5 0.5 0.5] (zone (pipeline/run-event undone {:event/type :edit/redo}))))))))
    (testing "a laser that isn't outputting just restores"
      (let [off (assoc-in shrunk [:backend :streaming :running?] false)]
        (is (= [-0.5 -0.5 0.5 0.5] (zone (pipeline/run-event off {:event/type :edit/undo}))))))))

(deftest undo-allow-gives-only-what-it-asked-test
  (let [live (-> (test-state)
                 (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :enabled? true
                                              :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
                 (assoc-in [:backend :streaming :running?] true))
        shrunk (pipeline/run-event live {:event/type :projectors/set-safety-coordinate :projector-id :p1 :path [:limit 0] :value -0.3})
        asked (pipeline/run-event shrunk {:event/type :edit/undo})
        id (get-in asked [:ui :dialogs :confirm :safety-review :id])
        allow {:event/type :ui/confirm :review-id id}
        zone #(get-in % [:projectors :p1 :safety :limit])
        question #(get-in % [:ui :dialogs :confirm])
        changed "Safety zone changed; review the edit again"]
    (is (= {:id id :intent {:event/type :edit/undo}
            :zones {:p1 {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}
            :geometries {:p1 (get-in shrunk [:projector-ui :safety-versions :by-id :p1 :geometry])}}
           (:safety-review (question asked))))
    (is (= {:event/type :edit/undo :review-id id :confirmed? true} (:confirm-event (question asked))))
    (testing "a tighter zone while it asks, then the Allow: nothing is undone, and it says so"
      (let [tightened (pipeline/run-event asked {:event/type :projectors/set-safety-coordinate :projector-id :p1 :path [:limit 0] :value -0.2})
            stale (pipeline/run-event tightened allow)]
        (is (= [-0.2 -0.5 0.5 0.5] (zone tightened)) "the tighter zone applies while it asks")
        (is (= [-0.2 -0.5 0.5 0.5] (zone stale)))
        (is (= (pipeline/undo-depth tightened) (pipeline/undo-depth stale)) "no step taken back")
        (is (= {:open? false} (question stale)))
        (is (= changed (get-in stale [:ui :notice :text])))))
    (testing "another edit while it asks: the Allow would take back that one instead, so it takes back none"
      (let [renamed (pipeline/run-event asked {:event/type :projectors/update-settings :projector-id :p1 :updates {:name "Stage L"}})
            stale (pipeline/run-event renamed allow)]
        (is (= ["Stage L" [-0.3 -0.5 0.5 0.5]] [(get-in stale [:projectors :p1 :name]) (zone stale)]))
        (is (= {:open? false} (question stale)))
        (is (= changed (get-in stale [:ui :notice :text])))))
    (testing "a bare :confirmed? is no permission: it asks"
      (let [s (pipeline/run-event shrunk {:event/type :edit/undo :confirmed? true})]
        (is (= [-0.3 -0.5 0.5 0.5] (zone s)))
        (is (true? (:open? (question s))))))
    (testing "Cancel, or the old answer again, takes back nothing"
      (let [cancelled (pipeline/run-event asked {:event/type :ui/close-dialog :dialog-id :confirm :review-id id})]
        (is (= {:open? false} (question cancelled)))
        (is (= cancelled (pipeline/run-event cancelled allow)))
        (is (= cancelled (pipeline/run-event cancelled {:event/type :edit/undo :review-id id :confirmed? true})))))
    (testing "the lock on between the question and the Allow: refused, and the question closed"
      (let [locked (pipeline/run-event (assoc-in asked [:ui :show-lock?] true) allow)]
        (is (= [-0.3 -0.5 0.5 0.5] (zone locked)))
        (is (= {:open? false} (question locked)))
        (is (= "Undo refused" (get-in locked [:ui :show-lock-notice :text])))))
    (testing "nothing changed: its Allow restores"
      (let [undone (pipeline/run-event asked allow)]
        (is (= [-0.5 -0.5 0.5 0.5] (zone undone)))
        (is (= {:open? false} (question undone)))))
    (testing "Redo asks the same way"
      (let [widened (pipeline/run-event (assoc-in live [:backend :streaming :running?] false)
                         {:event/type :projectors/set-safety-coordinate :projector-id :p1 :path [:limit 0] :value -0.8})
            undone (pipeline/run-event widened {:event/type :edit/undo})
            asked-redo (pipeline/run-event (assoc-in undone [:backend :streaming :running?] true) {:event/type :edit/redo})
            redo-id (get-in asked-redo [:ui :dialogs :confirm :safety-review :id])
            tightened (pipeline/run-event asked-redo {:event/type :projectors/set-safety-coordinate :projector-id :p1
                                       :path [:limit 1] :value -0.4})]
        (is (= [-0.5 -0.5 0.5 0.5] (zone asked-redo)) "it asks first")
        (is (= {:event/type :edit/redo} (get-in asked-redo [:ui :dialogs :confirm :safety-review :intent])))
        (is (= [-0.8 -0.5 0.5 0.5] (zone (pipeline/run-event asked-redo {:event/type :ui/confirm :review-id redo-id}))) "its Allow redoes")
        (is (= [-0.5 -0.4 0.5 0.5] (zone (pipeline/run-event tightened {:event/type :ui/confirm :review-id redo-id})))
            "after a change to the zone, nothing")))))

(deftest safety-events-have-undo-labels-test
  (doseq [[event-type label] [[:projectors/set-safety-coordinate "Change Safety Zone"]
                              [:projectors/drag-safety "Change Safety Zone"]
                              [:projectors/reset-safety "Reset Safety Zone"]
                              [:projectors/add-blocked-area "Add Blocked Area"]
                              [:projectors/remove-blocked-area "Remove Blocked Area"]
                              [:projectors/copy-safety "Copy Safety Zone"]]]
    (is (= label (get history-handlers/event-descriptions event-type)) (str event-type))))

(deftest coordinate-edits-are-separate-rig-undo-steps-test
  (let [rig-path (.getPath (java.io.File. (System/getProperty "java.io.tmpdir") "coordinate-edits-test/rig.edn"))
        s0 (-> (clean-state)
               (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :enabled? true
                                            :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
               (assoc-in [:rig-file :path] rig-path)
               history/mark-clean)
        coord (fn [path value] {:event/type :projectors/set-safety-coordinate :projector-id :p1 :path path :value value})
        live #(assoc-in % [:backend :streaming :running?] true)
        zone #(get-in % [:projectors :p1 :safety])
        labels #(mapv :description (get-in % [:history :undo-stack]))
        redo #(get-in % [:history :redo-stack])
        x0 (coord [:limit 0] -0.4)
        y1 (coord [:limit 3] 0.3)
        s1 (pipeline/run-event s0 x0)
        s2 (pipeline/run-event s1 y1)]
    (testing "two edits, two steps"
      (is (= {:limit [-0.4 -0.5 0.5 0.3] :blocked []} (zone s2)))
      (is (= ["Change Safety Zone" "Change Safety Zone"] (labels s2)))
      (is (false? (get-in s2 [:project :dirty?])) "the rig is no unsaved change of the show"))
    (testing "the rig file gets both edits; streaming, the engines aren't rebuilt"
      (let [effects (pipeline (assoc y1 :state (live s1)))]
        (is (= rig-path (get-in effects [:rig/write :path])))
        (is (= {:limit [-0.4 -0.5 0.5 0.3] :blocked []} (get-in effects [:rig/write :doc :projectors :p1 :safety])))
        (is (not (contains? effects :multi-engine/refresh)))))
    (testing "the value it has again: no step"
      (is (= (labels s2) (labels (pipeline/run-event s2 y1)))))
    (let [undone (pipeline/run-event s2 {:event/type :edit/undo})]
      (testing "Undo takes back the second only, and Redo puts it back"
        (is (= {:limit [-0.4 -0.5 0.5 0.5] :blocked []} (zone undone)))
        (is (= ["Change Safety Zone"] (labels undone)))
        (is (= (zone s2) (zone (pipeline/run-event undone {:event/type :edit/redo})))))
      (testing "asking, Cancel, a refused edit, an invalid one and one that changes nothing keep Redo"
        (let [asked (pipeline/run-event (live undone) (coord [:limit 2] 0.75))
              cancelled (pipeline/run-event asked {:event/type :ui/close-dialog :dialog-id :confirm
                                    :review-id (get-in asked [:ui :dialogs :confirm :safety-review :id])})
              refused (pipeline/run-event (assoc-in cancelled [:ui :show-lock?] true) (coord [:limit 2] 0.75))
              same (pipeline/run-event cancelled x0)
              invalid (pipeline/run-event cancelled (coord [:limit 0] 3.0))]
          (is (true? (get-in asked [:ui :dialogs :confirm :open?])))
          (is (= "Larger safety zone refused" (get-in refused [:ui :show-lock-notice :text])))
          (doseq [[label s] [["asked" asked] ["cancelled" cancelled] ["refused" refused] ["the same" same] ["invalid" invalid]]]
            (is (= (redo undone) (redo s)) label)
            (is (= (labels undone) (labels s)) label)
            (is (= (zone undone) (zone s)) label)
            (is (false? (get-in s [:project :dirty?])) label))
          (is (= (zone s2) (zone (pipeline/run-event same {:event/type :edit/redo}))) "Redo still puts the second edit back"))))
    (testing "Reset is one step"
      (let [reset (pipeline/run-event s2 {:event/type :projectors/reset-safety :projector-id :p1})]
        (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (zone reset)))
        (is (= ["Change Safety Zone" "Change Safety Zone" "Reset Safety Zone"] (labels reset)))
        (is (false? (get-in reset [:project :dirty?])))
        (is (= (zone s2) (zone (pipeline/run-event reset {:event/type :edit/undo}))))))))

(deftest shows-transport-creates-no-undo-test
  (let [s0 (timeline-state)
        s (reduce pipeline/run-event s0 [{:event/type :shows/play :show-id timeline-u}
                          {:event/type :shows/seek :show-id timeline-u :beat 2.0}
                          {:event/type :shows/toggle-play}
                          {:event/type :shows/toggle-play}
                          {:event/type :shows/next}
                          {:event/type :shows/previous}
                          {:event/type :shows/stop}])]
    (is (= timeline-u (get-in s [:ui :shows :manual])))
    (is (= (pipeline/undo-depth s0) (pipeline/undo-depth s)))
    (is (false? (get-in s [:project :dirty?])))))

(deftest keep-gesture-open-renews-the-deadline-test
  (let [begun (-> (clean-state) (pipeline/run-event (begin press-g 0)) (pipeline/run-event (member press-g 2.0 0)))
        kept (pipeline/run-event begun {:event/type :history/keep-gesture-open :history/gesture-id press-g :time 50000})]
    (testing "the open press's: its deadline moves to stale-transaction-ms from then, with no undo step and no edit"
      (is (= 50000 (get-in kept [:history :transaction :last-activity])))
      (is (= (+ 50000 history/stale-transaction-ms) (history/transaction-deadline (:history kept))))
      (is (= 0 (pipeline/undo-depth kept)))
      (is (= (size-of begun) (size-of kept)))
      (is (= (get-in begun [:project :dirty?]) (get-in kept [:project :dirty?]))))
    (testing "so its wake-up at the old deadline doesn't seal it"
      (is (= press-g (history/gesture-id (:history (pipeline/run-event kept {:event/type :history/gesture-timeout
                                                                :history/gesture-id press-g :time 60000}))))))
    (testing "another press's changes nothing"
      (is (= begun (pipeline/run-event begun {:event/type :history/keep-gesture-open :history/gesture-id press-h :time 50000}))))))

(defn- sbd-rig-state [running?]
  (-> (test-state)
      (assoc :projectors {:s2 {:name "Stage Left" :host "10.0.0.2" :port 7255 :enabled? true
                               :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}
                          :aud {:name "Truss 2" :host "10.0.0.3" :port 7255 :enabled? true :zone-groups []
                                :exclude-from-all? true :tags #{} :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}}})
      (assoc-in [:backend :streaming :running?] running?)))

(defn- sbd-allow [state]
  {:event/type :ui/confirm :review-id (get-in state [:ui :dialogs :confirm :safety-review :id])})

(deftest undo-that-turns-a-live-laser-on-asks-test
  (let [turned-off (pipeline/run-event (sbd-rig-state true) {:event/type :projectors/set-enabled :projector-id :s2 :enabled? false})
        asked (pipeline/run-event turned-off {:event/type :edit/undo})
        question (get-in asked [:ui :dialogs :confirm])]
    (is (false? (get-in asked [:projectors :s2 :enabled?])) "nothing is undone yet")
    (is (= "Undo Turn Projector On or Off?" (:title question)))
    (is (= "Stage Left turns on, and Stream is on." (:message question)))
    (is (= "Undo" (:confirm-label question)))
    (is (= {:event/type :edit/undo :changes {:starting [:s2] :growing [] :unmarked [] :rejoined [] :audience-growing []}}
           (get-in question [:safety-review :intent])))
    (testing "its Undo restores it"
      (let [undone (pipeline/run-event asked (sbd-allow asked))]
        (is (true? (get-in undone [:projectors :s2 :enabled?])))
        (is (= {:open? false} (get-in undone [:ui :dialogs :confirm])))))
    (testing "a bare :confirmed? is no permission"
      (is (false? (get-in (pipeline/run-event turned-off {:event/type :edit/undo :confirmed? true}) [:projectors :s2 :enabled?]))))
    (testing "Undo of a Remove of a laser that was on asks too"
      (let [removed (pipeline/run-event (sbd-rig-state true) {:event/type :projectors/remove :projector-id :s2})
            asked (pipeline/run-event removed {:event/type :edit/undo})]
        (is (not (contains? (:projectors asked) :s2)))
        (is (= "Undo Remove Projector?" (get-in asked [:ui :dialogs :confirm :title])))))))

(deftest undo-that-unmarks-an-audience-laser-asks-test
  (doseq [running? [false true]]
    (testing (str "streaming " running?)
      (let [marked (pipeline/run-event (sbd-rig-state running?) {:event/type :projectors/set-tag :projector-id :aud
                                                                 :tag :crowd-scanning :on? true})
            asked (pipeline/run-event marked {:event/type :edit/undo})]
        (is (contains? (get-in asked [:projectors :aud :tags]) :crowd-scanning) "nothing is undone yet")
        (is (= "Undo Change Tags?" (get-in asked [:ui :dialogs :confirm :title])))
        (is (= "Truss 2 no longer scans the audience, so vibes may send it All, Left, Right, Odd and Even cues."
               (get-in asked [:ui :dialogs :confirm :message])))
        (is (empty? (get-in (pipeline/run-event asked (sbd-allow asked)) [:projectors :aud :tags])))))))

(deftest undo-that-puts-an-audience-laser-back-in-all-asks-test
  (let [s (assoc-in (sbd-rig-state false) [:projectors :aud :tags] #{:crowd-scanning})
        undo-exclude (-> s
                         (assoc-in [:projectors :aud :exclude-from-all?] false)
                         (pipeline/run-event {:event/type :projectors/set-exclude-from-all :projector-id :aud :exclude? true})
                         (pipeline/run-event {:event/type :edit/undo}))]
    (is (= "Truss 2, which scans the audience, goes back in All." (get-in undo-exclude [:ui :dialogs :confirm :message])))))

(deftest redo-of-a-set-up-asks-nothing-test
  (let [s (-> (sbd-rig-state true)
              (assoc :projectors {})
              (assoc-in [:ui :dialogs :rig-report]
                        {:open? true :mode :set-up :file "friday.zip" :chains {} :pins {}
                         :hardware {:projectors {:n1 {:name "New" :host "10.0.0.9" :enabled? true :zone-groups []}}
                                    :rig {:order [:n1]}}}))
        set-up (pipeline/run-event s {:event/type :rig/set-up-from-show})
        undone (pipeline/run-event set-up {:event/type :edit/undo})
        redone (pipeline/run-event undone {:event/type :edit/redo})]
    (is (false? (get-in set-up [:projectors :n1 :enabled?])) "it comes in off")
    (is (contains? (:projectors redone) :n1) "Redo restores it")
    (is (not (get-in redone [:ui :dialogs :confirm :open?])) "and asks nothing: the laser comes back off")))

(deftest undo-off-the-air-says-what-it-did-test
  (let [turned-off (pipeline/run-event (sbd-rig-state false) {:event/type :projectors/set-enabled :projector-id :s2 :enabled? false})
        undone (pipeline/run-event turned-off {:event/type :edit/undo})
        redone (pipeline/run-event undone {:event/type :edit/redo})]
    (is (true? (get-in undone [:projectors :s2 :enabled?])) "with Stream off, no question")
    (is (not (get-in undone [:ui :dialogs :confirm :open?])))
    (is (= "Undo: Stage Left is on." (get-in undone [:ui :notice :text])))
    (is (= "Redo: Stage Left is off." (get-in redone [:ui :notice :text])))
    (testing "a step that switches no laser says nothing"
      (let [renamed (pipeline/run-event (sbd-rig-state false) {:event/type :projectors/update-settings :projector-id :s2
                                                               :updates {:name "SL"}})]
        (is (nil? (get-in (pipeline/run-event renamed {:event/type :edit/undo}) [:ui :notice])))))))
