(ns laser-show.state.panels-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.panels :as panels]))

(def ^:private groups (panels/specs :zones/groups))

(deftest every-panel-is-whole-test
  (doseq [[id {:keys [title unit default inside] lo :min hi :max}] panels/specs]
    (if unit
      (do (is (contains? #{:px :fraction} unit) (pr-str id))
          (is (<= lo hi) (pr-str id))
          (when (= :px unit) (is (<= lo default hi) (pr-str id)))
          (is (= default (panels/saved-size id default)) (pr-str id)))
      (do (is (some? title) (str (pr-str id) " has no size, so it hides"))
          (is (nil? (panels/saved-size id 300.0)) (pr-str id))))
    (is (or (nil? inside) (contains? panels/specs inside)) (pr-str id)))
  (is (= (set (keep (fn [[id {:keys [title unit]}]] (when (and title unit) id)) panels/specs))
         (set (mapcat vals (vals panels/places))))
      "every panel that can be hidden has a window and side whose button and keys show it, and no other; one that only folds has its button in place"))

(deftest drag-test
  (doseq [[why px start delta total] [["bigger" 310.0 230 80 1200]
                                      ["not over its biggest" 420.0 230 500 1200]
                                      ["not under its smallest" 160.0 230 -100 1200]
                                      ["under half its smallest: hidden" nil 230 -160 1200]
                                      ["the rest keeps its room" 278.0 230 150 680]]]
    (is (= px (panels/drag groups start delta total panels/unbounded)) why))
  (is (= 240.0 (panels/drag (panels/specs :projectors/calibration) 294 -290 1200 panels/unbounded))
      "one that can't be hidden stops at its smallest"))

(deftest panel-px-test
  (testing "the default, a stored size, and a share of the whole"
    (is (= 230.0 (panels/panel-px groups nil 1200 panels/unbounded)))
    (is (= 310.0 (panels/panel-px groups 310.0 1200 panels/unbounded)))
    (is (= 480.0 (panels/panel-px (panels/specs :main/preview) 0.4 1200 panels/unbounded)))
    (is (= 0.4 (panels/stored-size :main/preview 480 1200)) "which a drag stores"))
  (testing "it shrinks to its smallest when there is no room, then to what there is"
    (is (= 160.0 (panels/panel-px groups 310.0 500 panels/unbounded)))
    (is (= 98.0 (panels/panel-px groups 310.0 100 panels/unbounded)))
    (is (= 0.0 (panels/panel-px groups 310.0 0 panels/unbounded))))
  (testing "it takes what its neighbour can't use, and leaves it its smallest"
    (let [inspector (panels/specs :projectors/inspector)]
      (is (= 698.0 (panels/panel-px inspector nil 1000 {:rest-min 200 :rest-max 300})))
      (is (= 430.0 (panels/panel-px inspector nil 1000 {:rest-min 200 :rest-max 900})))
      (is (= 298.0 (panels/panel-px inspector nil 500 {:rest-min 200 :rest-max 900}))))))

(deftest layout-test
  (doseq [side [:left :right :top :bottom]
          shown [0.0 0.25 0.5 1.0]
          :let [{:keys [panel handle] [start size] :rest} (panels/layout side 200 1000 shown shown)
                in (* shown (+ 200 panels/edge-px))
                [first-part last-part] (if (#{:left :top} side) [panel [start size]] [[start size] panel])]]
    (is (= (- 1000.0 in) size) (pr-str side shown))
    (is (= 200 (second panel)) "it keeps its size while it slides")
    (is (= (first last-part) (+ panels/edge-px (reduce + first-part))) "the edge's room is between the two")
    (is (= (+ (reduce + first-part) (/ panels/edge-px 2)) (+ (first handle) (/ (second handle) 2))) "the handle is centred on it"))
  (testing "a neighbour that jumps has its final size while the panel is halfway"
    (is (= {:panel [-101.0 200] :handle [96.0 panels/grab-px] :rest [202.0 798.0]} (panels/layout :left 200 1000 0.5 1.0)))
    (is (= {:panel [901.0 200] :handle [896.0 panels/grab-px] :rest [0.0 1000.0]} (panels/layout :right 200 1000 0.5 0.0)))))

(deftest key-slot-test
  (let [slot (fn [place code & mods] (panels/key-slot place {:code code :shortcut? true :alt? (some? (some #{:alt} mods)) :shift? (some? (some #{:shift} mods))}))]
    (is (= [:left :bottom :right] [(slot :zones :b) (slot :zones :j) (slot :zones :b :alt)]))
    (is (= [:left :left :bottom :right nil nil nil]
           [(slot :timeline-cue-editor :b) (slot :timeline-cue-editor :b :alt) (slot :timeline-cue-editor :digit3 :alt)
            (slot :timeline-cue-editor :v :alt) (slot :timeline-cue-editor :v)
            (slot :timeline-cue-editor :digit3) (slot :timeline-cue-editor :j)]))
    (is (nil? (slot :zones :b :shift)))
    (is (nil? (panels/key-slot :zones {:code :b :shortcut? false :alt? false :shift? false})))))
