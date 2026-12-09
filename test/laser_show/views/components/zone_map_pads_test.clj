(ns laser-show.views.components.zone-map-pads-test
  "The zone map pads' tooltips as data: a map pad's and CYCLE's; and their
   menus, mounted with views.harness."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.views.components.zone-map-pads :as zone-map-pads]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene.control Control MenuItem]))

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

(defn- zmp-menu-items
  [state desc]
  (harness/mounted state harness/unbounded desc []
                   (fn [{:keys [root]}]
                     (mapv (fn [^MenuItem item] [(.getId item) (.getText item) (.isDisable item)])
                           (.getItems (.getContextMenu ^Control root))))))

(deftest map-pad-menus-learn-with-the-shared-items-test
  (let [state (assoc-in (domains/build-initial-state) [:config :input :trigger-map note-36]
                        {:type :zone-map :target :map/odd-even})]
    (is (= [["zone-map-pad-odd-even-bar" "Switch on the bar" false]
            [nil nil false]
            ["zone-map-pad-odd-even-learn" "Learn Control…" false]
            ["zone-map-pad-odd-even-cancel-learn" "Cancel Learning" true]
            ["zone-map-pad-odd-even-clear" "Clear Control (MIDI Ch 1 Note 36)" false]
            [nil nil false]
            ["zone-map-pad-odd-even-edit" "Edit maps…" false]]
           (mapv (fn [[id text disable?]] [id (when id text) disable?])
                 (zmp-menu-items state {:fx/type zone-map-pads/map-pad :map-id :map/odd-even :size :large}))))
    (is (= [["zone-map-chip-cycle-learn" "Learn Control…" false]
            ["zone-map-chip-cycle-cancel-learn" "Cancel Learning" true]
            ["zone-map-chip-cycle-clear" "Clear Control" true]]
           (take-last 3 (zmp-menu-items state {:fx/type zone-map-pads/cycle-pad :size :small}))))))
