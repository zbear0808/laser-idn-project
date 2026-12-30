(ns laser-show.ui-test.setup-dialogs-test
  "Setup controls whose value arrives as the event's :fx/event: the Add
   Projector dialog, the zone group editor, a projector's name and the
   calibration brightness slider. The Add Projector dialog reopens blank
   after Add, Cancel or window close, and the projector panel's Port: label
   shows whole."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.idn.hello :as hello]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node Parent Scene]
           [javafx.scene.control Button Labeled TextField]
           [javafx.scene.input KeyCode]
           [javafx.stage WindowEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- with-projector!
  []
  (events/write-state! #(-> %
                            (assoc :projectors {:a {:name "Fake 1" :host "127.0.0.1" :port 7255 :service-id 1
                                                    :enabled? true :zone-groups [] :exclude-from-all? false
                                                    :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
                            (assoc-in [:projector-ui :active-projector] :a))))

(deftest add-projector-by-hand-test
  (let [robot (ui/robot)
        added #(some (fn [p] (when (= "10.0.0.5" (:host p)) p)) (vals (:projectors (state/get-raw-state))))]
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#projectors-add-manual-button")
    (ui/wait-for! #(ui/window-showing? "Add Projector"))
    (ui/assert-visible! "#add-projector-confirm-button")
    (ui/assert-disabled! "#add-projector-confirm-button")
    (ui/fill! robot "#add-projector-host-field" "10.0.0.5")
    (ui/wait-for! #(= "10.0.0.5" (get-in (state/get-raw-state) [:ui :dialogs :add-projector-manual :driver-config :host])))
    (ui/assert-enabled! "#add-projector-confirm-button")
    (ui/fill! robot "#add-projector-name-field" "Stage left")
    (ui/fill! robot "#add-projector-port-field" "7300")
    (ui/wait-for! #(= {:name "Stage left" :driver-config {:host "10.0.0.5" :port "7300"}}
                      (select-keys (get-in (state/get-raw-state) [:ui :dialogs :add-projector-manual]) [:name :driver-config])))
    (testing "a bad port is said under its field, and Add waits for a good one"
      (ui/fill! robot "#add-projector-port-field" "72x")
      (ui/assert-text! "#add-projector-port-field-error" "Port must be a whole number")
      (ui/wait-for! #(not (ui/enabled? "#add-projector-confirm-button")))
      (ui/fill! robot "#add-projector-port-field" "7300")
      (ui/wait-for! #(nil? (ui/query "#add-projector-port-field-error"))))
    (ui/assert-text! "#add-projector-service-field" "")
    (ui/fill! robot "#add-projector-service-field" "2")
    (ui/wait-for! #(= "2" (get-in (state/get-raw-state) [:ui :dialogs :add-projector-manual :driver-config :service-id])))
    (ui/wait-for! #(ui/enabled? "#add-projector-confirm-button"))
    (ui/click! robot "#add-projector-confirm-button")
    (ui/wait-for! #(some? (added)))
    (is (= {:name "Stage left" :host "10.0.0.5" :port 7300 :service-id 2 :enabled? false}
           (select-keys (added) [:name :host :port :service-id :enabled?]))
        "added off, like a scanned one")
    (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
    (ui/assert-text! "#projector-config-title" "Stage left")
    (ui/wait-for! #(some? (ui/query "#safety-never-set")))))

(deftest undo-of-add-shows-no-projector-test
  (let [robot (ui/robot)]
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(ui/visible? "#rig-empty"))
    (ui/click! robot "#projectors-add-manual-button")
    (ui/wait-for! #(ui/window-showing? "Add Projector"))
    (ui/fill! robot "#add-projector-host-field" "10.0.0.5")
    (ui/fill! robot "#add-projector-name-field" "Stage left")
    (ui/wait-for! #(= "Stage left" (get-in (state/get-raw-state) [:ui :dialogs :add-projector-manual :name])))
    (ui/click! robot "#add-projector-confirm-button")
    (ui/assert-text! "#projector-config-title" "Stage left")
    (let [id (get-in (state/get-raw-state) [:projector-ui :active-projector])]
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(empty? (:projectors (state/get-raw-state))))
      (ui/wait-for! #(ui/visible? "#rig-empty"))
      (ui/assert-no-node! "#projector-config-title")
      (ui/assert-no-node! "#projector-name-field")
      (is (nil? (get-in (state/get-raw-state) [:projector-ui :active-projector])))
      (testing "Redo brings its card back, and nothing is selected"
        (events/dispatch! {:event/type :edit/redo})
        (ui/wait-for! #(seq (ui/query-all (str "#rig-card-enable-" (name id)))))
        (ui/assert-text! "#projector-none-selected" "Click a card to set it up")
        (ui/assert-no-node! "#projector-config-title")))))

(deftest add-projector-closes-after-add-test
  (let [robot (ui/robot)
        with-host #(filterv (fn [p] (= "10.0.0.8" (:host p))) (vals (:projectors (state/get-raw-state))))]
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#projectors-add-manual-button")
    (ui/wait-for! #(ui/window-showing? "Add Projector"))
    (ui/fill! robot "#add-projector-host-field" "10.0.0.8")
    (ui/assert-enabled! "#add-projector-confirm-button")
    (ui/click! robot "#add-projector-confirm-button")
    (ui/wait-for! #(= 1 (count (with-host))))
    (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
    (is (= 1 (count (with-host))) "one click, one projector: no second click to make")
    (testing "Add Manual... starts blank again"
      (ui/click! robot "#projectors-add-manual-button")
      (ui/wait-for! #(ui/window-showing? "Add Projector"))
      (ui/assert-text! "#add-projector-host-field" "")
      (ui/assert-disabled! "#add-projector-confirm-button"))))

(deftest add-projector-warns-of-a-broadcast-host-test
  (let [robot (ui/robot)
        lasers #(count (:projectors (state/get-raw-state)))
        before (lasers)
        said "255.255.255.255 is a broadcast address: every unit that takes its packets draws this laser's picture, whatever that unit's own zone says."
        type-host! #(ui/fill! robot "#add-projector-host-field" %)
        open! (fn []
                (ui/click! robot "#projectors-add-manual-button")
                (ui/wait-for! #(ui/window-showing? "Add Projector")))]
    (ui/click! robot "#projectors-tab")
    (open!)
    (ui/fill! robot "#add-projector-name-field" "Stage left")
    (type-host! "255.255.255.255")
    (testing "under the host, whole, with Add on and the form as typed"
      (ui/assert-text! "#add-projector-host-warning" said)
      (ui/assert-enabled! "#add-projector-confirm-button")
      (ui/assert-text! "#add-projector-host-field" "255.255.255.255")
      (ui/assert-text! "#add-projector-name-field" "Stage left")
      (ui/wait-for! #(ui/on-fx-thread
                      (fn []
                        (let [^Labeled label (ui/query "#add-projector-host-warning")
                              ^Node button (ui/query "#add-projector-confirm-button")
                              bottom (.getMaxY (.localToScene button (.getBoundsInLocal button)))]
                          (and (>= (.getHeight label) (.prefHeight label (.getWidth label)))
                               (<= bottom (.getHeight (.getScene button)))))))))
    (testing "an edit of the host clears it"
      (type-host! "10.0.0.9")
      (ui/wait-for! #(nil? (ui/query "#add-projector-host-warning")))
      (ui/assert-enabled! "#add-projector-confirm-button"))
    (testing "Add adds it, and the dialog starts without the warning again"
      (type-host! "255.255.255.255")
      (ui/wait-for! #(some? (ui/query "#add-projector-host-warning")))
      (with-redefs [hello/check-unit (fn [host _ _] {:state :silent :address host})]
        (ui/click! robot "#add-projector-confirm-button")
        (ui/wait-for! #(= (inc before) (lasers)))
        (ui/wait-for! #(= [:silent] (map :state (vals (get-in (state/get-raw-state) [:rig-ui :reach]))))))
      (is (some #{"255.255.255.255"} (map :host (vals (:projectors (state/get-raw-state))))))
      (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
      (open!)
      (ui/assert-text! "#add-projector-host-field" "")
      (is (nil? (ui/query "#add-projector-host-warning"))))))

(deftest add-twice-before-a-render-adds-the-host-typed-last-once-test
  (let [robot (ui/robot)
        hosts #(map :host (vals (:projectors (state/get-raw-state))))]
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#projectors-add-manual-button")
    (ui/wait-for! #(ui/window-showing? "Add Projector"))
    (ui/fill! robot "#add-projector-host-field" "10.0.0.5")
    (ui/assert-enabled! "#add-projector-confirm-button")
    (let [before (count (hosts))
          field (ui/query "#add-projector-host-field")
          ^Scene scene (ui/on-fx-thread #(.getScene ^Node field))]
      (ui/on-fx-thread #(let [^Parent root (.getRoot scene)
                              ^Button add (.lookup root "#add-projector-confirm-button")]
                          (.setText ^TextField (.lookup root "#add-projector-host-field") "10.0.0.6")
                          (.fire add)
                          (.fire add)))
      (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
      (ui/wait-for! #(some #{"10.0.0.6"} (hosts)))
      (is (events/flush!))
      (is (= 1 (count (filter #{"10.0.0.6"} (hosts)))) "one projector, with the host typed last")
      (is (not-any? #{"10.0.0.5"} (hosts)) "none with the host the button showed")
      (is (= (inc before) (count (hosts)))))))

(deftest add-projector-cancel-clears-the-form-test
  (let [robot (ui/robot)
        form #(get-in (state/get-raw-state) [:ui :dialogs :add-projector-manual])
        open-blank! (fn []
                      (ui/click! robot "#projectors-add-manual-button")
                      (ui/wait-for! #(ui/window-showing? "Add Projector"))
                      (ui/assert-text! "#add-projector-name-field" "")
                      (ui/assert-text! "#add-projector-host-field" "")
                      (ui/assert-text! "#add-projector-port-field" "7255")
                      (ui/assert-disabled! "#add-projector-confirm-button"))]
    (ui/click! robot "#projectors-tab")
    (open-blank!)
    (testing "Cancel discards the name and connection details"
      (ui/fill! robot "#add-projector-name-field" "Stage left")
      (ui/fill! robot "#add-projector-host-field" "10.0.0.9")
      (ui/fill! robot "#add-projector-port-field" "7300")
      (ui/wait-for! #(= {:name "Stage left" :driver-config {:host "10.0.0.9" :port "7300"}}
                        (select-keys (form) [:name :driver-config])))
      (ui/click! robot "#add-projector-cancel-button")
      (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
      (open-blank!))
    (testing "the window's close button also discards the driver and its fields"
      (ui/select! robot "#add-projector-driver-combo" ":lsps")
      (ui/fill! robot "#driver-field-host" "127.0.0.5")
      (ui/wait-for! #(= "127.0.0.5" (get-in (form) [:driver-config :host])))
      (let [button (ui/query "#add-projector-cancel-button")]
        (ui/on-fx-thread #(let [window (.getWindow (.getScene button))]
                            (.fireEvent window (WindowEvent. window WindowEvent/WINDOW_CLOSE_REQUEST)))))
      (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
      (open-blank!)
      (ui/wait-for! #(nil? (:driver-config (form)))))
    (testing "Esc cancels too"
      (ui/fill! robot "#add-projector-host-field" "10.0.0.9")
      (ui/wait-for! #(= "10.0.0.9" (get-in (form) [:driver-config :host])))
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! #(not (ui/window-showing? "Add Projector")))
      (is (not-any? #(= "10.0.0.9" (:host %)) (vals (:projectors (state/get-raw-state)))))
      (is (not (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?]))) "and no BLACKOUT")
      (open-blank!))))

(deftest create-zone-group-test
  (let [robot (ui/robot)
        group-named (fn [group-name]
                      (some (fn [[id group]] (when (= group-name (:name group)) (assoc group :id id)))
                            (:zone-groups (state/get-raw-state))))]
    (ui/click! robot "#zones-tab")
    (ui/click! robot "#zone-groups-add-button")
    (ui/wait-for! #(ui/window-showing? "New Zone Group"))
    (ui/assert-visible! "#zone-group-save-button")
    (ui/assert-disabled! "#zone-group-save-button")
    (ui/fill! robot "#zone-group-name-field" "Balcony")
    (ui/assert-enabled! "#zone-group-save-button")
    (ui/fill! robot "#zone-group-description-field" "Upstairs")
    (ui/fill! robot "#zone-group-color-field" "#1ABC9C")
    (ui/wait-for! #(= {:name "Balcony" :description "Upstairs" :color "#1ABC9C"}
                      (select-keys (get-in (state/get-raw-state) [:ui :dialogs :zone-group-editor]) [:name :description :color])))
    (ui/click! robot "#zone-group-save-button")
    (ui/wait-for! #(some? (group-named "Balcony")))
    (is (= {:name "Balcony" :description "Upstairs" :color "#1ABC9C"}
           (select-keys (group-named "Balcony") [:name :description :color])))
    (ui/wait-for! #(not (ui/window-showing? "New Zone Group")))
    (testing "editing it renames it"
      (events/dispatch! {:event/type :zone-groups/edit :group-id (:id (group-named "Balcony"))})
      (ui/wait-for! #(ui/window-showing? "Edit Zone Group"))
      (ui/fill! robot "#zone-group-name-field" "Gallery")
      (ui/wait-for! #(= "Gallery" (get-in (state/get-raw-state) [:ui :dialogs :zone-group-editor :name])))
      (ui/click! robot "#zone-group-save-button")
      (ui/wait-for! #(some? (group-named "Gallery")))
      (is (nil? (group-named "Balcony"))))))

(deftest create-group-twice-before-a-render-creates-the-name-typed-last-once-test
  (let [robot (ui/robot)
        names #(map :name (vals (:zone-groups (state/get-raw-state))))]
    (ui/click! robot "#zones-tab")
    (ui/click! robot "#zone-groups-add-button")
    (ui/wait-for! #(ui/window-showing? "New Zone Group"))
    (ui/fill! robot "#zone-group-name-field" "Balcony")
    (ui/assert-enabled! "#zone-group-save-button")
    (let [before (count (names))
          ^Scene scene (ui/on-fx-thread #(.getScene ^Node (ui/query "#zone-group-name-field")))]
      (ui/on-fx-thread #(let [^Parent root (.getRoot scene)
                              ^Button save (.lookup root "#zone-group-save-button")]
                          (.setText ^TextField (.lookup root "#zone-group-name-field") "Gallery")
                          (.fire save)
                          (.fire save)))
      (ui/wait-for! #(not (ui/window-showing? "New Zone Group")))
      (ui/wait-for! #(some #{"Gallery"} (names)))
      (is (events/flush!))
      (is (= 1 (count (filter #{"Gallery"} (names)))) "one group, with the name typed last")
      (is (not-any? #{"Balcony"} (names)) "none with the name the button showed")
      (is (= (inc before) (count (names)))))))

(deftest zone-group-editor-esc-cancels-test
  (let [robot (ui/robot)
        group-count #(count (:zone-groups (state/get-raw-state)))
        before (group-count)]
    (ui/click! robot "#zones-tab")
    (ui/click! robot "#zone-groups-add-button")
    (ui/wait-for! #(ui/window-showing? "New Zone Group"))
    (ui/assert-visible! "#zone-group-cancel-button")
    (ui/fill! robot "#zone-group-name-field" "Balcony")
    (ui/wait-for! #(= "Balcony" (get-in (state/get-raw-state) [:ui :dialogs :zone-group-editor :name])))
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(not (ui/window-showing? "New Zone Group")))
    (is (events/flush!))
    (is (= before (group-count)) "nothing created")
    (is (not (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?]))) "and no BLACKOUT")))

(deftest click-a-projector-to-add-it-to-the-group-test
  (let [robot (ui/robot)
        groups #(set (get-in (state/get-raw-state) [:projectors :a :zone-groups]))
        settle! (fn []
                  (ui/sync-fx!)
                  (is (events/flush!) "the queued events ran"))]
    (with-projector!)
    (ui/click! robot "#zones-tab")
    (ui/assert-text! "#zones-subtitle"
                     "Groups are where cues draw. All and the automatic groups follow the order on the Projectors tab.")
    (events/dispatch! {:event/type :zone-groups/select :group-id :graphics})
    (ui/assert-visible! "#zone-output-a")
    (testing "a click on the projector adds it"
      (ui/click! robot "#zone-output-a .label-bold")
      (ui/wait-for! #(contains? (groups) :graphics))
      (settle!)
      (is (= #{:graphics} (groups))))
    (testing "a click on its checkbox takes it out again, once"
      (ui/click! robot "#zone-output-a .check-box")
      (ui/wait-for! #(not (contains? (groups) :graphics)))
      (settle!)
      (is (= #{} (groups)))
      (is (not (ui/selected? "#zone-output-a .check-box")) "and the box says so"))))

(deftest rename-projector-test
  (let [robot (ui/robot)
        projector-name #(get-in (state/get-raw-state) [:projectors :a :name])]
    (with-projector!)
    (ui/click! robot "#projectors-tab")
    (ui/assert-text! "#projector-config-title" "Fake 1")
    (ui/fill! robot "#projector-name-field" "Stage left")
    (ui/wait-for! #(= "Stage left" (projector-name)))
    (ui/assert-text! "#projector-config-title" "Stage left")
    (testing "the tab keeps up with the next edit"
      (ui/fill! robot "#projector-name-field" "Stage right")
      (ui/wait-for! #(= "Stage right" (projector-name)))
      (ui/assert-text! "#projector-config-title" "Stage right"))))

(deftest ^:os-specific projector-port-label-shows-whole-test
  (let [robot (ui/robot)]
    (with-projector!)
    (ui/click! robot "#projectors-tab")
    (ui/assert-visible! "#projector-port-label")
    (ui/wait-for! #(= "Port:" (ui/shown-text (ui/query "#projector-port-label"))))
    (is (= "Port:" (ui/shown-text (ui/query "#projector-port-label"))) "not \"P…\"")))

(deftest calibration-brightness-slider-test
  (let [robot (ui/robot)
        brightness #(get-in (state/get-raw-state) [:projector-ui :calibration-brightness])]
    (with-projector!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#projector-calibration-button")
    (ui/assert-visible! "#calibration-brightness-slider")
    (ui/assert-text! "#calibration-brightness-label" "10%")
    (ui/slide! robot "#calibration-brightness-slider" 0.4)
    (ui/wait-for! #(= 0.4 (brightness)))
    (ui/assert-text! "#calibration-brightness-label" "40%")))

(deftest delete-group-asks-and-retargets-test
  (let [robot (ui/robot)
        cue-zone #(get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items 0 :target))]
    (events/write-state! #(-> %
                              (assoc-in [:zone-groups :group-balcony] {:id :group-balcony :name "Balcony"
                                                                       :description "" :color "#FF0000"})
                              (tg/with-cue [0 0] {:name "Intro"
                                                                     :items [{:id "p" :type :preset :preset-id :circle
                                                                              :target :group-balcony}]})))
    (ui/click! robot "#zones-tab")
    (events/dispatch! {:event/type :zone-groups/select :group-id :group-balcony})
    (ui/wait-for! #(= "Used by 1 cue" (ui/node-text "#zone-group-cue-usage")))
    (ui/click! robot "#zone-group-delete-button")
    (ui/wait-for! #(ui/window-showing? "Delete \"Balcony\"?"))
    (ui/assert-text! "#confirm-details" "A1 Intro")
    (ui/select! robot "#confirm-choice" ":auto/left")
    (ui/wait-for! #(= :auto/left (get-in (state/get-raw-state) [:ui :dialogs :confirm :choice-value])))
    (ui/click! robot "#confirm-ok")
    (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:zone-groups :group-balcony])))
    (is (= :auto/left (cue-zone)) "the cue now goes to Left, the automatic group")
    (ui/wait-for! #(not (ui/window-showing? "Delete \"Balcony\"?")))))

(deftest all-has-no-delete-test
  (let [robot (ui/robot)]
    (ui/click! robot "#zones-tab")
    (events/dispatch! {:event/type :zone-groups/select :group-id :all})
    (ui/wait-for! #(some? (ui/query "#zone-group-cannot-delete")))
    (ui/assert-text! "#zone-group-cannot-delete" "Automatic: can't be renamed or deleted.")
    (is (nil? (ui/query "#zone-group-delete-button")))
    (testing "another group has its Delete... button"
      (events/dispatch! {:event/type :zone-groups/select :group-id :graphics})
      (ui/wait-for! #(some? (ui/query "#zone-group-delete-button"))))))

(defn- with-calibration-chains!
  []
  (with-projector!)
  (events/write-state! #(-> %
                            (assoc-in [:projectors :b] {:name "Fake 2" :host "127.0.0.2" :port 7255 :service-id 1
                                                        :enabled? true :output-config {:color-bit-depth 8 :xy-bit-depth 16}})
                            (assoc-in [:chains :projector-effects :a :items]
                                      [{:id #uuid "00000000-0000-0000-0000-0000000000a1" :effect-id :rgb-curves :enabled? true
                                        :params {:r-curve-points [[0.0 0.0] [1.0 1.0]]
                                                 :g-curve-points [[0.0 0.0] [1.0 1.0]]
                                                 :b-curve-points [[0.0 0.0] [1.0 1.0]]}}
                                       {:id #uuid "00000000-0000-0000-0000-0000000000a2" :effect-id :axis-transform :enabled? true
                                        :params {:mirror-x? false :mirror-y? false :swap-axes? false}}])
                            (assoc-in [:chains :projector-effects :b :items] [])
                            (assoc-in [:list-ui [:projector-effects :a]]
                                      {:selected-ids #{#uuid "00000000-0000-0000-0000-0000000000a2"}
                                       :last-selected-id #uuid "00000000-0000-0000-0000-0000000000a2"}))))

(deftest calibration-clamping-is-an-advanced-per-transform-setting-test
  (let [robot (ui/robot)
        pane "#transform-advanced-00000000-0000-0000-0000-0000000000a2"
        box "#clamp-after-transform-00000000-0000-0000-0000-0000000000a2"
        path [:chains :projector-effects :a :items 1]]
    (with-calibration-chains!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query pane)))
    (is (false? (ui/on-fx-thread #(.isExpanded ^javafx.scene.control.TitledPane (ui/query pane)))))
    (ui/scroll-into-view! pane)
    (ui/click! robot (str pane " > .title"))
    (ui/assert-selected! box)
    (ui/scroll-into-view! box)
    (ui/click! robot box)
    (ui/wait-for! #(false? (get-in (state/get-raw-state) (conj path :clamp-after?))))
    (is (false? (get-in (state/get-raw-state) (conj path :params :mirror-x?))) "other Axis Transform settings stay put")
    (is (not (get-in (state/get-raw-state) [:project :dirty?])) "calibration belongs to the rig, not the show")))

(deftest ^:os-specific copy-an-effect-to-another-projector-test
  (let [robot (ui/robot)
        b-effects #(mapv :effect-id (get-in (state/get-raw-state) [:chains :projector-effects :b :items]))]
    (with-calibration-chains!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#chain-copy-selection")))
    (ui/click! robot "#chain-copy-selection")
    (ui/wait-for! #(= :item-effects (get-in (state/get-raw-state) [:ui :clipboard :type])))
    (events/dispatch! {:event/type :projectors/select-projector :projector-id :b})
    (ui/wait-for! #(= "Fake 2" (ui/node-text "#projector-config-title")))
    (ui/wait-for! #(not (ui/on-fx-thread (fn [] (.isDisable ^javafx.scene.Node (ui/query "#chain-paste-items"))))))
    (ui/click! robot "#chain-paste-items")
    (ui/wait-for! #(= [:axis-transform] (b-effects)))
    (is (not= #uuid "00000000-0000-0000-0000-0000000000a2"
              (get-in (state/get-raw-state) [:chains :projector-effects :b :items 0 :id]))
        "the pasted effect is a copy with its own id")))

(deftest remove-projector-asks-first-test
  (let [robot (ui/robot)]
    (with-projector!)
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#projector-remove-button")
    (ui/wait-for! #(ui/window-showing? "Remove Fake 1?"))
    (testing "Cancel keeps it"
      (ui/click! robot "#confirm-cancel")
      (ui/wait-for! #(not (ui/window-showing? "Remove Fake 1?")))
      (is (some? (get-in (state/get-raw-state) [:projectors :a]))))
    (testing "Remove removes it"
      (ui/click! robot "#projector-remove-button")
      (ui/wait-for! #(ui/window-showing? "Remove Fake 1?"))
      (ui/click! robot "#confirm-ok")
      (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:projectors :a])))
      (ui/wait-for! #(not (ui/window-showing? "Remove Fake 1?"))))))

(defn- labeled-in
  [^javafx.stage.Window window text]
  (ui/on-fx-thread
   #(some (fn [n] (when (and (instance? javafx.scene.control.Labeled n)
                             (= text (.getText ^javafx.scene.control.Labeled n)))
                    n))
          (tree-seq (fn [n] (instance? javafx.scene.Parent n))
                    (fn [^javafx.scene.Parent p] (seq (.getChildrenUnmodifiable p)))
                    (.getRoot (.getScene window))))))

(deftest decimate-is-offered-test
  (let [robot (ui/robot)
        chain #(get-in (state/get-raw-state) [:chains :projector-effects :a :items])]
    (with-projector!)
    (ui/click! robot "#projectors-tab")
    (testing "in a laser's Add Effect menu"
      (is (some #{"Decimate"} (ui/menu-texts (ui/query "#projector-add-effect-menu"))))
      (ui/click! robot "#projector-add-effect-menu")
      (ui/click! robot "#projector-add-effect-decimate")
      (ui/wait-for! #(= [:decimate] (mapv :effect-id (chain))))
      (is (= {:kpps 25 :fps 30} (:params (first (chain)))) "at 25 kpps and 30 fps")
      (testing "the chain names it, and its editor has its two parameters"
        (ui/wait-for! #(some? (labeled-in (ui/main-window) "Decimate")))
        (ui/click-node! robot (labeled-in (ui/main-window) "Decimate"))
        (ui/wait-for! #(some? (labeled-in (ui/main-window) "Edit: Decimate")))
        (is (some? (labeled-in (ui/main-window) "Scan rate (kpps)")))
        (is (some? (labeled-in (ui/main-window) "Target fps")))))
    (testing "and in the effect bank's Shape tab"
      (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
      (ui/wait-for! #(some? (ui/stage-titled "Cue Chain Editor")))
      (ui/wait-for! #(some? (labeled-in (ui/stage-titled "Cue Chain Editor") "Decimate")))
      (is (ui/has-style-class? "#shape-tab" "tab-btn-active") "the tab it shows"))))
