(ns laser-show.ui-test.djlink-settings-test
  "Settings → CDJ network (Pro DJ Link). No CDJ and no
   socket: the decks are simulated (laser-show.input.djlink-sim), which
   send the same events the real connection does, and the switch is never
   turned on (it would start beat-link)."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.djlink-fixtures :as fx]
            [laser-show.input.djlink-sim :as sim]
            [laser-show.state.core :as state]
            [laser-show.timeline.shows :as shows]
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

(defn- add-decks! []
  (sim/add-deck! 1 {:track fx/strobe :bpm 128.0 :master? true})
  (sim/add-deck! 2 {:model "CDJ-2000NXS2" :caps {:precise? false :metadata? true :beats? true}
                    :track {:title "Ghosts 'n' Stuff" :artist "deadmau5" :duration-ms 380000}})
  (sim/add-deck! 3 {:model "CDJ-3000X" :caps {:precise? false :metadata? false :beats? false}
                    :track {:title "Hidden" :artist "x" :duration-ms 1000}})
  (sim/add-deck! 4 {:model "XDJ-RX2"}))

(deftest deck-table-shows-simulated-decks
  (open-settings!)
  (ui/assert-text! "#djlink-status" "Off")
  (ui/assert-text! "#djlink-no-decks" "No decks on the network.")
  (add-decks!)
  (sim/play! 1)
  (ui/assert-text! "#djlink-status" "Simulated decks")
  (ui/assert-text! "#djlink-deck-1-model" "CDJ-3000")
  (ui/assert-text! "#djlink-deck-1-track" "Strobe — deadmau5")
  (ui/assert-text! "#djlink-deck-1-playing?" "Yes")
  (ui/assert-text! "#djlink-deck-1-master?" "Yes")
  (ui/assert-text! "#djlink-deck-1-quality" "Exact")
  (ui/assert-text! "#djlink-deck-1-show" "no show")
  (ui/assert-text! "#djlink-deck-2-track" "Ghosts 'n' Stuff — deadmau5")
  (ui/assert-text! "#djlink-deck-2-playing?" "—")
  (ui/assert-text! "#djlink-deck-2-quality" "Beat-estimated")
  (ui/assert-text! "#djlink-deck-3-track" "Not identified")
  (ui/assert-text! "#djlink-deck-3-quality" "—")
  (ui/assert-text! "#djlink-deck-3-show" "track not identified")
  (ui/assert-text! "#djlink-deck-4-track" "—")
  (ui/assert-text! "#djlink-deck-4-show" "—")
  (ui/assert-visible! "#djlink-deck-4-warning")
  (ui/assert-no-node! "#djlink-deck-1-warning")
  (is (false? (ui/selected? "#djlink-enabled")) "the real connection's switch stays off")
  (sim/pause! 1)
  (ui/assert-text! "#djlink-deck-1-playing?" "—")
  (sim/remove-deck! 4)
  (ui/wait-for! #(empty? (ui/query-all "#djlink-deck-4-model")))
  (sim/stop!)
  (ui/assert-text! "#djlink-status" "Off")
  (ui/assert-text! "#djlink-no-decks" "No decks on the network."))

(deftest deck-table-shows-the-playing-tempo
  (open-settings!)
  (add-decks!)
  (ui/assert-text! "#djlink-deck-1-bpm" "128.0")
  (ui/assert-text! "#djlink-deck-2-bpm" "—")
  (ui/assert-text! "#djlink-deck-4-bpm" "—")
  (sim/set-pitch! 1 1.06)
  (ui/assert-text! "#djlink-deck-1-bpm" "135.7")
  (sim/set-pitch! 1 0.92)
  (ui/assert-text! "#djlink-deck-1-bpm" "117.8"))

(def ^:private opener #uuid "00000000-0000-4000-8000-000000000001")

(deftest deck-table-shows-matched-show
  (open-settings!)
  (events/write-state! assoc-in [:chains :shows opener]
                       (assoc (shows/new-show {:name "Opener"}) :show/track fx/strobe))
  (sim/add-deck! 1 {:track fx/strobe :bpm 128.0})
  (ui/assert-text! "#djlink-deck-1-show" "Opener")
  (sim/play! 1)
  (ui/wait-for! #(= 1 (get-in (state/get-raw-state) [:backend :djlink :driving])))
  (is (= opener (get-in (state/get-raw-state) [:backend :djlink :decks 1 :show-id]))))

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
