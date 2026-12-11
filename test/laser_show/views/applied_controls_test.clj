(ns laser-show.views.applied-controls-test
  "Which views wrap which show-lock refused controls in applied-control
   (views/components/applied_value.clj) or commit-field, as descriptions on
   a real context (test-support.desc): each row's control is bound to its
   address, shows the stored value, and its edit is an event the show lock
   refuses; run with the lock off (desc/run), the edit applies: the same
   control, rendered again, shows it. And in each view no native control
   sends a refused event of its own, unwrapped: it would go on showing an
   edit the lock refused.
   That check sees only what renders here: the views and states below (a
   table cell only where a test calls its cell factory's :describe, as for
   the Shows table's Sync), and what a change prop sends: its event map, or
   what its function dispatches when called once with a value the control
   could take (another item, the box unticked, one more character). A
   function that sends only for some other value, that reads the JavaFX
   event it is given (commit-field's text fields throw on the probe), and
   what an :on-created or other listener installs, it can't see.
   What the adapter does on each kind of control is
   laser-show.ui-test.applied-value-test's; each feature's UI test keeps one
   refusal through it."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.step-grid :as step-grid-handlers]
            [laser-show.events.show-lock :as show-lock]
            [laser-show.output.driver :as driver]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.commit-field :as commit-field]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]
            [laser-show.views.dialogs.effect-chain-editor :as effect-editor]
            [laser-show.views.dialogs.step-grid-editor :as step-grid-dialog]
            [laser-show.views.dialogs.timeline-cue-editor :as timeline-dialog]
            [laser-show.views.dialogs.zone-pattern-editor :as zone-pattern-dialog]))

(def ^:private native-controls
  #{:check-box :radio-button :toggle-button :combo-box :choice-box :slider :spinner :color-picker
    :check-menu-item :radio-menu-item :text-field})

(def ^:private change-props
  [:on-selected-changed :on-value-changed :on-action :on-text-changed])

(defn- refused?
  [state event]
  (let [result ((show-lock/wrap-show-lock (fn [_] {:state ::handled}))
                (assoc event :state (assoc-in state [:ui :show-lock?] true)))]
    (not= ::handled (:state result))))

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
                             (catch Exception _ nil)))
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

(def ^:private pattern-id
  #uuid "00000000-0000-0000-0000-0000000000c1")

(def ^:private cycle-id
  #uuid "00000000-0000-0000-0000-0000000000d1")

(defn- lasers
  [state]
  (assoc state :projectors
         (into {} (for [[id n] [[:a 1] [:b 2] [:c 3]]]
                    [id {:name (str "Laser " (str/upper-case (name id))) :host (str "10.0.0." n) :port 7255
                         :service-id 1 :enabled? true :zone-groups [] :exclude-from-all? false
                         :output-config {:color-bit-depth 8 :xy-bit-depth 16}}]))))

(defn- pattern-window
  [pattern mode]
  (cond-> (-> (desc/starter-state)
              (assoc-in [:chains :cue-chains [0 0] :zone-patterns] [(assoc pattern :id pattern-id)])
              (desc/run {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}}))
    (= :numeric mode) (desc/run {:event/type :chain/set-ui-mode :domain :cue-zone-patterns :entity-key [0 0] :effect-path [0]
                                 :effect-instance-id pattern-id :mode :numeric})))

(def ^:private alternate
  (zone-patterns/preset-instance :alternate :cue))

(def ^:private wave
  {:type :triangle :active? true :min -2.0 :max 2.0 :period 2.0})

(def ^:private keyframed
  (assoc alternate :keyframe-modulator
         {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop :selected-keyframe 1
          :keyframes [{:position 0.0 :params (:params alternate) :interpolation :linear}
                      {:position 1.0 :params (assoc (:params alternate) :rate 2.0) :interpolation :linear}]}))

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
               (assoc-in [:projectors :a :tags] #{:crowd-scanning})
               (assoc-in [:projector-ui :active-projector] :a))
    :tab :projectors
    :rows (row-maps
           [["rig-card-enable-a" [:projector :a :enabled?] true false :projectors/set-enabled]
            ["rig-card-enable-b" [:projector :b :enabled?] true false :projectors/set-enabled]
            ["projector-tag-graphics" [:projector :a :tags :graphics] false true :projectors/set-tag]
            ["projector-tag-crowd-scanning" [:projector :a :tags :crowd-scanning] true false :projectors/set-tag]
            ["projector-exclude-from-all" [:projector :a :exclude-from-all?] false true :projectors/set-exclude-from-all]
            ["projector-name-field" [:projector :a :name] "Laser A" "Laser A!" :projectors/update-settings]
            ["rig-middle-choice" [:rig :middle] :split :both :rig/set-middle]
            ["rig-split-width-slider" [:rig :split-width] 0.75 0.6 :rig/set-split-width]])}))

