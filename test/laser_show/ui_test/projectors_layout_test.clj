(ns laser-show.ui-test.projectors-layout-test
  "The Projectors tab's layout: at 1200 × 800 a
   selected laser's settings, test pattern and safety zone show without
   scrolling; with no laser selected the rig strip shows all its rows; each
   inspector column scrolls on its own; the edge between the rig strip
   and the inspector stays where it is dragged."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.keys :as keys])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control Labeled ScrollPane]
           [javafx.scene.input KeyCode]
           [javafx.scene.layout Region]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- laser [n & {:as more}]
  (merge {:name (str "Laser " n) :host (str "10.0.0." n) :port 7255 :service-id 1 :enabled? true
          :zone-groups [] :exclude-from-all? false
          :output-config {:color-bit-depth 8 :xy-bit-depth 16}}
         more))

(defn- with-lasers!
  []
  (events/write-state! #(-> %
                            (assoc :projectors {:a (laser 1 :name "Laser A"
                                                          :safety {:limit [-0.8 -0.6 0.8 0.9]
                                                                   :blocked [[-0.3 -0.6 0.3 -0.2]]})
                                                :b (laser 2 :name "Laser B")})
                            (assoc-in [:projector-ui :active-projector] :a))))

(defn- at-window-size!
  [w h]
  (ui/set-size! (ui/main-window) w h)
  (ui/wait-for! #(ui/on-fx-thread (fn [] (let [scene (.getScene (ui/main-window))]
                                           (and (== w (.getWidth scene)) (== h (.getHeight scene)))))))
  (ui/sync-fx!))

