(ns ^:os-specific laser-show.ui-test.timeline-automation-test
  "Parameter automation in the timeline editor
   (plans/2026-12-04-param-automation/00-overview.md §8 P1): a clip
   effect's envelope opens from its card's Automate menu in a row under
   its clip, lit over the clip and grey elsewhere, and a click on its line
   adds a point; a track effect's opens a tall curve track under its
   track, lit across the timeline, where its points are added, dragged and
   removed; a drag on a lane's background selects time, a point dragged
   in it moves every point it holds, and Delete deletes them (§8 P3);
   B on the canvas switches draw mode, with B bound to a trigger so the
   canvas must claim it, and a stroke is one undo step.
   Every test clicks and drags on the lane canvas."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.timeline.layout :as layout]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.input KeyCode]
           [javafx.stage Stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private show-id #uuid "00000000-0000-4000-8000-00000000a501")
(def ^:private t1 #uuid "00000000-0000-4000-8000-00000000a5f1")
(def ^:private c1 #uuid "00000000-0000-4000-8000-00000000a5c1")
(def ^:private e1 #uuid "00000000-0000-4000-8000-00000000a5e1")
(def ^:private e7 #uuid "00000000-0000-4000-8000-00000000a5e7")

(def ^:private automation-show
  (model/normalize-timeline-cue
   {:name "Automation" :editor-type :timeline :timeline/length 16.0
    :tracks [{:id t1 :type :track :name "Track 1" :collapsed? false
              :effects [{:id e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}]
    :items [{:id c1 :type :preset :preset-id :circle :track-id t1 :enabled? true :params {}
             :timeline/start 8.0 :timeline/duration 8.0
             :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0 :uniform? false}}]}]}))

(defn- show [] (get-in (state/get-raw-state) (shows/show-path show-id)))

(defn- view-state [k] (get-in (state/get-raw-state) [:ui :timeline-editor show-id k]))

(defn- wide-automation-editor!
  []
  (let [^Stage stage (ui/on-fx-thread
                      #(some (fn [^Window w]
                               (when (and (instance? Stage w) (.isShowing w)
                                          (str/starts-with? (str (.getTitle ^Stage w)) "Timeline Editor"))
                                 w))
                             (Window/getWindows)))]
    (ui/set-size! stage 1400.0 900.0)
    (ui/wait-for! #(= 1400.0 (ui/on-fx-thread (fn [] (.getWidth stage)))))))

(defn- open-automation-show!
  []
  (show-editor/open-show! show-id automation-show)
  (wide-automation-editor!)
  (ui/assert-visible! "#timeline-lanes"))

(def ^:private canvas-view
  {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0})

(defn- canvas-x [beat] (layout/beat->x canvas-view beat))

(defn- shown-rows []
  (layout/with-envelope-row (layout/rows (:tracks (show)) (:items (show))) (show) (view-state :automation-edit)))

(defn- row-value-y
  [kind v]
  (layout/value-y canvas-view (some #(when (case kind :envelope (= :envelope (:kind %)) :curve (:curve %)) %) (shown-rows)) v))

(defn- click-canvas! [robot x y] (ui/drag-by! robot "#timeline-canvas" x y 0 0))

(deftest clip-envelope-lane-opens-under-its-clip-test
  (let [robot (ui/robot)]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-x-scale"})))
    (ui/assert-text! "#timeline-lane-kind-envelope" "Clip · Scale · X Scale")
    (let [edit (view-state :automation-edit)
          rows (layout/with-envelope-row (layout/rows (:tracks (show)) (:items (show))) (show) edit)
          env (second rows)]
      (is (= {:clip-id c1 :effect-id e1 :key :x-scale} edit))
      (is (= [t1 :envelope] [(:id (first rows)) (:kind env)]) "right after t1's row")
      (is (= [8.0 16.0] (:lit env)) "lit over c1's span"))
    (click-canvas! robot (canvas-x 12.0) (row-value-y :envelope 0.6))
    (ui/wait-for! #(= 1 (count (get-in (first (:items (show))) [:effects 0 :automation :x-scale]))))
    (is (= [[4.0 0.6]] (get-in (first (:items (show))) [:effects 0 :automation :x-scale]))
        "own beat 4, on the line at the parameter's own value (X scale 1.0)")
    (let [before (show)
          selection (view-state :selection)]
      (click-canvas! robot (canvas-x 4.0) (row-value-y :envelope 0.5))
      (ui/sync-fx!)
      (events/flush!)
      (is (= before (show)) "a click left of c1, in the grey, changes nothing")
      (is (= selection (view-state :selection))))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(nil? (view-state :automation-edit)))
    (ui/wait-for! #(nil? (ui/query "#timeline-lane-kind-envelope")))
    (is (= #{c1} (view-state :selection)) "Escape closed the lane first")))

(defn- curve-item []
  (some #(when (= {:effect e7 :key :hue} (:param %)) %) (:items (show))))

(deftest track-curve-lane-is-lit-across-the-timeline-test
  (let [robot (ui/robot)]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id t1})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-hue"})))
    (ui/wait-for! #(some? (curve-item)))
    (let [tracks (:tracks (show))
          rows (layout/rows tracks (:items (show)))]
      (is (= [t1 {:effect e7 :key :hue}] [(:id (first tracks)) (:curve-of (second tracks))]) "a curve track right after t1")
      (is (= 96 (:h (second rows)))))
    (ui/assert-text! "#timeline-lane-kind-1" "Track · Set Hue · Hue")
    (is (= ["Mute" "Colour" "Delete Track"] (ui/menu-texts "#timeline-track-header-1"))
        "a curve track's menu: no rename, target, records or take lanes")
    (ui/wait-for! #(= #{(:id (curve-item))} (view-state :selection)))
    (is (= [[0.0 0.0]] (:points (curve-item))))
    (ui/assert-text! "#timeline-automation-points"
                     "1 points · click the line or double-click to add one, a point to remove it; drag to select time")
    (click-canvas! robot (canvas-x 8.0) (row-value-y :curve 0.0))
    (ui/wait-for! #(= 2 (count (:points (curve-item)))))
    (is (= [8.0 0.0] (second (:points (curve-item)))) "added at beat 8, on its line")
    (ui/drag-by! robot "#timeline-canvas" (canvas-x 8.0) (row-value-y :curve 0.0) (canvas-x 2.0) (- (row-value-y :curve 1.0) (row-value-y :curve 0.0)) {:steps 6})
    (ui/wait-for! #(= [10.0 1.0] (second (:points (curve-item)))))
    (click-canvas! robot (canvas-x 10.0) (row-value-y :curve 1.0))
    (ui/wait-for! #(= [[0.0 0.0]] (:points (curve-item))))
    (is (= 1 (count (filter #(= {:effect e7 :key :hue} (:param %)) (:items (show))))))))

(deftest automate-item-waits-for-its-clips-row-test
  (let [folder #uuid "00000000-0000-4000-8000-00000000a5ff"
        foldered (model/normalize-timeline-cue
                  (assoc automation-show :tracks [{:id folder :type :group :name "Folder" :collapsed? false
                                                   :items (:tracks automation-show)}]))
        item-disabled? #(ui/on-fx-thread
                         (fn [] (some-> ^javafx.scene.control.MenuItem
                                        (ui/menu-item "#timeline-device-automate-0" {:id "timeline-device-automate-0-x-scale"})
                                        .isDisable)))]
    (show-editor/open-show! show-id foldered)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(false? (item-disabled?)))
    (events/dispatch! {:event/type :timeline/apply-op :show-id show-id :op {:op :set-collapsed :track-id folder :collapsed? true}})
    (ui/wait-for! #(true? (item-disabled?)))
    (is (true? (item-disabled?)) "its folder collapsed: the envelope can't open")
    (events/dispatch! {:event/type :timeline/apply-op :show-id show-id :op {:op :set-collapsed :track-id folder :collapsed? false}})
    (ui/wait-for! #(false? (item-disabled?)))
    (is (false? (item-disabled?)) "expanded again")))

(def ^:private e8 #uuid "00000000-0000-4000-8000-00000000a5e8")

(def ^:private driven-show
  (model/normalize-timeline-cue
   (-> automation-show
       (update :tracks conj {:id :curves :type :track :name "Saturation · Amount" :curve-of {:effect e8 :key :amount}})
       (assoc-in [:tracks 0 :effects] [{:id e8 :effect-id :saturation :enabled? true :params {:amount 1.0}}])
       (update :items conj {:id :a3 :type :automation :name "Saturation · Amount" :param {:effect e8 :key :amount}
                            :points [[0.0 0.25] [16.0 0.75]] :track-id :curves
                            :timeline/start 0.0 :timeline/duration 16.0}))))

(defn- node-text [sel] (ui/on-fx-thread #(some-> ^javafx.scene.control.Labeled (ui/query sel) .getText)))

(deftest driven-indicator-shows-the-curve-value-test
  (show-editor/open-show! show-id driven-show)
  (wide-automation-editor!)
  (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id t1})
  (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id show-id :beat 8.0})
  (ui/wait-for! #(some? (ui/query "#param-amount-automation")))
  (ui/wait-for! #(= "● 1.00" (node-text "#param-amount-automation")))
  (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id show-id :beat 0.0})
  (ui/wait-for! #(= "● 0.50" (node-text "#param-amount-automation")))
  (let [toggle (ui/query "#modulate-amount")]
    (is (= 0.45 (ui/on-fx-thread #(.getOpacity ^javafx.scene.Node toggle))) "∿ is dimmed")
    (is (= "Overridden by automation"
           (ui/on-fx-thread #(.getText (.getTooltip ^javafx.scene.control.Control toggle)))))))

(defn- overridden [] (get-in (show) [:tracks 0 :effects 0 :automation-off]))

(deftest override-and-re-enable-test
  (let [robot (ui/robot)]
    (show-editor/open-show! show-id driven-show)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id t1})
    (ui/wait-for! #(some? (ui/query "#param-amount-slider")))
    (ui/assert-text! "#timeline-lane-kind-1" "Track · Saturation · Amount")
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.9)
    (ui/wait-for! #(= #{:amount} (overridden)))
    (ui/assert-text! "#timeline-lane-kind-1" "Track · Saturation · Amount · off")
    (ui/wait-for! #(= "○" (node-text "#param-amount-automation")))
    (is (= [[0.0 0.25] [16.0 0.75]] (:points (some #(when (= :a3 (:id %)) %) (:items (show))))) "the curve is kept")
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:text "Re-enable Amount"})) "the menu offers it too")
    (ui/wait-for! #(nil? (overridden)))
    (ui/assert-text! "#timeline-lane-kind-1" "Track · Saturation · Amount")
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.2)
    (ui/wait-for! #(= #{:amount} (overridden)))
    (ui/click! robot "#timeline-lane-re-enable-1")
    (ui/wait-for! #(nil? (overridden)))
    (ui/wait-for! #(nil? (ui/query "#timeline-lane-re-enable-1")))
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.6)
    (ui/wait-for! #(= #{:amount} (overridden)))
    (ui/wait-for! #(ui/on-fx-thread (fn [] (not (.isDisable ^javafx.scene.Node (ui/query "#timeline-re-enable-automation"))))))
    (ui/click! robot "#timeline-re-enable-automation")
    (ui/wait-for! #(nil? (overridden)))
    (ui/assert-text! "#timeline-lane-kind-1" "Track · Saturation · Amount")
    (ui/wait-for! #(ui/on-fx-thread (fn [] (.isDisable ^javafx.scene.Node (ui/query "#timeline-re-enable-automation")))))))

(deftest drawn-fader-curve-lane-test
  (let [robot (ui/robot)
        fader-item #(some (fn [it] (when (= :slider-1 (:slot it)) it)) (:items (show)))]
    (open-automation-show!)
    (is (some? (ui/fire-menu-item! "#timeline-track-header-0" {:id "timeline-track-add-curve-slider-1"})))
    (ui/wait-for! #(some? (fader-item)))
    (is (= {:slot :slider-1} (:curve-of (second (:tracks (show))))) "a curve track just after the track")
    (ui/assert-text! "#timeline-lane-kind-1" "Fader · Intensity")
    (is (= [[0.0 1.0]] (:points (fader-item))) "it starts at full")
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [(:id (fader-item))] :mode :replace})
    (ui/wait-for! #(= #{(:id (fader-item))} (view-state :selection)))
    (click-canvas! robot (canvas-x 8.0) (row-value-y :curve 1.0))
    (ui/wait-for! #(= 2 (count (:points (fader-item)))))
    (is (= [8.0 1.0] (second (:points (fader-item)))) "a point added at beat 8, on its line")
    (is (true? (ui/on-fx-thread #(.isDisable ^javafx.scene.control.MenuItem
                                            (ui/menu-item "#timeline-track-header-0" {:id "timeline-track-add-curve-slider-1"}))))
        "one per fader")))

(defn- undo-steps [] (count (get-in (state/get-raw-state) [:history :undo-stack])))

(deftest draw-mode-draws-a-stroke-in-one-step-test
  (let [robot (ui/robot)
        env #(get-in (first (:items (show))) [:effects 0 :automation :x-scale])]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-x-scale"})))
    (ui/wait-for! #(some? (ui/query "#timeline-lane-kind-envelope")))
    (events/write-state! assoc-in [:config :input :trigger-map {:source :keyboard :id :b}] {:type :vibe :role :hit})
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/B)
    (ui/wait-for! #(true? (view-state :draw-mode?)))
    (ui/wait-for! #(ui/on-fx-thread (fn [] (.isSelected ^javafx.scene.control.ToggleButton (ui/query "#timeline-draw-mode")))))
    (let [before (undo-steps)]
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 9.0) (row-value-y :envelope 0.2)
                   (- (canvas-x 14.0) (canvas-x 9.0)) (- (row-value-y :envelope 0.8) (row-value-y :envelope 0.2)) {:steps 10})
      (ui/wait-for! #(<= 2 (count (env))))
      (ui/sync-fx!)
      (events/flush!)
      (is (= (inc before) (undo-steps)) "the stroke is one undo step")
      (is (every? #(<= 1.0 (first %) 6.0) (env)) "its points are where it was drawn, own beats 1 to 6"))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/B)
    (ui/wait-for! #(false? (view-state :draw-mode?)))))

(def ^:private t2 #uuid "00000000-0000-4000-8000-00000000a5f2")
(def ^:private a3 #uuid "00000000-0000-4000-8000-00000000a5a3")

(def ^:private enveloped-show
  (model/normalize-timeline-cue
   (-> automation-show
       (assoc-in [:items 0 :effects 0 :automation] {:x-scale [[0.0 0.55] [4.0 0.7] [8.0 0.55]]})
       (update :tracks conj {:id t2 :type :track :name "Set Hue · Hue" :curve-of {:effect e7 :key :hue}})
       (update :items conj {:id a3 :type :automation :name "Set Hue · Hue" :param {:effect e7 :key :hue}
                            :points [[0.0 0.2] [12.0 0.2] [14.0 0.4] [32.0 0.2]] :track-id t2
                            :timeline/start 0.0 :timeline/duration 32.0}))))

(defn- close-points? [want got]
  (and (= (count want) (count got))
       (every? true? (map (fn [[b v] [b' v']] (and (< (Math/abs (- (double b) (double b'))) 1e-6)
                                                   (< (Math/abs (- (double v) (double v'))) 1e-6)))
                          want got))))

(deftest time-selection-moves-its-points-test
  (let [robot (ui/robot)
        env #(get-in (first (:items (show))) [:effects 0 :automation :x-scale])
        curve #(:points (some (fn [it] (when (= a3 (:id it)) it)) (:items (show))))
        lane [:envelope c1 e1 :x-scale]]
    (show-editor/open-show! show-id enveloped-show)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-x-scale"})))
    (ui/wait-for! #(some? (ui/query "#timeline-lane-kind-envelope")))
    (let [axis (- (row-value-y :envelope 0.0) (row-value-y :envelope 1.0))
          dv (/ 9.0 axis)
          before (undo-steps)]
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 11.0) (row-value-y :envelope 0.1)
                   (- (canvas-x 16.0) (canvas-x 11.0)) (- (row-value-y :curve 0.9) (row-value-y :envelope 0.1)) {:steps 5})
      (ui/wait-for! #(= {:lanes [lane t2] :start 11.0 :end 16.0} (view-state :auto-selection)))
      (is (close-points? [[0.0 0.55] [4.0 0.7] [8.0 0.55]] (env)) "a time selection changes no point")
      (is (= before (undo-steps)) "and is no undo step")
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 12.0) (row-value-y :envelope 0.7) 0 -9 {:steps 9})
      (ui/wait-for! #(close-points? [[0.0 0.55] [4.0 (+ 0.7 dv)] [8.0 (+ 0.55 dv)]] (env)))
      (ui/wait-for! #(close-points? [[0.0 0.2] [12.0 (+ 0.2 dv)] [14.0 (+ 0.4 dv)] [32.0 0.2]] (curve)))
      (is (= (inc before) (undo-steps)) "both lanes' points moved in one undo step")
      (is (= #{c1} (view-state :selection)) "the clip stays selected, its envelope open")
      (ui/focus! robot "#timeline-canvas")
      (ui/press! robot KeyCode/DELETE)
      (ui/wait-for! #(= 3 (count (env))))
      (ui/wait-for! #(not-any? (fn [[b]] (< 11.0 (double b) 16.0)) (curve)))
      (is (= [0.0 3.0 8.0] (mapv first (env))) "the envelope's points in the selection went, an edge point at its start")
      (is (= (+ 2 before) (undo-steps)) "Delete on both lanes is one undo step")
      (is (some? (first (:items (show)))) "Delete took the selection's automation, not the clip"))
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(nil? (view-state :auto-selection)))
    (is (some? (view-state :automation-edit)) "Escape cleared the time selection first")))
