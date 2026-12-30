(ns laser-show.events.zone-groups-handlers-test
  "Zone group CRUD operations, selection, and the editor dialog. Zone
   groups reference projectors."
  (:require
   [laser-show.test-support.grid :as tg]
   [clojure.test :refer [deftest is testing]] 
   [laser-show.state.history :as history]
   [laser-show.events.handlers.zone-groups :as zone-groups]
   [laser-show.state.domains :refer [build-initial-state]]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.ui :as ui-handlers]
   [laser-show.routing.refs :as refs]
   [laser-show.common.util :as u]
   [laser-show.test-support.pipeline :as pipeline]))

(def test-projector-id :proj-1)

(def base-state
  "Base state with default zone groups and a test projector."
  (-> (build-initial-state)
      (assoc-in [:projectors test-projector-id]
                {:name "Test Projector"
                 :host "192.168.1.10"
                 :port 7255
                 :enabled? true
                 :zone-groups [:left]
                 :tags #{}
                 :corner-pin {:tl-x -1.0 :tl-y 1.0
                              :tr-x 1.0 :tr-y 1.0
                              :bl-x -1.0 :bl-y -1.0
                              :br-x 1.0 :br-y -1.0}})))

(defn- editor-with
  [state fields]
  (update-in state [:ui :dialogs :zone-group-editor] merge {:open? true} fields))

(defn- added
  [state fields]
  (editor-with (:state (zone-groups/handle {:event/type :zone-groups/add :state state})) fields))

(deftest handle-zone-groups-select-test
  (testing "Selecting a zone group sets selected-group and clears projector selection"
    (let [state-with-projector (assoc-in base-state [:projector-ui :active-projector] test-projector-id)
          event {:event/type :zone-groups/select
                 :group-id :left
                 :state state-with-projector}
          result (zone-groups/handle event)]
      (is (= :left (get-in result [:state :zone-group-ui :selected-group])))
      (is (nil? (get-in result [:state :projector-ui :active-projector])))
      (is (nil? (get-in result [:state :projector-ui :active-virtual-projector]))))))

(deftest show-opens-the-group-in-its-tab-test
  (let [selected (assoc-in base-state [:projector-ui :active-projector] test-projector-id)
        state (:state (zone-groups/handle {:event/type :zone-groups/show :group-id :auto/left :state selected}))]
    (is (= :auto/left (get-in state [:zone-group-ui :selected-group])) "All and the automatic groups too")
    (is (= :zones (get-in state [:ui :active-tab])))
    (is (= test-projector-id (get-in state [:projector-ui :active-projector])) "the card stays selected"))
  (is (some? (:state (zone-groups/handle {:event/type :zone-groups/show :state base-state}))) "called bare"))

(deftest handle-zone-groups-add-test
  (testing "Add opens zone group editor dialog in create mode"
    (let [event {:event/type :zone-groups/add
                 :state base-state}
          result (zone-groups/handle event)]
      (is (true? (get-in result [:state :ui :dialogs :zone-group-editor :open?])))
      (is (false? (get-in result [:state :ui :dialogs :zone-group-editor :editing?])))
      (is (nil? (get-in result [:state :ui :dialogs :zone-group-editor :group-id])))
      (is (= "" (get-in result [:state :ui :dialogs :zone-group-editor :name]))))))

