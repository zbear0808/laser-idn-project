(ns laser-show.views.components.zone-map-pads-test
  "The zone map pads' tooltips as data: a map pad's and CYCLE's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.zone-map-pads :as zone-map-pads]))

(def ^:private note-36
  {:source :midi :channel 0 :note 36})

(deftest chip-tooltip-says-what-a-press-does-test
  (is (= "Switch to Odd / Even on the next beat (Shift: the bar)" (zone-map-pads/chip-tooltip {:name "Odd / Even"})))
  (is (= "Switch to Odd / Even on the next bar" (zone-map-pads/chip-tooltip {:name "Odd / Even" :bar? true})))
  (is (= "Odd / Even: the manual map" (zone-map-pads/chip-tooltip {:name "Odd / Even" :active? true :pending :beat})))
  (is (= "Odd / Even: switching on the next beat" (zone-map-pads/chip-tooltip {:name "Odd / Even" :pending :beat})))
  (is (= "Odd / Even: switching on the next bar" (zone-map-pads/chip-tooltip {:name "Odd / Even" :pending :bar})))
  (testing "then its controls"
    (is (= "Odd / Even: the manual map · MIDI Ch 1 Note 36"
           (zone-map-pads/chip-tooltip {:name "Odd / Even" :active? true :bindings [note-36]})))))

(deftest cycle-tooltip-says-what-the-cycle-does-test
  (is (= "Switch on a Map cycle cell on the Effects grid" (zone-map-pads/cycle-tooltip {:on? false :running? true :pending :bar})))
  (is (= "Carrying the Map cycle on, on the next bar" (zone-map-pads/cycle-tooltip {:on? true :pending :bar})))
  (is (= "Carrying the Map cycle on, on the next beat" (zone-map-pads/cycle-tooltip {:on? true :pending :beat :running? true})))
  (is (= "Map cycle: Left / Right, a bar each"
         (zone-map-pads/cycle-tooltip {:on? true :running? true :description "Map cycle: Left / Right, a bar each"})))
  (is (= "Paused: a map pad's press holds its map. Press to carry the Map cycle on, on the next beat (Shift: the bar)"
         (zone-map-pads/cycle-tooltip {:on? true})))
  (is (= "Paused: a map pad's press holds its map. Press to carry the Map cycle on, on the next bar · MIDI Ch 1 Note 36"
         (zone-map-pads/cycle-tooltip {:on? true :bar? true :bindings [note-36]}))))