(deftest editor-key-claims-follow-focus-on-the-projectors-tab-test
  (let [robot (ui/robot)
        candidates [:left :right :up :down :delete :back_space :escape :space :c]]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (doseq [[selector expected] [["#rig-card-enable-a" #{:left :right}]
                                 ["#list-editor-projector-effects-a #chain-new-group" #{:delete :escape}]
                                 ["#rig-strip-scroll" #{}]
                                 ["#safety-canvas" #{}]]]
      (ui/focus! robot selector)
      (is (= expected
             (ui/on-fx-thread #(let [owner (.getFocusOwner (.getScene (ui/main-window)))]
                                 (into #{} (filter (partial keys/claims? owner)) candidates))))
          selector))))

(defn- eventually
  [pred]
  (try (ui/wait-for! 2000 pred) (catch clojure.lang.ExceptionInfo _ nil)))

(defn- inside?
  [[x0 y0 x1 y1] [a0 b0 a1 b1]]
  (and (<= (- a0 1.5) x0) (<= (- b0 1.5) y0) (<= x1 (+ a1 1.5)) (<= y1 (+ b1 1.5))))

(defn- scroll-panes
  [^Node node]
  (ui/on-fx-thread
   #(loop [^Node p (.getParent node) acc []]
      (if p
        (recur (.getParent p)
               (if (instance? ScrollPane p)
                 (let [^ScrollPane pane p
                       ^Node viewport (.lookup ^Parent pane ".viewport")
                       b (.localToScene viewport (.getLayoutBounds viewport))]
                   (conj acc {:viewport [(.getMinX b) (.getMinY b) (.getMaxX b) (.getMaxY b)]
                              :scrolled? (> (.getVvalue pane) (.getVmin pane))}))
                 acc))
        acc))))

(defn- shown?
  [selector]
  (when-let [node (ui/query selector)]
    (let [width (ui/on-fx-thread #(.getWidth (.getScene (ui/main-window))))
          [_ status-top _ _] (ui/scene-bounds (ui/query "#status-bar"))
          bounds (ui/scene-bounds node)
          panes (scroll-panes node)]
      (and (inside? bounds [0.0 0.0 width status-top])
           (every? #(inside? bounds (:viewport %)) panes)
           (not-any? :scrolled? panes)))))

(def ^:private setting-up
  ["#projector-config-title" "#projector-name-field" "#projector-scan-rate-field" "#projector-tag-graphics"
   "#projector-exclude-from-all" "#projector-fit-guard"
   "#projector-calibration-button" "#projector-identify-button" "#projector-add-effect-menu" "#projector-remove-button"
   "#safety-canvas" "#safety-limit-x0" "#safety-blocked-0-x0" "#safety-add-blocked-button" "#safety-reset-button"])

(deftest ^:os-specific setting-up-a-laser-needs-no-scrolling-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#safety-canvas")))
    (testing "at 1200 × 800, the default window: the settings, the test pattern, the chain and the whole safety zone, with nothing scrolled"
      (at-window-size! 1200 800)
      (eventually #(every? shown? setting-up))
      (doseq [selector (concat setting-up ["#rig-card-a" "#rig-card-b"])]
        (is (shown? selector) selector)))
    (testing "at 1440 × 900, also Copy to… and the strip's first rows"
      (at-window-size! 1440 900)
      (eventually #(every? shown? ["#safety-copy-menu" "#rig-cell-auto-left-b"]))
      (doseq [selector (concat setting-up ["#safety-copy-menu" "#safety-mirror-menu" "#rig-card-a"
                                           "#rig-cell-all-a" "#rig-cell-auto-left-b"])]
        (is (shown? selector) selector)))))

(deftest ^:os-specific fit-guard-shows-whole-test
  (testing "FIT GUARD's boxes, \"never below\" and % show whole, not cut to …"
    (with-lasers!)
    (ui/click! (ui/robot) "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#projector-fit-guard")))
    (at-window-size! 1200 800)
    (doseq [field ["#projector-fit-point-floor" "#projector-fit-dim-floor"]]
      (let [row (ui/on-fx-thread #(.getParent (ui/query field)))
            labeled (filterv #(instance? Labeled %) (ui/on-fx-thread #(vec (.getChildrenUnmodifiable ^Parent row))))]
        (is (= 3 (count labeled)) "the box, never below, %")
        (doseq [^Labeled l labeled]
          (let [text (ui/on-fx-thread #(.getText l))]
            (ui/wait-for! #(some? (ui/shown-text l)))
            (is (= text (ui/shown-text l)) text)))))))

(defn- with-curves-selected!
  []
  (let [id #uuid "00000000-0000-0000-0000-0000000000c1"]
    (events/write-state! #(-> %
                              (assoc-in [:chains :projector-effects :a :items]
                                        [{:id id :effect-id :rgb-curves :enabled? true
                                          :params {:r-curve-points [[0.0 0.0] [1.0 1.0]]
                                                   :g-curve-points [[0.0 0.0] [1.0 1.0]]
                                                   :b-curve-points [[0.0 0.0] [1.0 1.0]]}}])
                              (assoc-in [:list-ui [:projector-effects :a]] {:selected-ids #{id} :last-selected-id id})))))

(deftest ^:os-specific each-column-scrolls-on-its-own-test
  (let [robot (ui/robot)
        top #(second (ui/scene-bounds (ui/query %)))
        scrolled? (fn [selector] (ui/on-fx-thread #(let [^ScrollPane pane (ui/query selector)]
                                                     (> (.getVvalue pane) (.getVmin pane)))))]
    (with-lasers!)
    (with-curves-selected!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#projector-column-right")))
    (at-window-size! 1200 800)
    (ui/wait-for! #(shown? "#projector-config-title"))
    (let [title (top "#projector-config-title")
          chain (top "#projector-add-effect-menu")]
      (is (not (shown? "#safety-canvas")) "the curves' editor takes the right column's top")
      (ui/scroll-into-view! "#safety-canvas")
      (ui/wait-for! #(scrolled? "#projector-column-right"))
      (is (not (scrolled? "#projector-column-left")))
      (is (not (scrolled? "#projector-column-middle")))
      (is (== title (top "#projector-config-title")) "the settings stay where they were")
      (is (== chain (top "#projector-add-effect-menu")) "and so does the calibration chain"))))

(defn- height [selector]
  (ui/on-fx-thread #(.getHeight ^Region (ui/query selector))))

(defn- near? [a b] (< (Math/abs (- (double a) (double b))) 2.0))

(deftest ^:os-specific a-card-that-grows-is-never-cut-test
  (testing "a status that wraps to three lines and a driver's line make a card taller: the strip follows it, and goes back"
    (with-lasers!)
    (ui/click! (ui/robot) "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#safety-canvas")))
    (at-window-size! 1200 800)
    (eventually #(shown? "#rig-card-a"))
    (let [before (height "#rig-strip-scroll")]
      (is (shown? "#rig-card-a"))
      (events/write-state! #(-> %
                                (assoc-in [:backend :streaming :running?] true)
                                (assoc-in [:backend :streaming :status]
                                          {:engines 2 :wanted 2 :pending? false
                                           :projectors {:a {:state :streaming :fps 58.7 :scan-limited? true
                                                            :warning "Interlock open"
                                                            :driver-info {:buffer-ms 40 :firmware "4.1.2" :scan-rate 30303}}}})))
      (ui/wait-for! #(some? (ui/query "#projector-driver-info-a")))
      (eventually #(and (< (+ before 30) (height "#rig-strip-scroll")) (shown? "#rig-card-a")))
      (is (< (+ before 30) (height "#rig-strip-scroll")) "the strip grew with the card")
      (is (shown? "#rig-card-a") "and the divider doesn't cut it")
      (events/write-state! #(-> %
                                (assoc-in [:backend :streaming :running?] false)
                                (assoc-in [:backend :streaming :status] nil)))
      (eventually #(near? before (height "#rig-strip-scroll")))
      (is (near? before (height "#rig-strip-scroll")) "the inspector gets its room back"))))

(deftest ^:os-specific strip-shows-its-rows-while-no-laser-is-selected-test
  (let [robot (ui/robot)
        row-selectors #(ui/on-fx-thread
                        (fn [] (into [] (keep (fn [^Node n]
                                                (when-let [id (.getId n)]
                                                  (when (str/starts-with? id "rig-row-") (str "#" id)))))
                                     (.getChildrenUnmodifiable ^Parent (ui/query "#rig-strip")))))]
    (events/write-state! #(assoc % :projectors {:a (laser 1 :name "Laser A")
                                                :b (laser 2 :name "Laser B")
                                                :c (laser 3 :name "Laser C")}))
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#rig-row-all")))
    (at-window-size! 1000 860)
    (let [strip (conj (row-selectors) "#rig-add-group-button")]
      (testing "no laser selected: the strip shows every row, and + Group"
        (is (< 4 (count strip)) (pr-str strip))
        (eventually #(every? shown? strip))
        (doseq [selector strip]
          (is (shown? selector) selector)))
      (testing "a card clicked: its settings and its safety zone get their room again"
        (ui/click! robot "#rig-card-a")
        (ui/wait-for! #(= "Laser A" (ui/node-text "#projector-config-title")))
        (let [setting-up ["#rig-card-a" "#projector-config-title" "#safety-canvas" "#safety-add-blocked-button"]]
          (eventually #(every? shown? setting-up))
          (doseq [selector setting-up]
            (is (shown? selector) selector)))))))

(deftest ^:os-specific dragged-inspector-edge-stays-test
  (let [robot (ui/robot)
        edge #(ui/query "#resize-projectors-inspector")
        stored #(ui/panel-size :projectors/inspector)]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (edge)))
    (at-window-size! 1200 800)
    (let [before (height "#rig-strip-scroll")]
      (testing "dragged 80 px down, the strip is 80 px taller"
        (let [let-go! (ui/fire-drag! (edge) 0 80 :hold? true)]
          (ui/wait-for! #(near? (+ before 80) (height "#rig-strip-scroll")))
          (is (nil? (stored)) "nothing kept while the mouse holds it")
          (let-go!))
        (ui/wait-for! #(some? (stored)))
        (is (near? (+ before 80) (height "#rig-strip-scroll")))
        (is (empty? (get-in (state/get-raw-state) [:history :undo-stack])) "nothing to undo")
        (is (false? (get-in (state/get-raw-state) [:project :dirty?])) "and the show isn't unsaved"))
      (let [dragged (height "#rig-strip-scroll")]
        (testing "another laser selected: it stays"
          (ui/click! robot "#rig-card-b")
          (ui/wait-for! #(= "Laser B" (ui/node-text "#projector-config-title")))
          (ui/sync-fx!)
          (is (near? dragged (height "#rig-strip-scroll"))))
        (testing "another tab, and back: where it was left"
          (ui/click! robot "#grid-tab")
          (ui/wait-for! #(nil? (ui/query "#projectors-split")))
          (ui/click! robot "#projectors-tab")
          (ui/wait-for! #(some? (ui/query "#projectors-split")))
          (eventually #(near? dragged (height "#rig-strip-scroll")))
          (is (near? dragged (height "#rig-strip-scroll")))))
        (testing "a double-click on the edge: the default again, which gives the strip more room once no laser is selected"
          (ui/fire-double-click! (edge))
          (ui/wait-for! #(nil? (stored)))
          (eventually #(near? before (height "#rig-strip-scroll")))
          (is (near? before (height "#rig-strip-scroll")))
          (events/write-state! assoc-in [:projector-ui :active-projector] nil)
          (eventually #(> (height "#rig-strip-scroll") (+ before 20)))
          (is (> (height "#rig-strip-scroll") (+ before 20)))))))

(deftest ^:os-specific projector-chain-delete-after-focus-moves-to-its-copy-button-test
  (let [robot (ui/robot)
        rgb #uuid "00000000-0000-0000-0000-0000000000a1"
        axis #uuid "00000000-0000-0000-0000-0000000000a2"
        chain #(mapv :id (get-in (state/get-raw-state) [:chains :projector-effects :a :items]))
        grid #(get-in (state/get-raw-state) [:chains :cue-chains])]
    (with-lasers!)
    (events/write-state! #(-> %
                              (assoc-in [:chains :projector-effects :a :items]
                                        [{:id rgb :effect-id :rgb-curves :enabled? true
                                          :params {:r-curve-points [[0.0 0.0] [1.0 1.0]]
                                                   :g-curve-points [[0.0 0.0] [1.0 1.0]]
                                                   :b-curve-points [[0.0 0.0] [1.0 1.0]]}}
                                         {:id axis :effect-id :axis-transform :enabled? true
                                          :params {:mirror-x? false :mirror-y? false :swap-axes? false}}])
                              (assoc-in [:grid :selected-cell] [0 0])))
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#list-editor-projector-effects-a .chain-item")))
    (ui/scroll-into-view! "#list-editor-projector-effects-a")
    (ui/click-node! robot (second (ui/query-all "#list-editor-projector-effects-a .chain-item")))
    (ui/wait-for! #(= #{axis} (get-in (state/get-raw-state) [:list-ui [:projector-effects :a] :selected-ids])))
    (let [cells (grid)]
      (ui/focus! robot "#list-editor-projector-effects-a #chain-copy-selection")
      (ui/wait-for! #(= "chain-copy-selection"
                        (ui/on-fx-thread (fn [] (some-> (.getFocusOwner (.getScene (ui/main-window))) .getId)))))
      (ui/press! robot KeyCode/DELETE)
      (ui/wait-for! #(= [rgb] (chain)))
      (is (= cells (grid)) "and no grid cell was cleared"))))

(deftest scan-rate-warning-shows-above-40k-test
  (let [robot (ui/robot)]
    (with-lasers!)
    (ui/click! robot "#projectors-tab")
    (ui/wait-for! #(some? (ui/query "#projector-scan-rate-field")))
    (is (not (ui/visible? "#projector-scan-rate-warning")) "25 000 pts/s: no warning")
    (doseq [[rate warns?] [[40000 false] [40001 true] [60000 true] [30000 false]]]
      (ui/fill! robot "#projector-scan-rate-field" (str rate))
      (ui/submit! robot "#projector-scan-rate-field")
      (ui/wait-for! #(= rate (get-in (state/get-raw-state) [:projectors :a :scan-rate])))
      (if warns?
        (do (ui/wait-for! #(ui/visible? "#projector-scan-rate-warning"))
            (is (= "Above 40 000 pts/s most scanners overshoot: check yours are rated for it. The safety zone assumes the mirrors follow."
                   (ui/on-fx-thread #(.getText ^Labeled (ui/query "#projector-scan-rate-warning"))))
                (str rate)))
        (ui/wait-for! #(not (ui/visible? "#projector-scan-rate-warning")))))))

(deftest space-plays-after-leaving-the-projectors-tab-test
  (let [robot (ui/robot)
        playing? #(true? (get-in (state/get-raw-state) [:playback :playing?]))
        owner #(ui/on-fx-thread (fn [] (.getFocusOwner (.getScene (ui/main-window)))))]
    (with-lasers!)
    (doseq [focus-on ["#rig-strip" "#list-editor-projector-effects-a"]]
      (testing (str "with the focus on " focus-on)
        (ui/click! robot "#projectors-tab")
        (ui/wait-for! #(some? (ui/query focus-on)))
        (ui/focus! robot focus-on)
        (ui/wait-for! #(= (subs focus-on 1) (ui/on-fx-thread (fn [] (some-> ^Node (owner) .getId)))))
        (ui/click! robot "#grid-tab")
        (ui/wait-for! #(nil? (ui/query focus-on)))
        (ui/press! robot KeyCode/SPACE)
        (ui/wait-for! playing?)
        (ui/press! robot KeyCode/SPACE)
        (ui/wait-for! #(not (playing?)))))))
