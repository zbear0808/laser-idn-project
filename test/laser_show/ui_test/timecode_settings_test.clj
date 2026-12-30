(ns laser-show.ui-test.timecode-settings-test
  "Settings → Timecode. No audio line and no MIDI:
   the LTC inputs come as the device worker's :timecode/ltc-listed would
   bring them, the readout from a written [:backend :timecode], as the
   show clock's status writes it."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.ltc :as ltc]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control ComboBox]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each
  fixtures/with-app
  (fn [t]
    (with-redefs [ltc/list-inputs (constantly [])
                  ltc/open-line! (fn [device] (throw (ex-info "No audio input in tests" {:device device})))]
      (t))))

(defn- timecode [] (get-in (state/get-raw-state) [:config :timecode]))

(defn- open-settings! []
  (ui/click! (ui/robot) "#settings-tab")
  (ui/scroll-into-view! "#timecode-settings")
  (ui/assert-visible! "#timecode-settings"))

(defn- commit! [selector text]
  (ui/scroll-into-view! selector)
  (let [robot (ui/robot)]
    (ui/fill! robot selector text)
    (ui/submit! robot selector)))

(deftest source-offset-and-freewheel-test
  (open-settings!)
  (ui/assert-visible! "#timecode-mtc-input")
  (ui/assert-no-node! "#timecode-ltc-device")
  (commit! "#timecode-offset-field" "40")
  (ui/wait-for! #(= 40 (:offset-ms (timecode))))
  (commit! "#timecode-offset-field" "-9000")
  (ui/wait-for! #(= -500 (:offset-ms (timecode))))
  (ui/assert-text! "#timecode-offset-field" "-500")
  (commit! "#timecode-freewheel-field" "2000")
  (ui/wait-for! #(= 2000 (:freewheel-ms (timecode))))
  (is (false? (get-in (state/get-raw-state) [:project :dirty?])) "this computer's setting (settings.edn), so the show stays saved")
  (ui/select! (ui/robot) "#timecode-source" "SMPTE LTC (audio input)")
  (ui/wait-for! #(= :ltc (:source (timecode))))
  (ui/assert-visible! "#timecode-ltc-device")
  (ui/assert-no-node! "#timecode-mtc-input")
  (ui/select! (ui/robot) "#timecode-source" "MIDI timecode (MTC)")
  (ui/wait-for! #(= :mtc (:source (timecode))))
  (events/write-state! assoc-in [:backend :input :midi :available-devices] ["IAC Bus 1"])
  (ui/select! (ui/robot) "#timecode-mtc-input" "IAC Bus 1")
  (ui/wait-for! #(= "IAC Bus 1" (:mtc-input (timecode))))
  (ui/select! (ui/robot) "#timecode-mtc-input" "Any input")
  (ui/wait-for! #(nil? (:mtc-input (timecode)))))

(defn- list-ltc!
  [devices]
  (events/write-state! assoc-in [:backend :input :ltc :requests :list] :listing)
  (events/dispatch! {:event/type :timecode/ltc-listed :request-id :listing :devices devices}))

(defn- reads!
  [text selector]
  (is (ui/wait-for! #(= text (ui/combo-text selector)))))

(deftest ltc-device-list-and-readout-test
  (events/write-state! assoc-in [:config :timecode :source] :ltc)
  (open-settings!)
  (ui/assert-text! "#timecode-ltc-level" "Not open")
  (list-ltc! [{:name "USB Audio" :channels 2} {:name "Built-in Microphone" :channels 1}])
  (ui/select! (ui/robot) "#timecode-ltc-device" "USB Audio")
  (ui/wait-for! #(= "USB Audio" (get-in (timecode) [:ltc :device])))
  (ui/assert-text! "#timecode-ltc-error" "Could not open the audio input USB Audio")
  (ui/select! (ui/robot) "#timecode-ltc-channel" "Channel 2")
  (ui/wait-for! #(= 1 (get-in (timecode) [:ltc :channel])))
  (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:backend :input :ltc :requests :line])))
  (events/write-state! update-in [:backend :input :ltc] assoc :open {:device "USB Audio" :channel 1})
  (events/write-state! assoc-in [:backend :timecode] {:source :ltc :state :running :fps 25 :text "01:02:03:10" :level :ok :at-ms 1})
  (ui/assert-text! "#timecode-ltc-level" "Signal OK")
  (ui/assert-text! "#timecode-readout" "SMPTE LTC (audio input): Running · 01:02:03:10 · 25 fps")
  (events/write-state! assoc-in [:backend :timecode] {:source :ltc :state :stopped :fps nil :text nil :level :none :at-ms 2})
  (ui/assert-text! "#timecode-ltc-level" "No signal")
  (ui/assert-text! "#timecode-readout" "SMPTE LTC (audio input): Stopped")
  (testing "the input it is set to, unplugged"
    (reads! "USB Audio" "#timecode-ltc-device")
    (list-ltc! [])
    (reads! "USB Audio (not found)" "#timecode-ltc-device")))

(deftest a-bad-saved-ltc-channel-draws-channel-1-test
  (doseq [bad [##Inf "1" nil 1000000000 -2 1.5]]
    (events/write-state! update-in [:config :timecode] assoc :source :ltc :ltc {:device "USB Audio" :channel bad})
    (open-settings!)
    (ui/wait-for! #(= "Channel 1" (some-> ^ComboBox (ui/query "#timecode-ltc-channel") .getValue :name)))
    (is (= 1 (count (.getItems ^ComboBox (ui/query "#timecode-ltc-channel")))) (pr-str bad))
    (ui/click! (ui/robot) "#grid-tab")))

(deftest a-choice-shows-its-text-when-its-list-changes-with-it-test
  (events/write-state! update-in [:config :timecode] assoc :source :ltc :ltc {:device "Mic" :channel 0})
  (list-ltc! [{:name "Mic" :channels 1}])
  (open-settings!)
  (testing "LTC's input, unplugged and back"
    (reads! "Mic" "#timecode-ltc-device")
    (list-ltc! [])
    (reads! "Mic (not found)" "#timecode-ltc-device")
    (list-ltc! [{:name "Mic" :channels 1}])
    (reads! "Mic" "#timecode-ltc-device"))
  (testing "its channel, past the ones listed"
    (reads! "Channel 1" "#timecode-ltc-channel")
    (events/write-state! assoc-in [:config :timecode :ltc :channel] 3)
    (reads! "Channel 4" "#timecode-ltc-channel"))
  (testing "the source, one that is only offered while it is set"
    (reads! "SMPTE LTC (audio input)" "#timecode-source")
    (events/write-state! assoc-in [:config :timecode :source] :artnet)
    (reads! "Art-Net timecode" "#timecode-source")
    (events/write-state! assoc-in [:config :timecode :source] :mtc)
    (reads! "MIDI timecode (MTC)" "#timecode-source"))
  (testing "MTC's input, one that isn't connected"
    (reads! "Any input" "#timecode-mtc-input")
    (events/write-state! assoc-in [:config :timecode :mtc-input] "Gone")
    (reads! "Gone" "#timecode-mtc-input")))
