(ns laser-show.events.ui-handlers-test
  "Tests for UI event handlers, particularly dialog data updates."
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.ui :as ui]
   [laser-show.events.helpers :as h]
   [laser-show.state.core :as state]
   [laser-show.state.domains :refer [build-initial-state]]
   [laser-show.state.history :as history]
   [laser-show.state.persistent :as persistent]
   [laser-show.subs :as subs]))


;; Test Fixtures


(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def state-with-dialog-open
  "State with effect-chain-editor dialog open."
  (-> base-state
      (assoc-in [:ui :dialogs :effect-chain-editor :open?] true)
      (assoc-in [:ui :dialogs :effect-chain-editor :col] 0)
      (assoc-in [:ui :dialogs :effect-chain-editor :row] 0)))


;; handle-ui-update-dialog-data Tests
;; These test the fix for the bug where extra keys (like :editing-name?) were ignored


(deftest handle-update-dialog-data-with-updates-key
  (testing "Updates via :updates key are merged into dialog state"
    (let [event {:event/type :ui/update-dialog-data
                 :dialog-id :effect-chain-editor
                 :updates {:editing-name? true :custom-value 42}
                 :state state-with-dialog-open}
          result (ui/handle event)]
      (is (true? (get-in result [:state :ui :dialogs :effect-chain-editor :editing-name?])))
      (is (= 42 (get-in result [:state :ui :dialogs :effect-chain-editor :custom-value])))
      ;; Original dialog values should be preserved
      (is (= 0 (get-in result [:state :ui :dialogs :effect-chain-editor :col])))
      (is (= 0 (get-in result [:state :ui :dialogs :effect-chain-editor :row]))))))

(deftest handle-update-dialog-data-with-tab-id
  (testing "Tab ID sets :active-bank-tab"
    (let [event {:event/type :ui/update-dialog-data
                 :dialog-id :effect-chain-editor
                 :tab-id :color
                 :state state-with-dialog-open}
          result (ui/handle event)]
      (is (= :color (get-in result [:state :ui :dialogs :effect-chain-editor :active-bank-tab]))))))

(deftest handle-update-dialog-data-with-extra-keys
  (testing "Extra keys at top level are merged into dialog state (bug fix)"
    ;; This tests the specific bug that was fixed - callers can pass keys
    ;; directly at the top level without wrapping in :updates
    (let [event {:event/type :ui/update-dialog-data
                 :dialog-id :effect-chain-editor
                 :editing-name? true
                 :state state-with-dialog-open}
          result (ui/handle event)]
      (is (true? (get-in result [:state :ui :dialogs :effect-chain-editor :editing-name?])))
      ;; Original dialog values should be preserved
      (is (= 0 (get-in result [:state :ui :dialogs :effect-chain-editor :col]))))))

(deftest handle-update-dialog-data-multiple-extra-keys
  (testing "Multiple extra keys are all merged"
    (let [event {:event/type :ui/update-dialog-data
                 :dialog-id :effect-chain-editor
                 :editing-name? true
                 :selected-item-id "item-123"
                 :custom-mode :advanced
                 :state state-with-dialog-open}
          result (ui/handle event)]
      (is (true? (get-in result [:state :ui :dialogs :effect-chain-editor :editing-name?])))
      (is (= "item-123" (get-in result [:state :ui :dialogs :effect-chain-editor :selected-item-id])))
      (is (= :advanced (get-in result [:state :ui :dialogs :effect-chain-editor :custom-mode]))))))

(deftest handle-update-dialog-data-empty-event
  (testing "Event with no updates does nothing"
    (let [event {:event/type :ui/update-dialog-data
                 :dialog-id :effect-chain-editor
                 :state state-with-dialog-open}
          result (ui/handle event)]
      ;; Original state should be unchanged
      (is (= 0 (get-in result [:state :ui :dialogs :effect-chain-editor :col])))
      (is (= 0 (get-in result [:state :ui :dialogs :effect-chain-editor :row]))))))

