(ns laser-show.ui-test.cue-chain-list-test
  "The grouped list through the cue chain editor: selection, grouping, drag and drop;
   its keys, clicks and drops go to the list it shows now; its rows follow their items,
   another cell's edit renders nothing in it, and a grouped preset's effect, clicked,
   opens its editor."
  (:require [cljfx.lifecycle :as lifecycle]
            [clojure.core.cache :as cache]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.chains :as chains]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.presets :as presets]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.list-dnd :as list-dnd])
  (:import [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control Control Labeled]
           [javafx.scene.input ClipboardContent ContextMenuEvent KeyCode MouseButton MouseEvent TransferMode]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- open-cue-chain-editor!
  []
  (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some (fn [title]
                         (and title (.startsWith ^String title "Cue Chain Editor")))
                       (ui/window-titles)))
  (ui/assert-visible! ".chain-item"))

(defn- add-cue-chain-items!
  [item-ids]
  (doseq [item-id item-ids]
    (events/dispatch! {:event/type :cue-chain/add-preset
                       :col 0 :row 0
                       :item-id item-id}))
  (ui/wait-for! #(= (+ 1 (count item-ids))
                    (count (ui/query-all ".chain-item")))))

(defn- cue-list-rows [] (ui/query-all "#list-editor-cue-chain-0-0 .chain-item"))

