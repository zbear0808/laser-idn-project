(ns laser-show.ui-test.cue-speed-test
  "A grid cue's Speed in the cue chain editor's footer: a typed number, read in
   0.25..4, and ∿ to follow a MIDI CC, OSC or Fader."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control ComboBox TextField]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- speed [] (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :speed) ::none))

(defn- field-text [selector]
  (let [^TextField field (ui/first-node selector)]
    (ui/on-fx-thread #(.getText field))))

(defn- enter! [selector text]
  (let [robot (ui/robot)]
    (ui/fill! robot selector text)
    (ui/submit! robot selector)))

(deftest speed-field-sets-the-cue-speed-test
  (events/write-state! tg/with-cue [0 0]
                       {:items [{:type :preset :id (random-uuid) :preset-id :circle :enabled? true :effects []}]})
  (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
  (is (ui/wait-for! #(= "1.00" (field-text "#cue-speed"))) "a cue without a Speed shows 1")
  (enter! "#cue-speed" "2")
  (is (ui/wait-for! #(= 2.0 (speed))) "typed")
  (enter! "#cue-speed" "9")
  (is (ui/wait-for! #(and (= 4.0 (speed)) (= "4.00" (field-text "#cue-speed")))) "read in 0.25..4")
  (enter! "#cue-speed" "1")
  (is (ui/wait-for! #(= ::none (speed))) "1 is no Speed")
  (ui/click! (ui/robot) "#mod-knob-cue-speed")
  (is (ui/wait-for! #(= :midi (:type (speed)))) "∿: it follows a MIDI CC")
  (is (ui/wait-for! #(some? (ui/first-node "#modulator-cue-speed-cc-field"))))
  (is (every? #(= :external (:category %))
              (let [^ComboBox combo (ui/first-node "#modulator-type-cue-speed")]
                (ui/on-fx-thread #(vec (.getItems combo))))))
  (enter! "#modulator-cue-speed-cc-field" "22")
  (is (ui/wait-for! #(= 22 (:cc (speed)))) "the knob's CC")
  (ui/click! (ui/robot) "#mod-knob-cue-speed")
  (is (ui/wait-for! #(= 2.125 (speed))) "off: the knob's middle, 0.25..4"))
