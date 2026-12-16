(ns laser-show.ui-test.zone-patterns-test
  "Reroute: the Zone tab and an empty effects cell's menu, a Reroute cell's table, the
   cue's Reroute chip and window, Undo in the window and the show lock there; texts are
   asserted through the fns that make them."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.test-support.desc :as desc]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.zone-pattern-editor :as zone-pattern-editor])
  (:import [javafx.scene Node]
           [javafx.scene.control Labeled MenuItem ScrollPane]
           [javafx.scene.layout Region]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- cue [col row] (get-in (state/get-raw-state) [:chains :cue-chains [col row]]))

(defn- lasers! [n]
  (events/write-state! assoc :projectors
                       (into {} (for [k (range 1 (inc n))]
                                  [(keyword (str "p" k)) {:name (str "Laser " k) :host (str "10.0.0." k) :enabled? true
                                                          :zone-groups [] :exclude-from-all? false :scan-rate 25000}]))))

(defn- zone-names [] (routing-subs/names-ctx (desc/context (state/get-raw-state))))

(defn- cell-holder
  ^Labeled [col row]
  (ui/on-fx-thread #(.getParent ^Node (ui/query (format "#effects-cell-%d-%d" col row)))))

(defn- effects-cell [col row] (get-in (state/get-raw-state) [:chains :effect-chains [col row]]))

(deftest effects-zone-tab-lists-the-reroute-test
  (let [robot (ui/robot)]
    (testing "the effects grid's editor: Reroute, and the order Reroutes run in"
      (events/dispatch! {:event/type :effect-chain/open-editor :col 1 :row 0})
      (ui/wait-for! #(seq (ui/query-all "#zone-tab")))
      (ui/click! robot "#zone-tab")
      (ui/wait-for! #(some #{"Reroute"} (ui/texts ".bank-item-btn")))
      (is (= #{"Reroute"} (set (ui/texts ".bank-item-btn"))))
      (ui/assert-text! "#effect-bank-hint" "Reroutes run after each cue's own Reroute, cell by cell, row by row, left to right.")
      (ui/click-node! robot (ui/bank-button "Reroute"))
      (ui/wait-for! #(= :reroute (get-in (effects-cell 1 0) [:items 0 :effect-id])))
      (ui/wait-for! #(some? (ui/query "#reroute-visual")))
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
      (ui/wait-for! #(nil? (ui/query "#reroute-visual"))))
    (testing "an empty cell's menu: New Reroute cell makes the cell a Reroute, off, and opens it"
      (ui/click! robot "#effects-tab")
      (ui/wait-for! #(some? (ui/query "#effects-cell-3-1")))
      (let [items (ui/on-fx-thread #(vec (.getItems (.getContextMenu (cell-holder 3 1)))))
            item (some #(when (= "new-reroute-cell" (.getId ^MenuItem %)) %) items)]
        (is (= "New Reroute cell" (ui/on-fx-thread #(.getText ^MenuItem item))))
        (ui/on-fx-thread #(.fire ^MenuItem item)))
      (ui/wait-for! #(= :reroute (get-in (effects-cell 3 1) [:items 0 :effect-id])))
      (is (false? (:active? (effects-cell 3 1))))
      (ui/wait-for! #(some? (ui/query "#reroute-visual")))
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor}))))

(defn- cell-tooltip [col row]
  (ui/on-fx-thread #(some-> (cell-holder col row) .getTooltip .getText)))

(defn- new-reroute-cell! [robot]
  (ui/click! robot "#effects-tab")
  (ui/wait-for! #(some? (ui/query "#effects-cell-3-1")))
  (let [items (ui/on-fx-thread #(vec (.getItems (.getContextMenu (cell-holder 3 1)))))]
    (ui/on-fx-thread #(.fire ^MenuItem (some (fn [^MenuItem i] (when (= "new-reroute-cell" (.getId i)) i)) items)))))

(deftest reroute-cell-edits-its-table-test
  (lasers! 3)
  (let [robot (ui/robot)
        table #(get-in (effects-cell 3 1) [:items 0 :params :table])]
    (new-reroute-cell! robot)
    (ui/wait-for! #(= :reroute (get-in (effects-cell 3 1) [:items 0 :effect-id])))
    (is (false? (:active? (effects-cell 3 1))) "it starts off")
    (is (= "New Reroute" (history/undo-label (:history (state/get-raw-state)))))
    (ui/wait-for! #(some? (ui/query "#reroute-table")))
    (is (some? (ui/query "#reroute-visual")))
    (testing "+ Add puts in a row that moves nothing until its to is picked"
      (ui/scroll-into-view! "#reroute-add-row")
      (ui/click! robot "#reroute-add-row")
      (ui/wait-for! #(= {:auto/left :auto/left} (table)))
      (ui/wait-for! #(some? (ui/query "#reroute-idle-0")))
      (ui/pick-menu-item! (ui/query "#reroute-to-0") "Odd")
      (ui/wait-for! #(= {:auto/left :auto/odd} (table)))
      (ui/wait-for! #(nil? (ui/query "#reroute-idle-0"))))
    (testing "a second row takes the next place"
      (ui/scroll-into-view! "#reroute-add-row")
      (ui/click! robot "#reroute-add-row")
      (ui/wait-for! #(= {:auto/left :auto/odd :auto/right :auto/right} (table)))
      (ui/pick-menu-item! (ui/query "#reroute-to-1") "Even")
      (ui/wait-for! #(= {:auto/left :auto/odd :auto/right :auto/even} (table)))
      (ui/wait-for! #(= ["Left" "Odd" "Right" "Even"] (ui/texts "#reroute-table .reroute-place")))
      (let [from-0 (ui/query "#reroute-from-0")
            disabled? (fn [label] (let [^MenuItem item (ui/menu-item from-0 {:label label})] (ui/on-fx-thread #(.isDisable item))))]
        (is (true? (disabled? "Right")) "a from another row has can't be picked")
        (is (false? (disabled? "Left")) "its own can")
        (is (false? (disabled? "Center")))))
    (testing "its × takes a row out, and a from can be changed"
      (ui/scroll-into-view! "#reroute-remove-0")
      (ui/click! robot "#reroute-remove-0")
      (ui/wait-for! #(= {:auto/right :auto/even} (table)))
      (ui/pick-menu-item! (ui/query "#reroute-from-0") "Center")
      (ui/wait-for! #(= {:auto/center :auto/even} (table))))
    (is (= "Edit Reroute" (history/undo-label (:history (state/get-raw-state)))) "each edit an undo step")
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
    (testing "the cell's tooltip says what it moves"
      (ui/wait-for! #(= (zone-pattern-editor/reroute-cell-tooltip {:table {:auto/center :auto/even}} (zone-names))
                        (cell-tooltip 3 1)))
      (is (= "Reroute: Center → Even" (cell-tooltip 3 1))))))

(defn- reroute-scroll-heights []
  (ui/on-fx-thread
   #(let [content ^Node (ui/query "#reroute-visual")
          ^ScrollPane pane (loop [^Node n content]
                             (if (instance? ScrollPane n) n (recur (.getParent n))))]
      {:viewport (.getHeight (.getViewportBounds pane))
       :content (.getHeight (.getLayoutBounds ^Node (.getContent pane)))
       :below (let [^Region editor (.getParent pane)
                    ^Region column (.getParent editor)]
                (- (.getHeight column) (.getMaxY (.getBoundsInParent editor))))})))

(deftest reroute-editor-fills-the-effect-window-test
  (lasers! 3)
  (let [robot (ui/robot)]
    (new-reroute-cell! robot)
    (ui/wait-for! #(some? (ui/query "#reroute-table")))
    (events/write-state! assoc-in [:chains :effect-chains [3 1] :items 0 :params :table]
                         {:auto/left :auto/odd :auto/right :auto/even :auto/center :auto/center})
    (ui/wait-for! #(some? (ui/query "#reroute-from-2")))
    (testing "the editor reaches the bottom of its column, with no empty space under it"
      (ui/wait-for! #(> 1.0 (:below (reroute-scroll-heights)))))
    (testing "with three rows its pane shows all of it, + Add too, without scrolling"
      (let [{:keys [viewport content]} (reroute-scroll-heights)]
        (is (>= viewport content) (str "viewport " viewport " px, content " content " px"))))
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})))

(def ^:private reroute-title "Reroute — Cue A1 \"Beams\"")

(defn- cue-reroute [] (some #(when (= :reroute (:effect-id %)) %) (:zone-patterns (cue 0 0))))

(defn- reroute-chip-text []
  (ui/on-fx-thread #(some-> ^Labeled (first (ui/query-all "#cue-reroute-chip")) .getText)))

(deftest cue-reroute-chip-adds-and-opens-test
  (lasers! 3)
  (events/write-state! assoc-in [:chains :cue-chains [0 0] :name] "Beams")
  (let [robot (ui/robot)]
    (fixtures/open-cue-editor! 0 0)
    (ui/wait-for! #(some? (ui/query "#cue-reroute-chip")))
    (ui/assert-text! "#cue-reroute-chip" "None")
    (is (some #{"Reroute:"} (ui/texts ".dialog-footer .target-field-label")))
    (testing "a click gives the cue a Reroute and opens it"
      (ui/click! robot "#cue-reroute-chip")
      (ui/wait-for! #(some? (cue-reroute)))
      (is (= {:table {}} (:params (cue-reroute))))
      (is (= "Add Reroute" (history/undo-label (:history (state/get-raw-state)))))
      (ui/wait-for! #(ui/window-showing? reroute-title))
      (ui/wait-for! #(some? (ui/query "#reroute-table"))))
    (testing "its table edits the cue's Reroute, and the chip says so"
      (ui/scroll-into-view! "#reroute-add-row")
      (ui/click! robot "#reroute-add-row")
      (ui/wait-for! #(= {:auto/left :auto/left} (get-in (cue-reroute) [:params :table])))
      (ui/pick-menu-item! (ui/query "#reroute-to-0") "Odd")
      (ui/wait-for! #(= {:auto/left :auto/odd} (get-in (cue-reroute) [:params :table])))
      (ui/wait-for! #(= "Left → Odd" (reroute-chip-text))))
    (testing "a second click opens the one it has"
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor})
      (ui/wait-for! #(not (ui/window-showing? reroute-title)))
      (ui/click! robot "#cue-reroute-chip")
      (ui/wait-for! #(ui/window-showing? reroute-title))
      (is (= 1 (count (filter #(= :reroute (:effect-id %)) (:zone-patterns (cue 0 0)))))))
    (testing "Remove in its window takes the Reroute away"
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor})
      (ui/click! robot "#cue-reroute-chip")
      (ui/wait-for! #(ui/window-showing? reroute-title))
      (ui/click! robot "#reroute-window-remove")
      (ui/wait-for! #(nil? (cue-reroute)))
      (is (nil? (:zone-patterns (cue 0 0))) "the last one: the key goes")
      (ui/wait-for! #(not (ui/window-showing? reroute-title)))
      (ui/wait-for! #(= "None" (reroute-chip-text))))))

(deftest item-bank-has-no-zone-tab-test
  (testing "the cue editor's item bank: Reroutes are the effects grid's"
    (fixtures/open-cue-editor! 0 0)
    (ui/wait-for! #(seq (ui/query-all "#shape-tab")))
    (is (empty? (ui/query-all "#zone-tab")))
    (is (not-any? #{"Reroute"} (ui/texts ".bank-item-btn"))))
  (testing "nor the timeline's browser"
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
    (show-editor/new-show-from-cue! 1 0)
    (ui/wait-for! #(some? (ui/query "#timeline-track-target-0")))
    (events/write-state! assoc-in [:ui :timeline-prefs :add-panel :open?] true)
    (ui/wait-for! #(seq (ui/query-all "#timeline-browser-effects #shape-tab")))
    (is (empty? (ui/query-all "#zone-tab")))))

(defn- cue-table [] (get-in (cue-reroute) [:params :table]))

(deftest ^:os-specific undo-shortcut-in-the-reroute-window-test
  (let [robot (ui/robot)
        push! (fn [& codes] (.push ^org.testfx.api.FxRobot robot (into-array javafx.scene.input.KeyCode codes)) (ui/sync-fx!))]
    (lasers! 3)
    (events/write-state! assoc-in [:chains :cue-chains [0 0] :name] "Beams")
    (events/dispatch! {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
    (ui/wait-for! #(ui/window-showing? reroute-title))
    (ui/wait-for! #(some? (ui/query "#reroute-add-row")))
    (ui/scroll-into-view! "#reroute-add-row")
    (ui/click! robot "#reroute-add-row")
    (ui/wait-for! #(= {:auto/left :auto/left} (cue-table)))
    (ui/focus! robot "#reroute-window-remove")
    (push! javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/Z)
    (ui/wait-for! #(= {} (cue-table)))
    (testing "and ⇧⌘Z redoes it"
      (push! javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/SHIFT javafx.scene.input.KeyCode/Z)
      (ui/wait-for! #(= {:auto/left :auto/left} (cue-table))))
    (is (ui/window-showing? reroute-title))))

(deftest locked-reroute-window-refuses-its-edits-test
  (let [robot (ui/robot)
        refused-text #(get-in (state/get-raw-state) [:ui :show-lock-notice :text])
        undo-depth #(count (get-in (state/get-raw-state) [:history :undo-stack]))]
    (lasers! 3)
    (events/write-state! assoc-in [:chains :cue-chains [0 0] :name] "Beams")
    (events/dispatch! {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
    (ui/wait-for! #(ui/window-showing? reroute-title))
    (ui/wait-for! #(some? (ui/query "#reroute-add-row")))
    (show-lock/lock! true)
    (let [depth (undo-depth)]
      (testing "+ Add: refused with the Reroute's notice, and the table as it was"
        (ui/scroll-into-view! "#reroute-add-row")
        (show-lock/attempt! :chain/edit-ref-table #(ui/click! robot "#reroute-add-row"))
        (is (= "Reroute edit refused" (refused-text)))
        (is (= {} (cue-table))))
      (is (= depth (undo-depth)) "no undo step"))
    (show-lock/lock! false)))
