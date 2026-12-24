(ns laser-show.ui-test.grid-test
  "The cue and effects grids. A click's playback and history are grid-handlers-test's;
   which cell shows LEARN, ⚡ and which trigger items is grid-tab-test's."
  (:require [laser-show.state.grid :as grid-layout]
            [laser-show.test-support.grid :as tg] [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging :as log]
            [laser-show.events.core :as events]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.state.history :as history]
            [laser-show.test-support.files :as test-files]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.components.drag-drop-cell :as dd]
            [laser-show.views.components.shortcuts :as shortcuts]
            [laser-show.vibes.faders :as faders])
  (:import [javafx.scene Group Node Scene]
           [javafx.scene.control Labeled MenuItem ScrollPane SplitPane]
           [javafx.scene.input ClipboardContent KeyCode MouseButton TransferMode]
           [javafx.scene.layout BorderStroke Region]
           [java.io File]
           [javafx.stage Stage]
           [org.testfx.api FxRobot FxRobotInterface]
           [org.testfx.robot Motion]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(deftest grid-renders-stable-cell-locators
  (ui/assert-visible! "#grid-cell-0-0")
  (ui/assert-visible! "#grid-cell-7-3")
  (is (= 32 (count (ui/query-all ".grid-cell")))))

(defn- holder ^Labeled [selector] (.getParent (ui/first-node selector)))

(defn- fill-hex [selector] (ui/fill-hex (ui/first-node selector)))

(defn- outline
  [selector]
  (let [^Region region (ui/first-node selector)]
    (ui/on-fx-thread
     #(do (.applyCss region)
          (when-let [^BorderStroke s (some-> region .getBorder .getStrokes first)]
            {:color (ui/color-hex (.getTopStroke s))
             :dashed? (boolean (seq (.getDashArray (.getTopStyle s))))})))))