(deftest handle-zone-groups-create-new-test
  (testing "Create new adds zone group and closes dialog"
    (let [event {:event/type :zone-groups/create-new
                 :state (added base-state {:name "My New Group" :description "Test description" :color "#FF5500"})}
          result (zone-groups/handle event)
          groups (get-in result [:state :zone-groups])
          new-group (u/seek #(= "My New Group" (:name (second %))) groups)]
      (is (some? new-group))
      (is (= "My New Group" (:name (second new-group))))
      (is (= "Test description" (:description (second new-group))))
      (is (= "#FF5500" (:color (second new-group))))
      (is (false? (get-in result [:state :ui :dialogs :zone-group-editor :open?])))
      (is (= (first new-group) (get-in result [:state :zone-group-ui :selected-group])))
      (is (history/derive-dirty (:state event) (:state result)))))
  
  (testing "Create with defaults works"
    (let [event {:event/type :zone-groups/create-new
                 :state (added base-state {:name "Minimal Group"})}
          result (zone-groups/handle event)
          groups (get-in result [:state :zone-groups])
          new-group (u/seek #(= "Minimal Group" (:name (second %))) groups)]
      (is (some? new-group))
      (is (= "" (:description (second new-group))))
      (is (= "#808080" (:color (second new-group)))))))

(deftest create-new-saves-what-the-editor-holds-test
  (let [typed (added base-state {:name "Balcony" :description "Upstairs" :color "#1ABC9C"})
        once (:state (zone-groups/handle {:event/type :zone-groups/create-new :name "Stale" :color "#000000" :state typed}))
        twice (zone-groups/handle {:event/type :zone-groups/create-new :state once})]
    (is (= {:id :group-balcony :name "Balcony" :description "Upstairs" :color "#1ABC9C"}
           (get-in once [:zone-groups :group-balcony]))
        "the editor's name, description and colour, not values the event carried")
    (is (nil? (u/seek #(= "Stale" (:name %)) (vals (:zone-groups once)))))
    (is (false? (get-in once [:ui :dialogs :zone-group-editor :open?])))
    (is (history/derive-dirty typed once))
    (is (= (:zone-groups once) (get-in twice [:state :zone-groups])) "a second Create after the editor closed makes nothing")
    (testing "nor does one while the editor edits a group, or with no name"
      (doseq [s [(editor-with base-state {:editing? true :group-id :graphics :name "Gfx"})
                 (added base-state {:name "  "})]]
        (is (= (:zone-groups s) (get-in (zone-groups/handle {:event/type :zone-groups/create-new :state s}) [:state :zone-groups])))))))

(deftest handle-zone-groups-remove-test
  (testing "Remove deletes group and clears from projectors and virtual projectors"
    (let [custom-group-id :custom-group
          vp-id #uuid "22222222-2222-2222-2222-222222222222"
          state-with-custom (-> base-state
                                (assoc-in [:zone-groups custom-group-id]
                                          {:id custom-group-id
                                           :name "Custom"
                                           :description ""
                                           :color "#FF0000"})
                                (assoc-in [:projectors test-projector-id :zone-groups]
                                          [:all :left custom-group-id])
                                (assoc-in [:virtual-projectors vp-id]
                                          {:name "Test VP"
                                           :parent-projector-id test-projector-id
                                           :zone-groups [custom-group-id]
                                           :enabled? true})
                                (assoc-in [:zone-group-ui :selected-group] custom-group-id))
          event {:event/type :zone-groups/remove
                 :group-id custom-group-id
                 :state state-with-custom}
          result (zone-groups/handle event)]
      (is (nil? (get-in result [:state :zone-groups custom-group-id])))
      (is (not (some #{custom-group-id}
                     (get-in result [:state :projectors test-projector-id :zone-groups]))))
      (is (not (some #{custom-group-id}
                     (get-in result [:state :virtual-projectors vp-id :zone-groups]))))
      (is (nil? (get-in result [:state :zone-group-ui :selected-group])))
      (is (history/derive-dirty (:state event) (:state result))))))

(deftest handle-zone-groups-edit-test
  (testing "Edit opens dialog with existing group data"
    (let [event {:event/type :zone-groups/edit
                 :group-id :graphics
                 :state base-state}
          result (zone-groups/handle event)
          dialog (get-in result [:state :ui :dialogs :zone-group-editor])]
      (is (true? (:open? dialog)))
      (is (true? (:editing? dialog)))
      (is (= :graphics (:group-id dialog)))
      (is (= "Graphics" (:name dialog))))))

(deftest handle-zone-groups-save-edit-test
  (testing "Save edit updates group and closes dialog"
    (let [state-with-dialog (-> base-state
                                (assoc-in [:ui :dialogs :zone-group-editor]
                                          {:open? true
                                           :editing? true
                                           :group-id :graphics
                                           :name "Graphics Updated"
                                           :description "New desc"
                                           :color "#00FF00"}))
          event {:event/type :zone-groups/save-edit
                 :state state-with-dialog}
          result (zone-groups/handle event)
          group (get-in result [:state :zone-groups :graphics])]
      (is (= "Graphics Updated" (:name group)))
      (is (= "New desc" (:description group)))
      (is (= "#00FF00" (:color group)))
      (is (false? (get-in result [:state :ui :dialogs :zone-group-editor :open?])))
      (testing "a second Save after the editor closed changes nothing"
        (is (= (get-in result [:state :zone-groups])
               (get-in (zone-groups/handle (assoc event :state (:state result))) [:state :zone-groups])))))))

(deftest save-edit-saves-what-the-editor-holds-test
  (let [editing (editor-with base-state {:editing? true :group-id :graphics :name "Gfx" :description "Beams" :color "#123456"})
        saved (:state (zone-groups/handle {:event/type :zone-groups/save-edit :group-id :crowd :name "Stale" :state editing}))]
    (is (= {:name "Gfx" :description "Beams" :color "#123456"}
           (select-keys (get-in saved [:zone-groups :graphics]) [:name :description :color]))
        "the group the editor edits, with its values, not values the event carried")
    (is (= (get-in base-state [:zone-groups :crowd]) (get-in saved [:zone-groups :crowd])))
    (is (false? (get-in saved [:ui :dialogs :zone-group-editor :open?])))
    (is (= (:zone-groups saved) (get-in (zone-groups/handle {:event/type :zone-groups/save-edit :state saved}) [:state :zone-groups]))
        "a second Save after the editor closed changes nothing")
    (testing "a group removed while its editor is open isn't made again, and the editor closes"
      (let [removed (update editing :zone-groups dissoc :graphics)
            after (:state (zone-groups/handle {:event/type :zone-groups/save-edit :state removed}))]
        (is (= (:zone-groups removed) (:zone-groups after)))
        (is (false? (get-in after [:ui :dialogs :zone-group-editor :open?])))))))

(deftest built-in-groups-are-never-stored-test
  (doseq [ref [:all :auto/left :auto.laser/proj-1]]
    (testing (str ref)
      (let [editing (editor-with base-state {:editing? true :group-id ref :name "Mine" :description "" :color "#FF0000"})]
        (is (= (:zone-groups editing) (get-in (zone-groups/handle {:event/type :zone-groups/save-edit :state editing}) [:state :zone-groups]))
            "saving an edit never stores All or an automatic group"))
      (is (identical? base-state (:state (zone-groups/handle {:event/type :zone-groups/edit :group-id ref :state base-state})))
          "and the editor doesn't open for one"))))

(deftest handle-zone-groups-set-editor-color-test
  (testing "Set editor color updates dialog data"
    (let [state-with-dialog (assoc-in base-state
                                      [:ui :dialogs :zone-group-editor :color]
                                      "#808080")
          event {:event/type :zone-groups/set-editor-color
                 :color "#FF5500"
                 :state state-with-dialog}
          result (zone-groups/handle event)]
      (is (= "#FF5500" (get-in result [:state :ui :dialogs :zone-group-editor :color]))))))

(deftest handle-unknown-event-test
  (testing "Unknown event returns empty map"
    (let [event {:event/type :zone-groups/unknown-event
                 :state base-state}
          result (zone-groups/handle event)]
      (is (= {} result)))))

(def ^:private balcony-state
  (-> base-state
      (assoc-in [:zone-groups :group-balcony] {:id :group-balcony :name "Balcony" :description "" :color "#FF0000"})
      (assoc-in [:projectors test-projector-id :zone-groups] [:all :group-balcony])
      (tg/with-cue [0 0] {:name "Intro"
                                             :items [{:id "p" :type :preset :preset-id :circle
                                                      :target :group-balcony}]})
      (tg/with-cue [1 2] {:name "Drop"
                                             :target :group-balcony
                                             :items []})
      (assoc-in [:config :preview :grid-cells] [{:target nil} {:target :group-balcony}])
      (assoc-in [:zone-group-ui :selected-group] :group-balcony)))

(deftest request-remove-opens-the-confirm-test
  (let [dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove
                                            :group-id :group-balcony
                                            :state balcony-state})
                       [:state :ui :dialogs :confirm])]
    (is (:open? dialog))
    (is (= "Delete \"Balcony\"?" (:title dialog)))
    (is (= "2 cues and 1 projector use it." (:message dialog)))
    (is (= "A1 Intro · C2 Drop" (:details dialog)))
    (is (= :retarget-to (get-in dialog [:choice :key])))
    (is (= :all (:choice-value dialog)) "All by default")
    (is (= [:all :auto/left :auto/right :auto/center :auto/odd :auto/even :auto.laser/proj-1 :crowd :graphics :inherit]
           (mapv :value (get-in dialog [:choice :options])))
        "every target the pickers list (All first, the automatic groups, each laser, your other groups by name), and Nothing; never the group itself")
    (is (= {:event/type :zone-groups/remove :group-id :group-balcony} (:confirm-event dialog))))
  (testing "a column default and the show's name it too, and can be sent elsewhere"
    (let [dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove
                                              :group-id :group-balcony
                                              :state (-> balcony-state
                                                         (assoc-in [:grid :column-targets] {2 [:group-balcony :auto/left] 4 :auto/right})
                                                         (assoc-in [:config :default-target] :group-balcony))})
                         [:state :ui :dialogs :confirm])]
      (is (= "2 cues, column 3, the show default and 1 projector use it." (:message dialog)))
      (is (= :retarget-to (get-in dialog [:choice :key])))))
  (testing "a column alone"
    (let [dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove :group-id :graphics
                                              :state (assoc-in balcony-state [:grid :column-targets] {0 :graphics 1 :graphics})})
                         [:state :ui :dialogs :confirm])]
      (is (= "Columns 1 and 2 use it." (:message dialog)))
      (is (some? (:choice dialog)) "where they go: asked")))
  (testing "a group nothing uses asks with no choice"
    (let [dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove
                                              :group-id :graphics
                                              :state balcony-state})
                         [:state :ui :dialogs :confirm])]
      (is (= "Nothing uses it." (:message dialog)))
      (is (nil? (:choice dialog)))))
  (testing "more than six cues: the first six, then how many more"
    (let [many (reduce (fn [s col] (tg/with-cue s [col 0] {:name (str "Cue " col) :target :graphics :items []}))
                       balcony-state (range 8))
          details (get-in (zone-groups/handle {:event/type :zone-groups/request-remove :group-id :graphics :state many})
                          [:state :ui :dialogs :confirm :details])]
      (is (= "A1 Cue 0 · A2 Cue 1 · A3 Cue 2 · A4 Cue 3 · A5 Cue 4 · A6 Cue 5 · and 2 more" details)))))