(def ^:private choice-descriptor
  {:id :test/ui-b-choice :name "Choice test" :api 1 :transport :other
   :fields [{:key :host :label "Host" :type :host :required? true}
            {:key :order :label "Session tag byte order" :type :choice :options [[:be "BE"] [:le "LE"]] :default :be}
            {:key :fast :label "Fast" :type :boolean}]
   :open (fn [_ _] {}) :send-frame! (fn [_ _]) :close! (fn [_])})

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
                                                 :tags #{} :enabled? true :scan-rate 25000}}))]
      (check-view!
       {:view "an add-on driver's choice and check box"
        :state (assoc-in state [:projector-ui :active-projector] :choice)
        :tab :projectors
        :rows (row-maps [["driver-field-order" nil :be :le :projectors/update-driver-config]
                        ["driver-field-fast" nil false true :projectors/update-driver-config]])})
      (check-view!
       {:view "LSPS's port"
        :state (assoc-in state [:projector-ui :active-projector] :bridge)
        :tab :projectors
        :rows [{:commit true :id "driver-field-port" :value "7266" :edit "7300" :event :projectors/update-driver-config}]}))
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
             {:commit true :id "vibe-name-field" :value "Shapes" :edit "Warm-up" :event :vibe/rename}]})
    (check-view!
     {:view "a FLASH slot's Solo"
      :state (assoc-in state [:ui :vibes :slot] :flash-cue)
      :tab :vibes
      :rows (row-maps [["vibe-solo" [:vibe-1 :flash :solo?] true false :vibe/set-option]])})))

(deftest pattern-window-test
  (let [dialog {:fx/type zone-pattern-dialog/zone-pattern-editor-dialog}]
    (check-view!
     {:view "the pattern window, Visual: Follows the pattern pads, Moves"
      :state (pattern-window alternate :visual)
      :desc dialog
      :rows (row-maps [["zone-pattern-follow-pads" nil true false :chain/update-param]
                      ["zone-pattern-source-picture" nil false true :chain/update-param]
                      ["choice-style" nil :alternate :chase :chain/update-param]])})
    (check-view!
     {:view "the pattern window, Numeric"
      :state (pattern-window alternate :numeric)
      :desc dialog
      :rows (row-maps [["param-follow-pads-check" nil true false :chain/update-param]
                      ["param-rate-slider" nil 1.0 3.0 :chain/update-param]
                      ["param-step-on-choice" nil :clock :hit :chain/update-param]
                      ["choice-path" nil :loop :bounce :chain/update-param]
                      ["modulate-rate" nil false true :modulator/toggle]])})
    (check-view!
     {:view "a modulator's fields and its type"
      :state (pattern-window (assoc-in alternate [:params :offset] wave) :numeric)
      :desc dialog
      :rows (conj (row-maps [["modulate-offset" nil true false :modulator/toggle]
                             ["modulator-offset-period" nil 2.0 3.0 :modulator/update-param]
                             ["modulator-offset-time-unit" nil :beats :seconds :modulator/update-param]])
                  {:id "modulator-type-offset" :value #(= :triangle (:id %)) :edit {:id :sine}
                   :shows #(= :sine (:id %)) :event :modulator/set-type})})
    (check-view!
     {:view "the keyframe settings, and the selected keyframe's value"
      :state (pattern-window keyframed :numeric)
      :desc dialog
      :rows (row-maps [["keyframe-period" nil 4.0 4.25 :keyframe/update-setting]
                      ["keyframe-restart-on" nil :own :hit :keyframe/update-setting]
                      ["keyframe-interp" nil :linear :exp-grow :keyframe/set-interpolation]
                      ["param-rate-slider" nil 2.0 3.0 :keyframe/update-param]
                      ["keyframe-enabled" nil true false :keyframe/toggle-enabled]])})))

(deftest map-cycle-and-pad-bars-test
  (let [state (-> (desc/starter-state) lasers
                  (assoc-in [:chains :cue-chains [0 0] :zone-patterns] [(assoc alternate :id pattern-id)])
                  (assoc-in [:chains :effect-chains [1 2]] {:active? true :items [(assoc (zone-patterns/cycle-instance) :id cycle-id)]}))]
    (check-view!
     {:view "the Map cycle's cell: Every"
      :state (desc/run state {:event/type :effect-chain/open-editor :col 1 :row 2})
      :desc {:fx/type effect-editor/effect-chain-editor-dialog}
      :rows (row-maps [["map-cycle-every" nil 0.25 0.5 :chain/update-param]])})
    (check-view!
     {:view "the grid's pad strip: Switch on the bar, on a map pad, a pattern pad and CYCLE"
      :state state
      :tab :grid
      :rows (row-maps [["zone-map-chip-odd-even-bar" [:zone-map-pad :map/odd-even :bar?] false true :zone-map/set-pad-bar]
                      ["pattern-chip-chase-bar" [:pattern-pad :chase :bar?] false true :pattern-pads/set-pad-bar]
                      ["zone-map-chip-cycle-bar" [:zone-map-pad :cycle :bar?] false true :zone-map/set-pad-bar]])})))

(deftest targets-test
  (let [state (-> (desc/starter-state)
                  (assoc-in [:chains :cue-chains [0 0] :items 0 :target] :zone/a)
                  (desc/run {:event/type :cue-chain/open-editor :col 0 :row 0}))
        item (get-in state [:chains :cue-chains [0 0] :items 0 :id])
        set-target {:event/type :cue-chain/set-item-target :col 0 :row 0 :item-id item}]
    (check-view!
     {:view "an item's target chip, Combine too"
      :state state
      :desc {:fx/type cue-editor/cue-chain-editor-dialog}
      :rows (row-maps [[nil [set-target :zone/a] true false :cue-chain/set-item-target]
                      [nil [set-target :zone/b] false true :cue-chain/set-item-target]])})
    (check-view!
     {:view "a zone map's override"
      :state (-> (desc/starter-state)
                 (assoc-in [:zone-maps :map/custom-1] {:name "Sweep" :lanes [:auto/left :auto/right] :overrides {:zone/a :all}})
                 (assoc-in [:ui :zone-maps :selected] :map/custom-1))
      :tab :zones
      :rows [{:id "zone-map-override-zone-a" :address [:map/custom-1 :override :zone/a] :value :zone/a :edit :zone/b
              :event :zone-maps/set-override
              :moves-to {:id "zone-map-override-zone-b" :address [:map/custom-1 :override :zone/b]}}]})))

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
                                  :timeline/start 0.0 :timeline/duration 4.0 :track-id :t1}]}))
             (desc/run {:event/type :shows/open-editor :show-id show-id}))
         events))

