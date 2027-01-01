(ns laser-show.ui-test.main-window-test
  "Main window: default layout, top-level tabs and the unsaved-changes check
   when the window is closed. The Cue Chain Editor fits its smallest size
   (its footer, a preset's parameters)."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.event Event]
           [javafx.scene Node Parent]
           [javafx.scene.control Labeled]
           [javafx.stage Stage WindowEvent]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(deftest application-starts-with-default-layout
  (is (ui/visible? "#main-layout"))
  (ui/assert-visible! "#retrigger-btn")
  (ui/assert-visible! "#bpm-input")
  (ui/assert-visible! "#grid-tab")
  (ui/assert-visible! "#preview-panel")
  (ui/assert-visible! "#status-bar")
  (ui/assert-text! "#bpm-input" "120.0")
  (is (false? (get-in (state/get-raw-state) [:playback :playing?])))
  (ui/assert-no-node! "#play-btn")
  (ui/assert-no-node! "#stop-btn"))

(deftest top-level-tabs-update-content-and-preview
  (let [robot (ui/robot)]
    (doseq [[tab preview?] [["shows" true]
                            ["effects" true]
                            ["projectors" false]
                            ["zones" false]
                            ["settings" false]
                            ["grid" true]]]
      (ui/click! robot (str "#" tab "-tab"))
      (ui/wait-for! #(= (keyword tab)
                        (get-in (state/get-raw-state) [:ui :active-tab])))
      (is (= (keyword tab)
             (get-in (state/get-raw-state) [:ui :active-tab])))
      (ui/wait-for! #(= preview? (ui/visible? "#preview-panel")))
      (is (= preview? (ui/visible? "#preview-panel"))))))

(def ^:private saved-project "test-output/main-window-test.zip")

(defn- close-main-window!
  []
  (.interact (ui/robot)
             (reify Runnable
               (run [_]
                 (let [stage (ui/main-window)]
                   (Event/fireEvent stage (WindowEvent. stage WindowEvent/WINDOW_CLOSE_REQUEST))))))
  (ui/sync-fx!))

(defn- confirm-open? []
  (true? (get-in (state/get-raw-state) [:ui :dialogs :unsaved-confirm :open?])))

(defn- make-project-dirty! []
  (events/dispatch! {:event/type :grid/clear-cell :col 0 :row 0})
  (ui/wait-for! #(true? (get-in (state/get-raw-state) [:project :dirty?]))))

(defn- with-exit-counter
  [f]
  (let [exits (atom 0)]
    (events/set-exit-fn! #(swap! exits inc))
    (try (f exits)
         (finally (events/set-exit-fn! nil)))))

(deftest closing-a-clean-project-exits-without-asking-test
  (with-exit-counter
    (fn [exits]
      (close-main-window!)
      (ui/wait-for! #(= 1 @exits))
      (is (not (confirm-open?)))
      (ui/assert-no-node! "#unsaved-confirm-dialog"))))

(deftest cancel-keeps-the-window-and-the-project-test
  (with-exit-counter
    (fn [exits]
      (make-project-dirty!)
      (close-main-window!)
      (ui/wait-for! #(ui/visible? "#unsaved-cancel"))
      (ui/click! (ui/robot) "#unsaved-cancel")
      (ui/wait-for! #(not (confirm-open?)))
      (ui/assert-no-node! "#unsaved-confirm-dialog")
      (is (zero? @exits))
      (is (.isShowing (ui/main-window)))
      (is (true? (get-in (state/get-raw-state) [:project :dirty?]))))))

(deftest discard-exits-test
  (with-exit-counter
    (fn [exits]
      (make-project-dirty!)
      (close-main-window!)
      (ui/wait-for! #(ui/visible? "#unsaved-discard"))
      (ui/click! (ui/robot) "#unsaved-discard")
      (ui/wait-for! #(= 1 @exits))
      (is (not (confirm-open?))))))

(deftest ^:os-specific save-then-exit-test
  (let [file (io/file saved-project)]
    (io/make-parents file)
    (when (.exists file) (.delete file))
    (try
      (with-exit-counter
        (fn [exits]
          (events/write-state! assoc-in [:project :current-file] saved-project)
          (make-project-dirty!)
          (close-main-window!)
          (ui/wait-for! #(ui/visible? "#unsaved-save"))
          (ui/click! (ui/robot) "#unsaved-save")
          (ui/wait-for! #(= 1 @exits))
          (is (.exists file) "the project was written before the app was asked to exit")
          (is (false? (get-in (state/get-raw-state) [:project :dirty?])))))
      (finally
        (when (.exists file) (.delete file))))))

(defn- scene-root ^Parent [^Stage stage]
  (ui/on-fx-thread #(.getRoot (.getScene stage))))

(defn- all-nodes
  [^Node node]
  (ui/on-fx-thread
   #(vec (tree-seq (fn [n] (instance? Parent n))
                   (fn [^Parent p] (seq (.getChildrenUnmodifiable p)))
                   node))))

(defn- text-of [^Labeled l]
  (ui/on-fx-thread #(.getText l)))

(deftest ^:os-specific cue-chain-editor-footer-fits-test
  (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (ui/stage-titled "Cue Chain Editor")))
  (let [editor (ui/stage-titled "Cue Chain Editor")
        size #(ui/on-fx-thread (fn [] [(.getWidth editor) (.getHeight editor)]))
        [min-w min-h] (ui/on-fx-thread #(vector (.getMinWidth editor) (.getMinHeight editor)))]
    (testing "it opens at least as large as the smallest size it can be made"
      (let [[w h] (size)]
        (is (<= min-w w))
        (is (<= min-h h))))
    (testing "at that size, every label, button and choice in the footer shows its whole text"
      (ui/set-size! editor min-w min-h)
      (ui/wait-for! #(= [min-w min-h] (size)))
      (let [footer (ui/on-fx-thread #(.lookup (scene-root editor) ".dialog-footer"))
            labeled (filterv #(and (instance? Labeled %) (some? (text-of %))) (all-nodes footer))
            texts (set (map text-of labeled))]
        (is (every? texts ["Target:" "Reroute:" "None" "Trigger:" "Toggle" "New Show from Cue" "Close"])
            "the timeline editor's short labels, and the Reroute chip")
        (ui/wait-for! #(every? (fn [l] (= (text-of l) (ui/shown-text l))) labeled))
        (doseq [l labeled]
          (is (= (text-of l) (ui/shown-text l))))))))

(defn- labeled-with-text
  [root text]
  (some #(when (and (instance? Labeled %) (= text (text-of %))) %) (all-nodes root)))

(defn- inside?
  [[ax0 ay0 ax1 ay1] [bx0 by0 bx1 by1]]
  (and (<= ax0 bx0) (<= bx1 ax1) (<= ay0 by0) (<= by1 ay1)))

(deftest ^:os-specific cue-chain-editor-keeps-preset-params-in-view-test
  (let [robot (ui/robot)]
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/stage-titled "Cue Chain Editor")))
    (let [editor (ui/stage-titled "Cue Chain Editor")
          root (scene-root editor)
          circle (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items 0 :id))
          effect-row (fixtures/list-selector (tg/cue-list 0 0 circle) ".chain-item")]
      (ui/set-size! editor 960 640)
      (testing "with an effect of the circle selected, its parameters below take their room"
        (ui/wait-for! #(some? (labeled-with-text root "Scale")))
        (ui/click-node! robot (labeled-with-text root "Scale"))
        (ui/wait-for! #(seq (ui/on-fx-thread (fn [] (.lookupAll root effect-row)))))
        (ui/click-node! robot (first (ui/on-fx-thread #(vec (.lookupAll root effect-row)))))
        (ui/wait-for! #(some? (ui/on-fx-thread (fn [] (.lookup root ".scale-uniform-checkbox"))))))
      (testing "and the circle's three parameters still show, none scrolled away"
        (let [params (ui/on-fx-thread #(.getParent ^Node (labeled-with-text root "PRESET: Circle")))
              viewport (ui/on-fx-thread #(.lookup ^Node params ".viewport"))
              rows (mapv #(labeled-with-text params %) ["Color" "Radius" "Point Count"])]
          (is (every? some? rows))
          (ui/wait-for! #(every? (fn [row] (inside? (ui/scene-bounds viewport) (ui/scene-bounds row))) rows))
          (doseq [row rows]
            (is (inside? (ui/scene-bounds viewport) (ui/scene-bounds row)) (text-of row))))))))
