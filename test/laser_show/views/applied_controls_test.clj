(ns laser-show.views.applied-controls-test
  "Which views wrap show-lock-refused controls in applied-control or commit-field, as
   descriptions on a real context: each shows the stored value and edits by an event the
   lock refuses, which with the lock off applies. It sees only what renders here and
   what a change prop sends once; the adapter's own behaviour is applied-value-test's."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.output.driver :as driver]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.components.text :as text]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]
            [laser-show.views.dialogs.effect-chain-editor :as effect-editor]
            [laser-show.views.dialogs.reroute-editor :as reroute-dialog]
            [laser-show.views.dialogs.step-grid-editor :as step-grid-dialog]
            [laser-show.views.dialogs.timeline-cue-editor :as timeline-dialog]))

(def ^:private native-controls
  #{:check-box :radio-button :toggle-button :combo-box :choice-box :slider :spinner :color-picker
    :check-menu-item :radio-menu-item :text-field text/combo-box})

(def ^:private change-props
  [:on-selected-changed :on-value-changed :on-action :on-text-changed])

(defn- refused?
  [state event]
  (let [result ((show-lock/wrap-show-lock handlers/handle-event)
                (assoc event :state (-> state (assoc-in [:ui :show-lock?] true) (assoc-in [:ui :show-lock-notice] nil))))]
    (some? (get-in result [:state :ui :show-lock-notice]))))

(defn- edit-event
  [{:keys [on-change desc]} v]
  (if on-change
    (on-change v)
    (some-> (get-in desc [:gesture :on-value-changed]) (assoc :fx/event v))))

(defn- wrapped
  [tree {:keys [id address]}]
  (filterv #(and (or (nil? id) (= id (get-in % [:desc :id])))
                 (or (nil? address) (= address (:address %))))
           (desc/components tree applied-value/applied-control)))

