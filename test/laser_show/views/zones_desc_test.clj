(ns laser-show.views.zones-desc-test
  "What the Target chips and the zone map editor say for a state, as
   descriptions (test-support.desc): where an inherited target comes from,
   the cue editor's footer chip, and a map's Past the lanes chip. A menu
   item's event runs through the event pipeline
   (events/handle-event-pipeline), so its undo step is the app's. Opening
   a chip's menu and picking from it is laser-show.ui-test.zones-test's."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.history :as history]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]))

(defn- through-pipeline
  [state event]
  (:state (events/handle-event-pipeline (assoc event :state state :time 0))))

(defn- chip-item-event
  [tree chip text]
  (some #(when (and (= :menu-item (:fx/type %))
                    (= text (str/trim (str/replace (str (:text %)) #"^✓ " ""))))
           (:on-action %))
        (desc/descs (desc/by-id tree chip))))

(defn- chip-item-texts
  [tree chip]
  (mapv :text (:items (desc/by-id tree chip))))

(defn- text-of
  [tree id]
  (:text (desc/by-id tree id)))

(defn- cue-editor-at-a1
  [state]
  (desc/run state {:event/type :cue-chain/open-editor :col 0 :row 0}))

(defn- cue-editor-tree
  [state]
  (desc/render (desc/context state) {:fx/type cue-editor/cue-chain-editor-dialog}))

(deftest chip-says-where-an-inherited-target-comes-from-test
  (let [s0 (-> (desc/starter-state)
               (assoc-in [:grid :column-targets] {0 :zone/a})
               (assoc-in [:zones :labels :zone/a] "Beams")
               cue-editor-at-a1)
        tree (cue-editor-tree s0)]
    (is (= "(Beams → Left)" (text-of tree "target-chip-item")))
    (is (= "from column 1" (text-of tree "target-from-item")))
    (is (= "(Beams → Left)" (text-of tree "target-chip-cue")))
    (is (= "from column 1" (text-of tree "target-from-cue")))
    (is (= "✓ Inherit (Beams → Left · from column 1)" (first (chip-item-texts tree "target-chip-item"))))
    (testing "the cue's own target: the item says it comes from the cue"
      (let [s (through-pipeline s0 (chip-item-event tree "target-chip-cue" "B → Right"))
            tree (cue-editor-tree s)]
        (is (= :zone/b (get-in s [:chains :cue-chains [0 0] :target])))
        (is (= "(B → Right)" (text-of tree "target-chip-item")))
        (is (= "from the cue" (text-of tree "target-from-item")))
        (is (= "B → Right" (text-of tree "target-chip-cue")))
        (is (nil? (desc/by-id tree "target-from-cue")) "the cue's own: no from")))
    (testing "neither: the show default"
      (let [tree (cue-editor-tree (-> s0
                                      (update-in [:chains :cue-chains [0 0]] dissoc :target)
                                      (assoc-in [:grid :column-targets] {})
                                      (assoc-in [:config :default-target] :graphics)))]
        (is (= "(Graphics)" (text-of tree "target-chip-item")))
        (is (= "from the show default" (text-of tree "target-from-item")))))))

(deftest footer-says-target-test
  (let [s0 (cue-editor-at-a1 (desc/starter-state))
        tree (cue-editor-tree s0)]
    (is (some #{"Target:"} (map :text (desc/with-class (first (desc/with-class tree "dialog-footer")) "target-field-label"))))
    (is (= "Where the cue's content goes, unless an item, a group or a track sets its own" (desc/tooltip tree "target-chip-cue")))
    (is (= "(All)" (text-of tree "target-chip-cue")))
    (let [s (through-pipeline s0 (chip-item-event tree "target-chip-cue" "Graphics"))
          tree (cue-editor-tree s)]
      (is (= :graphics (get-in s [:chains :cue-chains [0 0] :target])))
      (is (= "Graphics" (text-of tree "target-chip-cue")))
      (is (= "(Graphics)" (text-of tree "target-chip-item")))
      (is (= "from the cue" (text-of tree "target-from-item")))
      (testing "an undo step: Change Cue Target"
        (is (= "Change Cue Target" (history/undo-label (:history s))))))))

(defn- warnings
  [tree]
  (into [] (comp (filter #(= :label (:fx/type %))) (keep :text)) (desc/descs (desc/by-id tree "zone-map-warnings"))))

(defn- d-goes-nowhere?
  [tree]
  (boolean (some #(str/starts-with? % "Zone D goes nowhere:") (warnings tree))))

(deftest past-lanes-chip-sends-the-rest-test
  (let [s0 (-> (desc/starter-state)
               (assoc-in [:chains :cue-chains [0 0] :items 0 :target] :zone/d)
               (assoc-in [:zone-maps :map/custom-1] {:name "Two lanes" :lanes [:auto/left :auto/right] :overrides {}})
               (assoc-in [:ui :zone-maps :selected] :map/custom-1))
        tree (desc/main-window s0 :zones)]
    (testing "your map: nowhere to start, and the warning says what to do"
      (is (= "Nowhere" (text-of tree "zone-map-past-lanes")))
      (is (some #{"Zone D goes nowhere: this map has 2 lanes. Give it a lane or an override, or set Past the lanes."}
                (warnings tree)))
      (is (= ["✓ Nowhere" "   All" "GROUPS"] (take 3 (chip-item-texts tree "zone-map-past-lanes"))) "Nowhere, All, then the groups"))
    (testing "All sends D there, one undo step"
      (let [s (through-pipeline s0 (chip-item-event tree "zone-map-past-lanes" "All"))
            tree (desc/main-window s :zones)]
        (is (= :all (get-in s [:zone-maps :map/custom-1 :past-lanes])))
        (is (= "All" (text-of tree "zone-map-past-lanes")))
        (is (= "A → Left · B → Right · D → All" (text-of tree "zone-map-zones")))
        (is (not (d-goes-nowhere? tree)))
        (is (= "Edit Zone Map" (history/undo-label (:history s))))
        (testing "Nowhere takes it back"
          (let [s (through-pipeline s (chip-item-event tree "zone-map-past-lanes" "Nowhere"))]
            (is (not (contains? (get-in s [:zone-maps :map/custom-1]) :past-lanes)))
            (is (= "Nowhere" (text-of (desc/main-window s :zones) "zone-map-past-lanes")))))))))
