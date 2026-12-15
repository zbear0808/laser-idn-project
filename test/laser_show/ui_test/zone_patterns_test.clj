(ns laser-show.ui-test.zone-patterns-test
  "Zone patterns: the Pattern chip, the pattern window and its fold, the Zone tab and an
   empty effects cell's menu, the pads and STEP; texts are asserted through the fns that
   make them."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.pattern-pads :as pattern-pads]
            [laser-show.views.components.zone-pattern-editor :as zone-pattern-editor])
  (:import [javafx.scene Node]
           [javafx.scene.control CheckMenuItem ComboBox Control Labeled Menu MenuItem ScrollPane Slider Spinner]
           [javafx.scene.layout Region]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- cue [col row] (get-in (state/get-raw-state) [:chains :cue-chains [col row]]))

(defn- cue-pattern [] (first (:zone-patterns (cue 0 0))))

(defn- lasers! [n]
  (events/write-state! assoc :projectors
                       (into {} (for [k (range 1 (inc n))]
                                  [(keyword (str "p" k)) {:name (str "Laser " k) :host (str "10.0.0." k) :enabled? true
                                                          :zone-groups [] :exclude-from-all? false :scan-rate 25000}]))))

(def ^:private window-title "Zone Pattern — Cue A1 \"Beams\"")

(defn- zone-names [] (routing-subs/names-ctx (desc/context (state/get-raw-state))))

(defn- style-item [style] (str (zone-patterns/style-names style) "   " (zone-pattern-editor/style-lanes style (zone-names))))

(defn- chip-says? [pattern]
  (and (= (zone-pattern-editor/chip-text pattern (zone-names)) (ui/node-text "#pattern-chip-cue"))
       (= (zone-pattern-editor/chip-tooltip pattern (zone-names)) (ui/tooltip-text "#pattern-chip-cue"))))

