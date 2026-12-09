(ns laser-show.views.zone-patterns-desc-test
  "Zone patterns as the views describe them for a state (test-support.desc):
   the cue editor's Pattern chip names the zones in its styles, and the
   pattern and map pads show for a pattern stored anywhere, dim while
   nothing runs them. Choosing, playing and learning them is
   laser-show.ui-test.zone-patterns-test's."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]
            [laser-show.views.root :as root]))

(defn- main
  [state tab]
  (desc/render (desc/context (assoc-in state [:ui :active-tab] tab)) {:fx/type root/main-layout}))

(deftest footer-chip-menu-names-the-zones-test
  (testing "zones revisions ZV3: the styles' lanes say A and B by their names"
    (let [state (-> (desc/starter-state)
                    (update-in [:zones :labels] assoc :zone/a "Drops" :zone/b "Fans")
                    (desc/run {:event/type :cue-chain/open-editor :col 0 :row 0}))
          tree (desc/render (desc/context state) {:fx/type cue-editor/cue-chain-editor-dialog})]
      (is (= ["None" "Alternate   Drops ⇄ Fans" "Chase   across every laser" "Ping-pong   across every laser"
              "Random   across every laser" "Shift   Drops → Fans" "Swap   Drops ⇄ Fans (what's in them)" ""
              "Step grid…" "Edit pattern…"]
             (mapv #(str/trim (str/replace (str (:text %)) #"^✓ " "")) (:items (desc/by-id tree "pattern-chip-cue"))))))))

(deftest stored-pattern-and-cycle-show-pads-without-running-test
  (let [s0 (desc/starter-state)
        nested {:active? true
                :items [{:id #uuid "00000000-0000-0000-0000-0000000000e1" :type :group :name "Outer"
                         :items [{:id #uuid "00000000-0000-0000-0000-0000000000e2" :type :group :name "Off" :enabled? false
                                  :items [(assoc (zone-patterns/preset-instance :chase :cell)
                                                 :id #uuid "00000000-0000-0000-0000-0000000000e3")
                                          {:id #uuid "00000000-0000-0000-0000-0000000000e4" :effect-id :scale :params {}}]}]}]}
        cycle {:active? true
               :items [(assoc (zone-patterns/cycle-instance) :id #uuid "00000000-0000-0000-0000-0000000000e5" :enabled? false)]}
        dim? (fn [tree id] (contains? (desc/style-classes tree id) "zone-map-pad-dim"))]
    (is (not (desc/visible? (main s0 :grid) "zone-map-strip")) "a new show: no pads")
    (testing "a pattern in a disabled group: the pattern and map pads, CYCLE dim"
      (let [s (assoc-in s0 [:chains :effect-chains [2 1]] nested)
            grid (main s :grid)
            perform (main s :perform)]
        (is (desc/visible? grid "pattern-strip"))
        (is (desc/visible? grid "zone-map-strip"))
        (is (dim? grid "zone-map-chip-cycle"))
        (is (desc/visible? perform "pattern-row"))
        (is (desc/visible? perform "zone-map-row"))
        (is (dim? perform "zone-map-pad-cycle"))))
    (testing "a disabled Map cycle instead: the map pads only, CYCLE still dim"
      (let [s (assoc-in s0 [:chains :effect-chains [2 1]] cycle)
            grid (main s :grid)
            perform (main s :perform)]
        (is (not (desc/visible? perform "pattern-row")))
        (is (desc/visible? perform "zone-map-row"))
        (is (dim? perform "zone-map-pad-cycle"))
        (is (= "Switch on a Map cycle cell on the Effects grid" (desc/tooltip perform "zone-map-pad-cycle")))
        (is (not (desc/visible? grid "pattern-strip")))
        (is (desc/visible? grid "zone-map-strip"))
        (is (dim? grid "zone-map-chip-cycle"))))
    (testing "removed: neither"
      (is (not (desc/visible? (main s0 :grid) "pattern-strip")))
      (is (not (desc/visible? (main s0 :perform) "zone-map-row")))
      (is (not (desc/visible? (main s0 :perform) "pattern-row"))))))
