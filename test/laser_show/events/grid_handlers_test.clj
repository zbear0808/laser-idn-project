(ns laser-show.events.grid-handlers-test
  "Tests for grid event handlers focusing on complex state transitions."
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.events.core :as events]
   [laser-show.state.clipboard :as clipboard]
   [laser-show.state.history :as history]
   [laser-show.state.core :as state]
   [laser-show.subs :as subs]
   [laser-show.events.handlers.grid :as grid]
   [laser-show.state.domains :refer [build-initial-state]]))

(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def sample-state-empty
  "Empty grid state - clear out default cue chains from initial state."
  (assoc-in base-state [:chains :cue-chains] {}))

(def sample-state-with-content
  "State with some cue chains populated."
  (-> base-state
      (assoc-in [:chains :cue-chains [0 0]] {:items [{:preset-id :circle}]})
      (assoc-in [:chains :cue-chains [1 1]] {:items [{:preset-id :wave}]})))

(def sample-state-playing
  "State with active playback."
  (-> base-state
      (assoc-in [:chains :cue-chains [0 0]] {:items [{:preset-id :circle}]})
      (assoc-in [:playback :active-cell] [0 0])
      (assoc-in [:playback :playing?] true)
      (assoc-in [:playback :trigger-time] 1000)))

(deftest handle-grid-move-cell-basic
  (testing "Moving cell with content to empty location"
    (let [event {:event/type :grid/move-cell
                 :from-col 0
                 :from-row 0
                 :to-col 2
                 :to-row 2
                 :state sample-state-with-content}
          result (grid/handle event)]
      (is (nil? (get-in result [:state :chains :cue-chains [0 0]])))
      (is (= [{:preset-id :circle}]
             (get-in result [:state :chains :cue-chains [2 2] :items])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-grid-move-cell-active
  (testing "Moving active cell updates playback reference"
    (let [event {:event/type :grid/move-cell
                 :from-col 0
                 :from-row 0
                 :to-col 3
                 :to-row 3
                 :state sample-state-playing}
          result (grid/handle event)]
      (is (nil? (get-in result [:state :chains :cue-chains [0 0]])))
      (is (some? (get-in result [:state :chains :cue-chains [3 3]])))
      (is (= [3 3] (get-in result [:state :playback :active-cell])))
      (is (true? (get-in result [:state :playback :playing?])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-grid-move-cell-nonexistent
  (testing "Moving from empty cell does nothing"
    (let [event {:event/type :grid/move-cell
                 :from-col 5
                 :from-row 5
                 :to-col 6
                 :to-row 6
                 :state sample-state-empty}
          result (grid/handle event)]
      (is (nil? (get-in result [:state :chains :cue-chains [6 6]])))
      (is (false? (get-in result [:state :project :dirty?]))))))

(deftest handle-grid-move-cell-overwrite
  (testing "Moving cell overwrites destination"
    (let [event {:event/type :grid/move-cell
                 :from-col 0
                 :from-row 0
                 :to-col 1
                 :to-row 1
                 :state sample-state-with-content}
          result (grid/handle event)]
      (is (nil? (get-in result [:state :chains :cue-chains [0 0]])))
      (is (= [{:preset-id :circle}]
             (get-in result [:state :chains :cue-chains [1 1] :items])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-grid-paste-cell-valid
  (testing "Pasting valid cue chain from clipboard"
    (let [clipboard-data {:items [{:preset-id :circle}]}
          state (assoc-in sample-state-empty [:ui :clipboard]
                          {:type :cue-chain :data clipboard-data})
          event {:event/type :grid/paste-cell
                 :col 0
                 :row 0
                 :state state}
          result (grid/handle event)]
      (is (= clipboard-data (get-in result [:state :chains :cue-chains [0 0]])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-grid-paste-cell-wrong-type
  (testing "Pasting non-cue-chain clipboard does nothing"
    (let [state (assoc-in sample-state-empty [:ui :clipboard]
                          {:type :effect-chain :data {:effects []}})
          event {:event/type :grid/paste-cell
                 :col 0
                 :row 0
                 :state state}
          result (grid/handle event)]
      (is (nil? (get-in result [:state :chains :cue-chains [0 0]])))
      (is (false? (get-in result [:state :project :dirty?]))))))

(deftest paste-cell-with-an-empty-slot-asks-for-the-system-clipboard-test
  (testing "With nothing copied in this app, a paste asks the OS clipboard first (D8 A)"
    (let [event {:event/type :grid/paste-cell :col 0 :row 0
                 :state sample-state-empty :time 5 :fx/event :an-action-event}
          result (grid/handle event)]
      (is (= {:clipboard/read {:then {:event/type :grid/paste-cell :col 0 :row 0}}} result))))
  (testing "the read brings a cue: pasted, and the slot keeps it"
    (let [clip {:type :cue-chain :data {:items [{:preset-id :circle}]} :copied-at 1}
          result (grid/handle {:event/type :grid/paste-cell :col 0 :row 0
                               :state sample-state-empty :clipboard/system clip})]
      (is (= {:items [{:preset-id :circle}]} (get-in result [:state :chains :cue-chains [0 0]])))
      (is (= clip (get-in result [:state :ui :clipboard])))))
  (testing "the read brings nothing: the cell stays empty, and a notice says so"
    (let [result (grid/handle {:event/type :grid/paste-cell :col 0 :row 0
                               :state sample-state-empty :clipboard/system nil})]
      (is (nil? (get-in result [:state :chains :cue-chains [0 0]])))
      (is (= "Nothing to paste here" (get-in result [:state :ui :notice :text])))
      (is (false? (get-in result [:state :project :dirty?]))))))

(defn- can-paste-cue?
  [s]
  (fx/sub-ctx (fx/create-context s state/cache-factory) subs/can-paste? :cue-chain))

(deftest paste-refuses-timeline-clip-test
  (let [notice "Timeline shows live in the Shows tab. Paste it there with New Show from Cue."
        cell [1 1]
        start (assoc-in sample-state-with-content [:chains :cue-chains cell] {:items [{:preset-id :wave}]})
        refused? (fn [why before result clip]
                   (let [after (:state result)]
                     (is (= {:items [{:preset-id :wave}]} (get-in after [:chains :cue-chains cell])) (str why ": the cell is unchanged"))
                     (is (identical? (:chains before) (:chains after)) (str why ": no chain changes"))
                     (is (= clip (get-in after [:ui :clipboard])) (str why ": the slot holds the clip"))
                     (is (= notice (get-in after [:ui :notice :text])) why)
                     (is (= :info (get-in after [:ui :notice :level])) why)
                     (is (some? (:dispatch-later result)) (str why ": the notice clears itself"))
                     (is (not (history/undoable-changed? (history/extract-document-state before)
                                                         (history/extract-document-state after)))
                         (str why ": no undo step"))
                     (is (not (history/derive-dirty before after)) (str why ": not unsaved"))
                     (is (false? (can-paste-cue? after)) (str why ": Paste Cue is off"))))]
    (testing "row 1: an empty slot, and OS text from an older build holding a timeline"
      (let [clip (clipboard/<-system-text
                  (pr-str {:type :cue-chain
                           :data {:editor-type :timeline
                                  :tracks [{:id :t1 :type :track}]
                                  :items [{:id #uuid "00000000-0000-0000-0000-0000000000c1"
                                           :type :preset :preset-id :circle :track-id :t1
                                           :timeline/start 0.0 :timeline/duration 4.0}]}
                           :copied-at 1}))
            event {:event/type :grid/paste-cell :col 1 :row 1 :state start}]
        (is (some? clip) "the OS text reads as a clip")
        (is (contains? (grid/handle event) :clipboard/read) "the paste asks the OS clipboard first")
        (refused? "row 1" start (grid/handle (assoc event :clipboard/system clip)) clip)))
    (testing "row 2: the slot holds an inferred timeline (timing keys, no :editor-type)"
      (let [clip {:type :cue-chain
                  :data {:items [{:type :preset :preset-id :circle :timeline/start 0.0}]}
                  :copied-at 1}
            before (assoc-in start [:ui :clipboard] clip)]
        (refused? "row 2" before (grid/handle {:event/type :grid/paste-cell :col 1 :row 1 :state before}) clip)))
    (testing "row 3: an older build's plain cue, read from the OS clipboard, pastes with fresh ids in Z4's form"
      (let [i-id #uuid "00000000-0000-0000-0000-0000000000c2"
            clip (clipboard/<-system-text
                  (pr-str {:type :cue-chain
                           :data {:destination-zone {:zone-group-id :graphics}
                                  :items [{:id i-id :type :preset :preset-id :circle}]}
                           :copied-at 1}))
            before start
            result (grid/handle {:event/type :grid/paste-cell :col 1 :row 1 :state before :clipboard/system clip})
            pasted (get-in result [:state :chains :cue-chains cell])]
        (is (= :circle (get-in pasted [:items 0 :preset-id])))
        (is (not= i-id (get-in pasted [:items 0 :id])) "fresh ids")
        (is (= :graphics (:target pasted)) "an older build's destination zone, converted (clipboard/<-system-text)")
        (is (not (contains? pasted :destination-zone)))
        (is (nil? (get-in result [:state :ui :notice])))
        (is (history/derive-dirty before (:state result)))
        (is (true? (can-paste-cue? (:state result))))))))

(deftest handle-grid-paste-cell-overwrite
  (testing "Pasting over existing cell replaces content"
    (let [clipboard-data {:items [{:preset-id :wave}]}
          state (assoc-in sample-state-with-content [:ui :clipboard]
                          {:type :cue-chain :data clipboard-data})
          event {:event/type :grid/paste-cell
                 :col 0
                 :row 0
                 :state state}
          result (grid/handle event)]
      (is (= clipboard-data (get-in result [:state :chains :cue-chains [0 0]])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-grid-trigger-cell-with-content
  (testing "Clicking cell with content triggers playback and selects cell"
    (let [event {:event/type :grid/trigger-cell
                 :col 0
                 :row 0
                 :state (assoc-in sample-state-empty [:chains :cue-chains [0 0]]
                                  {:items [{:type :preset :preset-id :circle}]})
                 :time 5000}
          result (grid/handle event)]
      (is (= [0 0] (get-in result [:state :playback :active-cell])))
      (is (= [0 0] (get-in result [:state :grid :selected-cell])))
      (is (true? (get-in result [:state :playback :playing?])))
      (is (uuid? (get-in result [:state :playback :active-cues [0 0] :run]))
          "the cue's intent names a new run; the show clock starts it at its next tick"))))

(deftest handle-grid-trigger-cell-empty
  (testing "Clicking empty cell selects it"
    (let [event {:event/type :grid/trigger-cell
                 :col 2
                 :row 2
                 :state sample-state-empty}
          result (grid/handle event)]
      (is (= [2 2] (get-in result [:state :grid :selected-cell])))
      (is (false? (get-in result [:state :playback :playing?])))
      (is (nil? (get-in result [:state :playback :active-cell]))))))

(defn- through-pipeline
  [state event]
  (:state (events/handle-event-pipeline (assoc event :state state :time 0))))

(defn- edit-marks
  [state]
  [(count (get-in state [:history :undo-stack])) (get-in state [:project :dirty?])])

(deftest trigger-cell-plays-the-cue-there-now-test
  (let [A [2 1]
        circle {:id (random-uuid) :type :preset :preset-id :circle :enabled? true :params {} :effects []}
        click {:event/type :grid/trigger-cell :col 2 :row 1}
        playback-of (juxt :active-cues :active-cell :playing? (comp :cue :pulses))
        s0 (assoc-in sample-state-empty [:chains :cue-chains A]
                     {:items [{:id (random-uuid) :type :group :name "Group" :enabled? false :items [circle]}]})
        s1 (through-pipeline s0 click)
        run (get-in s1 [:playback :active-cues A :run])]
    (testing "the cell holds a cue when the click is handled: it plays, under a new run, and pulses (§7 case 2)"
      (is (uuid? run))
      (is (= [{A {:run run}} A true {:id 1}] (playback-of (:playback s1))))
      (is (= A (get-in s1 [:grid :selected-cell])))
      (is (= (edit-marks s0) (edit-marks s1)) "no undo step, and the unsaved flag as it was"))
    (testing "the same click again stops it"
      (let [s2 (through-pipeline s1 click)]
        (is (= [{} nil false {:id 1}] (playback-of (:playback s2))))
        (is (= (edit-marks s0) (edit-marks s2)))))
    (testing "the cell is empty when the click is handled: it only selects the cell, and another cue plays on (§7 case 1)"
      (let [playing (through-pipeline (assoc-in sample-state-empty [:chains :cue-chains [0 0]] {:items [circle]})
                                      {:event/type :grid/trigger-cell :col 0 :row 0})
            s3 (through-pipeline playing click)]
        (is (= A (get-in s3 [:grid :selected-cell])))
        (is (nil? (get-in s3 [:chains :cue-chains A])) "the cue stays gone")
        (is (= (:playback playing) (:playback s3)) "no run, no pulse")
        (is (some? (get-in s3 [:playback :active-cues [0 0]])) "the other cue plays on")
        (is (= (edit-marks playing) (edit-marks s3)) "no undo step, and the unsaved flag as it was")))))

(deftest handle-grid-copy-cell-test
  (testing "Copying cell saves cue-chain to internal clipboard"
    (let [event {:event/type :grid/copy-cell
                 :col 0
                 :row 0
                 :state sample-state-with-content}
          result (grid/handle (assoc event :time 1763650000000))]
      (is (= :cue-chain (get-in result [:state :ui :clipboard :type])))
      (is (= {:items [{:preset-id :circle}]}
             (get-in result [:state :ui :clipboard :data])))
      (is (= 1763650000000 (get-in result [:state :ui :clipboard :copied-at])) "the event's :time")
      (is (= (get-in result [:state :ui :clipboard]) (:clipboard/write result))
          "the OS clipboard gets the same clip, through the effect"))))

(deftest handle-grid-clear-cell-test
  (testing "Clearing cell removes cue-chain from state"
    (let [event {:event/type :grid/clear-cell
                 :col 0
                 :row 0
                 :state sample-state-with-content}
          result (grid/handle event)]
      (is (nil? (get-in result [:state :chains :cue-chains [0 0]])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest set-column-target-test
  (let [set-target #(grid/handle (merge {:event/type :grid/set-column-target :state sample-state-with-content} %))
        targets #(get-in % [:state :grid :column-targets])]
    (is (= {2 :zone/a} (targets (set-target {:col 2 :target :zone/a}))))
    (is (= {2 [:zone/a :zone/b]} (targets (set-target {:col 2 :target [:zone/b :zone/a]}))) "in normal form")
    (let [set (:state (set-target {:col 2 :target :zone/a}))]
      (is (= {} (targets (grid/handle {:event/type :grid/set-column-target :col 2 :target nil :state set})))
          "none: the column has no default, its cues use the show's")
      (is (= {2 :zone/a 0 :graphics} (targets (grid/handle {:event/type :grid/set-column-target :col 0 :target :graphics :state set})))))
    (is (history/derive-dirty sample-state-with-content (:state (set-target {:col 2 :target :zone/a}))))
    (is (= {:state sample-state-with-content} (set-target {})) "no column: nothing")))

(deftest paste-cell-regenerates-ids-test
  (let [i-id #uuid "00000000-0000-0000-0000-0000000000b1"
        e-id #uuid "00000000-0000-0000-0000-0000000000b2"
        cell {:items [{:id i-id :type :preset :preset-id :circle :effects [{:id e-id :effect-id :scale}]}]}
        result (grid/handle {:event/type :grid/paste-cell :col 1 :row 1
                             :state (assoc-in sample-state-empty [:ui :clipboard] {:type :cue-chain :data cell :copied-at 1})})
        pasted (get-in result [:state :chains :cue-chains [1 1]])]
    (is (= :circle (get-in pasted [:items 0 :preset-id])))
    (is (not= i-id (get-in pasted [:items 0 :id])))
    (is (not= e-id (get-in pasted [:items 0 :effects 0 :id])))
    (is (= cell (get-in result [:state :ui :clipboard :data])) "the clip keeps its ids: the next paste gets new ones again")))

(deftest copy-an-empty-cell-copies-nothing-test
  (let [state (assoc-in sample-state-with-content [:ui :clipboard] {:type :cue-chain :data {:items [{:preset-id :wave}]} :copied-at 1})]
    (doseq [[label s] [["no cell" state]
                       ["a cell without items" (assoc-in state [:chains :cue-chains [2 2]] {:items []})]]]
      (is (= {:state s} (grid/handle {:event/type :grid/copy-cell :col 2 :row 2 :state s :time 9}))
          (str label ": the clipboard keeps what it had, and no OS write")))))
