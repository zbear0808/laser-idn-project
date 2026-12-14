(ns laser-show.events.grid-handlers-test
  (:require
   [laser-show.test-support.grid :as tg]
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [clojure.tools.logging.test :as log-test]
   [laser-show.events.core :as events]
   [laser-show.state.clipboard :as clipboard]
   [laser-show.state.persistent :as persistent]
   [laser-show.test-support.pipeline :as pipeline]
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
  (tg/set-cues base-state {}))

(def sample-state-with-content
  "State with some cue chains populated."
  (-> base-state
      (tg/with-cue [0 0] {:items [{:preset-id :circle}]})
      (tg/with-cue [1 1] {:items [{:preset-id :wave}]})))

(def sample-state-playing
  "State with active playback."
  (-> base-state
      (tg/with-cue [0 0] {:items [{:preset-id :circle}]})
      (assoc-in [:playback :active-cell] (tg/ck 0 0))
      (assoc-in [:playback :playing?] true)
      (assoc-in [:playback :trigger-time] 1000)))

(deftest handle-grid-move-cell-test
  (doseq [[why state [fc fr tc tr] moved?]
          [["a cue moves to an empty cell" sample-state-with-content [0 0 2 2] true]
           ["a cue overwrites the cell it moves to" sample-state-with-content [0 0 1 1] true]
           ["the playing cue moves, and playback follows it" sample-state-playing [0 0 3 3] true]
           ["an empty cell moves nothing" sample-state-empty [5 5 6 6] false]]]
    (testing why
      (let [after (:state (grid/handle {:event/type :grid/move-cell :from-col fc :from-row fr :to-col tc :to-row tr :state state}))]
        (is (nil? (get-in after (tg/cue-path after [fc fr]))))
        (is (= (get-in state (tg/cue-path state [fc fr])) (get-in after (tg/cue-path after [tc tr]))))
        (is (= (get-in state [:playback :active-cell]) (get-in after [:playback :active-cell])) "what plays is named by its key, which a move keeps")
        (is (= (get-in state [:playback :playing?]) (get-in after [:playback :playing?])))
        (is (= moved? (boolean (history/derive-dirty state after))))))))

(deftest handle-grid-paste-cell-test
  (doseq [[why state clip pasted]
          [["a copied cue pastes into an empty cell" sample-state-empty
            {:type :cue-chain :data {:items [{:preset-id :circle}]}} {:items [{:preset-id :circle}]}]
           ["a copied cue replaces the cell's cue" sample-state-with-content
            {:type :cue-chain :data {:items [{:preset-id :wave}]}} {:items [{:preset-id :wave}]}]
           ["a copied effect chain pastes nothing" sample-state-empty
            {:type :effect-chain :data {:effects []}} nil]]]
    (testing why
      (let [before (assoc-in state [:ui :clipboard] clip)
            after (:state (grid/handle {:event/type :grid/paste-cell :col 0 :row 0 :state before}))]
        (is (= pasted (get-in after (tg/cue-path after [0 0]))))
        (is (= (some? pasted) (boolean (history/derive-dirty before after))))))))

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
      (is (= {:items [{:preset-id :circle}]} (get-in (:state result) (tg/cue-path (:state result) [0 0]))))
      (is (= clip (get-in result [:state :ui :clipboard])))))
  (testing "the read brings nothing: the cell stays empty, and a notice says so"
    (let [result (grid/handle {:event/type :grid/paste-cell :col 0 :row 0
                               :state sample-state-empty :clipboard/system nil})]
      (is (nil? (get-in (:state result) (tg/cue-path (:state result) [0 0]))))
      (is (= "Nothing to paste here" (get-in result [:state :ui :notice :text])))
      (is (false? (get-in result [:state :project :dirty?]))))))

(defn- can-paste-cue?
  [s]
  (fx/sub-ctx (fx/create-context s state/cache-factory) subs/can-paste? :cue-chain))