(deftest handle-update-dialog-data-reserved-keys-not-merged
  (testing "Reserved keys like :state and :fx/event are not merged into dialog"
    (let [event {:event/type :ui/update-dialog-data
                 :dialog-id :effect-chain-editor
                 :editing-name? true
                 :fx/event {:some :event-data}
                 :state state-with-dialog-open}
          result (ui/handle event)]
      ;; :editing-name? should be merged
      (is (true? (get-in result [:state :ui :dialogs :effect-chain-editor :editing-name?])))
      ;; :fx/event should NOT be merged
      (is (nil? (get-in result [:state :ui :dialogs :effect-chain-editor :fx/event]))))))


;; handle-ui-open-dialog Tests


(deftest handle-open-dialog-basic
  (testing "Opening a dialog sets :open? to true"
    (let [event {:event/type :ui/open-dialog
                 :dialog-id :effect-chain-editor
                 :data {:col 1 :row 2}
                 :state base-state}
          result (ui/handle event)]
      (is (true? (get-in result [:state :ui :dialogs :effect-chain-editor :open?])))
      (is (= 1 (get-in result [:state :ui :dialogs :effect-chain-editor :col])))
      (is (= 2 (get-in result [:state :ui :dialogs :effect-chain-editor :row]))))))


(defn- run-turn
  "Run an event and its inline :dispatch continuations through the pipeline."
  [state event]
  (let [{new-state :state next-event :dispatch} (events/handle-event-pipeline (assoc event :state state))
        state (or new-state state)]
    (if next-event (recur state next-event) state)))

(deftest open-dialog-clears-editing-name-test
  ;; Opening any of these editors is UI-only
  (let [u #uuid "00000000-0000-0000-0000-0000000005c1"
        u2 #uuid "00000000-0000-0000-0000-0000000005c2"
        clean (-> base-state
                  (assoc-in [:chains :shows] {u {:editor-type :timeline :tracks [] :items []}
                                              u2 {:editor-type :timeline :tracks [] :items []}})
                  history/mark-clean)
        modes {[0] :numeric}
        check (fn [id after addr modes-at modes-kept?]
                (let [dialog (get-in after [:ui :dialogs id])]
                  (is (= (assoc addr :open? true :editing-name? false)
                         (select-keys dialog (into [:open? :editing-name?] (keys addr)))))
                  (if modes-kept?
                    (is (= modes (get-in dialog modes-at)) "per-effect UI modes survive")
                    (is (nil? (get-in dialog modes-at)) "another show's effect UI goes (shows/open-editor)"))
                  (is (= (:chains clean) (:chains after)))
                  (is (empty? (get-in after [:history :undo-stack])))
                  (is (false? (get-in after [:project :dirty?])))))]
    (doseq [[id event modes-at] [[:cue-chain-editor :cue-chain/open-editor [:ui-modes]]
                                 [:effect-chain-editor :effect-chain/open-editor [:ui-modes]]]
            [open? col row] [[false 1 0] [true 5 3]]]
      (testing (str id (if open? " switching cells mid-rename" " reopening after a mid-rename close"))
        (let [path [:ui :dialogs id]
              prior (assoc-in {:open? open? :col col :row row :editing-name? true} modes-at modes)
              after (run-turn (assoc-in clean path prior) {:event/type event :col 1 :row 0})]
          (check id after {:col 1 :row 0} modes-at true))))
    (doseq [[open? from] [[false u] [true u2]]]
      (testing (str ":timeline-cue-editor" (if open? " switching shows mid-rename" " reopening after a mid-rename close"))
        (let [modes-at [:effect-ui :items :ui-modes]
              path [:ui :dialogs :timeline-cue-editor]
              prior (assoc-in {:open? open? :show-id from :editing-name? true} modes-at modes)
              after (run-turn (assoc-in clean path prior) {:event/type :shows/open-editor :show-id u})]
          (check :timeline-cue-editor after {:show-id u} modes-at (= from u)))))))

