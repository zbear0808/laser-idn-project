(ns laser-show.ui-test.dialogs-test
  "Every dialog through the one shell: opened by its event with its title, closed by its
   window; ⌘Z undoes in each editor; Enter and Escape on the questions' buttons; About;
   a style reload and a republished effect reach an open dialog."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.registries :as registries]
            [laser-show.app :as app]
            [laser-show.css.core :as css]
            [laser-show.events.core :as events]
            [laser-show.routing.step-grid :as step-grid]
            [laser-show.routing.reroute :as reroute]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recovery-store :as recovery-store]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui]
            [laser-show.views.root :as root])
  (:import [java.io File]
           [javafx.event Event]
           [javafx.scene Node Parent Scene]
           [javafx.scene.control Button Labeled TextField]
           [javafx.scene.input KeyCode MouseButton]
           [javafx.stage Stage WindowEvent]
           [org.testfx.api FxRobot FxRobotInterface]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- dialog-open? [id] (true? (get-in (state/get-raw-state) [:ui :dialogs id :open?])))

(defn- cue-name [col row] (get-in (state/get-raw-state) (tg/cue-path (state/get-raw-state) [col row] :name)))

(defn- show-name
  []
  (get-in (state/get-raw-state) (conj (shows/show-path (show-editor/dialog-show)) :name)))

(defn- waited?
  [pred]
  (try (ui/wait-for! pred) true
       (catch clojure.lang.ExceptionInfo _ false)))

