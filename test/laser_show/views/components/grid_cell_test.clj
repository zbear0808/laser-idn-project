(ns laser-show.views.components.grid-cell-test
  (:require [clojure.test :refer [are deftest is testing]]
            [laser-show.views.components.grid-cell :as grid-cell])
  (:import [javafx.scene.input MouseButton]))

(defn- held-cue-cell
  [active?]
  (grid-cell/generic-grid-cell
   {:col 2 :row 1 :size [80 60] :cell-type :grid :display-data {:has-content? true :active? active?}
    :label-fn (constantly "A") :on-drag-end {:event/type :grid/pad-release}
    :drag-config {:drag-type :grid-cell :on-drop {:event/type :grid/move-cell}}}))

(deftest a-cue-cells-drag-done-is-the-same-fn-each-render-test
  (is (fn? (:on-drag-done (held-cue-cell false))))
  (is (identical? (:on-drag-done (held-cue-cell false)) (:on-drag-done (held-cue-cell true)))
      "described again as it plays, the cell keeps its drag-done"))

(deftest click-action-test
  (let [action (fn [click-count more]
                 (grid-cell/click-action (merge {:button MouseButton/PRIMARY :click-count click-count :edits? true
                                                 :has-content? true :alt? false}
                                                more)))]
    (testing "a cell with an editor"
      (are [expected click-count more] (= expected (action click-count more))
        :click 1 {}
        nil 2 {}
        nil 3 {}
        :edit 1 {:alt? true}
        nil 2 {:alt? true}
        :click 1 {:has-content? false}
        :edit 2 {:has-content? false}
        :right-click 1 {:button MouseButton/SECONDARY}
        nil 1 {:button MouseButton/MIDDLE}))
    (testing "one without (the vibe picker's): each click of a double-click counts"
      (is (= [:click :click] (mapv #(action % {:edits? false}) [1 2]))))))