(deftest handle-close-dialog-basic
  (testing "Closing a dialog sets :open? to false"
    (let [event {:event/type :ui/close-dialog
                 :dialog-id :effect-chain-editor
                 :state state-with-dialog-open}
          result (ui/handle event)]
      (is (false? (get-in result [:state :ui :dialogs :effect-chain-editor :open?])))
      ;; Other dialog data should be preserved
      (is (= 0 (get-in result [:state :ui :dialogs :effect-chain-editor :col]))))))

(deftest close-dialog-forgets-a-form-test
  (let [path [:ui :dialogs :add-projector-manual]
        typed {:open? true :driver :lsps :name "Stage left" :host "10.0.0.9" :port "7300"
               :driver-config {:host "127.0.0.1"}}
        typing (assoc-in base-state path typed)
        handle #(run-turn typing {:event/type % :dialog-id :add-projector-manual})]
    (is (= typed (get-in (handle :ui/open-dialog) path)) "Add Manual while already open keeps the draft")
    (is (= {:open? false} (get-in (handle :ui/close-dialog) path)) "closing discards the draft")))


;; handle-ui-set-active-tab Tests


(deftest handle-set-active-tab
  (testing "Setting active tab updates UI state"
    (let [event {:event/type :ui/set-active-tab
                 :tab-id :effects
                 :state base-state}
          result (ui/handle event)]
      (is (= :effects (get-in result [:state :ui :active-tab]))))))


;; Notices


(defn- clear [state id]
  (ui/handle {:event/type :ui/clear-notice :id id :state state}))

(deftest notice-goes-after-6-s-or-on-a-click-test
  (let [{:keys [state dispatch-later]} (h/show-notice base-state "Could not open a.zip" :error)
        {:keys [id]} (get-in state [:ui :notice])]
    (is (= {:id id :text "Could not open a.zip" :level :error} (get-in state [:ui :notice])))
    (is (= {:event {:event/type :ui/clear-notice :id id} :delay-ms 6000} dispatch-later))
    (testing "its timer (or a click on it) clears it"
      (is (nil? (get-in (clear state id) [:state :ui :notice]))))
    (testing "once it is gone, nothing is left to clear"
      (is (= {} (clear (:state (clear state id)) id))))))

(deftest earlier-notice-timer-keeps-a-later-notice-test
  (let [first-notice (h/show-notice base-state "Could not open a.zip" :error)
        first-id (get-in first-notice [:state :ui :notice :id])
        second-notice (h/show-notice (:state first-notice) "Could not save b.zip" :error)
        second-id (get-in second-notice [:state :ui :notice :id])]
    (is (not= first-id second-id) "each notice has its own id")
    (testing "the first notice's timer, 6 s after it, leaves the second on screen"
      (is (= {} (clear (:state second-notice) first-id))))
    (testing "the second's own timer clears it"
      (is (nil? (get-in (clear (:state second-notice) second-id) [:state :ui :notice]))))
    (testing "even after a click took the first away before the second came"
      (let [clicked (:state (clear (:state first-notice) first-id))
            later (h/show-notice clicked "Could not save b.zip" :error)]
        (is (= {} (clear (:state later) first-id)))))))


;; The divider between a tab and the preview

(defn- grid-split [state]
  (subs/grid-split (fx/create-context state state/cache-factory)))

(deftest grid-split-is-a-saved-preference-test
  (let [clean (history/mark-clean base-state)
        moved (:state (events/handle-event-pipeline {:event/type :ui/set-grid-split
                                                     :position 0.42
                                                     :state clean}))]
    (testing "a project that never had the divider moved shows it at 0.65"
      (is (= 0.65 (grid-split clean))))
    (testing "where the user left it is remembered"
      (is (= 0.42 (get-in moved [:config :window :grid-split])))
      (is (= 0.42 (grid-split moved))))
    (testing "a preference: saved with the project, so a change to save, but nothing to undo"
      (is (true? (get-in moved [:project :dirty?])))
      (is (empty? (get-in moved [:history :undo-stack])))
      (is (= 0.42 (get-in (persistent/project-files moved)
                          ["project-metadata.edn" :config :window :grid-split]))))))


;; The shared confirm dialog


(deftest ui-confirm-continues-with-its-event-test
  (let [asking (update-in base-state [:ui :dialogs :confirm] merge
                          {:open? true
                           :title "Delete \"Balcony\"?"
                           :confirm-event {:event/type :zone-groups/remove :group-id :group-balcony}
                           :choice {:key :retarget-to :label "Send its cues to:"
                                    :options [{:value :all :text "All"} {:value :left :text "Left"}]}
                           :choice-value :left})
        result (ui/handle {:event/type :ui/confirm :state asking})]
    (is (false? (get-in result [:state :ui :dialogs :confirm :open?])) "it closes")
    (is (= {:event/type :zone-groups/remove :group-id :group-balcony :retarget-to :left}
           (:dispatch result))
        "and continues with its event and the choice")
    (testing "without a choice, the event as it is"
      (is (= {:event/type :projectors/remove :projector-id :p1}
             (:dispatch (ui/handle {:event/type :ui/confirm
                                    :state (update-in base-state [:ui :dialogs :confirm] merge
                                                      {:open? true
                                                       :confirm-event {:event/type :projectors/remove :projector-id :p1}})})))))
    (testing "a closed dialog continues with nothing"
      (is (nil? (:dispatch (ui/handle {:event/type :ui/confirm :state base-state})))))))


(def ^:private a-streaming
  "Streaming, :p1 outputting (on, with a host) inside a small safety zone,
   the show lock off: probe p2's state."
  (-> base-state
      (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? true
                                   :zone-groups [:all] :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
      (assoc-in [:backend :streaming :running?] true)))

(def ^:private a-forged-question
  "Probe p2's write (improvement review 2026-12-03, 02 #1): a Z1 question,
   made up, whose Allow is a Reset of :p1's zone to the full range."
  {:open? true
   :title "Allow light in a larger area?"
   :confirm-label "Allow"
   :safety-review {:id 777 :intent {:event/type :projectors/reset-safety :projector-id :p1} :geometry 0}
   :confirm-event {:event/type :projectors/reset-safety :review-id 777 :confirmed? true}})

(defn- a-forgeries
  "The generic events that would write data into dialog-id: :ui/open-dialog,
   and :ui/update-dialog-data with :updates and with the keys at its top."
  [dialog-id data]
  [{:event/type :ui/open-dialog :dialog-id dialog-id :data data}
   {:event/type :ui/update-dialog-data :dialog-id dialog-id :updates data}
   (merge {:event/type :ui/update-dialog-data :dialog-id dialog-id} data)])

(defn- a-zone [state] (get-in state [:projectors :p1 :safety]))

(deftest a-forged-safety-question-widens-no-zone-test
  (doseq [forgery (a-forgeries :confirm a-forged-question)]
    (testing (str (:event/type forgery) (when (:updates forgery) " with :updates"))
      (let [forged (run-turn a-streaming forgery)
            allowed (run-turn forged {:event/type :ui/confirm :review-id 777})]
        (is (= (get-in a-streaming [:ui :dialogs :confirm]) (get-in forged [:ui :dialogs :confirm]))
            "nothing is written into the question")
        (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (a-zone allowed))
            "and an Allow nobody answered widens no zone"))))
  (testing "a real question's intent can't be swapped for another"
    (let [asked (run-turn a-streaming {:event/type :projectors/set-safety-coordinate :projector-id :p1
                                       :path [:limit 0] :value -0.6})
          id (get-in asked [:ui :dialogs :confirm :safety-review :id])]
      (is (some? id) "widening a live laser's zone asks first")
      (doseq [forgery (a-forgeries :confirm {:safety-review (assoc (get-in a-forged-question [:safety-review]) :id id)
                                             :confirm-event {:event/type :projectors/reset-safety :review-id id :confirmed? true}})]
        (let [allowed (run-turn (run-turn asked forgery) {:event/type :ui/confirm :review-id id})]
          (is (= {:limit [-0.6 -0.5 0.5 0.5] :blocked []} (a-zone allowed))
              (str (:event/type forgery) ": its Allow gives what it asked about, and only that"))))))
  (testing "the question its handler asks still widens on its Allow"
    (let [asked (run-turn a-streaming {:event/type :projectors/reset-safety :projector-id :p1})
          id (get-in asked [:ui :dialogs :confirm :safety-review :id])]
      (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (a-zone asked)) "it asks, nothing written yet")
      (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (a-zone (run-turn asked {:event/type :ui/confirm :review-id id}))))))
  (testing "a forged rig report brings in no laser"
    (let [report {:open? true :mode :report :file "forged.zip" :chains {} :pins {}
                  :hardware {:projectors {:p9 {:name "Forged" :host "10.0.0.9" :enabled? true :zone-groups [:all]
                                               :stable-id [:host "10.0.0.9" 0]}}}}]
      (doseq [forgery (a-forgeries :rig-report report)]
        (let [imported (run-turn (run-turn a-streaming forgery) {:event/type :rig/import-new-lasers})]
          (is (= (:projectors a-streaming) (:projectors imported)) (str (:event/type forgery))))))))

