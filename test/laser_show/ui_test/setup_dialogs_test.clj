(ns laser-show.ui-test.setup-dialogs-test
  "Setup controls whose value arrives as the event's :fx/event: the Add
   Projector dialog, the zone group editor and the
   calibration brightness slider. The Add Projector dialog reopens blank
   after Cancel, Esc or window close, and the projector panel's Port: label
   shows whole."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node]
           [javafx.scene.control Labeled]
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

(deftest add-projector-warns-of-a-broadcast-host-test
  (let [robot (ui/robot)
        said "255.255.255.255 is a broadcast address: every unit that takes its packets draws this laser's picture, whatever that unit's own zone says."
        type-host! #(ui/fill! robot "#add-projector-host-field" %)]
    (ui/click! robot "#projectors-tab")
    (ui/click! robot "#projectors-add-manual-button")
    (ui/wait-for! #(ui/window-showing? "Add Projector"))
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
      (ui/assert-enabled! "#add-projector-confirm-button"))))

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

(deftest ^:os-specific projector-port-label-shows-whole-test
  (let [robot (ui/robot)]
    (with-projector!)
    (ui/click! robot "#projectors-tab")
    (ui/assert-visible! "#projector-port-field-label")
    (ui/wait-for! #(= "Port:" (ui/shown-text (ui/query "#projector-port-field-label"))))
    (is (= "Port:" (ui/shown-text (ui/query "#projector-port-field-label"))) "not \"P…\"")))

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
