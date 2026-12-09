(ns laser-show.views.grid-desc-test
  "The Grid and Effects tabs' hint lines for a state, as descriptions
   (test-support.desc): what a click does, and on the Effects tab, while no
   cell has an effect but a new project's Master, what effect cells are.
   Clicks, drags and menus are laser-show.ui-test.grid-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.root :as root]))

(defn- hint
  [state tab id]
  (let [tree (desc/render (desc/context (assoc-in state [:ui :active-tab] tab)) {:fx/type root/main-layout})]
    (when (desc/visible? tree id)
      (:text (desc/by-id tree id)))))

(deftest hints-describe-the-clicks-test
  (let [s0 (desc/starter-state)]
    (testing "the Grid tab: a click plays, a double-click or the menu edits"
      (is (= "Click: play or stop · Double-click or right-click: edit · Drag: move" (hint s0 :grid "grid-hint")))
      (is (nil? (hint s0 :grid "grid-empty-hint"))))
    (testing "the Effects tab, while no cell has an effect but a new project's Master: what they are, and how to start"
      (is (= "Master" (get-in s0 [:chains :effect-chains [0 3] :name])))
      (is (= "Click: on or off · Double-click or right-click: edit · Drag: move" (hint s0 :effects "grid-hint")))
      (is (= "Effect cells change every playing cue. Double-click one to start" (hint s0 :effects "grid-empty-hint"))))
    (testing "an empty grid too"
      (is (= "Effect cells change every playing cue. Double-click one to start"
             (hint (assoc-in s0 [:chains :effect-chains] {}) :effects "grid-empty-hint"))))
    (testing "once a cell has one, the line goes"
      (let [s (assoc-in s0 [:chains :effect-chains [3 1]]
                        {:active? false
                         :items [{:id #uuid "00000000-0000-0000-0000-0000000031a1" :type :effect :effect-id :scale
                                  :enabled? true :params {}}]})]
        (is (nil? (hint s :effects "grid-empty-hint")))
        (is (some? (hint s :effects "grid-hint")))))))
