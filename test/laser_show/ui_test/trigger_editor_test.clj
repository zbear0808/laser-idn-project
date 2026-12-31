(ns laser-show.ui-test.trigger-editor-test
  "Cell trigger editor dialog: learning an input, its behaviour, and taking it
   out again."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.input.router :as router]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene.control ComboBox Labeled]
           [javafx.scene.control.skin ComboBoxListViewSkin]
           [javafx.scene.layout Region VBox]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private follow "Follow the cue's trigger mode")
(def ^:private while-held "While held (momentary)")

(defn- open-trigger-editor! [col row cell-mode]
  (events/dispatch! {:event/type :ui/open-dialog
                     :dialog-id :trigger-editor
                     :data {:col col :row row :cell-mode cell-mode}})
  (ui/wait-for! #(true? (get-in (state/get-raw-state)
                                [:ui :dialogs :trigger-editor :open?])))
  (ui/wait-for! #(some (fn [title]
                         (and title (.startsWith ^String title "Controls")))
                       (ui/window-titles))))

(defn- behavior-shown
  []
  (let [^ComboBox combo (ui/query "#trigger-behavior-selector")]
    (ui/on-fx-thread #(some-> ^ComboBoxListViewSkin (.getSkin combo) ^Labeled (.getDisplayNode) .getText))))

(defn- behavior-drawn
  []
  (let [^ComboBox combo (ui/query "#trigger-behavior-selector")]
    (ui/shown-text (ui/on-fx-thread #(some-> ^ComboBoxListViewSkin (.getSkin combo) .getDisplayNode)))))

(defn- behavior-choices
  []
  (let [^ComboBox combo (ui/query "#trigger-behavior-selector")]
    (ui/on-fx-thread #(mapv :name (.getItems combo)))))

(defn- space-press! []
  (router/dispatch! {:type :trigger
                     :source :keyboard
                     :id :space
                     :state :pressed
                     :timestamp (System/currentTimeMillis)}))

(defn- editor-texts
  []
  (let [^Region root (ui/query "#trigger-editor-dialog")]
    (ui/on-fx-thread #(into [] (keep (fn [node] (when (instance? Labeled node) (.getText ^Labeled node))))
                            (.lookupAll root "*")))))

(deftest trigger-editor-names-learned-controls-test
  (let [robot (ui/robot)
        shows? (fn [text] (some #{text} (editor-texts)))]
    (open-trigger-editor! 0 0 :cue)
    (is (some #{"Controls — Cue Cell A1"} (ui/window-titles)))
    (ui/assert-text! "#trigger-configuration-title" "Learned Controls")
    (ui/assert-text! "#trigger-learn-button" "Learn Control…")
    (is (shows? "Controls learned here play this cue cell"))
    (is (shows? "No controls learned yet"))
    (ui/click! robot "#trigger-learn-button")
    (ui/assert-text! "#trigger-cancel-learn-button" "Cancel Learning")
    (ui/wait-for! #(shows? "Press the control for this cue"))
    (ui/click! robot "#trigger-cancel-learn-button")
    (events/write-state! assoc-in [:config :input :trigger-map {:source :keyboard :id :h}]
                         {:type :trigger-cue :target (tg/ck 0 0) :behavior :follow})
    (ui/assert-text! "#trigger-clear-all" "Clear All Controls")
    (ui/assert-text! "#trigger-mapped-list .danger" "Remove")
    (is (not-any? #(re-find #"(?i)\btriggers?\b|\binputs?\b" %) (remove #{follow "A press does what the cue's trigger mode says: toggle, retrigger or while held."} (editor-texts)))
        "every text names a control, the cue's trigger mode aside")))

(deftest effect-cell-trigger-editor-names-learned-controls-test
  (open-trigger-editor! 0 0 :effects)
  (is (some #{"Controls — Effect Cell A1"} (ui/window-titles)))
  (ui/wait-for! #(some #{"Controls learned here switch this effect cell on and off"} (editor-texts)))
  (ui/click! (ui/robot) "#trigger-learn-button")
  (ui/wait-for! #(some #{"Press the control for this effect"} (editor-texts))))

(defn- height-wanted-and-had
  []
  (let [^Region root (ui/query "#trigger-editor-dialog")]
    (ui/on-fx-thread
     #(let [scene (.getScene root)]
        [(.prefHeight root (.getWidth scene)) (.getHeight scene)]))))

(defn- fits-window? []
  (let [[wanted had] (height-wanted-and-had)]
    (<= wanted (+ had 0.5))))

(defn- wait-fits? []
  (try (ui/wait-for! fits-window?) (catch Exception _ false)))

(deftest ^:os-specific trigger-editor-sections-are-spaced-test
  (events/write-state! assoc-in [:config :input :trigger-map {:source :keyboard :id :space}]
                       {:type :trigger-cue :target (tg/ck 0 0) :behavior :follow})
  (open-trigger-editor! 0 0 :cue)
  (ui/assert-visible! "#trigger-editor-done")
  (ui/assert-text! "#trigger-mapped-list .trigger-item-label" "Key Space")
  (ui/assert-text! "#trigger-mapped-list .label-secondary" "Overrides built-in shortcut: Play/Stop")
  (let [^VBox dialog (first (ui/query-all "#trigger-editor-dialog"))
        sections (ui/on-fx-thread #(vec (.getChildren dialog)))
        gaps (fn [] (map (fn [above below] (- (second (ui/scene-bounds below)) (nth (ui/scene-bounds above) 3)))
                         sections (rest sections)))]
    (is (= 3 (count sections)) "the header, the trigger bank and the footer")
    (is (= 12.0 (ui/on-fx-thread #(do (.applyCss dialog) (.getSpacing dialog)))))
    (ui/wait-for! #(every? (fn [gap] (<= 11.5 gap)) (gaps)))
    (is (every? #(<= 11.5 % 12.5) (gaps)) "12 px between them, not touching")
    (is (= "#121212" (ui/fill-hex dialog)) "the dialog's background, as before")
    (testing "its window fits it, whatever the platform's fonts and title bar"
      (is (fits-window?) (str "with a binding: " (height-wanted-and-had)))
      (events/write-state! update-in [:config :input :trigger-map] assoc
                           {:source :osc :id :r} {:type :trigger-cue :target (tg/ck 0 0) :behavior :follow}
                           {:source :keyboard :id :e} {:type :trigger-cue :target (tg/ck 0 0) :behavior :follow})
      (ui/wait-for! #(= 3 (count (ui/query-all "#trigger-mapped-list .danger"))))
      (ui/assert-count! "#trigger-mapped-list .label-secondary" 1)
      (is (wait-fits?) (str "with three bindings: " (height-wanted-and-had)))
      (ui/on-fx-thread #(.setStyle dialog "-fx-font-size: 16px"))
      (is (wait-fits?) (str "in a taller font: " (height-wanted-and-had))))))

(deftest trigger-editor-removes-a-learned-control-test
  (let [space {:source :keyboard :id :space}
        binding #(get-in (state/get-raw-state) [:config :input :trigger-map space])]
    (events/write-state! assoc-in [:config :input :trigger-map space] {:type :trigger-cue :target (tg/ck 0 0)})
    (open-trigger-editor! 0 0 :cue)
    (ui/wait-for! #(seq (ui/query-all "#trigger-mapped-list .danger")))
    (is (some? (binding)))
    (ui/click-node! (ui/robot) (first (ui/query-all "#trigger-mapped-list .danger")))
    (is (ui/wait-for! #(nil? (binding))))))

(deftest ^:os-specific every-behavior-is-shown-whole-test
  (doseq [[cell-mode choices] {:cue [follow while-held] :effects ["Toggle on each press" while-held]}
          [behavior chosen] (map vector [:follow :momentary] choices)]
    (testing (str cell-mode " " behavior)
      (open-trigger-editor! 0 0 cell-mode)
      (events/write-state! assoc-in [:ui :dialogs :trigger-editor :behavior] behavior)
      (ui/wait-for! #(= choices (behavior-choices)))
      (ui/wait-for! #(= chosen (behavior-shown)))
      (is (= chosen (behavior-drawn)) "not cut off with an ellipsis"))))

(deftest behavior-chosen-before-learning-sticks-test
  (let [robot (ui/robot)
        space {:source :keyboard :id :space}
        binding #(get-in (state/get-raw-state) [:config :input :trigger-map space])]
    (open-trigger-editor! 0 0 :cue)
    (ui/select! robot "#trigger-behavior-selector" while-held)
    (ui/wait-for! #(= :momentary (get-in (state/get-raw-state) [:ui :dialogs :trigger-editor :behavior])))
    (ui/wait-for! #(= while-held (behavior-shown)))
    (ui/click! robot "#trigger-learn-button")
    (ui/assert-visible! "#trigger-learning-panel")
    (space-press!)
    (ui/wait-for! #(some? (binding)))
    (is (= {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary} (binding)))
    (ui/wait-for! #(= while-held (behavior-shown)))
    (is (= while-held (behavior-shown)))))

(deftest a-refused-behavior-shows-what-applies-test
  (let [robot (ui/robot)
        behavior #(get-in (state/get-raw-state) [:config :input :trigger-map {:source :keyboard :id :space} :behavior])]
    (events/write-state! assoc-in [:config :input :trigger-map {:source :keyboard :id :space}]
                         {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary})
    (open-trigger-editor! 0 0 :cue)
    (ui/wait-for! #(= while-held (behavior-shown)))
    (show-lock/lock! true)
    (show-lock/attempt! :input/update-cell-trigger-action #(ui/select! robot "#trigger-behavior-selector" follow))
    (is (ui/wait-for! #(= while-held (behavior-shown))))
    (is (= :momentary (behavior)))))

(defn- attempt [] (learn-attempt/active-learn (state/get-raw-state)))
(defn- key-press! [id]
  (router/dispatch! {:type :trigger :source :keyboard :id id :state :pressed
                     :timestamp (System/currentTimeMillis)}))

(deftest behavior-changed-while-waiting-is-the-binding-learned-test
  (let [robot (ui/robot)
        binding #(get-in (state/get-raw-state) [:config :input :trigger-map {:source :keyboard :id %}])]
    (testing "While held chosen while the learn waits on Follow: the same attempt, and the binding is While held"
      (open-trigger-editor! 0 0 :cue)
      (ui/wait-for! #(= follow (behavior-shown)))
      (ui/click! robot "#trigger-learn-button")
      (ui/assert-visible! "#trigger-learning-panel")
      (ui/wait-for! #(= :follow (get-in (attempt) [:target-action :behavior])))
      (let [waiting (:learn-id (attempt))]
        (ui/wait-for! #(= waiting (router/learn-listener-id)))
        (ui/select! robot "#trigger-behavior-selector" while-held)
        (ui/wait-for! #(= :momentary (get-in (attempt) [:target-action :behavior])))
        (ui/wait-for! #(= while-held (behavior-shown)))
        (is (= waiting (:learn-id (attempt))) "the same attempt")
        (is (= waiting (router/learn-listener-id)) "with its listener")
        (ui/assert-visible! "#trigger-learning-panel")
        (is (zero? (fixtures/undo-depth)) "the choice alone on a cell with no binding: no undo step")
        (is (false? (get-in (state/get-raw-state) [:project :dirty?])))
        (space-press!)
        (ui/wait-for! #(some? (binding :space)))
        (is (= {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary} (binding :space)))
        (ui/wait-for! #(nil? (attempt)))
        (is (= while-held (behavior-shown)) "shown as learned")
        (is (= 1 (fixtures/undo-depth)) "the binding: one step")))
    (testing "captured first, then While held: the existing binding changes, in a step of its own"
      (events/dispatch! {:event/type :ui/open-dialog :dialog-id :trigger-editor
                         :data {:col 1 :row 0 :cell-mode :cue :behavior :follow}})
      (ui/wait-for! #(= [1 0] ((juxt :col :row) (get-in (state/get-raw-state) [:ui :dialogs :trigger-editor]))))
      (ui/wait-for! #(= follow (behavior-shown)))
      (ui/click! robot "#trigger-learn-button")
      (ui/wait-for! #(= {:type :trigger-cue :target (tg/ck 1 0) :behavior :follow} (:target-action (attempt))))
      (ui/wait-for! #(= (:learn-id (attempt)) (router/learn-listener-id)))
      (key-press! :b)
      (ui/wait-for! #(= {:type :trigger-cue :target (tg/ck 1 0) :behavior :follow} (binding :b)))
      (ui/wait-for! #(nil? (attempt)))
      (is (= follow (behavior-shown)))
      (is (= 2 (fixtures/undo-depth)))
      (ui/select! robot "#trigger-behavior-selector" while-held)
      (ui/wait-for! #(= :momentary (:behavior (binding :b))))
      (ui/wait-for! #(= while-held (behavior-shown)))
      (is (= 3 (fixtures/undo-depth)) "the choice changed a binding: a step of its own")
      (is (nil? (attempt))))
    (testing "the editor closed, or on another cell, while its learn waits: the learn ends"
      (doseq [[[col row] away!] [[[2 0] #(ui/click! robot "#trigger-editor-done")]
                                 [[3 0] #(open-trigger-editor! 4 0 :cue)]]]
        (open-trigger-editor! col row :cue)
        (ui/wait-for! #(= [col row] ((juxt :col :row) (get-in (state/get-raw-state) [:ui :dialogs :trigger-editor]))))
        (ui/click! robot "#trigger-learn-button")
        (ui/wait-for! #(= (tg/key-at (state/get-raw-state) [col row]) (get-in (attempt) [:target-action :target])))
        (away!)
        (is (ui/wait-for! #(and (nil? (attempt)) (nil? (router/learn-listener-id)))))))))
