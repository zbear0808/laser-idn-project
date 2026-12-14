(ns laser-show.events.menu-handlers-test
  "Tests for menu event handlers, focusing on Edit menu clipboard operations."
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]]
   [laser-show.state.history :as history]
   [laser-show.events.handlers.effects :as effects-handlers]
   [laser-show.events.handlers.grid :as grid]
   [laser-show.events.handlers.menu :as menu]
   [laser-show.timeline.shows :as shows]
   [laser-show.state.domains :refer [build-initial-state]]))

(def base-state
  (build-initial-state))

(def sample-state-with-cues
  (-> base-state
      (assoc-in [:ui :active-tab] :grid)
      (tg/with-cue [0 0] {:items [{:preset-id :circle}]})
      (assoc-in [:grid :selected-cell] [0 0])))

(def sample-state-playing
  (-> base-state
      (assoc-in [:ui :active-tab] :grid)
      (tg/with-cue [0 0] {:items [{:preset-id :circle}]})
      (assoc-in [:grid :selected-cell] nil)
      (assoc-in [:playback :active-cues (tg/ck 0 0)] {:trigger-time 1000})))

(def sample-state-with-effects
  (-> base-state
      (assoc-in [:ui :active-tab] :effects)
      (assoc-in [:chains :effect-chains [0 1]] {:items [{:effect-id :scale}] :active? true})
      (assoc-in [:effects :selected-cell] [0 1])))

(deftest handle-edit-copy-grid-selected-test
  (testing "Edit > Copy on grid tab with selected cell copies cue chain"
    (let [event {:event/type :edit/copy
                 :state sample-state-with-cues}
          result (menu/handle (assoc event :time 77))]
      (is (= :cue-chain (get-in result [:state :ui :clipboard :type])))
      (is (= 77 (get-in result [:state :ui :clipboard :copied-at])) "the co-effect's :time")
      (is (= (get-in result [:state :ui :clipboard]) (:clipboard/write result)))
      (is (= {:items [{:preset-id :circle}]}
             (get-in result [:state :ui :clipboard :data]))))))

(deftest handle-edit-copy-grid-fallback-to-active-cue-test
  (testing "Edit > Copy on grid tab without selected cell falls back to active playing cue"
    (let [event {:event/type :edit/copy
                 :state sample-state-playing}
          result (menu/handle (assoc event :time 77))]
      (is (= :cue-chain (get-in result [:state :ui :clipboard :type])))
      (is (= 77 (get-in result [:state :ui :clipboard :copied-at])) "the co-effect's :time")
      (is (= (get-in result [:state :ui :clipboard]) (:clipboard/write result)))
      (is (= {:items [{:preset-id :circle}]}
             (get-in result [:state :ui :clipboard :data]))))))

(deftest copy-fallback-skips-show-keys-test
  (testing "Edit > Copy's fallback takes the first playing grid cue, never a show's key"
    (let [u #uuid "00000000-0000-0000-0000-0000000005a1"
          state (-> base-state
                    (assoc-in [:ui :active-tab] :grid)
                    (assoc-in [:grid :selected-cell] nil)
                    (tg/with-cue [1 0] {:items [{:preset-id :square}]})
                    (assoc-in [:chains :shows u] {:editor-type :timeline :items []})
                    (assoc-in [:playback :active-cues] (array-map (shows/play-key u) {:run (random-uuid)}
                                                                  (tg/ck 1 0) {:run (random-uuid)})))
          result (menu/handle {:event/type :edit/copy :state state :time 77})]
      (is (= :cue-chain (get-in result [:state :ui :clipboard :type])))
      (is (= {:items [{:preset-id :square}]} (get-in result [:state :ui :clipboard :data]))))))

(deftest handle-edit-copy-effects-test
  (testing "Edit > Copy on effects tab with selected cell copies effects chain"
    (let [event {:event/type :edit/copy
                 :state sample-state-with-effects}
          result (menu/handle (assoc event :time 77))]
      (is (= :effects-cell (get-in result [:state :ui :clipboard :type])))
      (is (= 77 (get-in result [:state :ui :clipboard :copied-at])))
      (is (= (get-in result [:state :ui :clipboard]) (:clipboard/write result)))
      (is (= {:items [{:effect-id :scale}] :active? true}
             (get-in result [:state :ui :clipboard :data]))))))