(defn- selected-rows
  []
  (let [rows (cue-list-rows)]
    (set (keep-indexed (fn [i ^javafx.scene.Node row]
                         (when (ui/on-fx-thread #(.contains (.getStyleClass row) "chain-item-selected")) i))
                       rows))))

(defn- right-click-row!
  [^Node row]
  (ui/on-fx-thread
   #(let [bounds (.getBoundsInLocal row)
          screen (.localToScreen row bounds)
          x (/ (.getWidth bounds) 2)
          y (/ (.getHeight bounds) 2)]
      (Event/fireEvent row (MouseEvent. MouseEvent/MOUSE_CLICKED x y (+ (.getMinX screen) x) (+ (.getMinY screen) y)
                                        MouseButton/SECONDARY 1
                                        false false false false false false false
                                        false false true nil))))
  (ui/sync-fx!))

(deftest ^:os-specific grouped-list-right-click-keeps-multi-selection
  (let [robot (ui/robot)
        component-id [:cue-chain 0 0]
        selection #(get-in (state/get-raw-state) [:list-ui component-id :selected-ids])]
    (open-cue-chain-editor!)
    (add-cue-chain-items! [:square :triangle])
    (let [[a b c] (mapv :id (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items)))]
      (ui/click-node! robot (nth (cue-list-rows) 0))
      (ui/modifier-click-node! robot (nth (cue-list-rows) 1) javafx.scene.input.KeyCode/SHORTCUT)
      (ui/wait-for! #(= #{a b} (selection)))
      (testing "a right-click on a selected row keeps the selection"
        (right-click-row! (nth (cue-list-rows) 1))
        (is (events/flush!))
        (is (= #{a b} (selection)))
        (ui/wait-for! #(= #{0 1} (selected-rows)))
        (is (= #{0 1} (selected-rows))))
      (testing "on an unselected row it selects that row alone, by the selection when the click is handled"
        (right-click-row! (nth (cue-list-rows) 2))
        (ui/wait-for! #(= #{c} (selection)))
        (ui/wait-for! #(= #{2} (selected-rows)))
        (is (= #{2} (selected-rows)))))))

(deftest ^:os-specific grouped-list-can-group-collapse-and-delete-selection
  (let [robot (ui/robot)]
    (open-cue-chain-editor!)
    (add-cue-chain-items! [:square :triangle])
    (ui/click-node! robot (nth (ui/query-all ".chain-item") 0))
    (ui/modifier-click-node! robot (nth (ui/query-all ".chain-item") 1) javafx.scene.input.KeyCode/SHIFT)
    (ui/wait-for! #(= 2 (count (get-in (state/get-raw-state)
                                        [:list-ui [:cue-chain 0 0] :selected-ids]))))
    (ui/click! robot "#list-editor-cue-chain-0-0 #chain-group-selection")
    (is (ui/wait-for! #(ui/enabled? "#list-editor-cue-chain-0-0 #chain-delete-selection")))))

(defn- in-list [selector] (str "#list-editor-cue-chain-0-0 " selector))

(defn- tooltip-of [selector]
  (ui/on-fx-thread #(some-> ^Control (first (ui/query-all (in-list selector))) .getTooltip .getText)))

(defn- text-of [selector]
  (ui/on-fx-thread #(.getText ^Labeled (first (ui/query-all (in-list selector))))))

(deftest ^:os-specific list-buttons-say-what-they-do-test
  (let [robot (ui/robot)
        mac? (str/includes? (str/lower-case (System/getProperty "os.name")) "mac")
        key (fn [k] (if mac? (str "⌘" k) (str "Ctrl+" k)))]
    (open-cue-chain-editor!)
    (testing "the toolbar's buttons: Delete in full, and a tooltip each with its shortcut"
      (is (= "Delete" (text-of "#chain-delete-selection")))
      (let [^Control delete (first (ui/query-all (in-list "#chain-delete-selection")))]
        (ui/wait-for! #(ui/on-fx-thread (fn [] (pos? (.getWidth delete)))))
        (is (ui/on-fx-thread #(<= (.prefWidth delete -1) (+ 0.5 (.getWidth delete))))
            "as wide as its text needs: not cut to \"Del…\""))
      (is (= {"#chain-new-group" "New empty group"
              "#chain-group-selection" (str "Group the selected items (" (key "G") ")")
              "#chain-copy-selection" (str "Copy the selected items (" (key "C") ")")
              "#chain-cut-selection" (str "Cut the selected items (" (key "X") ")")
              "#chain-paste-items" (str "Paste after the selection (" (key "V") ")")
              "#chain-delete-selection" "Delete the selected items (Delete)"}
             (into {} (map (juxt identity tooltip-of))
                   ["#chain-new-group" "#chain-group-selection" "#chain-copy-selection"
                    "#chain-cut-selection" "#chain-paste-items" "#chain-delete-selection"]))))
    (testing "the hint names this platform's keys"
      (is (= (str (key "Click") " multi-select • Drag to reorder • " (key "G") " group")
             (text-of ".chain-hint-text"))))
    (testing "a group's two icon buttons"
      (ui/click! robot (in-list "#chain-new-group"))
      (ui/wait-for! #(seq (ui/query-all (in-list ".group-ungroup-btn"))))
      (is (= "Ungroup: keep the items, lose the group" (tooltip-of ".group-ungroup-btn")))
      (is (= "Collapse" (tooltip-of ".group-collapse-btn")))
      (ui/click-node! robot (first (ui/query-all (in-list ".group-collapse-btn"))))
      (ui/wait-for! #(= "Expand" (tooltip-of ".group-collapse-btn"))))))

(defn- cue-items [] (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items)))
(defn- selected-ids [] (get-in (state/get-raw-state) [:list-ui [:cue-chain 0 0] :selected-ids]))

(defn- focus-owner
  [selector]
  (let [^javafx.scene.Node n (ui/query selector)]
    (ui/on-fx-thread #(some-> n .getScene .getFocusOwner))))

(defn- three-items-second-selected!
  [robot]
  (open-cue-chain-editor!)
  (add-cue-chain-items! [:square :triangle])
  (ui/click-node! robot (nth (ui/query-all ".chain-item") 1))
  (ui/wait-for! #(= #{(:id (second (cue-items)))} (selected-ids))))

(deftest ^:os-specific delete-after-clicking-a-row-still-works-test
  (let [robot (ui/robot)]
    (three-items-second-selected! robot)
    (is (= "list-editor-cue-chain-0-0"
           (ui/on-fx-thread #(.getId ^javafx.scene.Node (focus-owner ".chain-item"))))
        "the click gives the list the focus")
    (ui/press! robot KeyCode/SHORTCUT KeyCode/A)
    (ui/wait-for! #(= 3 (count (selected-ids))))
    (ui/press! robot KeyCode/DELETE)
    (ui/wait-for! #(empty? (cue-items)))))

(deftest delete-after-focus-moves-to-a-toolbar-button-test
  (let [robot (ui/robot)
        [first-item _ third-item] (do (three-items-second-selected! robot) (cue-items))]
    (ui/focus! robot (in-list "#chain-new-group"))
    (ui/wait-for! #(= "chain-new-group" (ui/on-fx-thread (fn [] (.getId ^javafx.scene.Node (focus-owner ".chain-item"))))))
    (ui/press! robot KeyCode/DELETE)
    (ui/wait-for! #(= [(:id first-item) (:id third-item)] (mapv :id (cue-items))))
    (testing "and Escape clears the selection from there too"
      (ui/click-node! robot (first (ui/query-all ".chain-item")))
      (ui/wait-for! #(seq (selected-ids)))
      (ui/focus! robot (in-list "#chain-delete-selection"))
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! #(empty? (selected-ids)))
      (is (= 2 (count (cue-items)))))))

(deftest ^:os-specific select-all-after-clicking-a-row-checkbox-test
  (let [robot (ui/robot)
        enabled #(mapv (fn [i] (:enabled? i true)) (cue-items))]
    (three-items-second-selected! robot)
    (testing "a click on a row's On box turns the item off"
      (ui/click-node! robot (first (ui/query-all (in-list ".chain-item .check-box"))))
      (ui/wait-for! #(= [false true true] (enabled))))
    (ui/on-fx-thread #(.requestFocus ^javafx.scene.Node (first (ui/query-all (in-list ".chain-item .check-box")))))
    (ui/wait-for! #(instance? javafx.scene.control.CheckBox (focus-owner ".chain-item")))
    (ui/press! robot KeyCode/SHORTCUT KeyCode/A)
    (ui/wait-for! #(= 3 (count (selected-ids))))
    (is (= [false true true] (enabled)) "the keys didn't touch the box")))

(deftest ^:os-specific list-shortcuts-do-not-act-while-renaming-test
  (let [robot (ui/robot)
        rename-field (in-list ".list-item-name-input")]
    (three-items-second-selected! robot)
    (events/dispatch! {:event/type :list/start-rename :component-id [:cue-chain 0 0]
                       :item-id (:id (second (cue-items)))})
    (ui/wait-for! #(some? (ui/query rename-field)))
    (ui/wait-for! #(instance? javafx.scene.control.TextField (focus-owner ".chain-item")))
    (let [before (cue-items)
          selection (selected-ids)]
      (ui/on-fx-thread #(doto ^javafx.scene.control.TextField (ui/query rename-field)
                          (.setText "Beams")
                          (.positionCaret 5)))
      (ui/press! robot KeyCode/BACK_SPACE)
      (ui/wait-for! #(= "Beam" (ui/node-text rename-field)))
      (ui/press! robot KeyCode/SHORTCUT KeyCode/A)
      (ui/press! robot KeyCode/DELETE)
      (ui/wait-for! #(= "" (ui/node-text rename-field)))
      (testing "the field edited its text; the list did nothing"
        (is (= before (cue-items)))
        (is (= selection (selected-ids)))))))

(defn- row-menu-showing?
  [^Node row]
  (ui/on-fx-thread #(boolean (some-> ^Control (.getParent row) .getContextMenu .isShowing))))

(defn- close-menu!
  [robot row]
  (ui/press! robot KeyCode/ESCAPE)
  (ui/wait-for! #(not (row-menu-showing? row))))

(defn- fire-at-row!
  [^Node row button ctrl? steps]
  (doseq [step steps]
    (ui/on-fx-thread
     #(let [bounds (.getBoundsInLocal row)
            screen (.localToScreen row bounds)
            x (/ (.getWidth bounds) 2)
            y (/ (.getHeight bounds) 2)
            sx (+ (.getMinX screen) x)
            sy (+ (.getMinY screen) y)
            down? (= :press step)]
        (Event/fireEvent row
                         (if (= :menu step)
                           (ContextMenuEvent. ContextMenuEvent/CONTEXT_MENU_REQUESTED x y sx sy false nil)
                           (MouseEvent. ({:press MouseEvent/MOUSE_PRESSED
                                          :release MouseEvent/MOUSE_RELEASED
                                          :click MouseEvent/MOUSE_CLICKED} step)
                                        x y sx sy button 1
                                        false ctrl? false false
                                        (and down? (= MouseButton/PRIMARY button)) false
                                        (and down? (= MouseButton/SECONDARY button))
                                        false false true nil)))))
    (ui/sync-fx!)))

(deftest ^:os-specific a-right-click-selects-its-row-before-the-menu-test
  (let [robot (ui/robot)
        component-id [:cue-chain 0 0]
        selection #(get-in (state/get-raw-state) [:list-ui component-id :selected-ids])
        ids #(mapv :id (cue-items))]
    (open-cue-chain-editor!)
    (add-cue-chain-items! [:square :triangle :star])
    (let [[a b c d] (ids)]
      (testing "with A selected, a right-click on B selects B alone as its menu opens"
        (ui/click-node! robot (nth (cue-list-rows) 0))
        (ui/wait-for! #(= #{a} (selection)))
        (let [row (nth (cue-list-rows) 1)]
          (ui/right-click-node! robot row)
          (is (row-menu-showing? row) "its menu opened")
          (ui/wait-for! #(= #{b} (selection)))
          (ui/wait-for! #(= #{1} (selected-rows)))
          (close-menu! robot row)))
      (testing "Delete then deletes B alone"
        (ui/press! robot KeyCode/DELETE)
        (ui/wait-for! #(not= 4 (count (ids))))
        (is (= [a c d] (ids))))
      (testing "a right-click within a multi-selection keeps it"
        (ui/click-node! robot (nth (cue-list-rows) 0))
        (ui/modifier-click-node! robot (nth (cue-list-rows) 1) KeyCode/SHORTCUT)
        (ui/wait-for! #(= #{a c} (selection)))
        (let [row (nth (cue-list-rows) 1)]
          (ui/right-click-node! robot row)
          (is (row-menu-showing? row))
          (is (events/flush!))
          (is (= #{a c} (selection)))
          (close-menu! robot row))
        (ui/press! robot KeyCode/DELETE)
        (ui/wait-for! #(not= 3 (count (ids))))
        (is (= [d] (ids)))))))

(deftest ^:os-specific a-right-click-selects-its-row-in-each-platforms-order-test
  (let [robot (ui/robot)
        component-id [:cue-chain 0 0]
        selection #(get-in (state/get-raw-state) [:list-ui component-id :selected-ids])]
    (open-cue-chain-editor!)
    (add-cue-chain-items! [:square :triangle])
    (let [[a b c] (mapv :id (cue-items))]
      (doseq [[label button ctrl? steps] [["the menu on the press" MouseButton/SECONDARY false [:press :menu :release :click]]
                                          ["the menu after the click" MouseButton/SECONDARY false [:press :release :click :menu]]
                                          ["Control-click" MouseButton/PRIMARY true [:press :menu :release :click]]]]
        (testing label
          (testing "on an unselected row"
            (ui/click-node! robot (nth (cue-list-rows) 0))
            (ui/wait-for! #(= #{a} (selection)))
            (let [row (nth (cue-list-rows) 1)]
              (fire-at-row! row button ctrl? steps)
              (is (row-menu-showing? row))
              (is (events/flush!))
              (is (= #{b} (selection)))
              (close-menu! robot row)))
          (testing "within a multi-selection"
            (ui/modifier-click-node! robot (nth (cue-list-rows) 2) KeyCode/SHORTCUT)
            (ui/wait-for! #(= #{b c} (selection)))
            (let [row (nth (cue-list-rows) 2)]
              (fire-at-row! row button ctrl? steps)
              (is (row-menu-showing? row))
              (is (events/flush!))
              (is (= #{b c} (selection)))
              (close-menu! robot row))))))))

(defn- effect [effect-id] {:id (random-uuid) :effect-id effect-id :enabled? true :params {}})

(defn- effect-cells!
  [cells]
  (events/write-state! (fn [s] (reduce-kv #(tg/with-fx %1 %2 {:items %3}) s cells))))

(defn- cell-effects [col row] (:items (tg/fx-at (state/get-raw-state) [col row])))

(defn- list-selection [component-id] (get-in (state/get-raw-state) [:list-ui component-id :selected-ids]))

(defn- effects-list [col row] (str "#list-editor-effect-chain-" col "-" row))

(defn- show-effects-cell!
  [col row]
  (events/dispatch! {:event/type :effect-chain/open-editor :col col :row row})
  (ui/wait-for! #(some? (ui/query (effects-list col row))))
  (ui/query (effects-list col row)))

(deftest delete-acts-on-the-cell-the-editor-shows-test
  (let [robot (ui/robot)
        counts #(mapv (fn [col] (count (cell-effects col 0))) [0 1])]
    (effect-cells! {[0 0] [(effect :scale)] [1 0] [(effect :scale)]})
    (let [a (show-effects-cell! 0 0)
          b (show-effects-cell! 1 0)]
      (is (identical? a b) "the window shows B in the list that showed A")
      (ui/wait-for! #(seq (list-selection [:effect-chain 1 0])))
      (is (seq (list-selection [:effect-chain 0 0])))
      (ui/focus! robot (effects-list 1 0))
      (ui/press! robot KeyCode/DELETE)
      (ui/wait-for! #(not= [1 1] (counts)))
      (is (= [1 0] (counts)) "B's item went, A's stayed"))))

(def ^:private caches
  [["the app's cache" state/cache-factory]
   ["a cache that keeps every render" cache/basic-cache-factory]])

(deftest list-keys-work-after-the-editor-reopens-test
  (doseq [[label factory] caches]
    (testing label
      (with-redefs [state/cache-factory factory]
        (app/start-test!))
      (ui/sync-fx!)
      (let [robot (ui/robot)]
        (effect-cells! {[0 0] [(effect :scale)]})
        (show-effects-cell! 0 0)
        (ui/wait-for! #(seq (list-selection [:effect-chain 0 0])))
        (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
        (ui/wait-for! #(nil? (ui/query (effects-list 0 0))))
        (show-effects-cell! 0 0)
        (ui/focus! robot (effects-list 0 0))
        (ui/press! robot KeyCode/DELETE)
        (ui/wait-for! #(empty? (cell-effects 0 0)))
        (is (empty? (cell-effects 0 0)))))))

(deftest ^:os-specific select-all-and-ranges-act-on-the-cell-the-editor-shows-test
  (let [robot (ui/robot)
        b [(effect :scale) (effect :intensity) (effect :rotation)]
        b-ids (set (map :id b))]
    (effect-cells! {[0 0] [(effect :scale) (effect :intensity)] [1 0] b})
    (show-effects-cell! 0 0)
    (show-effects-cell! 1 0)
    (ui/focus! robot (effects-list 1 0))
    (testing "Ctrl+A selects all of B's items"
      (ui/press! robot KeyCode/SHORTCUT KeyCode/A)
      (ui/wait-for! #(= b-ids (list-selection [:effect-chain 1 0])))
      (is (empty? (list-selection [:effect-chain 0 0])) "and none of A's"))
    (testing "Escape clears B's selection"
      (ui/press! robot KeyCode/ESCAPE)
      (ui/wait-for! #(empty? (list-selection [:effect-chain 1 0]))))
    (testing "a Shift-click range is in B"
      (let [rows (ui/query-all (str (effects-list 1 0) " .chain-item"))]
        (ui/click-node! robot (first rows))
        (ui/modifier-click-node! robot (nth rows 2) KeyCode/SHIFT)
        (ui/wait-for! #(= b-ids (list-selection [:effect-chain 1 0])))
        (is (empty? (list-selection [:effect-chain 0 0])))))))

(def ^:private item-effects-list "#list-editor-item-effects-0-0")

(defn- item-effect-rows [] (ui/query-all (str item-effects-list " .chain-item")))

(defn- preset-effects
  [idx]
  (mapv :id (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items idx :effects))))

(defn- select-cue-item! [item]
  (events/dispatch! {:event/type :list/select-item :component-id [:cue-chain 0 0]
                     :item-id (:id item) :mode :single}))

(defn- start-effect-drag!
  [effect idx]
  (events/dispatch! {:event/type :list/start-drag :component-id [:item-effects 0 0]
                     :item-id (:id effect)
                     :items-path [:chains :cue-chains (tg/cid 0 0) :items idx :effects]})
  (ui/wait-for! #(seq (get-in (state/get-raw-state) [:list-ui [:item-effects 0 0] :dragging-ids]))))

(defn- drag-content [component-id item] (list-dnd/drag-content component-id (:id item)))

(deftest ^:os-specific item-effects-background-drop-lands-in-the-selected-preset-test
  (let [[f1 f2] [(effect :scale) (effect :intensity)]
        [g1 g2 g3] [(effect :rotation) (effect :translate) (effect :hue-shift)]
        p0 (cue-chains/create-preset-instance :star)
        p1 (cue-chains/create-preset-instance :circle {:effects [f1 f2]})
        p2 (cue-chains/create-preset-instance :square {:effects [g1 g2 g3]})
        background #(ui/query (str item-effects-list " .scroll-pane-base"))]
    (events/write-state! tg/assoc-cue-in [0 0] [:items] [p0 p1 p2])
    (open-cue-chain-editor!)
    (select-cue-item! p0)
    (ui/wait-for! #(some? (ui/query (str item-effects-list " .chain-empty-text"))))
    (select-cue-item! p1)
    (ui/wait-for! #(= 2 (count (item-effect-rows))))
    (let [pane (background)]
      (select-cue-item! p2)
      (ui/wait-for! #(= 3 (count (item-effect-rows))))
      (is (identical? pane (background)) "the same list shows the second preset's effects")
      (start-effect-drag! g1 2)
      (is (:completed? (ui/fire-drop! pane (drag-content [:item-effects 0 0] g1) 20 5 :mode TransferMode/MOVE)))
      (ui/wait-for! #(= (mapv :id [g2 g3 g1]) (preset-effects 2)))
      (is (= (mapv :id [f1 f2]) (preset-effects 1)) "the first preset's are as they were"))))

(deftest ^:os-specific item-effect-rows-follow-their-preset-when-it-moves-test
  (let [[f1 f2 f3] [(effect :scale) (effect :intensity) (effect :rotation)]
        p1 (cue-chains/create-preset-instance :circle {:effects [f1 f2 f3]})
        p2 (cue-chains/create-preset-instance :square {:effects [(effect :translate)]})
        first-cue-item #(ui/node-text "#list-editor-cue-chain-0-0 .chain-item-name")]
    (events/write-state! tg/assoc-cue-in [0 0] [:items] [p1 p2])
    (open-cue-chain-editor!)
    (select-cue-item! p1)
    (ui/wait-for! #(= 3 (count (item-effect-rows))))
    (let [rows (item-effect-rows)]
      (events/write-state! tg/assoc-cue-in [0 0] [:items] [p2 p1])
      (ui/wait-for! #(str/starts-with? (first-cue-item) (:name (presets/presets-by-id :square))))
      (is (= rows (item-effect-rows)) "the same rows show the preset's effects")
      (start-effect-drag! f1 1)
      (let [^javafx.scene.Node target (nth rows 2)
            h (ui/on-fx-thread #(.getHeight (.getBoundsInLocal target)))]
        (is (:completed? (ui/fire-drop! target (drag-content [:item-effects 0 0] f1) 20 (- h 2) :mode TransferMode/MOVE))))
      (ui/wait-for! #(= (mapv :id [f2 f3 f1]) (preset-effects 1)))
      (is (= 1 (count (preset-effects 0))) "the other preset's are as they were"))))

(defn- effect-rows
  []
  (into {} (map (fn [^Node n]
                  [(ui/on-fx-thread #(some-> ^Labeled (.lookup n ".chain-item-name") .getText)) n]))
        (ui/query-all (str (effects-list 0 0) " .chain-item"))))

(defn- shown-names
  []
  (mapv #(ui/on-fx-thread (fn [] (some-> ^Labeled (.lookup ^Node % ".chain-item-name") .getText)))
        (ui/query-all (str (effects-list 0 0) " .chain-item"))))

(defn- cell-ids [] (mapv :id (cell-effects 0 0)))

(deftest ^:os-specific rows-keep-their-items-through-a-reorder-and-an-insert-test
  (let [robot (ui/robot)
        [a b c] [(effect :scale) (effect :intensity) (effect :rotation)]]
    (effect-cells! {[0 0] [a b c]})
    (show-effects-cell! 0 0)
    (ui/wait-for! #(= ["Scale" "Intensity" "Rotation"] (shown-names)))
    (let [rows (effect-rows)]
      (testing "a drag of the last row before the first moves the rows"
        (events/dispatch! {:event/type :list/start-drag :component-id [:effect-chain 0 0] :item-id (:id c)
                           :items-path [:chains :effect-chains (tg/fid 0 0) :items]})
        (ui/wait-for! #(seq (get-in (state/get-raw-state) [:list-ui [:effect-chain 0 0] :dragging-ids])))
        (is (:completed? (ui/fire-drop! (rows "Scale") (drag-content [:effect-chain 0 0] c) 20 2 :mode TransferMode/MOVE)))
        (ui/wait-for! #(= (mapv :id [c a b]) (cell-ids)))
        (ui/wait-for! #(= ["Rotation" "Scale" "Intensity"] (shown-names)))
        (is (= rows (effect-rows)) "each item keeps its row's node"))
      (testing "a click on a moved row selects its item, and Delete deletes that one"
        (ui/click-node! robot (rows "Scale"))
        (ui/wait-for! #(= #{(:id a)} (list-selection [:effect-chain 0 0])))
        (ui/press! robot KeyCode/DELETE)
        (ui/wait-for! #(= (mapv :id [c b]) (cell-ids)))
        (ui/wait-for! #(= ["Rotation" "Intensity"] (shown-names))))
      (testing "Undo puts it back between the others, which keep their rows"
        (events/dispatch! {:event/type :edit/undo})
        (ui/wait-for! #(= (mapv :id [c a b]) (cell-ids)))
        (ui/wait-for! #(= ["Rotation" "Scale" "Intensity"] (shown-names)))
        (is (every? #(identical? (rows %) ((effect-rows) %)) ["Rotation" "Intensity"])))
      (testing "a double-click renames the row's own item"
        (.doubleClickOn ^org.testfx.api.FxRobot robot ^Node ((effect-rows) "Intensity")
                        (into-array MouseButton [MouseButton/PRIMARY]))
        (ui/wait-for! #(some? (ui/query (str (effects-list 0 0) " .list-item-name-input"))))
        (ui/wait-for! #(instance? javafx.scene.control.TextField (focus-owner (effects-list 0 0))))
        (ui/on-fx-thread #(.setText ^javafx.scene.control.TextField (ui/query (str (effects-list 0 0) " .list-item-name-input"))
                                    "Level"))
        (ui/press! robot KeyCode/ENTER)
        (ui/wait-for! #(= "Level" (:name (second (rest (cell-effects 0 0))))))
        (ui/wait-for! #(= ["Rotation" "Scale" "Level"] (shown-names))))
      (testing "a row's On box turns its own item off"
        (ui/click-node! robot (ui/on-fx-thread #(.lookup ^Node ((effect-rows) "Rotation") ".check-box")))
        (ui/wait-for! #(= [false true true] (mapv (fn [i] (:enabled? i true)) (cell-effects 0 0))))))))

(defn- e-start-list-drag!
  [^Node row]
  (with-redefs-fn {#'dd/open-dragboard! (fn [_ modes] (ui/test-dragboard {} modes))}
    #(ui/fire-drag-detected! row)))

(deftest ^:os-specific a-list-drag-whose-content-is-hidden-drops-in-its-own-list-test
  (let [[a b c] [(effect :scale) (effect :intensity) (effect :rotation)]
        hidden (doto (ClipboardContent.)
                 (.put (key (first (list-dnd/drag-content [:effect-chain 0 0] (:id c)))) nil))]
    (effect-cells! {[0 0] [a b c]})
    (show-effects-cell! 0 0)
    (ui/wait-for! #(= ["Scale" "Intensity" "Rotation"] (shown-names)))
    (let [rows (effect-rows)
          row (rows "Rotation")
          scene (ui/on-fx-thread #(.getScene ^Node row))
          kept? #(ui/on-fx-thread (fn [] (.containsKey (.getProperties scene) ::dd/active-drag)))
          marked? #(ui/on-fx-thread (fn [] (.contains (.getStyleClass ^Node row) "chain-item-dragging")))]
      (e-start-list-drag! row)
      (ui/wait-for! #(= #{(:id c)} (set (get-in (state/get-raw-state) [:list-ui [:effect-chain 0 0] :dragging-ids]))))
      (is (kept?) "the scene keeps the row's drag, for a drop that hides the content")
      (ui/wait-for! marked?)
      (testing "another row as its gesture source: no drag of this list's to read"
        (is (= {:accepted? false :completed? false}
               (ui/fire-drop! (rows "Scale") hidden 20 2 :mode TransferMode/MOVE :gesture-source (rows "Intensity")))))
      (testing "the row that started it: dropped before Scale"
        (is (:completed? (ui/fire-drop! (rows "Scale") hidden 20 2 :mode TransferMode/MOVE
                                        :gesture-source row)))
        (ui/wait-for! #(= (mapv :id [c a b]) (cell-ids))))
      (testing "its drag-done ends the drag (list-dnd's end-drag!): the scene keeps none, and the row isn't marked"
        (ui/fire-drag-done! row TransferMode/MOVE)
        (is (not (kept?)))
        (ui/wait-for! #(not (marked?)))
        (is (nil? (get-in (state/get-raw-state) [:list-ui [:effect-chain 0 0] :dragging-ids])))))))

(deftest a-reopened-list-keeps-its-rows-and-deletes-in-its-cell-test
  (doseq [[label factory] caches]
    (testing label
      (let [ran (atom [])
            call-context-fn @#'lifecycle/call-context-fn
            editor-body? (fn [t]
                           (let [n (.getName (class t))]
                             (or (str/starts-with? n "laser_show.views.components.list$")
                                 (str/starts-with? n "laser_show.views.dialogs.effect_chain_editor$"))))]
        (with-redefs-fn {#'lifecycle/call-context-fn (fn [context desc]
                                                       (swap! ran conj (:fx/type desc))
                                                       (call-context-fn context desc))
                         #'state/cache-factory factory}
          (fn []
            (app/start-test!)
            (ui/sync-fx!)
            (let [robot (ui/robot)
                  [a b] [(effect :scale) (effect :intensity)]]
              (effect-cells! {[0 0] [a b] [1 0] [(effect :rotation)] [2 0] [(effect :hue-shift)]})
              (show-effects-cell! 0 0)
              (show-effects-cell! 1 0)
              (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
              (ui/wait-for! #(nil? (ui/query (effects-list 1 0))))
              (show-effects-cell! 0 0)
              (ui/wait-for! #(= ["Scale" "Intensity"] (shown-names)))
              (testing "Delete after the editor showed [1 0] and reopened on [0 0]"
                (ui/click-node! robot ((effect-rows) "Scale"))
                (ui/wait-for! #(= #{(:id a)} (list-selection [:effect-chain 0 0])))
                (ui/press! robot KeyCode/DELETE)
                (ui/wait-for! #(= [(:id b)] (cell-ids)))
                (is (= 1 (count (cell-effects 1 0)))))
              (let [row ((effect-rows) "Intensity")]
                (reset! ran [])
                (events/dispatch! {:event/type :effects/toggle-cell :col 2 :row 0})
                (ui/wait-for! #(true? (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [2 0] :active?))))
                (ui/sync-fx!)
                (testing "another cell's edit: no body of the editor or its list runs, and the row keeps its node"
                  (is (= [] (filterv editor-body? @ran)))
                  (is (identical? row ((effect-rows) "Intensity"))))
                (testing "Delete still deletes in the cell it shows"
                  (ui/click-node! robot row)
                  (ui/wait-for! #(= #{(:id b)} (list-selection [:effect-chain 0 0])))
                  (ui/press! robot KeyCode/DELETE)
                  (ui/wait-for! #(empty? (cell-effects 0 0)))
                  (is (= 1 (count (cell-effects 1 0))) "[1 0] as it was"))))))))))

(defn- sr-row-rename!
  [robot]
  (let [rename-field (in-list ".list-item-name-input")]
    (three-items-second-selected! robot)
    (events/dispatch! {:event/type :list/start-rename :component-id [:cue-chain 0 0] :item-id (:id (second (cue-items)))})
    (ui/wait-for! #(some? (ui/query rename-field)))
    (ui/wait-for! #(instance? javafx.scene.control.TextField (focus-owner ".chain-item")))
    (ui/on-fx-thread #(.setText ^javafx.scene.control.TextField (ui/query rename-field) "Closer"))
    rename-field))

(defn- sr-second-name [] (:name (second (cue-items))))

(defn- sr-undo-count [] (count (get-in (state/get-raw-state) [:history :undo-stack])))

(deftest escape-keeps-a-rows-old-name-test
  (let [robot (ui/robot)
        rename-field (sr-row-rename! robot)
        before (sr-undo-count)]
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(nil? (ui/query rename-field)))
    (events/flush!)
    (is (nil? (sr-second-name)))
    (is (= before (sr-undo-count)))))

(deftest a-row-name-typed-then-clicked-away-is-kept-test
  (let [robot (ui/robot)
        rename-field (sr-row-rename! robot)
        before (sr-undo-count)]
    (ui/click-node! robot (ui/query "#cue-chain-close"))
    (ui/wait-for! #(= "Closer" (sr-second-name)))
    (ui/wait-for! #(nil? (ui/query rename-field)))
    (events/flush!)
    (is (= (inc before) (sr-undo-count)) "one undo step")))

(deftest a-renamed-row-shows-its-name-test
  (let [robot (ui/robot)
        rename-field (in-list ".list-item-name-input")
        row-names #(set (ui/texts (in-list ".chain-item-name")))
        rename! #(do (events/dispatch! {:event/type :list/start-rename :component-id [:cue-chain 0 0] :item-id (:id (second (cue-items)))})
                     (ui/wait-for! (fn [] (instance? javafx.scene.control.TextField (focus-owner ".chain-item")))))
        shown #(ui/on-fx-thread (fn [] (.getText ^javafx.scene.control.TextField (ui/query rename-field))))]
    (three-items-second-selected! robot)
    (ui/wait-for! #(contains? (row-names) "Square [All]"))
    (testing "the field starts with the item's own name, not where it goes, and Enter without typing changes nothing"
      (rename!)
      (is (= "Square" (shown)))
      (let [before (sr-undo-count)]
        (ui/press! robot KeyCode/ENTER)
        (ui/wait-for! #(nil? (ui/query rename-field)))
        (is (events/flush!))
        (is (nil? (sr-second-name)))
        (is (= before (sr-undo-count)))))
    (testing "a typed name shows on the row, and is what the field starts with next"
      (rename!)
      (ui/on-fx-thread #(.setText ^javafx.scene.control.TextField (ui/query rename-field) "Beam"))
      (ui/press! robot KeyCode/ENTER)
      (ui/wait-for! #(= "Beam" (sr-second-name)))
      (is (ui/wait-for! #(contains? (row-names) "Beam [All]")))
      (rename!)
      (is (= "Beam" (shown))))
    (testing "emptied, the row shows its preset's name again"
      (ui/on-fx-thread #(.setText ^javafx.scene.control.TextField (ui/query rename-field) ""))
      (ui/press! robot KeyCode/ENTER)
      (ui/wait-for! #(= "" (sr-second-name)))
      (is (ui/wait-for! #(contains? (row-names) "Square [All]"))))))

(deftest a-group-renamed-to-nothing-is-a-group-in-its-row-and-panel-test
  (let [robot (ui/robot)]
    (events/write-state! tg/assoc-cue-in [0 0] [:items]
                         [(assoc (chains/create-group [(cue-chains/create-preset-instance :circle)]) :name "")])
    (open-cue-chain-editor!)
    (ui/click-node! robot (ui/first-node (in-list ".group-header")))
    (is (ui/wait-for! #(some #{"Name: Group"} (ui/texts ".group-properties-label"))))
    (is (= ["Group [All]"] (ui/texts (in-list ".group-name-label"))))))

(deftest a-grouped-presets-keyframed-effect-opens-its-editor-test
  (let [robot (ui/robot)
        corners (fn [x] {:tl-x x :bl-x x :tl-y 0.0 :bl-y 0.0 :tr-x 0.5 :br-x 0.5 :tr-y 0.0 :br-y 0.0})
        pin {:id (random-uuid) :type :effect :effect-id :corner-pin :enabled? true :params (corners -0.75)
             :keyframe-modulator {:enabled? true :driver :time :period 16.0 :time-unit :beats :loop-mode :loop
                                  :edge-behavior :clamp :normalize? true
                                  :keyframes [{:position 0 :interpolation :linear :params (corners -0.75)}
                                              {:position 1.0 :interpolation :linear :params (corners -0.25)}]}}
        line (cue-chains/create-preset-instance :horizontal-line {:effects [pin]})]
    (events/write-state! tg/assoc-cue-in [0 0] [:items] [(chains/create-group [line])])
    (open-cue-chain-editor!)
    (ui/click-node! robot (first (cue-list-rows)))
    (ui/wait-for! #(= 1 (count (item-effect-rows))))
    (ui/click-node! robot (first (item-effect-rows)))
    (is (ui/wait-for! #(= "Selected: Keyframe 1 @ 0%" (ui/node-text ".keyframe-panel-actions .label-secondary")))
        "a keyframe saved at 0, as the shipped examples hold it, shows where it is")
    (is (ui/wait-for! #(= "TL: (-0.75, 0.00)" (ui/node-text ".visual-editor-coord-tl")))
        "and the corner pin's canvas shows that keyframe's corners")))