(defn- a-asked
  "base-state with each of the three dialogs asking, as their handlers ask:
   a safety question (safety-guard/ask-review), the unsaved changes
   question (menu/ask-first) and the rig report a show's Open leaves
   (menu/prepare-open)."
  []
  (-> (run-turn a-streaming {:event/type :projectors/reset-safety :projector-id :p1})
      (assoc-in [:project :dirty?] true)
      (run-turn {:event/type :file/new-project})
      (assoc-in [:ui :dialogs :rig-report] {:open? true :mode :report :file "friday.zip" :chains {} :pins {}
                                            :hardware {:projectors {}}})))

(deftest generic-dialog-writes-leave-handler-owned-keys-test
  (let [asked (a-asked)
        forged-data {:open? false :title "Forged" :message "Forged" :choice-value :left :pending {:event/type :file/exit}
                     :confirm-event {:event/type :file/exit :force? true} :hardware {:projectors {}} :mode :set-up}]
    (is (every? #(get-in asked [:ui :dialogs % :open?]) [:confirm :unsaved-confirm :rig-report]) "each asks")
    (doseq [dialog-id [:confirm :unsaved-confirm :rig-report]
            forgery (conj (a-forgeries dialog-id forged-data)
                          {:event/type :ui/update-dialog-data :dialog-id dialog-id :tab-id :forged})]
      (testing (str dialog-id " " (:event/type forgery) (when (:updates forgery) " with :updates"))
        (let [after (get-in (run-turn asked forgery) [:ui :dialogs dialog-id])
              before (get-in asked [:ui :dialogs dialog-id])]
          (if (and (= :confirm dialog-id) (= :ui/update-dialog-data (:event/type forgery)) (not (:tab-id forgery)))
            (is (= (assoc before :choice-value :left) after) "only the choice's value")
            (is (= before after) "nothing")))))
    (testing "a closed question isn't opened again, with what it held before"
      (doseq [dialog-id [:confirm :unsaved-confirm :rig-report]]
        (let [closed (assoc-in asked [:ui :dialogs dialog-id :open?] false)]
          (is (false? (get-in (run-turn closed {:event/type :ui/open-dialog :dialog-id dialog-id}) [:ui :dialogs dialog-id :open?]))
              (str dialog-id)))))
    (testing "a forged :pending isn't what Don't Save goes on with"
      (let [clean (history/mark-clean base-state)]
        (doseq [forgery (a-forgeries :unsaved-confirm {:open? true :pending {:event/type :file/exit}})]
          (is (nil? (:dispatch (events/handle-event-pipeline {:event/type :file/confirm-discard
                                                              :state (run-turn clean forgery)})))
              (str (:event/type forgery))))))
    (testing "the confirm's choice is what its combo picks"
      (let [choosing (assoc-in base-state [:ui :dialogs :confirm]
                               {:open? true :title "Delete \"Balcony\"?"
                                :confirm-event {:event/type :zone-groups/remove :group-id :group-balcony}
                                :choice {:key :retarget-to :label "Send its cues to:"
                                         :options [{:value :all :text "All"} {:value :left :text "Left"}]}
                                :choice-value :all})
            picked (run-turn choosing {:event/type :ui/update-dialog-data :dialog-id :confirm
                                       :updates {:choice-value :fx/event} :fx/event :left})]
        (is (= :left (get-in picked [:ui :dialogs :confirm :choice-value])))
        (is (= {:event/type :zone-groups/remove :group-id :group-balcony :retarget-to :left}
               (:dispatch (ui/handle {:event/type :ui/confirm :state picked}))))))
    (testing "Cancel still closes each"
      (doseq [[dialog-id close] [[:confirm {:event/type :ui/close-dialog :dialog-id :confirm
                                            :review-id (get-in asked [:ui :dialogs :confirm :safety-review :id])}]
                                 [:unsaved-confirm {:event/type :file/confirm-cancel}]
                                 [:rig-report {:event/type :ui/close-dialog :dialog-id :rig-report}]]]
        (is (false? (get-in (run-turn asked close) [:ui :dialogs dialog-id :open?])) (str dialog-id))))))

(deftest update-dialog-data-writes-no-co-effects-test
  (let [dialog (fn [state] (get-in state [:ui :dialogs :cue-chain-editor]))
        renamed (assoc (dialog base-state) :editing-name? true)
        rename {:event/type :ui/update-dialog-data :dialog-id :cue-chain-editor :editing-name? true}
        carried {:time 1000 :fx/context nil :fresh-learn-id #uuid "00000000-0000-0000-0000-0000000a0001"
                 :history/description "Forged" :history/coalesce-key :forged :history/skip? true
                 :source-trigger {:type :trigger-cue :target [0 0]} :source-input {:type :midi :note 60}}]
    (testing "the co-effects and the meta keys an event can carry stay out of the dialog (improvement review 2026-12-03, 02 #10)"
      (is (= renamed (dialog (:state (events/handle-event-pipeline (merge rename carried {:state base-state}))))))
      (testing ", and a press's id, which the pipeline lets through only while its press is open"
        (is (= renamed (dialog (:state (ui/handle (merge rename carried {:history/gesture-id #uuid "00000000-0000-0000-0000-0000000a0002"
                                                                         :state base-state}))))))))
    (testing "through the pipeline's own co-effects"
      (state/init-state! base-state)
      (events/event-handler rename)
      (is (= renamed (dialog (state/get-raw-state))) "no :time"))
    (testing "an editor's own fields still go in, at the top or in :updates"
      (is (= "Balcony" (get-in (:state (ui/handle {:event/type :ui/update-dialog-data :dialog-id :zone-group-editor
                                                   :name "Balcony" :time 1000 :state base-state}))
                               [:ui :dialogs :zone-group-editor :name]))))))


;; The LOW FPS chip opens a laser's card (zones plan Z3)

(deftest reveal-projector-opens-its-card-test
  (let [state (-> base-state
                  (assoc-in [:projectors :p1] {:name "Laser R" :host "10.0.0.1"})
                  (assoc-in [:ui :active-tab] :grid)
                  (assoc-in [:projector-ui :active-virtual-projector] :vp-1))
        out (:state (ui/handle {:event/type :ui/reveal-projector :projector-id :p1 :state state}))]
    (is (= :projectors (get-in out [:ui :active-tab])) "the Projectors tab")
    (is (= :p1 (get-in out [:projector-ui :active-projector])) "with its card selected")
    (is (nil? (get-in out [:projector-ui :active-virtual-projector])))
    (testing "a laser that is gone: the tab, nothing selected anew"
      (let [out (:state (ui/handle {:event/type :ui/reveal-projector :projector-id :gone :state state}))]
        (is (= :projectors (get-in out [:ui :active-tab])))
        (is (nil? (get-in out [:projector-ui :active-projector])))))
    (is (not= {} (ui/handle {:event/type :ui/reveal-projector :state base-state})) "no id: still a handler's answer")))


;; A preview cell names a target (zones plan Z3)

(deftest set-cell-zone-writes-a-target-test
  (let [state (-> base-state
                  (assoc-in [:config :preview :grid-cells] [{:target nil} {:zone-group-id :graphics}])
                  (assoc-in [:ui :preview-zone-selector-open] 1))
        out (:state (ui/handle {:event/type :preview/set-cell-zone :cell-index 1 :target :auto.laser/p1 :state state}))]
    (is (= {:target :auto.laser/p1} (get-in out [:config :preview :grid-cells 1])) "the old key goes")
    (is (nil? (get-in out [:ui :preview-zone-selector-open])) "and the picker closes")
    (is (= {:target :all}
           (get-in (ui/handle {:event/type :preview/set-cell-zone :cell-index 0 :zone-group-id :all :state state})
                   [:state :config :preview :grid-cells 0]))
        ":zone-group-id still works")
    (is (= {:target nil}
           (get-in (ui/handle {:event/type :preview/set-cell-zone :cell-index 1 :target nil :state state})
                   [:state :config :preview :grid-cells 1]))
        "the master view")
    (testing "a bigger layout fills its new cells with targets"
      (let [cells (get-in (ui/handle {:event/type :preview/set-grid-layout :fx/event "3x2" :state state})
                          [:state :config :preview :grid-cells])]
        (is (= 6 (count cells)))
        (is (= [{:target nil} {:zone-group-id :graphics}] (subvec cells 0 2)) "the cells it had stay as they were")
        (is (every? #(contains? % :target) (subvec cells 2)))))))

(deftest old-preview-cell-reads-as-a-target-test
  (let [ctx (fx/create-context (assoc-in base-state [:config :preview :grid-cells]
                                         [{:zone-group-id nil} {:zone-group-id :graphics} {:target :auto/left}
                                          {:target :auto.laser/p1 :zone-group-id :graphics}])
                               state/cache-factory)]
    (is (= [{:target nil} {:target :graphics} {:target :auto/left} {:target :auto.laser/p1}]
           (mapv #(fx/sub-ctx ctx subs/preview-cell-config %) (range 4)))
        "{:zone-group-id x} reads as {:target x}; a cell with both is its target")
    (is (= {:target nil} (fx/sub-ctx ctx subs/preview-cell-config 9)) "a cell past the end: the master view")))

(deftest preview-has-no-zone-filter-test
  (is (= {} (ui/handle {:event/type :preview/set-zone-filter :fx/event {:id :left} :state base-state}))
      "the event is gone, like the filter it set: nothing read it")
  (is (not (contains? (get-in base-state [:config :preview]) :zone-group-filter)) "and a new show has none"))

(deftest preview-grid-layout-keeps-cells-and-fills-new-ones-in-turn-test
  (let [kept [{:target :x} {:target :y}]
        state (-> base-state
                  (assoc :zone-groups {})
                  (assoc-in [:config :preview :grid-cells] kept))
        cells (get-in (:state (ui/handle {:event/type :preview/set-grid-layout :fx/event "3x3" :state state}))
                      [:config :preview :grid-cells])]
    (is (vector? cells))
    (is (= (into kept (map (fn [t] {:target t}))
                 [:auto/left :auto/right :auto/center :all :auto/left :auto/right :auto/center])
           cells))
    (is (= [{:target nil} {:target :all}]
           (get-in (:state (ui/handle {:event/type :preview/set-grid-layout :fx/event "2x1"
                                       :state (assoc-in state [:config :preview :grid-cells] [])}))
                   [:config :preview :grid-cells])))))
