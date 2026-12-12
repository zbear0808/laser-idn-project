(ns laser-show.views.zone-patterns-desc-test
  "Zone patterns as the views describe them for a state (test-support.desc):
   the cue editor's Pattern chip names the places in its styles, and the
   pattern pads show for a pattern stored anywhere. Choosing, playing and learning them is
   laser-show.ui-test.zone-patterns-test's."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]))

(deftest footer-chip-menu-names-the-places-test
  (testing "the styles' lanes say Left and Right (zone maps removal Q1)"
    (let [state (desc/run (desc/starter-state) {:event/type :cue-chain/open-editor :col 0 :row 0})
          tree (desc/render (desc/context state) {:fx/type cue-editor/cue-chain-editor-dialog})]
      (is (= ["None" "Alternate   Left ⇄ Right" "Chase   across every laser" "Ping-pong   across every laser"
              "Random   across every laser" "Shift   Left → Right" "Swap   Left ⇄ Right (what's in them)" ""
              "Step grid…" "Edit pattern…"]
             (mapv #(str/trim (str/replace (str (:text %)) #"^✓ " "")) (:items (desc/by-id tree "pattern-chip-cue"))))))))

(deftest stored-pattern-shows-pads-without-running-test
  (let [s0 (desc/starter-state)
        nested {:active? true
                :items [{:id #uuid "00000000-0000-0000-0000-0000000000e1" :type :group :name "Outer"
                         :items [{:id #uuid "00000000-0000-0000-0000-0000000000e2" :type :group :name "Off" :enabled? false
                                  :items [(assoc (zone-patterns/preset-instance :chase :cell)
                                                 :id #uuid "00000000-0000-0000-0000-0000000000e3")
                                          {:id #uuid "00000000-0000-0000-0000-0000000000e4" :effect-id :scale :params {}}]}]}]}]
    (is (not (desc/visible? (desc/main-window s0 :grid) "pattern-strip")) "a new show: no pads")
    (testing "a pattern in a disabled group: the pattern pads"
      (let [s (assoc-in s0 [:chains :effect-chains [2 1]] nested)]
        (is (desc/visible? (desc/main-window s :grid) "pattern-strip"))
        (is (desc/visible? (desc/main-window s :perform) "pattern-row"))))
    (testing "removed: none"
      (is (not (desc/visible? (desc/main-window s0 :perform) "pattern-row"))))))
