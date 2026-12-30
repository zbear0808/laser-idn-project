(ns ^:os-specific laser-show.ui-test.timeline-automation-test
  "Automation in the timeline editor: a clip effect's envelope row and the lanes of
   tracks, folders and the Master, shown and hidden, points added, dragged and removed,
   time selections moved, copied and deleted, the lane menu, and B's
   draw mode (one undo step a stroke). Most tests click and drag on the lane canvas."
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
  (:import [javafx.scene Node]
           [javafx.scene.input KeyCode MouseButton]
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

(def ^:private x-scale-lane (str "#timeline-lane-kind-envelope-clip-" e1 "-x-scale"))

(defn- open-automation-show!
  []
  (show-editor/open-show! show-id automation-show)
  (wide-automation-editor!)
  (ui/assert-visible! "#timeline-lanes"))

(def ^:private canvas-view
  {:zoom 50.0 :scroll-beat 0.0 :scroll-y 0.0})

(defn- canvas-x [beat] (layout/beat->x canvas-view beat))

(defn- shown-rows []
  (let [ui (get-in (state/get-raw-state) [:ui :timeline-editor show-id])]
    (layout/shown-rows (show) ui)))

(defn- row-value-y
  [kind v]
  (layout/value-y canvas-view
                  (some #(when (case kind
                                 :envelope (and (= :envelope (:kind %)) (not (:track-envelope? %)) (not (:master-envelope? %)))
                                 :curve (:track-envelope? %)
                                 :master (:master-envelope? %))
                           %)
                        (shown-rows))
                  v))

(defn- click-canvas! [robot x y] (ui/drag-by! robot "#timeline-canvas" x y 0 0))