(defn- committing
  [tree id]
  (filterv #(= id (:id %)) (desc/components tree commit-field/commit-field)))

(defn- probe
  [d prop]
  (case prop
    :on-selected-changed (not (:selected d))
    :on-value-changed (let [v (:value d)]
                        (cond
                          (seq (:items d)) (if-some [other (first (remove #{v} (:items d)))] other v)
                          (number? v) (inc v)
                          :else v))
    :on-text-changed (str (:text d) "1")
    nil))

(defn- sent
  [d prop]
  (let [handler (get d prop)]
    (cond
      (map? handler) [handler]
      (fn? handler) (let [out (atom [])]
                      (with-redefs [events/dispatch! (fn [e] (swap! out conj e) nil)]
                        (try (handler (probe d prop))
                             (catch Exception e
                               (when-not (= :text-field (:fx/type d))
                                 (throw (ex-info "this control's handler can't be asked what it sends"
                                                 (select-keys d [:fx/type :id]) e))))))
                      @out)
      :else [])))

(defn- unwrapped-refused
  [state tree]
  (for [d (desc/descs tree)
        :when (contains? native-controls (:fx/type d))
        :when (not (contains? (:user-data d) :address))
        p change-props
        event (sent d p)
        :when (and (map? event) (:event/type event) (refused? state event))]
    [(:fx/type d) (:id d) p (:event/type event)]))

(defn- check-view!
  [{:keys [view state tab desc rows place]}]
  (testing view
    (let [render (fn [s] (if tab (desc/main-window s tab) (desc/render (desc/context s) desc)))
          tree (render state)
          after (fn [e] (render (desc/run state (cond->> e place (place state)))))]
      (is (empty? (unwrapped-refused state tree)) "no native control sends a refused event unwrapped")
      (doseq [{:keys [id address value edit event commit shows moves-to] :as row} rows
              :let [shown? #(if (fn? shows) (shows %) (= edit %))]]
        (testing (or id (pr-str address))
          (if commit
            (let [fields (committing tree id)]
              (is (= 1 (count fields)) "a commit-field")
              (doseq [{:keys [text on-commit]} fields]
                (is (= value text) "shows the stored text")
                (let [e (on-commit edit)]
                  (is (= event (:event/type e)))
                  (is (refused? state e) "the lock refuses its edit")
                  (is (= [edit] (map :text (committing (after e) id))) "unlocked, the edit applies"))))
            (let [controls (wrapped tree row)]
              (is (seq controls) "wrapped in applied-control")
              (doseq [c controls]
                (is (if (fn? value) (value (:value c)) (= value (:value c))) "shows the stored value")
                (let [e (edit-event c edit)
                      now (wrapped (after e) (merge row moves-to))]
                  (is (= event (:event/type e)))
                  (is (refused? state e) "the lock refuses its edit")
                  (is (and (seq now) (every? #(shown? (:value %)) now)) "unlocked, the edit applies"))))))))))

(defn- lasers
  [state]
  (assoc state :projectors
         (into {} (for [[id n] [[:a 1] [:b 2] [:c 3]]]
                    [id {:name (str "Laser " (str/upper-case (name id))) :host (str "10.0.0." n) :port 7255
                         :service-id 1 :enabled? true :zone-groups [] :exclude-from-all? false
                         :output-config {:color-bit-depth 8 :xy-bit-depth 16}}]))))

(defn- row-maps [vs] (mapv #(zipmap [:id :address :value :edit :event] %) vs))

(def ^:private refused-edit
  {:event/type :projectors/set-enabled :projector-id :a :enabled? false})

(deftest the-guard-sees-a-function-change-handler-test
  (let [state (desc/starter-state)
        tree (desc/render (desc/context state)
                          {:fx/type :v-box
                           :children [{:fx/type :combo-box :id "fn-combo" :value :a :items [:a :b]
                                       :on-value-changed (fn [v] (when (= :b v) (events/dispatch! refused-edit)))}
                                      {:fx/type :check-box :id "fn-check" :selected true
                                       :on-selected-changed (fn [_] (events/dispatch! {:event/type :ui/set-active-tab :tab-id :grid}))}
                                      {:fx/type :text-field :id "fn-field" :text ""
                                       :on-text-changed (fn [t] (when (seq t) (events/dispatch! refused-edit)))}
                                      {:fx/type :button :id "fn-button"
                                       :on-action (fn [_] (events/dispatch! refused-edit))}]})]
    (is (= [[:combo-box "fn-combo" :on-value-changed :projectors/set-enabled]
            [:text-field "fn-field" :on-text-changed :projectors/set-enabled]]
           (vec (unwrapped-refused state tree)))
        "a native control whose function sends a refused event, given a value it could take; a button shows none")))

(deftest projectors-tab-test
  (check-view!
   {:view "the Projectors tab: the strip's On box, the inspector, the rig settings"
    :state (-> (desc/starter-state) lasers
               (desc/run {:event/type :addons/loaded :addons [] :drivers (driver/descriptors)})
               (assoc-in [:projectors :a :tags] #{:crowd-scanning})
               (assoc-in [:projector-ui :active-projector] :a))
    :tab :projectors
    :rows (into
           [{:commit true :id "projector-host-field" :value "10.0.0.1" :edit "10.0.0.50" :event :projectors/update-driver-config}
            {:commit true :id "projector-port-field" :value "7255" :edit "7300" :event :projectors/update-driver-config}
            {:commit true :id "projector-service-field" :value "1" :edit "2" :event :projectors/update-driver-config}
            {:commit true :id "projector-scan-rate-field" :value "25000" :edit "30000" :event :projectors/update-settings}]
           (row-maps
            [["rig-card-enable-a" [:projector :a :enabled?] true false :projectors/set-enabled]
             ["rig-card-enable-b" [:projector :b :enabled?] true false :projectors/set-enabled]
             ["projector-tag-graphics" [:projector :a :tags :graphics] false true :projectors/set-tag]
             ["projector-tag-crowd-scanning" [:projector :a :tags :crowd-scanning] true false :projectors/set-tag]
             ["projector-exclude-from-all" [:projector :a :exclude-from-all?] false true :projectors/set-exclude-from-all]
             ["projector-name-field" [:projector :a :name] "Laser A" "Laser A!" :projectors/update-settings]
             ["rig-middle-choice" [:rig :middle] :split :both :rig/set-middle]
             ["rig-split-width-slider" [:rig :split-width] 0.75 0.6 :rig/set-split-width]]))}))

(def ^:private choice-descriptor
  {:id :test/ui-b-choice :name "Choice test" :transport :other
   :fields [{:key :host :label "Host" :type :host :required? true}
            {:key :order :label "Session tag byte order" :type :choice :options [[:be "BE"] [:le "LE"]] :default :be}
            {:key :fast :label "Fast" :type :boolean}]
   :open (fn [_ _] {}) :send-frame! (fn [_ _ _]) :close! (fn [_])})

(deftest driver-fields-test
  (driver/register! choice-descriptor)
  (try
    (let [state (-> (desc/starter-state)
                    (desc/run {:event/type :addons/loaded :addons [] :drivers (driver/descriptors)})
                    (assoc :projectors {:choice {:name "Choice" :driver :test/ui-b-choice :driver-config {:order :be}
                                                 :stable-id [:manual :test/ui-b-choice :choice] :zone-groups []
                                                 :enabled? false :scan-rate 25000}
                                        :bridge {:name "Bridge" :driver :lsps
                                                 :driver-config {:host "127.0.0.1" :port 7266 :max-packet-bytes 1400}
                                                 :stable-id [:manual :lsps :bridge] :zone-groups [] :exclude-from-all? false
                                                 :tags #{} :enabled? true :scan-rate 25000 :lead-ms 30}
                                        :laser {:name "Laser" :host "10.0.0.5" :port 7255 :zone-groups [] :enabled? false}}))]
      (check-view!
       {:view "an add-on driver's choice and check box"
        :state (assoc-in state [:projector-ui :active-projector] :choice)
        :tab :projectors
        :rows (row-maps [["driver-field-order" nil :be :le :projectors/update-driver-config]
                        ["driver-field-fast" nil false true :projectors/update-driver-config]])})
      (check-view!
       {:view "LSPS's port, and its lead, as it reads its bridge's queue"
        :state (assoc-in state [:projector-ui :active-projector] :bridge)
        :tab :projectors
        :rows [{:commit true :id "driver-field-port" :value "7266" :edit "7300" :event :projectors/update-driver-config}
               {:commit true :id "projector-lead-field" :value "30" :edit "40" :event :projectors/update-settings}]})
      (is (nil? (desc/by-id (desc/main-window (assoc-in state [:projector-ui :active-projector] :laser) :projectors)
                            "projector-lead-note"))
          "IDN has no queue, so no lead"))
    (finally
      (driver/unregister! :test/ui-b-choice))))

(deftest zone-groups-tab-test
  (let [state (-> (desc/starter-state) lasers
                  (assoc-in [:projectors :b :zone-groups] [:graphics])
                  (assoc-in [:zone-groups :group-balcony] {:id :group-balcony :name "Balcony" :description "" :color "#123456"})
                  (assoc-in [:virtual-projectors :vp1] {:name "VP 1" :parent-projector-id :a :zone-groups []}))]
    (check-view!
     {:view "All's member boxes"
      :state (desc/run state {:event/type :zone-groups/select :group-id :all})
      :tab :zones
      :rows (row-maps [[nil [:all :a] true false :projectors/set-exclude-from-all]])})
    (check-view!
     {:view "your group's: a laser's and a virtual projector's"
      :state (desc/run state {:event/type :zone-groups/select :group-id :group-balcony})
      :tab :zones
      :rows (row-maps [[nil [:group-balcony :a] false true :projectors/toggle-zone-group]
                      [nil [:group-balcony :vp1] false true :projectors/vp-toggle-zone-group]])})))

(deftest vibes-tab-test
  (let [state (desc/starter-state)]
    (check-view!
     {:view "a vibe's options and its name"
      :state state
      :tab :vibes
      :rows [{:id "vibe-allow-audience" :address [:vibe-1 :allow-audience?] :value false :edit true :event :vibe/set-option}
             {:id "vibe-in-order" :address [:vibe-1 :hit :select] :value false :edit true :event :vibe/set-option}
             {:commit true :id "vibe-name-field" :value "Shapes" :edit "Warm-up" :event :vibe/rename}]})
    (check-view!
     {:view "a FLASH slot's Solo"
      :state (assoc-in state [:ui :vibes :slot] :flash-cue)
      :tab :vibes
      :rows (row-maps [["vibe-solo" [:vibe-1 :flash :solo?] true false :vibe/set-option]])})))

(deftest targets-test
  (let [state (-> (desc/starter-state)
                  (tg/assoc-cue-in [0 0] [:items 0 :target] :auto/left)
                  (desc/run {:event/type :cue-chain/open-editor :col 0 :row 0}))
        item (get-in state (tg/cue-path state [0 0] :items 0 :id))
        set-target {:event/type :cue-chain/set-item-target :cue-key (tg/ck 0 0) :item-id item}]
    (check-view!
     {:view "an item's target chip, Combine too"
      :state state
      :desc {:fx/type cue-editor/cue-chain-editor-dialog}
      :rows (row-maps [[nil [set-target :auto/left] true false :cue-chain/set-item-target]
                      [nil [set-target :auto/right] false true :cue-chain/set-item-target]])})))

(deftest effects-cell-list-test
  (let [reroute {:id :rr :effect-id :reroute :enabled? true :params {:table {:auto/left :auto/right}}}
        cell (tg/fx-list 4 2)]
    (check-view!
     {:view "an effects cell's list: a Reroute's Enabled box, and its group's"
      :state (-> (desc/starter-state)
                 (tg/with-fx [4 2] {:active? true :items [reroute {:id :g :type :group :items [(assoc reroute :id :in-group)]}]})
                 (desc/run {:event/type :effect-chain/open-editor :col 4 :row 2}))
      :desc {:fx/type effect-editor/effect-chain-editor-dialog}
      :rows (row-maps [[nil [cell :rr :enabled?] true false :list/set-enabled]
                       [nil [cell :g :enabled?] true false :list/set-enabled]
                       [nil [cell :in-group :enabled?] true false :list/set-enabled]])})))

(def ^:private show-id
  #uuid "00000000-0000-0000-0000-0000000000e1")

(defn- timeline-window
  [& events]
  (apply desc/run
         (-> (desc/starter-state)
             (assoc-in (shows/show-path show-id)
                       (model/normalize-timeline-cue
                        {:editor-type :timeline :name "Show" :timeline/tempo-bpm 120.0
                         :tracks [{:id :t1 :type :track}]
                         :items [{:id :clip-a :type :preset :preset-id :circle
                                  :timeline/start 0.0 :timeline/duration 4.0 :track-id :t1}
                                 {:id :clip-b :type :preset :preset-id :circle :params {:radius 0.9}
                                  :timeline/start 4.0 :timeline/duration 4.0 :track-id :t1}]}))
             (desc/run {:event/type :shows/open-editor :show-id show-id}))
         events))

(deftest timeline-window-test
  (let [dialog {:fx/type timeline-dialog/timeline-cue-editor-dialog}
        cue-target {:event/type :timeline/set-cue-target :show-id show-id}
        track-target {:event/type :timeline/set-track-target :show-id show-id :track-id :t1}
        clip-target {:event/type :timeline/set-clip-target :show-id show-id :clip-ids #{:clip-a}}]
    (check-view!
     {:view "the timeline window: the show's Target, a track's, the inspector's Follow"
      :state (timeline-window)
      :desc dialog
      :rows (row-maps [[nil [cue-target :auto/left] false true :timeline/set-cue-target]
                      [nil [track-target :auto/left] false true :timeline/set-track-target]
                      ["timeline-chase-mtc" [:show show-id :sync :mtc] false true :shows/set-sync]])})
    (check-view!
     {:view "a clip selected: its Target in the inspector"
      :state (timeline-window {:event/type :timeline/select-items :show-id show-id :ids [:clip-a]})
      :desc dialog
      :rows (row-maps [[nil [clip-target :auto/right] false true :timeline/set-clip-target]])})
    (check-view!
     {:view "two clips selected: their Target in the inspector"
      :state (timeline-window {:event/type :timeline/select-items :show-id show-id :ids [:clip-a :clip-b]})
      :desc dialog
      :rows (row-maps [[nil [(assoc clip-target :clip-ids #{:clip-a :clip-b}) :auto/right] false true :timeline/set-clip-target]])})
    (check-view!
     {:view "a track selected: its Target in the inspector"
      :state (timeline-window {:event/type :timeline/select-track :show-id show-id :track-id :t1})
      :desc dialog
      :rows (row-maps [[nil [track-target :auto/right] false true :timeline/set-track-target]])})))

(defn- cell
  [state column row-id]
  (let [tree (desc/main-window state :shows)
        describe (some #(get-in % [:refs column :cell-factory :describe]) (desc/descs tree))
        row (some #(some (fn [r] (when (= row-id (:id r)) r)) (get-in % [:props :rows])) (desc/descs tree))]
    (:graphic (describe row))))

(deftest shows-table-sync-test
  (let [state (timeline-window)]
    (check-view!
     {:view "the Shows table's Sync cell, as its cell factory describes it"
      :state state
      :desc (cell state :sync show-id)
      :rows (row-maps [[(str "shows-sync-tc-" show-id) [:show show-id :sync :mtc] false true :shows/set-sync]])})))

(deftest step-grid-window-test
  (check-view!
   {:view "the steps window: its length, Rate, Step on"
    :state (desc/run (desc/starter-state) {:event/type :target-steps/add :cue-key (tg/ck 0 0)})
    :desc {:fx/type step-grid-dialog/step-grid-editor-dialog}
    :rows (conj (row-maps [["param-rate-slider" nil 2.0 3.0 :step-grid/set-setting]
                           ["param-step-on-choice" nil :clock :hit :step-grid/set-setting]])
                {:commit true :id "step-grid-length" :value "8" :edit "16" :event :step-grid/set-length})}))

(deftest reroute-window-test
  (let [state (-> (desc/starter-state)
                  lasers
                  (desc/run {:event/type :reroute/add-to-cue :cue-key (tg/ck 0 0)}))
        tree (desc/render (desc/context state) {:fx/type reroute-dialog/reroute-editor-dialog})
        add-event (:on-action (desc/by-id tree "reroute-add-row"))]
    (is (= :chain/edit-ref-table (:event/type add-event)))
    (is (refused? state add-event) "the lock refuses + Add")
    (let [after (desc/render (desc/context (desc/run state add-event))
                             {:fx/type reroute-dialog/reroute-editor-dialog})]
      (is (some? (desc/by-id after "reroute-from-0")) "unlocked, + Add inserts a row"))))
