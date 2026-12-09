(ns laser-show.views.components.visual-editors.sizing-test
  "The visual editors' sizes (sizing/dims), and that each editor draws its
   canvas at the size its host gives. Pure: the descriptions only."
  (:require [clojure.test :refer [deftest is testing]]
            [clojure.walk :as cwalk]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.views.components.visual-editors.custom-param-renderers :as renderers]
            [laser-show.views.components.visual-editors.hue-canvas :as hue-canvas]
            [laser-show.views.components.visual-editors.hue-shift-canvas :as hue-shift-canvas]
            [laser-show.views.components.visual-editors.rotate-canvas :as rotate-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.sizing :as sizing]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]))

(deftest no-size-is-full-test
  (is (= (sizing/dims :full) (sizing/dims nil)))
  (is (thrown? IllegalArgumentException (sizing/dims :tiny))))

(deftest compact-is-no-bigger-than-full-test
  (let [full (sizing/dims :full)
        compact (sizing/dims :compact)]
    (is (= (set (keys full)) (set (keys compact))))
    (doseq [k [:square :spacing :padding]]
      (is (< (k compact) (k full)) (str k)))
    (doseq [k [:hue-strip :hue-shift-strip :keyframe-timeline :swatch]]
      (is (every? true? (map <= (k compact) (k full))) (str k)))))

(defn- descs
  [description]
  (let [found (atom [])]
    (cwalk/prewalk (fn [x] (when (and (map? x) (:fx/type x)) (swap! found conj x)) x) description)
    @found))

(defn- of-type [description fx-type]
  (filter #(= fx-type (:fx/type %)) (descs description)))

(defn- texts [description]
  (set (keep #(when (= :label (:fx/type %)) (:text %)) (descs description))))

(defn- square-editors
  [size]
  (let [specs #(:parameters (effects/get-effect %))]
    {"Translate" [(renderers/translate-visual-editor {:current-params {} :param-specs (specs :translate)
                                                      :event-template {:event/type :x} :fx-key :k :size size})
                  spatial-canvas/spatial-canvas
                  "Drag the point to adjust translation"]
     "Corner Pin" [(renderers/corner-pin-visual-editor {:current-params {} :event-template {:event/type :x}
                                                        :reset-event {:event/type :r} :fx-key :k :size size})
                   spatial-canvas/spatial-canvas
                   "Drag corners to adjust perspective mapping"]
     "Rotation" [(renderers/rotate-visual-editor {:current-params {:angle 0.0} :param-spec {:default 0.0}
                                                  :event-template {:event/type :x} :reset-event {:event/type :r}
                                                  :fx-key :k :size size})
                 rotate-canvas/rotate-canvas
                 "Drag dial to adjust rotation • Right-click to reset"]
     "Scale" [(renderers/scale-visual-editor {:current-params {} :param-specs (specs :scale)
                                              :event-template {:event/type :x} :reset-event {:event/type :r}
                                              :fx-key :k :size size})
              scale-canvas/scale-canvas
              "Drag handles to scale • Right-click to reset"]}))

(deftest square-editors-draw-at-their-size-test
  (doseq [[size side hint?] [[nil 280.0 true] [:full 280.0 true] [:compact 120.0 false]]
          [editor [description canvas-type hint]] (square-editors size)]
    (testing (str editor " " size)
      (let [[canvas & more] (of-type description canvas-type)]
        (is (nil? more))
        (is (= [side side] [(:width canvas) (:height canvas)]))
        (is (= hint? (contains? (texts description) hint)))))))

(deftest hue-strips-take-their-size-test
  (doseq [size [nil :compact]]
    (testing (str size)
      (let [hue (renderers/hue-visual-editor {:current-params {:hue 10.0} :param-spec {:default 0.0}
                                              :event-template {:event/type :x} :fx-key :k :size size})
            shift (renderers/hue-shift-strip-visual-editor {:current-params {:degrees 10.0} :param-spec {:default 0.0}
                                                            :event-template {:event/type :x} :fx-key :k
                                                            :gradient-key :hsv :size size})
            readouts? (some? size)]
        (is (= [size] (map :size (of-type hue hue-canvas/hue-canvas))))
        (is (= [size] (map :size (of-type shift hue-shift-canvas/hue-shift-canvas))))
        (is (= (not readouts?) (contains? (texts hue) "Hue: 10.0°")))
        (is (= (not readouts?) (contains? (texts shift) "Shift: 10.0°")))))))

(deftest set-color-swatch-takes-its-size-test
  (doseq [[size [w h]] [[nil [60.0 40.0]] [:compact (:swatch (sizing/dims :compact))]]]
    (let [d (renderers/set-color-picker-visual-editor {:current-params {:red 1.0 :green 0.0 :blue 0.0}
                                                       :event-template {:event/type :x} :fx-key :k :size size})
          swatch (first (filter #(= "set-color-swatch" (:id %)) (descs d)))]
      (is (re-find (re-pattern (str "-fx-min-width: " w ";")) (:style swatch)))
      (is (re-find (re-pattern (str "-fx-min-height: " h ";")) (:style swatch))))))
