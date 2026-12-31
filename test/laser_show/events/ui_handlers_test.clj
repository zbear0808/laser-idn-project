(ns laser-show.events.ui-handlers-test
  (:require
   [laser-show.test-support.grid :as tg]
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.events.core :as events]
   [laser-show.events.handlers.ui :as ui-handlers]
   [laser-show.common.notice :as notice]
   [laser-show.state.core :as state]
   [laser-show.state.domains :refer [build-initial-state]]
   [laser-show.state.grid :as grid-layout]
   [laser-show.state.history :as history]
   [laser-show.state.panels :as panels]
   [laser-show.state.persistent :as persistent]
   [laser-show.subs :as subs]
   [laser-show.test-support.pipeline :as pipeline]))

(def base-state
  "Base state using actual app initial state structure."
  (build-initial-state))

(def state-with-dialog-open
  "State with effect-chain-editor dialog open."
  (-> base-state
      (assoc-in [:ui :dialogs :effect-chain-editor :open?] true)
      (assoc-in [:ui :dialogs :effect-chain-editor :cell-key] (tg/fk 0 0))))

(deftest handle-update-dialog-data-test
  (doseq [[why event dialog]
          [["what :updates holds is merged in" {:updates {:editing-name? true :custom-value 42}}
            {:editing-name? true :custom-value 42 :cell-key (tg/fk 0 0)}]
           [":tab-id sets :active-bank-tab" {:tab-id :color} {:active-bank-tab :color :cell-key (tg/fk 0 0)}]
           ["extra keys at the top level are merged in" {:editing-name? true :selected-item-id "item-123" :custom-mode :advanced}
            {:editing-name? true :selected-item-id "item-123" :custom-mode :advanced}]
           ["no updates change nothing" {} {:cell-key (tg/fk 0 0)}]
           ["reserved keys (:fx/event, :state) are not merged" {:editing-name? true :fx/event {:some :event-data}}
            {:editing-name? true :fx/event nil}]]]
    (let [after (get-in (ui-handlers/handle (merge {:event/type :ui/update-dialog-data :dialog-id :effect-chain-editor
                                                    :state state-with-dialog-open}
                                                   event))
                        [:state :ui :dialogs :effect-chain-editor])]
      (is (= dialog (zipmap (keys dialog) (map #(get after %) (keys dialog)))) why))))

(deftest handle-open-dialog-basic
  (testing "Opening a dialog sets :open? to true"
    (let [event {:event/type :ui/open-dialog
                 :dialog-id :effect-chain-editor
                 :data {:cell-key (tg/fk 1 2)}
                 :state base-state}
          result (ui-handlers/handle event)]
      (is (true? (get-in result [:state :ui :dialogs :effect-chain-editor :open?])))
      (is (= (tg/fk 1 2) (get-in result [:state :ui :dialogs :effect-chain-editor :cell-key]))))))

(deftest open-dialog-clears-editing-name-test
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
                    (is (nil? (get-in dialog modes-at)) "another show's effect UI goes (shows-handlers/open-editor)"))
                  (is (= (:chains clean) (:chains (grid-layout/prune-empty after))) "an empty cue an editor made is no edit")
                  (is (empty? (get-in after [:history :undo-stack])))
                  (is (false? (get-in after [:project :dirty?])))))]
    (doseq [[id event grid key-field modes-at] [[:cue-chain-editor :cue-chain/open-editor :cues :cue-key [:ui-modes]]
                                                [:effect-chain-editor :effect-chain/open-editor :effects :cell-key [:ui-modes]]]
            open? [false true]]
      (testing (str id (if open? " switching cells mid-rename" " reopening after a mid-rename close"))
        (let [path [:ui :dialogs id]
              [with-other other] (grid-layout/ensure-at clean grid [5 3])
              prior (assoc-in {:open? open? key-field other :editing-name? true} modes-at modes)
              after (pipeline/run-event (assoc-in with-other path prior) {:event/type event :col 1 :row 0})]
          (check id after {key-field (grid-layout/key-at after grid [1 0])} modes-at true))))
    (doseq [[open? from] [[false u] [true u2]]]
      (testing (str ":timeline-cue-editor" (if open? " switching shows mid-rename" " reopening after a mid-rename close"))
        (let [modes-at [:effect-ui :items :ui-modes]
              path [:ui :dialogs :timeline-cue-editor]
              prior (assoc-in {:open? open? :show-id from :editing-name? true} modes-at modes)
              after (pipeline/run-event (assoc-in clean path prior) {:event/type :shows/open-editor :show-id u})]
          (check :timeline-cue-editor after {:show-id u} modes-at (= from u)))))))

(deftest handle-close-dialog-basic
  (testing "Closing a dialog sets :open? to false"
    (let [event {:event/type :ui/close-dialog
                 :dialog-id :effect-chain-editor
                 :state state-with-dialog-open}
          result (ui-handlers/handle event)]
      (is (false? (get-in result [:state :ui :dialogs :effect-chain-editor :open?])))
      (is (= (tg/fk 0 0) (get-in result [:state :ui :dialogs :effect-chain-editor :cell-key]))))))

(deftest close-dialog-forgets-a-form-test
  (let [path [:ui :dialogs :add-projector-manual]
        typed {:open? true :driver :lsps :name "Stage left" :driver-config {:host "127.0.0.1"}}
        typing (assoc-in base-state path typed)
        handle #(pipeline/run-event typing {:event/type % :dialog-id :add-projector-manual})]
    (is (= typed (get-in (handle :ui/open-dialog) path)) "Add Manual while already open keeps the draft")
    (is (= {:open? false} (get-in (handle :ui/close-dialog) path)) "closing discards the draft")))

(deftest handle-set-active-tab
  (testing "Setting active tab updates UI state"
    (let [event {:event/type :ui/set-active-tab
                 :tab-id :effects
                 :state base-state}
          result (ui-handlers/handle event)]
      (is (= :effects (get-in result [:state :ui :active-tab]))))))

(defn- clear [state id]
  (ui-handlers/handle {:event/type :ui/clear-notice :id id :state state}))

(deftest notice-goes-after-6-s-or-on-a-click-test
  (let [{:keys [state dispatch-later]} (notice/show-notice base-state "Could not open a.zip" :error)
        {:keys [id]} (get-in state [:ui :notice])]
    (is (= {:id id :text "Could not open a.zip" :level :error} (get-in state [:ui :notice])))
    (is (= {:event {:event/type :ui/clear-notice :id id} :delay-ms 6000} dispatch-later))
    (testing "its timer (or a click on it) clears it"
      (is (nil? (get-in (clear state id) [:state :ui :notice]))))
    (testing "once it is gone, nothing is left to clear"
      (is (= {} (clear (:state (clear state id)) id))))))

(deftest earlier-notice-timer-keeps-a-later-notice-test
  (let [first-notice (notice/show-notice base-state "Could not open a.zip" :error)
        first-id (get-in first-notice [:state :ui :notice :id])
        second-notice (notice/show-notice (:state first-notice) "Could not save b.zip" :error)
        second-id (get-in second-notice [:state :ui :notice :id])]
    (is (not= first-id second-id) "each notice has its own id")
    (testing "the first notice's timer, 6 s after it, leaves the second on screen"
      (is (= {} (clear (:state second-notice) first-id))))
    (testing "the second's own timer clears it"
      (is (nil? (get-in (clear (:state second-notice) second-id) [:state :ui :notice]))))
    (testing "even after a click took the first away before the second came"
      (let [clicked (:state (clear (:state first-notice) first-id))
            later (notice/show-notice clicked "Could not save b.zip" :error)]
        (is (= {} (clear (:state later) first-id)))))))

(defn- panel-of [state id]
  (subs/panel (fx/create-context state state/cache-factory) id))

(defn- run-panel [state event]
  (:state (events/handle-event-pipeline (assoc event :state state))))

(deftest panel-size-is-this-machines-setting-test
  (let [clean (history/mark-clean base-state)
        moved (-> clean
                  (run-panel {:event/type :ui/set-panel-size :panel :zones/groups :size 310.0})
                  (run-panel {:event/type :ui/hide-panel :panel :main/preview})
                  (run-panel {:event/type :ui/show-panel :panel :timeline/preset}))]
    (testing "untouched, a panel has its default size and shows, but the browsers"
      (is (= {:size nil :hidden? false} (panel-of clean :zones/groups)))
      (is (= {:size nil :hidden? true} (panel-of clean :timeline/browser)))
      (is (= {:size nil :hidden? true} (panel-of clean :timeline/preset)) "a clip's settings start shut"))
    (testing "what the user did is remembered"
      (is (= {:size 310.0 :hidden? false} (panel-of moved :zones/groups)))
      (is (= {:size nil :hidden? true} (panel-of moved :main/preview)))
      (is (= {:size nil :hidden? false} (panel-of moved :timeline/preset)))
      (is (= {:size nil :hidden? true} (panel-of (run-panel moved {:event/type :ui/hide-panel :panel :timeline/preset}) :timeline/preset))))
    (testing "this computer's setting: settings.edn's, never the show's, nothing to save or undo"
      (is (false? (get-in moved [:project :dirty?])))
      (is (empty? (get-in moved [:history :undo-stack])))
      (is (= {:zones/groups {:size 310.0} :main/preview {:hidden? true} :timeline/preset {:hidden? false}}
             (get-in (persistent/settings-document moved) [:window :panels])))
      (is (nil? (get-in (persistent/project-files moved) ["project-metadata.edn" :config :window]))))
    (testing "a reset gives the default size back, and a hidden panel stays hidden"
      (is (= {:main/preview {:hidden? true} :timeline/preset {:hidden? false}}
             (get-in (run-panel moved {:event/type :ui/reset-panel-size :panel :zones/groups}) [:config :window :panels]))))))

(deftest panel-events-refuse-what-is-none-test
  (doseq [bad [##NaN ##Inf "310" nil -4]]
    (is (identical? base-state (:state (ui-handlers/handle {:event/type :ui/set-panel-size :panel :zones/groups :size bad :state base-state})))
        (pr-str bad)))
  (is (= {} (ui-handlers/handle {:event/type :ui/set-panel-size :panel :zones/none :size 300.0 :state base-state})))
  (is (= {} (ui-handlers/handle {:event/type :ui/toggle-panel :place :main :slot :bottom :state base-state}))
      "the Grid tab has no bottom panel")
  (is (identical? base-state (:state (ui-handlers/handle {:event/type :ui/hide-panel :panel :projectors/calibration :state base-state})))
      "one that can't be hidden"))

(deftest toggle-panel-finds-the-windows-panel-test
  (let [toggle (fn [state place slot] (run-panel state {:event/type :ui/toggle-panel :place place :slot slot}))
        shown? (fn [state id] (panels/shown? (get-in state [:config :window :panels]) id))]
    (testing "every panel of every tab and editor hides and shows again"
      (doseq [[place sides] panels/places
              [slot id] sides
              :let [tab? (some #{place} [:grid :perform :shows :effects :vibes :projectors :zones])
                    s (cond-> base-state tab? (assoc-in [:ui :active-tab] place))
                    place (if tab? :main place)
                    was (shown? s id)
                    once (toggle s place slot)]]
        (is (= (not was) (shown? once id)) (pr-str id))
        (is (= was (shown? (toggle once place slot) id)) (pr-str id))))
    (testing "a panel inside a hidden one comes back with it"
      (let [s (-> base-state (assoc-in [:ui :active-tab] :projectors) (toggle :main :bottom))]
        (is (false? (shown? s :projectors/settings)))
        (let [s (toggle s :main :left)]
          (is (true? (shown? s :projectors/settings)))
          (is (true? (shown? s :projectors/inspector))))))
    (testing "hiding the timeline's browser stops what it plays"
      (let [s (-> base-state (toggle :timeline-cue-editor :left) (assoc-in [:ui :browser :playing] {:key 1}))]
        (is (nil? (get-in (toggle s :timeline-cue-editor :left) [:ui :browser :playing])))))
    (testing "selecting a laser shows the inspector"
      (let [s (-> base-state (assoc-in [:ui :active-tab] :projectors) (toggle :main :bottom)
                  (run-panel {:event/type :projectors/select-projector :projector-id :a}))]
        (is (true? (shown? s :projectors/inspector)))))))

(deftest ui-confirm-continues-with-its-event-test
  (let [asking (update-in base-state [:ui :dialogs :confirm] merge
                          {:open? true
                           :title "Delete \"Balcony\"?"
                           :confirm-event {:event/type :zone-groups/remove :group-id :group-balcony}
                           :choice {:key :retarget-to :label "Send its cues to:"
                                    :options [{:value :all :text "All"} {:value :left :text "Left"}]}
                           :choice-value :left})
        result (ui-handlers/handle {:event/type :ui/confirm :state asking})]
    (is (false? (get-in result [:state :ui :dialogs :confirm :open?])) "it closes")
    (is (= {:event/type :zone-groups/remove :group-id :group-balcony :retarget-to :left}
           (:dispatch result))
        "and continues with its event and the choice")
    (testing "without a choice, the event as it is"
      (is (= {:event/type :projectors/remove :projector-id :p1}
             (:dispatch (ui-handlers/handle {:event/type :ui/confirm
                                             :state (update-in base-state [:ui :dialogs :confirm] merge
                                                               {:open? true
                                                                :confirm-event {:event/type :projectors/remove :projector-id :p1}})})))))
    (testing "a closed dialog continues with nothing"
      (is (nil? (:dispatch (ui-handlers/handle {:event/type :ui/confirm :state base-state})))))))

(def ^:private a-streaming
  (-> base-state
      (assoc-in [:projectors :p1] {:name "Laser L" :host "10.0.0.5" :port 7255 :service-id 1 :enabled? true
                                   :safety {:limit [-0.5 -0.5 0.5 0.5] :blocked []}})
      (assoc-in [:backend :streaming :running?] true)))

(def ^:private a-forged-question
  {:open? true
   :title "Allow light in a larger area?"
   :confirm-label "Allow"
   :safety-review {:id 777 :intent {:event/type :projectors/reset-safety :projector-id :p1} :geometry 0}
   :confirm-event {:event/type :projectors/reset-safety :review-id 777 :confirmed? true}})

(defn- a-forgeries
  [dialog-id data]
  [{:event/type :ui/open-dialog :dialog-id dialog-id :data data}
   {:event/type :ui/update-dialog-data :dialog-id dialog-id :updates data}
   (merge {:event/type :ui/update-dialog-data :dialog-id dialog-id} data)])

(defn- a-zone [state] (get-in state [:projectors :p1 :safety]))

(deftest a-forged-safety-question-widens-no-zone-test
  (doseq [forgery (a-forgeries :confirm a-forged-question)]
    (testing (str (:event/type forgery) (when (:updates forgery) " with :updates"))
      (let [forged (pipeline/run-event a-streaming forgery)
            allowed (pipeline/run-event forged {:event/type :ui/confirm :review-id 777})]
        (is (= (get-in a-streaming [:ui :dialogs :confirm]) (get-in forged [:ui :dialogs :confirm]))
            "nothing is written into the question")
        (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (a-zone allowed))
            "and an Allow nobody answered widens no zone"))))
  (testing "a real question's intent can't be swapped for another"
    (let [asked (pipeline/run-event a-streaming {:event/type :projectors/set-safety-coordinate :projector-id :p1
                                       :path [:limit 0] :value -0.6})
          id (get-in asked [:ui :dialogs :confirm :safety-review :id])]
      (is (some? id) "widening a live laser's zone asks first")
      (doseq [forgery (a-forgeries :confirm {:safety-review (assoc (get-in a-forged-question [:safety-review]) :id id)
                                             :confirm-event {:event/type :projectors/reset-safety :review-id id :confirmed? true}})]
        (let [allowed (pipeline/run-event (pipeline/run-event asked forgery) {:event/type :ui/confirm :review-id id})]
          (is (= {:limit [-0.6 -0.5 0.5 0.5] :blocked []} (a-zone allowed))
              (str (:event/type forgery) ": its Allow gives what it asked about, and only that"))))))
  (testing "the question its handler asks still widens on its Allow"
    (let [asked (pipeline/run-event a-streaming {:event/type :projectors/reset-safety :projector-id :p1})
          id (get-in asked [:ui :dialogs :confirm :safety-review :id])]
      (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (a-zone asked)) "it asks, nothing written yet")
      (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (a-zone (pipeline/run-event asked {:event/type :ui/confirm :review-id id}))))))
  (testing "a forged rig report brings in no laser"
    (let [report {:open? true :mode :report :file "forged.zip" :chains {} :pins {}
                  :hardware {:projectors {:p9 {:name "Forged" :host "10.0.0.9" :enabled? true :stable-id [:host "10.0.0.9" 0]}}}}]
      (doseq [forgery (a-forgeries :rig-report report)]
        (let [imported (pipeline/run-event (pipeline/run-event a-streaming forgery) {:event/type :rig/import-new-lasers})]
          (is (= (:projectors a-streaming) (:projectors imported)) (str (:event/type forgery))))))))

(deftest the-confirms-choice-is-what-its-combo-picks-test
  (let [choosing (assoc-in base-state [:ui :dialogs :confirm]
                           {:open? true :title "Delete \"Balcony\"?"
                            :confirm-event {:event/type :zone-groups/remove :group-id :group-balcony}
                            :choice {:key :retarget-to :label "Send its cues to:"
                                     :options [{:value :all :text "All"} {:value :left :text "Left"}]}
                            :choice-value :all})
        picked (pipeline/run-event choosing {:event/type :ui/update-dialog-data :dialog-id :confirm
                                             :updates {:choice-value :fx/event} :fx/event :left})]
    (is (= :left (get-in picked [:ui :dialogs :confirm :choice-value])))
    (is (= {:event/type :zone-groups/remove :group-id :group-balcony :retarget-to :left}
           (:dispatch (ui-handlers/handle {:event/type :ui/confirm :state picked}))))))

(deftest update-dialog-data-writes-no-co-effects-test
  (let [dialog (fn [state] (get-in state [:ui :dialogs :cue-chain-editor]))
        renamed (assoc (dialog base-state) :editing-name? true)
        rename {:event/type :ui/update-dialog-data :dialog-id :cue-chain-editor :editing-name? true}
        carried {:time 1000 :fx/context nil :fresh-learn-id #uuid "00000000-0000-0000-0000-0000000a0001"
                 :history/description "Forged" :history/coalesce-key :forged :history/skip? true
                 :source-trigger {:type :trigger-cue :target (tg/ck 0 0)} :source-input {:type :midi :note 60}}]
    (testing "the co-effects and the meta keys an event can carry stay out of the dialog (improvement review 2026-12-03, 02 #10)"
      (is (= renamed (dialog (:state (events/handle-event-pipeline (merge rename carried {:state base-state}))))))
      (testing ", and a press's id, which the pipeline lets through only while its press is open"
        (is (= renamed (dialog (:state (ui-handlers/handle (merge rename carried {:history/gesture-id #uuid "00000000-0000-0000-0000-0000000a0002"
                                                                                  :state base-state}))))))))
    (testing "through the pipeline's own co-effects"
      (state/init-state! base-state)
      (events/event-handler rename)
      (is (= renamed (dialog (state/get-raw-state))) "no :time"))
    (testing "an editor's own fields still go in, at the top or in :updates"
      (is (= "Balcony" (get-in (:state (ui-handlers/handle {:event/type :ui/update-dialog-data :dialog-id :zone-group-editor
                                                            :name "Balcony" :time 1000 :state base-state}))
                               [:ui :dialogs :zone-group-editor :name]))))))

(deftest reveal-projector-opens-its-card-test
  (let [state (-> base-state
                  (assoc-in [:projectors :p1] {:name "Laser R" :host "10.0.0.1"})
                  (assoc-in [:ui :active-tab] :grid)
                  (assoc-in [:projector-ui :active-virtual-projector] :vp-1))
        out (:state (ui-handlers/handle {:event/type :ui/reveal-projector :projector-id :p1 :state state}))]
    (is (= :projectors (get-in out [:ui :active-tab])) "the Projectors tab")
    (is (= :p1 (get-in out [:projector-ui :active-projector])) "with its card selected")
    (is (nil? (get-in out [:projector-ui :active-virtual-projector])))
    (testing "a laser that is gone: the tab, nothing selected anew"
      (let [out (:state (ui-handlers/handle {:event/type :ui/reveal-projector :projector-id :gone :state state}))]
        (is (= :projectors (get-in out [:ui :active-tab])))
        (is (nil? (get-in out [:projector-ui :active-projector])))))
    (is (not= {} (ui-handlers/handle {:event/type :ui/reveal-projector :state base-state})) "no id: still a handler's answer")))

(deftest set-cell-zone-writes-a-target-test
  (let [state (-> base-state
                  (assoc-in [:config :preview :grid-cells] [{:target nil} {:target :graphics}])
                  (assoc-in [:ui :preview-zone-selector-open] 1))
        out (:state (ui-handlers/handle {:event/type :preview/set-cell-zone :cell-index 1 :target :auto.laser/p1 :state state}))]
    (is (= {:target :auto.laser/p1} (get-in out [:config :preview :grid-cells 1])))
    (is (nil? (get-in out [:ui :preview-zone-selector-open])) "and the picker closes")
    (is (= {:target nil}
           (get-in (ui-handlers/handle {:event/type :preview/set-cell-zone :cell-index 1 :target nil :state state})
                   [:state :config :preview :grid-cells 1]))
        "the master view")
    (testing "a bigger layout fills its new cells with targets"
      (let [cells (get-in (ui-handlers/handle {:event/type :preview/set-grid-layout :fx/event "3x2" :state state})
                          [:state :config :preview :grid-cells])]
        (is (= 6 (count cells)))
        (is (= [{:target nil} {:target :graphics}] (subvec cells 0 2)) "the cells it had stay as they were")
        (is (every? #(contains? % :target) (subvec cells 2)))))))

(deftest preview-cell-config-reads-the-cells-target-test
  (let [ctx (fx/create-context (assoc-in base-state [:config :preview :grid-cells]
                                         [{:target nil} {:target :graphics} {:target :auto.laser/p1}])
                               state/cache-factory)]
    (is (= [{:target nil} {:target :graphics} {:target :auto.laser/p1}]
           (mapv #(fx/sub-ctx ctx subs/preview-cell-config %) (range 3))))
    (is (= {:target nil} (fx/sub-ctx ctx subs/preview-cell-config 9)) "a cell past the end: the master view")))

(deftest preview-grid-layout-keeps-cells-and-fills-new-ones-in-turn-test
  (let [kept [{:target :x} {:target :y}]
        state (-> base-state
                  (assoc :zone-groups {})
                  (assoc-in [:config :preview :grid-cells] kept))
        cells (get-in (:state (ui-handlers/handle {:event/type :preview/set-grid-layout :fx/event "3x3" :state state}))
                      [:config :preview :grid-cells])]
    (is (vector? cells))
    (is (= (into kept (map (fn [t] {:target t}))
                 [:auto/left :auto/right :auto/center :all :auto/left :auto/right :auto/center])
           cells))
    (is (= [{:target nil} {:target :all}]
           (get-in (:state (ui-handlers/handle {:event/type :preview/set-grid-layout :fx/event "2x1"
                                                :state (assoc-in state [:config :preview :grid-cells] [])}))
                   [:config :preview :grid-cells])))))
