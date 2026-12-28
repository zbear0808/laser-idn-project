(ns laser-show.views.components.visual-editors.sizing-test
  "The visual editors' sizes (sizing/dims), that each editor draws its canvas at the size
   its host gives, and which effects get a keyframe panel. Pure: the descriptions only."
  (:require [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [clojure.test :refer [deftest is testing]]
            [clojure.walk :as cwalk]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.effect-parameter-editor :as param-editor]
            [laser-show.views.components.visual-editors.curve-canvas :as curve-canvas]
            [laser-show.views.components.visual-editors.custom-param-renderers :as renderers]
            [laser-show.views.components.visual-editors.hue-canvas :as hue-canvas]
            [laser-show.views.components.visual-editors.hue-shift-canvas :as hue-shift-canvas]
            [laser-show.views.components.visual-editors.keyframe-modulator-panel :as keyframe-panel]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]
            [laser-show.views.components.visual-editors.rotate-canvas :as rotate-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.sizing :as sizing]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]
            [laser-show.views.components.visual-editors.warp-canvas :as warp-canvas]))

(deftest no-size-is-compact-test
  (is (= (sizing/dims :compact) (sizing/dims nil)))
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
  (set (keep #(cond
                (= :label (:fx/type %)) (:text %)
                (= ci/live-readout (:fx/type %)) ((:text-fn %) (:value %)))
             (descs description))))

