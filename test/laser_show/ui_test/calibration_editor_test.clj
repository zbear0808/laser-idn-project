(ns laser-show.ui-test.calibration-editor-test
  "The calibration editor's edits name the effect by id and the laser as the chain's
   owner, so a reorder or delete queued ahead can't move one onto another effect: each
   lands where its effect is, one undo step, or on nothing once gone."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node]
           [javafx.scene.canvas Canvas]
           [javafx.scene.control Button Spinner]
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
                            (assoc-in [:list-ui [:projector-effects :a]] {:selected-ids #{id} :last-selected-id id})))
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :projectors})
  (ui/wait-for! ready?))

(defn- set-chain!
  [items]
  (events/dispatch! {:event/type :chain/set-items :domain :projector-effects :entity-key :a :items items}))

(defn- curve-canvas
  ^Canvas []
  (some #(when (not= "safety-canvas" (.getId ^Node %)) %) (ui/query-all "#projector-column-right Canvas")))

(defn- click-canvas!
  [canvas x y]
  (doseq [event-type [MouseEvent/MOUSE_PRESSED MouseEvent/MOUSE_RELEASED]]
    (ui/fire-mouse-at! canvas event-type x y)))

(defn- tab-active? [selector] (ui/has-style-class? selector "tab-btn-active"))

(deftest a-typed-value-behind-a-reorder-lands-on-its-effect-test
  (let [[a b] (repeatedly 2 random-uuid)]
    (show-chain! [(decimate a) (decimate b)] a #(some? (ui/first-node "#param-kpps-field")))
    (let [before (fixtures/undo-depth)
          field (ui/first-node "#param-kpps-field")]
      (ui/on-fx-thread #(do (set-chain! (vec (reverse (chain))))
                            (ui/fill-node! field "40")))
      (is (ui/wait-for! #(= 40 (get-in (effect a) [:params :kpps]))) "A's, now second")
      (is (= [b a] (mapv :id (chain))))
      (is (= 30 (get-in (effect b) [:params :kpps])) "B's, in A's place, as it was")
      (is (= (+ before 2) (fixtures/undo-depth)) "the reorder's undo step, and the edit's"))))

(deftest a-curve-point-behind-a-reorder-lands-on-its-effect-test
  (let [[c1 c2] (repeatedly 2 random-uuid)]
    (show-chain! [(curves c1) (curves c2)] c1 #(some? (curve-canvas)))
    (let [before (fixtures/undo-depth)
          canvas (curve-canvas)]
      (ui/on-fx-thread #(do (set-chain! (vec (reverse (chain))))
                            (click-canvas! canvas 140 200)))
      (is (ui/wait-for! #(= 3 (count (get-in (effect c1) [:params :r-curve-points])))) "a point on C1's, now second")
      (is (= [c2 c1] (mapv :id (chain))))
      (is (= (curves c2) (effect c2)) "C2, in C1's place, as it was")
      (is (= (+ before 2) (fixtures/undo-depth)) "the reorder's undo step, and the point's"))))

(deftest late-edits-for-a-removed-effect-or-laser-do-nothing-test
  (let [[a b] (repeatedly 2 random-uuid)]
    (testing "A deleted, then its Scan rate typed, in one turn"
      (show-chain! [(decimate a) (decimate b)] a #(some? (ui/first-node "#param-kpps-field")))
      (let [before (fixtures/undo-depth)
            field (ui/first-node "#param-kpps-field")]
        (ui/on-fx-thread #(do (set-chain! [(decimate b)])
                              (ui/fill-node! field "40")))
        (is (ui/wait-for! #(= [b] (mapv :id (chain)))))
        (is (events/flush!))
        (is (= [(decimate b)] (chain)) "B, in A's place, exactly as it was")
        (is (= (inc before) (fixtures/undo-depth)) "the delete's undo step, and no other")))
    (testing "the laser removed, then A's Scan rate typed, in one turn"
      (show-chain! [(decimate a) (decimate b)] a #(some? (ui/first-node "#param-kpps-field")))
      (let [before (fixtures/undo-depth)
            field (ui/first-node "#param-kpps-field")]
        (ui/on-fx-thread #(do (events/dispatch! {:event/type :projectors/remove :projector-id :a})
                              (ui/fill-node! field "40")))
        (is (ui/wait-for! #(nil? (get-in (state/get-raw-state) [:projectors :a]))))
        (is (events/flush!))
        (is (nil? (get-in (state/get-raw-state) [:chains :projector-effects :a])) "no chain made again for it")
        (is (= (inc before) (fixtures/undo-depth)) "the remove's undo step, and no other")))))

(deftest the-curves-channel-stays-with-its-effect-test
  (let [[c1 c2] (repeatedly 2 random-uuid)
        select! (fn [id] (events/dispatch! {:event/type :list/select-item :component-id [:projector-effects :a]
                                            :item-id id :mode :single}))
        rows #(ui/query-all "#list-editor-projector-effects-a .chain-item")
        selected-row? (fn [i] (contains? (set (.getStyleClass ^Node (nth (rows) i))) "chain-item-selected"))]
    (show-chain! [(curves c1) (curves c2)] c1 #(some? (ui/first-node "#g-tab")))
    (let [green (ui/first-node "#g-tab")]
      (ui/on-fx-thread #(.fire ^Button green)))
    (ui/wait-for! #(tab-active? "#g-tab"))
    (testing "C1's Green, after the list moves C1 below C2"
      (events/dispatch! {:event/type :chain/set-items :domain :projector-effects :entity-key :a
                         :items [(effect c2) (effect c1)]})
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
          half (/ side 2.0)]
      (testing "the centre node dragged 0.2 right: one undo step"
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_PRESSED half half)
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_DRAGGED (* side 0.55) half)
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_DRAGGED (* side 0.6) half)
        (ui/fire-mouse-at! canvas MouseEvent/MOUSE_RELEASED (* side 0.6) half)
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
        (is (ui/wait-for! #(= (:params (pg-grid-warp w)) (:params (effect w)))))))))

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