(deftest remove-retargets-cues-test
  (let [result (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                    :retarget-to :graphics :state balcony-state})
        state (:state result)]
    (is (nil? (get-in state [:zone-groups :group-balcony])))
    (is (= :graphics (get-in state (tg/cue-path state [0 0] :items 0 :target))))
    (is (= :graphics (get-in state (tg/cue-path state [1 2] :target))))
    (is (= {:target :graphics} (get-in state [:config :preview :grid-cells 1])))
    (is (= #{} (refs/cues-using (get-in state [:chains :cue-chains]) (get-in state [:grid :cues]) :group-balcony)))
    (is (nil? (get-in state [:zone-group-ui :selected-group])))
    (is (= "Deleted Balcony · references in 2 cues now name Graphics" (get-in state [:ui :notice :text])))
    (is (= "Deleted Balcony · references in 2 cues now name All"
           (get-in (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony :state balcony-state})
                   [:state :ui :notice :text]))
        "All by its name, though no group stores it")))

(deftest remove-can-retarget-to-an-automatic-group-test
  (doseq [[target text] [[:auto/left "Left"] [:auto/even "Even"] [:auto.laser/proj-1 "Test Projector"]]]
    (let [state (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                             :retarget-to target :state balcony-state}))]
      (is (= target (get-in state (tg/cue-path state [0 0] :items 0 :target))) (str target))
      (is (= target (get-in state (tg/cue-path state [1 2] :target))))
      (is (= (str "Deleted Balcony · references in 2 cues now name " text) (get-in state [:ui :notice :text]))
          "named as the pickers name it")))
  (testing "a laser that isn't there is no target: All"
    (is (= :all (get-in (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                             :retarget-to :auto.laser/gone :state balcony-state})
                        [:state :chains :cue-chains (tg/cid 0 0) :items 0 :target])))))