(deftest timeline-window-test
  (let [dialog {:fx/type timeline-dialog/timeline-cue-editor-dialog}
        cue-target {:event/type :timeline/set-cue-target :show-id show-id}
        track-target {:event/type :timeline/set-track-target :show-id show-id :track-id :t1}
        clip-target {:event/type :timeline/set-clip-target :show-id show-id :item-id :clip-a}]
    (check-view!
     {:view "the timeline window: the show's Target, a track's, the inspector's Follow"
      :state (timeline-window)
      :desc dialog
      :rows (row-maps [[nil [cue-target :zone/a] false true :timeline/set-cue-target]
                      [nil [track-target :zone/a] false true :timeline/set-track-target]
                      ["timeline-chase-mtc" [:show show-id :sync :mtc] false true :shows/set-sync]])})
    (check-view!
     {:view "a clip selected: its Target in the inspector"
      :state (timeline-window {:event/type :timeline/select-items :show-id show-id :ids [:clip-a]})
      :desc dialog
      :rows (row-maps [[nil [clip-target :zone/b] false true :timeline/set-clip-target]])})
    (check-view!
     {:view "a track selected: its Target in the inspector"
      :state (timeline-window {:event/type :timeline/select-track :show-id show-id :track-id :t1})
      :desc dialog
      :rows (row-maps [[nil [track-target :zone/b] false true :timeline/set-track-target]])})))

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

(defn- shown-grid
  [state event]
  (dissoc ((step-grid-handlers/wrap-step-grid-control-target identity) (assoc event :state state)) :state))

(deftest step-grid-window-test
  (check-view!
   {:view "the step grid window: its length, Rate, Moves, Follows the pattern pads"
    :state (desc/run (desc/starter-state)
                     {:event/type :step-grid/open :target {:domain :cue-zone-patterns :entity-key [0 0]} :create-first? true})
    :desc {:fx/type step-grid-dialog/step-grid-editor-dialog}
    :place shown-grid
    :rows (conj (row-maps [["param-rate-slider" nil 2.0 3.0 :chain/update-param]
                           ["zone-pattern-source-picture" nil false true :chain/update-param]
                           ["step-grid-follow-pads" nil false true :chain/update-param]])
                {:commit true :id "step-grid-length" :value "8" :edit "16" :event :step-grid/set-length})}))
