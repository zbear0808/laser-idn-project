(ns laser-show.events.list-handlers-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.list :as list-handlers]
            [laser-show.state.clipboard :as clipboard]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]))

(def ^:private cue-items (tg/cue-list 0 0))
(def ^:private cell (tg/fx-list 0 0))

(defn- cell-state
  [ids ui]
  {:chains {:effect-chains {(tg/fid 0 0) {:items (mapv #(hash-map :id % :effect-id :scale :enabled? true) ids)}}}
   :list-ui {cell ui}})

(defn- on-cell
  [state type & {:as more}]
  (list-handlers/handle (merge {:event/type type :list cell :state state} more)))

(defn- items-after
  [{:keys [state]} address]
  (get-in state (chain-helpers/list-items-path state address)))

(defn- selection-after
  [result address]
  (get-in result [:state :list-ui address :selected-ids]))

(deftest select-item-modes-test
  (doseq [[why init event [selected' last']]
          [["no selection yet starts fresh" nil {:item-id :a :mode :single} [#{:a} :a]]
           ["a click replaces the selection" {:selected-ids #{:a :b} :last-selected-id :b} {:item-id :c :mode :single} [#{:c} :c]]
           ["Ctrl+click adds" {:selected-ids #{:a} :last-selected-id :a} {:item-id :b :mode :ctrl} [#{:a :b} :b]]
           ["Ctrl+click on a selected one removes it" {:selected-ids #{:a :b} :last-selected-id :b} {:item-id :b :mode :ctrl} [#{:a} :b]]]]
    (testing why
      (let [after (:state (on-cell (cell-state [:a :b :c] init) :list/select-item event))]
        (is (= [selected' last'] ((juxt :selected-ids :last-selected-id) (get-in after [:list-ui cell]))))))))

(deftest select-item-shift-state-items-range-test
  (let [items [{:id :item-1} {:id :item-2} {:id :item-3} {:id :item-4}
               {:id :item-5} {:id :item-6} {:id :item-7} {:id :item-8}
               {:id :item-9} {:id :item-10} {:id :extra}]
        base-state {:chains {:cue-chains {(tg/cid 0 0) {:items items}}}
                    :list-ui {cue-items {:selected-ids #{:item-10}
                                                :last-selected-id :item-10}}}]
    (testing "Shift+click bottom-to-top resolves range from state items"
      (let [event {:event/type :list/select-item
                   :list cue-items
                   :item-id :item-2
                   :mode :shift
                   :state base-state}
            result (list-handlers/handle event)]
        (is (= #{:item-2 :item-3 :item-4 :item-5 :item-6 :item-7 :item-8 :item-9 :item-10}
               (get-in result [:state :list-ui cue-items :selected-ids])))
        (is (= :item-10 (get-in result [:state :list-ui cue-items :last-selected-id])))))

    (testing "Shift+click top-to-bottom resolves range from state items"
      (let [top-anchor-state (assoc-in base-state [:list-ui cue-items]
                                       {:selected-ids #{:item-1}
                                        :last-selected-id :item-1})
            event {:event/type :list/select-item
                   :list cue-items
                   :item-id :item-5
                   :mode :shift
                   :state top-anchor-state}
            result (list-handlers/handle event)]
        (is (= #{:item-1 :item-2 :item-3 :item-4 :item-5}
               (get-in result [:state :list-ui cue-items :selected-ids])))
        (is (= :item-1 (get-in result [:state :list-ui cue-items :last-selected-id])))))

    (testing "Ctrl+Shift+click unions range with existing selection"
      (let [multi-state (assoc-in base-state [:list-ui cue-items]
                                  {:selected-ids #{:extra :item-10}
                                   :last-selected-id :item-10})
            event {:event/type :list/select-item
                   :list cue-items
                   :item-id :item-8
                   :mode :ctrl-shift
                   :state multi-state}
            result (list-handlers/handle event)]
        (is (= #{:extra :item-8 :item-9 :item-10}
               (get-in result [:state :list-ui cue-items :selected-ids])))
        (is (= :item-10 (get-in result [:state :list-ui cue-items :last-selected-id])))))))

(defn- two-items-state
  [list-ui]
  {:chains {:cue-chains {(tg/cid 0 0) {:items [{:id :a :effects [{:id :e}]} {:id :b} {:id :c}]}
                         (tg/cid 1 0) {:items [{:id :a :effects [{:id :e}]}]}}}
   :list-ui list-ui})

(deftest selecting-a-cues-item-clears-the-effects-selected-under-it-test
  (let [elsewhere {:selected-ids #{:e} :last-selected-id :e}
        state (two-items-state {cue-items {:selected-ids #{:a} :last-selected-id :a}
                                (tg/cue-list 0 0 :a) {:selected-ids #{:e} :last-selected-id :e}
                                (tg/cue-list 1 0 :a) elsewhere})
        selected {cue-items {:selected-ids #{:b} :last-selected-id :b} (tg/cue-list 1 0 :a) elsewhere}]
    (is (= selected (get-in (list-handlers/handle {:event/type :list/select-item :list cue-items :item-id :b :mode :single :state state})
                            [:state :list-ui]))
        "another cue's stay")
    (is (= selected (:list-ui (list-handlers/select-only state cue-items :b))))))

(deftest select-item-for-a-menu-test
  (let [state (two-items-state {cue-items {:selected-ids #{:a :b} :last-selected-id :b}
                                (tg/cue-list 0 0 :a) {:selected-ids #{:e} :last-selected-id :e}})
        for-menu (fn [state item-id]
                   (:state (list-handlers/handle {:event/type :list/select-item :list cue-items :item-id item-id :mode :context :state state})))]
    (testing "on a selected item nothing changes, nor the item effects selected in it"
      (is (identical? state (for-menu state :a))))
    (testing "on another item, it alone, as a click selects it"
      (let [after (for-menu state :c)]
        (is (= {cue-items {:selected-ids #{:c} :last-selected-id :c}} (:list-ui after)))
        (testing "and again, as the menu and then its click ask: the same"
          (is (identical? after (for-menu after :c))))))
    (testing "after a Ctrl-click that added the item, the multi-selection stays"
      (let [added (:state (list-handlers/handle {:event/type :list/select-item :list cue-items :item-id :c :mode :ctrl :state state}))]
        (is (= #{:a :b :c} (get-in (for-menu added :c) [:list-ui cue-items :selected-ids])))))))

(deftest select-all-test
  (is (= {:selected-ids #{:x :y} :last-selected-id :x}
         (get-in (on-cell (cell-state [:x :y] {:selected-ids #{}}) :list/select-all) [:state :list-ui cell]))))

(deftest clear-selection-test
  (is (= {:selected-ids #{} :last-selected-id nil :renaming-id nil}
         (get-in (on-cell (cell-state [:a :b] {:selected-ids #{:a :b} :last-selected-id :b :renaming-id :a}) :list/clear-selection)
                 [:state :list-ui cell]))
      "a rename is cancelled too"))

(deftest drag-lifecycle-test
  (let [base (cell-state [:a :b :c] {:selected-ids #{:a :b} :last-selected-id :b})
        ui (fn [state & ks] (map (get-in state [:list-ui cell]) ks))
        sel-drag (:state (on-cell base :list/start-drag :item-id :a))
        unsel-drag (:state (on-cell base :list/start-drag :item-id :c))
        targeted (:state (on-cell sel-drag :list/update-drop-target :target-id :b :drop-position :before))
        cleared (:state (on-cell targeted :list/clear-drag))]
    (is (= [#{:a :b} #{:a :b}] (ui sel-drag :dragging-ids :selected-ids)))
    (is (= [#{:c} #{:c} :c] (ui unsel-drag :dragging-ids :selected-ids :last-selected-id)))
    (is (= [:b :before] (ui targeted :drop-target-id :drop-position)))
    (is (= [nil nil nil] (ui cleared :dragging-ids :drop-target-id :drop-position)))))

(deftest perform-drop-test
  (let [dragged {:dragging-ids #{:a} :drop-target-id :c :drop-position :before}
        drop-a #(on-cell (cell-state % dragged) :list/perform-drop :dragging-ids #{:a} :target-id :c :drop-position :before)
        dropped (drop-a [:a :b :c])]
    (is (= [:b :a :c] (mapv :id (items-after dropped cell))))
    (is (= "Reorder Items" (:history/description dropped)))
    (doseq [result [dropped (drop-a [])]]
      (is (= [nil nil nil] (map (get-in result [:state :list-ui cell]) [:dragging-ids :drop-target-id :drop-position]))
          "the drag ends, in an empty list too"))))

(deftest rename-lifecycle-test
  (let [started (:state (on-cell (cell-state [:a] {}) :list/start-rename :item-id :a))
        cancelled (:state (on-cell started :list/cancel-rename))]
    (is (= :a (get-in started [:list-ui cell :renaming-id])))
    (is (nil? (get-in cancelled [:list-ui cell :renaming-id])))))

(deftest a-list-without-a-type-copies-and-cuts-nothing-test
  (let [u #uuid "00000000-0000-0000-0000-0000000005b1"
        tracks {:domain :timeline-tracks :entity-key [:show u]}
        state {:chains {:shows {u {:tracks [{:id :t1 :type :track :name "T1"}]}}}
               :list-ui {tracks {:selected-ids #{:t1}}}}]
    (doseq [type [:list/copy-selected :list/cut-selected]]
      (is (= {:state state} (list-handlers/handle {:event/type type :list tracks :state state}))
          "no clip, no OS write, nothing deleted"))))

(deftest paste-effects-into-an-item-effects-list-test
  (let [state {:projectors {:p1 {:name "P1"}}
               :chains {:projector-effects {:p1 {:items [{:id #uuid "00000000-0000-0000-0000-000000000001"
                                                         :effect-id :rgb-curves :enabled? true :params {}}]}}}
               :list-ui {}}
        paste (fn [clip] (list-handlers/handle {:event/type :list/paste-items
                                                :list (tg/laser-list :p1)
                                                :state (assoc-in state [:ui :clipboard] clip)}))
        effects-after #(mapv :effect-id (items-after % (tg/laser-list :p1)))]
    (testing "4b: a clip of a type nothing writes (:effect-chain) pastes nothing"
      (is (= [:rgb-curves] (effects-after (paste {:type :effect-chain :copied-at 1
                                                  :effects [{:effect-id :axis-transform :enabled? true :params {}}]})))))
    (testing "effects copied from another list of effects paste too"
      (is (= [:rgb-curves :corner-pin]
             (effects-after (paste (clipboard/list-clip :item-effects [{:effect-id :corner-pin :enabled? true :params {}}] 1))))))
    (testing "a cue's presets never land in a list of effects"
      (is (= [:rgb-curves] (effects-after (paste (clipboard/list-clip :cue-chain-items [{:type :preset :preset-id :circle :id #uuid "00000000-0000-0000-0000-000000000002"}] 1))))))))

(def ^:private id-a #uuid "00000000-0000-0000-0000-0000000000aa")
(def ^:private id-b #uuid "00000000-0000-0000-0000-0000000000bb")

(defn- cue-state
  [clip]
  {:chains {:cue-chains {(tg/cid 0 0) {:items [{:id id-a :type :preset :preset-id :circle :effects []}
                                        {:id id-b :type :preset :preset-id :square :effects []}]}}}
   :list-ui {cue-items {:selected-ids #{id-a} :last-selected-id id-a}}
   :ui {:clipboard clip}})

(defn- copy-event [state]
  {:event/type :list/copy-selected :list cue-items
   :state state :time 1763650000000})

(defn- paste-event [state & {:as more}]
  (merge {:event/type :list/paste-items :list cue-items
          :state state :time 1763650000001 :fx/event :an-action-event}
         more))

(def ^:private triangle-clip
  {:type :cue-chain-items :copied-at 5
   :items [{:id #uuid "00000000-0000-0000-0000-0000000000cc" :type :preset :preset-id :triangle :effects []}]})

(defn- pasted-presets [result] (mapv :preset-id (items-after result cue-items)))

(deftest copy-selected-writes-the-slot-and-asks-for-an-os-write-test
  (let [result (list-handlers/handle (copy-event (cue-state nil)))
        clip (get-in result [:state :ui :clipboard])]
    (is (= :cue-chain-items (:type clip)))
    (is (= [:circle] (mapv :preset-id (:items clip))))
    (is (not= id-a (:id (first (:items clip)))) "a copy, with its own id")
    (is (= 1763650000000 (:copied-at clip)) ":copied-at is the event's :time")
    (is (= clip (:clipboard/write result)) "the OS clipboard gets the same clip")
    (is (= #{:state :clipboard/write} (set (keys result))))))

(deftest copy-selected-with-nothing-selected-does-nothing-test
  (let [state (assoc-in (cue-state triangle-clip) [:list-ui cue-items :selected-ids] #{})
        result (list-handlers/handle (copy-event state))]
    (is (= {:state state} result) "no clip, no OS write: the slot keeps what it had")))

(deftest paste-with-a-clip-reads-only-the-slot-test
  (let [result (list-handlers/handle (paste-event (cue-state triangle-clip)))]
    (is (not (contains? result :clipboard/read)))
    (is (= [:circle :triangle :square] (pasted-presets result)) "after the selection")
    (is (= "Paste Item(s)" (get-in result [:history/description])))))

(deftest a-selection-of-items-that-are-gone-is-none-test
  (let [gone #uuid "00000000-0000-0000-0000-0000000000dd"
        with-gone (fn [ids] (assoc-in (cue-state triangle-clip) [:list-ui cue-items] {:selected-ids ids :last-selected-id gone}))
        run (fn [type ids] (list-handlers/handle (assoc (paste-event (with-gone ids)) :event/type type)))]
    (is (= [:circle :square :triangle] (pasted-presets (run :list/paste-items #{gone}))) "a paste goes to the end")
    (doseq [type [:list/copy-selected :list/cut-selected :list/delete-selected :list/group-selected]]
      (is (= {:state (with-gone #{gone})} (run type #{gone})) (str type " has nothing to act on")))
    (is (= [[id-a id-b]] (mapv #(mapv :id (:items %)) (items-after (run :list/group-selected #{id-a id-b gone}) cue-items)))
        "a group takes those still there")
    (is (= #{id-a id-b} (get-in (list-handlers/handle (assoc (paste-event (with-gone #{id-a gone})) :event/type :list/select-item :item-id id-b :mode :ctrl))
                                [:state :list-ui cue-items :selected-ids]))
        "and so does a Ctrl+click")))

(deftest paste-with-an-empty-slot-asks-for-the-system-clipboard-test
  (let [event (paste-event (cue-state nil))
        result (list-handlers/handle event)
        then (get-in result [:clipboard/read :then])]
    (is (= #{:clipboard/read} (set (keys result))) "nothing else: no state, no paste yet")
    (is (= (dissoc event :state :time :fx/event) then) "the paste, without its co-effects")
    (is (not-any? #(contains? then %) [:state :time :fx/event]))))

(deftest paste-after-the-read-adopts-and-pastes-test
  (let [result (list-handlers/handle (paste-event (cue-state nil) :clipboard/system triangle-clip))]
    (is (= triangle-clip (get-in result [:state :ui :clipboard])) "the slot takes the read clip")
    (is (= [:circle :triangle :square] (pasted-presets result)))
    (is (not (contains? result :clipboard/read)) "one read, never two")))

(deftest paste-after-a-read-that-found-nothing-says-so-test
  (doseq [found [nil {:type :effects-cell :data {:items []} :copied-at 1}]]
    (let [result (list-handlers/handle (paste-event (cue-state nil) :clipboard/system found))]
      (is (= [:circle :square] (pasted-presets result)) "nothing pasted")
      (is (= "Nothing to paste here" (get-in result [:state :ui :notice :text])))
      (is (= :ui/clear-notice (get-in result [:dispatch-later :event :event/type])))
      (is (= found (get-in result [:state :ui :clipboard])) "a clip read is kept, even one this list doesn't take"))))

(deftest paste-keeps-a-clip-copied-during-the-read-test
  (let [mine {:type :cue-chain-items :copied-at 9
              :items [{:id #uuid "00000000-0000-0000-0000-0000000000dd" :type :preset :preset-id :star :effects []}]}
        result (list-handlers/handle (paste-event (cue-state mine) :clipboard/system triangle-clip))]
    (is (= mine (get-in result [:state :ui :clipboard])) "the copy made meanwhile wins")
    (is (= [:circle :star :square] (pasted-presets result)))))

(deftest a-late-edit-of-a-list-that-is-gone-writes-nothing-test
  (doseq [[address place clear clip]
          [[cue-items #(tg/with-cue % [0 0] {:items []}) {:event/type :grid/clear-cell :col 0 :row 0} triangle-clip]
           [cell #(tg/with-fx % [0 0] {:items []}) {:event/type :effects/clear-cell :col 0 :row 0}
            {:type :item-effects :copied-at 5 :effects [{:effect-id :scale :enabled? true :params {}}]}]
           [(tg/laser-list :p1) #(assoc-in % [:projectors :p1] {:name "P1"}) {:event/type :projectors/remove :projector-id :p1}
            {:type :item-effects :copied-at 5 :effects [{:effect-id :rgb-curves :enabled? true :params {}}]}]]]
    (testing address
      (let [there (place (domains/build-initial-state))
            asked (pipeline/event-effects there {:event/type :list/paste-items :list address})
            back (assoc (get-in asked [:clipboard/read :then]) :clipboard/system clip)
            gone (pipeline/run-event there clear)]
        (is (= 1 (count (items-after {:state (pipeline/run-event there back)} address)))
            "there and empty, a laser with no calibration yet too, it takes the paste")
        (is (= {} (pipeline/event-effects gone back)) "cleared meanwhile, no chain is made for it"))))
  (testing "a show's tracks, dropped after it was deleted"
    (is (= {} (list-handlers/handle {:event/type :list/perform-drop :list {:domain :timeline-tracks :entity-key [:show (random-uuid)]}
                                     :dragging-ids #{:t1} :target-id :root-end :drop-position :append
                                     :state (domains/build-initial-state)})))))

(deftest paste-of-a-clip-this-list-does-not-take-does-nothing-test
  (let [state (cue-state {:type :item-effects :copied-at 1 :effects [{:effect-id :scale :params {}}]})]
    (is (= {:state state} (list-handlers/handle (paste-event state))) "no read, no notice, no paste")))

(def ^:private fx-id #uuid "00000000-0000-0000-0000-0000000000ee")

(defn- lists-state
  [clip]
  (-> (cue-state clip)
      (tg/assoc-cue-in [0 0] [:items 0 :effects] [{:id fx-id :effect-id :scale :enabled? true :params {}}])
      (tg/with-fx [0 0] {:items [{:id #uuid "00000000-0000-0000-0000-0000000000ef"
                                                         :effect-id :rotate :enabled? true :params {}}]
                                                :active? true})
      (assoc-in [:list-ui (tg/cue-list 0 0 id-a)] {:selected-ids #{fx-id} :last-selected-id fx-id})))

(def ^:private a-effects (tg/cue-list 0 0 id-a))

(def ^:private item-fx-paste {:event/type :list/paste-items :list a-effects})
(def ^:private fx-chain-paste {:event/type :list/paste-items :list cell})

(defn- copied
  [state address]
  (get-in (list-handlers/handle {:event/type :list/copy-selected :list address :state state}) [:state :ui :clipboard]))

(deftest copy-takes-its-type-from-the-list-test
  (let [s (lists-state nil)]
    (is (= :cue-chain-items (:type (copied s cue-items))))
    (let [clip (copied s a-effects)]
      (is (= :item-effects (:type clip)))
      (is (= [:scale] (mapv :effect-id (:effects clip)))))))

(deftest paste-refuses-another-lists-kind-test
  (let [cue-items (list-handlers/handle (copy-event (lists-state nil)))
        clip (get-in cue-items [:state :ui :clipboard])]
    (doseq [paste [item-fx-paste fx-chain-paste]]
      (let [s (lists-state clip)]
        (is (= {:state s} (list-handlers/handle (assoc paste :state s)))
            (str "cue items into " (:list paste) ": no paste, no read"))))
    (let [s (lists-state nil)
          fx-clip (copied s a-effects)
          s (assoc-in s [:ui :clipboard] fx-clip)]
      (is (= {:state s} (list-handlers/handle (paste-event s))) "effects into the cue list: nothing"))))

(deftest paste-between-effect-lists-test
  (let [s (lists-state nil)
        fx-clip (copied s a-effects)
        result (list-handlers/handle (assoc fx-chain-paste :state (assoc-in s [:ui :clipboard] fx-clip)))]
    (is (= [:rotate :scale] (mapv :effect-id (items-after result cell)))
        "an item's effect pastes into the effects grid's chain")))

(deftest paste-a-copied-cell-into-a-cue-list-test
  (let [cell {:items [{:id #uuid "00000000-0000-0000-0000-0000000000c1" :type :preset :preset-id :triangle :effects []}
                      {:id #uuid "00000000-0000-0000-0000-0000000000c2" :type :group :name "G"
                       :items [{:id #uuid "00000000-0000-0000-0000-0000000000c3" :type :preset :preset-id :star :effects []}]}]}
        result (list-handlers/handle (paste-event (cue-state {:type :cue-chain :data cell :copied-at 3})))
        pasted (items-after result cue-items)]
    (is (= [:circle :triangle nil :square] (mapv :preset-id pasted)) "the cell's items, after the selection")
    (is (= :star (get-in pasted [2 :items 0 :preset-id])) "a group comes with its items")
    (is (not-any? (set (map :id (:items cell))) (map :id pasted)) "with ids of their own")
    (is (= "Paste Item(s)" (get-in result [:history/description])))))

(deftest paste-a-copied-effects-cell-into-an-effect-list-test
  (let [cell {:items [{:id #uuid "00000000-0000-0000-0000-0000000000d1" :effect-id :hue-shift :enabled? true :params {}}]
              :active? true}]
    (doseq [paste [item-fx-paste fx-chain-paste]]
      (let [result (list-handlers/handle (assoc paste :state (lists-state {:type :effects-cell :data cell :copied-at 4})))
            pasted (items-after result (:list paste))]
        (is (= :hue-shift (:effect-id (last pasted))) (str "the cell's effects into " (:list paste)))
        (is (not= (:id (first (:items cell))) (:id (last pasted))) "with an id of its own")))))

(deftest paste-a-timeline-cell-into-a-list-does-nothing-test
  (let [cell {:editor-type :timeline :tracks [{:id #uuid "00000000-0000-0000-0000-0000000000a1" :type :track}]
              :items [{:id #uuid "00000000-0000-0000-0000-0000000000a2" :type :preset :preset-id :circle
                       :track-id #uuid "00000000-0000-0000-0000-0000000000a1" :timeline/start 0.0 :timeline/duration 4.0}]}
        state (cue-state {:type :cue-chain :data cell :copied-at 3})]
    (is (= {:state state} (list-handlers/handle (paste-event state))) "a timeline's clips aren't a cue list's items")
    (testing "and an effects cell's effects never land in a cue list, nor a cue cell's items in an effect list"
      (let [s (cue-state {:type :effects-cell :data {:items [{:id fx-id :effect-id :scale}]} :copied-at 1})]
        (is (= {:state s} (list-handlers/handle (paste-event s)))))
      (let [s (lists-state {:type :cue-chain :data {:items [{:id id-a :type :preset :preset-id :circle}]} :copied-at 1})]
        (is (= {:state s} (list-handlers/handle (assoc fx-chain-paste :state s))))))))

(deftest pasted-cue-items-lose-timeline-timing-test
  (let [i-id #uuid "00000000-0000-0000-0000-0000000000a3"
        t-id #uuid "00000000-0000-0000-0000-0000000000a4"
        clip {:type :cue-chain-items :copied-at 1
              :items [{:id i-id :type :preset :preset-id :circle :effects []
                       :track-id t-id :timeline/start 4.0 :timeline/duration 2.0}]}
        s0 (-> (domains/build-initial-state)
               (merge (select-keys (cue-state clip) [:list-ui]))
               (tg/with-cue [0 0] (get-in (cue-state nil) (tg/cue-path (cue-state nil) [0 0])))
               (assoc-in [:ui :clipboard] clip))
        s1 (:state (events/handle-event-pipeline (paste-event s0)))
        cell (get-in s1 (tg/cue-path s1 [0 0]))
        pasted (get-in cell [:items 1])]
    (is (= [:circle :circle :square] (mapv :preset-id (:items cell))) "pasted after the selection")
    (is (not= i-id (:id pasted)) "with an id of its own")
    (is (not-any? #(contains? pasted %) [:track-id :timeline/start :timeline/duration])
        "without its timeline timing")
    (is (not (cue-chains/timeline-cue? cell)) "[0 0] stays a plain cue")
    (is (= clip (get-in s1 [:ui :clipboard])) "the clip keeps its timing")))

(deftest paste-regenerates-ids-at-every-depth-test
  (let [e-id #uuid "00000000-0000-0000-0000-0000000000e1"
        g-id #uuid "00000000-0000-0000-0000-0000000000e2"
        p-id #uuid "00000000-0000-0000-0000-0000000000e3"
        clip {:type :cue-chain-items :copied-at 1
              :items [{:id g-id :type :group :name "G"
                       :items [{:id p-id :type :preset :preset-id :star
                                :effects [{:id e-id :effect-id :scale :params {}}]}]}]}
        pasted (get (items-after (list-handlers/handle (paste-event (cue-state clip))) cue-items) 1)]
    (is (= :star (get-in pasted [:items 0 :preset-id])))
    (is (not-any? #{g-id p-id e-id} [(:id pasted) (get-in pasted [:items 0 :id]) (get-in pasted [:items 0 :effects 0 :id])])
        "the group, its preset and the preset's effect all get new ids")))

(defn- cut-event [state]
  {:event/type :list/cut-selected :list cue-items :state state :time 1763650000002})

(deftest cut-selected-is-one-state-update-test
  (let [state (cue-state triangle-clip)
        result (list-handlers/handle (cut-event state))
        clip (get-in result [:state :ui :clipboard])]
    (is (= #{:state :clipboard/write :history/description} (set (keys result))))
    (is (= [:circle] (mapv :preset-id (:items clip))))
    (is (= 1763650000002 (:copied-at clip)))
    (is (= clip (:clipboard/write result)) "and on its way to the OS clipboard")
    (is (= {:selected-ids #{} :last-selected-id nil :renaming-id nil} (get-in result [:state :list-ui cue-items])))
    (is (= [:square] (pasted-presets result)))))

(deftest cut-with-nothing-selected-does-nothing-test
  (let [state (assoc-in (cue-state triangle-clip) [:list-ui cue-items :selected-ids] #{})]
    (is (= {:state state} (list-handlers/handle (cut-event state))))))

(def ^:private fx-1 {:id #uuid "00000000-0000-0000-0000-0000000014e1" :effect-id :scale :enabled? true :params {}})
(def ^:private fx-2 {:id #uuid "00000000-0000-0000-0000-0000000014e2" :effect-id :rotation :enabled? true :params {}})
(def ^:private fx-3 {:id #uuid "00000000-0000-0000-0000-0000000014e3" :effect-id :intensity :enabled? true :params {}})

(defn- owned-state
  [clip]
  {:chains {:cue-chains {(tg/cid 0 0) {:items [{:id id-b :type :preset :preset-id :square :effects [fx-3]}
                                        {:id id-a :type :preset :preset-id :circle :effects [fx-1 fx-2]}]}}}
   :list-ui {a-effects {:selected-ids #{(:id fx-1)} :last-selected-id (:id fx-1)}}
   :ui {:clipboard clip}})

(defn- a-effects-event
  [type state & {:as more}]
  (merge {:event/type type :list a-effects :state state :time 1763650000003} more))

(deftest an-item-effects-list-acts-on-its-own-item-test
  (let [s (owned-state nil)]
    (testing "its changes are A's effects, where A is now; B's stay"
      (doseq [[event effects] [[(a-effects-event :list/delete-selected s) [fx-2]]
                               [(a-effects-event :list/perform-drop s :dragging-ids #{(:id fx-1)} :target-id (:id fx-2) :drop-position :after)
                                [fx-2 fx-1]]
                               [(a-effects-event :list/set-enabled s :item-id (:id fx-2) :enabled? false)
                                [fx-1 (assoc fx-2 :enabled? false)]]]]
        (is (= [[fx-3] effects] (mapv :effects (items-after (list-handlers/handle event) cue-items))) (str (:event/type event)))))
    (testing "its selection ranges over A's effects"
      (is (= #{(:id fx-1) (:id fx-2)}
             (selection-after (list-handlers/handle (a-effects-event :list/select-all s)) a-effects)))
      (is (= #{(:id fx-1) (:id fx-2)}
             (selection-after (list-handlers/handle (a-effects-event :list/select-item s :item-id (:id fx-2) :mode :shift)) a-effects))))
    (testing "its copy is A's effect; its paste goes after it, in A's"
      (is (= [:scale] (mapv :effect-id (get-in (list-handlers/handle (a-effects-event :list/copy-selected s))
                                               [:state :ui :clipboard :effects]))))
      (let [clip (clipboard/list-clip :item-effects [fx-3] 1)
            pasted (items-after (list-handlers/handle (a-effects-event :list/paste-items (owned-state clip))) a-effects)]
        (is (= [:scale :intensity :rotation] (mapv :effect-id pasted)))))
    (testing "a paste that waits for the OS clipboard pastes into A where A is when it goes on"
      (let [then (get-in (list-handlers/handle (a-effects-event :list/paste-items s)) [:clipboard/read :then])
            moved-back (tg/update-cue-in s [0 0] [:items] (comp vec reverse))
            clip (clipboard/list-clip :item-effects [fx-3] 1)
            result (list-handlers/handle (assoc then :state moved-back :clipboard/system clip))]
        (is (some? then))
        (is (= [:scale :intensity :rotation] (mapv :effect-id (items-after result a-effects))))))
    (testing "once A is gone (B in its place): nothing ({})"
      (let [gone (tg/update-cue-in s [0 0] [:items] (comp vec butlast))
            clip-state (assoc-in gone [:ui :clipboard] (clipboard/list-clip :item-effects [fx-3] 1))]
        (doseq [event [(a-effects-event :list/delete-selected gone)
                       (a-effects-event :list/cut-selected gone)
                       (a-effects-event :list/perform-drop gone :dragging-ids #{(:id fx-1)} :target-id (:id fx-2)
                                        :drop-position :after)
                       (a-effects-event :list/start-drag gone :item-id (:id fx-1))
                       (a-effects-event :list/set-enabled gone :item-id (:id fx-1) :enabled? false)
                       (a-effects-event :list/commit-rename gone :item-id (:id fx-1) :new-name "x")
                       (a-effects-event :list/group-selected gone)
                       (a-effects-event :list/create-empty-group gone)
                       (a-effects-event :list/select-all gone)
                       (a-effects-event :list/copy-selected gone)
                       (a-effects-event :list/paste-items clip-state)]]
          (is (= {} (list-handlers/handle event)) (str (:event/type event))))))))