(deftest remove-to-nothing-inherits-test
  (let [state (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                           :retarget-to :inherit :state balcony-state}))]
    (is (not (contains? (get-in state (tg/cue-path state [0 0] :items 0)) :target)))
    (is (not (contains? (get-in state (tg/cue-path state [1 2])) :target)))
    (is (= "Deleted Balcony · references in 2 cues cleared: targets inherit, steps and Reroutes drop it" (get-in state [:ui :notice :text]))))
  (testing "nil means Nothing too"
    (let [state (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                             :retarget-to nil :state balcony-state}))]
      (is (not (contains? (get-in state (tg/cue-path state [0 0] :items 0)) :target))))))

(deftest effect-only-group-use-offers-and-applies-clear-test
  (let [nested {:id "rr" :effect-id :reroute :enabled? true
                :params {:table {:auto/left :group-balcony :group-balcony :auto/right}}
                :keyframe-modulator {:enabled? false :keyframes [{:position 0.0 :params {:table {:auto/odd :group-balcony}}}]}}
        state (-> base-state
                  (assoc-in [:zone-groups :group-balcony] {:id :group-balcony :name "Balcony" :description "" :color "#FF0000"})
                  (tg/with-fx [1 1] {:active? false :items [{:id "g" :type :group :items [nested]}]}))
        dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove :group-id :group-balcony :state state})
                       [:state :ui :dialogs :confirm])
        removed (fn [target] (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                                          :retarget-to target :state state})))
        pattern-of (fn [s] (get-in s (tg/fx-path s [1 1] :items 0 :items 0)))]
    (testing "the question counts the effect cell, offers where its references go, and lists no cue"
      (is (= "1 effect cell uses it." (:message dialog)))
      (is (nil? (:details dialog)))
      (is (= {:key :retarget-to :label "Replace references with:"} (select-keys (:choice dialog) [:key :label])))
      (is (= :all (:choice-value dialog)))
      (is (= {:value :inherit :text "Clear references"} (peek (get-in dialog [:choice :options])))))
    (testing "cleared: the Reroute drops every entry naming it"
      (let [s (removed :inherit)]
        (is (= {:table {}} (:params (pattern-of s))))
        (is (= [{:position 0.0 :params {:table {}}}] (get-in (pattern-of s) [:keyframe-modulator :keyframes])))
        (is (= "Deleted Balcony · references in 1 effect cell cleared: targets inherit, steps and Reroutes drop it"
               (get-in s [:ui :notice :text])))
        (is (identical? (get-in state [:chains :cue-chains]) (get-in s [:chains :cue-chains])) "no cue changes")))
    (testing "replaced: the same fields name the other group"
      (let [s (removed :graphics)]
        (is (= {:table {:auto/left :graphics :graphics :auto/right}} (:params (pattern-of s))))
        (is (= [{:position 0.0 :params {:table {:auto/odd :graphics}}}] (get-in (pattern-of s) [:keyframe-modulator :keyframes])))
        (is (= "Deleted Balcony · references in 1 effect cell now name Graphics" (get-in s [:ui :notice :text])))))))

