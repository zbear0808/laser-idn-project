(ns laser-show.ui-test.zones-test
  "The one Target control (zones plan Z4, 06 §7): the Target chip in the
   editors, the grid's badges and column targets, the show's default on the
   Zone Groups tab. What a chip says for a state (where an inherited target
   comes from, the cue editor's footer) is laser-show.views.zones-desc-test's."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node]
           [javafx.scene.control CheckBox Control CustomMenuItem Labeled Menu MenuButton MenuItem]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- cue [col row] (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [col row])))

(defn- combine-boxes
  [selector]
  (let [^Menu combine (some #(when (and (instance? Menu %) (= "Combine" (ui/on-fx-thread (fn [] (.getText ^Menu %))))) %)
                            (ui/menu-items (ui/query selector)))]
    (ui/on-fx-thread #(into {} (map (fn [^CustomMenuItem i] (let [^CheckBox b (.getContent i)] [(.getText b) b])))
                            (.getItems combine)))))

(defn- tick! [selector text]
  (let [box (get (combine-boxes selector) text)]
    (is (some? box) (str text " in Combine"))
    (when box
      (ui/on-fx-thread #(.fire ^CheckBox box))
      (ui/sync-fx!))))

(defn- item-target [] (get-in (cue 0 0) [:items 0 :target]))

(deftest item-chip-sets-a-group-test
  (let [robot (ui/robot)]
    (fixtures/open-cue-editor! 0 0)
    (ui/wait-for! #(some? (ui/query "#target-chip-item")))
    (ui/assert-text! "#target-chip-item" "(All)")
    (testing "the chip opens the Target menu"
      (ui/click! robot "#target-chip-item")
      (ui/wait-for! #(some? (ui/query ".menu-item")))
      (ui/press! robot javafx.scene.input.KeyCode/ESCAPE))
    (is (= ["✓ Inherit (All)" "   All" "GROUPS" "   Left" "   Right"]
           (take 5 (ui/menu-texts (ui/query "#target-chip-item"))))
        "Inherit, All, then the groups (zone maps removal Q7)")
    (is (not-any? #(and % (str/starts-with? % "Pin")) (ui/menu-texts (ui/query "#target-chip-item"))) "no Pin")
    (ui/pick-menu-item! (ui/query "#target-chip-item") "Left")
    (ui/wait-for! #(= :auto/left (item-target)))
    (ui/assert-text! "#target-chip-item" "Left")
    (ui/wait-for! #(some #{"Circle [Left]"} (ui/texts ".chain-item-name")))
    (is (some #{"Circle [Left]"} (ui/texts ".chain-item-name")) "the list says where the item goes")
    (testing "a custom group"
      (ui/pick-menu-item! (ui/query "#target-chip-item") "Graphics")
      (ui/wait-for! #(= :graphics (item-target)))
      (ui/assert-text! "#target-chip-item" "Graphics"))
    (testing "Inherit takes it away"
      (ui/pick-menu-item! (ui/query "#target-chip-item") "Inherit (All)")
      (ui/wait-for! #(not (contains? (get-in (cue 0 0) [:items 0]) :target)))
      (ui/assert-text! "#target-chip-item" "(All)"))))

(deftest combine-makes-a-union-test
  (fixtures/open-cue-editor! 0 0)
  (tick! "#target-chip-item" "Left")
  (ui/wait-for! #(= :auto/left (item-target)))
  (tick! "#target-chip-item" "Right")
  (ui/wait-for! #(= [:auto/left :auto/right] (item-target)))
  (ui/assert-text! "#target-chip-item" "Left + Right")
  (is (= [true true] (mapv #(ui/on-fx-thread (fn [] (.isSelected ^CheckBox %)))
                           (map (combine-boxes "#target-chip-item") ["Left" "Right"])))
      "both ticked")
  (testing "unticking one leaves the other"
    (tick! "#target-chip-item" "Left")
    (ui/wait-for! #(= :auto/right (item-target)))))

(defn- row-target-items
  [name]
  (let [^Node card (some #(when (str/starts-with? (str (ui/on-fx-thread (fn [] (some-> ^Labeled (.lookup ^Node % ".chain-item-name") .getText))))
                                                  name)
                            %)
                         (ui/query-all "#list-editor-cue-chain-0-0 .chain-item"))]
    (ui/on-fx-thread
     #(some (fn [i] (when (and (instance? Menu i) (= "Target" (.getText ^Menu i))) (vec (.getItems ^Menu i))))
            (some-> ^Control (.getParent card) .getContextMenu .getItems)))))

(deftest a-rows-own-target-menu-sets-its-item-test
  (fixtures/open-cue-editor! 0 0)
  (events/dispatch! {:event/type :cue-chain/add-preset :col 0 :row 0 :item-id :square})
  (ui/wait-for! #(= 2 (count (:items (cue 0 0)))))
  (let [[circle square] (:items (cue 0 0))]
    (events/dispatch! {:event/type :list/perform-drop :component-id [:cue-chain 0 0]
                       :dragging-ids #{(:id square)} :target-id (:id circle) :drop-position :before
                       :items-path [:chains :cue-chains (tg/cid 0 0) :items]
                       :on-change-event :chain/set-items :on-change-params {:domain :cue-chains :entity-key (tg/cid 0 0)}})
    (ui/wait-for! #(= (mapv :id [square circle]) (mapv :id (:items (cue 0 0)))))
    (ui/wait-for! #(some (fn [i] (= "   Right" (ui/on-fx-thread (fn [] (.getText ^MenuItem i)))))
                         (row-target-items "Circle")))
    (let [item (some (fn [i] (when (= "   Right" (ui/on-fx-thread (fn [] (.getText ^MenuItem i)))) i))
                     (row-target-items "Circle"))]
      (ui/on-fx-thread #(.fire ^MenuItem item)))
    (ui/wait-for! #(= :auto/right (:target (second (:items (cue 0 0))))))
    (is (nil? (:target (first (:items (cue 0 0))))) "the square, moved before it, as it was")
    (ui/wait-for! #(some #{"Circle [Right]"} (ui/texts ".chain-item-name")))))

(deftest a-target-choice-behind-a-reorder-sets-its-own-item-test
  (fixtures/open-cue-editor! 0 0)
  (events/dispatch! {:event/type :cue-chain/add-preset :col 0 :row 0 :item-id :square})
  (ui/wait-for! #(= 2 (count (:items (cue 0 0)))))
  (let [[circle square] (:items (cue 0 0))
        item (some (fn [i] (when (= "   Right" (ui/on-fx-thread (fn [] (.getText ^MenuItem i)))) i))
                   (row-target-items "Circle"))]
    (is (some? item) "Circle's Target menu offers Right")
    (ui/on-fx-thread #(do (events/dispatch! {:event/type :list/perform-drop :component-id [:cue-chain 0 0]
                                             :dragging-ids #{(:id square)} :target-id (:id circle) :drop-position :before
                                             :items-path [:chains :cue-chains (tg/cid 0 0) :items]
                                             :on-change-event :chain/set-items
                                             :on-change-params {:domain :cue-chains :entity-key (tg/cid 0 0)}})
                          (.fire ^MenuItem item)))
    (ui/wait-for! #(= (mapv :id [square circle]) (mapv :id (:items (cue 0 0)))))
    (is (events/flush!))
    (is (= [[(:id square) nil] [(:id circle) :auto/right]] (mapv (juxt :id :target) (:items (cue 0 0))))
        "the circle has it, now second; the square nothing")))

(def ^:private timeline-cue
  {:editor-type :timeline
   :tracks [{:id :beat :type :group :name "Beat" :target :auto/center :collapsed? false
             :items [{:id :kick :type :track :name "Kick" :color "#E91E63"}]}
            {:id :lead :type :track :name "Lead" :color "#2196F3"}]
   :items [{:type :preset :id :c1 :preset-id :circle :params {} :effects [] :enabled? true
            :track-id :kick :timeline/start 0.0 :timeline/duration 4.0}
           {:type :preset :id :c2 :preset-id :wave :params {} :effects [] :enabled? true
            :track-id :lead :timeline/start 0.0 :timeline/duration 4.0}]})

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-0000000000a1")

(defn- show [] (get-in (state/get-raw-state) (shows/show-path show-id)))

(defn- track-target [id]
  (:target (some #(when (= id (:id %)) %) (tree-seq map? :items {:items (:tracks (show))}))))

(defn- clip-target [id]
  (:target (some #(when (= id (:id %)) %) (:items (show)))))

(defn- open-timeline!
  []
  (show-editor/open-show! show-id timeline-cue)
  (ui/wait-for! #(some? (ui/query "#timeline-track-target-2"))))

(defn- header-target-menu
  [idx]
  (let [^Control row (ui/query (str "#timeline-track-header-" idx))]
    (ui/on-fx-thread #(some (fn [i] (when (and (instance? Menu i) (= "Target" (.getText ^Menu i))) i))
                            (some-> row .getContextMenu .getItems)))))

(deftest timeline-chip-and-inspector-set-targets-test
  (open-timeline!)
  (testing "the header's chips, compact: the folder's own, the track in it inheriting it, a track with nothing"
    (ui/assert-text! "#timeline-track-target-0" "Center")
    (ui/assert-text! "#timeline-track-target-1" "(Center)")
    (ui/assert-text! "#timeline-track-target-2" "(All)"))
  (testing "a header chip sets the track's target"
    (ui/pick-menu-item! (ui/query "#timeline-track-target-2") "Right")
    (ui/wait-for! #(= :auto/right (track-target :lead)))
    (ui/assert-text! "#timeline-track-target-2" "Right"))
  (testing "the row's menu: Target ▸, the same menu"
    (let [menu (header-target-menu 2)]
      (is (some? menu) "a Target submenu")
      (when menu
        (let [inherit (ui/on-fx-thread #(first (.getItems ^Menu menu)))]
          (is (= "   Inherit (All)" (ui/on-fx-thread #(.getText ^MenuItem inherit))))
          (ui/on-fx-thread #(.fire ^MenuItem inherit))
          (ui/wait-for! #(nil? (track-target :lead)))
          (ui/assert-text! "#timeline-track-target-2" "(All)")))))
  (testing "the inspector: a track inherits its folder's"
    (events/dispatch! {:event/type :timeline/select-track :show-id show-id :track-id :kick})
    (ui/wait-for! #(= "TRACK PROPERTIES" (ui/node-text "#timeline-inspector-title")))
    (ui/wait-for! #(some? (ui/query "#target-chip-track")))
    (ui/assert-text! "#target-chip-track" "(Center)")
    (ui/assert-text! "#target-from-track" "from folder Beat")
    (ui/pick-menu-item! (ui/query "#target-chip-track") "Left")
    (ui/wait-for! #(= :auto/left (track-target :kick)))
    (ui/assert-text! "#target-chip-track" "Left")
    (ui/assert-text! "#timeline-track-target-1" "Left")
    (is (= "Change Track Target" (history/undo-label (:history (state/get-raw-state))))))
  (testing "the inspector: a clip inherits its track's"
    (events/dispatch! {:event/type :timeline/select-items :show-id show-id :ids #{:c1} :mode :replace})
    (ui/wait-for! #(= "CLIP" (ui/node-text "#timeline-inspector-title")))
    (ui/wait-for! #(some? (ui/query "#target-chip-clip")))
    (ui/assert-text! "#target-chip-clip" "(Left)")
    (ui/assert-text! "#target-from-clip" "from track Kick")
    (ui/pick-menu-item! (ui/query "#target-chip-clip") "Graphics")
    (ui/wait-for! #(= :graphics (clip-target :c1)))
    (ui/assert-text! "#target-chip-clip" "Graphics")
    (is (= "Change Clip Target" (history/undo-label (:history (state/get-raw-state)))))))

(defn- cell-tooltip
  [col row]
  (ui/on-fx-thread #(let [parent (some-> ^javafx.scene.Node (ui/query (format "#grid-cell-%d-%d" col row)) .getParent)]
                      (when (instance? Control parent)
                        (some-> ^Control parent .getTooltip .getText)))))

(defn- has-class? [selector cls]
  (ui/on-fx-thread #(boolean (some-> ^javafx.scene.Node (ui/query selector) .getStyleClass (.contains cls)))))

(deftest grid-badge-and-column-target-test
  (events/write-state! #(-> %
                            (tg/assoc-cue-in [0 0] [:items 0 :target] :auto/left)
                            (tg/with-cue [1 0] {:items [{:type :preset :id :b1 :preset-id :wave
                                                                            :params {} :effects []}]})))
  (testing "a cue's badge, top right, and its line in the cell's tooltip"
    (ui/wait-for! #(some? (ui/query "#grid-cell-badge-0-0")))
    (is (= ["L"] (ui/texts "#grid-cell-badge-0-0 .label")))
    (is (not (has-class? "#grid-cell-badge-0-0" "grid-cell-target-badge-inherited")))
    (is (= "Left" (cell-tooltip 0 0)))
    (is (nil? (ui/query "#grid-cell-badge-1-0")) "All: no badge"))
  (testing "a column's number sets its default"
    (ui/assert-text! "#grid-column-number-1" "2")
    (is (= "Column 2: no default (cues use the show default: All)" (ui/tooltip-text "#grid-column-number-1")))
    (ui/pick-menu-item! (ui/query "#grid-column-number-1") "Right")
    (ui/wait-for! #(= :auto/right (get-in (state/get-raw-state) [:grid :column-targets 1])))
    (ui/assert-text! "#grid-column-number-1" "2 · R")
    (is (= "Column 2: cues here without a target of their own use Right" (ui/tooltip-text "#grid-column-number-1")))
    (is (= "Change Column Target" (history/undo-label (:history (state/get-raw-state))))))
  (testing "the cue there inherits it: its badge is dim, and its tooltip says from where"
    (ui/wait-for! #(some? (ui/query "#grid-cell-badge-1-0")))
    (is (= ["R"] (ui/texts "#grid-cell-badge-1-0 .label")))
    (is (has-class? "#grid-cell-badge-1-0" "grid-cell-target-badge-inherited"))
    (is (= "Right · from column 2" (cell-tooltip 1 0))))
  (testing "another group"
    (ui/pick-menu-item! (ui/query "#grid-column-number-1") "Left")
    (ui/wait-for! #(= :auto/left (get-in (state/get-raw-state) [:grid :column-targets 1])))
    (ui/assert-text! "#grid-column-number-1" "2 · L")
    (ui/wait-for! #(= ["L"] (ui/texts "#grid-cell-badge-1-0 .label")))
    (is (= "Left · from column 2" (cell-tooltip 1 0))))
  (testing "Inherit takes it away"
    (ui/pick-menu-item! (ui/query "#grid-column-number-1") "Inherit (All)")
    (ui/wait-for! #(not (contains? (get-in (state/get-raw-state) [:grid :column-targets]) 1)))
    (ui/assert-text! "#grid-column-number-1" "2")
    (ui/wait-for! #(nil? (ui/query "#grid-cell-badge-1-0")))))

(defn- box-ticked [selector text]
  (when-let [^CheckBox box (get (combine-boxes selector) text)]
    (ui/on-fx-thread #(.isSelected box))))

(deftest locked-combine-shows-applied-targets-test
  (let [undo-depth #(count (get-in (state/get-raw-state) [:history :undo-stack]))]
    (fixtures/open-cue-editor! 0 0)
    (tick! "#target-chip-item" "Left")
    (ui/wait-for! #(= :auto/left (item-target)))
    (ui/wait-for! #(true? (box-ticked "#target-chip-item" "Left")))
    (show-lock/lock! true)
    (let [depth (undo-depth)]
      (testing "Combine, open: a second ref refused isn't left ticked"
        (let [^MenuButton chip (ui/query "#target-chip-item")
              ^Menu combine (ui/on-fx-thread #(some (fn [i] (when (and (instance? Menu i) (= "Combine" (.getText ^Menu i))) i))
                                                     (.getItems chip)))
              box (fn [text] (some (fn [^CustomMenuItem i] (let [^CheckBox b (.getContent i)] (when (= text (.getText b)) b)))
                                   (.getItems combine)))
              ^CheckBox a (ui/on-fx-thread #(box "Left"))
              ^CheckBox b (ui/on-fx-thread #(box "Right"))]
          (ui/on-fx-thread #(do (.show chip) (.show combine)))
          (ui/wait-for! #(ui/on-fx-thread (fn [] (.isShowing combine))))
          (show-lock/attempt! :cue-chain/set-item-target #(do (ui/on-fx-thread (fn [] (.fire b))) (ui/sync-fx!)))
          (is (= :auto/left (item-target)))
          (ui/wait-for! #(false? (ui/on-fx-thread (fn [] (.isSelected b)))))
          (is (true? (ui/on-fx-thread #(.isSelected a))))
          (is (ui/on-fx-thread #(.isShowing combine)) "still open")
          (ui/on-fx-thread #(.hide chip))
          (ui/sync-fx!))
        (events/dispatch! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
        (ui/wait-for! #(nil? (ui/query "#target-chip-item"))))
      (is (= depth (undo-depth)) "no undo step"))))

(deftest show-default-chip-on-the-zones-tab-test
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :zones})
  (ui/wait-for! #(ui/visible? "#target-chip-show"))
  (ui/assert-text! "#target-chip-show" "All")
  (ui/pick-menu-item! (ui/query "#target-chip-show") "Left")
  (ui/wait-for! #(= :auto/left (get-in (state/get-raw-state) [:config :default-target])))
  (ui/assert-text! "#target-chip-show" "Left")
  (is (= "Change Show Target" (history/undo-label (:history (state/get-raw-state))))))
