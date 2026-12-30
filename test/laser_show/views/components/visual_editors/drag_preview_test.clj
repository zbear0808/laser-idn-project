(ns laser-show.views.components.visual-editors.drag-preview-test
  "A visual editor's drag preview is what its event's handler stores: the
   canvas draws the drag at once, and the value it shows is
   the value the edit commits. Each canvas's on-drag is called as
   interactive-canvas would, then its :dispatch runs through the event
   pipeline."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.warp :as warp]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.views.components.visual-editors.canvas-interaction :as ci]
            [laser-show.views.components.visual-editors.curve-canvas :as curve-canvas]
            [laser-show.views.components.visual-editors.hue-shift-canvas :as hue-shift-canvas]
            [laser-show.views.components.visual-editors.keyframe-timeline :as keyframe-timeline]
            [laser-show.views.components.visual-editors.rotate-canvas :as rotate-canvas]
            [laser-show.views.components.visual-editors.scale-canvas :as scale-canvas]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas]
            [laser-show.views.components.visual-editors.warp-canvas :as warp-canvas])
  (:import [javafx.scene.input KeyCode MouseButton]))

(def ^:private fx-id #uuid "00000000-0000-0000-0000-0000000000b2")

(defn- opts-of
  [component props]
  (with-redefs [ci/interactive-canvas identity]
    (component props)))

(defn- state-with
  [effect]
  (-> (domains/build-initial-state)
      (tg/with-fx [0 0] {:active? true :items [(assoc effect :id fx-id :enabled? true)]})
      (assoc :history {:undo-stack [] :redo-stack [] :transaction nil})
      (history/mark-clean)))

(defn- stored
  [state event]
  (let [s (:state (events/handle-event-pipeline (assoc event :state state :time 1000)) state)]
    (get-in s (tg/fx-path s [0 0] :items 0))))

(def ^:private address
  {:domain :effect-chains :entity-key (tg/fid 0 0) :effect-path [0] :effect-instance-id fx-id})

(defn- drag
  [{:keys [on-press on-drag value]} press-at drag-to]
  (let [[px py] press-at
        pressed (on-press px py MouseButton/PRIMARY value {:modifiers {:click-count 1}})
        info (merge {:dragging? true :drag-id (:drag-id pressed)} (:drag-updates pressed))]
    (on-drag (first drag-to) (second drag-to) value info)))

(deftest preview-equals-the-handler-test
  (testing "rotate: the angle it shows is the angle stored"
    (let [opts (opts-of rotate-canvas/rotate-canvas {:width 280 :height 280 :labels? true :angle 0.0
                                                     :on-angle-change (assoc address :event/type :chain/update-param)})
          s (state-with {:effect-id :rotation :params {:angle 0.0}})]
      (doseq [[at angle] [[[240 140] 0.0] [[140 40] 90.0] [[140 240] -90.0]]]
        (let [{:keys [preview-value dispatch]} (drag opts [240 140] at)]
          (is (== angle preview-value) (str at))
          (is (== preview-value (get-in (stored s dispatch) [:params :angle])) (str at))))
      (testing "the mouse at the dial's centre: a finite angle, the one stored"
        (let [{:keys [preview-value dispatch]} (drag opts [240 140] [140 140])]
          (is (Double/isFinite (double preview-value)))
          (is (== preview-value (get-in (stored s dispatch) [:params :angle])))))))
  (testing "rotate: a drag and a click keep the turn they start on, within -360° to 360°"
    (doseq [[from to end-at] [[270.0 [[270.0 51.8] [280.0 90.0]] 280.0]
                           [179.0 [[179.0 90.0] [181.0 90.0]] 181.0]
                           [350.0 [[350.0 51.8] [20.0 90.0]] 360.0]
                           [350.0 [[350.0 51.8] [20.0 90.0] [355.0 90.0]] 355.0]
                           [300.0 [[330.0 90.0]] 330.0]
                           [350.0 [[20.0 90.0]] 20.0]
                           [270.0 [[272.0 51.8]] 270.0]]
            :let [opts (opts-of rotate-canvas/rotate-canvas {:width 188 :height 188 :labels? true :angle from
                                                             :on-angle-change (assoc address :event/type :chain/update-param)})
                  [press & drags] (map (fn [[degrees r]]
                                         (let [a (Math/toRadians degrees)]
                                           [(+ 94.0 (* r (Math/cos a))) (- 94.0 (* r (Math/sin a)))]))
                                       to)
                  pressed ((:on-press opts) (first press) (second press) MouseButton/PRIMARY (:value opts) {})
                  end (reduce (fn [acc [x y]]
                                (let [r ((:on-drag opts) x y (:preview-value acc) (:info acc))]
                                  (assoc r :info (merge (:info acc) (:drag-updates r)))))
                              (assoc pressed :info (:drag-updates pressed))
                              drags)]]
      (is (< (abs (- end-at (:preview-value end))) 1e-3) (str from " " to))))
  (testing "scale, uniform: both axes, as stored, clamped where the handle passes the centre"
    (let [opts (opts-of scale-canvas/scale-canvas {:width 280 :height 280 :margin 30 :pick-radius 15
                                                   :x-scale 1.0 :y-scale 1.0 :uniform? true
                                                   :on-scale-change (assoc address :event/type :chain/update-spatial-params
                                                                           :point-id :scale
                                                                           :param-map {:scale {:x :x-scale :y :y-scale}})})
          s (state-with {:effect-id :scale :params {:x-scale 1.0 :y-scale 1.0 :uniform? true}})
          handle (first (for [x (range 0 280 2) y (range 0 280 2)
                              :let [p ((:on-press opts) x y MouseButton/PRIMARY (:value opts) {})]
                              :when (= :r (:drag-id p))]
                          [x y]))]
      (is (some? handle) "the right handle is somewhere on the canvas")
      (doseq [to [[250 140] [141 140] [10 140]]]
        (let [{:keys [preview-value dispatch]} (drag opts handle to)
              {:keys [x-scale y-scale]} (:params (stored s dispatch))]
          (is (= preview-value {:x x-scale :y y-scale}) (str to))))))
  (testing "warp: the handles it shows are the ones stored, clamped past their range, the view still while one drags"
    (let [opts (opts-of warp-canvas/warp-canvas {:side 280.0 :pick-radius 15.0 :handles warp/handle-identity :bounds [-2.0 2.0]
                                                 :on-handle-change (assoc address :event/type :chain/update-spatial-params
                                                                          :param-map warp-canvas/param-map)})
          s (state-with {:effect-id :warp :params warp/handle-identity})
          _ (is (string? (:cursor opts)) "a cursor before the first hover")
          px (fn [[wx wy]] [(+ 140.0 (* wx (/ 124.0 1.1))) (- 134.0 (* wy (/ 124.0 1.1)))])]
      (doseq [[from to] [[[1.0 1.0] [0.5 0.9]] [[-1.0 1.0] [-3.0 5.0]] [[(/ 1.0 3.0) (/ -1.0 3.0)] [0.0 0.0]]]]
        (let [{:keys [preview-value dispatch]} (drag opts (px from) (px to))]
          (is (= preview-value (:params (stored s dispatch))) (str from " to " to))
          (is (not= warp/handle-identity preview-value) (str from " to " to))))
      (let [pressed ((:on-press opts) 258.0 22.0 MouseButton/PRIMARY (:value opts) {})
            info (merge {:dragging? true :drag-id (:drag-id pressed)} (:drag-updates pressed))
            [x y] (px [0.5 0.5])
            out ((:on-drag opts) 900.0 y (:value opts) info)
            back ((:on-drag opts) x y (:preview-value out) info)]
        (is (= 2.0 (:x-3-3 (:preview-value out))))
        (is (< (abs (- 0.5 (:x-3-3 (:preview-value back)))) 1e-9) "dragged out to 2 and back, it is under the pointer"))))
  (testing "clip: the corner it shows is the bounds stored, held to -2..2"
    (let [opts (opts-of spatial-canvas/spatial-canvas {:width 280 :height 280
                                                       :bounds {:x-min -2.0 :x-max 2.0 :y-min -2.0 :y-max 2.0}
                                                       :points [{:id :min :x -1.0 :y -1.0} {:id :max :x 1.0 :y 1.0}]
                                                       :rect {:corners [:min :max] :keep :inside}
                                                       :on-point-drag (assoc address :event/type :chain/update-spatial-params
                                                                             :param-map {:min {:x :x-min :y :y-min}
                                                                                         :max {:x :x-max :y :y-max}})})
          s (state-with {:effect-id :clip :params {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}})]
      (doseq [to [[175.0 122.5] [300.0 -20.0] [10.0 270.0]]]
        (let [{:keys [preview-value dispatch]} (drag opts [210.0 70.0] to)
              shown (first (filter #(= :max (:id %)) preview-value))]
          (is (= [(:x shown) (:y shown)] ((juxt :x-max :y-max) (:params (stored s dispatch)))) (str to))))))
  (testing "corner pin over its whole range: its resting handles are whole, and the shape moves without changing size"
    (let [bounds {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0}
          at (fn [[x y]] (@#'spatial-canvas/world-to-canvas x y 116.0 116.0 bounds))
          moved (fn [half to]
                  (let [points [{:id :tl :x (- half) :y half} {:id :tr :x half :y half}
                                {:id :br :x half :y (- half)} {:id :bl :x (- half) :y (- half)}]
                        opts (opts-of spatial-canvas/spatial-canvas {:width 116.0 :height 116.0 :bounds bounds :points points
                                                                     :polygon {:points [:tl :tr :br :bl]}
                                                                     :on-point-drag {:event/type :chain/update-spatial-params}})]
                    (mapcat (juxt :x :y) (:preview-value (drag opts (at [0.0 0.0]) (at to))))))
          near? (fn [xs ys] (every? #(< (abs %) 1e-9) (map - xs ys)))]
      (is (every? #(<= 11.0 % 105.0) (mapcat at [[-1.0 1.0] [1.0 1.0] [1.0 -1.0] [-1.0 -1.0]]))
          "a handle under the pointer reaches 11 px")
      (is (near? [-1.0 1.0 1.0 1.0 1.0 -1.0 -1.0 -1.0] (moved 1.0 [0.2 0.1])) "no room: it stays")
      (is (near? [0.0 0.7 1.0 0.7 1.0 -0.3 0.0 -0.3] (moved 0.5 [0.8 0.2])) "to the right edge, and still up")))
  (testing "curve: point 1 dragged past point 2 in one event, a corner keeps its x"
    (let [points [[0.0 0.0] [0.3 0.3] [0.6 0.6] [1.0 1.0]]
          opts (opts-of curve-canvas/curve-canvas {:width 280 :height 280 :padding 25 :labels? true :color "#FF5555"
                                                   :control-points points
                                                   :on-update-point (assoc address :event/type :chain/update-curve-point
                                                                           :channel :r)})
          to-px (fn [[x y]] [(+ 25 (* x 230)) (- 280 (+ 25 (* y 230)))])
          s (state-with {:effect-id :rgb-curves :params {:r-curve-points points}})]
      (doseq [[from to] [[[0.3 0.3] [0.7 0.4]] [[0.0 0.0] [0.5 0.2]] [[0.6 0.6] [0.1 0.9]]]]
        (let [{:keys [preview-value dispatch]} (drag opts (to-px from) (to-px to))]
          (is (= preview-value (get-in (stored s dispatch) [:params :r-curve-points])) (str from " to " to))))))
  (testing "keyframe timeline: keyframe #1 dragged past #2 inside one event"
    (let [kfs (mapv (fn [p] {:position p :params {:amount p}}) [0.0 0.4 0.6 1.0])
          amount {:key :amount :label "Amount" :type :float :min 0.0 :max 2.0 :default 1.0}
          opts (opts-of @#'keyframe-timeline/lane-canvas
                        {:width 420.0 :selected-idx 1 :specs {:amount amount} :all-specs [amount] :param-key :amount
                         :config {:driver :time :period 4.0 :time-unit :beats :loop-mode :loop :edge-behavior :clamp :keyframes kfs}
                         :events {:on-move (assoc address :event/type :keyframe/move)}})
          x-of (fn [p] (+ 10 (* p 400)))
          y-of (fn [v] (+ 39.0 (* 66.0 (- 1.0 (/ v 2.0)))))
          s (state-with {:effect-id :intensity :params {:amount 1.0}
                         :keyframe-modulator {:enabled? true :period 4.0 :time-unit :beats :loop-mode :loop
                                              :keyframes kfs}})
          {:keys [preview-value dispatch drag-id]} (drag opts [(x-of 0.4) (y-of 0.4)] [(x-of 0.7) (y-of 1.0)])]
      (is (= [0.0 0.6 0.6875 1.0] (mapv :position preview-value)) "on the nearest grid line")
      (is (< (abs (- 1.0 (get-in preview-value [2 :params :amount]))) 1e-9) "and its value follows the pointer")
      (is (= 2 drag-id) "the dragged keyframe's index in the preview")
      (is (= preview-value (get-in (stored s dispatch) [:keyframe-modulator :keyframes])))))
  (testing "hue shift: a second drag adds to the shown value interactive-canvas gives it (the preview)"
    (let [opts (opts-of hue-shift-canvas/hue-shift-canvas {:degrees 0.0 :gradient-key :hsv
                                                           :on-degrees-change (assoc address :event/type :chain/update-param)})
          pressed ((:on-press opts) 100 10 MouseButton/PRIMARY 0.0 {})
          info (merge {:dragging? true} (:drag-updates pressed))
          first-drag ((:on-drag opts) 110 10 0.0 info)
          second-drag ((:on-drag opts) 120 10 (:preview-value first-drag) (merge info (:drag-updates first-drag)))]
      (is (== (* 2 (:preview-value first-drag)) (:preview-value second-drag)))))
  (testing "hue shift: the strip stays under the pointer, and the shift within -180° to 180°"
    (doseq [[size strip] [[:compact 210.0] [:full 366.0]]
            [from share degrees] [[0.0 0.25 -90.0] [-170.0 0.125 145.0] [90.0 1.0 90.0]]
            :let [opts (opts-of hue-shift-canvas/hue-shift-canvas {:degrees from :gradient-key :hsv :size size
                                                                   :on-degrees-change (assoc address :event/type :chain/update-param)})]]
      (is (< (abs (- degrees (:preview-value (drag opts [0.0 10] [(* share strip) 10])))) 1e-9) (str size " " from " " share)))
    (let [opts (opts-of hue-shift-canvas/hue-shift-canvas {:degrees 175.0 :gradient-key :hsv :on-degrees-change {}})]
      (is (== -175.0 (get-in ((:on-key opts) KeyCode/RIGHT true 175.0 {}) [:dispatch :value])) "and by key"))))
