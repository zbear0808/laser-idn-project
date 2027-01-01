(ns laser-show.ui-test.calibration-editor-test
  "The calibration editor: the curves' channel stays with its effect when the list is
   reordered, a Grid Warp node drags in one undo step, a renamed effect shows its name,
   and of two selected effects the one left shows its editor."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.visual-editors.spatial-canvas :as spatial-canvas])
  (:import [javafx.scene Node]
           [javafx.scene.canvas Canvas]
           [javafx.scene.control Button CheckBox Spinner]
           [javafx.scene.input MouseEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- chain [] (get-in (state/get-raw-state) [:chains :projector-effects :a :items]))
(defn- effect [id] (some #(when (= id (:id %)) %) (chain)))
(defn- decimate [id] {:id id :effect-id :decimate :enabled? true :params {:kpps 30 :fps 60}})

(defn- curves [id]
  {:id id :effect-id :rgb-curves :enabled? true
   :params {:r-curve-points [[0.0 0.0] [1.0 1.0]]
            :g-curve-points [[0.0 0.0] [1.0 1.0]]
            :b-curve-points [[0.0 0.0] [1.0 1.0]]}})

(defn- show-chain!
  [items id ready?]
  (events/write-state! #(-> %
                            (assoc :projectors {:a {:name "Laser A" :host "10.0.0.1" :port 7255 :service-id 1
                                                    :enabled? true :zone-groups [] :exclude-from-all? false
                                                    :output-config {:color-bit-depth 8 :xy-bit-depth 16}}})
                            (assoc-in [:projector-ui :active-projector] :a)
                            (assoc-in [:chains :projector-effects :a :items] items)
                            (assoc-in [:list-ui (tg/laser-list :a)] {:selected-ids #{id} :last-selected-id id})))
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :projectors})
  (ui/wait-for! ready?))

(defn- set-chain!
  [items]
  (events/write-state! assoc-in [:chains :projector-effects :a :items] items))

(defn- tab-active? [selector] (ui/has-style-class? selector "tab-btn-active"))

(deftest the-curves-channel-stays-with-its-effect-test
  (let [[c1 c2] (repeatedly 2 random-uuid)
        select! (fn [id] (events/dispatch! {:event/type :list/select-item :list (tg/laser-list :a)
                                            :item-id id :mode :single}))
        rows #(ui/query-all "#list-editor-projector-effects-a .chain-item")
        selected-row? (fn [i] (contains? (set (.getStyleClass ^Node (nth (rows) i))) "selected"))]
    (show-chain! [(curves c1) (curves c2)] c1 #(some? (ui/first-node "#g-tab")))
    (let [green (ui/first-node "#g-tab")]
      (ui/on-fx-thread #(.fire ^Button green)))
    (ui/wait-for! #(tab-active? "#g-tab"))
    (testing "C1's Green, after the list moves C1 below C2"
      (fixtures/drop-before! (tg/laser-list :a) c2 c1)
      (ui/wait-for! #(and (= [c2 c1] (mapv :id (chain))) (selected-row? 1)))
      (is (tab-active? "#g-tab") "still C1's channel")
      (is (not (tab-active? "#r-tab"))))
    (testing "and C2, now where C1 was, shows its own: Red"
      (select! c2)
      (ui/wait-for! #(selected-row? 0))
      (is (tab-active? "#r-tab"))
      (is (not (tab-active? "#g-tab"))))))

(defn- pg-grid-warp [id]
  {:id id :effect-id :grid-warp :enabled? true
   :params {:mesh {:cols 3 :rows 3
                   :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0] [-1.0 0.0] [0.0 0.0] [1.0 0.0] [-1.0 1.0] [0.0 1.0] [1.0 1.0]]}}})

(defn- pg-mesh [id] (get-in (effect id) [:params :mesh]))

(deftest grid-warp-node-drags-test
  (let [w (random-uuid)]
    (show-chain! [(curves (random-uuid)) (pg-grid-warp w)] w #(some? (ui/first-node "#grid-warp-editor Canvas")))
    (let [before (fixtures/undo-depth)
          ^Canvas canvas (ui/first-node "#grid-warp-editor Canvas")
          side (.getWidth canvas)
          half (/ side 2.0)
          right (fn [dx] (first (spatial-canvas/world-to-canvas dx 0.0 side side {:x-min -1.0 :x-max 1.0 :y-min -1.0 :y-max 1.0})))]
      (testing "the centre node dragged 0.2 right: one undo step"
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_PRESSED half half)
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_DRAGGED (right 0.1) half)
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_DRAGGED (right 0.2) half)
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_RELEASED (right 0.2) half)
        (is (ui/wait-for! #(< (Math/abs (- 0.2 (double (first (nth (:points (pg-mesh w)) 4))))) 1e-6)))
        (is (= [-1.0 -1.0] (first (:points (pg-mesh w)))) "the other nodes where they were")
        (is (ui/wait-for! #(= (inc before) (fixtures/undo-depth)))))
      (testing "five columns from the spinner: the warp kept"
        (let [^Spinner cols (ui/first-node "#grid-warp-cols")]
          (ui/on-fx-thread #(.increment cols 2)))
        (is (ui/wait-for! #(= 5 (:cols (pg-mesh w)))))
        (is (< (Math/abs (- 0.6 (double (first (nth (:points (pg-mesh w)) 8))))) 1e-6) "the node at (0.5, 0) at (0.6, 0)"))
      (testing "Reset: the 3 × 3 identity"
        (let [^Button reset (ui/first-node "#grid-warp-reset")]
          (ui/on-fx-thread #(.fire reset)))
        (is (ui/wait-for! #(= (:params (pg-grid-warp w)) (:params (effect w))))))
      (testing "Match test pattern grid toggles the link without turning on the test pattern"
        (let [^CheckBox cb (ui/first-node "#grid-warp-match-test-pattern")]
          (is (some? cb))
          (is (not (ui/ticked "#grid-warp-match-test-pattern")))
          (ui/on-fx-thread #(.fire cb))
          (is (ui/wait-for! #(= w (get-in (state/get-raw-state) [:projector-ui :calibration-warp-grid :a]))))
          (is (nil? (get-in (state/get-raw-state) [:projector-ui :calibrating-projector-id])))
          (ui/on-fx-thread #(.fire cb))
          (is (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:projector-ui :calibration-warp-grid :a])))))))))

(deftest a-renamed-calibration-effect-shows-its-name-test
  (let [id (random-uuid)
        names #(set (ui/texts ".chain-item-name"))]
    (show-chain! [(decimate id)] id #(some? (ui/first-node "#param-kpps-field")))
    (let [default (first (names))]
      (set-chain! [(assoc (decimate id) :name "Old scanners")])
      (is (ui/wait-for! #(= #{"Old scanners"} (names))))
      (is (some #{"Edit: Old scanners"} (ui/texts "#projector-column-right .label-bold")))
      (set-chain! [(assoc (decimate id) :name " ")])
      (is (ui/wait-for! #(= #{default} (names))) "a blank name is none"))))

(deftest the-selected-effect-that-is-left-shows-its-editor-test
  (let [[kept gone] (repeatedly 2 random-uuid)
        editor #(ui/first-node "#param-kpps-field")]
    (show-chain! [(decimate kept) (curves gone)] kept #(some? (editor)))
    (events/dispatch! {:event/type :list/select-item :list (tg/laser-list :a) :item-id gone :mode :ctrl})
    (ui/wait-for! #(nil? (editor)))
    (set-chain! [(decimate kept)])
    (is (ui/wait-for! #(some? (editor))))))