(deftest paste-refuses-timeline-clip-test
  (let [notice "Timeline shows live in the Shows tab. Paste it there with New Show from Cue."
        cell [1 1]
        start (tg/with-cue sample-state-with-content cell {:items [{:preset-id :wave}]})
        refused? (fn [why before result clip]
                   (let [after (:state result)]
                     (is (= {:items [{:preset-id :wave}]} (get-in after (tg/cue-path after cell))) (str why ": the cell is unchanged"))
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
    (testing "row 1: an empty slot, and OS text holding a timeline"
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
    (testing "row 3: a plain cue, read from the OS clipboard, pastes with fresh ids"
      (let [i-id #uuid "00000000-0000-0000-0000-0000000000c2"
            clip (clipboard/<-system-text
                  (pr-str {:type :cue-chain
                           :data {:target :graphics
                                  :items [{:id i-id :type :preset :preset-id :circle}]}
                           :copied-at 1}))
            before start
            result (grid/handle {:event/type :grid/paste-cell :col 1 :row 1 :state before :clipboard/system clip})
            pasted (get-in (:state result) (tg/cue-path (:state result) cell))]
        (is (= :circle (get-in pasted [:items 0 :preset-id])))
        (is (not= i-id (get-in pasted [:items 0 :id])) "fresh ids")
        (is (= :graphics (:target pasted)) "with its target")
        (is (nil? (get-in result [:state :ui :notice])))
        (is (history/derive-dirty before (:state result)))
        (is (true? (can-paste-cue? (:state result))))))))

(deftest handle-grid-trigger-cell-with-content
  (testing "Clicking cell with content triggers playback and selects cell"
    (let [event {:event/type :grid/trigger-cell
                 :col 0
                 :row 0
                 :state (tg/with-cue sample-state-empty [0 0] {:items [{:type :preset :preset-id :circle}]})
                 :time 5000}
          result (grid/handle event)]
      (is (= (tg/ck 0 0) (get-in result [:state :playback :active-cell])))
      (is (= [0 0] (get-in result [:state :grid :selected-cell])))
      (is (true? (get-in result [:state :playback :playing?])))
      (is (uuid? (get-in result [:state :playback :active-cues (tg/ck 0 0) :run]))
          "the cue's intent names a new run; the show clock starts it at its next tick"))))

(deftest a-press-logs-nothing-at-info-test
  (log-test/with-log
    (grid/handle {:event/type :grid/trigger-cell
                  :col 0
                  :row 0
                  :state (tg/with-cue sample-state-empty [0 0] {:items [{:type :preset :preset-id :circle}]})
                  :time 5000})
    (is (seq (log-test/the-log)) "the press still logs, at DEBUG")
    (is (not-any? #(#{:info :warn :error :fatal} (:level %)) (log-test/the-log))
        "a show's presses don't fill the INFO log")))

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
        s0 (tg/with-cue sample-state-empty A {:items [{:id (random-uuid) :type :group :name "Group" :enabled? false :items [circle]}]})
        s1 (through-pipeline s0 click)
        K (tg/key-at s0 A)
        run (get-in s1 [:playback :active-cues K :run])]
    (testing "the cell holds a cue when the click is handled: it plays, under a new run, and pulses (§7 case 2)"
      (is (uuid? run))
      (is (= [{K {:run run}} K true {:id 1}] (playback-of (:playback s1))))
      (is (= A (get-in s1 [:grid :selected-cell])))
      (is (= (edit-marks s0) (edit-marks s1)) "no undo step, and the unsaved flag as it was"))
    (testing "the same click again stops it"
      (let [s2 (through-pipeline s1 click)]
        (is (= [{} nil false {:id 1}] (playback-of (:playback s2))))
        (is (= (edit-marks s0) (edit-marks s2)))))
    (testing "the cell is empty when the click is handled: it only selects the cell, and another cue plays on (§7 case 1)"
      (let [playing (through-pipeline (tg/with-cue sample-state-empty [0 0] {:items [circle]})
                                      {:event/type :grid/trigger-cell :col 0 :row 0})
            s3 (through-pipeline playing click)]
        (is (= A (get-in s3 [:grid :selected-cell])))
        (is (nil? (get-in s3 (tg/cue-path s3 A))) "the cue stays gone")
        (is (= (:playback playing) (:playback s3)) "no run, no pulse")
        (is (some? (get-in s3 [:playback :active-cues (tg/ck 0 0)])) "the other cue plays on")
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
      (is (nil? (get-in (:state result) (tg/cue-path (:state result) [0 0]))))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest set-column-target-test
  (let [set-target #(grid/handle (merge {:event/type :grid/set-column-target :state sample-state-with-content} %))
        targets #(get-in % [:state :grid :column-targets])]
    (is (= {2 :auto/left} (targets (set-target {:col 2 :target :auto/left}))))
    (is (= {2 [:auto/left :auto/right]} (targets (set-target {:col 2 :target [:auto/right :auto/left]}))) "in normal form")
    (let [set (:state (set-target {:col 2 :target :auto/left}))]
      (is (= {} (targets (grid/handle {:event/type :grid/set-column-target :col 2 :target nil :state set})))
          "none: the column has no default, its cues use the show's")
      (is (= {2 :auto/left 0 :graphics} (targets (grid/handle {:event/type :grid/set-column-target :col 0 :target :graphics :state set})))))
    (is (history/derive-dirty sample-state-with-content (:state (set-target {:col 2 :target :auto/left}))))
    (is (= {:state sample-state-with-content} (set-target {})) "no column: nothing")))

(deftest paste-cell-regenerates-ids-test
  (let [i-id #uuid "00000000-0000-0000-0000-0000000000b1"
        e-id #uuid "00000000-0000-0000-0000-0000000000b2"
        cell {:items [{:id i-id :type :preset :preset-id :circle :effects [{:id e-id :effect-id :scale}]}]}
        result (grid/handle {:event/type :grid/paste-cell :col 1 :row 1
                             :state (assoc-in sample-state-empty [:ui :clipboard] {:type :cue-chain :data cell :copied-at 1})})
        pasted (get-in (:state result) (tg/cue-path (:state result) [1 1]))]
    (is (= :circle (get-in pasted [:items 0 :preset-id])))
    (is (not= i-id (get-in pasted [:items 0 :id])))
    (is (not= e-id (get-in pasted [:items 0 :effects 0 :id])))
    (is (= cell (get-in result [:state :ui :clipboard :data])) "the clip keeps its ids: the next paste gets new ones again")))

(deftest copy-an-empty-cell-copies-nothing-test
  (let [state (assoc-in sample-state-with-content [:ui :clipboard] {:type :cue-chain :data {:items [{:preset-id :wave}]} :copied-at 1})]
    (doseq [[label s] [["no cell" state]
                       ["a cell without items" (tg/with-cue state [2 2] {:items []})]]]
      (is (= {:state s} (grid/handle {:event/type :grid/copy-cell :col 2 :row 2 :state s :time 9}))
          (str label ": the clipboard keeps what it had, and no OS write")))))

(deftest move-onto-a-filled-cell-deletes-its-cue-test
  (let [pad {:source :midi :channel 0 :note 37}
        before (assoc-in sample-state-with-content [:config :input :trigger-map pad] {:type :trigger-cue :target (tg/ck 1 1)})
        after (:state (grid/handle {:event/type :grid/move-cell :from-col 0 :from-row 0 :to-col 1 :to-row 1 :state before}))]
    (is (= (tg/ck 0 0) (tg/key-at after [1 1])) "the moved cue sits there, under its own id")
    (is (nil? (get-in after [:chains :cue-chains (tg/cid 1 1)])) "the cue that was there is gone")
    (is (= {} (get-in after [:config :input :trigger-map])) "its binding goes with it, and plays nothing")))

(deftest set-size-refuses-to-hide-a-cue-test
  (let [s0 (-> sample-state-with-content
               (assoc-in [:grid :size] [8 4])
               (tg/with-cue [5 3] {:items [{:preset-id :star}]}))
        size (fn [s event] (get-in (:state (grid/handle (assoc event :event/type :grid/set-size :state s))) [:grid :size]))]
    (testing "grown, up to 16×16"
      (is (= [12 4] (size s0 {:cols 12})))
      (is (= [8 16] (size s0 {:rows 16})))
      (is (= [16 16] (size s0 {:cols 16 :rows 16}))))
    (testing "shrunk while every cue still fits"
      (is (= [6 4] (size s0 {:cols 6}))))
    (testing "a shrink that would hide a cue: refused, with a notice naming it, the state as it was"
      (let [result (grid/handle {:event/type :grid/set-size :rows 3 :state s0})]
        (is (= [8 4] (get-in result [:state :grid :size])))
        (is (= (dissoc (:state result) :ui) (dissoc s0 :ui)))
        (is (= "The grid can't shrink to 8×3: D6 would be hidden. Move or clear it first."
               (get-in result [:state :ui :notice :text]))))
      (is (= "The grid can't shrink to 1×1: B2, D6 would be hidden. Move or clear them first."
             (get-in (grid/handle {:event/type :grid/set-size :cols 1 :rows 1 :state s0}) [:state :ui :notice :text]))))
    (testing "a size outside 1…16, or not a whole number: nothing"
      (doseq [bad [{:cols 0} {:rows 17} {:cols 2.5} {:cols nil} {:rows "4"}]]
        (is (identical? s0 (:state (grid/handle (assoc bad :event/type :grid/set-size :state s0)))) (pr-str bad))))
    (testing "the same size: nothing"
      (is (identical? s0 (:state (grid/handle {:event/type :grid/set-size :cols 8 :state s0})))))))

(deftest every-new-cell-gets-an-id-of-its-own-test
  (let [shown (persistent/default-show-state (build-initial-state))
        clip {:type :cue-chain :data {:items [{:id (random-uuid) :type :preset :preset-id :circle}]} :copied-at 1}
        fx-clip {:type :effects-cell :data {:items [{:id (random-uuid) :effect-id :scale :enabled? true}]} :copied-at 1}
        made (reduce pipeline/run-event
                     (-> shown (assoc-in [:ui :clipboard] clip) (tg/set-fxs {}))
                     [{:event/type :cue-chain/open-editor :col 0 :row 2}
                      {:event/type :cue-chain/add-preset :col 0 :row 2 :item-id :circle}
                      {:event/type :ui/close-dialog :dialog-id :cue-chain-editor}
                      {:event/type :grid/paste-cell :col 1 :row 2}
                      {:event/type :grid/paste-cell :col 2 :row 2}
                      {:event/type :grid/copy-cell :col 0 :row 0}
                      {:event/type :grid/paste-cell :col 3 :row 2}
                      {:event/type :vibe/add-master}
                      {:event/type :effects/new-reaction :col 1 :row 1 :kind :punch-size}
                      {:event/type :zone-patterns/new-cell :col 2 :row 1 :style :chase}])
        made (pipeline/run-event (assoc-in made [:ui :clipboard] fx-clip) {:event/type :effects/paste-cell :col 3 :row 1})
        ids (fn [state grid] (vals (get-in state [:grid grid])))
        default-ids (set (ids shown :cues))]
    (is (= 4 (- (count (ids made :cues)) (count default-ids))) "a new cue, two pastes of one clip and a paste of a copied cue")
    (doseq [grid [:cues :effects]
            :let [placed (ids made grid)]]
      (is (apply distinct? placed) (str (name grid) ": no two cells share an id"))
      (is (= (set placed) (set (keys (get-in made [:chains (if (= :cues grid) :cue-chains :effect-chains)]))))
          (str (name grid) ": each id names one chain")))
    (is (= 4 (count (ids made :effects))) "the Master, a reaction, a pattern and a pasted cell")
    (is (not-any? default-ids (remove #(= % (get-in shown [:grid :cues [0 0]])) (map (get-in made [:grid :cues]) [[0 2] [1 2] [2 2] [3 2]])))
        "none takes a default cue's fixed id")))