(defn- tooltips [description]
  (set (keep #(when (= :tooltip (:fx/type %)) (:text %)) (descs description))))

(defn- square-editors
  [size]
  (let [specs #(:parameters (effects/get-effect %))]
    {"Translate" [(renderers/translate-visual-editor {:current-params {} :param-specs (specs :translate)
                                                      :event-template {:event/type :x} :fx-key :k :size size})
                  spatial-canvas/spatial-canvas
                  "Drag the point to adjust translation"]
     "Corner Pin" [(renderers/corner-pin-visual-editor {:current-params {} :event-template {:event/type :x}
                                                        :hint-text "Drag corners to adjust perspective mapping"
                                                        :reset-event {:event/type :r} :fx-key :k :size size})
                   spatial-canvas/spatial-canvas
                   "Drag corners to adjust perspective mapping"]
     "Rotation" [(renderers/rotate-visual-editor {:current-params {:angle 0.0} :param-spec {:default 0.0}
                                                  :event-template {:event/type :x} :reset-event {:event/type :r}
                                                  :fx-key :k :size size})
                 rotate-canvas/rotate-canvas
                 "Drag dial to adjust rotation • Right-click to reset"]
     "Scale" [(renderers/scale-visual-editor {:current-params {} :param-specs (specs :scale)
                                              :event-template {:event/type :x} :on-change-event {:event/type :r}
                                              :fx-key :k :size size})
              scale-canvas/scale-canvas
              "Drag handles to scale • Right-click to reset"]
     "Warp" [(renderers/warp-visual-editor {:current-params {} :param-specs (specs :warp)
                                            :event-template {:event/type :x} :on-reset {:event/type :r}
                                            :fx-key :k :size size})
             warp-canvas/warp-canvas
             "Drag a handle to warp • Right-click a handle to put it back"]
     "Clip" [(renderers/clip-visual-editor {:current-params {} :param-specs (specs :clip)
                                            :event-template {:event/type :x} :on-change-event {:event/type :r}
                                            :fx-key :k :size size})
             spatial-canvas/spatial-canvas
             "Drag the corners to set the rectangle"]
     "RGB Curves" [(#'renderers/curve-editor-for-channel {:event-template {:event/type :x} :channel :r
                                                          :current-points [[0.0 0.0] [1.0 1.0]] :size size})
                   curve-canvas/curve-canvas
                   "Click to add point • Drag to move • Right-click to delete"]}))

(deftest square-editors-draw-at-their-size-test
  (doseq [[size side hint?] [[nil 116.0 false] [:full 280.0 true] [:compact 116.0 false]]
          [editor [description canvas-type hint]] (square-editors size)]
    (testing (str editor " " size)
      (let [[canvas & more] (of-type description canvas-type)]
        (is (nil? more))
        (is (= [side side] (if (= warp-canvas/warp-canvas canvas-type)
                             [(:side canvas) (:side canvas)]
                             [(:width canvas) (:height canvas)])))
        (is (= hint? (contains? (texts description) hint)) "the hint line, at full")
        (is (= (not hint?) (contains? (tooltips description) hint)) "else the hint as a tooltip")))))

(deftest a-hosts-hint-text-shows-at-each-size-test
  (doseq [[size shown] [[:full texts] [:compact tooltips]]]
    (let [d (renderers/corner-pin-visual-editor {:current-params {} :event-template {:event/type :x}
                                                 :fx-key :k :size size
                                                 :hint-text "Drag corners to adjust output geometry"})]
      (is (contains? (shown d) "Drag corners to adjust output geometry") (str size)))))

(defn- canvas-of [size editor]
  (let [[description canvas-type] (get (square-editors size) editor)]
    (first (of-type description canvas-type))))

(deftest margins-scale-with-the-canvas-test
  (let [per-side (fn [size editor k] (let [c (canvas-of size editor)] (/ (double (k c)) (:width c))))
        same? (fn [editor k] (< (Math/abs (- (per-side :full editor k) (per-side :compact editor k))) 1e-12))]
    (is (same? "Scale" :margin)
        "Scale's reach is the same fraction of its side, so a drag maps the same")
    (is (same? "RGB Curves" :padding))
    (is (<= 8.0 (:pick-radius (canvas-of :compact "Scale"))) "a compact handle is still as easy to pick as it is drawn")))

(deftest compact-canvases-leave-out-their-margin-labels-test
  (doseq [editor ["Rotation" "RGB Curves"]]
    (is (true? (:labels? (canvas-of :full editor))) editor)
    (is (false? (:labels? (canvas-of :compact editor))) editor)))

(deftest the-keyframe-timeline-holds-its-markers-test
  (doseq [size [:full :compact]]
    (is (<= keyframe-timeline/drawn-height (second (:keyframe-timeline (sizing/dims size)))) (str size))))

(deftest a-modulated-hue-says-so-at-each-size-test
  (let [sine {:type :sine :min 0.0 :max 360.0 :enabled? true}]
    (doseq [size [:full :compact]]
      (is (contains? (texts (renderers/hue-visual-editor {:current-params {:hue sine} :param-spec {:default 0.0}
                                                          :event-template {:event/type :x} :fx-key :k :size size}))
                     "Hue: (modulated)")
          (str size))
      (is (contains? (texts (renderers/hue-shift-strip-visual-editor {:current-params {:degrees sine} :param-spec {:default 0.0}
                                                                      :event-template {:event/type :x} :fx-key :k
                                                                      :gradient-key :hsv :size size}))
                     "Shift: (modulated)")
          (str size)))))

(deftest hue-strips-take-their-size-test
  (doseq [size [:full nil :compact]]
    (testing (str size)
      (let [hue (renderers/hue-visual-editor {:current-params {:hue 10.0} :param-spec {:default 0.0}
                                              :event-template {:event/type :x} :fx-key :k :size size})
            shift (renderers/hue-shift-strip-visual-editor {:current-params {:degrees 10.0} :param-spec {:default 0.0}
                                                            :event-template {:event/type :x} :fx-key :k
                                                            :gradient-key :hsv :size size})
            compact? (not= :full size)]
        (is (= [size] (map :size (of-type hue hue-canvas/hue-canvas))))
        (is (= [size] (map :size (of-type shift hue-shift-canvas/hue-shift-canvas))))
        (is (= (not compact?) (contains? (texts hue) "Hue: 10.0°")))
        (is (= (not compact?) (contains? (texts shift) "Shift: 10.0°")))))))

(deftest set-color-swatch-takes-its-size-test
  (doseq [[size [w h]] [[:full [60.0 40.0]] [nil (:swatch (sizing/dims :compact))]]]
    (let [d (renderers/set-color-picker-visual-editor {:current-params {:red 1.0 :green 0.0 :blue 0.0}
                                                       :event-template {:event/type :x} :fx-key :k :size size})
          swatch (first (filter #(= "set-color-swatch" (:id %)) (descs d)))]
      (is (re-find (re-pattern (str "-fx-min-width: " w ";")) (:style swatch)))
      (is (re-find (re-pattern (str "-fx-min-height: " h ";")) (:style swatch))))))

(defn- strings [description]
  (let [found (atom #{})]
    (cwalk/prewalk (fn [x] (when (string? x) (swap! found conj x)) x) description)
    @found))

(deftest only-full-titles-the-parameters-test
  (doseq [[size title?] [[:full true] [nil false] [:compact false]]]
    (testing (str size)
      (let [d (param-editor/effect-parameter-editor {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                                                     :effect {:id (random-uuid) :effect-id :rotation :params {:angle 0.0}}
                                                     :effect-def (effects/get-effect :rotation)
                                                     :effect-ui {} :size size})]
        (is (= title? (contains? (strings d) "PARAMETERS: Rotation")))))))

(deftest a-fixed-effect-has-no-keyframe-panel-test
  (doseq [[effect-id panels why] [[:reroute 0 "its one parameter is fixed"]
                                  [:grid-warp 0 "its mesh is fixed"]
                                  [:rotation 1 "its angle can be driven"]
                                  [:blackout 1 "its one parameter, an on/off, can be driven"]]
          size [:full :compact]]
    (let [effect-def (effects/get-effect effect-id)
          d (param-editor/effect-parameter-editor {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0]
                                                   :effect {:id (random-uuid) :effect-id effect-id
                                                            :params (effects/get-default-params effect-id)}
                                                   :effect-def effect-def
                                                   :effect-ui {} :size size})]
      (is (some? effect-def) (str effect-id))
      (is (= panels (count (of-type d keyframe-panel/keyframe-modulator-panel))) (str effect-id " " size ": " why)))))