(deftest handle-edit-paste-grid-test
  (testing "Edit > Paste on grid tab writes clipboard data to selected cell"
    (let [clipboard-data {:items [{:preset-id :star}]}
          state (-> sample-state-with-cues
                    (assoc-in [:grid :selected-cell] [1 1])
                    (assoc-in [:ui :clipboard] {:type :cue-chain :data clipboard-data}))
          event {:event/type :edit/paste
                 :state state}
          result (menu/handle event)]
      (is (= clipboard-data (get-in (:state result) (tg/cue-path (:state result) [1 1]))))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest edit-paste-with-an-empty-slot-asks-for-the-system-clipboard-test
  (testing "Edit > Paste on the grid tab, nothing copied in this app: the cell's paste waits for the OS clipboard"
    (let [state (assoc-in sample-state-with-cues [:grid :selected-cell] [1 1])
          result (menu/handle {:event/type :edit/paste :state state :time 3})]
      (is (= {:clipboard/read {:then {:event/type :grid/paste-cell :col 1 :row 1}}} result))))
  (testing "on the effects tab, the effects cell's paste"
    (let [result (menu/handle {:event/type :edit/paste :state sample-state-with-effects :time 3})]
      (is (= {:clipboard/read {:then {:event/type :effects/paste-cell :col 0 :row 1}}} result)))))

(deftest handle-edit-clear-cell-grid-test
  (testing "Edit > Clear Cell on grid tab clears selected cell"
    (let [event {:event/type :edit/clear-cell
                 :state sample-state-with-cues}
          result (menu/handle event)]
      (is (nil? (get-in (:state result) (tg/cue-path (:state result) [0 0]))))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest edit-copy-on-an-empty-cell-keeps-the-clipboard-test
  (let [clip {:type :cue-chain :data {:items [{:preset-id :star}]} :copied-at 1}
        state (-> sample-state-with-cues
                  (assoc-in [:grid :selected-cell] [5 2])
                  (assoc-in [:ui :clipboard] clip))
        result (menu/handle {:event/type :edit/copy :state state :time 9})]
    (is (= {:state state} result) "nothing copied, nothing written"))
  (testing "a clip of an empty cell (another build's, read from the OS clipboard) never empties a cell"
    (let [state (assoc-in sample-state-with-cues [:ui :clipboard] {:type :cue-chain :data nil :copied-at 1})
          result (menu/handle {:event/type :edit/paste :state state :time 9})]
      (is (= {:items [{:preset-id :circle}]} (get-in (:state result) (tg/cue-path (:state result) [0 0])))))))

(deftest edit-cell-commands-test
  (testing "Edit > Copy, Paste and Clear Cell: the cell event each becomes on each tab, or none"
    (let [state (fn [tab grid-cell effects-cell playing]
                  (-> base-state
                      (assoc-in [:ui :active-tab] tab)
                      (assoc-in [:grid :selected-cell] grid-cell)
                      (assoc-in [:effects :selected-cell] effects-cell)
                      (tg/set-cues (zipmap playing (repeat {:items [{:preset-id :circle}]})))
                      (assoc-in [:playback :active-cues] (zipmap (map tg/k playing) (repeat {:run 1})))))
          sent (fn [op s]
                 (let [calls (atom [])
                       record (fn [event] (swap! calls conj (select-keys event [:event/type :col :row])) {:state (:state event)})
                       result (with-redefs [grid/handle record
                                            effects-handlers/handle record]
                                (menu/handle {:event/type op :state s :time 5}))]
                   (if (seq @calls) @calls result)))]
      (doseq [[op tab grid-cell effects-cell playing expected]
              [[:edit/copy :grid [1 2] [3 4] [[5 6]] [{:event/type :grid/copy-cell :col 1 :row 2}]]
               [:edit/copy :grid nil [3 4] [[5 6]] [{:event/type :grid/copy-cell :col 5 :row 6}]]
               [:edit/copy :grid nil nil [] :none]
               [:edit/copy :effects nil [3 4] [[5 6]] [{:event/type :effects/copy-cell :col 3 :row 4}]]
               [:edit/copy :effects nil nil [[5 6]] :none]
               [:edit/paste :grid [1 2] nil [] [{:event/type :grid/paste-cell :col 1 :row 2}]]
               [:edit/paste :grid nil nil [[5 6]] :none]
               [:edit/paste :effects [1 2] [3 4] [] [{:event/type :effects/paste-cell :col 3 :row 4}]]
               [:edit/clear-cell :grid [1 2] nil [] [{:event/type :grid/clear-cell :col 1 :row 2}]]
               [:edit/clear-cell :grid nil nil [[5 6]] :none]
               [:edit/clear-cell :effects nil [3 4] [] [{:event/type :effects/clear-cell :col 3 :row 4}]]
               [:edit/copy :projectors [1 2] [3 4] [[5 6]] :none]
               [:edit/paste :projectors [1 2] [3 4] [] :none]
               [:edit/clear-cell :projectors [1 2] [3 4] [] :none]]]
        (let [s (state tab grid-cell effects-cell playing)]
          (is (= (if (= :none expected) {:state s} expected) (sent op s))
              (pr-str op tab grid-cell effects-cell playing)))))))

(deftest toggle-preview-hides-and-restores-test
  (let [toggle #(:state (menu/handle {:event/type :view/toggle-preview :state %}))
        unset (update base-state :ui dissoc :preview-visible?)]
    (testing "unset counts as shown: the first toggle hides it"
      (is (false? (get-in (toggle unset) [:ui :preview-visible?]))))
    (testing "and the next one brings it back"
      (is (true? (get-in (toggle (toggle unset)) [:ui :preview-visible?]))))
    (testing "from the shown default"
      (is (false? (get-in (toggle (assoc-in base-state [:ui :preview-visible?] true)) [:ui :preview-visible?]))))
    (testing "the document isn't touched"
      (is (not (history/derive-dirty unset (toggle unset)))))))

(deftest fullscreen-returns-the-window-effect-test
  (testing "off (or unset): on, and the main window is asked to go fullscreen"
    (doseq [state [(update base-state :ui dissoc :fullscreen?)
                   (assoc-in base-state [:ui :fullscreen?] false)]]
      (let [result (menu/handle {:event/type :view/fullscreen :state state})]
        (is (true? (get-in result [:state :ui :fullscreen?])))
        (is (true? (:window/set-fullscreen result))))))
  (testing "on: off"
    (let [result (menu/handle {:event/type :view/fullscreen
                               :state (assoc-in base-state [:ui :fullscreen?] true)})]
      (is (false? (get-in result [:state :ui :fullscreen?])))
      (is (false? (:window/set-fullscreen result))))))

(deftest fullscreen-changed-stores-what-the-window-did-test
  (testing "the window refused, or the OS left fullscreen: the flag follows it"
    (let [result (menu/handle {:event/type :view/fullscreen-changed :fullscreen? false
                               :state (assoc-in base-state [:ui :fullscreen?] true)})]
      (is (= {:state (assoc-in base-state [:ui :fullscreen?] false)} result) "only the flag, no effect")))
  (testing "the OS put it in fullscreen"
    (is (true? (get-in (menu/handle {:event/type :view/fullscreen-changed :fullscreen? true :state base-state})
                       [:state :ui :fullscreen?])))))

(deftest export-and-check-for-updates-are-gone-test
  (testing "nothing handles them: their menu items went with them"
    (is (= {} (menu/handle {:event/type :file/export :state base-state})))
    (is (= {} (menu/handle {:event/type :help/check-updates :state base-state})))))

(deftest laser-safety-opens-the-notice-test
  (let [{:keys [state] :as effects} (menu/handle {:event/type :help/laser-safety :state base-state})]
    (is (= #{:state} (set (keys effects))))
    (is (true? (get-in state [:ui :dialogs :hazard :open?])))
    (is (not (history/derive-dirty base-state state)) "the document isn't touched")))
