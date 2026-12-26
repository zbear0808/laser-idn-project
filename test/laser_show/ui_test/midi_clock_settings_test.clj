(ns laser-show.ui-test.midi-clock-settings-test
  "Settings → MIDI Clock: the three switches and
   the clock's readout. No MIDI input: the readout comes from a written
   [:backend :input :midi :clock], as the show clock's status writes it."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- midi [] (get-in (state/get-raw-state) [:config :midi]))

(defn- click-shown! [selector]
  (ui/scroll-into-view! selector)
  (ui/click! (ui/robot) selector))

(deftest clock-switches-test
  (ui/click! (ui/robot) "#settings-tab")
  (ui/assert-visible! "#midi-clock-settings")
  (ui/assert-text! "#midi-clock-readout" "No clock")
  (is (every? false? (map ui/selected? ["#midi-clock-follow-checkbox" "#midi-clock-transport-checkbox" "#midi-mmc-checkbox"]))
      "all off by default")
  (events/write-state! update-in [:backend :link] assoc :link-enabled? true :sync-enabled? true)
  (click-shown! "#midi-clock-follow-checkbox")
  (ui/wait-for! #(true? (:clock-follow? (midi))))
  (is (false? (get-in (state/get-raw-state) [:backend :link :sync-enabled?])) "Link sync went off")
  (click-shown! "#midi-clock-transport-checkbox")
  (ui/wait-for! #(true? (:clock-transport? (midi))))
  (click-shown! "#midi-mmc-checkbox")
  (ui/wait-for! #(true? (:mmc? (midi))))
  (click-shown! "#midi-mmc-checkbox")
  (ui/wait-for! #(false? (:mmc? (midi))))
  (ui/wait-for! #(not (ui/selected? "#midi-mmc-checkbox")))
  (events/write-state! assoc-in [:backend :input :midi :available-devices] ["Drum machine"])
  (ui/select! (ui/robot) "#midi-clock-input" "Drum machine")
  (ui/wait-for! #(= "Drum machine" (:clock-input (midi))))
  (ui/select! (ui/robot) "#midi-clock-input" "Any input")
  (ui/wait-for! #(nil? (:clock-input (midi))))
  (ui/scroll-into-view! "#midi-mmc-device-id-field")
  (ui/fill! (ui/robot) "#midi-mmc-device-id-field" "16")
  (ui/submit! (ui/robot) "#midi-mmc-device-id-field")
  (ui/wait-for! #(= 16 (:mmc-device-id (midi))))
  (ui/fill! (ui/robot) "#midi-mmc-device-id-field" "")
  (ui/submit! (ui/robot) "#midi-mmc-device-id-field")
  (ui/wait-for! #(nil? (:mmc-device-id (midi))))
  (events/write-state! assoc-in [:backend :input :midi :clock] {:state :running :bpm 121.5 :command nil})
  (ui/assert-text! "#midi-clock-readout" "Clock: 121.5 BPM"))

(deftest an-input-that-isnt-connected-shows-its-name-test
  (ui/click! (ui/robot) "#settings-tab")
  (ui/scroll-into-view! "#midi-clock-input")
  (is (ui/wait-for! #(= "Any input" (ui/combo-text "#midi-clock-input"))))
  (events/write-state! assoc-in [:config :midi :clock-input] "Gone")
  (is (ui/wait-for! #(= "Gone" (ui/combo-text "#midi-clock-input")))))
