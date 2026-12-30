(ns laser-show.ui-test.djlink-settings-test
  "Settings → CDJ network (Pro DJ Link). No CDJ and no
   socket: the decks are simulated (laser-show.input.djlink-sim), which
   send the same events the real connection does, and the switch is never
   turned on (it would start beat-link)."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.input.djlink-fixtures :as fx]
            [laser-show.input.djlink-sim :as sim]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each
  fixtures/with-app
  (fn [t]
    (try (t) (finally (sim/stop!) (fx/reset-positions!)))))

(defn- open-settings! []
  (ui/click! (ui/robot) "#settings-tab")
  (ui/assert-visible! "#djlink-settings"))

(deftest a-deck-comes-plays-and-goes-test
  (open-settings!)
  (ui/assert-text! "#djlink-status" "Off")
  (ui/assert-text! "#djlink-no-decks" "No decks on the network.")
  (sim/add-deck! 1 {:track fx/strobe :bpm 128.0})
  (sim/add-deck! 4 {:model "XDJ-RX2"})
  (ui/assert-text! "#djlink-status" "Simulated decks")
  (ui/assert-text! "#djlink-deck-1-track" "Strobe — deadmau5")
  (ui/assert-text! "#djlink-deck-1-playing?" "—")
  (ui/assert-visible! "#djlink-deck-4-warning")
  (sim/play! 1)
  (ui/assert-text! "#djlink-deck-1-playing?" "Yes")
  (is (false? (ui/selected? "#djlink-enabled")) "the real connection's switch stays off")
  (sim/remove-deck! 4)
  (ui/wait-for! #(empty? (ui/query-all "#djlink-deck-4-model")))
  (sim/stop!)
  (ui/assert-text! "#djlink-status" "Off")
  (ui/assert-text! "#djlink-no-decks" "No decks on the network."))

(deftest latency-field-sets-the-pref
  (open-settings!)
  (let [robot (ui/robot)]
    (ui/fill! robot "#djlink-latency-field" "40")
    (ui/submit! robot "#djlink-latency-field")
    (ui/wait-for! #(= 40 (get-in (state/get-raw-state) [:config :djlink :latency-ms])))
    (is (= 40 (get-in (state/get-raw-state) [:config :djlink :latency-ms])))
    (ui/fill! robot "#djlink-latency-field" "900")
    (ui/submit! robot "#djlink-latency-field")
    (ui/wait-for! #(= 500 (get-in (state/get-raw-state) [:config :djlink :latency-ms])))
    (ui/assert-text! "#djlink-latency-field" "500")))