(deftest delete-counts-shows-test
  (let [id #uuid "00000000-0000-0000-0000-0000000000aa"
        state (assoc-in balcony-state [:chains :shows id]
                        {:editor-type :timeline :name "Encore"
                         :tracks [{:id "t1" :type :track :target :group-balcony}]
                         :items [{:id "c" :type :preset :preset-id :circle :track-id "t1"}]})
        dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove :group-id :group-balcony :state state})
                       [:state :ui :dialogs :confirm])]
    (is (= "2 cues, 1 show and 1 projector use it." (:message dialog)))
    (is (= "A1 Intro · C2 Drop" (:details dialog)) "the details list the cues")
    (testing "a show alone asks where its references go"
      (let [only (-> state
                     (tg/set-cues {})
                     (assoc-in [:projectors test-projector-id :zone-groups] [:all]))
            dialog (get-in (zone-groups/handle {:event/type :zone-groups/request-remove :group-id :group-balcony :state only})
                           [:state :ui :dialogs :confirm])]
        (is (= "1 show uses it." (:message dialog)))
        (is (= :retarget-to (get-in dialog [:choice :key])))))
    (testing "deleting re-points the show, and the notice counts it"
      (let [s (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                           :retarget-to :graphics :state state}))]
        (is (= :graphics (get-in s [:chains :shows id :tracks 0 :target])))
        (is (= "Deleted Balcony · references in 2 cues and 1 show now name Graphics" (get-in s [:ui :notice :text])))))
    (testing "the texts"
      (is (= "1 show is pinned to it." (zone-groups/pinned-text 0 0 1)))
      (is (= "1 cue and 2 shows are pinned to it." (zone-groups/pinned-text 1 0 2)))
      (is (= "1 effect cell and 1 show refer to it." (zone-groups/pinned-text 0 1 1)))
      (is (nil? (zone-groups/pinned-text 0 0 0))))))