(deftest footer-chip-adds-a-pattern-test
  (fixtures/open-cue-editor! 0 0)
  (ui/wait-for! #(some? (ui/query "#pattern-chip-cue")))
  (is (chip-says? nil) "zone-pattern-editor/chip-text and chip-tooltip, of no pattern")
  (is (some #{"Pattern:"} (ui/texts ".dialog-footer .target-field-label")))
  (is (= (concat ["None"] (map style-item zone-patterns/rule-styles) ["" "Step grid…" "Edit pattern…"])
         (mapv ui/menu-label (ui/menu-items (ui/query "#pattern-chip-cue")))))
  (testing "a style adds its preset, on the cue's clock"
    (ui/pick-menu-item! (ui/query "#pattern-chip-cue") (style-item :alternate))
    (ui/wait-for! #(= :alternate (get-in (cue-pattern) [:params :style])))
    (is (= [:auto/left :auto/right] (get-in (cue-pattern) [:params :zones])))
    (is (= :cue (get-in (cue-pattern) [:params :clock])) "from the cue's start (Z5-Q6 A)")
    (ui/wait-for! #(chip-says? (cue-pattern)))
    (is (= "Change Zone Pattern" (history/undo-label (:history (state/get-raw-state))))))
  (testing "another style keeps the places"
    (ui/pick-menu-item! (ui/query "#pattern-chip-cue") (style-item :chase))
    (ui/wait-for! #(= :chase (get-in (cue-pattern) [:params :style])))
    (is (= [:auto/left :auto/right] (get-in (cue-pattern) [:params :zones])))
    (ui/wait-for! #(chip-says? (cue-pattern))))
  (testing "None takes it away"
    (ui/pick-menu-item! (ui/query "#pattern-chip-cue") "None")
    (ui/wait-for! #(nil? (cue-pattern)))
    (ui/wait-for! #(chip-says? nil)))
  (testing "the timeline editor's footer has it too: a show's own pattern"
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
    (ui/wait-for! #(nil? (ui/query "#pattern-chip-cue")))
    (let [id (show-editor/new-show-from-cue! 0 0)
          show-pattern #(first (get-in (state/get-raw-state) (conj (shows/show-path id) :zone-patterns)))]
      (ui/wait-for! #(some? (ui/query "#pattern-chip-cue")))
      (ui/pick-menu-item! (ui/query "#pattern-chip-cue") (style-item :swap))
      (ui/wait-for! #(= :swap (get-in (show-pattern) [:params :style])))
      (ui/wait-for! #(chip-says? (show-pattern)))
      (is (nil? (cue-pattern)) "the cue it was copied from keeps its own"))))

(deftest pattern-window-shows-the-fold-test
  (lasers! 3)
  (events/write-state! assoc-in [:chains :cue-chains [0 0] :name] "Beams")
  (fixtures/open-cue-editor! 0 0)
  (ui/wait-for! #(some? (ui/query "#pattern-chip-cue")))
  (let [^MenuItem edit (some #(when (= "Edit pattern…" (ui/menu-label %)) %) (ui/menu-items (ui/query "#pattern-chip-cue")))]
    (is (and edit (ui/on-fx-thread #(.isDisable edit))) "no pattern: nothing to edit"))
  (ui/pick-menu-item! (ui/query "#pattern-chip-cue") "Alternate   Left ⇄ Right")
  (ui/wait-for! #(some? (cue-pattern)))
  (ui/pick-menu-item! (ui/query "#pattern-chip-cue") "Edit pattern…")
  (ui/wait-for! #(ui/window-showing? window-title))
  (ui/wait-for! #(some? (ui/query "#zone-pattern-fold")))
  (ui/assert-text! "#zone-pattern-fold"
                   "This rig (3 lasers): Left is Laser 1 and the left half of Laser 2; Right the right half of Laser 2 and Laser 3.")
  (ui/assert-text! "#zone-pattern-now" "– (not playing)")
  (testing "the rows Alternate uses"
    (is (some? (ui/query "#zone-pattern-row-source")) "Moves")
    (is (some? (ui/query "#zone-pattern-row-restart-on")) "Restart on, while Step on is the beat")
    (is (nil? (ui/query "#zone-pattern-row-path")) "no Path")
    (is (nil? (ui/query "#zone-pattern-row-width")) "no Width"))
  (testing "the rig changes, and so does the line"
    (events/write-state! assoc-in [:projectors :p3 :enabled?] false)
    (ui/wait-for! #(= "This rig (2 lasers): Left is Laser 1; Right Laser 2." (ui/node-text "#zone-pattern-fold")))
    (events/write-state! assoc-in [:projectors :p3 :enabled?] true))
  (testing "a place added from the lane's + menu"
    (ui/pick-menu-item! (ui/query "#zone-pattern-lane-add") "Center")
    (ui/wait-for! #(= [:auto/left :auto/right :auto/center] (get-in (cue-pattern) [:params :zones])))
    (ui/wait-for! #(= ["Left" "Right" "Center"] (ui/texts "#zone-pattern-lane .zone-pattern-place-name"))))
  (testing "and taken out with its ×"
    (ui/click! (ui/robot) "#zone-pattern-place-remove-2")
    (ui/wait-for! #(= [:auto/left :auto/right] (get-in (cue-pattern) [:params :zones]))))
  (testing "Chase shows Path and Width"
    (events/write-state! assoc-in [:chains :cue-chains [0 0] :zone-patterns 0 :params :style] :chase)
    (ui/wait-for! #(some? (ui/query "#zone-pattern-row-path")))
    (is (some? (ui/query "#zone-pattern-row-width"))))
  (testing "Remove takes the pattern away and closes the window"
    (ui/click! (ui/robot) "#zone-pattern-remove")
    (ui/wait-for! #(nil? (cue-pattern)))
    (ui/wait-for! #(not (ui/window-showing? window-title)))
    (is (= "Change Zone Pattern" (history/undo-label (:history (state/get-raw-state)))))))

(deftest offset-takes-a-modulator-test
  (let [robot (ui/robot)
        param #(get-in (cue-pattern) [:params %])]
    (events/write-state! #(-> %
                              (assoc-in [:chains :cue-chains [0 0] :name] "Beams")
                              (assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                                        [(assoc (zone-patterns/preset-instance :chase :cue) :id #uuid "00000000-0000-0000-0000-0000000000c1")])))
    (events/dispatch! {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}})
    (ui/wait-for! #(ui/window-showing? window-title))
    (ui/wait-for! #(some? (ui/query "#zone-pattern-row-offset .modulator-toggle")))
    (ui/click! robot "#zone-pattern-row-offset .modulator-toggle")
    (ui/wait-for! #(map? (param :offset)))
    (is (= :sine (:type (param :offset))))
    (testing "the window stays visual and shows the modulator's settings"
      (ui/wait-for! #(some? (ui/query "#modulator-type-offset")))
      (is (some? (ui/query "#zone-pattern-visual"))))
    (testing "Style takes one too: a modulator picks the style by index"
      (ui/click! robot "#zone-pattern-row-style .modulator-toggle")
      (ui/wait-for! #(map? (param :style)))
      (is (= [0.0 6.0] (mapv double ((juxt :min :max) (param :style)))) "Alternate 0 … Swap 5, then Steps 6 (zones plan Z6)")
      (ui/wait-for! #(some #{"0 Alternate · 1 Chase · 2 Ping-pong · 3 Random · 4 Shift · 5 Swap · 6 Steps"}
                           (ui/texts "#zone-pattern-row-style .label"))))))

(defn- cell-holder
  ^Labeled [col row]
  (ui/on-fx-thread #(.getParent ^Node (ui/query (format "#effects-cell-%d-%d" col row)))))

(defn- effects-cell [col row] (get-in (state/get-raw-state) [:chains :effect-chains [col row]]))

(deftest effects-zone-tab-lists-the-zone-pattern-test
  (let [robot (ui/robot)]
    (testing "the effects grid's editor: Zone pattern, and the order patterns run in"
      (events/dispatch! {:event/type :effect-chain/open-editor :col 1 :row 0})
      (ui/wait-for! #(seq (ui/query-all "#zone-tab")))
      (ui/click! robot "#zone-tab")
      (ui/wait-for! #(some #{"Zone pattern"} (ui/texts ".bank-item-btn")))
      (is (= #{"Zone pattern" "Reroute"} (set (ui/texts ".bank-item-btn"))))
      (ui/assert-text! "#effect-bank-hint" "Zone patterns run after each cue's own pattern, cell by cell, row by row, left to right.")
      (ui/click-node! robot (ui/bank-button "Zone pattern"))
      (ui/wait-for! #(= :zone-pattern (get-in (effects-cell 1 0) [:items 0 :effect-id])))
      (is (= :global (get-in (effects-cell 1 0) [:items 0 :params :clock])) "a cell's counts the show's beats")
      (ui/wait-for! #(some? (ui/query "#zone-pattern-visual")))
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
      (ui/wait-for! #(nil? (ui/query "#zone-pattern-visual"))))
    (testing "an empty cell's menu: New zone pattern ▸ Chase makes the cell a pattern, off, and opens it"
      (ui/click! robot "#effects-tab")
      (ui/wait-for! #(some? (ui/query "#effects-cell-3-1")))
      (let [items (ui/on-fx-thread #(vec (.getItems (.getContextMenu (cell-holder 3 1)))))
            ^Menu menu (some #(when (= "new-zone-pattern-menu" (.getId ^MenuItem %)) %) items)]
        (is (some? menu))
        (is (= ["Alternate" "Chase" "Ping-pong" "Random" "Shift" "Swap" "" "New Reroute cell"]
               (ui/on-fx-thread #(mapv (fn [^MenuItem i] (str (.getText i))) (.getItems menu)))))
        (ui/on-fx-thread #(.fire ^MenuItem (some (fn [^MenuItem i] (when (= "new-zone-pattern-chase" (.getId i)) i)) (.getItems menu)))))
      (ui/wait-for! #(= :chase (get-in (effects-cell 3 1) [:items 0 :params :style])))
      (is (false? (:active? (effects-cell 3 1))))
      (ui/wait-for! #(some? (ui/query "#zone-pattern-visual")))
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor}))
    (testing "its tooltip names the style and the lane"
      (ui/wait-for! #(= "Zone pattern: Chase across every laser, 1 step a beat (show beats)"
                        (ui/on-fx-thread (fn [] (some-> (cell-holder 3 1) .getTooltip .getText))))))))

(defn- cell-tooltip [col row]
  (ui/on-fx-thread #(some-> (cell-holder col row) .getTooltip .getText)))

(defn- new-reroute-cell! [robot]
  (ui/click! robot "#effects-tab")
  (ui/wait-for! #(some? (ui/query "#effects-cell-3-1")))
  (let [items (ui/on-fx-thread #(vec (.getItems (.getContextMenu (cell-holder 3 1)))))
        ^Menu menu (some #(when (= "new-zone-pattern-menu" (.getId ^MenuItem %)) %) items)]
    (ui/on-fx-thread #(.fire ^MenuItem (some (fn [^MenuItem i] (when (= "new-zone-pattern-reroute" (.getId i)) i)) (.getItems menu))))))

(deftest reroute-cell-edits-its-table-test
  (lasers! 3)
  (let [robot (ui/robot)
        table #(get-in (effects-cell 3 1) [:items 0 :params :table])]
    (new-reroute-cell! robot)
    (ui/wait-for! #(= :reroute (get-in (effects-cell 3 1) [:items 0 :effect-id])))
    (is (false? (:active? (effects-cell 3 1))) "it starts off")
    (is (= "New Zone Pattern" (history/undo-label (:history (state/get-raw-state)))))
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
      (ui/wait-for! #(= ["Left" "Odd" "Right" "Even"] (ui/texts "#reroute-table .zone-pattern-place")))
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
    (testing "the Pattern chip's window edits the pattern, wherever the Reroute is"
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor})
      (events/write-state! update-in [:chains :cue-chains [0 0] :zone-patterns] conj
                           (assoc (zone-patterns/preset-instance :chase :cue) :id #uuid "00000000-0000-0000-0000-0000000000c7"))
      (ui/wait-for! #(= [:reroute :zone-pattern] (mapv :effect-id (:zone-patterns (cue 0 0)))))
      (ui/pick-menu-item! (ui/query "#pattern-chip-cue") "Edit pattern…")
      (ui/wait-for! #(ui/window-showing? window-title))
      (ui/wait-for! #(some? (ui/query "#zone-pattern-visual")))
      (is (nil? (ui/query "#reroute-table"))))
    (testing "Remove in its window takes only the Reroute away"
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor})
      (ui/click! robot "#cue-reroute-chip")
      (ui/wait-for! #(ui/window-showing? reroute-title))
      (ui/click! robot "#zone-pattern-remove")
      (ui/wait-for! #(nil? (cue-reroute)))
      (is (= [:zone-pattern] (mapv :effect-id (:zone-patterns (cue 0 0)))))
      (ui/wait-for! #(not (ui/window-showing? reroute-title)))
      (ui/wait-for! #(= "None" (reroute-chip-text))))))

(deftest item-bank-has-no-zone-tab-test
  (testing "the cue editor's item bank: zone patterns are the effects grid's"
    (fixtures/open-cue-editor! 0 0)
    (ui/wait-for! #(seq (ui/query-all "#shape-tab")))
    (is (empty? (ui/query-all "#zone-tab")))
    (is (not-any? #{"Zone pattern"} (ui/texts ".bank-item-btn"))))
  (testing "nor the timeline's browser"
    (events/dispatch! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
    (show-editor/new-show-from-cue! 1 0)
    (ui/wait-for! #(some? (ui/query "#timeline-track-target-0")))
    (events/write-state! assoc-in [:ui :timeline-prefs :add-panel :open?] true)
    (ui/wait-for! #(seq (ui/query-all "#timeline-browser-effects #shape-tab")))
    (is (empty? (ui/query-all "#zone-tab")))))

(def ^:private pattern-id #uuid "00000000-0000-0000-0000-0000000000c1")

(defn- uses-a-pattern!
  ([] (uses-a-pattern! {}))
  ([extra]
   (events/write-state! assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                        [(-> (zone-patterns/preset-instance :alternate :cue)
                             (assoc :id pattern-id)
                             (update :params merge extra))])))

(defn- pads-style [] (get-in (state/get-raw-state) [:pattern-pads :style]))

(defn- has-class? [selector cls]
  (ui/on-fx-thread #(boolean (some-> ^Node (ui/query selector) .getStyleClass (.contains cls)))))

(defn- press! [robot selector]
  (ui/press-node! robot selector)
  (ui/release-node! robot selector))

(deftest pattern-pad-switches-test
  (let [robot (ui/robot)]
    (testing "no pattern anywhere: no strip"
      (is (not (ui/visible? "#pattern-strip"))))
    (uses-a-pattern!)
    (ui/wait-for! #(ui/visible? "#pattern-chip-chase"))
    (is (= ["● As set" "Off" "Alternate" "Chase" "Ping-pong" "Random" "Shift" "Swap" "STEP"]
           (ui/texts "#pattern-strip .pattern-pad")))
    (is (= (pattern-pads/tooltip :as-set nil) (ui/tooltip-text "#pattern-chip-as-set")))
    (is (= (pattern-pads/tooltip :chase nil) (ui/tooltip-text "#pattern-chip-chase")))
    (let [undo-depth (count (get-in (state/get-raw-state) [:history :undo-stack]))]
      (press! robot "#pattern-chip-chase")
      (testing "no clock thread: at once"
        (ui/wait-for! #(= :chase (pads-style)))
        (is (nil? (get-in (state/get-raw-state) [:pattern-pads :pending]))))
      (ui/assert-text! "#pattern-chip-chase" "● Chase")
      (ui/assert-text! "#pattern-chip-as-set" "As set")
      (is (has-class? "#pattern-chip-chase" "pattern-pad-active"))
      (is (= undo-depth (count (get-in (state/get-raw-state) [:history :undo-stack]))) "a switch is live: no undo step"))
    (is (= :alternate (get-in (cue 0 0) [:zone-patterns 0 :params :style])) "the cue keeps its own style")
    (testing "on Perform: the same strip"
      (fixtures/open-perform!)
      (ui/wait-for! #(ui/visible? "#pattern-chip-chase"))
      (ui/assert-text! "#pattern-chip-chase" "● Chase")
      (is (nil? (ui/query "#pattern-row")) "no large row")
      (is (not-any? #(.isFocusTraversable ^Node %) (ui/query-all ".pattern-pad")) "Space or Enter never presses one")
      (press! robot "#pattern-chip-off")
      (ui/wait-for! #(= :off (pads-style)))
      (ui/assert-text! "#pattern-chip-off" "● Off")
      (press! robot "#pattern-chip-as-set")
      (ui/wait-for! #(nil? (pads-style)))
      (ui/assert-text! "#pattern-chip-as-set" "● As set"))))

(deftest pending-pattern-pad-says-it-waits-test
  (uses-a-pattern!)
  (events/write-state! assoc-in [:pattern-pads :pending] {:id 7 :style :chase :at-beat 1.0e6 :bar? false})
  (ui/wait-for! #(ui/visible? "#pattern-chip-chase"))
  (testing "waiting: amber, and it says so"
    (is (has-class? "#pattern-chip-chase" "pattern-pad-pending"))
    (ui/assert-text! "#pattern-chip-chase" "Chase ◌"))
  (testing "no clock: it stays lit"
    (is (not (ui/pseudo-class? "#pattern-chip-chase" "blink"))))
  (testing "on Perform: the same chip waits"
    (fixtures/open-perform!)
    (ui/wait-for! #(ui/visible? "#pattern-chip-chase"))
    (is (has-class? "#pattern-chip-chase" "pattern-pad-pending"))
    (ui/assert-text! "#pattern-chip-chase" "Chase ◌")))

(deftest pattern-pad-learns-a-note-test
  (fixtures/with-input-mapper
    (fn []
      (let [robot (ui/robot)
            k40 {:source :midi :channel 0 :note 40}
            bound #(get-in (state/get-raw-state) [:config :input :trigger-map k40])]
        (uses-a-pattern!)
        (fixtures/open-perform!)
        (ui/wait-for! #(ui/visible? "#pattern-chip-chase"))
        (is (= (pattern-pads/tooltip :chase nil) (ui/tooltip-text "#pattern-chip-chase")))
        (ui/right-click-node! robot (ui/query "#pattern-chip-chase"))
        (ui/click! robot "#pattern-chip-chase-learn")
        (ui/wait-for! #(= {:type :pattern-pad :target :chase} (:target (learn-attempt/binding-attempt (state/get-raw-state)))))
        (is (has-class? "#pattern-chip-chase" "pattern-pad-learning"))
        (is (nil? (pads-style)) "the menu pressed nothing")
        (router/dispatch! (fixtures/note :note-on 40))
        (ui/wait-for! #(= {:type :pattern-pad :target :chase} (bound)))
        (ui/wait-for! #(= "One zone after another · MIDI Ch 1 Note 40" (ui/tooltip-text "#pattern-chip-chase")))
        (ui/wait-for! #(not (has-class? "#pattern-chip-chase" "pattern-pad-learning")))
        (router/dispatch! (fixtures/note :note-off 40))
        (testing "the key presses the pad"
          (router/dispatch! (fixtures/note :note-on 40))
          (ui/wait-for! #(= :chase (pads-style)))
          (router/dispatch! (fixtures/note :note-off 40)))
        (testing "learning it again for another pad moves it"
          (ui/right-click-node! robot (ui/query "#pattern-chip-swap"))
          (ui/click! robot "#pattern-chip-swap-learn")
          (ui/wait-for! #(= {:type :pattern-pad :target :swap} (:target (learn-attempt/binding-attempt (state/get-raw-state)))))
          (router/dispatch! (fixtures/note :note-on 40))
          (ui/wait-for! #(= {:type :pattern-pad :target :swap} (bound)))
          (router/dispatch! (fixtures/note :note-off 40))
          (ui/wait-for! #(= (pattern-pads/tooltip :chase nil) (ui/tooltip-text "#pattern-chip-chase")))
          (ui/wait-for! #(= "The first two zones trade what's in them · MIDI Ch 1 Note 40" (ui/tooltip-text "#pattern-chip-swap"))))
        (testing "Clear control"
          (ui/right-click-node! robot (ui/query "#pattern-chip-swap"))
          (ui/click! robot "#pattern-chip-swap-clear")
          (ui/wait-for! #(nil? (bound)))
          (ui/wait-for! #(= (pattern-pads/tooltip :swap nil) (ui/tooltip-text "#pattern-chip-swap"))))))))

(deftest step-pad-steps-a-pattern-test
  (let [robot (ui/robot)
        step #(get-in (show-time/latest) [:zone-steps pattern-id])]
    (uses-a-pattern! {:step-on :zone-step})
    (fixtures/open-perform!)
    (ui/wait-for! #(ui/visible? "#pattern-chip-step"))
    (is (= (pattern-pads/tooltip :step nil) (ui/tooltip-text "#pattern-chip-step")))
    (ui/assert-text! "#pattern-chip-step" "STEP")
    (events/dispatch! {:event/type :grid/trigger-cell :col 0 :row 0})
    (ui/wait-for! #(some? (get-in (state/get-raw-state) [:playback :active-cues [0 0]])))
    (fixtures/with-clock
     (fn [_]
       (testing "the cue plays its pattern at step 0 before a press"
         (ui/wait-for! #(= 0 (step))))
       (press! robot "#pattern-chip-step")
       (ui/wait-for! #(= 1 (get-in (state/get-raw-state) [:playback :pulses :zone-step :id])))
       (testing "the clock stamps the press: the pattern's next step"
         (ui/wait-for! #(= 1 (step))))
       (press! robot "#pattern-chip-step")
       (ui/wait-for! #(= 2 (step)))))))

(deftest ^:os-specific undo-shortcut-in-the-pattern-window-test
  (let [robot (ui/robot)
        push! (fn [& codes] (.push ^org.testfx.api.FxRobot robot (into-array javafx.scene.input.KeyCode codes)) (ui/sync-fx!))
        zones #(get-in (cue-pattern) [:params :zones])]
    (lasers! 3)
    (events/write-state! assoc-in [:chains :cue-chains [0 0] :name] "Beams")
    (fixtures/open-cue-editor! 0 0)
    (ui/wait-for! #(some? (ui/query "#pattern-chip-cue")))
    (ui/pick-menu-item! (ui/query "#pattern-chip-cue") "Alternate   Left ⇄ Right")
    (ui/wait-for! #(some? (cue-pattern)))
    (ui/pick-menu-item! (ui/query "#pattern-chip-cue") "Edit pattern…")
    (ui/wait-for! #(ui/window-showing? window-title))
    (ui/wait-for! #(some? (ui/query "#zone-pattern-lane-add")))
    (ui/pick-menu-item! (ui/query "#zone-pattern-lane-add") "Center")
    (ui/wait-for! #(= [:auto/left :auto/right :auto/center] (zones)))
    (ui/focus! robot "#zone-pattern-remove")
    (push! javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/Z)
    (ui/wait-for! #(= [:auto/left :auto/right] (zones)))
    (testing "and ⇧⌘Z redoes it"
      (push! javafx.scene.input.KeyCode/SHORTCUT javafx.scene.input.KeyCode/SHIFT javafx.scene.input.KeyCode/Z)
      (ui/wait-for! #(= [:auto/left :auto/right :auto/center] (zones))))
    (is (ui/window-showing? window-title))))

(defn- bar-item-ticked
  [^Control pad]
  (let [id (str (ui/on-fx-thread #(.getId pad)) "-bar")]
    (ui/on-fx-thread #(when-let [^CheckMenuItem item (some (fn [^MenuItem i] (when (= id (.getId i)) i))
                                                           (.getItems (.getContextMenu pad)))]
                        (.isSelected item)))))

(deftest locked-pattern-controls-and-pad-timing-show-applied-values-test
  (let [robot (ui/robot)
        param #(get-in (cue-pattern) [:params %])
        refused-text #(get-in (state/get-raw-state) [:ui :show-lock-notice :text])
        undo-depth #(count (get-in (state/get-raw-state) [:history :undo-stack]))]
    (lasers! 3)
    (events/write-state! #(-> %
                              (assoc-in [:chains :cue-chains [0 0] :name] "Beams")
                              (assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                                        [(assoc (zone-patterns/preset-instance :alternate :cue) :id pattern-id)])))
    (events/dispatch! {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}})
    (ui/wait-for! #(ui/window-showing? window-title))
    (ui/wait-for! #(true? (ui/ticked "#zone-pattern-source-auto")))
    (events/dispatch! {:event/type :vibe/set-show-lock :locked? true})
    (ui/wait-for! #(true? (get-in (state/get-raw-state) [:ui :show-lock?])))
    (let [depth (undo-depth)]
      (testing "Moves: another choice is refused; the one chosen is kept and sends nothing"
        (show-lock/attempt! :chain/update-param #(ui/click! robot "#zone-pattern-source-picture"))
        (is (= "Zone pattern edit refused" (refused-text)))
        (is (= :auto (param :source)))
        (ui/wait-for! #(false? (ui/ticked "#zone-pattern-source-picture")))
        (is (true? (ui/ticked "#zone-pattern-source-auto")))
        (let [before (show-lock/notice-id)]
          (ui/click! robot "#zone-pattern-source-auto")
          (is (events/flush!))
          (ui/wait-for! #(true? (ui/ticked "#zone-pattern-source-auto")))
          (is (= before (show-lock/notice-id)) "no edit, so no notice")))
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :zone-pattern-editor})
      (ui/wait-for! #(not (ui/window-showing? window-title)))
      (testing "Switch on the bar, on a pattern pad: refused, and its menu open again shows it off"
        (ui/wait-for! #(ui/visible? "#pattern-chip-swap"))
        (let [pad "#pattern-chip-swap"
              node (ui/query pad)]
          (is (false? (bar-item-ticked node)))
          (show-lock/attempt! :pattern-pads/set-pad-bar #(do (ui/right-click-node! robot node)
                                                             (ui/click! robot (str pad "-bar"))))
          (is (nil? (get-in (state/get-raw-state) [:config :pattern-pads :swap :bar?])))
          (ui/wait-for! #(false? (bar-item-ticked node)))
          (ui/right-click-node! robot node)
          (ui/wait-for! #(some? (ui/query (str pad "-bar"))))
          (is (false? (bar-item-ticked node)) "the item, its menu open again")
          (ui/press! robot javafx.scene.input.KeyCode/ESCAPE)
          (ui/wait-for! #(some? (ui/query pad)))))
      (is (= depth (undo-depth)) "no undo step"))
    (testing "a pad's press is a performer's: it goes through"
      (press! robot "#pattern-chip-chase")
      (ui/wait-for! #(= :chase (pads-style))))))

(defn- value-of
  [selector]
  (when-let [node (ui/query selector)]
    (ui/on-fx-thread #(condp instance? node
                        ComboBox (.getValue ^ComboBox node)
                        Slider (.getValue ^Slider node)
                        Spinner (.getValue ^Spinner node)))))

(defn- click-track!
  [selector fraction]
  (ui/click-slider-track! (ui/query selector) fraction)
  (ui/sync-fx!))

(defn- open-numeric!
  [pattern selector]
  (lasers! 3)
  (events/write-state! #(-> %
                            (assoc-in [:chains :cue-chains [0 0] :name] "Beams")
                            (assoc-in [:chains :cue-chains [0 0] :zone-patterns] [(assoc pattern :id pattern-id)])))
  (events/dispatch! {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}})
  (ui/wait-for! #(ui/window-showing? window-title))
  (events/dispatch! {:event/type :chain/set-ui-mode :domain :cue-zone-patterns :entity-key [0 0] :effect-path [0]
                     :effect-instance-id pattern-id :mode :numeric})
  (ui/wait-for! #(some? (ui/query selector))))

(deftest locked-numeric-controls-show-applied-values-test
  (let [param #(get-in (cue-pattern) [:params %])
        undo-depth #(count (get-in (state/get-raw-state) [:history :undo-stack]))
        wave {:type :triangle :active? true :min -2.0 :max 2.0 :period 2.0}]
    (open-numeric! (assoc-in (zone-patterns/preset-instance :alternate :cue) [:params :offset] wave)
                   "#modulator-offset-period")
    (show-lock/lock! true)
    (testing "a modulator's field, pressed on its track: refused, and the slider shows what applies"
      (let [depth (undo-depth)]
        (show-lock/attempt! :modulator/update-param #(click-track! "#modulator-offset-period" 0.6))
        (is (= "Zone pattern edit refused" (get-in (state/get-raw-state) [:ui :show-lock-notice :text])))
        (is (= wave (param :offset)))
        (ui/wait-for! #(== 2.0 (value-of "#modulator-offset-period")))
        (is (= depth (undo-depth)) "no undo step")))
    (testing "unlocked, the same press applies once"
      (show-lock/lock! false)
      (let [depth (undo-depth)]
        (click-track! "#modulator-offset-period" 0.6)
        (ui/wait-for! #(let [period (:period (param :offset))]
                         (and (not= 2.0 period) (== period (value-of "#modulator-offset-period")))))
        (is (events/flush!))
        (is (= (inc depth) (undo-depth)))))))

(deftest locked-keyframe-settings-show-applied-values-test
  (let [pattern (zone-patterns/preset-instance :alternate :cue)
        frame-rate #(get-in (cue-pattern) [:keyframe-modulator :keyframes 1 :params :rate])
        undo-depth #(count (get-in (state/get-raw-state) [:history :undo-stack]))]
    (open-numeric! (assoc pattern :keyframe-modulator
                          {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                           :selected-keyframe 1
                           :keyframes [{:position 0.0 :params (:params pattern) :interpolation :linear}
                                       {:position 1.0 :params (assoc (:params pattern) :rate 2.0) :interpolation :linear}]})
                   "#keyframe-interp")
    (ui/wait-for! #(== 2.0 (value-of "#param-rate-slider")))
    (show-lock/lock! true)
    (testing "the selected keyframe's value, in the Numeric list: refused, and it shows what applies"
      (let [depth (undo-depth)]
        (show-lock/attempt! :keyframe/update-param #(click-track! "#param-rate-slider" 0.8))
        (is (= 2.0 (frame-rate)))
        (ui/wait-for! #(== 2.0 (value-of "#param-rate-slider")))
        (is (= depth (undo-depth)) "no undo step")))
    (testing "unlocked, the same press applies once"
      (show-lock/lock! false)
      (let [depth (undo-depth)]
        (click-track! "#param-rate-slider" 0.8)
        (ui/wait-for! #(let [rate (frame-rate)]
                         (and (not= 2.0 rate) (== rate (value-of "#param-rate-slider")))))
        (is (events/flush!))
        (is (= (inc depth) (undo-depth)))))))

