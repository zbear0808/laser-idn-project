(ns ^:os-specific laser-show.ui-test.item-effects-test
  "The cue chain editor's item effects name the item by id and the effect by instance,
   so a reorder or delete queued ahead of an input can't move it: a drop, a bank click
   and a typed parameter each land on their own item, one undo step, or on nothing once
   it is gone."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.list-dnd :as list-dnd])
  (:import [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control Button]
           [javafx.scene.input DragEvent TransferMode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private item-effects-list "#list-editor-item-effects-0-0")

(defn- items [] (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items)))
(defn- item [id] (some #(when (= id (:id %)) %) (items)))
(defn- effect-ids [id] (mapv :id (:effects (item id))))
(defn- amounts [id] (mapv #(get-in % [:params :amount]) (:effects (item id))))
(defn- intensity [id] {:id id :effect-id :intensity :enabled? true :params {:amount 1.0}})

(defn- open-on-circle!
  []
  (let [[circle square a b c] (repeatedly 5 random-uuid)
        circle-item {:type :preset :id circle :preset-id :circle :enabled? true
                     :params {:radius 0.5 :num-points 64} :effects [(intensity a) (intensity b)]}
        square-item {:type :preset :id square :preset-id :square :enabled? true
                     :params {:size 0.5 :num-points 16} :effects [(intensity c)]}]
    (events/write-state! #(-> %
                              (tg/with-cue [0 0] {:items [circle-item square-item]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{circle} :last-selected-id circle})
                              (assoc-in [:list-ui [:item-effects 0 0]] {:selected-ids #{a} :last-selected-id a})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(and (some? (ui/first-node "#param-amount-field")) (= 2 (count (ui/query-all (str item-effects-list " .chain-item"))))))
    {:circle circle :square square :a a :b b :c c :circle-item circle-item :square-item square-item}))

(defn- start-drag!
  [effect-id]
  (events/dispatch! {:event/type :list/start-drag :component-id [:item-effects 0 0] :item-id effect-id
                     :items-path [:chains :cue-chains (tg/cid 0 0) :items 0 :effects]})
  (ui/wait-for! #(seq (get-in (state/get-raw-state) [:list-ui [:item-effects 0 0] :dragging-ids]))))

(defn- drop-after!
  [^Node row effect-id]
  (let [db (ui/test-dragboard (list-dnd/drag-content [:item-effects 0 0] effect-id) [TransferMode/MOVE])
        y (- (.getHeight (.getBoundsInLocal row)) 2.0)
        scene (.localToScene row 20.0 y)
        screen (.localToScreen row 20.0 y)]
    (doseq [type [DragEvent/DRAG_ENTERED DragEvent/DRAG_OVER DragEvent/DRAG_DROPPED]]
      (Event/fireEvent row (DragEvent. type db (.getX scene) (.getY scene) (.getX screen) (.getY screen)
                                       TransferMode/MOVE nil row nil)))))

(defn- effect-rows [] (ui/query-all (str item-effects-list " .chain-item")))

(deftest item-effect-inputs-behind-a-reorder-land-on-their-item-test
  (let [{:keys [circle square a b c]} (open-on-circle!)
        reorder! #(fixtures/set-cue-items! (vec (reverse (items))))]
    (testing "a drop in the item effects list, queued behind the cue list's reorder"
      (start-drag! a)
      (let [before (fixtures/undo-depth)
            b-row (second (effect-rows))]
        (ui/on-fx-thread #(do (reorder!)
                              (drop-after! b-row a)))
        (is (ui/wait-for! #(= [b a] (effect-ids circle))) "Circle's effects, now second")
        (is (= [square circle] (mapv :id (items))))
        (is (= [c] (effect-ids square)) "Square's, in Circle's place, as they were")
        (is (= (+ before 2) (fixtures/undo-depth)) "the reorder's undo step, and the drop's")))
    (testing "a click in the effect bank, queued behind the reorder back"
      (let [before (fixtures/undo-depth)
            scale (ui/bank-button "Scale")]
        (ui/on-fx-thread #(do (reorder!)
                              (.fire scale)))
        (is (ui/wait-for! #(= 3 (count (effect-ids circle)))) "a new effect on Circle, first again")
        (is (= [b a] (pop (effect-ids circle))))
        (is (= :scale (:effect-id (peek (:effects (item circle))))))
        (is (= [circle square] (mapv :id (items))))
        (is (= [c] (effect-ids square)) "Square's as they were")
        (is (= (+ before 2) (fixtures/undo-depth)) "the reorder's undo step, and the add's")))
    (testing "A's Amount, typed, queued behind another reorder"
      (events/dispatch! {:event/type :list/select-item :component-id [:item-effects 0 0] :item-id a :mode :single})
      (ui/wait-for! #(some? (ui/first-node "#param-amount-field")))
      (let [before (fixtures/undo-depth)
            field (ui/first-node "#param-amount-field")]
        (ui/on-fx-thread #(do (reorder!)
                              (ui/fill-node! field "0.4")))
        (is (ui/wait-for! #(= [1.0 0.4] (pop (amounts circle)))) "A's (Circle's second effect), Circle now second")
        (is (= [square circle] (mapv :id (items))))
        (is (= [1.0] (amounts square)) "Square's C, where A was shown, as it was")
        (is (= (+ before 2) (fixtures/undo-depth)) "the reorder's undo step, and the edit's")))))

(deftest a-deleted-items-late-inputs-do-nothing-test
  (let [{:keys [circle square a]} (open-on-circle!)]
    (start-drag! a)
    (let [before (fixtures/undo-depth)
          square-before (item square)
          b-row (second (effect-rows))
          scale (ui/bank-button "Scale")
          field (ui/first-node "#param-amount-field")
          delete (ui/first-node (str item-effects-list " #chain-delete-selection"))]
      (ui/on-fx-thread #(do (fixtures/set-cue-items! (filterv (fn [i] (not= circle (:id i))) (items)))
                            (drop-after! b-row a)
                            (.fire ^Button scale)
                            (ui/fill-node! field "0.4")
                            (.fire ^Button delete)))
      (is (ui/wait-for! #(= [square] (mapv :id (items)))))
      (is (events/flush!))
      (is (= [square-before] (items)) "Square, in Circle's place, exactly as it was")
      (is (= (inc before) (fixtures/undo-depth)) "the delete's undo step, and no other"))))

(deftest several-selected-effects-show-no-editor-test
  (let [{:keys [a b]} (open-on-circle!)
        placeholder? #(boolean (some #{"Select an effect from the chain"} (ui/texts ".dialog-placeholder-text")))
        select! (fn [id mode] (events/dispatch! {:event/type :list/select-item :component-id [:item-effects 0 0] :item-id id :mode mode}))]
    (is (not (placeholder?)))
    (select! b :ctrl)
    (ui/wait-for! #(= #{a b} (get-in (state/get-raw-state) [:list-ui [:item-effects 0 0] :selected-ids])))
    (is (ui/wait-for! #(and (placeholder?) (nil? (ui/first-node "#param-amount-field")))) "two selected: neither's values")
    (select! b :single)
    (is (ui/wait-for! #(and (not (placeholder?)) (some? (ui/first-node "#param-amount-field")))) "one again: its editor")))
