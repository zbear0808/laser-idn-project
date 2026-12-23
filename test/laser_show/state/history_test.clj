(ns laser-show.state.history-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.grid :as grid]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.retained :as retained]))

(def item-id #uuid "11111111-1111-1111-1111-111111111111")
(def group-id #uuid "22222222-2222-2222-2222-222222222222")

(def sample-state
  (tg/placed
  {:config {:cue {:trigger-mode :default}
            :preview {:grid-layout [2 2]}
            :osc {:enabled? false :port 9000}}
   :timing {:bpm 120.0
            :tap {:taps [100 600] :bpm 120.0 :last-tap 600}}
   :playback {:playing? true
              :active-cues {(tg/ck 0 0) {:trigger-time 100}}}
   :grid {:selected-cell [0 0]
          :column-targets {}}
   :ui {:active-tab :grid
        :preview {:frame {:points []}}}
   :backend {:streaming {:running? true}}
   :projectors {:proj-1 {:name "Main" :enabled? true}}
   :virtual-projectors {}
   :zone-groups {:all {:id :all :name "All"}}
   :chains {:cue-chains {[0 0] {:items [{:id item-id
                                         :type :preset
                                         :params {:size 1.0}}]}}
            :effect-chains {[1 0] {:active? false
                                   :items [{:id group-id
                                            :type :group
                                            :collapsed? false
                                            :items []}]}}
            :projector-effects {}}
   :history {:undo-stack []
             :redo-stack []
             :transaction nil}}))

(defn- doc [state] (history/extract-document-state state))

(defn- edit-content [state] (tg/assoc-cue-in state [0 0] [:items 0 :params :size] 2.0))

(deftest extract-document-state-test
  (testing "extracts only document fields and ignores runtime data"
    (let [d (doc sample-state)]
      (is (= {:trigger-mode :default} (get-in d [:config :cue])))
      (is (not (contains? (:config d) :osc)) "this machine's settings are none of the document")
      (is (= 120.0 (get-in d [:timing :bpm])))
      (is (= "Main" (get-in d [:projectors :proj-1 :name])))
      (is (= 1 (count (get-in d (tg/cue-path d [0 0] :items)))))
      (is (not (contains? d :playback)))
      (is (not (contains? d :backend)))
      (is (not (contains? d :ui)))
      (is (nil? (get-in d [:timing :tap]))))))

(deftest rig-is-undoable-content-test
  (let [with-rig (assoc sample-state :rig {:order [:proj-1] :middle :split :split-width 0.75})
        edits [#(assoc-in % [:rig :order] [:proj-2 :proj-1])
               #(assoc-in % [:rig :middle] :both)
               #(assoc-in % [:rig :split-width] 0.6)]]
    (is (= {:order [:proj-1] :middle :split :split-width 0.75} (:rig (doc with-rig))) "part of the document")
    (doseq [edit edits]
      (is (false? (history/document-roots-identical? with-rig (edit with-rig))))
      (is (true? (history/undoable-changed? (doc with-rig) (doc (edit with-rig)))) "undoable")
      (is (false? (history/persisted-changed? (doc with-rig) (doc (edit with-rig))))
          "but not an unsaved change: the rig file saves itself"))))

(deftest rig-edit-is-undoable-but-not-unsaved-test
  (let [clean (history/mark-clean sample-state)]
    (doseq [[label edit] [["a projector's setting" #(assoc-in % [:projectors :proj-1 :enabled?] false)]
                          ["a safety zone" #(assoc-in % [:projectors :proj-1 :safety] {:limit [-0.5 -0.5 0.5 0.5] :blocked []})]
                          ["what a laser is in" #(assoc-in % [:projectors :proj-1 :zone-groups] [:graphics])]
                          ["a new projector" #(assoc-in % [:projectors :proj-2] {:name "Two"})]
                          ["a virtual projector" #(assoc-in % [:virtual-projectors :vp] {:parent-projector-id :proj-1})]
                          ["the order" #(assoc-in % [:rig :order] [:proj-1])]]]
      (testing label
        (is (true? (history/undoable-changed? (doc clean) (doc (edit clean)))) "undoable")
        (is (false? (history/persisted-changed? (doc clean) (doc (edit clean)))) "not unsaved")
        (is (false? (history/derive-dirty clean (edit clean))) "a saved show stays saved")))))

(deftest show-edit-is-still-unsaved-test
  (let [clean (history/mark-clean sample-state)]
    (doseq [[label edit] [["a cue" edit-content]
                          ["an effect cell" #(tg/assoc-fx-in % [1 0] [:items] [])]
                          ["a group's definition" #(assoc-in % [:zone-groups :all :name] "Everything")]
                          ["a column's target" #(assoc-in % [:grid :column-targets] {1 :auto/left})]
                          ["a learned control" #(assoc-in % [:config :input :trigger-map] {{:note 1} {:type :trigger-cue}})]]]
      (testing label
        (is (true? (history/undoable-changed? (doc clean) (doc (edit clean)))))
        (is (true? (history/persisted-changed? (doc clean) (doc (edit clean)))))
        (is (true? (history/derive-dirty clean (edit clean))))))
    (testing "a preference: unsaved, not undoable, as before"
      (let [edit #(assoc-in % [:config :preview :grid-layout] [3 3])]
        (is (false? (history/undoable-changed? (doc clean) (doc (edit clean)))))
        (is (true? (history/persisted-changed? (doc clean) (doc (edit clean)))))))
    (testing "a rig edit and a show edit together: unsaved"
      (is (true? (history/derive-dirty clean (-> clean edit-content (assoc-in [:rig :order] [:proj-1]))))))))

(deftest projector-effects-count-as-rig-test
  (let [clean (history/mark-clean sample-state)
        calibrated #(assoc-in % [:chains :projector-effects :proj-1] {:items [{:id item-id :effect-id :rgb-curves}]})]
    (is (true? (history/undoable-changed? (doc clean) (doc (calibrated clean)))) "undoable")
    (is (false? (history/persisted-changed? (doc clean) (doc (calibrated clean)))) "the rig's, so not unsaved")
    (is (true? (history/persisted-changed? (doc clean) (doc (edit-content (calibrated clean)))))
        "the cue chains beside it are still the show's")))

(deftest restore-document-restores-the-rig-test
  (let [before (assoc sample-state :rig {:order [:proj-1] :middle :split :split-width 0.75})
        snapshot (history/make-snapshot {:state before :description "Move Projector"})
        after (assoc before :rig {:order [:proj-2 :proj-1] :middle :both :split-width 0.6})]
    (is (= (:rig before) (:rig (history/restore-document after (:document-state snapshot)))))))

(deftest undoable-changed?-policy-test
  (let [changed? #(history/undoable-changed? (doc sample-state) (doc (% sample-state)))]
    (testing "live and preference changes are not undoable"
      (is (false? (changed? #(assoc-in % [:timing :bpm] 128.0))))
      (is (false? (changed? #(tg/assoc-fx-in % [1 0] [:active?] true))))
      (is (false? (changed? #(tg/assoc-fx-in % [1 0] [:items 0 :collapsed?] true))))
      (is (false? (changed? #(assoc-in % [:config :preview :grid-layout] [3 3]))))
      (is (false? (changed? #(assoc-in % [:config :timecode :offset-ms] 40)))))
    (testing "content changes are undoable"
      (is (true? (changed? edit-content)))
      (is (true? (changed? #(assoc-in % [:projectors :proj-1 :enabled?] false))))
      (is (true? (changed? #(assoc-in % [:config :input :trigger-map] {{:note 1} {:type :trigger-cue}}))))
      (is (true? (changed? #(update-in % [:chains :cue-chains] dissoc (tg/cid 0 0))))))
    (testing "selected keyframe is live once a keyframe modulator exists"
      (let [with-mod (tg/assoc-cue-in sample-state [0 0] [:items 0 :keyframe-modulator] {:enabled? true :selected-keyframe 0 :keyframes []})]
        (is (false? (history/undoable-changed?
                     (doc with-mod)
                     (doc (tg/assoc-cue-in with-mod [0 0] [:items 0 :keyframe-modulator :selected-keyframe] 2)))))
        (is (true? (history/undoable-changed?
                    (doc with-mod)
                    (doc (tg/assoc-cue-in with-mod [0 0] [:items 0 :keyframe-modulator :enabled?] false)))))))))

(deftest persisted-changed?-policy-test
  (let [changed? #(history/persisted-changed? (doc sample-state) (doc (% sample-state)))]
    (is (false? (changed? #(assoc-in % [:timing :bpm] 128.0))) "BPM is live")
    (is (false? (changed? #(tg/assoc-fx-in % [1 0] [:active?] true))) "effect on/off is live")
    (is (true? (changed? #(assoc-in % [:config :preview :grid-layout] [3 3]))) "prefs mark unsaved")
    (is (false? (changed? #(assoc-in % [:config :timecode :source] :ltc))) "the timecode source is this machine's")
    (is (true? (changed? edit-content)))))

(deftest restore-document-keeps-live-and-prefs-test
  (let [snapshot-doc (doc sample-state)
        current (-> sample-state
                    (assoc-in [:timing :bpm] 140.0)
                    (tg/assoc-fx-in [1 0] [:active?] true)
                    (assoc-in [:config :preview :grid-layout] [3 3])
                    edit-content)
        restored (history/restore-document current snapshot-doc)]
    (testing "content is restored"
      (is (= 1.0 (get-in restored (tg/cue-path restored [0 0] :items 0 :params :size)))))
    (testing "live state and prefs are kept"
      (is (= 140.0 (get-in restored [:timing :bpm])))
      (is (true? (get-in restored (tg/fx-path restored [1 0] :active?))))
      (is (= [3 3] (get-in restored [:config :preview :grid-layout]))))
    (testing "runtime state is untouched and dirty is not set"
      (is (= true (get-in restored [:playback :playing?])))
      (is (= true (get-in restored [:backend :streaming :running?])))
      (is (= 600 (get-in restored [:timing :tap :last-tap])))
      (is (nil? (get-in restored [:project :dirty?]))))))

(deftest undo-never-changes-a-machine-setting-test
  (let [osc-on (assoc-in sample-state [:config :osc :enabled?] true)
        snapshot-doc (doc sample-state)
        current (edit-content osc-on)
        restored (history/restore-document current snapshot-doc)]
    (is (= 1.0 (get-in restored (tg/cue-path restored [0 0] :items 0 :params :size))) "the cue edit is undone")
    (is (true? (get-in restored [:config :osc :enabled?])) "OSC stays on")
    (is (= (:osc (:config current)) (:osc (:config restored))) "every machine key as it is now")))

(deftest machine-setting-change-is-not-unsaved-test
  (doseq [[path v] [[[:config :osc :enabled?] true] [[:config :midi :devices] #{"Pad"}] [[:config :djlink :enabled?] true]
                    [[:config :timecode :offset-ms] 40] [[:config :window :width] 1440.0]]]
    (let [edited (assoc-in sample-state path v)]
      (is (false? (history/persisted-changed? (doc sample-state) (doc edited))) (pr-str path))
      (is (false? (boolean (history/undoable-changed? (doc sample-state) (doc edited)))) (pr-str path)))))

(def ^:private balcony {:id :group-balcony :name "Balcony" :description "House" :color "#2468AC"})

(deftest snapshot-carries-only-listed-rig-only-definitions-test
  (let [graphics {:id :graphics :name "Graphics" :color "#9B59B6"}
        rigged (-> sample-state
                   (assoc-in [:zone-groups :graphics] graphics)
                   (assoc-in [:projectors :proj-1 :zone-groups] [:group-balcony :graphics :all :auto/left :group-unknown])
                   (assoc :rig-file {:path nil :status :saved :requested 3 :written 3 :error nil
                                     :group-copy {:group-balcony balcony
                                                  :graphics {:id :graphics :name "Graphics (old)"}
                                                  :group-unused {:id :group-unused :name "Unused"}
                                                  :all {:id :all :name "Everything"}
                                                  :auto/left {:id :auto/left :name "Left"}}}))
        snapshot (history/make-snapshot {:state rigged :description "Remove Projector"})
        removed (-> rigged
                    (update :projectors dissoc :proj-1)
                    (assoc-in [:rig-file :group-copy] {}))
        copy-after (fn [current snapshot] (get-in (history/restore-snapshot current snapshot) [:rig-file :group-copy]))]
    (is (= {:group-balcony balcony} (:rig-only-group-definitions snapshot))
        "a listed group only the rig's copy defines: not the show's Graphics, an unused or derived one, nor the unknown")
    (is (not-any? (set (keys (:document-state snapshot))) [:rig-file :rig-only-group-definitions]) "not in the document")
    (is (not-any? (set (keys (get-in (history/mark-clean rigged) [:project :saved-document]))) [:rig-file :rig-only-group-definitions])
        "nor in the saved baseline")
    (testing "restored: the membership with its definition, the writer's fields as they are now"
      (let [current (update removed :rig-file assoc :status :write-failed :requested 5 :written 4 :error "disk full")
            restored (history/restore-snapshot current snapshot)]
        (is (= [:group-balcony :graphics :all :auto/left :group-unknown] (get-in restored [:projectors :proj-1 :zone-groups])))
        (is (= {:group-balcony balcony :graphics graphics} (get-in restored [:rig-file :group-copy]))
            "the unknown group stays unknown")
        (is (= {:path nil :status :write-failed :requested 5 :written 4 :error "disk full"}
               (dissoc (:rig-file restored) :group-copy)))))
    (testing "a present {}: no definition to bring back, whatever the copy knows now"
      (is (= {:graphics graphics}
             (copy-after (assoc-in removed [:rig-file :group-copy] {:group-balcony balcony})
                         (assoc snapshot :rig-only-group-definitions {})))))
    (testing "the copy keeps its map when it is the same"
      (let [kept (assoc-in rigged [:rig-file :group-copy] {:group-balcony balcony :graphics graphics})]
        (is (identical? (:rig-file kept) (:rig-file (history/restore-snapshot kept snapshot))))))
    (testing "a discovery's backfill in between stays, and the field with it"
      (let [h (history/backfill-history {:undo-stack [snapshot] :redo-stack []}
                                        #(assoc-in % [:projectors :found] {:name "Found" :zone-groups []}))
            restored (history/restore-snapshot removed (peek (:undo-stack h)))]
        (is (= "Found" (get-in restored [:projectors :found :name])))
        (is (= {:group-balcony balcony :graphics graphics} (get-in restored [:rig-file :group-copy])))))))

(deftest restore-document-grafts-live-item-fields-by-id-test
  (let [snapshot-doc (doc sample-state)
        current (-> sample-state
                    (tg/assoc-fx-in [1 0] [:items] [{:id #uuid "33333333-3333-3333-3333-333333333333" :type :effect}
                               {:id group-id :type :group :collapsed? true :items []}]))
        restored (history/restore-document current snapshot-doc)]
    (is (= 1 (count (get-in restored (tg/fx-path restored [1 0] :items)))) "content restored")
    (is (true? (get-in restored (tg/fx-path restored [1 0] :items 0 :collapsed?)))
        "collapse state follows the item by :id")))

(deftest mark-clean-and-derive-dirty-test
  (let [clean (history/mark-clean sample-state)]
    (is (false? (get-in clean [:project :dirty?])))
    (testing "with a baseline, dirty means 'differs from saved'"
      (is (true? (history/derive-dirty clean (edit-content clean))))
      (is (false? (history/derive-dirty clean (assoc-in clean [:timing :bpm] 99.0))))
      (is (true? (history/derive-dirty clean (assoc-in clean [:config :preview :grid-layout] [1 1]))))
      (let [edited (edit-content clean)
            reverted (tg/assoc-cue-in edited [0 0] [:items 0 :params :size] 1.0)]
        (is (false? (history/derive-dirty edited reverted)) "back to the saved content is clean")))
    (testing "without a baseline: already dirty, or changed this event"
      (is (true? (history/derive-dirty sample-state (edit-content sample-state))))
      (is (false? (history/derive-dirty sample-state sample-state)))
      (let [dirty (assoc-in sample-state [:project :dirty?] true)]
        (is (true? (history/derive-dirty dirty dirty)))))))

(deftest push-and-pop-undo-test
  (testing "pushing snapshot clears redo stack and enables undo"
    (let [h0 {:undo-stack [] :redo-stack [{:description "Old Redo"}] :transaction nil}
          s1 (history/make-snapshot {:state sample-state :description "Edit"})
          h1 (history/push-undo-snapshot h0 s1)]
      (is (true? (history/can-undo? h1)))
      (is (false? (history/can-redo? h1)))
      (is (= "Edit" (history/undo-label h1)))
      (is (= 1 (count (:undo-stack h1))))))

  (testing "pop-undo pops from undo, pushes onto redo, and returns snapshot"
    (let [s1 (history/make-snapshot {:state sample-state :description "Edit"})
          h1 (history/push-undo-snapshot {:undo-stack [] :redo-stack []} s1)
          res (history/pop-undo h1 (edit-content sample-state) {:active-tab :grid})]
      (is (some? res))
      (let [{:keys [history snapshot]} res]
        (is (= 0 (count (:undo-stack history))))
        (is (= 1 (count (:redo-stack history))))
        (is (= "Edit" (:description snapshot)))
        (is (= 1.0 (get-in snapshot [:document-state :chains :cue-chains (tg/cid 0 0) :items 0 :params :size])))))))

(deftest coalesce-push-test
  (let [snap #(history/make-snapshot {:state sample-state :description %})
        push (fn [h desc now] (history/push-undo-snapshot h (snap desc) 50 {:coalesce-key [:nudge] :now now}))
        h0 {:undo-stack [] :redo-stack []}]
    (testing "same key within the window merges into one step"
      (let [h (-> h0 (push "a" 1000) (push "b" 1500) (push "c" 2400))]
        (is (= 1 (count (:undo-stack h))))
        (is (= "a" (history/undo-label h)) "keeps the oldest baseline")))
    (testing "a pause longer than the window starts a new step"
      (is (= 2 (count (:undo-stack (-> h0 (push "a" 1000) (push "b" 2500)))))))
    (testing "never merges when redo is not empty"
      (let [h (assoc (push h0 "a" 1000) :redo-stack [(snap "r")])]
        (is (= 2 (count (:undo-stack (push h "b" 1100)))))))
    (testing "no key never merges"
      (is (= 2 (count (:undo-stack (-> h0
                                       (history/push-undo-snapshot (snap "a"))
                                       (history/push-undo-snapshot (snap "b"))))))))))

(deftest a-capped-stack-forgets-the-steps-it-drops-test
  (let [snap #(history/make-snapshot {:state sample-state :description (str %)})
        pushed (reduce #(history/push-undo-snapshot %1 (snap %2) 5) {:undo-stack [] :redo-stack []} (range 40))
        redone (reduce (fn [h i] (:history (history/pop-redo (assoc h :redo-stack [(snap i)]) sample-state nil 5)))
                       pushed
                       (range 40 60))]
    (is (= ["35" "36" "37" "38" "39"] (mapv :description (:undo-stack pushed))))
    (is (= 5 (retained/held (:undo-stack pushed))) "the 35 before them can be collected")
    (is (= ["55" "56" "57" "58" "59"] (mapv :description (:undo-stack redone))))
    (is (= 5 (retained/held (:undo-stack redone))) "Redo's push too")))

(def ^:private press-a #uuid "00000000-0000-0000-0000-0000000016a1")
(def ^:private press-b #uuid "00000000-0000-0000-0000-0000000016b2")

(deftest transaction-lifecycle-test
  (testing "transaction captures baseline on begin, and commits on mouse-up only if changed"
    (let [h0 {:undo-stack [] :redo-stack [] :transaction nil}
          h1 (history/begin-transaction h0 sample-state {:label "Drag Slider" :gesture-id press-a :source-id [:slider :size]})]
      (is (some? (:transaction h1)))
      (is (= "Drag Slider" (get-in h1 [:transaction :label])))
      (is (= press-a (history/gesture-id h1)))
      (let [h-no-change (history/finish-transaction h1 sample-state press-a)]
        (is (nil? (:transaction h-no-change)))
        (is (false? (history/can-undo? h-no-change))))
      (testing "live changes alone don't create a step"
        (is (false? (history/can-undo? (history/finish-transaction h1 (assoc-in sample-state [:timing :bpm] 150.0) press-a)))))
      (let [h-committed (history/finish-transaction h1 (edit-content sample-state) press-a)]
        (is (nil? (:transaction h-committed)))
        (is (true? (history/can-undo? h-committed)))
        (is (= "Drag Slider" (history/undo-label h-committed))))))

  (testing "abort-transaction returns baseline and clears transaction"
    (let [h1 (history/begin-transaction {} sample-state {:label "Drag Slider" :gesture-id press-a :source-id [:slider :size]})
          {:keys [history baseline]} (history/abort-transaction h1 press-a)]
      (is (nil? (:transaction history)))
      (is (some? baseline))))
  (testing "without a press id nothing begins"
    (is (nil? (:transaction (history/begin-transaction {} sample-state {:label "x" :source-id [:slider :size]}))))))

(deftest transaction-source-scoping-test
  (let [h1 (history/begin-transaction {} sample-state {:label "A" :gesture-id press-a :source-id [:slider :a] :now 0})
        edited (edit-content sample-state)]
    (testing "two presses on the same control get two baselines: a new press seals the open one first"
      (let [h2 (history/begin-transaction h1 edited {:label "A" :gesture-id press-b :source-id [:slider :a] :now 10})]
        (is (= "A" (history/undo-label h2)) "the first press's step")
        (is (= press-b (history/gesture-id h2)))
        (is (= (doc edited) (get-in h2 [:transaction :baseline-snapshot :document-state]))
            "the second press's baseline is the document after the first")))
    (testing "the same press again is inert"
      (is (= h1 (history/begin-transaction h1 edited {:label "A" :gesture-id press-a :source-id [:slider :a] :now 99}))))
    (testing "another press's touch, commit or abort does nothing"
      (is (= h1 (history/touch-transaction h1 press-b 500)))
      (is (= h1 (history/finish-transaction h1 edited press-b)))
      (is (= {:history h1 :baseline nil} (history/abort-transaction h1 press-b)))
      (is (= h1 (history/finish-transaction h1 edited nil)) "nor an end with no press"))
    (testing "the open press's touch marks its activity"
      (is (= 500 (get-in (history/touch-transaction h1 press-a 500) [:transaction :last-activity]))))
    (testing "a late end, after its press was sealed, does nothing"
      (let [sealed (history/finish-transaction h1 edited press-a)]
        (is (= sealed (history/finish-transaction sealed edited press-a)))
        (is (= 1 (count (:undo-stack sealed))))))))

(deftest stale-transaction-test
  (let [h (history/begin-transaction {} sample-state {:label "A" :gesture-id press-a :source-id :x :now 0})]
    (is (not (history/stale-transaction? h 1000)))
    (is (not (history/stale-transaction? h (dec history/stale-transaction-ms))))
    (is (history/stale-transaction? h history/stale-transaction-ms) "due at its deadline")
    (is (= history/stale-transaction-ms (history/transaction-deadline h)))
    (testing "activity keeps a long drag fresh"
      (let [touched (history/touch-transaction h press-a 50000)]
        (is (not (history/stale-transaction? touched 100000)))
        (is (= (+ 50000 history/stale-transaction-ms) (history/transaction-deadline touched)))
        (is (history/stale-transaction? touched (+ 50001 history/stale-transaction-ms)))))
    (is (not (history/stale-transaction? {} (inc history/stale-transaction-ms))))))

(deftest restore-effect-active-for-moved-and-new-cells-test
  (let [effect-item {:id #uuid "55555555-5555-5555-5555-555555555555" :effect-id :scale}
        base (tg/with-fx sample-state [1 0] {:active? false :items [effect-item]})
        snapshot-doc (doc base)]
    (testing "a cell moved and switched on stays on after undoing the move"
      (let [current (-> base
                        (grid/move :effects [1 0] [2 0])
                        (tg/assoc-fx-in [2 0] [:active?] true))
            restored (history/restore-document current snapshot-doc)]
        (is (true? (get-in restored (tg/fx-path restored [1 0] :active?))))))
    (testing "a cleared cell comes back switched off"
      (let [on (tg/assoc-fx-in base [1 0] [:active?] true)
            current (tg/without-fx on [1 0])
            restored (history/restore-document current (doc on))]
        (is (false? (get-in restored (tg/fx-path restored [1 0] :active?))))))
    (testing "a cell's on or off alone is no undoable change"
      (is (false? (history/undoable-changed? (doc base) (doc (tg/assoc-fx-in base [1 0] [:active?] true))))))))

(deftest effect-cell-sources-are-where-restore-takes-on-off-test
  (let [x {:id #uuid "55555555-5555-5555-5555-5555555555a1" :effect-id :scale}
        y {:id #uuid "55555555-5555-5555-5555-5555555555b1" :effect-id :hue-shift}
        z {:id #uuid "55555555-5555-5555-5555-5555555555c1" :effect-id :rotation}
        before (tg/set-fxs sample-state {[0 0] {:active? false :items [x]}
                                         [1 0] {:active? false :items [y]}
                                         [2 0] {:active? false :items [z]}})
        snapshot-doc (doc before)
        current (-> before
                    (grid/move :effects [0 0] [3 0])
                    (tg/assoc-fx-in [3 0] [:active?] true)
                    (tg/without-fx [1 0])
                    (tg/assoc-fx-in [2 0] [:items] [y z])
                    (tg/assoc-fx-in [2 0] [:active?] true))]
    (is (= {(tg/fk 0 0) (tg/fk 0 0) (tg/fk 2 0) (tg/fk 2 0)} (history/effect-cell-sources current snapshot-doc))
        "moved or edited: from itself, wherever it is; cleared: none")
    (is (= {(tg/fid 0 0) true (tg/fid 1 0) false (tg/fid 2 0) true}
           (update-vals (get-in (history/restore-document current snapshot-doc) [:chains :effect-chains]) :active?))
        "their on/off is what restore-document grafts")))

(deftest a-cell-a-move-replaced-comes-back-with-its-own-switch-test
  (let [x {:id #uuid "55555555-5555-5555-5555-5555555555a2" :effect-id :scale}
        y {:id #uuid "55555555-5555-5555-5555-5555555555b2" :effect-id :hue-shift}
        before (tg/set-fxs sample-state {[0 0] {:active? true :items [x]} [1 0] {:active? false :items [y]}})
        moved (grid/move before :effects [0 0] [1 0])
        undone (history/restore-document moved (doc before))
        on-at (fn [state slot] (get-in state (tg/fx-path state slot :active?)))]
    (is (= {(tg/fk 0 0) (tg/fk 0 0)} (history/effect-cell-sources moved (doc before)))
        "the moved cell from itself; the replaced one from none")
    (is (= #{(tg/fk 1 0)} (history/replaced-effect-cells moved (doc before))))
    (is (= [true false] [(on-at undone [0 0]) (on-at undone [1 0])])
        "the replaced cell on or off as it was")
    (let [was-on (tg/assoc-fx-in before [1 0] [:active?] true)]
      (is (true? (on-at (history/restore-document (grid/move was-on :effects [0 0] [1 0]) (doc was-on)) [1 0]))
          "on, when it was"))
    (testing "Redo: the moved cell from itself, nothing replaced"
      (is (= {(tg/fk 0 0) (tg/fk 0 0)} (history/effect-cell-sources undone (doc moved))))
      (is (= #{} (history/replaced-effect-cells undone (doc moved)))))
    (testing "a cell cleared and its slot left empty isn't replaced: it comes back off"
      (is (= #{} (history/replaced-effect-cells (tg/without-fx before [1 0]) (doc before)))))
    (testing "a cell edited in place takes its own"
      (let [z {:id #uuid "55555555-5555-5555-5555-5555555555c2" :effect-id :rotation}
            edited (-> before (tg/assoc-fx-in [1 0] [:items] [y z]) (tg/assoc-fx-in [1 0] [:active?] true))]
        (is (= #{} (history/replaced-effect-cells edited (doc before))))
        (is (= (tg/fk 1 0) (get (history/effect-cell-sources edited (doc before)) (tg/fk 1 0))))))))

(deftest snapshot-keeps-who-owns-the-effect-cells-test
  (let [owned (assoc sample-state
                     :vibe-runtime {:current :vibe-2 :entered-at 1000 :fx-on [(tg/fk 0 3)]
                                    :voices {:flash {:fx [(tg/fk 2 3)] :fx-on [(tg/fk 2 3)]}} :held {:flash {:at 1500}}}
                     :trigger-runtime {:activations {{:source :midi :channel 0 :note 40} {:type :trigger-effect :target (tg/fk 4 3)}
                                                     {:source :midi :channel 0 :note 41} {:type :trigger-cue :target (tg/ck 4 3)}}})]
    (is (= {:fx-on [(tg/fk 0 3)] :look [:vibe-2 1000] :flash {:fx [(tg/fk 2 3)] :fx-on [(tg/fk 2 3)] :press 1500}
            :holds {{:source :midi :channel 0 :note 40} (tg/fk 4 3)}}
           (:effect-owners (history/make-snapshot {:state owned :description "Move"}))))
    (is (not (contains? (:document-state (history/make-snapshot {:state owned})) :effect-owners)) "not the document's")
    (is (not (contains? (history/make-snapshot {:state sample-state}) :effect-owners)) "none, nothing owned")
    (testing "during E-STOP the FX set has no look to come back to"
      (is (nil? (:look (:effect-owners (history/make-snapshot {:state (assoc-in owned [:vibe-runtime :estop?] true)}))))))))

(deftest restore-clamps-selected-keyframe-test
  (let [kf (fn [n sel] {:enabled? true :selected-keyframe sel
                        :keyframes (vec (for [i (range n)] {:position (/ i 4.0) :params {}}))})
        with-kf (fn [s m] (tg/assoc-cue-in s [0 0] [:items 0 :keyframe-modulator] m))
        snapshot-doc (doc (with-kf sample-state (kf 2 0)))]
    (testing "when the keyframes changed, the snapshot's own selection is used"
      (let [restored (history/restore-document (with-kf sample-state (kf 4 3)) snapshot-doc)]
        (is (= 0 (get-in restored (tg/cue-path restored [0 0] :items 0 :keyframe-modulator :selected-keyframe))))))
    (testing "an out-of-range selection is clamped"
      (let [restored (history/restore-document (with-kf sample-state (kf 4 3))
                                               (doc (with-kf sample-state (kf 2 5))))]
        (is (= 1 (get-in restored (tg/cue-path restored [0 0] :items 0 :keyframe-modulator :selected-keyframe))))))
    (testing "current selection is kept when the keyframes are unchanged"
      (let [restored (history/restore-document (with-kf sample-state (kf 2 1)) snapshot-doc)]
        (is (= 1 (get-in restored (tg/cue-path restored [0 0] :items 0 :keyframe-modulator :selected-keyframe))))))))

(deftest duplicate-ids-keep-snapshot-live-fields-test
  (let [dup [{:id group-id :type :group :collapsed? true :items []}
             {:id group-id :type :group :collapsed? false :items []}]
        snap (tg/assoc-fx-in sample-state [1 0] [:items] dup)
        current (tg/assoc-fx-in snap [1 0] [:items] (mapv #(assoc % :collapsed? true) dup))
        restored (history/restore-document current (doc snap))]
    (is (= [true false] (mapv :collapsed? (get-in restored (tg/fx-path restored [1 0] :items)))))))

(deftest backfill-history-test
  (let [h (-> {:undo-stack [] :redo-stack []}
              (history/push-undo-snapshot (history/make-snapshot {:state sample-state :description "a"}))
              (assoc :redo-stack [(history/make-snapshot {:state sample-state :description "r"})]))
        add-p #(assoc-in % [:projectors :new] {:name "New"})
        h' (history/backfill-history h add-p)]
    (is (every? #(= "New" (get-in % [:document-state :projectors :new :name]))
                (concat (:undo-stack h') (:redo-stack h'))))
    (is (= "New" (get-in (history/backfill-baseline (history/mark-clean sample-state) add-p)
                         [:project :saved-document :projectors :new :name])))))
(deftest config-vibes-is-undoable-content-test
  (let [s (assoc-in sample-state [:config :vibes] {:order [] :next-id 1 :library {}})
        edited (-> s
                   (assoc-in [:config :vibes :library :vibe-1] {:id :vibe-1 :name "Calm"})
                   (assoc-in [:config :vibes :order] [:vibe-1]))]
    (is (true? (history/undoable-changed? (doc s) (doc edited))))
    (is (true? (history/persisted-changed? (doc s) (doc edited))))
    (is (= (:vibes (:config s)) (:vibes (:config (history/restore-document edited (doc s))))) "undo brings it back")
    (testing "what the engine is doing is not a document root"
      (is (history/document-roots-identical? s (assoc-in s [:vibe-runtime :current] :vibe-1))))))

(deftest column-targets-are-undoable-test
  (testing "a grid column's default target, its one-at-a-time switch and the show's default target are show content"
    (let [clean (history/mark-clean sample-state)]
      (doseq [[label edit] [["a column's default" #(assoc-in % [:grid :column-targets] {2 :auto/left})]
                            ["a one-at-a-time column" #(assoc-in % [:grid :one-at-a-time] #{2})]
                            ["the show default" #(assoc-in % [:config :default-target] :auto/right)]]]
        (testing label
          (is (true? (history/undoable-changed? (doc clean) (doc (edit clean)))) "undoable")
          (is (true? (history/persisted-changed? (doc clean) (doc (edit clean)))) "unsaved")
          (is (true? (history/derive-dirty clean (edit clean))))))
      (testing "the column defaults sit in the document, and undo puts them back"
        (let [edited (assoc-in clean [:grid :column-targets] {2 :auto/left})]
          (is (= {:column-targets {2 :auto/left} :one-at-a-time nil :cues {[0 0] (tg/cid 0 0)} :effects {[1 0] (tg/fid 1 0)}} (:grid (doc edited))))
          (is (= {:column-targets {} :one-at-a-time nil :cues {[0 0] (tg/cid 0 0)} :effects {[1 0] (tg/fid 1 0)}} (:grid (doc clean))) "none is {}")
          (is (= {} (get-in (history/restore-document edited (doc clean)) [:grid :column-targets])))
          (is (= {2 :auto/left} (get-in (history/restore-document clean (doc edited)) [:grid :column-targets])))
          (is (= [0 0] (get-in (history/restore-document edited (doc clean)) [:grid :selected-cell]))
              "the selection isn't the document's")))
      (testing "undo puts the one-at-a-time columns back"
        (let [edited (assoc-in clean [:grid :one-at-a-time] #{2})]
          (is (= #{2} (:one-at-a-time (:grid (doc edited)))))
          (is (nil? (get-in (history/restore-document edited (doc clean)) [:grid :one-at-a-time])))
          (is (= #{2} (get-in (history/restore-document clean (doc edited)) [:grid :one-at-a-time]))))))))

(deftest zone-step-press-is-not-undoable-test
  (testing "the Zone step key's presses are live"
    (let [clean (history/mark-clean sample-state)
          edit (assoc-in clean [:playback :pulses :zone-step] {:id 3})]
      (is (true? (history/document-roots-identical? clean edit)))
      (is (false? (history/derive-dirty clean edit))))))

(def ^:private show-id #uuid "00000000-0000-0000-0000-000000000001")
(def ^:private track-id #uuid "00000000-0000-0000-0000-0000000000f1")
(def ^:private clip-id #uuid "00000000-0000-0000-0000-0000000000c1")

(def ^:private with-show
  (assoc-in sample-state [:chains :shows]
            {show-id {:name "One More Time" :editor-type :timeline
                      :show/info {:artist "Daft Punk"}
                      :tracks [{:id track-id :type :track :name "Track 1" :muted? false}]
                      :items [{:id clip-id :type :preset :preset-id :circle :track-id track-id
                               :timeline/start 0.0 :timeline/duration 16.0}]}}))

(deftest shows-are-undoable-show-content-test
  (doseq [[label edit expected] [["its :show/info" #(assoc-in % [:chains :shows show-id :show/info :album] "Discovery")
                                  [true false true]]
                                 ["a track's :muted?" #(assoc-in % [:chains :shows show-id :tracks 0 :muted?] true)
                                  [false false false]]]]
    (testing label
      (let [[a b] [(doc with-show) (doc (edit with-show))]]
        (is (not= a b) "the documents differ")
        (is (= expected [(history/show-content-changed? a b)
                         (history/rig-content-changed? a b)
                         (history/persisted-changed? a b)])
            "show content?, rig content?, unsaved?"))))
  (testing "a new show, and one removed: show content"
    (is (true? (history/undoable-changed? (doc sample-state) (doc with-show))))
    (is (true? (history/derive-dirty (history/mark-clean sample-state) with-show)))
    (is (true? (history/persisted-changed? (doc with-show) (doc (update-in with-show [:chains :shows] dissoc show-id)))))))

(deftest restore-grafts-show-track-mute-test
  (let [snapshot-doc (doc with-show)
        current (-> with-show
                    (assoc-in [:chains :shows show-id :tracks 0 :muted?] true)
                    (assoc-in [:chains :shows show-id :items 0 :timeline/start] 8.0))
        restored (history/restore-document current snapshot-doc)]
    (is (= 0.0 (get-in restored [:chains :shows show-id :items 0 :timeline/start])) "the move is undone")
    (is (true? (get-in restored [:chains :shows show-id :tracks 0 :muted?])) "the mute stays on")
    (is (= (get-in current [:chains :shows show-id :show/info]) (get-in restored [:chains :shows show-id :show/info])))))

(def ^:private takes-show-id #uuid "44444444-4444-4444-4444-444444444444")
(def ^:private takes-track-id #uuid "55555555-5555-5555-5555-555555555555")

(deftest takes-shown-is-a-live-field-test
  (let [track {:id takes-track-id :type :track :name "HIT"}
        with-show (assoc-in sample-state [:chains :shows takes-show-id] {:editor-type :timeline :tracks [track] :items []})
        path [:chains :shows takes-show-id :tracks 0]
        shown #(assoc-in % (conj path :takes-shown?) true)
        recorded (assoc-in with-show (conj path :takes) [{:id :k1 :name "Take 1" :spans [[0.0 8.0]]}])]
    (is (false? (history/undoable-changed? (doc recorded) (doc (shown recorded)))) "no undo step")
    (is (false? (history/persisted-changed? (doc recorded) (doc (shown recorded)))) "not unsaved")
    (is (true? (history/undoable-changed? (doc with-show) (doc recorded))) "the takes themselves are")
    (let [restored (history/restore-document (shown recorded) (doc with-show))]
      (is (nil? (get-in restored (conj path :takes))) "the pass undone")
      (is (true? (get-in restored (conj path :takes-shown?))) "its lanes stay shown"))))

(def ^:private hr-sid #uuid "00000000-0000-4000-8000-00000000b5e1")
(def ^:private hr-g #uuid "00000000-0000-4000-8000-00000000b5d1")

(defn- hr-size [state v] (tg/assoc-cue-in state [0 0] [:items 0 :params :size] v))

(defn- hr-snap [state label] (history/make-snapshot {:state state :description label :timestamp 1}))

(deftest recording-step-folds-only-the-sessions-press-test
  (let [s0 (hr-size sample-state 1.0)
        s1 (hr-size s0 2.0)
        s2 (hr-size s1 3.0)
        open (fn [tag] (cond-> (history/begin-transaction (:history s0) s0 {:label "Move Clip" :gesture-id hr-g :now 5})
                         tag (assoc-in [:transaction :recording] {:session hr-sid :moves #{[:e :k]}})))]
    (testing "another control's press: sealed as its own step, the Record step from just before the write, the press open from after it"
      (let [h (history/recording-step (open false) (hr-snap s1 "x") s1 s2 "Record Take 1" hr-sid 77)]
        (is (= ["Move Clip" "Record Take 1"] (mapv :description (:undo-stack h))))
        (is (= (doc s0) (:document-state (first (:undo-stack h)))) "the press's half, from its own start")
        (is (= (doc s1) (:document-state (second (:undo-stack h)))) "Undo Record takes back the write alone")
        (is (= hr-g (history/gesture-id h)))
        (is (= (doc s2) (get-in h [:transaction :baseline-snapshot :document-state])) "Escape returns to just after the write")
        (is (= 77 (get-in h [:transaction :baseline-snapshot :timestamp])) "now passed in, no clock read")))
    (testing "the session's press: its moves so far are in the Record step"
      (let [h (history/recording-step (open true) (hr-snap s1 "x") s1 s2 "Record Automation" hr-sid 77)]
        (is (= ["Record Automation"] (mapv :description (:undo-stack h))))
        (is (= (doc s0) (:document-state (first (:undo-stack h)))))))))

(deftest undo-and-redo-keep-a-hand-moves-tag-test
  (let [tag {:session hr-sid :moves #{[:e :k]}}
        s0 (hr-size sample-state 1.0)
        s1 (hr-size s0 2.0)
        h (history/push-undo-snapshot (:history s0) (assoc (hr-snap s0 "Adjust Size") :recording tag))
        {undone :history} (history/pop-undo h s1 nil)
        {redone :history} (history/pop-redo undone s0 nil)]
    (is (= tag (:recording (peek (:redo-stack undone)))) "Undo keeps the tag on the redo step")
    (is (= {:moves #{[:e :k]} :n 1} (:undone undone)) "and says which moves it took back from the recording")
    (is (= tag (:recording (peek (:undo-stack redone)))) "Redo puts it back on the undo step")))

(deftest a-new-press-forgets-the-aborted-one-test
  (let [h (history/begin-transaction (:history sample-state) sample-state {:label "A" :gesture-id hr-g :now 1})
        {aborted :history} (history/abort-transaction h hr-g)
        again (history/begin-transaction aborted sample-state {:label "B" :gesture-id #uuid "00000000-0000-4000-8000-00000000b5d2" :now 2})]
    (is (= hr-g (:aborted-gesture aborted)))
    (is (nil? (:aborted-gesture again)))))