(defn- select-lane-time!
  [robot y from to]
  (ui/drag-by! robot "#timeline-canvas" (canvas-x from) y (- (canvas-x to) (canvas-x from)) 0 {:steps 4})
  (ui/wait-for! #(= [from to] ((juxt :start :end) (view-state :auto-selection)))))

(defn- fire-lane-menu-item!
  [beat y id]
  (show-editor/fire-at-canvas! (canvas-x beat) y MouseButton/SECONDARY false [:press :menu :release])
  (ui/wait-for! #(some? (ui/showing-context-menu "timeline-automation-menu")))
  (is (some? (ui/fire-menu-item! (ui/showing-context-menu "timeline-automation-menu") {:id id})) id))

(deftest clip-envelope-lane-opens-under-its-clip-test
  (let [robot (ui/robot)]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-x-scale"})))
    (ui/assert-text! x-scale-lane "X Scale")
    (ui/assert-text! (str "#timeline-effect-row-" e1) "Scale")
    (let [[track effect env] (shown-rows)]
      (is (= [t1 :effect :envelope] [(:id track) (:kind effect) (:kind env)]) "right after t1's row")
      (is (= [8.0 16.0] (:lit env)) "lit over c1's span"))
    (is (= [[0.0 0.6]] (get-in (first (:items (show))) [:effects 0 :automation :x-scale])) "its first point, X scale 1.0 at the marker")
    (click-canvas! robot (canvas-x 12.0) (row-value-y :envelope 0.6))
    (is (ui/wait-for! #(= [[0.0 0.6] [4.0 0.6]] (get-in (first (:items (show))) [:effects 0 :automation :x-scale]))) "own beat 4, on the line")
    (let [before (show)
          selection (view-state :selection)]
      (click-canvas! robot (canvas-x 4.0) (row-value-y :envelope 0.5))
      (ui/sync-fx!)
      (events/flush!)
      (is (= before (show)) "a click left of c1, in the grey, changes nothing")
      (is (= selection (view-state :selection))))
    (ui/click! robot (str "#timeline-effect-row-open-" e1))
    (ui/wait-for! #(nil? (ui/query x-scale-lane)))
    (is (some? (ui/query (str "#timeline-effect-row-" e1))) "the effect's own row stays")))

(deftest a-clip-opens-to-its-effects-test
  (let [robot (ui/robot)
        row-y #(+ 11.0 (layout/row-y canvas-view (some (fn [r] (when (= e1 (:node-id r)) r)) (shown-rows))))
        disclosure-x (+ 6.0 (canvas-x 8.0) 8.0)
        title-y (+ (:ruler-h layout/metrics) 9.0)]
    (show-editor/open-show! show-id
                            (update-in automation-show [:items 0 :effects]
                                       (fn [[scale]]
                                         (conj (mapv (fn [_] {:id (random-uuid) :effect-id :rotation :enabled? true :params {:angle 0.0}}) (range 5))
                                               (assoc scale :automation {:x-scale [[0.0 0.6] [8.0 0.8]]})))))
    (wide-automation-editor!)
    (click-canvas! robot disclosure-x title-y)
    (ui/wait-for! #(= {t1 c1} (view-state :open-clips)))
    (ui/assert-text! (str "#timeline-effect-row-curves-" e1) "● 1")
    (is (nil? (ui/query x-scale-lane)))
    (click-canvas! robot (canvas-x 12.0) (row-y))
    (ui/wait-for! #(= #{c1} (view-state :selection)))
    (is (ui/wait-for! #(some-> ^javafx.scene.control.ScrollPane (ui/query "#timeline-device-scroll") .getHvalue (> 0.9)))
        "its card, the last, scrolled into view")
    (ui/click! robot (str "#timeline-effect-row-open-" e1))
    (ui/wait-for! #(some? (ui/query x-scale-lane)))
    (ui/click! robot (str "#timeline-clip-lane-hide-clip-" e1 "-x-scale"))
    (ui/wait-for! #(nil? (ui/query x-scale-lane)))
    (click-canvas! robot disclosure-x title-y)
    (ui/wait-for! #(nil? (ui/query (str "#timeline-effect-row-" e1))))))

(defn- drag-in-card!
  [robot [fx0 fy0] [fx1 fy1]]
  (let [canvas "#timeline-device-cards .visual-editor-compact Canvas"
        [w h] (ui/on-fx-thread (fn [] (let [^javafx.scene.canvas.Canvas c (ui/query canvas)] [(.getWidth c) (.getHeight c)])))]
    (ui/drag-by! robot canvas (* w fx0) (* h fy0) (* w (- fx1 fx0)) (* h (- fy1 fy0)) {:steps 4})))

(deftest pose-lane-test
  (let [robot (ui/robot)
        fx #(get-in (first (:items (show))) [:effects 0])
        poses #(mapv :params (get-in (fx) [:keyframe-modulator :keyframes]))
        lane-y #(let [r (some (fn [r] (when (= :pose (:kind r)) r)) (shown-rows))] (+ (layout/row-y canvas-view r) (/ (:h r) 2.0)))
        double-click! (fn [beat] (doseq [n [1 2]] (show-editor/fire-at-canvas! (canvas-x beat) (lane-y) MouseButton/PRIMARY false [:press :release] n)))]
    (show-editor/open-show! show-id
                            (assoc-in automation-show [:items 0 :effects 0] {:id e1 :effect-id :translate :enabled? true :params {:x 0.0 :y 0.0}}))
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id show-id :beat 8.0})
    (is (ui/wait-for! #(some? (ui/query "#timeline-device-write-0"))) "no poses yet: its card offers none by itself")
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-poses"})))
    (ui/assert-text! "#timeline-device-pose-0" "+◆ 3.1.1")
    (ui/wait-for! #(= 1 (count (poses))))
    (ui/assert-text! (str "#timeline-pose-lane-" e1) "Poses")
    (ui/assert-text! (str "#timeline-pose-param-" e1) "Draw: all values")
    (is (ui/wait-for! #(and (some? (ui/query "#pose-selected")) (nil? (ui/query "#timeline-device-cards #keyframe-lane")))) "the card doesn't draw them again")
    (double-click! 12.0)
    (ui/wait-for! #(= 2 (count (poses))))
    (ui/wait-for! #(= "Pose 2 of 2" (ui/node-text "#pose-selected")))
    (drag-in-card! robot [0.5 0.5] [0.75 0.25])
    (is (ui/wait-for! #(let [[kept {:keys [x y]}] (poses)] (and (< 0.5 x) (pos? y) (= {:x 0.0 :y 0.0} kept)))) "both values in one, the other pose as it was")
    (is (nil? (:automation (fx))))
    (ui/drag-by! robot "#timeline-canvas" (canvas-x 12.0) (lane-y) (canvas-x 2.0) 0 {:steps 4})
    (ui/wait-for! #(= 0.75 (get-in (fx) [:keyframe-modulator :keyframes 1 :position])))
    (is (some? (ui/fire-menu-item! (str "#timeline-pose-param-" e1) {:id (str "timeline-pose-param-" e1 "-x")})))
    (ui/wait-for! #(= :x (get (view-state :pose-params) e1)))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/DELETE)
    (ui/wait-for! #(= [{:x 0.0 :y 0.0}] (poses)))
    (events/dispatch! {:event/type :edit/undo})
    (ui/wait-for! #(= 2 (count (poses))))))

(deftest add-automation-from-the-row-test
  (let [robot (ui/robot)
        add (str "#timeline-effect-row-add-" e1)
        chevron (str "#timeline-effect-row-open-" e1)
        choose! (fn [text]
                  (let [^javafx.scene.control.MenuButton button (ui/query add)]
                    (ui/click! robot add)
                    (ui/wait-for! #(ui/on-fx-thread (fn [] (.isShowing button))))
                    (let [item (ui/on-fx-thread (fn [] (some #(when (= text (.getText ^javafx.scene.control.MenuItem %)) %) (.getItems button))))]
                      (is (some? item) text)
                      (ui/click-node! robot (ui/on-fx-thread (fn [] (.getStyleableNode ^javafx.scene.control.MenuItem item)))))))
        kinds #(mapv :kind (rest (shown-rows)))]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/toggle-clip-effects :show-id show-id :clip-id c1})
    (ui/wait-for! #(some? (ui/query add)))
    (is (ui/wait-for! #(nil? (ui/query chevron))) "nothing moves it: no ▸")
    (choose! "Wave for Y Scale")
    (is (ui/wait-for! #(= [:effect :wave] (kinds))))
    (ui/assert-text! (str "#timeline-wave-lane-" e1 "-y-scale") "Y Scale · Sine")
    (choose! "Curve for X Scale")
    (is (ui/wait-for! #(= [:effect :envelope :wave] (kinds))))
    (is (ui/wait-for! #(some? (ui/query chevron))))
    (choose! "Poses (all values together)")
    (is (ui/wait-for! #(= [:effect :pose :envelope] (kinds))) "poses switch its wave off")
    (is (ui/wait-for! #(ui/on-fx-thread
                        (fn [] (not-any? (fn [^javafx.scene.control.MenuItem i] (= "Poses (all values together)" (.getText i)))
                                         (.getItems ^javafx.scene.control.MenuButton (ui/query add))))))
        "there already")))

(deftest a-visual-editor-sets-both-curves-at-the-marker-test
  (let [robot (ui/robot)
        fx #(get-in (first (:items (show))) [:effects 0])
        points #(update-vals (:automation (fx)) (fn [pts] (mapv (fn [[b v]] [b (/ (Math/round (* 100.0 (double v))) 100.0)]) pts)))
        body-y (+ (:ruler-h layout/metrics) 34.0)]
    (show-editor/open-show! show-id
                            (assoc-in automation-show [:items 0 :effects 0]
                                      {:id e1 :effect-id :translate :enabled? true :params {:x 0.0 :y 0.0}}))
    (wide-automation-editor!)
    (click-canvas! robot (canvas-x 10.0) body-y)
    (ui/wait-for! #(and (= #{c1} (view-state :selection)) (= 10.0 (view-state :cursor-beat))))
    (ui/wait-for! #(some? (ui/query "#timeline-device-write-0")))
    (ui/click! robot "#timeline-device-write-0")
    (ui/assert-text! "#timeline-device-write-0" "◆ 3.3.1")
    (drag-in-card! robot [0.5 0.5] [0.75 0.25])
    (ui/wait-for! #(= {:x 1 :y 1} (update-vals (:automation (fx)) count)))
    (is (= {:x 0.0 :y 0.0} (:params (fx))) "its own params stay")
    (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id show-id :beat 14.0})
    (ui/assert-text! "#timeline-device-write-0" "◆ 4.3.1")
    (drag-in-card! robot [0.75 0.25] [0.5 0.5])
    (ui/wait-for! #(= {:x 2 :y 2} (update-vals (:automation (fx)) count)))
    (let [{:keys [x y]} (points)]
      (is (= [2.0 6.0] (mapv first x) (mapv first y)) "own beats of the marker, twice")
      (is (> (second (first x)) (second (second x))) "each drag's own value"))
    (events/dispatch! {:event/type :edit/undo})
    (ui/wait-for! #(= {:x 1 :y 1} (update-vals (:automation (fx)) count)))))

(defn- hue-pts []
  (get-in (show) [:tracks 0 :effects 0 :automation :hue]))

(deftest track-curve-lane-is-lit-across-the-timeline-test
  (let [robot (ui/robot)
        hue-lane-id (str "#timeline-lane-kind-envelope-0-" e7 "-hue")]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id t1})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-hue"})))
    (ui/wait-for! #(true? (view-state :automation-mode?)))
    (ui/wait-for! #(some? (ui/query hue-lane-id)))
    (ui/assert-text! hue-lane-id "Track · Set Hue · Hue")
    (click-canvas! robot (canvas-x 8.0) (row-value-y :curve 0.0))
    (ui/wait-for! #(= 1 (count (hue-pts))))
    (is (= [8.0 0.0] (first (hue-pts))) "added at beat 8")
    (ui/drag-by! robot "#timeline-canvas" (canvas-x 8.0) (row-value-y :curve 0.0) (canvas-x 2.0) (- (row-value-y :curve 1.0) (row-value-y :curve 0.0)) {:steps 6})
    (ui/wait-for! #(= [10.0 1.0] (first (hue-pts))))
    (is (ui/wait-for! #(= 10.0 (view-state :cursor-beat))) "the marker went with it")
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/DELETE)
    (ui/wait-for! #(empty? (hue-pts)))))

(deftest automate-item-waits-for-its-clips-row-test
  (let [folder #uuid "00000000-0000-4000-8000-00000000a5ff"
        foldered (model/normalize-timeline-cue
                  (assoc automation-show :tracks [{:id folder :type :group :name "Folder" :collapsed? false
                                                   :items (:tracks automation-show)}]))
        item-disabled? #(ui/on-fx-thread
                         (fn [] (some-> ^javafx.scene.Node (ui/query "#timeline-device-automate-0") .isDisable)))]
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
       (assoc-in [:tracks 0 :effects] [{:id e8 :effect-id :saturation :enabled? true :params {:amount 1.0}
                                        :automation {:amount [[0.0 0.25] [16.0 0.75]]}}]))))

(deftest driven-indicator-shows-the-curve-value-test
  (show-editor/open-show! show-id driven-show)
  (wide-automation-editor!)
  (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id t1})
  (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id show-id :beat 8.0})
  (ui/wait-for! #(some? (ui/query "#param-amount-automation")))
  (ui/wait-for! #(= "● 1.00" (ui/node-text "#param-amount-automation")))
  (events/dispatch! {:event/type :timeline/set-cursor-beat :show-id show-id :beat 0.0})
  (ui/wait-for! #(= "● 0.50" (ui/node-text "#param-amount-automation")))
  (let [toggle (ui/query "#modulate-amount")]
    (is (= 0.45 (ui/on-fx-thread #(.getOpacity ^javafx.scene.Node toggle))) "∿ is dimmed")
    (is (= "Overridden by automation"
           (ui/on-fx-thread #(.getText (.getTooltip ^javafx.scene.control.Control toggle)))))))

(defn- overridden [] (get-in (show) [:tracks 0 :effects 0 :automation-off]))

(deftest override-and-re-enable-test
  (let [robot (ui/robot)
        lane-id (str "#timeline-lane-kind-envelope-0-" e8 "-amount")
        reenable-id (str "#timeline-lane-re-enable-0-" e8 "-amount")]
    (show-editor/open-show! show-id driven-show)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id t1})
    (ui/wait-for! #(some? (ui/query "#param-amount-slider")))
    (ui/wait-for! #(some? (ui/query lane-id)))
    (ui/assert-text! lane-id "Track · Saturation · Amount")
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.9)
    (ui/wait-for! #(= #{:amount} (overridden)))
    (ui/assert-text! lane-id "Track · Saturation · Amount · off")
    (ui/wait-for! #(= "○" (ui/node-text "#param-amount-automation")))
    (is (= [[0.0 0.25] [16.0 0.75]] (get-in (show) [:tracks 0 :effects 0 :automation :amount])) "the curve is kept")
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:text "Re-Enable Amount"})) "the menu offers it too")
    (ui/wait-for! #(nil? (overridden)))
    (ui/assert-text! lane-id "Track · Saturation · Amount")
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.2)
    (ui/wait-for! #(= #{:amount} (overridden)))
    (ui/wait-for! #(some? (ui/query reenable-id)))
    (ui/click! robot reenable-id)
    (ui/wait-for! #(nil? (overridden)))
    (ui/wait-for! #(nil? (ui/query reenable-id)))
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.6)
    (ui/wait-for! #(= #{:amount} (overridden)))
    (ui/wait-for! #(ui/on-fx-thread (fn [] (not (.isDisable ^javafx.scene.Node (ui/query "#timeline-re-enable-automation"))))))
    (ui/click! robot "#timeline-re-enable-automation")
    (ui/wait-for! #(nil? (overridden)))
    (ui/assert-text! lane-id "Track · Saturation · Amount")
    (ui/wait-for! #(ui/on-fx-thread (fn [] (.isDisable ^javafx.scene.Node (ui/query "#timeline-re-enable-automation")))))))

(deftest drawn-master-fader-lane-test
  (let [robot (ui/robot)
        master-pts #(get-in (show) [:master :automation :slider-1])]
    (open-automation-show!)
    (is (some? (ui/fire-menu-item! "#timeline-track-header-0" {:id "timeline-track-show-master-slider-1"})))
    (ui/wait-for! #(true? (view-state :automation-mode?)))
    (ui/wait-for! #(some? (ui/query "#timeline-lane-kind-envelope-master-slider-1")))
    (ui/assert-text! "#timeline-lane-kind-envelope-master-slider-1" "Master · Intensity")
    (click-canvas! robot (canvas-x 8.0) (row-value-y :master 1.0))
    (ui/wait-for! #(= 1 (count (master-pts))))
    (is (= [8.0 1.0] (first (master-pts))) "a point added at beat 8")))

(deftest draw-mode-draws-a-stroke-in-one-step-test
  (let [robot (ui/robot)
        env #(get-in (first (:items (show))) [:effects 0 :automation :x-scale])]
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-x-scale"})))
    (ui/wait-for! #(some? (ui/query x-scale-lane)))
    (events/write-state! assoc-in [:config :input :trigger-map {:source :keyboard :id :b}] {:type :vibe :role :hit})
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/B)
    (ui/wait-for! #(true? (view-state :draw-mode?)))
    (ui/wait-for! #(ui/on-fx-thread (fn [] (.isSelected ^javafx.scene.control.ToggleButton (ui/query "#timeline-draw-mode")))))
    (let [before (fixtures/undo-depth)]
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 9.0) (row-value-y :envelope 0.2)
                   (- (canvas-x 14.0) (canvas-x 9.0)) (- (row-value-y :envelope 0.8) (row-value-y :envelope 0.2)) {:steps 10})
      (ui/wait-for! #(<= 2 (count (env))))
      (ui/sync-fx!)
      (events/flush!)
      (is (= (inc before) (fixtures/undo-depth)) "the stroke is one undo step")
      (is (every? #(<= 1.0 (first %) 6.0) (rest (env))) "its points are where it was drawn, own beats 1 to 6"))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot KeyCode/B)
    (ui/wait-for! #(false? (view-state :draw-mode?)))))

(def ^:private enveloped-show
  (model/normalize-timeline-cue
   (-> automation-show
       (assoc-in [:tracks 0 :effects 0 :automation] {:hue [[0.0 0.2] [12.0 0.2] [14.0 0.4] [32.0 0.2]]})
       (assoc-in [:items 0 :effects 0 :automation] {:x-scale [[0.0 0.55] [4.0 0.7] [8.0 0.55]]}))))

(defn- close-points? [want got]
  (and (= (count want) (count got))
       (every? true? (map (fn [[b v] [b' v']] (and (< (Math/abs (- (double b) (double b'))) 1e-6)
                                                   (< (Math/abs (- (double v) (double v'))) 1e-6)))
                          want got))))

(deftest time-selection-moves-its-points-test
  (let [robot (ui/robot)
        env #(get-in (first (:items (show))) [:effects 0 :automation :x-scale])
        curve #(get-in (show) [:tracks 0 :effects 0 :automation :hue])
        lane [:envelope c1 e1 :x-scale]
        track-lane [:track-envelope t1 e7 :hue]]
    (show-editor/open-show! show-id enveloped-show)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids [c1] :mode :replace})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-show-x-scale"})))
    (ui/wait-for! #(some? (ui/query x-scale-lane)))
    (let [axis (- (row-value-y :envelope 0.0) (row-value-y :envelope 1.0))
          dv (/ 9.0 axis)
          before (fixtures/undo-depth)]
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 11.0) (row-value-y :envelope 0.1)
                   (- (canvas-x 16.0) (canvas-x 11.0)) (- (row-value-y :curve 0.9) (row-value-y :envelope 0.1)) {:steps 5})
      (ui/wait-for! #(= {:lanes [track-lane lane] :start 11.0 :end 16.0} (view-state :auto-selection)))
      (is (close-points? [[0.0 0.55] [4.0 0.7] [8.0 0.55]] (env)) "a time selection changes no point")
      (is (= before (fixtures/undo-depth)) "and is no undo step")
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 12.0) (row-value-y :envelope 0.7) 0 -9 {:steps 9})
      (ui/wait-for! #(close-points? [[0.0 0.55] [4.0 (+ 0.7 dv)] [8.0 (+ 0.55 dv)]] (env)))
      (ui/wait-for! #(close-points? [[0.0 0.2] [12.0 (+ 0.2 dv)] [14.0 (+ 0.4 dv)] [32.0 0.2]] (curve)))
      (is (= (inc before) (fixtures/undo-depth)) "both lanes' points moved in one undo step")
      (is (= #{c1} (view-state :selection)) "the clip stays selected, its envelope open")
      (ui/focus! robot "#timeline-canvas")
      (ui/press! robot KeyCode/DELETE)
      (ui/wait-for! #(= 3 (count (env))))
      (ui/wait-for! #(not-any? (fn [[b]] (< 11.0 (double b) 16.0)) (curve)))
      (is (= [0.0 3.0 8.0] (mapv first (env))) "the envelope's points in the selection went, an edge point at its start")
      (is (= (+ 2 before) (fixtures/undo-depth)) "Delete on both lanes is one undo step")
      (is (some? (first (:items (show)))) "Delete took the selection's automation, not the clip"))
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(nil? (view-state :auto-selection)))
    (is (some #(= lane (layout/lane-id %)) (shown-rows)) "Escape cleared the time selection, the lane stays")))

(deftest automation-mode-edits-without-selecting-test
  (let [robot (ui/robot)
        pts #(get-in (show) [:tracks 0 :effects 0 :automation :hue])]
    (show-editor/open-show! show-id enveloped-show)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (ui/wait-for! #(true? (view-state :automation-mode?)))
    (ui/wait-for! #(empty? (view-state :selection)))
    (click-canvas! robot (canvas-x 8.0) (row-value-y :curve 0.2))
    (ui/wait-for! #(= 5 (count (pts))))
    (is (some #(= 8.0 (first %)) (pts)) "added a breakpoint with zero clip selection")))

(deftest simplify-automation-menu-test
  (let [dense (assoc-in enveloped-show [:tracks 0 :effects 0 :automation :hue]
                        (mapv (fn [i] [(double i) (if (even? i) 0.5 0.505)]) (range 10)))]
    (show-editor/open-show! show-id dense)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (ui/wait-for! #(true? (view-state :automation-mode?)))
    (fire-lane-menu-item! 4.0 (row-value-y :curve 0.9) "timeline-auto-simplify")
    (ui/wait-for! #(< (count (get-in (show) [:tracks 0 :effects 0 :automation :hue])) 10))
    (is (= 2 (count (get-in (show) [:tracks 0 :effects 0 :automation :hue]))))))

(def ^:private folder #uuid "00000000-0000-4000-8000-00000000a5ff")
(def ^:private e9 #uuid "00000000-0000-4000-8000-00000000a5e9")

(def ^:private folder-show
  (model/normalize-timeline-cue
   (assoc automation-show
          :tracks [{:id folder :type :group :name "Folder" :collapsed? false
                    :effects [{:id e9 :effect-id :set-hue :enabled? true :params {:hue 0.0}
                               :automation {:hue [[0.0 0.2] [12.0 0.8]]}}]
                    :items (:tracks automation-show)}])))

(def ^:private folder-lane-id (str "#timeline-lane-kind-envelope-0-" e9 "-hue"))

(def ^:private folder-hide-id (str "#timeline-track-lane-hide-0-" e9 "-hue"))

(defn- folder-hue-pts [] (get-in (show) [:tracks 0 :effects 0 :automation :hue]))

(deftest a-track-with-many-destinations-keeps-its-name-and-buttons-test
  (let [two (random-uuid)
        long-name (random-uuid)
        shown (fn [idx]
                (ui/on-fx-thread
                 (fn []
                   (let [bounds (fn [id] (let [^javafx.scene.Node n (ui/query id)] (.localToScene n (.getLayoutBounds n))))
                         header (bounds (str "#timeline-track-header-" idx))]
                     {:name (.getWidth ^javafx.scene.layout.Region (first (.lookupAll ^javafx.scene.Node (ui/query (str "#timeline-track-header-" idx)) ".tl-header-name")))
                      :inside? (every? #(.contains header (bounds (str % idx)))
                                       ["#timeline-track-target-" "#timeline-track-mute-" "#timeline-track-solo-" "#timeline-track-add-lane-" "#timeline-track-fold-lanes-"])
                      :below? (>= (.getMinY (bounds (str "#timeline-track-target-" idx))) (.getMaxY (bounds (str "#timeline-track-mute-" idx))))}))))]
    (show-editor/open-show! show-id
                            (update automation-show :tracks
                                    (fn [[t]] [(assoc t :target [:auto/left :auto/center :auto/right :every-laser])
                                               (assoc t :id two :target [:auto/left :auto/right] :effects (assoc-in (:effects t) [0 :id] (random-uuid)))
                                               (assoc t :id long-name :target [:auto/left] :effects (assoc-in (:effects t) [0 :id] (random-uuid)))])))
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (ui/wait-for! #(some? (ui/query "#timeline-track-fold-lanes-2")))
    (doseq [[idx below?] [[0 true] [1 true] [2 false]]]
      (is (ui/wait-for! #(let [s (shown idx)] (and (< 25.0 (:name s)) (:inside? s) (= below? (:below? s))))) (str idx " " (shown idx))))))

(deftest folder-effect-lane-test
  (let [robot (ui/robot)]
    (show-editor/open-show! show-id folder-show)
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (ui/wait-for! #(some? (ui/query folder-lane-id)))
    (ui/assert-text! folder-lane-id "Folder · Set Hue · Hue")
    (click-canvas! robot (canvas-x 6.0) (row-value-y :curve 0.5))
    (ui/wait-for! #(= 3 (count (folder-hue-pts))))
    (is (= [6.0 0.5] (mapv #(/ (Math/round (* 100.0 (double %))) 100.0) (second (folder-hue-pts)))) "a point on its line")
    (ui/click! robot folder-hide-id)
    (ui/wait-for! #(nil? (ui/query folder-lane-id)))
    (is (= 3 (count (folder-hue-pts))) "hidden, its points kept")
    (ui/assert-visible! "#timeline-track-auto-dot-0")
    (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id folder})
    (ui/wait-for! #(some? (ui/query "#timeline-device-automate-0")))
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-show-hue"})))
    (ui/wait-for! #(some? (ui/query folder-lane-id)))))

(deftest grouped-effect-lane-test
  (let [robot (ui/robot)
        lane-id (str "#timeline-lane-kind-envelope-0-" e7 "-hue")
        group #uuid "00000000-0000-4000-8000-00000000a5aa"
        pts #(get-in (show) [:tracks 0 :effects 0 :items 0 :automation :hue])]
    (show-editor/open-show! show-id
                            (model/normalize-timeline-cue
                             (update-in automation-show [:tracks 0 :effects]
                                        (fn [fxs] [{:id group :type :group :enabled? true :items fxs}]))))
    (wide-automation-editor!)
    (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
    (ui/wait-for! #(some? (ui/query "#timeline-track-add-lane-0")))
    (is (some? (ui/fire-menu-item! "#timeline-track-add-lane-0" {:text "Set Hue · Hue"})) "the + menu lists it")
    (ui/wait-for! #(some? (ui/query lane-id)))
    (click-canvas! robot (canvas-x 8.0) (row-value-y :curve 0.0))
    (ui/wait-for! #(= [[8.0 0.0]] (pts)))
    (ui/assert-visible! "#timeline-track-auto-dot-0")))

(def ^:private master-id "#timeline-lane-kind-envelope-master-slider-1")

(defn- master-pts [] (get-in (show) [:master :automation :slider-1]))

(defn- open-master-show!
  [pts]
  (show-editor/open-show! show-id (model/normalize-timeline-cue (assoc automation-show :master {:automation {:slider-1 pts}})))
  (wide-automation-editor!)
  (events/dispatch! {:event/type :timeline/toggle-automation-mode :show-id show-id})
  (ui/wait-for! #(when-let [^Node label (ui/query master-id)]
                   (= 96.0 (ui/on-fx-thread (fn [] (.getHeight (.getLayoutBounds (.getParent label)))))))))

(deftest master-lane-points-and-undo-test
  (let [robot (ui/robot)
        pts [[0.0 0.5] [16.0 0.5]]]
    (open-master-show! pts)
    (let [before (fixtures/undo-depth)
          up (- (row-value-y :master 1.0) (row-value-y :master 0.5))]
      (ui/drag-by! robot "#timeline-canvas" (canvas-x 8.0) (row-value-y :master 0.5) (canvas-x 2.0) up {:steps 6})
      (ui/wait-for! #(close-points? [[0.0 0.5] [10.0 1.0] [16.0 0.5]] (master-pts)))
      (is (= (inc before) (fixtures/undo-depth)) "added and dragged in one step")
      (doseq [clicks [1 2]]
        (show-editor/fire-at-canvas! (canvas-x 10.0) (row-value-y :master 1.0) MouseButton/PRIMARY false [:press :release] clicks))
      (ui/wait-for! #(= pts (master-pts)))
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(= 3 (count (master-pts))))
      (events/dispatch! {:event/type :edit/undo})
      (ui/wait-for! #(= pts (master-pts))))))

(deftest master-lane-selection-copies-pastes-and-deletes-test
  (let [robot (ui/robot)
        key! (fn [& codes] (apply ui/press! robot codes))]
    (open-master-show! [[0.0 0.5] [2.0 0.5] [3.0 0.9] [4.0 0.5] [16.0 0.5]])
    (select-lane-time! robot (row-value-y :master 0.1) 2.0 4.0)
    (key! (ui/shortcut-key-code) KeyCode/C)
    (ui/wait-for! #(some? (get-in (state/get-raw-state) [:ui :clipboard])))
    (select-lane-time! robot (row-value-y :master 0.1) 8.0 9.0)
    (key! (ui/shortcut-key-code) KeyCode/V)
    (ui/wait-for! #(close-points? [[0.0 0.5] [2.0 0.5] [3.0 0.9] [4.0 0.5] [8.0 0.5] [9.0 0.9] [10.0 0.5] [16.0 0.5]] (master-pts)))
    (select-lane-time! robot (row-value-y :master 0.1) 2.0 4.0)
    (key! KeyCode/DELETE)
    (ui/wait-for! #(not-any? (fn [[b]] (= 3.0 b)) (master-pts)))
    (is (some (fn [[b v]] (and (= 9.0 b) (= 0.9 v))) (master-pts)) "outside the selection: kept")
    (is (some? (first (:items (show)))) "and the clip")))

(deftest shape-from-the-lane-menu-test
  (let [pts [[0.0 0.25] [8.0 0.75] [16.0 0.25]]]
    (open-master-show! pts)
    (show-editor/fire-at-canvas! (canvas-x 4.0) (row-value-y :master 0.1) MouseButton/SECONDARY false [:press :menu :release])
    (ui/wait-for! #(some? (ui/showing-context-menu "timeline-automation-menu")))
    (is (some? (ui/fire-menu-item! (ui/menu-item (ui/showing-context-menu "timeline-automation-menu") {:id "timeline-auto-segment-shape"})
                                   {:id "timeline-auto-segment-ease-in-out"})))
    (ui/wait-for! #(= [[0.0 0.25 :ease-in-out] [8.0 0.75] [16.0 0.25]] (master-pts)))))

(deftest master-lane-hides-and-shows-with-its-points-test
  (let [robot (ui/robot)
        pts [[0.0 0.5] [16.0 0.8]]]
    (open-master-show! pts)
    (ui/click! robot "#timeline-master-lane-hide-slider-1")
    (ui/wait-for! #(nil? (ui/query master-id)))
    (is (= pts (master-pts)))
    (is (some? (ui/fire-menu-item! "#timeline-track-header-0" {:id "timeline-track-show-master-slider-1"})))
    (ui/wait-for! #(some? (ui/query master-id)))))

(deftest master-lane-simplifies-from-its-menu-test
  (open-master-show! (mapv (fn [i] [(double i) (if (even? i) 0.5 0.505)]) (range 10)))
  (let [before (fixtures/undo-depth)]
    (fire-lane-menu-item! 4.0 (row-value-y :master 0.9) "timeline-auto-simplify")
    (ui/wait-for! #(= 2 (count (master-pts))))
    (is (= [0.0 9.0] (mapv first (master-pts))))
    (is (= (inc before) (fixtures/undo-depth)))))

(def ^:private keyframed-grid-cue
  {:name "Pulse"
   :items [{:id (random-uuid) :type :preset :preset-id :circle :enabled? true :params {}
            :effects [{:id (random-uuid) :effect-id :saturation :enabled? true :params {:amount 1.0}
                       :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                            :edge-behavior :clamp :normalize? true :repeats 1.0 :scroll 0.0
                                            :keyframes [{:position 0.0 :params {:amount 0.5} :interpolation :linear}
                                                        {:position 1.0 :params {:amount 1.5} :interpolation :linear}]}}]}]})

(deftest edit-converted-grid-cue-envelope-test
  (let [robot (ui/robot)
        gid (random-uuid)
        effect #(get-in (last (:items (show))) [:items 0 :effects 0])
        pts #(get-in (effect) [:automation :amount])]
    (events/write-state! #(assoc-in % [:chains :cue-chains gid] keyframed-grid-cue))
    (open-automation-show!)
    (events/dispatch! {:event/type :timeline/add-grid-cue-to-track :show-id show-id :item-id gid :track-id t1 :start 2.0})
    (ui/wait-for! #(= [[0.0 0.25] [4.0 0.75]] (pts)))
    (is (nil? (:keyframe-modulator (effect))))
    (ui/wait-for! #(= "Circle · Saturation" (ui/node-text "#timeline-device-name-0")))
    (is (nil? (ui/query "#timeline-device-remove-0")) "the cue's own effect stays in it")
    (is (some? (ui/fire-menu-item! "#timeline-device-automate-0" {:id "timeline-device-automate-0-show-amount"})))
    (ui/assert-text! (str "#timeline-lane-kind-envelope-clip-" (:id (effect)) "-amount") "Amount")
    (click-canvas! robot (canvas-x 4.0) (row-value-y :envelope 0.5))
    (ui/wait-for! #(= 3 (count (pts))))
    (is (= 2.0 (first (second (pts)))) "a point at the clip's own beat 2")
    (ui/click-slider-track! (ui/query "#param-amount-slider") 0.9)
    (ui/wait-for! #(= #{:amount} (:automation-off (effect))))
    (is (= 3 (count (pts))) "a hand edit on its card overrides the curve, and keeps it")))
