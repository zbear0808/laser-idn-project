(ns laser-show.ui-test.settings-test
  "The Settings tab's cards, the MIDI card's buttons and fields, the OSC, CDJ, keyboard and
   gamepad switches, which leave the show saved, and each Identify; no device or socket
   opens (fakes, a stand-in OSC server, the CDJ worker's requests caught)."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control Button CheckBox Labeled]
           [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- open-settings! []
  (ui/click! (ui/robot) "#settings-tab")
  (ui/assert-visible! "#osc-server-button"))

(defn- texts
  []
  (let [nodes (ui/on-fx-thread
               #(vec (tree-seq (fn [n] (instance? Parent n))
                               (fn [^Parent p] (seq (.getChildrenUnmodifiable p)))
                               (.getRoot (.getScene ^Node (first (ui/query-all "#osc-server-button")))))))]
    (set (keep #(when (instance? Labeled %) (ui/on-fx-thread (fn [] (.getText ^Labeled %)))) nodes))))

(defn- button
  [text]
  (ui/on-fx-thread
   #(->> (tree-seq (fn [n] (instance? Parent n))
                   (fn [^Parent p] (seq (.getChildrenUnmodifiable p)))
                   (.getRoot (.getScene ^Node (first (ui/query-all "#osc-server-button")))))
         (filter (fn [n] (and (instance? Button n) (= text (.getText ^Button n)))))
         first)))

(defn- fire!
  [text]
  (ui/wait-for! #(some? (button text)))
  (ui/on-fx-thread #(.fire ^Button (button text))))

(defn- fill-hex
  [selector]
  (when-let [c (ui/background-fill (first (ui/query-all selector)))]
    (when (pos? (.getOpacity c))
      (ui/color-hex c))))

(defn- button-text [selector]
  (ui/on-fx-thread #(.getText ^Button (first (ui/query-all selector)))))

(defn- tooltip-text [selector]
  (ui/on-fx-thread #(some-> ^Button (first (ui/query-all selector)) .getTooltip .getText)))

(defn- osc [] (get-in (state/get-raw-state) [:backend :input :osc]))

(deftest keyboard-card-has-its-switch-test
  (open-settings!)
  (let [robot (ui/robot)
        switch "#keyboard-enabled"
        enabled? #(get-in (state/get-raw-state) [:backend :input :keyboard :enabled?])]
    (is (every? (texts) ["Ableton Link" "MIDI Configuration" "OSC Configuration" "Keyboard" "Gamepad"]))
    (ui/assert-text! "#keyboard-reserved" "Escape is reserved for BLACKOUT.")
    (ui/assert-selected! switch)
    (ui/scroll-into-view! switch)
    (ui/click! robot switch)
    (ui/wait-for! #(false? (enabled?)))
    (ui/click! robot switch)
    (ui/wait-for! #(true? (enabled?)))))

(deftest gamepad-card-has-its-switch-test
  (open-settings!)
  (let [robot (ui/robot)
        switch "#gamepad-enabled"
        enabled? #(get-in (state/get-raw-state) [:backend :input :gamepad :enabled?])]
    (is (contains? (texts) "Gamepad"))
    (ui/assert-selected! switch)
    (ui/scroll-into-view! switch)
    (ui/click! robot switch)
    (ui/wait-for! #(false? (enabled?)))
    (ui/wait-for! #(not (ui/selected? switch)))
    (ui/click! robot switch)
    (ui/wait-for! #(true? (enabled?)))
    (ui/wait-for! #(ui/selected? switch))))

(deftest link-auto-connect-is-saved-test
  (open-settings!)
  (let [switch "#link-auto-connect"
        saved #(get-in (state/get-raw-state) [:config :link :auto-connect?])]
    (ui/assert-selected! switch)
    (ui/scroll-into-view! switch)
    (ui/click! (ui/robot) switch)
    (ui/wait-for! #(false? (saved)))
    (ui/wait-for! #(not (ui/selected? switch)))))

(deftest keyboard-card-lists-overridden-shortcuts-test
  (open-settings!)
  (ui/assert-text! "#keyboard-overrides" "No built-in shortcuts overridden.")
  (let [cue {:type :trigger-cue :target (tg/ck 0 0)}]
    (events/write-state! assoc-in [:config :input :trigger-map] {{:source :keyboard :id :space} cue
                                                                 {:source :keyboard :id :digit1} cue
                                                                 {:source :keyboard :id :r} cue})
    (ui/assert-text! "#keyboard-overrides" "Overridden shortcuts: R (Retrigger), Space (Play/Stop)")
    (ui/scroll-into-view! "#keyboard-enabled")
    (ui/click! (ui/robot) "#keyboard-enabled")
    (ui/assert-text! "#keyboard-overrides" "Shortcuts overridden when enabled: R (Retrigger), Space (Play/Stop)")))

(deftest disconnect-all-is-a-button-test
  (open-settings!)
  (testing "nothing connected: a secondary button, disabled, beside Auto-Connect"
    (is (ui/has-style-class? "#midi-disconnect-all-button" "button"))
    (is (not (ui/enabled? "#midi-disconnect-all-button")))
    (is (= "#3D3D3D" (fill-hex "#midi-disconnect-all-button")) "a button's background, not bare text")
    (is (> 1.0 (ui/on-fx-thread #(.getOpacity ^javafx.scene.Node (ui/first-node "#midi-disconnect-all-button")))) "dimmed"))
  (testing "a controller connected: it can be clicked"
    (events/write-state! assoc-in [:backend :input :midi :connected-devices] #{"Launchpad"})
    (ui/assert-enabled! "#midi-disconnect-all-button")
    (is (= "#3D3D3D" (fill-hex "#midi-disconnect-all-button")) "Auto-Connect's look")))

(deftest a-pulled-inputs-row-stops-the-wait-test
  (let [pad (input-fixtures/midi-source "Pad")
        listed (atom [pad])
        midi-status #(get-in (state/get-raw-state) [:backend :input :midi])
        saved #(get-in (state/get-raw-state) [:config :midi :devices])]
    (with-redefs [devices/plug-check-ms 10
                  midi/list-devices #(deref listed)]
      (open-settings!)
      (events/dispatch! {:event/type :input/midi-connect-device :device-name "Pad"})
      (ui/wait-for! #(= #{"Pad"} (:connected-devices (midi-status))))
      (reset! listed [])
      (ui/wait-for! #(contains? (texts) "Unplugged: connects when it is back"))
      (is (= #{"Pad"} (saved)) "still saved while it is out")
      (ui/assert-enabled! "#midi-disconnect-all-button")
      (fire! "Disconnect")
      (ui/wait-for! #(not (contains? (texts) "Unplugged: connects when it is back")))
      (is (= #{} (:pulled-devices (midi-status)) (saved)))
      (reset! listed [pad])
      (is (events/flush!))
      (is (= #{} (:connected-devices (midi-status)))))))

(deftest a-saved-input-that-is-absent-is-forgotten-by-a-click-test
  (let [midi-status #(get-in (state/get-raw-state) [:backend :input :midi])
        saved #(get-in (state/get-raw-state) [:config :midi :devices])
        note "Not found or in use: tried again at each start"]
    (with-redefs [midi/list-devices (constantly [(input-fixtures/midi-source "Keys")])]
      (events/write-state! assoc-in [:config :midi :devices] #{"Keys" "Pad"})
      (events/dispatch! {:event/type :input/sync})
      (ui/wait-for! #(= #{"Keys"} (:connected-devices (midi-status))))
      (open-settings!)
      (ui/wait-for! #(contains? (texts) note))
      (ui/scroll-into-view! "#midi-input-button-Pad")
      (ui/click! (ui/robot) "#midi-input-button-Pad")
      (ui/wait-for! #(= #{"Keys"} (saved)))
      (ui/wait-for! #(not (contains? (texts) note)))
      (is (= #{"Keys"} (:connected-devices (midi-status))) "the one that is there stays connected"))
    (testing "Disconnect All, with nothing connected"
      (events/write-state! #(-> % (assoc-in [:config :midi :devices] #{"Pad"})
                                (assoc-in [:backend :input :midi :connected-devices] #{})))
      (ui/assert-enabled! "#midi-disconnect-all-button")
      (ui/scroll-into-view! "#midi-disconnect-all-button")
      (ui/click! (ui/robot) "#midi-disconnect-all-button")
      (ui/wait-for! #(= #{} (saved)))
      (ui/wait-for! #(not (ui/enabled? "#midi-disconnect-all-button"))))))

(deftest refresh-and-connect-go-through-the-device-worker-test
  (let [pad (input-fixtures/midi-source "Pad")
        midi-status #(get-in (state/get-raw-state) [:backend :input :midi])]
    (with-redefs [midi/list-devices (constantly [pad])]
      (open-settings!)
      (fire! "Refresh")
      (ui/wait-for! #(= ["Pad"] (:available-devices (midi-status))))
      (testing "the input's row, with Connect"
        (fire! "Connect")
        (ui/wait-for! #(= #{"Pad"} (:connected-devices (midi-status))))
        (ui/wait-for! #(some? (button "Disconnect")))
        (is (nil? (button "Connect")) "its row's button says Disconnect now")
        (ui/assert-enabled! "#midi-disconnect-all-button"))
      (testing "and Disconnect closes it"
        (fire! "Disconnect")
        (ui/wait-for! #(empty? (:connected-devices (midi-status))))
        (ui/wait-for! #(some? (button "Connect")))
        (is (empty? (get-in (state/get-raw-state) [:backend :input :midi :requests])) "every request answered")))))

(deftest midi-channel-filter-commits-test
  (let [robot (ui/robot)
        channels #(get-in (state/get-raw-state) [:backend :input :midi :channel-filter])]
    (open-settings!)
    (ui/fill! robot "#midi-channel-filter-field" "2, 3")
    (ui/submit! robot "#midi-channel-filter-field")
    (ui/wait-for! #(= #{1 2} (channels)))
    (testing "a channel MIDI doesn't have refuses the edit: the field shows the filter that is set again"
      (ui/fill! robot "#midi-channel-filter-field" "2, 17")
      (ui/submit! robot "#midi-channel-filter-field")
      (ui/wait-for! #(= "2, 3" (ui/node-text "#midi-channel-filter-field")))
      (is (events/flush!))
      (is (= #{1 2} (channels))))))

(deftest osc-has-one-switch-test
  (let [robot (ui/robot)]
    (open-settings!)
    (testing "no Enabled box beside the server's button: the button is the switch"
      (is (empty? (filter #(and (instance? CheckBox %) (= "Enabled" (ui/on-fx-thread (fn [] (.getText ^CheckBox %)))))
                          (ui/query-all "#osc-settings .check-box"))))
      (is (= "Start Server" (button-text "#osc-server-button")))
      (is (= "Listen for OSC messages on this port" (tooltip-text "#osc-server-button"))))
    (testing "its port is the one typed"
      (ui/fill! robot "#osc-port-field" "9100")
      (ui/submit! robot "#osc-port-field")
      (ui/wait-for! #(= 9100 (:port (osc)))))
    (testing "listening: Stop Server, a warning button, stops it and takes nothing in"
      (events/write-state! update-in [:backend :input :osc] assoc :server-running? true :enabled? true)
      (ui/wait-for! #(= "Stop Server" (button-text "#osc-server-button")))
      (is (= "#7F4C00" (fill-hex "#osc-server-button")) "a button, not bare text")
      (ui/on-fx-thread #(.fire ^Button (first (ui/query-all "#osc-server-button"))))
      (ui/wait-for! #(false? (:server-running? (osc))))
      (is (false? (:enabled? (osc))))
      (ui/wait-for! #(= "Start Server" (button-text "#osc-server-button"))))))

(defn- with-fake-osc-server
  [f]
  (let [opened (atom [])]
    (with-redefs [osc/open-server! (fn [port _handler] (swap! opened conj port) {::port port})
                  osc/close-server! identity]
      (try
        (f opened)
        (finally
          (when (:server-running? (osc))
            (ui/on-fx-thread #(.fire ^Button (first (ui/query-all "#osc-server-button"))))
            (ui/wait-for! #(and (false? (:server-running? (osc))) (nil? (:osc (devices/open-ports)))))))))))

(defn- port-text [] (ui/node-text "#osc-port-field"))

(defn- window-title []
  (ui/on-fx-thread #(.getTitle ^Stage (ui/main-window))))

(deftest machine-settings-never-mark-the-show-unsaved-test
  (with-fake-osc-server
    (fn [opened]
      (let [djlink-requests (atom [])
            robot (ui/robot)]
        (with-redefs [djlink/submit! (fn [request _dispatch] (swap! djlink-requests conj (:op request)))]
          (open-settings!)
          (ui/wait-for! #(= "Laser Show" (window-title)))
          (ui/scroll-into-view! "#djlink-enabled")
          (ui/click! robot "#djlink-enabled")
          (ui/wait-for! #(true? (get-in (state/get-raw-state) [:config :djlink :enabled?])))
          (ui/wait-for! #(= [:start] @djlink-requests))
          (ui/scroll-into-view! "#osc-server-button")
          (ui/click! robot "#osc-server-button")
          (ui/wait-for! #(:server-running? (osc)))
          (is (= [9000] @opened))
          (ui/wait-for! #(true? (get-in (state/get-raw-state) [:config :osc :enabled?])))
          (is (events/flush!))
          (ui/sync-fx!)
          (is (= "Laser Show" (window-title)) "no unsaved mark")
          (is (false? (get-in (state/get-raw-state) [:project :dirty?])))
          (ui/scroll-into-view! "#djlink-enabled")
          (ui/click! robot "#djlink-enabled")
          (ui/wait-for! #(false? (get-in (state/get-raw-state) [:config :djlink :enabled?])))
          (ui/wait-for! #(= [:start :stop] @djlink-requests)))))))

(deftest typed-port-then-start-listens-on-it-test
  (with-fake-osc-server
    (fn [opened]
      (let [robot (ui/robot)]
        (open-settings!)
        (ui/fill! robot "#osc-port-field" "9100")
        (is (= 9000 (:port (osc))) "typed, not applied yet")
        (ui/scroll-into-view! "#osc-server-button")
        (ui/click! robot "#osc-server-button")
        (ui/wait-for! #(:server-running? (osc)))
        (is (= [9100] @opened) "the server was asked for the port typed, not the one Start was drawn with")
        (is (= 9100 (:port (osc))))
        (ui/wait-for! #(= "Stop Server" (button-text "#osc-server-button")))
        (is (= "9100" (port-text)))
        (is (not (ui/enabled? "#osc-port-field")) "listening: the port can't be edited")))))

(defn- status-text [] (ui/node-text "#osc-server-status"))

(deftest the-status-shows-where-the-server-listens-test
  (with-fake-osc-server
    (fn [opened]
      (open-settings!)
      (ui/on-fx-thread #(.fire ^Button (first (ui/query-all "#osc-server-button"))))
      (ui/wait-for! #(= "Listening on port 9000" (status-text)))
      (events/dispatch! {:event/type :input/osc-set-port :port 9100})
      (is (events/flush!))
      (ui/wait-for! #(= "9100" (port-text)))
      (is (= "Listening on port 9000" (status-text)) "the server still listens on 9000")
      (is (= {:midi #{} :osc 9000} (devices/open-ports)))
      (events/dispatch! {:event/type :input/osc-start-server})
      (ui/wait-for! #(= "Listening on port 9100" (status-text)))
      (is (= [9000 9100] @opened) "the next Start moved it")
      (is (= {:midi #{} :osc 9100} (devices/open-ports))))))

(deftest port-field-takes-only-a-port-test
  (let [robot (ui/robot)]
    (open-settings!)
    (is (= "9000" (port-text)))
    (testing "Enter applies a port"
      (ui/fill! robot "#osc-port-field" "9200")
      (ui/submit! robot "#osc-port-field")
      (ui/wait-for! #(= 9200 (:port (osc))))
      (is (= "9200" (port-text))))
    (testing "so does the field losing focus"
      (ui/fill! robot "#osc-port-field" "9300")
      (ui/focus! robot "#osc-server-button")
      (ui/wait-for! #(= 9300 (:port (osc))))
      (is (= "9300" (port-text))))
    (testing "no port, on Enter or focus loss: the field shows the port that is set again, and nothing changes"
      (ui/fill! robot "#osc-port-field" "70000")
      (ui/submit! robot "#osc-port-field")
      (ui/wait-for! #(= "9300" (port-text)))
      (ui/fill! robot "#osc-port-field" "abc")
      (ui/focus! robot "#osc-server-button")
      (ui/wait-for! #(= "9300" (port-text)))
      (is (events/flush!))
      (is (= 9300 (:port (osc))))
      (is (nil? (get-in (state/get-raw-state) [:ui :notice]))))))

(defn- identify-text [source] (ui/node-text (str "#" (name source) "-identify-button")))
(defn- waiting? [source] (ui/visible? (str "#" (name source) "-identify-waiting")))
(defn- result-text [source] (ui/node-text (str "#" (name source) "-identify-result")))

(defn- identify! [source]
  (ui/on-fx-thread #(.fire ^Button (ui/query (str "#" (name source) "-identify-button")))))

(defn- probe [] (get-in (state/get-raw-state) [:ui :input-learn :active]))

(defn- devices-up!
  []
  (events/write-state! #(-> %
                            (assoc-in [:backend :input :midi :connected-devices] #{"Pad"})
                            (update-in [:backend :input :osc] assoc :enabled? true :server-running? true))))

(deftest identify-input-finishes-on-the-matching-source-test
  (open-settings!)
  (testing "nothing to identify from: MIDI with no input, OSC not listening"
    (is (= "Identify MIDI input" (identify-text :midi)))
    (is (not (ui/enabled? "#midi-identify-button")))
    (is (not (ui/enabled? "#osc-identify-button"))))
  (devices-up!)
  (ui/assert-enabled! "#midi-identify-button")
  (ui/assert-enabled! "#osc-identify-button")
  (let [bindings (get-in (state/get-raw-state) [:config :input])
        history (get-in (state/get-raw-state) [:history])
        osc-mappings (get-in (state/get-raw-state) [:backend :input :osc :address-mappings])
        push (fn [] (run! router/dispatch! (osc/osc-msg->events (input-fixtures/osc-msg "/1/push1" (float 1.0)) {})))
        note-60 (fn [] (router/dispatch! (midi/midi-msg->event (input-fixtures/note-on 1 60 127))))]
    (testing "MIDI: an OSC message doesn't finish it; MIDI channel 2's note 60 does"
      (identify! :midi)
      (ui/wait-for! #(= "Cancel" (identify-text :midi)))
      (is (waiting? :midi))
      (ui/assert-text! "#midi-identify-waiting .label" "Waiting for MIDI input...")
      (push)
      (is (events/flush!))
      (is (= :midi (:source (probe))) "the other source's message: still waiting")
      (is (waiting? :midi))
      (note-60)
      (ui/wait-for! #(= "Detected MIDI Ch 2 Note 60" (result-text :midi)))
      (is (= "Identify MIDI input" (identify-text :midi)))
      (is (not (waiting? :midi)))
      (is (nil? (probe))))
    (testing "OSC: the unmapped /1/push1"
      (identify! :osc)
      (ui/wait-for! #(= "Cancel" (identify-text :osc)))
      (is (waiting? :osc))
      (push)
      (ui/wait-for! #(= "Detected OSC /1/push1" (result-text :osc)))
      (is (= "Identify OSC input" (identify-text :osc)))
      (is (not (waiting? :osc))))
    (testing "later inputs, and an unrelated change, change neither card"
      (note-60)
      (router/dispatch! (midi/midi-msg->event (input-fixtures/note-on 0 61 127)))
      (push)
      (events/write-state! assoc-in [:timing :bpm] 133.0)
      (is (events/flush!))
      (is (= "Detected MIDI Ch 2 Note 60" (result-text :midi)))
      (is (= "Detected OSC /1/push1" (result-text :osc)))
      (is (= ["Identify MIDI input" "Identify OSC input"] [(identify-text :midi) (identify-text :osc)])))
    (testing "identifying bound, mapped and saved nothing"
      (is (= bindings (get-in (state/get-raw-state) [:config :input])) "no trigger or fader binding")
      (is (= osc-mappings (get-in (state/get-raw-state) [:backend :input :osc :address-mappings])) "no OSC address mapping")
      (is (= history (get-in (state/get-raw-state) [:history])) "no undo step")
      (is (false? (get-in (state/get-raw-state) [:project :dirty?]))))
    (testing "OSC's identify started while MIDI's waits: MIDI's card is ready again"
      (identify! :midi)
      (ui/wait-for! #(waiting? :midi))
      (is (nil? (result-text :midi)) "a new identify starts with nothing on its card")
      (identify! :osc)
      (ui/wait-for! #(and (waiting? :osc) (not (waiting? :midi))))
      (is (= "Identify MIDI input" (identify-text :midi))))
    (testing "MIDI going leaves OSC's identify waiting; OSC stopping ends it"
      (events/dispatch! {:event/type :input/midi-disable})
      (is (events/flush!))
      (is (waiting? :osc))
      (is (not (ui/enabled? "#midi-identify-button")) "no MIDI to identify from")
      (events/dispatch! {:event/type :input/osc-stop-server})
      (ui/wait-for! #(not (waiting? :osc)))
      (is (nil? (probe))))
    (testing "leaving Settings ends the identify waiting"
      (events/dispatch! {:event/type :input/midi-enable})
      (ui/wait-for! #(ui/enabled? "#midi-identify-button"))
      (identify! :midi)
      (ui/wait-for! #(waiting? :midi))
      (ui/click! (ui/robot) "#grid-tab")
      (ui/wait-for! #(nil? (probe)))
      (open-settings!)
      (ui/wait-for! #(= "Identify MIDI input" (identify-text :midi)))
      (is (not (waiting? :midi))))))
