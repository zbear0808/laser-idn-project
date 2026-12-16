(ns laser-show.views.components.grid-cell-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.grid-cell :as grid-cell]))

(defn- held-cue-cell
  [active?]
  (grid-cell/generic-grid-cell
   {:col 2 :row 1 :cell-type :grid :display-data {:has-content? true :active? active?}
    :label-fn (constantly "A") :on-drag-end {:event/type :grid/pad-release}
    :drag-config {:drag-type :grid-cell :on-drop {:event/type :grid/move-cell}}}))

(deftest a-cue-cells-drag-done-is-the-same-fn-each-render-test
  (is (fn? (:on-drag-done (held-cue-cell false))))
  (is (identical? (:on-drag-done (held-cue-cell false)) (:on-drag-done (held-cue-cell true)))
      "described again as it plays, the cell keeps its drag-done"))
