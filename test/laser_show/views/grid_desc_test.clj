(ns laser-show.views.grid-desc-test
  "The Grid and Effects tabs' hint lines for a state, as descriptions
   (test-support.desc): what a click does, and on the Effects tab, while no
   cell has an effect but a new project's Master, what effect cells are.
   Clicks, drags and menus are laser-show.ui-test.grid-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.desc :as desc]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.shortcuts :as shortcuts]))

(defn- hint
  [state tab id]
  (let [tree (desc/main-window state tab)]
    (when (desc/visible? tree id)
      (:text (desc/by-id tree id)))))

(deftest hints-describe-the-clicks-test
  (let [s0 (desc/starter-state)]
    (testing "the Grid tab: a click plays, the menu or an Alt-click edits"
      (is (= (str "Click: play or stop · Right-click or " (shortcuts/alt-click-text) ": edit · Drag: move") (hint s0 :grid "grid-hint")))
      (is (nil? (hint s0 :grid "grid-empty-hint"))))
    (testing "the Effects tab, while no cell has an effect but a new project's Master: what they are, and how to start"
      (is (= "Master" (get-in s0 (tg/fx-path s0 [0 3] :name))))
      (is (= (str "Click: on or off · Right-click or " (shortcuts/alt-click-text) ": edit · Drag: move") (hint s0 :effects "grid-hint")))
      (is (= "Effect cells change every playing cue. The Master runs last and dims the others, whatever cell it is in. Double-click an empty one to start" (hint s0 :effects "grid-empty-hint"))))
    (testing "an empty grid too"
      (is (= "Effect cells change every playing cue. The Master runs last and dims the others, whatever cell it is in. Double-click an empty one to start"
             (hint (assoc-in s0 [:chains :effect-chains] {}) :effects "grid-empty-hint"))))
    (testing "once a cell has one, the line goes"
      (let [s (tg/with-fx s0 [3 1] {:active? false
                         :items [{:id #uuid "00000000-0000-0000-0000-0000000031a1" :type :effect :effect-id :scale
                                  :enabled? true :params {}}]})]
        (is (nil? (hint s :effects "grid-empty-hint")))
        (is (some? (hint s :effects "grid-hint")))))))