(defn- opacity [selector]
  (let [^Region region (ui/first-node selector)]
    (ui/on-fx-thread #(do (.applyCss region) (.getOpacity region)))))

(defn- hovered? [selector]
  (let [^Region region (ui/first-node selector)]
    (ui/on-fx-thread #(.isHover region))))

(defn- move-away!
  ([robot] (move-away! robot "#grid-cell-0-0" "#grid-cell-0-1"))
  ([robot & cells]
   (ui/wait-for! #(some? (ui/first-node "#grid-tab")))
   (.moveTo ^FxRobotInterface robot (ui/first-node "#grid-tab"))
   (ui/wait-for! #(not-any? (fn [cell] (hovered? cell)) cells))))

(deftest filled-cell-differs-from-empty-test
  (let [robot (ui/robot)]
    (ui/assert-visible! "#grid-cell-0-0")
    (move-away! robot)
    (is (= "#3D3D3D" (fill-hex "#grid-cell-0-1")) "an empty cell")
    (is (= "#505050" (fill-hex "#grid-cell-0-0")) "a cell with a cue")
    (ui/hover! robot "#grid-cell-0-0")
    (ui/wait-for! #(hovered? "#grid-cell-0-0"))
    (is (= "#656565" (fill-hex "#grid-cell-0-0")) "a cell with a cue, hovered")))

(deftest playing-cell-stays-blue-on-hover-test
  (let [robot (ui/robot)]
    (ui/assert-visible! "#grid-cell-0-0")
    (move-away! robot)
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-0" "grid-cell-active"))
    (ui/wait-for! #(hovered? "#grid-cell-0-0"))
    (is (= "#4992DB" (fill-hex "#grid-cell-0-0")) "playing, hovered")
    (is (< (Math/abs (- 0.9 (opacity "#grid-cell-0-0"))) 1e-6))
    (move-away! robot)
    (is (= "#4992DB" (fill-hex "#grid-cell-0-0")) "playing")
    (is (= 1.0 (opacity "#grid-cell-0-0")))))

(deftest held-cell-has-an-outline-and-no-fill-test
  (let [robot (ui/robot)
        held {:color "#4992DB" :dashed? true}]
    (ui/assert-visible! "#grid-cell-0-0")
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-0" "grid-cell-active"))
    (events/dispatch! {:event/type :transport/stop})
    (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-0" "grid-cell-held"))
    (move-away! robot)
    (is (= "#505050" (fill-hex "#grid-cell-0-0")) "no blue fill: nothing draws it")
    (is (= held (outline "#grid-cell-0-0")) "a blue outline, dashed")
    (testing "hovered, it still looks held"
      (ui/hover! robot "#grid-cell-0-0")
      (ui/wait-for! #(hovered? "#grid-cell-0-0"))
      (is (= "#656565" (fill-hex "#grid-cell-0-0")))
      (is (= held (outline "#grid-cell-0-0"))))
    (testing "a selected cell's outline is solid"
      (ui/click! robot "#grid-cell-0-1")
      (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-1" "grid-cell-selected"))
      (move-away! robot)
      (is (= {:color "#4992DB" :dashed? false} (outline "#grid-cell-0-1")))
      (is (= held (outline "#grid-cell-0-0")) "selecting an empty cell resumes nothing"))))

(defn- cell-tooltip
  [selector]
  (let [cell (holder selector)]
    (ui/on-fx-thread #(some-> cell .getTooltip .getText))))

(defn- label-text [selector]
  (let [^Labeled label (ui/first-node selector)]
    (ui/on-fx-thread #(.getText label))))

(deftest effects-cell-on-and-off-look-different-test
  (let [robot (ui/robot)
        on? #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :active?))]
    (events/write-state! tg/with-fx [0 0] {:active? false
                                           :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}
                                                   {:id (random-uuid) :type :effect :effect-id :hue-shift :enabled? true :params {}}]})
    (ui/click! robot "#effects-tab")
    (ui/assert-visible! "#effects-cell-0-0")
    (move-away! robot "#effects-cell-0-0")
    (testing "off: filled like a cue cell, named by its first effect, the others in its tooltip"
      (is (= "#505050" (fill-hex "#effects-cell-0-0")))
      (is (= 1.0 (opacity "#effects-cell-0-0")))
      (ui/wait-for! #(= "scale +1" (label-text "#effects-cell-0-0 .grid-cell-label")))
      (is (= "scale +1" (label-text "#effects-cell-0-0 .grid-cell-label")))
      (is (= "scale\nhue shift" (cell-tooltip "#effects-cell-0-0"))))
    (testing "on: blue, hovered or not"
      (ui/click! robot "#effects-cell-0-0")
      (ui/wait-for! #(true? (on?)))
      (ui/wait-for! #(ui/has-style-class? "#effects-cell-0-0" "grid-cell-active"))
      (ui/wait-for! #(hovered? "#effects-cell-0-0"))
      (is (= "#4992DB" (fill-hex "#effects-cell-0-0")) "on, hovered")
      (move-away! robot "#effects-cell-0-0")
      (is (= "#4992DB" (fill-hex "#effects-cell-0-0")) "on")
      (is (= 1.0 (opacity "#effects-cell-0-0"))))
    (testing "off again"
      (ui/click! robot "#effects-cell-0-0")
      (ui/wait-for! #(false? (on?)))
      (ui/wait-for! #(not (ui/has-style-class? "#effects-cell-0-0" "grid-cell-active")))
      (ui/wait-for! #(hovered? "#effects-cell-0-0"))
      (is (= "#656565" (fill-hex "#effects-cell-0-0")) "off, hovered")
      (move-away! robot "#effects-cell-0-0")
      (is (= "#505050" (fill-hex "#effects-cell-0-0"))))))

(defn- recorded-click!
  [robot selector]
  (let [sent (atom [])]
    (with-redefs [events/dispatch! #(swap! sent conj %)]
      (ui/click! robot selector))
    (move-away! robot selector)
    @sent))

(defn- handled!
  [& events]
  (run! events/dispatch! events)
  (is (events/flush!)))

(defn- edit-marks
  []
  (let [s (state/get-raw-state)]
    [(count (get-in s [:history :undo-stack])) (get-in s [:project :dirty?])]))

(deftest primary-click-resolves-current-cue-test
  (let [robot (ui/robot)
        A [2 1]
        cell "#grid-cell-2-1"
        circle {:id (random-uuid) :type :preset :preset-id :circle :enabled? true :params {} :effects []}
        click {:event/type :grid/trigger-cell :col 2 :row 1}
        cue #(get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) A))]
    (ui/assert-visible! cell)
    (testing "shown empty, filled before the click is handled: the click plays the cue there"
      (ui/wait-for! #(ui/has-style-class? cell "grid-cell-empty"))
      (let [clicks (recorded-click! robot cell)
            items [{:id (random-uuid) :type :group :name "Group" :enabled? false :items [circle]}]]
        (is (= [click] clicks) "the cell's coordinate, and nothing it showed")
        (is (nil? (cue)))
        (events/write-state! tg/with-cue A {:items []})
        (handled! {:event/type :chain/set-items :domain :cue-chains :entity-key (tg/sid A) :items items})
        (ui/wait-for! #(seq (:items (cue))))
        (apply handled! clicks)
        (ui/wait-for! #(and (ui/has-style-class? cell "grid-cell-active")
                            (ui/has-style-class? cell "grid-cell-content")))
        (is (= "circle" (label-text (str cell " .grid-cell-label"))) "one preset, the circle")
        (testing "the same click again stops it"
          (apply handled! clicks)
          (ui/wait-for! #(not (ui/has-style-class? cell "grid-cell-active"))))))
    (testing "shown with a cue, cleared before the click is handled: the click only selects the cell"
      (events/write-state! tg/with-cue A {:items [circle]})
      (handled! {:event/type :grid/trigger-cell :col 0 :row 0})
      (ui/wait-for! #(and (ui/has-style-class? cell "grid-cell-content")
                          (ui/has-style-class? "#grid-cell-0-0" "grid-cell-active")))
      (let [clicks (recorded-click! robot cell)]
        (is (= [click] clicks) "the same click as the empty cell's")
        (handled! {:event/type :grid/clear-cell :col 2 :row 1})
        (ui/wait-for! #(nil? (cue)))
        (apply handled! clicks)
        (ui/wait-for! #(and (ui/has-style-class? cell "grid-cell-selected")
                            (ui/has-style-class? cell "grid-cell-empty")))
        (is (not (ui/has-style-class? cell "grid-cell-active")))
        (is (ui/has-style-class? "#grid-cell-0-0" "grid-cell-active"))))))

(def ^:private !native-starts
  (atom 0))

(defn- start!
  ([node] (start! node :ok))
  ([node how]
   (with-redefs-fn {#'dd/open-dragboard!
                    (fn [_ modes]
                      (swap! !native-starts inc)
                      (case how
                        :ok (ui/test-dragboard {} modes)
                        :refuse (ui/test-dragboard {} modes :put? false)
                        :throw (throw (UnsupportedOperationException. "no drag-and-drop here"))))}
     #(ui/fire-drag-detected! node))))

(deftest held-cue-plays-while-the-pad-is-held-test
  (let [robot (ui/robot)
        A [2 1]
        cell "#grid-cell-2-1"
        circle {:id (random-uuid) :type :preset :preset-id :circle :enabled? true :params {} :effects []}
        playing? #(contains? (get-in (state/get-raw-state) [:playback :active-cues]) (tg/k A))]
    (events/write-state! tg/with-cue A {:items [circle]})
    (testing "the cue editor's Trigger picker offers While held"
      (events/dispatch! {:event/type :cue-chain/open-editor :col 2 :row 1})
      (ui/wait-for! #(some? (ui/query "#cue-trigger-mode")))
      (ui/select! robot "#cue-trigger-mode" "While held")
      (ui/wait-for! #(= :held (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) A :trigger-mode))))
      (handled! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor}))
    (testing "the pad's press plays it, its release stops it, the click after plays nothing"
      (ui/press-node! robot cell)
      (ui/wait-for! #(and (playing?) (ui/has-style-class? cell "grid-cell-active")))
      (ui/release-node! robot cell)
      (ui/wait-for! #(not (ui/has-style-class? cell "grid-cell-active")))
      (is (events/flush!))
      (is (not (playing?)))
      (is (= A (get-in (state/get-raw-state) [:grid :selected-cell]))))
    (testing "a drag from the pad: the drag's end stops it"
      (ui/press-node! robot cell)
      (ui/wait-for! playing?)
      (start! (ui/first-node cell))
      (ui/fire-drag-done! (ui/first-node cell) TransferMode/MOVE)
      (ui/wait-for! #(not (playing?)))
      (ui/release-node! robot cell))
    (testing "set back to Toggle: the click toggles it on"
      (handled! {:event/type :cue-chain/set-trigger-mode :col 2 :row 1 :fx/event {:id :toggle}})
      (ui/mouse-click! robot cell)
      (ui/wait-for! playing?))))

(defn- menu-texts [selector] (ui/menu-texts (holder selector)))

(deftest ^:os-specific cell-menus-name-the-platform-shortcut-test
  (let [robot (ui/robot)
        mac? (str/includes? (str/lower-case (System/getProperty "os.name")) "mac")
        [copy paste] (if mac? ["⌘C" "⌘V"] ["Ctrl+C" "Ctrl+V"])]
    (ui/assert-visible! "#grid-cell-0-0")
    (testing "a cue cell, and an empty one"
      (is (= ["Edit Cue..." (str "Copy Cue (" copy ")") (str "Paste Cue (" paste ")")]
             (take 3 (menu-texts "#grid-cell-0-0"))))
      (is (some #{(str "Paste Cue (" paste ")")} (menu-texts "#grid-cell-0-1"))))
    (testing "an effects cell"
      (ui/click! robot "#effects-tab")
      (ui/assert-visible! "#effects-cell-0-0")
      (is (= ["Edit Effect Chain..." (str "Copy Effects (" copy ")") (str "Paste Effects (" paste ")")]
             (take 3 (menu-texts "#effects-cell-0-0")))))
    (is (not-any? #(str/includes? % (if mac? "Ctrl+" "⌘"))
                  (concat (menu-texts "#effects-cell-0-0") (menu-texts "#effects-cell-1-1"))))))

(defn- paste-cue-disabled?
  [selector]
  (let [items (ui/menu-items (holder selector))]
    (ui/on-fx-thread #(some (fn [^MenuItem item]
                              (when (str/starts-with? (str (.getText item)) "Paste Cue")
                                (.isDisable item)))
                            items))))

(deftest ^:os-specific empty-cell-menu-has-no-timeline-item-test
  (ui/assert-visible! "#grid-cell-0-1")
  (testing "an empty cell offers a cue, never a timeline"
    (let [texts (menu-texts "#grid-cell-0-1")]
      (is (some #{"Create Cue"} texts))
      (is (not-any? #(str/includes? % "Timeline") texts) (pr-str texts))))
  (testing "a cue cell neither"
    (is (not-any? #(str/includes? % "Timeline") (menu-texts "#grid-cell-0-0"))))
  (testing "a timeline in the slot greys Paste Cue out"
    (events/write-state! assoc-in [:ui :clipboard]
                         {:type :cue-chain :copied-at 1
                          :data {:items [{:type :preset :preset-id :circle :timeline/start 0.0}]}})
    (ui/sync-fx!)
    (ui/wait-for! #(true? (paste-cue-disabled? "#grid-cell-0-1")))
    (is (true? (paste-cue-disabled? "#grid-cell-0-1")))
    (is (true? (paste-cue-disabled? "#grid-cell-0-0")))))

(defn- bounds [selector] (ui/scene-bounds (ui/first-node selector)))

(defn- size-of [selector]
  (let [[x0 y0 x1 y1] (bounds selector)] [(- x1 x0) (- y1 y0)]))

(defn- centre [selector]
  (let [[x0 y0 x1 y1] (bounds selector)] [(/ (+ x0 x1) 2) (/ (+ y0 y1) 2)]))

(defn- font-size [selector]
  (let [^Labeled label (ui/first-node selector)]
    (ui/on-fx-thread #(do (.applyCss label) (.getSize (.getFont label))))))

(defn- cells-span-the-grid?
  []
  (let [[_ _ area-right _] (bounds "#grid-area")
        [_ _ cell-right _] (bounds "#grid-cell-7-0")]
    (<= 7.5 (- area-right cell-right) 16)))

(defn- in-view?
  [col row]
  (let [[x0 y0 x1 y1] (bounds (str "#grid-cell-" col "-" row))
        [divider-x _ _ _] (bounds ".split-pane-divider")
        [_ status-y _ _] (bounds "#status-bar")]
    (and (<= 0 x0) (<= x1 divider-x) (<= 0 y0) (<= y1 status-y))))

(defn- at-window-size
  [w h]
  (ui/set-size! (ui/main-window) w h)
  (ui/wait-for! cells-span-the-grid?)
  {:cell (size-of "#grid-cell-0-0")
   :font (font-size "#grid-cell-0-0 .grid-cell-label")
   :in-view? (every? true? (for [col (range 8) row (range 4)] (in-view? col row)))
   :number-8 (first (centre "#grid-column-number-7"))
   :column-8 (first (centre "#grid-cell-7-0"))
   :letter-d (second (centre "#grid-row-letter-3"))
   :row-d (second (centre "#grid-cell-0-3"))})

(deftest ^:os-specific cells-grow-with-the-window-test
  (ui/assert-visible! "#grid-cell-7-3")
  (let [small (at-window-size 1024 700)
        large (at-window-size 1680 990)
        width (comp first :cell)]
    (testing "the 8×4 cells show whole from 1024×700 up"
      (is (:in-view? small))
      (is (:in-view? large)))
    (testing "the cells grow with the window, never under 64×48"
      (is (< (width small) (width large)))
      (is (<= 64 (width small)))
      (is (<= 48 (second (:cell small)))))
    (testing "so does their text, 12 to 16 px"
      (is (<= 12 (:font small) (:font large) 16))
      (is (< (:font small) (:font large))))
    (testing "the column numbers and row letters stay on their cells"
      (doseq [at [small large]]
        (is (< (Math/abs (- (:number-8 at) (:column-8 at))) 1))
        (is (< (Math/abs (- (:letter-d at) (:row-d at))) 1))))))

(defn- divider-position []
  (let [^SplitPane split (ui/first-node "#main-split")]
    (ui/on-fx-thread #(first (.getDividerPositions split)))))

(defn- remembered-split []
  (get-in (state/get-raw-state) [:config :window :grid-split]))

(deftest ^:os-specific split-position-is-remembered-test
  (let [robot (ui/robot)
        near? (fn [a b] (< (Math/abs (- a b)) 0.002))]
    (ui/assert-visible! "#grid-cell-0-0")
    (move-away! robot)
    (testing "a layout pass that moves the divider is not remembered"
      (let [before (divider-position)]
        (at-window-size 1400 900)
        (is (not (near? before (divider-position))) "the resize moved it")
        (is (nil? (remembered-split)))))
    (testing "a drag of the divider is remembered once it is let go"
      (let [before (divider-position)
            let-go! (ui/fire-drag! (ui/first-node ".split-pane-divider") -200 0 :hold? true)]
        (ui/wait-for! #(< (divider-position) (- before 0.1)))
        (is (nil? (remembered-split)) "not while the mouse holds it")
        (let-go!)
        (ui/wait-for! #(some? (remembered-split)))
        (is (near? (remembered-split) (divider-position)))
        (is (empty? (get-in (state/get-raw-state) [:history :undo-stack])) "a preference, not an edit to undo")
        (ui/wait-for! cells-span-the-grid?)))
    (testing "the divider is back where it was left after another tab"
      (ui/click! robot "#projectors-tab")
      (ui/wait-for! #(nil? (ui/first-node "#main-split")))
      (ui/click! robot "#grid-tab")
      (ui/wait-for! #(some? (ui/first-node "#main-split")))
      (ui/wait-for! #(near? (remembered-split) (divider-position)))
      (is (near? (remembered-split) (divider-position))))))

(defn- click-in-submenu!
  [robot selector]
  (ui/wait-for! #(ui/visible? selector))
  (.clickOn ^FxRobot robot (ui/first-node selector) Motion/HORIZONTAL_FIRST (into-array MouseButton [MouseButton/PRIMARY]))
  (ui/sync-fx!))

(deftest new-tap-reaction-on-an-effects-cell-test
  (testing "an empty effects cell's menu makes it a tap reaction, on: no vibes needed"
    (let [robot (ui/robot)
          cell #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [2 1]))]
      (ui/click! robot "#effects-tab")
      (ui/assert-visible! "#effects-cell-2-1")
      (ui/right-click-node! robot (ui/first-node "#effects-cell-2-1"))
      (ui/click! robot "#new-reaction-menu")
      (ui/wait-for! #(ui/visible? "#new-reaction-punch-size"))
      (is (= 10 (count (filter #(let [id (str (.getId ^Node %))]
                                  (and (.startsWith id "new-reaction-") (not= "new-reaction-menu" id)))
                               (ui/query-all ".menu-item"))))
          "the ten templates, under their roles")
      (click-in-submenu! robot "#new-reaction-punch-size")
      (ui/wait-for! #(= "Punch size" (:name (cell))))
      (is (true? (:active? (cell))))
      (is (= [:scale] (mapv :effect-id (:items (cell)))))
      (is (= :envelope (get-in (cell) [:items 0 :params :x-scale :type])))
      (ui/wait-for! #(ui/has-style-class? "#effects-cell-2-1" "grid-cell-active"))
      (ui/wait-for! #(= "Punch size" (label-text "#effects-cell-2-1 .grid-cell-label")))
      (testing "a cell with effects doesn't offer it"
        (ui/right-click-node! robot (ui/first-node "#effects-cell-2-1"))
        (ui/wait-for! #(seq (ui/query-all ".context-menu")))
        (is (empty? (ui/query-all "#new-reaction-menu")))
        (ui/press! robot KeyCode/ESCAPE)))))

(defn- menu-ids [selector]
  (let [items (ui/menu-items (holder selector))]
    (ui/on-fx-thread #(into [] (keep (fn [^MenuItem item] (.getId item))) items))))

(defn- fire-menu-item!
  [selector text]
  (is (some? (ui/fire-menu-item! (holder selector) {:text text})) (str "a menu item " (pr-str text))))

(defn- drags-started
  [selector]
  (let [started (atom [])]
    (with-redefs [dd/start-drag! (fn [_ drag-type payload modes]
                                   (swap! started conj [drag-type payload (vec modes)])
                                   nil)]
      (ui/fire-drag-detected! (ui/first-node selector)))
    @started))

(deftest ^:os-specific disabled-effect-cell-keeps-menu-and-drag-in-sync-test
  (let [robot (ui/robot)
        reroute {:id #uuid "88888888-0000-0000-0000-000000000003" :effect-id :reroute :enabled? true
                 :params {:table {:auto/left :auto/right}}}
        tree {:active? false
              :items [{:id #uuid "88888888-0000-0000-0000-000000000001" :type :group :name "Outer"
                       :items [{:id #uuid "88888888-0000-0000-0000-000000000002" :type :group :name "Off" :enabled? false
                                :items [reroute
                                        {:id #uuid "88888888-0000-0000-0000-000000000004" :effect-id :scale
                                         :enabled? true :params {}}]}]}]}
        effects-cell #(tg/fx-at (state/get-raw-state) [%1 %2])
        source "#effects-cell-2-1"
        neighbour "#effects-cell-3-1"
        groups "#effects-cell-4-1"]
    (events/write-state! #(-> %
                              (tg/with-fx [2 1] tree)
                              (tg/with-fx [4 1] {:items [{:id #uuid "88888888-0000-0000-0000-000000000005" :type :group
                                                  :name "Empty" :items []}]})))
    (ui/click! robot "#effects-tab")
    (ui/assert-visible! source)
    (testing "it looks filled, named by what it stores, both effects in its tooltip"
      (ui/wait-for! #(ui/has-style-class? source "grid-cell-content"))
      (ui/wait-for! #(= "reroute +1" (label-text (str source " .grid-cell-label"))))
      (is (= "Reroute: Left → Right\nscale" (cell-tooltip source))))
    (testing "it offers no New menu: it isn't empty; the empty cell beside it offers both"
      (is (not-any? #{"new-reaction-menu" "new-reroute-cell"} (menu-ids source)))
      (is (ui/has-style-class? neighbour "grid-cell-empty"))
      (is (every? (set (menu-ids neighbour)) ["new-reaction-menu" "new-reroute-cell"])))
    (testing "Edit opens the tree it stores"
      (fire-menu-item! source "Edit Effect Chain...")
      (ui/wait-for! #(= [true 2 1] ((juxt :open? :col :row) (get-in (state/get-raw-state) [:ui :dialogs :effect-chain-editor]))))
      (ui/wait-for! #(= ["Reroute" "Scale"] (ui/texts ".chain-item-name")))
      (is (= ["Outer" "Off"] (ui/texts ".group-name-label")))
      (is (= tree (effects-cell 2 1)))
      (events/dispatch! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
      (ui/wait-for! #(empty? (ui/query-all ".chain-item"))))
    (testing "a drag starts from it, as a move, and not from the empty cell"
      (let [drags (drags-started source)]
        (is (= [[:effects-cell {:col 2 :row 1} [TransferMode/MOVE]]] drags))
        (is (= [] (drags-started neighbour)))
        (testing "; dropped on that cell, the whole tree moves there"
          (let [[[drag-type payload]] drags]
            (is (:completed? (ui/fire-drop! (ui/first-node neighbour) (dd/drag-content drag-type payload) 20 20
                                            :mode TransferMode/MOVE)))
            (ui/wait-for! #(and (nil? (effects-cell 2 1)) (= tree (effects-cell 3 1))))
            (ui/wait-for! #(= "reroute +1" (label-text (str neighbour " .grid-cell-label"))))
            (ui/wait-for! #(and (= "" (label-text (str source " .grid-cell-label")))
                                (ui/has-style-class? source "grid-cell-empty")))
            (is (ui/has-style-class? neighbour "grid-cell-content"))))))
    (testing "a cell of groups only is occupied too: filled, named so, no New menu, and it can be dragged"
      (ui/wait-for! #(= "Groups only" (label-text (str groups " .grid-cell-label"))))
      (is (ui/has-style-class? groups "grid-cell-content"))
      (is (not-any? #{"new-reaction-menu" "new-reroute-cell"} (menu-ids groups)))
      (is (= [[:effects-cell {:col 4 :row 1} [TransferMode/MOVE]]] (drags-started groups))))
    (testing "the Vibes picker's effect cells say the same"
      (ui/click! robot "#vibes-tab")
      (ui/wait-for! #(= :vibes (get-in (state/get-raw-state) [:ui :active-tab])))
      (ui/click! robot "#vibe-tab-background")
      (ui/click! robot "#vibe-slot-fx")
      (ui/wait-for! #(= "Groups only" (label-text "#pick-fx-cell-4-1 .grid-cell-label")))
      (is (= "reroute +1" (label-text "#pick-fx-cell-3-1 .grid-cell-label")))
      (is (ui/has-style-class? "#pick-fx-cell-3-1" "grid-cell-content"))
      (is (ui/has-style-class? "#pick-fx-cell-2-1" "grid-cell-empty")))))

(defn- key-press!
  [id]
  (router/dispatch! {:type :trigger :source :keyboard :id id :state :pressed
                     :timestamp (System/currentTimeMillis)}))

(defn- trigger-marks
  [selector]
  {:learn? (boolean (seq (ui/query-all (str selector " .grid-cell-learning-badge"))))
   :trigger? (boolean (seq (ui/query-all (str selector " .grid-cell-trigger-indicator"))))
   :menu (let [items (ui/menu-items (holder selector))]
           (ui/on-fx-thread #(into [] (keep (fn [^MenuItem item]
                                              (when (and (re-find #"-(learn|cancel-learn|clear)$" (str (.getId item)))
                                                         (not (.isDisable item)))
                                                (.getText item))))
                                   items)))})

(deftest cell-learn-and-trigger-badges-follow-the-target-test
  (let [robot (ui/robot)
        learning #(:target (learn-attempt/binding-attempt (state/get-raw-state)))
        bound (fn [id] (some-> (get-in (state/get-raw-state) [:config :input :trigger-map {:source :keyboard :id id}])
                               (select-keys [:type :target])))
        offers? (fn [cell text] (some #{text} (:menu (trigger-marks cell))))
        clear-text #(str "Clear Control (Key " (str/upper-case (name %)) ")")
        learn! (fn [cell target-of id]
                 (fire-menu-item! cell "Learn Control…")
                 (ui/wait-for! #(and (= (target-of) (learning)) (offers? cell "Cancel Learning")))
                 (key-press! id)
                 (ui/wait-for! #(and (nil? (learning)) (= (target-of) (bound id))))
                 (ui/wait-for! #(offers? cell (clear-text id))))
        clear! (fn [cell id]
                 (fire-menu-item! cell (clear-text id))
                 (ui/wait-for! #(nil? (bound id))))
        cue-a2 "#grid-cell-1-0"
        fx-a2 "#effects-cell-1-0"]
    (try
      (testing "the Grid tab: the waiting cell shows LEARN, and its Cancel ends its learn"
        (ui/assert-visible! cue-a2)
        (fire-menu-item! cue-a2 "Learn Control…")
        (ui/wait-for! #(= {:learn? true :trigger? false :menu ["Learn Control…" "Cancel Learning"]} (trigger-marks cue-a2)))
        (fire-menu-item! cue-a2 "Cancel Learning")
        (ui/wait-for! #(nil? (learning)))
        (ui/wait-for! #(= {:learn? false :trigger? false :menu ["Learn Control…"]} (trigger-marks cue-a2))))
      (testing "the Grid tab: a learn from cue A2's menu, then a key press: ⚡"
        (learn! cue-a2 (constantly {:type :trigger-cue :target (tg/ck 1 0)}) :h)
        (ui/wait-for! #(= {:learn? false :trigger? true :menu ["Learn Control…" "Clear Control (Key H)"]} (trigger-marks cue-a2))))
      (testing "the Effects tab: the effects cell at the same place learns a key of its own"
        (ui/click! robot "#effects-tab")
        (ui/assert-visible! fx-a2)
        (learn! fx-a2 #(hash-map :type :trigger-effect :target (tg/fx-key-at (state/get-raw-state) [1 0])) :j)
        (clear! fx-a2 :j)
        (is (= {:type :trigger-cue :target (tg/ck 1 0)} (bound :h)) "the cue's key stays"))
      (testing "back on the Grid tab: cue A2 keeps its Clear until its own"
        (ui/click! robot "#grid-tab")
        (ui/assert-visible! cue-a2)
        (ui/wait-for! #(offers? cue-a2 (clear-text :h)))
        (clear! cue-a2 :h))
      (finally
        (when (learning)
          (events/dispatch! (merge {:event/type :input/cancel-learn}
                                   (select-keys (learn-attempt/active-learn (state/get-raw-state)) [:learn-id :document-id])))
          (events/flush!))))))

(defn- format-of
  [drag-type]
  (key (first (dd/drag-content drag-type {}))))

(defn- hidden
  [drag-type]
  (doto (ClipboardContent.) (.put (format-of drag-type) nil)))

(defn- native
  [drag-type v]
  (doto (ClipboardContent.) (.put (format-of drag-type) v)))

(defn- main-scene ^Scene [] (.getScene (ui/main-window)))

(defn- kept
  [^Scene scene]
  (ui/on-fx-thread #(some-> (.get (.getProperties scene) ::dd/active-drag)
                            (select-keys [:source :drag-type]))))

(defn- doc
  [chains]
  (is (events/flush!))
  (let [[undo dirty?] (edit-marks)
        s (state/get-raw-state)]
    {:cells (let [layout (if (= :cue-chains chains) :cues :effects)]
              (update-vals (get-in s [:grid layout]) #(get-in s [:chains chains %])))
     :undo undo :dirty? dirty?}))

(defn- cue [preset-id]
  {:items [{:id (random-uuid) :type :preset :preset-id preset-id :enabled? true :params {} :effects []}]})

(defn- fx [effect-id]
  {:active? false :items [{:id (random-uuid) :type :effect :effect-id effect-id :enabled? true :params {}}]})

(def ^:private grids
  [{:tab "#grid-tab" :prefix "grid" :chains :cue-chains :drag-type :grid-cell :other :effects-cell
    :a (cue :circle) :b (cue :wave)}
   {:tab "#effects-tab" :prefix "effects" :chains :effect-chains :drag-type :effects-cell :other :grid-cell
    :a (fx :scale) :b (fx :rotation)}])

(def ^:private refused {:accepted? true :completed? false})
(def ^:private ignored {:accepted? false :completed? false})
(def ^:private moved {:accepted? true :completed? true})

(deftest ^:os-specific hidden-cell-drop-requires-its-live-source-test
  (let [robot (ui/robot)]
    (doseq [{:keys [tab prefix chains drag-type other a b]} grids]
      (testing (str "the " prefix " grid:")
        (let [sel (fn [col row] (format "#%s-cell-%d-%d" prefix col row))
              cell (fn [col row] (ui/first-node (sel col row)))
              drop! (fn [[col row] content & opts]
                      (apply ui/fire-drop! (cell col row) content 20 20 :mode TransferMode/MOVE opts))
              payload (fn [col row] (dd/encode-drag-payload drag-type {:col col :row row}))]
          (events/write-state! #(let [[with layout] (if (= :cue-chains chains) [tg/with-cue :cues] [tg/with-fx :effects])]
                                  (-> %
                                      (with [2 1] a)
                                      (with [5 0] b)
                                      (grid-layout/delete layout [7 3])
                                      (grid-layout/delete layout [6 3])
                                      (grid-layout/delete layout [6 2]))))
          (ui/click! robot tab)
          (ui/wait-for! #(and (ui/has-style-class? (sel 2 1) "grid-cell-content")
                              (ui/has-style-class? (sel 7 3) "grid-cell-empty")))
          (let [A (cell 2 1)]
            (start! A)
            (is (= {:source A :drag-type drag-type} (kept (main-scene))) "A's drag, kept on its scene")
            (testing " hidden, from no origin or another node, or not this grid's: nothing"
              (let [before (doc chains)]
                (is (= refused (drop! [7 3] (hidden drag-type))) "no gesture source: a drag from outside")
                (is (= refused (drop! [7 3] (hidden drag-type) :gesture-source (cell 0 1))) "another cell")
                (is (= ignored (drop! [7 3] (dd/drag-content other {:col 2 :row 1}) :gesture-source A))
                    "the other grid's")
                (is (= before (doc chains)))))
            (testing " a readable board is the payload, whatever A's drag keeps"
              (let [before (doc chains)]
                (is (= refused (drop! [7 3] (native drag-type "{") :gesture-source A)))
                (is (= before (doc chains)) "an unreadable one is none: never A's")
                (is (= moved (drop! [7 3] (native drag-type (payload 5 0)) :gesture-source A)))
                (let [after (doc chains)]
                  (is (= [b nil a] (map (:cells after) [[7 3] [5 0] [2 1]])) "the board's cell moved, not A")
                  (is (= [(inc (:undo before)) true] [(:undo after) (:dirty? after)]) "one undo step, unsaved"))))
            (testing " hidden, from A itself: A's cell moves once; A's done ends it"
              (let [before (doc chains)]
                (is (= moved (drop! [6 3] (hidden drag-type) :gesture-source A)))
                (let [after (doc chains)]
                  (is (= [a nil] (map (:cells after) [[6 3] [2 1]])))
                  (is (= (dissoc (:cells before) [2 1]) (dissoc (:cells after) [6 3])) "no other cell changed")
                  (is (= (inc (:undo before)) (:undo after)) "one undo step")
                  (ui/wait-for! #(ui/has-style-class? (sel 2 1) "grid-cell-empty"))
                  (ui/fire-drag-done! A TransferMode/MOVE)
                  (is (not (fixtures/drag-kept? (main-scene))) "A's emptied cell still ends its drag")
                  (is (= refused (drop! [6 2] (hidden drag-type) :gesture-source A))
                      "the same hidden drop again: offered, never completed")
                  (is (= after (doc chains))))))))))))

(deftest ^:os-specific done-detach-and-failed-start-retire-only-the-origin-test
  (let [robot (ui/robot)
        stage ^Stage (ui/main-window)
        scene (main-scene)
        a (cue :circle) b (cue :star)
        sel (fn [col row] (format "#grid-cell-%d-%d" col row))
        cell (fn [col row] (ui/first-node (sel col row)))
        hidden-drop (fn [origin [col row]]
                      (ui/fire-drop! (cell col row) (hidden :grid-cell) 20 20
                                     :mode TransferMode/MOVE :gesture-source origin))]
    (events/write-state! #(-> %
                              (tg/with-cue [2 1] a)
                              (tg/with-cue [4 2] b)))
    (ui/wait-for! #(ui/has-style-class? (sel 4 2) "grid-cell-content"))
    (testing "the source's done ends its drag: dropped (MOVE), or cancelled or released on nothing (no mode)"
      (let [A (cell 2 1)
            before (doc :cue-chains)]
        (doseq [mode [TransferMode/MOVE nil]]
          (start! A)
          (is (fixtures/drag-kept? scene))
          (ui/fire-drag-done! A mode)
          (is (not (fixtures/drag-kept? scene)) (str "nothing kept after " (or mode "a cancel")))
          (is (= refused (hidden-drop A [7 3]))))
        (is (= before (doc :cue-chains)) "and nothing edited")))
    (testing "rendered again in between, the source still ends its drag"
      (let [A (cell 2 1)]
        (start! A)
        (events/write-state! tg/assoc-cue-in [2 1] [:name] "Renamed")
        (ui/wait-for! #(= "Renamed" (label-text (str (sel 2 1) " .grid-cell-label"))))
        (is (identical? A (cell 2 1)) "the same node")
        (is (= {:source A :drag-type :grid-cell} (kept scene)))
        (ui/fire-drag-done! A nil)
        (is (not (fixtures/drag-kept? scene)))))
    (testing "B's drag after A's of the same type; A's cleanup again leaves B's alone"
      (let [A (cell 2 1) B (cell 4 2)]
        (start! A)
        (ui/fire-drag-done! A nil)
        (start! B)
        (ui/fire-drag-done! A nil)
        (is (= {:source B :drag-type :grid-cell} (kept scene)))
        (is (= refused (hidden-drop A [7 3])) "A's drag is over")
        (is (= moved (hidden-drop B [7 3])))
        (is (events/flush!))
        (is (= [b nil] (map #(get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) %)) [[7 3] [4 2]])) "B's cell moved")
        (ui/fire-drag-done! B TransferMode/MOVE)
        (is (not (fixtures/drag-kept? scene)))))
    (testing "a start that fails keeps nothing, and the drag before it ended"
      (let [A (cell 2 1) C (cell 0 0)]
        (doseq [how [:throw :refuse]]
          (start! A)
          (is (fixtures/drag-kept? scene))
          (start! C how)
          (is (not (fixtures/drag-kept? scene)) (name how))
          (is (= refused (hidden-drop A [6 3])))
          (is (= refused (hidden-drop C [6 3]))))))
    (testing "the source leaves its scene, without a done: another tab"
      (let [A (cell 2 1)
            before (doc :cue-chains)]
        (start! A)
        (ui/click! robot "#projectors-tab")
        (ui/wait-for! #(nil? (ui/on-fx-thread (fn [] (.getScene ^Node A)))))
        (is (not (fixtures/drag-kept? scene)))
        (ui/click! robot "#grid-tab")
        (ui/wait-for! #(some? (cell 2 1)))
        (is (not (identical? A (cell 2 1))) "the tab's cells are new ones")
        (is (= refused (hidden-drop A [6 3])) "the old node supplies nothing")
        (is (not (fixtures/drag-kept? scene)))
        (is (= before (doc :cue-chains)))))
    (testing "the scene leaves its window, and is back"
      (let [A (cell 2 1)]
        (start! A)
        (ui/on-fx-thread #(do (.setScene stage (Scene. (Group.))) (.setScene stage scene)))
        (is (not (fixtures/drag-kept? scene)))
        (is (= refused (hidden-drop A [6 3])))))
    (testing "the window hides, and shows again"
      (let [A (cell 2 1)]
        (start! A)
        (ui/on-fx-thread #(.hide stage))
        (is (not (fixtures/drag-kept? scene)))
        (ui/on-fx-thread #(.show stage))
        (ui/wait-for! #(some? (ui/main-window)))
        (is (not (fixtures/drag-kept? scene)) "and nothing comes back")
        (is (= refused (hidden-drop A [6 3])))))
    (testing "an empty cell starts no drag"
      (reset! !native-starts 0)
      (start! (cell 1 1))
      (is (zero? @!native-starts))
      (is (not (fixtures/drag-kept? scene))))
    (testing "the Vibes picker's cells have no drag handlers at all, and still take clicks"
      (let [library #(get-in (state/get-raw-state) [:config :vibes :library])]
        (ui/click! robot "#vibes-tab")
        (ui/wait-for! #(some? (ui/first-node "#pick-cell-5-0")))
        (let [pick (ui/first-node "#pick-cell-5-0")
              before (library)]
          (is (= [nil nil nil nil]
                 (ui/on-fx-thread #(vector (.getOnDragDetected pick) (.getOnDragDone pick)
                                           (.getOnDragOver pick) (.getOnDragDropped pick)))))
          (ui/click! robot "#pick-cell-5-0")
          (ui/wait-for! #(not= before (library))))))))

(defn- escape-drag!
  [^FxRobot robot ^Node source ^Node target]
  (.moveTo robot source)
  (.press robot (into-array MouseButton [MouseButton/PRIMARY]))
  (.moveBy robot 12.0 0.0)
  (.moveTo robot target)
  (ui/sync-fx!)
  (ui/press! robot KeyCode/ESCAPE)
  (.release robot (into-array MouseButton [MouseButton/PRIMARY]))
  (ui/sync-fx!))

(deftest ^:os-specific native-cell-drag-clears-on-drop-and-escape-test
  (if (ui/headless?)
    (log/info "Skipping native-cell-drag-clears-on-drop-and-escape-test: the headless glass platform can't run a real drag-and-drop (windowed only)")
    (let [robot (ui/robot)
          scene (main-scene)]
      (doseq [{:keys [tab prefix chains a]} grids]
        (testing (str "the " prefix " grid:")
          (let [sel (fn [col row] (format "#%s-cell-%d-%d" prefix col row))
                cell (fn [col row] (ui/first-node (sel col row)))
                at (fn [col row] (grid-layout/chain-at (state/get-raw-state) (if (= :cue-chains chains) :cues :effects) [col row]))]
            (events/write-state! #(let [[with layout] (if (= :cue-chains chains) [tg/with-cue :cues] [tg/with-fx :effects])]
                                    (-> %
                                        (with [2 1] a)
                                        (grid-layout/delete layout [7 3]))))
            (ui/click! robot tab)
            (ui/wait-for! #(ui/has-style-class? (sel 2 1) "grid-cell-content"))
            (testing " a drop moves the cell, and the source's done ends its drag"
              (ui/drag-node-to! robot (cell 2 1) (cell 7 3) 20 20)
              (ui/wait-for! 5000 #(= a (at 7 3)))
              (is (nil? (at 2 1)))
              (ui/wait-for! #(not (fixtures/drag-kept? scene))))
            (testing " Escape cancels it: nothing moves, nothing is kept"
              (let [before (doc chains)]
                (escape-drag! robot (cell 7 3) (cell 2 1))
                (ui/wait-for! #(not (fixtures/drag-kept? scene)))
                (is (= before (doc chains)))))
            (testing " released where nothing takes it: the same"
              (let [before (doc chains)]
                (ui/drag-node-to! robot (cell 7 3) (ui/first-node "#grid-hint") 5 5)
                (ui/wait-for! #(not (fixtures/drag-kept? scene)))
                (is (= before (doc chains)))))))))))

(defn- grid-scrolls? []
  (let [^ScrollPane pane (ui/first-node "#grid-scroll")]
    (ui/on-fx-thread #(> (.getHeight (.getLayoutBounds (.getContent pane)))
                         (inc (.getHeight (.getViewportBounds pane)))))))

(defn- row-count []
  (count (take-while #(ui/first-node (str "#grid-row-letter-" %)) (range 27))))

(deftest grid-grows-downward-test
  (ui/assert-visible! "#grid-cell-0-0")
  (testing "a new show: 4 rows, nothing to scroll"
    (is (= 4 (row-count)))
    (is (false? (grid-scrolls?))))
  (testing "a cue pasted on the bottom row opens an empty row E under it"
    (fire-menu-item! "#grid-cell-0-0" (str "Copy Cue (" (shortcuts/shortcut-text :c) ")"))
    (fire-menu-item! "#grid-cell-3-3" (str "Paste Cue (" (shortcuts/shortcut-text :v) ")"))
    (ui/wait-for! #(= 5 (row-count)))
    (is (= "E" (label-text "#grid-row-letter-4")))
    (is (= 40 (count (ui/query-all ".grid-cell")))))
  (testing "a cue pasted on row E opens row F"
    (fire-menu-item! "#grid-cell-7-4" (str "Paste Cue (" (shortcuts/shortcut-text :v) ")"))
    (ui/wait-for! #(= 6 (row-count))))
  (testing "more rows than the tab holds scroll, and the cells keep their size"
    (let [before (size-of "#grid-cell-0-0")]
      (fire-menu-item! "#grid-cell-7-5" (str "Paste Cue (" (shortcuts/shortcut-text :v) ")"))
      (doseq [row (range 6 13)]
        (fire-menu-item! (str "#grid-cell-0-" row) (str "Paste Cue (" (shortcuts/shortcut-text :v) ")")))
      (ui/wait-for! #(= 14 (row-count)))
      (ui/wait-for! grid-scrolls?)
      (is (= before (size-of "#grid-cell-0-0")))
      (ui/scroll-into-view! "#grid-cell-7-13")
      (ui/wait-for! #(ui/visible? "#grid-cell-7-13"))))
  (testing "undo takes the rows away again"
    (dotimes [_ 10] (events/dispatch! {:event/type :edit/undo}))
    (ui/wait-for! #(= 4 (row-count)))
    (ui/wait-for! #(false? (grid-scrolls?)))))

(defn- save-to-project-disabled? []
  (let [^MenuItem item (ui/menu-item (holder "#grid-cell-0-0") {:id "save-cue-to-project-menu-item"})]
    (ui/on-fx-thread #(.isDisable item))))

(deftest save-cue-to-project-folder-test
  (ui/assert-visible! "#grid-cell-0-0")
  (testing "a show with no file has no folder to save into"
    (is (true? (save-to-project-disabled?))))
  (test-files/with-temp-dir "grid-save-cue"
    (fn [^File dir]
      (events/write-state! assoc-in [:project :current-file] (str (File. dir "Club.zip")))
      (ui/wait-for! #(false? (save-to-project-disabled?)))
      (fire-menu-item! "#grid-cell-0-0" "Save to Project Folder")
      (ui/wait-for! #(.isFile (File. dir "circle.edn")))
      (ui/wait-for! #(= (str "Saved circle as circle.edn in " (.getName dir) ".")
                        (get-in (state/get-raw-state) [:ui :notice :text])))
      (testing "the file loads back onto another cell"
        (events/dispatch! {:event/type :grid/drop-file :kind :cue :path (str (File. dir "circle.edn")) :col 4 :row 3})
        (ui/wait-for! #(ui/has-style-class? "#grid-cell-4-3" "grid-cell-content"))
        (is (= "circle" (label-text "#grid-cell-4-3 .grid-cell-label")))
        (ui/wait-for! #(= 5 (row-count)))))))

(defn- one-at-a-time-lit? [cell] (ui/has-style-class? cell "grid-cell-active"))

(deftest one-at-a-time-column-swaps-on-click-test
  (let [robot (ui/robot)
        circle {:type :preset :preset-id :circle :enabled? true :params {} :effects []}
        header "#grid-column-number-2"
        columns #(get-in (state/get-raw-state) [:grid :one-at-a-time])]
    (events/write-state! #(-> %
                              (tg/with-cue [2 0] {:items [(assoc circle :id (random-uuid))] :trigger-mode :toggle})
                              (tg/with-cue [2 1] {:items [(assoc circle :id (random-uuid))] :trigger-mode :toggle})))
    (ui/assert-text! header "3")
    (is (= "   One at a time" (.getText (ui/menu-item header {:id "grid-column-one-2"}))) "after the target rows, unticked")
    (testing "ticked in the column number's menu: the mark and the tooltip"
      (ui/fire-menu-item! header {:id "grid-column-one-2"})
      (ui/wait-for! #(= #{2} (columns)))
      (ui/assert-text! header "3 · 1×")
      (ui/wait-for! #(ui/has-style-class? header "grid-column-header-one"))
      (ui/wait-for! #(= "Column 3: no default (cues use the show default: All)\nPlays one cue at a time: a press stops the others here"
                        (ui/tooltip-text header)))
      (ui/wait-for! #(= "✓ One at a time" (.getText (ui/menu-item header {:id "grid-column-one-2"}))))
      (is (= "Set One at a Time" (history/undo-label (:history (state/get-raw-state))))))
    (testing "a click on A3, then on B3: B3 alone"
      (ui/click! robot "#grid-cell-2-0")
      (ui/wait-for! #(one-at-a-time-lit? "#grid-cell-2-0"))
      (ui/click! robot "#grid-cell-2-1")
      (ui/wait-for! #(and (one-at-a-time-lit? "#grid-cell-2-1") (not (one-at-a-time-lit? "#grid-cell-2-0")))))
    (testing "unticked: a click on A3 plays it beside B3"
      (ui/fire-menu-item! header {:id "grid-column-one-2"})
      (ui/wait-for! #(= #{} (columns)))
      (ui/assert-text! header "3")
      (ui/wait-for! #(not (ui/has-style-class? header "grid-column-header-one")))
      (ui/click! robot "#grid-cell-2-0")
      (ui/wait-for! #(and (one-at-a-time-lit? "#grid-cell-2-0") (one-at-a-time-lit? "#grid-cell-2-1"))))))

(defn- double-click-cell! [^FxRobotInterface robot selector]
  (ui/assert-visible! selector)
  (.doubleClickOn robot ^Node (ui/first-node selector) (into-array MouseButton [MouseButton/PRIMARY]))
  (ui/sync-fx!))

(defn- editor-open? [dialog-id]
  (true? (get-in (state/get-raw-state) [:ui :dialogs dialog-id :open?])))

(defn- cue-playing? [slot]
  (contains? (get-in (state/get-raw-state) [:playback :active-cues]) (tg/k slot)))

(defn- fx-on? [slot]
  (true? (get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) slot :active?))))

(deftest double-click-on-a-filled-cell-is-one-click-test
  (let [robot (ui/robot)]
    (testing "a cue plays from the first click, and the second neither stops it nor opens its editor"
      (double-click-cell! robot "#grid-cell-0-0")
      (ui/wait-for! #(cue-playing? [0 0]))
      (is (ui/holds-for! 700 #(and (cue-playing? [0 0]) (not (editor-open? :cue-chain-editor))))))
    (testing "a playing cue stops, and stays stopped"
      (double-click-cell! robot "#grid-cell-0-0")
      (ui/wait-for! #(not (cue-playing? [0 0])))
      (is (ui/holds-for! 700 #(and (not (cue-playing? [0 0])) (not (editor-open? :cue-chain-editor))))))
    (testing "an empty cell's still opens the editor on a new cue"
      (double-click-cell! robot "#grid-cell-0-1")
      (ui/wait-for! #(and (editor-open? :cue-chain-editor)
                          (= [0 1] ((juxt :col :row) (get-in (state/get-raw-state) [:ui :dialogs :cue-chain-editor]))))))
    (handled! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor})
    (testing "an effects cell comes on from the first click"
      (events/write-state! tg/with-fx [2 0] {:active? false
                                             :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}]})
      (ui/click! robot "#effects-tab")
      (double-click-cell! robot "#effects-cell-2-0")
      (ui/wait-for! #(fx-on? [2 0]))
      (is (ui/holds-for! 700 #(and (fx-on? [2 0]) (not (editor-open? :effect-chain-editor))))))))

(deftest ^:os-specific alt-click-edits-a-filled-cell-without-playing-it-test
  (let [robot (ui/robot)
        circle {:id (random-uuid) :type :preset :preset-id :circle :enabled? true :params {} :effects []}
        started? #(or (true? (get-in (state/get-raw-state) [:playback :playing?]))
                      (seq (get-in (state/get-raw-state) [:playback :active-cues])))]
    (testing "a cue: its editor opens and it never plays"
      (ui/modifier-click-node! robot (ui/first-node "#grid-cell-0-0") KeyCode/ALT)
      (ui/wait-for! #(editor-open? :cue-chain-editor))
      (is (events/flush!))
      (is (not (started?)))
      (handled! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor}))
    (testing "a While-held cue doesn't play from the press either"
      (events/write-state! tg/with-cue [2 1] {:items [circle] :trigger-mode :held})
      (ui/wait-for! #(ui/has-style-class? "#grid-cell-2-1" "grid-cell-content"))
      (ui/modifier-click-node! robot (ui/first-node "#grid-cell-2-1") KeyCode/ALT)
      (ui/wait-for! #(and (editor-open? :cue-chain-editor)
                          (= 2 (get-in (state/get-raw-state) [:ui :dialogs :cue-chain-editor :col]))))
      (is (events/flush!))
      (is (not (started?)))
      (handled! {:event/type :ui/close-dialog :dialog-id :cue-chain-editor}))
    (testing "an effects cell: its editor opens and it stays off"
      (events/write-state! tg/with-fx [2 0] {:active? false
                                             :items [{:id (random-uuid) :type :effect :effect-id :scale :enabled? true :params {}}]})
      (ui/click! robot "#effects-tab")
      (ui/assert-visible! "#effects-cell-2-0")
      (ui/modifier-click-node! robot (ui/first-node "#effects-cell-2-0") KeyCode/ALT)
      (ui/wait-for! #(editor-open? :effect-chain-editor))
      (is (events/flush!))
      (is (not (fx-on? [2 0]))))))

(deftest a-click-never-switches-the-master-off-test
  (let [robot (ui/robot)
        master [0 3]]
    (events/write-state! tg/with-fx master (faders/master-cell))
    (ui/click! robot "#effects-tab")
    (ui/wait-for! #(ui/has-style-class? "#effects-cell-0-3" "grid-cell-active"))
    (testing "a click, then a double-click: it stays on, and its tooltip says where to switch it off"
      (ui/click! robot "#effects-cell-0-3")
      (ui/wait-for! #(= master (get-in (state/get-raw-state) [:effects :selected-cell])))
      (is (ui/holds-for! 600 #(fx-on? master)))
      (double-click-cell! robot "#effects-cell-0-3")
      (is (ui/holds-for! 600 #(fx-on? master)))
      (is (str/includes? (cell-tooltip "#effects-cell-0-3") "Active box")))
    (testing "its editor's Active box switches it off"
      (handled! {:event/type :effect-chain/open-editor :col 0 :row 3})
      (ui/wait-for! #(some? (ui/query "#effect-chain-active")))
      (ui/click! robot "#effect-chain-active")
      (ui/wait-for! #(not (fx-on? master)))
      (handled! {:event/type :ui/close-dialog :dialog-id :effect-chain-editor})
      (ui/wait-for! #(nil? (ui/first-node "#effect-chain-active"))))
    (testing "a click switches it back on"
      (ui/click! robot "#effects-cell-0-3")
      (ui/wait-for! #(fx-on? master)))))