(deftest retarget-to-a-missing-group-is-all-test
  (doseq [target [:no-such-group :group-balcony]]
    (let [state (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                             :retarget-to target :state balcony-state}))]
      (is (= :all (get-in state (tg/cue-path state [0 0] :items 0 :target))) (str target))))
  (testing "no :retarget-to at all is All"
    (let [state (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                             :state balcony-state}))]
      (is (= :all (get-in state (tg/cue-path state [0 0] :items 0 :target)))))))

(deftest remove-strips-membership-test
  (let [state (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :group-balcony
                                           :retarget-to :graphics :state balcony-state}))]
    (is (= [:all] (get-in state [:projectors test-projector-id :zone-groups]))
        "the group leaves the projector; the re-target never adds a membership")))

(deftest all-cannot-be-removed-test
  (doseq [event-type [:zone-groups/request-remove :zone-groups/remove]]
    (is (identical? balcony-state
                    (:state (zone-groups/handle {:event/type event-type :group-id :all :state balcony-state})))
        (str event-type))))

(deftest remove-is-one-undo-step-test
  (let [asked (:state (zone-groups/handle {:event/type :zone-groups/request-remove :group-id :group-balcony
                                           :state balcony-state}))
        confirmed (ui-handlers/handle {:event/type :ui/confirm :state asked})
        after (:state (events/handle-event-pipeline (assoc (:dispatch confirmed) :state (:state confirmed))))]
    (is (nil? (get-in after [:zone-groups :group-balcony])))
    (is (= :all (get-in after (tg/cue-path after [0 0] :items 0 :target))))
    (is (= (inc (pipeline/undo-depth balcony-state)) (pipeline/undo-depth after)) "one undo step")))
\n

