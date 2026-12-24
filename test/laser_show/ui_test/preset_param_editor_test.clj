(ns laser-show.ui-test.preset-param-editor-test
  "The cue chain editor's preset parameters name the item by id and the cue by cell, so
   a reorder or delete queued ahead can't move an edit: a typed value, a slider and a
   colour land on their own preset, or on nothing."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.presets :as presets]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.io File]
           [javafx.scene Node]
           [javafx.scene.control ComboBox Labeled ScrollPane TextField]
           [javafx.scene.input KeyCode]
           [javafx.scene.paint Color]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private white {:red 1.0 :green 1.0 :blue 1.0})

(defn- items [] (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [0 0] :items)))
(defn- params-of [id] (:params (some #(when (= id (:id %)) %) (items))))
(defn- colour-of [id] (select-keys (params-of id) [:red :green :blue]))
(defn- open-on-circle!
  []
  (let [circle (random-uuid)
        square (random-uuid)]
    (events/write-state! #(-> %
                              (tg/with-cue [0 0] {:items [{:type :preset :id circle :preset-id :circle :enabled? true :effects []
                                                  :params (assoc white :radius 0.5 :num-points 64)}
                                                 {:type :preset :id square :preset-id :square :enabled? true :effects []
                                                  :params (assoc white :size 0.5 :num-points 16)}]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{circle} :last-selected-id circle})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#param-radius-field")))
    [circle square]))

(deftest preset-edits-behind-a-reorder-land-on-their-item-test
  (let [[circle square] (open-on-circle!)
        square-params (params-of square)]
    (testing "a typed Radius, queued behind the reorder the chain list sends"
      (let [[c s] (items)
            field (ui/first-node "#param-radius-field")]
        (ui/on-fx-thread #(do (fixtures/set-cue-items! [s c])
                              (ui/fill-node! field "0.3")))
        (is (ui/wait-for! #(= 0.3 (:radius (params-of circle)))) "Circle's, now second")
        (is (= [square circle] (mapv :id (items))))
        (is (= square-params (params-of square)) "Square's, in Circle's place, as they were")))
    (testing "a colour, queued behind the reorder back"
      (let [[s c] (items)
            picker (ui/first-node "#param-color-picker")]
        (ui/on-fx-thread #(do (fixtures/set-cue-items! [c s])
                              (ui/pick-color! picker Color/RED)))
        (is (ui/wait-for! #(= {:red 1.0 :green 0.0 :blue 0.0} (colour-of circle))) "Circle's, first again")
        (is (= [circle square] (mapv :id (items))))
        (is (= white (colour-of square)) "Square stays white")))
    (testing "a slider's Radius, queued behind another reorder"
      (let [[c s] (items)
            slider (ui/first-node "#param-radius-slider")]
        (ui/on-fx-thread #(do (fixtures/set-cue-items! [s c])
                              (ui/click-slider-track! slider 0.8)))
        (is (ui/wait-for! #(let [r (:radius (params-of circle))] (and (number? r) (< 0.6 r))))
            "Circle's: 0.8 of 0.1 to 1.0")
        (is (= [square circle] (mapv :id (items))))
        (is (= square-params (params-of square)) "Square's as they were")))))

(deftest a-deleted-presets-late-edit-does-nothing-test
  (let [[_circle square] (open-on-circle!)
        [_ s] (items)
        field (ui/first-node "#param-radius-field")
        before (fixtures/undo-depth)]
    (ui/on-fx-thread #(do (fixtures/set-cue-items! [s])
                          (ui/fill-node! field "0.3")))
    (is (ui/wait-for! #(= [square] (mapv :id (items)))))
    (is (events/flush!))
    (is (= [s] (items)) "Square, in Circle's place, exactly as it was")
    (is (= (inc before) (fixtures/undo-depth)) "the delete's undo step, and no other")))

(deftest ilda-import-test
  (let [path (.getAbsolutePath (File. "test-resources/ilda-files/GHOST.ild"))
        asked (atom [])]
    (with-redefs [events/effects (merge events/effects
                                        {:fx/show-file-chooser (fn [opts dispatch]
                                                                 (swap! asked conj (dissoc opts :on-result))
                                                                 (dispatch (assoc (:on-result opts) :file-path path)))})]
      (app/start-test!))
    (ui/sync-fx!)
    (events/write-state! #(tg/with-cue % [0 0] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#ilda-tab")))
    (ui/click! (ui/robot) "#ilda-tab")
    (ui/wait-for! #(some? (ui/first-node "#ilda-import")))
    (is (nil? (ui/bank-button "GHOST.ild")) "no file in the show yet")
    (ui/click! (ui/robot) "#ilda-import")
    (testing "the chosen file is a clip of the cue, and its editor names it"
      (is (ui/wait-for! #(= [:ilda] (mapv :preset-id (items)))))
      (is (= [{:description "ILDA or SVG files (.ild, .svg)" :extensions ["*.ild" "*.ILD" "*.svg" "*.SVG"]}]
             (:extension-filters (first @asked))))
      (is (= {:name "GHOST.ild" :frames 916} (select-keys (:file (:params (first (items)))) [:name :frames])))
      (ui/assert-text! "#ilda-file-label" "GHOST.ild · 916 frames"))
    (testing "Playback offers Once, then hold, and the clip plays it"
      (let [^ComboBox combo (ui/query "#param-playback-choice")]
        (is (= [:loop :once :hold :bounce] (vec (.getItems combo))))
        (ui/on-fx-thread #(.setValue combo :hold))
        (is (ui/wait-for! #(= :hold (:playback (:params (first (items)))))))
        (is (ui/wait-for! #(= "Once, then hold" (.getText (.getButtonCell combo)))))))
    (testing "the bank has the show's file now, and it adds another clip of it"
      (ui/wait-for! #(some? (ui/bank-button "GHOST.ild")))
      (ui/on-fx-thread #(.fire (ui/bank-button "GHOST.ild")))
      (is (ui/wait-for! #(= 2 (count (items)))))
      (is (apply = (map (comp :file :params) (items))))
      (is (= 1 (count @asked)) "no chooser for a file the show has"))))

(deftest svg-import-test
  (let [path (.getAbsolutePath (File. "test-resources/svg/club.svg"))]
    (with-redefs [events/effects (merge events/effects
                                        {:fx/show-file-chooser (fn [opts dispatch]
                                                                 (dispatch (assoc (:on-result opts) :file-path path)))})]
      (app/start-test!))
    (ui/sync-fx!)
    (events/write-state! #(tg/with-cue % [0 0] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#ilda-tab")))
    (ui/click! (ui/robot) "#ilda-tab")
    (ui/wait-for! #(some? (ui/first-node "#ilda-import")))
    (ui/assert-text! "#ilda-import" "Import ILDA or SVG…")
    (ui/click! (ui/robot) "#ilda-import")
    (testing "the drawing is a one-frame clip of the cue, named after the SVG"
      (is (ui/wait-for! #(= [:ilda] (mapv :preset-id (items)))))
      (ui/assert-text! "#ilda-file-label" "club.svg · 1 frame"))
    (testing "its notes are a warning"
      (is (ui/wait-for! #(= :warning (get-in (state/get-raw-state) [:ui :notice :level])))))))

(deftest text-preset-edit-test
  (let [robot (ui/robot)]
    (events/write-state! #(tg/with-cue % [0 0] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#text-tab")))
    (ui/click! robot "#text-tab")
    (ui/wait-for! #(some? (ui/bank-button "Text")))
    (ui/on-fx-thread #(.fire (ui/bank-button "Text")))
    (testing "the Text tab adds a Text item, its text box showing the default"
      (is (ui/wait-for! #(= [:text] (mapv :preset-id (items)))))
      (ui/assert-text! "#param-text-text" "LASER"))
    (testing "typed text and Enter set it, as one undo step, and the cell says it"
      (let [id (:id (first (items)))
            before (fixtures/undo-depth)]
        (ui/type! robot "#param-text-text" "DROP")
        (ui/press! robot KeyCode/ENTER)
        (is (ui/wait-for! #(= "DROP" (:text (params-of id)))))
        (is (ui/wait-for! #(= (inc before) (fixtures/undo-depth))))
        (is (ui/wait-for! #(some #{"“DROP”"} (map (fn [l] (.getText ^Labeled l)) (ui/query-all "#grid-cell-0-0 .grid-cell-label"))))
            "the grid cell says it")))
    (testing "accents are kept as typed; the box shows what the chosen font draws"
      (let [id (:id (first (items)))]
        (ui/type! robot "#param-text-text" "Café")
        (ui/press! robot KeyCode/ENTER)
        (is (ui/wait-for! #(= "Café" (:text (params-of id)))))
        (is (= :newstroke (:font (params-of id))) "a new Text item is in NewStroke")
        (ui/assert-text! "#param-text-text" "Café")
        (ui/on-fx-thread #(.setValue ^ComboBox (ui/query "#param-font-choice") :simplex))
        (is (ui/wait-for! #(= :simplex (:font (params-of id)))))
        (ui/assert-text! "#param-text-text" "Café")
        (ui/assert-text! "#param-text-drawn" "Simplex draws “Cafe”")
        (is (= "Café" (:text (params-of id))) "what was typed stays")))))

(deftest abstract-preset-edit-test
  (let [robot (ui/robot)]
    (events/write-state! #(tg/with-cue % [0 0] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#abstract-tab")))
    (ui/click! robot "#abstract-tab")
    (ui/wait-for! #(some? (ui/bank-button "Loops")))
    (ui/on-fx-thread #(.fire (ui/bank-button "Loops")))
    (testing "the Abstract tab adds a Loops item with its defaults"
      (is (ui/wait-for! #(= [:abstract] (mapv :preset-id (items)))))
      (is (= 0.0625 (:phase-speed (params-of (:id (first (items))))))))
    (testing "a typed phase speed is stored as a number"
      (let [id (:id (first (items)))]
        (ui/wait-for! #(some? (ui/first-node "#param-phase-speed-field")))
        (ui/fill! robot "#param-phase-speed-field" "-0.5")
        (ui/submit! robot "#param-phase-speed-field")
        (is (ui/wait-for! #(= -0.5 (:phase-speed (params-of id)))))))))

(deftest abstraction-preset-edit-test
  (let [robot (ui/robot)]
    (events/write-state! #(tg/with-cue % [0 0] {:items []}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#abstract-tab")))
    (ui/click! robot "#abstract-tab")
    (ui/wait-for! #(some? (ui/bank-button "Layered Waves")))
    (ui/on-fx-thread #(.fire (ui/bank-button "Layered Waves")))
    (testing "the Abstract tab adds a Layered Waves item that draws cue 45"
      (is (ui/wait-for! #(= [:abstraction] (mapv :preset-id (items)))))
      (is (= 0.731 (:b1-x-amp (params-of (:id (first (items))))))))
    (testing "its long list scrolls in the editor, which keeps its opening height"
      (ui/wait-for! #(some? (ui/first-node "#param-num-points-field")))
      (let [editor (ui/stage-titled "Cue Chain Editor")
            pane ^ScrollPane (ui/on-fx-thread #(some (fn [n] (when (instance? ScrollPane n) n))
                                                     (iterate (fn [^Node n] (.getParent n)) (ui/query "#param-num-points-field"))))]
        (is (ui/wait-for! #(>= 800.0 (ui/on-fx-thread (fn [] (.getHeight editor))))))
        (is (< (ui/on-fx-thread #(.getHeight (.getViewportBounds pane)))
               (ui/on-fx-thread #(.getHeight (.getLayoutBounds (.getContent pane))))))))
    (let [id (:id (first (items)))]
      (testing "a typed period count is stored as a number"
        (ui/wait-for! #(some? (ui/first-node "#param-b1-x-per-field")))
        (ui/fill! robot "#param-b1-x-per-field" "19.8")
        (ui/submit! robot "#param-b1-x-per-field")
        (is (ui/wait-for! #(= 19.8 (:b1-x-per (params-of id))))))
      (testing "a bank's mode is a choice"
        (ui/wait-for! #(some? (ui/first-node "#param-b2-x-mode-choice")))
        (ui/on-fx-thread #(.setValue ^ComboBox (ui/query "#param-b2-x-mode-choice") :multiplier))
        (is (ui/wait-for! #(= :multiplier (:b2-x-mode (params-of id)))))))))

(deftest look-click-is-one-undo-step-test
  (let [id (random-uuid)
        red {:red 1.0 :green 0.0 :blue 0.0}]
    (events/write-state! #(-> %
                              (tg/with-cue [0 0] {:items [{:type :preset :id id :preset-id :abstract :enabled? true :effects []
                                                           :params (merge (presets/get-default-params :abstract) red)}]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{id} :last-selected-id id})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#look-star")))
    (is (nil? (ui/query "#param-x2-freq-field")) "the second loop is off: its rows are hidden")
    (let [before (fixtures/undo-depth)]
      (ui/click! (ui/robot) "#look-star")
      (testing "a click on Star sets its params and keeps the colour"
        (is (ui/wait-for! #(= (merge (presets/look-params :abstract :star) red) (params-of id))))
        (is (ui/wait-for! #(= (inc before) (fixtures/undo-depth)))))
      (testing "the second loop's rows show, and its section says it's in use"
        (is (ui/wait-for! #(some? (ui/first-node "#param-x2-freq-field"))))
        (is (ui/wait-for! #(= "Second loop · in use" (.getText ^Labeled (ui/query "#param-section-second"))))))
      (testing "the picture is drawn, in the item's red, without the cue playing"
        (is (ui/wait-for! (fn [] (some #(= 0xFFFF0000 (bit-and (long %) 0xFFFFFFFF)) (ui/node-pixels "#figure-view")))))))))

(deftest a-row-shown-above-a-field-leaves-it-on-its-param-test
  (let [id (random-uuid)
        height #(ui/query "#param-b1-y-amp-field")]
    (events/write-state! #(-> %
                              (tg/with-cue [0 0] {:items [{:type :preset :id id :preset-id :abstraction :enabled? true :effects []
                                                           :params (assoc (presets/get-default-params :abstraction) :b1-x-amp 0.0)}]})
                              (assoc-in [:list-ui [:cue-chain 0 0]] {:selected-ids #{id} :last-selected-id id})))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (height)))
    (let [field (height)]
      (is (nil? (ui/query "#param-b1-x-speed-field")) "no width: its wave's rows are hidden")
      (events/dispatch! {:event/type :cue-chain/update-preset-param :col 0 :row 0 :item-id id :param-key :b1-x-amp :value 0.3})
      (is (ui/wait-for! #(some? (ui/query "#param-b1-x-speed-field"))))
      (is (identical? field (height)) "the same field, still Height's")
      (ui/on-fx-thread #(ui/fill-node! field "0.5"))
      (is (ui/wait-for! #(= 0.5 (:b1-y-amp (params-of id)))))
      (is (= 0.1 (:b1-x-speed (params-of id))) "and Drift as it was"))))

(deftest text-edited-in-simplex-keeps-what-it-cant-draw-test
  (let [robot (ui/robot)
        id (random-uuid)]
    (events/write-state! #(tg/with-cue % [0 0]
                                    {:items [{:type :preset :id id :preset-id :text :enabled? true :effects []
                                              :params {:text "Café Москва" :font :simplex}}]}))
    (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
    (ui/wait-for! #(some? (ui/first-node "#param-text-text")))
    (ui/click-node! robot (ui/query "#param-text-text"))
    (ui/on-fx-thread #(.end ^TextField (ui/query "#param-text-text")))
    (.write robot "!")
    (ui/press! robot KeyCode/ENTER)
    (is (ui/wait-for! #(= "Café Москва!" (:text (params-of id)))) "an edit in Simplex keeps the accent and the Cyrillic")
    (ui/on-fx-thread #(.setValue ^ComboBox (ui/query "#param-font-choice") :newstroke))
    (is (ui/wait-for! #(= :newstroke (:font (params-of id)))))
    (is (= "Café Москва!" (:text (params-of id))))
    (ui/assert-text! "#param-text-text" "Café Москва!")
    (is (nil? (ui/query "#param-text-drawn")) "NewStroke draws it all: no note")))

(deftest ilda-test-pattern-test
  (events/write-state! #(tg/with-cue % [0 0] {:items []}))
  (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
  (ui/wait-for! #(some? (ui/first-node "#ilda-tab")))
  (ui/click! (ui/robot) "#ilda-tab")
  (ui/click! (ui/robot) "#ilda-test-30k")
  (is (ui/wait-for! #(= ["TEST_30K.ILD"] (mapv (comp :name :file :params) (items))))
      "the shipped test pattern is a clip of the cue, with no chooser")
  (ui/assert-text! "#ilda-file-label" "TEST_30K.ILD · 1 frame")
  (is (ui/wait-for! #(some? (ui/bank-button "TEST_30K.ILD"))) "and a file in use, like an imported one"))
