(ns laser-show.ui-test.settings-test
  "The Settings tab's cards, the MIDI card's buttons and fields, the OSC, CDJ and
   keyboard switches, which leave the show saved, and Identify; no device or socket
   opens (fakes, a stand-in OSC server, the CDJ worker's requests caught)."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.devices :as devices]
            [laser-show.input.djlink :as djlink]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.midi :as midi]
            [laser-show.input.osc :as osc]
            [laser-show.input.router :as router]
            [laser-show.input.status :as status]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control Button Labeled]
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

(defn- button-text [selector]
  (ui/on-fx-thread #(.getText ^Button (first (ui/query-all selector)))))

(defn- osc [] (status/osc-state (state/get-raw-state)))

(deftest keyboard-card-has-its-switch-test
  (open-settings!)
  (let [robot (ui/robot)
        switch "#keyboard-enabled"
        enabled? #(get-in (state/get-raw-state) [:config :keyboard :enabled?])]
    (is (every? (texts) ["Ableton Link" "MIDI Configuration" "OSC Configuration" "Keyboard" "Gamepad"]))
    (ui/assert-text! "#keyboard-reserved" "Escape is reserved for BLACKOUT.")
    (ui/assert-selected! switch)
    (ui/scroll-into-view! switch)
    (ui/click! robot switch)
    (ui/wait-for! #(false? (enabled?)))
    (ui/click! robot switch)
    (ui/wait-for! #(true? (enabled?)))))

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

(defn- identify-text [] (ui/node-text "#midi-identify-button"))
(defn- waiting? [] (ui/visible? "#midi-identify-waiting"))

(defn- identify! []
  (ui/on-fx-thread #(.fire ^Button (ui/query "#midi-identify-button"))))

(defn- probe [] (get-in (state/get-raw-state) [:ui :input-learn :active]))

(deftest identify-input-says-what-came-in-test
  (open-settings!)
  (events/write-state! assoc-in [:backend :input :midi :connected-devices] #{"Pad"})
  (ui/assert-enabled! "#midi-identify-button")
  (testing "MIDI channel 2's note 60"
    (identify!)
    (ui/wait-for! #(= "Cancel" (identify-text)))
    (is (waiting?))
    (ui/assert-text! "#midi-identify-waiting .label" "Waiting for MIDI input...")
    (router/dispatch! (midi/midi-msg->event (input-fixtures/note-on 1 60 127)))
    (ui/wait-for! #(= "Detected MIDI Ch 2 Note 60" (ui/node-text "#midi-identify-result")))
    (is (= "Identify MIDI input" (identify-text)))
    (is (not (waiting?)))
    (is (nil? (probe))))
  (testing "leaving Settings ends the identify waiting"
    (identify!)
    (ui/wait-for! waiting?)
    (ui/click! (ui/robot) "#grid-tab")
    (ui/wait-for! #(nil? (probe)))
    (open-settings!)
    (ui/wait-for! #(= "Identify MIDI input" (identify-text)))
    (is (not (waiting?)))))
