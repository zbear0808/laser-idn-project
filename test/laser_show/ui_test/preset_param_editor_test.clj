(ns laser-show.ui-test.preset-param-editor-test
  "The cue chain editor's preset parameters (views/components/
   preset_param_editor.clj, follow-up N10): each edit names its item by its
   id and the cue by its cell, never the item's place, so a reorder or a
   delete queued ahead of it (in one FX turn, before the editor renders
   it) can't move it onto another item. A typed value, a slider's and a
   colour land on their own preset where it is now, and on nothing once it
   is gone."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.io File]
           [javafx.event ActionEvent]
           [javafx.scene Node]
           [javafx.scene.control Button ColorPicker Labeled]
           [javafx.scene.input KeyCode]
           [javafx.scene.paint Color]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private white {:red 1.0 :green 1.0 :blue 1.0})

(defn- items [] (get-in (state/get-raw-state) [:chains :cue-chains [0 0] :items]))
(defn- params-of [id] (:params (some #(when (= id (:id %)) %) (items))))
(defn- colour-of [id] (select-keys (params-of id) [:red :green :blue]))
(defn- undo-depth [] (count (get-in (state/get-raw-state) [:history :undo-stack])))

(defn- node
  ^Node [selector]
  (first (ui/query-all selector)))

(defn- open-on-circle!
  []
  (let [circle (random-uuid)
        square (random-uuid)]
    (events/write-state! #(-> %
                              (assoc-in [:chains :cue-chains [0 0]]
                                        {:items [{:type :preset :id circle :preset-id :circle :enabled? true :effects []
                                                  :params (assoc white :radius 0.5 :num-points 64)}
                                                 {:type :preset :id square :preset-id :square :enabled? true :effects []
                                                  :params (assoc white :size 0.5 :num-points 16)}]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{circle} :last-selected-id circle})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (node "#param-radius-field")))
    [circle square]))

(defn- set-items!
  [new-items]
  (events/dispatch! {:event/type :chain/set-items :domain :cue-chains :entity-key [0 0] :items new-items}))

(defn- pick!
  [^ColorPicker picker ^Color color]
  (.setValue picker color)
  (.fireEvent picker (ActionEvent.)))

(deftest preset-edits-behind-a-reorder-land-on-their-item-test
  (let [[circle square] (open-on-circle!)
        square-params (params-of square)]
    (testing "a typed Radius, queued behind the reorder the chain list sends"
      (let [[c s] (items)
            field (node "#param-radius-field")]
        (ui/on-fx-thread #(do (set-items! [s c])
                              (ui/fill-node! field "0.3")))
        (is (ui/wait-for! #(= 0.3 (:radius (params-of circle)))) "Circle's, now second")
        (is (= [square circle] (mapv :id (items))))
        (is (= square-params (params-of square)) "Square's, in Circle's place, as they were")))
    (testing "a colour, queued behind the reorder back"
      (let [[s c] (items)
            picker (node "#param-color-picker")]
        (ui/on-fx-thread #(do (set-items! [c s])
                              (pick! picker Color/RED)))
        (is (ui/wait-for! #(= {:red 1.0 :green 0.0 :blue 0.0} (colour-of circle))) "Circle's, first again")
        (is (= [circle square] (mapv :id (items))))
        (is (= white (colour-of square)) "Square stays white")))
    (testing "a slider's Radius, queued behind another reorder"
      (let [[c s] (items)
            slider (node "#param-radius-slider")]
        (ui/on-fx-thread #(do (set-items! [s c])
                              (ui/click-slider-track! slider 0.8)))
        (is (ui/wait-for! #(let [r (:radius (params-of circle))] (and (number? r) (< 0.6 r))))
            "Circle's: 0.8 of 0.1 to 1.0")
        (is (= [square circle] (mapv :id (items))))
        (is (= square-params (params-of square)) "Square's as they were")))))

(deftest a-deleted-presets-late-edit-does-nothing-test
  (let [[_circle square] (open-on-circle!)
        [_ s] (items)
        field (node "#param-radius-field")
        before (undo-depth)]
    (ui/on-fx-thread #(do (set-items! [s])
                          (ui/fill-node! field "0.3")))
    (is (ui/wait-for! #(= [square] (mapv :id (items)))))
    (is (events/flush!))
    (is (= [s] (items)) "Square, in Circle's place, exactly as it was")
    (is (= (inc before) (undo-depth)) "the delete's undo step, and no other")))

(defn- ilda-bank-button
  ^Button [label]
  (some #(when (= label (.getText ^Labeled %)) %) (ui/query-all ".bank-item-btn")))

(deftest ilda-import-test
  (let [path (.getAbsolutePath (File. "test-resources/ilda-files/GHOST.ild"))
        asked (atom [])]
    (with-redefs [events/effects (merge events/effects
                                        {:fx/show-file-chooser (fn [opts dispatch]
                                                                 (swap! asked conj (dissoc opts :on-result))
                                                                 (dispatch (assoc (:on-result opts) :file-path path)))})]
      (app/start-test!))
    (ui/sync-fx!)
    (events/write-state! #(assoc-in % [:chains :cue-chains [0 0]] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (node "#ilda-tab")))
    (ui/click! (ui/robot) "#ilda-tab")
    (ui/wait-for! #(some? (node "#ilda-import")))
    (is (nil? (ilda-bank-button "GHOST.ild")) "no file in the show yet")
    (ui/click! (ui/robot) "#ilda-import")
    (testing "the chosen file is a clip of the cue, and its editor names it"
      (is (ui/wait-for! #(= [:ilda] (mapv :preset-id (items)))))
      (is (= [{:description "ILDA files (.ild)" :extensions ["*.ild" "*.ILD"]}] (:extension-filters (first @asked))))
      (is (= {:name "GHOST.ild" :frames 916} (select-keys (:file (:params (first (items)))) [:name :frames])))
      (ui/assert-text! "#ilda-file-label" "GHOST.ild · 916 frames"))
    (testing "the bank has the show's file now, and it adds another clip of it"
      (ui/wait-for! #(some? (ilda-bank-button "GHOST.ild")))
      (ui/on-fx-thread #(.fire (ilda-bank-button "GHOST.ild")))
      (is (ui/wait-for! #(= 2 (count (items)))))
      (is (apply = (map (comp :file :params) (items))))
      (is (= 1 (count @asked)) "no chooser for a file the show has"))))

(deftest text-preset-edit-test
  (let [robot (ui/robot)]
    (events/write-state! #(assoc-in % [:chains :cue-chains [0 0]] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (node "#text-tab")))
    (ui/click! robot "#text-tab")
    (ui/wait-for! #(some? (ilda-bank-button "Text")))
    (ui/on-fx-thread #(.fire (ilda-bank-button "Text")))
    (testing "the Text tab adds a Text item, its text box showing the default"
      (is (ui/wait-for! #(= [:text] (mapv :preset-id (items)))))
      (ui/assert-text! "#param-text-text" "LASER"))
    (testing "typed text and Enter set it, as one undo step, and the cell says it"
      (let [id (:id (first (items)))
            before (undo-depth)]
        (ui/type! robot "#param-text-text" "DROP")
        (.push robot ^"[Ljavafx.scene.input.KeyCode;" (into-array KeyCode [KeyCode/ENTER]))
        (is (ui/wait-for! #(= "DROP" (:text (params-of id)))))
        (is (ui/wait-for! #(= (inc before) (undo-depth))))
        (is (ui/wait-for! #(some #{"“DROP”"} (map (fn [l] (.getText ^Labeled l)) (ui/query-all "#grid-cell-0-0 .grid-cell-label"))))
            "the grid cell says it")))))

(deftest ilda-test-pattern-test
  (events/write-state! #(assoc-in % [:chains :cue-chains [0 0]] {:items []}))
  (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (node "#ilda-tab")))
  (ui/click! (ui/robot) "#ilda-tab")
  (ui/click! (ui/robot) "#ilda-test-30k")
  (is (ui/wait-for! #(= ["TEST_30K.ILD"] (mapv (comp :name :file :params) (items))))
      "the shipped test pattern is a clip of the cue, with no chooser")
  (ui/assert-text! "#ilda-file-label" "TEST_30K.ILD · 1 frame")
  (is (ui/wait-for! #(some? (ilda-bank-button "TEST_30K.ILD"))) "and a file in use, like an imported one"))