(defn- in-stage
  ^Node [^Stage stage ^String selector]
  (ui/on-fx-thread #(some-> stage .getScene .getRoot (.lookup selector))))

(defn- button-in
  ^Button [^Stage stage text]
  (ui/on-fx-thread
   #(some (fn [n] (when (and (instance? Button n) (= text (.getText ^Labeled n))) n))
          (tree-seq (fn [n] (instance? Parent n))
                    (fn [^Parent p] (seq (.getChildrenUnmodifiable p)))
                    (.getRoot (.getScene stage))))))

(defn- focus-node!
  [^FxRobot robot ^Node node]
  (.interact robot
             (reify Runnable
               (run [_]
                 (let [window (.getWindow (.getScene node))]
                   (when (instance? Stage window) (.toFront ^Stage window))
                   (.requestFocus window)
                   (.requestFocus node)))))
  (ui/wait-for! #(ui/on-fx-thread (fn [] (identical? node (some-> node .getScene .getFocusOwner)))))
  (ui/wait-for! #(ui/on-fx-thread (fn [] (.isFocused (.getWindow (.getScene node)))))))

(defn- focus-window!
  [^FxRobot robot ^Stage stage]
  (.interact robot
             (reify Runnable
               (run [_]
                 (.toFront stage)
                 (.requestFocus stage))))
  (ui/wait-for! #(ui/on-fx-thread (fn [] (.isFocused stage)))))

(defn- request-close!
  [^Stage stage]
  (ui/on-fx-thread #(Event/fireEvent stage (WindowEvent. stage WindowEvent/WINDOW_CLOSE_REQUEST)))
  (ui/sync-fx!))

(defn- a1-reroute-and-steps!
  []
  (events/write-state! #(-> %
                            (tg/assoc-cue-in [0 0] [:name] "Intro")
                            (tg/assoc-cue-in [0 0] [:reroutes]
                                             [(-> (reroute/instance)
                                                  (assoc :id #uuid "00000000-0000-0000-0000-00000000d1a1"))])
                            (tg/update-cue-in [0 0] [] dissoc :target)
                            (tg/assoc-cue-in [0 0] [:target-steps] (step-grid/from-target nil)))))

(defn- make-dirty!
  []
  (events/dispatch! {:event/type :cue-chain/set-name :col 2 :row 0 :name "Dirty"})
  (ui/wait-for! #(true? (get-in (state/get-raw-state) [:project :dirty?]))))

(def ^:private opened-show
  {:open? false :mode :report :file "friday.zip" :hardware {} :chains {} :pins {}})

(def ^:private dialogs
  [{:id :effect-chain-editor
    :open {:event/type :effect-chain/open-editor :col 0 :row 0}
    :title "Effects Chain - Cell A1"}
   {:id :cue-chain-editor
    :open {:event/type :cue-chain/open-editor :col 0 :row 0}
    :title "Cue Chain Editor - Intro (Cell A1)"}
   {:id :timeline-cue-editor
    :open {:event/type :shows/new-from-cue :col 1 :row 0}
    :title "Timeline Editor - Untitled"}
   {:id :quantize-settings
    :open {:event/type :timeline/open-quantize-settings}
    :title "Quantize Settings"}
   {:id :reroute-editor
    :open {:event/type :ui/open-dialog :dialog-id :reroute-editor :data {:cue-key (tg/ck 0 0)}}
    :title "Reroute — Cue A1 \"Intro\""}
   {:id :step-grid-editor
    :open {:event/type :step-grid/open :cue-key (tg/ck 0 0)}
    :title "Steps — Cue A1 \"Intro\""}
   {:id :add-projector-manual
    :open {:event/type :ui/open-dialog :dialog-id :add-projector-manual}
    :title "Add Projector"}
   {:id :zone-group-editor
    :open {:event/type :zone-groups/add}
    :title "New Zone Group"}
   {:id :trigger-editor
    :open {:event/type :ui/open-dialog :dialog-id :trigger-editor :data {:col 0 :row 0 :cell-mode :cue}}
    :title "Controls — Cue Cell A1"}
   {:id :unsaved-confirm
    :before make-dirty!
    :open {:event/type :file/new-project}
    :title "Unsaved changes"}
   {:id :rig-report
    :before #(events/write-state! assoc-in [:ui :dialogs :rig-report] opened-show)
    :open {:event/type :rig/open-report}
    :title "friday.zip on this rig"}
   {:id :confirm
    :before #(events/write-state! assoc-in [:ui :dialogs :confirm]
                                  {:open? true :title "Remove Intro?" :message "It goes from the grid."
                                   :confirm-event {:event/type :cue-chain/set-name :col 0 :row 0 :name "Gone"}})
    :title "Remove Intro?"}
   {:id :recovery-offer
    :before #(events/write-state! assoc-in [:ui :dialogs :recovery-offer]
                                  {:open? true :zip "/nowhere/show.zip" :source nil :written-at 1000000})
    :title "Recover unsaved work"}
   {:id :about
    :open {:event/type :help/about}
    :title "About Laser Show"}
   {:id :hazard
    :open {:event/type :help/laser-safety}
    :title "Laser safety"
    :close-quits? true}
   {:id :rekordbox-import
    :open {:event/type :rekordbox-import/open}
    :title "Import from rekordbox"}
   {:id :ilda-export
    :before #(events/write-state! assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :service-id 0 :enabled? true}})
    :open {:event/type :ilda/export :key (tg/ck 0 0)}
    :title "Export ILDA File"}
   {:id :export
    :before #(events/write-state! assoc-in [:backend :output :exporters :acme/points]
                                  {:id :acme/points :name "Points" :extension "txt" :kinds #{:cue} :fields []})
    :open {:event/type :export/open :exporter :acme/points :kind :cue :key (tg/ck 0 0)}
    :title "Export"}])

(deftest each-dialog-opens-with-its-expected-title-test
  (a1-reroute-and-steps!)
  (doseq [{:keys [id open title before close-quits?]} dialogs]
    (testing (str id)
      (when before (before))
      (when open (events/dispatch! open))
      (is (waited? #(ui/window-showing? title)) (str title " opens; showing: " (pr-str (ui/window-titles))))
      (is (dialog-open? id))
      (when-let [stage (ui/stage-titled title)]
        (request-close! stage)
        (if close-quits?
          (do (events/flush!)
              (is (ui/window-showing? title) (str title "'s window close is Quit, which the test app ignores"))
              (is (dialog-open? id))
              (events/dispatch! {:event/type :ui/close-dialog :dialog-id id}))
          (is (waited? #(not (ui/window-showing? title))) (str title " closes through its window's close")))
        (is (waited? #(not (dialog-open? id)))))))
  (testing "the confirm closed by its window's close continued with nothing"
    (is (= "Intro" (cue-name 0 0))))
  (testing "every registered window has been exercised"
    (is (= (set (map :id dialogs)) (set (map first root/dialog-registry))))))

(def ^:private editors
  [{:open {:event/type :cue-chain/open-editor :col 0 :row 0}
    :title "Cue Chain Editor"
    :focus "Close"
    :edit {:event/type :cue-chain/set-name :col 0 :row 0}
    :value #(cue-name 0 0)}
   {:open {:event/type :ui/open-dialog :dialog-id :reroute-editor :data {:cue-key (tg/ck 0 0)}}
    :title "Reroute"
    :focus "#reroute-window-close"
    :edit {:event/type :cue-chain/set-name :col 0 :row 0}
    :value #(cue-name 0 0)}
   {:open {:event/type :shows/new-from-cue :col 0 :row 0}
    :title "Timeline Editor"
    :focus "Close"
    :edit #(hash-map :event/type :timeline/set-name :show-id (show-editor/dialog-show))
    :value show-name}])

(deftest ^:os-specific undo-shortcut-works-in-every-editor-dialog-test
  (let [robot (ui/robot)]
    (a1-reroute-and-steps!)
    (doseq [{:keys [open title focus edit value]} editors]
      (testing title
        (events/dispatch! open)
        (ui/wait-for! #(some? (ui/stage-titled title)))
        (let [before (value)
              after (str "Edited in " title)]
          (events/dispatch! (assoc (if (fn? edit) (edit) edit) :name after))
          (ui/wait-for! #(= after (value)))
          (let [stage (ui/stage-titled title)
                node (if (str/starts-with? focus "#") (in-stage stage focus) (button-in stage focus))]
            (is (some? node) (str "a " focus " button to leave the focus on"))
            (focus-node! robot node)
            (ui/press! robot KeyCode/SHORTCUT KeyCode/Z)
            (is (waited? #(= before (value))) "⌘Z (Ctrl+Z) undid the edit")
            (testing "and ⇧⌘Z redoes it"
              (ui/press! robot KeyCode/SHORTCUT KeyCode/SHIFT KeyCode/Z)
              (is (waited? #(= after (value)))))
            (is (ui/on-fx-thread #(.isShowing stage)) "the window stays open")
            (request-close! stage)
            (ui/wait-for! #(nil? (ui/stage-titled title)))))))))

(deftest timeline-space-still-toggles-play-test
  (let [robot (ui/robot)
        id (show-editor/new-show-from-cue! 0 0)
        timing #(get-in (state/get-raw-state) [:playback :active-cues (shows/play-key id)])]
    (ui/wait-for! #(some? (ui/stage-titled "Timeline Editor")))
    (ui/assert-visible! "#timeline-lanes")
    (ui/focus! robot "#timeline-readout")
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(and (some? (timing)) (not (:paused? (timing)))))
    (ui/press! robot KeyCode/SPACE)
    (ui/wait-for! #(nil? (timing)))
    (testing "but Space typed into the show's name is a space, and doesn't play"
      (let [stage (ui/stage-titled "Timeline Editor")
            label (in-stage stage ".dialog-name-label")]
        (is (some? label))
        (.doubleClickOn ^FxRobotInterface robot label (into-array MouseButton [MouseButton/PRIMARY]))
        (ui/wait-for! #(some? (in-stage stage ".dialog-name-field")))
        (let [^TextField field (in-stage stage ".dialog-name-field")]
          (ui/wait-for! #(ui/on-fx-thread (fn [] (identical? field (.getFocusOwner (.getScene field))))))
          (ui/press! robot KeyCode/SPACE)
          (ui/wait-for! #(str/includes? (ui/on-fx-thread (fn [] (.getText field))) " "))
          (events/flush!)
          (is (nil? (timing)) "still stopped")
          (ui/press! robot KeyCode/ESCAPE)
          (ui/wait-for! #(nil? (in-stage stage ".dialog-name-field")))
          (events/flush!)
          (is (not (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?]))) "Escape ends the rename only"))))))

(defn- default-button-focused?
  [^Stage stage]
  (ui/on-fx-thread #(let [owner (some-> stage .getScene .getFocusOwner)]
                      (and (instance? Button owner) (.isDefaultButton ^Button owner)))))

(deftest ^:os-specific question-dialogs-keep-enter-and-escape-test
  (let [robot (ui/robot)
        ask! (fn [id open title]
               (if (fn? open) (open) (events/dispatch! open))
               (ui/wait-for! #(ui/window-showing? title))
               (focus-window! robot (ui/stage-titled title))
               (is (dialog-open? id))
               (is (waited? #(default-button-focused? (ui/stage-titled title)))
                   (str title ": its default button has the focus, so Enter takes it on every OS")))
        closed? (fn [id title] (waited? #(and (not (dialog-open? id)) (not (ui/window-showing? title)))))
        confirm #(events/write-state! assoc-in [:ui :dialogs :confirm]
                                      {:open? true :title "Rename A1?"
                                       :confirm-event {:event/type :cue-chain/set-name :col 0 :row 0 :name "Confirmed"}})]
    (testing "the confirm: Escape cancels, Enter confirms"
      (ask! :confirm confirm "Rename A1?")
      (ui/press! robot KeyCode/ESCAPE)
      (is (closed? :confirm "Rename A1?"))
      (events/flush!)
      (is (nil? (cue-name 0 0)) "cancelled: nothing done")
      (ask! :confirm confirm "Rename A1?")
      (ui/press! robot KeyCode/ENTER)
      (is (closed? :confirm "Rename A1?"))
      (is (waited? #(= "Confirmed" (cue-name 0 0))) "confirmed: its event ran"))
    (testing "the rig report: Enter and Escape both close it"
      (events/write-state! assoc-in [:ui :dialogs :rig-report] opened-show)
      (doseq [k [KeyCode/ENTER KeyCode/ESCAPE]]
        (ask! :rig-report {:event/type :rig/open-report} "friday.zip on this rig")
        (ui/press! robot k)
        (is (closed? :rig-report "friday.zip on this rig") (str k))))
    (testing "About: Enter and Escape both close it"
      (doseq [k [KeyCode/ENTER KeyCode/ESCAPE]]
        (ask! :about {:event/type :help/about} "About Laser Show")
        (ui/press! robot k)
        (is (closed? :about "About Laser Show") (str k))))
    (testing "the recovery question: Escape is Don't restore"
      (ask! :recovery-offer #(events/write-state! assoc-in [:ui :dialogs :recovery-offer]
                                                  {:open? true :source nil :written-at 1000000})
            "Recover unsaved work")
      (ui/press! robot KeyCode/ESCAPE)
      (is (closed? :recovery-offer "Recover unsaved work")))
    (testing "unsaved changes: Escape cancels, Enter saves"
      (let [file (File/createTempFile "dialogs-test" ".zip")
            path (.getPath file)]
        (try
          (.delete file)
          (events/write-state! assoc-in [:project :current-file] path)
          (make-dirty!)
          (ask! :unsaved-confirm {:event/type :file/new-project} "Unsaved changes")
          (ui/press! robot KeyCode/ESCAPE)
          (is (closed? :unsaved-confirm "Unsaved changes"))
          (is (true? (get-in (state/get-raw-state) [:project :dirty?])) "cancelled: still unsaved")
          (is (not (.exists file)))
          (ask! :unsaved-confirm {:event/type :file/new-project} "Unsaved changes")
          (ui/press! robot KeyCode/ENTER)
          (is (closed? :unsaved-confirm "Unsaved changes"))
          (is (waited? #(.exists file)) "saved before the new project")
          (finally (io/delete-file file true)))))))

(deftest help-about-opens-the-about-dialog-test
  (let [robot (ui/robot)]
    (ui/click! robot "#help-menu")
    (ui/click! robot "#help-about")
    (when (is (waited? #(ui/window-showing? "About Laser Show")) "Help > About opens the About window")
      (is (dialog-open? :about))
      (ui/assert-text! "#about-version" "Version dev")
      (ui/assert-visible! "#about-close")
      (ui/click! robot "#about-close")
      (ui/wait-for! #(not (ui/window-showing? "About Laser Show")))
      (is (not (dialog-open? :about))))
    (is (some? (ui/main-window)) "the main window stays")))

(defn- stylesheets [^Scene scene] (ui/on-fx-thread #(vec (.getStylesheets scene))))

(deftest reload-styles-reaches-an-open-dialog-test
  (let [marker-file (doto (File/createTempFile "dialogs-test-marker" ".css")
                      (spit ".dialogs-test-marker { }"))
        marker (str (.toURI marker-file))
        original css/all-stylesheet-urls]
    (try
      (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0})
      (ui/wait-for! #(some? (ui/stage-titled "Cue Chain Editor")))
      (let [stage (ui/stage-titled "Cue Chain Editor")
            scene (ui/on-fx-thread #(.getScene stage))
            main-scene (ui/on-fx-thread #(.getScene (ui/main-window)))]
        (is (not-any? #{marker} (stylesheets scene)))
        (with-redefs [css/all-stylesheet-urls #(conj (original) marker)]
          (events/dispatch! {:event/type :dev/reloaded :kind :styles})
          (is (waited? #(some #{marker} (stylesheets main-scene))) "the main window takes it")
          (is (waited? #(some #{marker} (stylesheets scene))) "and so does the open dialog's scene")
          (is (identical? stage (ui/stage-titled "Cue Chain Editor")) "the same window, still open")
          (is (identical? scene (ui/on-fx-thread #(.getScene stage))) "with the same scene")))
      (finally
        (io/delete-file marker-file true)))))

(deftest a-re-registered-effect-reaches-an-open-bank-test
  (let [robot (ui/robot)
        scale (effects/get-effect :scale)
        added #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [1 0] :items 0))]
    (is (waited? #(= (:effects (registries/descriptors)) (get-in (state/get-raw-state) [:backend :registries :effects])))
        "start-test! published the registries")
    (try
      (events/dispatch! {:event/type :effect-chain/open-editor :col 1 :row 0})
      (ui/wait-for! #(some? (ui/bank-button "Scale")))
      (effects/register-effect! (-> scale (assoc :name "Size") (assoc-in [:parameters 0 :default] 7.0)))
      (events/dispatch! (registries/published-event))
      (is (waited? #(some? (ui/bank-button "Size"))) "the open bank shows the new name")
      (is (nil? (ui/bank-button "Scale")))
      (ui/click-node! robot (ui/bank-button "Size"))
      (ui/wait-for! #(= :scale (:effect-id (added))))
      (is (= 7.0 (get-in (added) [:params :x-scale])) "and a click adds it with the new default")
      (finally
        (effects/register-effect! scale)
        (events/dispatch! (registries/published-event))))))

(deftest laser-safety-notice-test
  (let [robot (ui/robot)
        title "Laser safety"]
    (events/dispatch! {:event/type :help/laser-safety})
    (ui/wait-for! #(ui/window-showing? title))
    (focus-window! robot (ui/stage-titled title))
    (testing "it says what the software can't do"
      (ui/wait-for! #(some? (ui/query "#hazard-text")))
      (is (str/includes? (ui/on-fx-thread #(.getText ^Labeled (ui/query "#hazard-lead")))
                         "Lasers can blind people and start fires.")))
    (testing "Enter doesn't skip it"
      (ui/press! robot KeyCode/ENTER)
      (events/flush!)
      (ui/sync-fx!)
      (is (ui/window-showing? title))
      (is (dialog-open? :hazard)))
    (testing "I understand closes it"
      (ui/click! robot "#hazard-ok")
      (is (waited? #(and (not (dialog-open? :hazard)) (not (ui/window-showing? title))))))))

(defn- sr-undo-count [] (count (get-in (state/get-raw-state) [:history :undo-stack])))

(def ^:private sr-name-dialogs
  [{:prefix "cue-chain" :dialog-id :cue-chain-editor :title "Cue Chain Editor"
    :open #(do (events/write-state! tg/assoc-cue-in [0 0] [:name] "Opener")
               (events/dispatch! {:event/type :cue-chain/open-editor :col 0 :row 0}))
    :name #(cue-name 0 0)
    :away (fn [robot stage] (ui/click-node! robot (in-stage stage "#cue-chain-close")))}
   {:prefix "effect-chain" :dialog-id :effect-chain-editor :title "Effects Chain"
    :open #(do (events/write-state! tg/with-fx [0 0] {:name "Opener" :active? false :items []})
               (events/dispatch! {:event/type :effect-chain/open-editor :col 0 :row 0}))
    :name #(get-in (state/get-raw-state) (tg/fx-path (state/get-raw-state) [0 0] :name))
    :away (fn [robot stage] (ui/click-node! robot (in-stage stage "#effect-chain-close")))}
   {:prefix "timeline-show" :dialog-id :timeline-cue-editor :title "Timeline Editor"
    :open #(do (events/write-state! tg/assoc-cue-in [1 0] [:name] "Opener")
               (events/dispatch! {:event/type :shows/new-from-cue :col 1 :row 0})
               (ui/wait-for! (fn [] (= "Opener" (show-name)))))
    :name show-name
    :away (fn [robot stage] (focus-node! robot (in-stage stage "#timeline-readout")))}])

(defn- sr-untouched-name-field!
  [robot {:keys [prefix dialog-id title open]}]
  (open)
  (ui/wait-for! #(some? (ui/stage-titled title)))
  (let [stage (ui/stage-titled title)]
    (ui/wait-for! #(some? (in-stage stage (str "#" prefix "-name-label"))))
    (events/dispatch! {:event/type :ui/update-dialog-data :dialog-id dialog-id :editing-name? true})
    (ui/wait-for! #(some? (in-stage stage (str "#" prefix "-name-field"))))
    (let [^TextField field (in-stage stage (str "#" prefix "-name-field"))]
      (focus-node! robot field)
      [stage field])))

(defn- sr-name-field!
  [robot dialog]
  (let [[_ ^TextField field :as opened] (sr-untouched-name-field! robot dialog)]
    (ui/on-fx-thread #(.setText field "Closer"))
    opened))

(deftest enter-on-an-untouched-blank-name-changes-nothing-test
  (let [robot (ui/robot)
        cell #(tg/cue-at (state/get-raw-state) [5 3])
        [stage _] (sr-untouched-name-field! robot (assoc (first sr-name-dialogs)
                                                         :open #(events/dispatch! {:event/type :cue-chain/open-editor :col 5 :row 3})))
        before (sr-undo-count)]
    (ui/press! robot KeyCode/ENTER)
    (ui/wait-for! #(nil? (in-stage stage "#cue-chain-name-field")))
    (events/flush!)
    (is (= {:items []} (cell)) "the cell stays empty")
    (is (= before (sr-undo-count)) "no undo step")))

(deftest enter-renames-a-chain-once-test
  (let [robot (ui/robot)
        {:keys [prefix name] :as d} (first sr-name-dialogs)
        [stage ^TextField field] (sr-name-field! robot d)
        before (sr-undo-count)]
    (ui/press! robot KeyCode/ENTER)
    (ui/wait-for! #(= "Closer" (name)))
    (ui/wait-for! #(nil? (in-stage stage (str "#" prefix "-name-field"))))
    (events/flush!)
    (is (= (inc before) (sr-undo-count)) "one undo step: the blur after Enter sends nothing more")
    (is (not (ui/on-fx-thread #(.isFocused field))))))

(deftest escape-keeps-a-chains-old-name-test
  (let [robot (ui/robot)
        {:keys [prefix name] :as d} (first sr-name-dialogs)
        [stage _] (sr-name-field! robot d)
        before (sr-undo-count)]
    (ui/press! robot KeyCode/ESCAPE)
    (ui/wait-for! #(nil? (in-stage stage (str "#" prefix "-name-field"))))
    (events/flush!)
    (is (= "Opener" (name)))
    (is (= before (sr-undo-count)) "no undo step")
    (is (not (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?]))) "and no BLACKOUT")))

(deftest a-chain-name-typed-then-clicked-away-is-kept-test
  (let [robot (ui/robot)]
    (doseq [{:keys [prefix name away dialog-id] :as d} sr-name-dialogs]
      (testing prefix
        (let [[stage _] (sr-name-field! robot d)
              before (sr-undo-count)]
          (away robot stage)
          (is (waited? #(= "Closer" (name))) "the typed name is kept")
          (events/flush!)
          (is (= (inc before) (sr-undo-count)) "one undo step")
          (events/dispatch! {:event/type :ui/close-dialog :dialog-id dialog-id})
          (ui/wait-for! #(not (dialog-open? dialog-id))))))))

(defn- sr-show-files
  [cue-name]
  (persistent/project-files (tg/with-cue (domains/build-initial-state) [3 3] {:name cue-name :items []})))

(defn- sr-start-with-copy!
  [^File dir source]
  (let [rec (io/file dir "recovery")]
    (recovery-store/discard! recovery-store/flush-ms)
    (.mkdirs rec)
    (is (:saved? (persistent/write-project! (str (io/file rec "show.zip")) (sr-show-files "Recovered"))))
    (spit (io/file rec "show.edn") (pr-str {:source source}))
    (app/start-test! (assoc-in (persistent/default-show-state (domains/build-initial-state))
                               [:rig-file :path] (str (io/file dir "rig.edn"))))
    (ui/wait-for! #(ui/window-showing? "Recover unsaved work"))))

(deftest recovery-offer-restores-the-show-test
  (test-files/with-temp-dir "recovery-offer-test"
    (fn [^File dir]
      (try
        (let [robot (ui/robot)
              source (str (io/file dir "friday.zip"))
              stage #(ui/stage-titled "Recover unsaved work")]
          (is (:saved? (persistent/write-project! source (sr-show-files "Before"))))
          (.setLastModified (io/file source) 1000000)
          (testing "Restore opens the copy, unsaved, on its source's path"
            (sr-start-with-copy! dir source)
            (is (str/includes? (ui/on-fx-thread #(.getText ^Labeled (in-stage (stage) "#recovery-offer-message")))
                               "friday.zip"))
            (ui/click-node! robot (in-stage (stage) "#recovery-offer-restore"))
            (ui/wait-for! #(= "Recovered" (cue-name 3 3)))
            (ui/wait-for! #(not (ui/window-showing? "Recover unsaved work")))
            (is (= source (get-in (state/get-raw-state) [:project :current-file])))
            (is (true? (get-in (state/get-raw-state) [:project :dirty?]))))
          (testing "Don't restore keeps the copy aside and opens nothing"
            (sr-start-with-copy! dir source)
            (ui/click-node! robot (in-stage (stage) "#recovery-offer-decline"))
            (ui/wait-for! #(not (ui/window-showing? "Recover unsaved work")))
            (ui/wait-for! #(some (fn [n] (str/starts-with? n "declined-")) (.list (io/file dir "recovery"))))
            (is (= (tg/file-cue-in @persistent/default-show [3 3] :name) (cue-name 3 3))
                "the default show's cue, not the copy's")
            (is (not (.exists (io/file dir "recovery" "show.zip"))))))
        (finally
          (recovery-store/discard! recovery-store/flush-ms))))))