(deftest create-new-ids-are-unique-test
  (let [create (fn [s n] (:state (zone-groups/handle {:event/type :zone-groups/create-new :state (added s {:name n})})))
        once (create base-state "Balcony")
        twice (create once "Balcony")]
    (is (= {:id :group-balcony :name "Balcony" :description "" :color "#808080"} (get-in once [:zone-groups :group-balcony])))
    (is (= "Balcony" (get-in twice [:zone-groups :group-balcony-2 :name]))
        "the same name twice, in the same millisecond, gives two groups")
    (is (= 2 (count (filter #(= "Balcony" (:name %)) (vals (:zone-groups twice))))))
    (is (= :group-balcony-2 (get-in twice [:zone-group-ui :selected-group])))))

(deftest create-new-never-takes-a-built-in-id-test
  (is (= :group-all (zone-groups/unique-group-id base-state "All")))
  (is (= :group-left (zone-groups/unique-group-id base-state "Left")))
  (is (= :group-stage-left-2 (zone-groups/unique-group-id
                              (assoc-in base-state [:zone-groups :group-stage-left] {:name "Stage left"})
                              "Stage  Left!")))
  (is (= :group (zone-groups/unique-group-id base-state "")))
  (is (= :group (zone-groups/unique-group-id base-state "  ")))
  (is (= :group-2 (zone-groups/unique-group-id (assoc-in base-state [:zone-groups :group] {}) "!!"))))

(deftest set-default-target-test
  (let [s (pipeline/run-event (history/mark-clean base-state) {:event/type :zone-groups/set-default-target :target [:graphics :all]})]
    (is (= [:all :graphics] (get-in s [:config :default-target])) "in normal form")
    (is (= "Change Show Target" (history/undo-label (:history s))) "an undo step")
    (is (true? (get-in s [:project :dirty?])) "unsaved")
    (is (nil? (get-in (pipeline/run-event s {:event/type :zone-groups/set-default-target :target nil}) [:config :default-target]))
        "none: All")
    (is (= :graphics (get-in (zone-groups/handle {:event/type :zone-groups/set-default-target :fx/event {:id :graphics} :state base-state})
                             [:state :config :default-target]))
        "from a picker")))

(deftest keep-is-offered-for-a-laser-only-test
  (let [s (-> (build-initial-state)
              (assoc :projectors {:p1 {:name "L" :host "10.0.0.1" :enabled? true}})
              (assoc-in [:zone-groups :group-a] {:id :group-a :name "A" :color "#000000"}))
        values (fn [ref] (set (map :value (:options (zone-groups/retarget-choice s ref)))))]
    (is (contains? (values :auto.laser/p1) :keep))
    (is (not (contains? (values :group-a) :keep)) "a group's references can't stay on a group that's gone")
    (is (= :keep (zone-groups/retarget-value s :auto.laser/p1 {:retarget-to :keep})))
    (is (= :all (zone-groups/retarget-value s :group-a {:retarget-to :keep})))))

(deftest crowd-scanning-cannot-be-deleted-test
  (let [s (assoc (build-initial-state) :projectors {:p {:name "P" :host "10.0.0.1" :tags #{:crowd-scanning} :zone-groups [:crowd]}})]
    (doseq [event [{:event/type :zone-groups/request-remove :group-id :crowd}
                   {:event/type :zone-groups/remove :group-id :crowd}]]
      (is (= s (:state (zone-groups/handle (assoc event :state s)))) (pr-str event)))
    (testing "Graphics can, and its box goes with it"
      (let [g (assoc (build-initial-state) :projectors {:p {:name "P" :host "10.0.0.1" :tags #{:graphics} :zone-groups [:graphics]}})
            removed (:state (zone-groups/handle {:event/type :zone-groups/remove :group-id :graphics :state g}))]
        (is (not (contains? (:zone-groups removed) :graphics)))
        (is (= {:tags #{} :zone-groups []} (select-keys (get-in removed [:projectors :p]) [:tags :zone-groups])))))))
