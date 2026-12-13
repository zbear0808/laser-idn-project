(ns laser-show.views.components.visual-editors.canvas-interaction-test
  "The editors' shared hit test, and what a mouse event tells a callback."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(deftest nearest-within-test
  (is (= :b (ci/nearest-within 5 {:a 4 :b 1 :c 3} [:a :b :c])))
  (is (= :a (ci/nearest-within 5 {:a 2 :b 2} [:a :b])) "the first of equal distances, as sort-by then first")
  (is (nil? (ci/nearest-within 5 {:a 5 :b 9} [:a :b])) "under the threshold, not at it")
  (is (= :b (ci/nearest-within 5 {:b 1} [:a :b])) "an x dist can't place is skipped")
  (is (= :b (ci/nearest-within 5 {:a ##NaN :b 4} [:a :b])))
  (is (nil? (ci/nearest-within 5 {} []))))

(defn- mouse-event
  [click-count shift?]
  (MouseEvent. MouseEvent/MOUSE_PRESSED 1.0 2.0 1.0 2.0 MouseButton/PRIMARY (int click-count)
               (boolean shift?) false false false true false false true false false nil))

(deftest click-count-reaches-the-modifiers-test
  (is (= 2 (:click-count (ci/mouse-modifiers (mouse-event 2 false)))) "a double-click's second press")
  (is (= 1 (:click-count (ci/mouse-modifiers (mouse-event 1 true)))))
  (is (true? (:shift? (ci/mouse-modifiers (mouse-event 1 true)))))
  (is (= #{:shift? :shortcut? :alt? :click-count} (set (keys (ci/mouse-modifiers (mouse-event 1 false)))))))
