(ns ^:os-specific laser-show.ui-test.menu-bar-test
  "Menu bar in the title bar."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.app :as app]
            [laser-show.common.app-dirs :as app-dirs]
            [laser-show.dev-config :as dev-config]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.state.core :as state]
            [laser-show.state.examples :as examples]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.io File]
           [javafx.event Event]
           [javafx.scene Node]
           [javafx.scene.control CheckMenuItem Labeled Menu MenuButton MenuItem]
           [javafx.scene.input KeyCode KeyEvent]
           [javafx.stage Popup Stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- file-item ^MenuItem [text] (ui/menu-item "#file-menu" {:text text}))

(deftest save-as-is-always-enabled-test
  (is (nil? (get-in (state/get-raw-state) [:project :current-file])) "a new project, never saved")
  (is (false? (ui/on-fx-thread #(.isDisable (file-item "Save As...")))) "it can be saved under a name")
  (testing "and once it has a file"
    (events/write-state! assoc-in [:project :current-file] "test-output/shows/friday.zip")
    (ui/sync-fx!)
    (is (false? (ui/on-fx-thread #(.isDisable (file-item "Save As...")))))))

(deftest new-project-opens-the-default-show-test
  (let [shipped (get-in @persistent/default-show ["content.edn" :chains :cue-chains])
        cues #(get-in (state/get-raw-state) [:chains :cue-chains])]
    (is (seq shipped))
    (is (not= shipped (cues)) "UI tests start on the test starter, whose ids are its own")
    (ui/on-fx-thread #(.fire (file-item "New Project")))
    (ui/wait-for! #(= shipped (cues)))
    (is (= shipped (cues)) "the shipped show, its ids too")
    (is (nil? (get-in (state/get-raw-state) [:project :current-file])) "Save will ask where")
    (is (false? (get-in (state/get-raw-state) [:project :dirty?])))))

(deftest open-example-opens-the-example-test
  (let [example (get-in (examples/read-example :boxes-1) ["content.edn" :chains :cue-chains])
        cues #(get-in (state/get-raw-state) [:chains :cue-chains])
        ^Menu menu (file-item "Open Example")]
    (is (= (mapv :name examples/examples) (ui/menu-texts menu)) "every example, in order")
    (events/write-state! assoc-in [:project :dirty?] true)
    (testing "a show with unsaved changes: New's question first"
      (let [item (ui/menu-item menu {:id "menu-open-example-boxes-1"})]
        (ui/on-fx-thread #(.fire item)))
      (ui/assert-visible! "#unsaved-confirm-dialog")
      (is (str/includes? (ui/on-fx-thread #(.getText ^Labeled (ui/query "#unsaved-message"))) "before opening the example Boxes 1")
          "it names the example")
      (is (not= example (cues)) "not opened yet"))
    (testing "Don't Save opens it, with no file"
      (ui/click! (ui/robot) "#unsaved-discard")
      (ui/wait-for! #(= example (cues)))
      (is (= example (cues)))
      (is (nil? (get-in (state/get-raw-state) [:project :current-file])))
      (is (false? (get-in (state/get-raw-state) [:project :dirty?]))))))

(deftest test-app-touches-no-recent-file-test
  (let [show (str (java.io.File/createTempFile "menu-bar-test" ".zip"))
        recent (io/file (recent-file/default-path))]
    (try
      (is (nil? (get-in (state/get-raw-state) [:recent :path])) "start-test! sets no recent.edn")
      (events/write-state! assoc-in [:project :current-file] show)
      (events/dispatch! {:event/type :file/save})
      (ui/wait-for! #(= show (get-in (state/get-raw-state) [:project :current-file])))
      (ui/wait-for! #(some? (get-in (state/get-raw-state) [:project :last-saved])))
      (events/flush!)
      (is (not (.exists recent)) "a save in a test app remembers nothing")
      (finally (io/delete-file show true)))))

(defn- recent-items
  []
  (let [items (ui/menu-items (file-item "Open Recent"))]
    (ui/on-fx-thread #(mapv (fn [^MenuItem item] [(.getText item) (.isDisable item)]) items))))

(deftest open-recent-opens-through-open-test
  (test-files/with-temp-dir "menu-bar-recent"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            friday (str (io/file dir "friday.zip"))
            gone (str (io/file dir "gone.zip"))
            current-file #(get-in (state/get-raw-state) [:project :current-file])]
        (persistent/write-project! friday (persistent/project-files
                                           (assoc-in (state/get-raw-state) [:timing :bpm] 133.0)))
        (recent-file/write! recent [friday gone])
        (is (true? (ui/on-fx-thread #(.isDisable (file-item "Open Recent")))) "nothing listed yet")
        (events/write-state! #(-> %
                                  (assoc-in [:recent :path] recent)
                                  (assoc-in [:project :dirty?] true)))
        (testing "opening the File menu lists recent.edn's shows, a missing one greyed out"
          (ui/click! (ui/robot) "#file-menu")
          (ui/wait-for! #(= [["friday.zip" false] ["gone.zip" true]] (recent-items)))
          (is (= [["friday.zip" false] ["gone.zip" true]] (recent-items)))
          (is (false? (ui/on-fx-thread #(.isDisable (file-item "Open Recent")))))
          (ui/hide-context-menus!))
        (testing "a show with unsaved changes: Open's question first"
          (let [^Menu menu (file-item "Open Recent")]
            (ui/on-fx-thread #(.fire ^MenuItem (first (.getItems menu)))))
          (ui/assert-visible! "#unsaved-confirm-dialog")
          (is (nil? (current-file)) "not opened yet"))
        (testing "Don't Save opens it"
          (ui/click! (ui/robot) "#unsaved-discard")
          (ui/wait-for! #(= friday (current-file)))
          (is (= 133.0 (get-in (state/get-raw-state) [:timing :bpm]))))))))

(defn- transport-items
  []
  (let [^MenuButton menu (first (ui/query-all "#transport-menu"))]
    (ui/on-fx-thread #(into []
                            (comp (filter (fn [^MenuItem item] (.isVisible item)))
                                  (keep (fn [^MenuItem item] (.getText item))))
                            (.getItems menu)))))

(defn- press-in-main-window!
  [^KeyCode code]
  (let [^Node root (first (ui/query-all "#main-layout"))]
    (ui/on-fx-thread #(Event/fireEvent root (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false false false false)))
    (ui/sync-fx!)))

(deftest transport-menu-has-one-play-stop-item-test
  (let [robot (ui/robot)
        playing? #(get-in (state/get-raw-state) [:playback :playing?])]
    (is (= ["Play" "E-STOP" "Retrigger"] (transport-items)) "one item plays or stops, not Pause and Stop, and E-STOP")
    (testing "the open menu shows those three"
      (ui/click! robot "#transport-menu")
      (ui/wait-for! #(some? (ui/query ".menu-item")))
      (is (= 3 (count (filter #(.isVisible ^Node %) (ui/query-all ".menu-item")))))
      (ui/hide-context-menus!)
      (ui/wait-for! #(nil? (ui/query ".menu-item"))))
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! #(true? (playing?)))
    (ui/wait-for! #(= ["Stop" "E-STOP" "Retrigger"] (transport-items)))
    (is (= ["Stop" "E-STOP" "Retrigger"] (transport-items)))
    (testing "Escape is the E-STOP item's shortcut (R4)"
      (press-in-main-window! KeyCode/ESCAPE)
      (ui/wait-for! #(false? (playing?)))
      (is (true? (get-in (state/get-raw-state) [:vibe-runtime :estop?])))
      (is (nil? (get-in (state/get-raw-state) [:playback :active-cues (tg/ck 0 0)])) "the cue is let go")
      (ui/wait-for! #(= ["Play" "E-STOP is on" "Retrigger"] (transport-items))))))

(defn- view-item ^CheckMenuItem [text] (ui/menu-item "#view-menu" {:text text}))

(defn- pick-view-item! [text] (ui/fire-menu-item! "#view-menu" {:text text}))

(defn- press-shortcut-in-main-window!
  [^KeyCode code]
  (let [^Node root (first (ui/query-all "#main-layout"))
        mac? (= KeyCode/COMMAND (ui/shortcut-key-code))]
    (ui/on-fx-thread #(Event/fireEvent root (KeyEvent. KeyEvent/KEY_PRESSED "" "" code false (not mac?) false mac?)))
    (ui/sync-fx!)))

(deftest unimplemented-menu-items-are-gone-test
  (is (not-any? #{"Export..."} (ui/menu-texts "#file-menu")) "no exporter yet")
  (is (= ["New Project" "Open..." "Open Recent" "Open Example" "Save" "Save As..." "Import from rekordbox…" "Exit"] (ui/menu-texts "#file-menu")))
  (is (not-any? #{"Check for Updates"} (ui/menu-texts "#help-menu")) "releases carry no binaries yet")
  (is (some #{"About"} (ui/menu-texts "#help-menu")) "About stays")
  (is (= ["Show Preview" "Fullscreen"] (ui/menu-texts "#view-menu"))))

(deftest help-menu-is-the-users-test
  (is (= ["Documentation" "Open Log Folder" "Laser safety…" "About"] (ui/menu-texts "#help-menu"))
      "no debug items outside dev mode"))

(deftest open-log-folder-opens-it-test
  (let [opened (atom [])]
    (try
      (events/set-folder-opener! {:desktop-open (fn [^File dir] (swap! opened conj (.getAbsolutePath dir)) true)
                                  :os (constantly :macos)})
      (ui/fire-menu-item! "#help-menu" {:text "Open Log Folder"})
      (ui/wait-for! #(seq @opened))
      (is (= [(.getAbsolutePath (io/file (app-dirs/logs-dir)))] @opened) "the isolated log folder")
      (is (nil? (get-in (state/get-raw-state) [:ui :notice])) "no notice")
      (finally
        (events/set-folder-opener! nil)))))

(deftest show-preview-hides-and-restores-the-preview-test
  (let [visible? #(get-in (state/get-raw-state) [:ui :preview-visible?] true)]
    (ui/assert-visible! "#preview-panel")
    (is (true? (ui/on-fx-thread #(.isSelected (view-item "Show Preview")))) "checked while it shows")
    (testing "View > Show Preview hides it, and the tab gets the window"
      (pick-view-item! "Show Preview")
      (ui/wait-for! #(false? (visible?)))
      (ui/wait-for! #(nil? (ui/query "#preview-panel")))
      (is (nil? (ui/query "#main-split")))
      (ui/assert-visible! "#grid-cell-0-0")
      (is (false? (ui/on-fx-thread #(.isSelected (view-item "Show Preview"))))))
    (testing "Shortcut+P brings it back"
      (press-shortcut-in-main-window! KeyCode/P)
      (ui/wait-for! #(true? (visible?)))
      (ui/wait-for! #(some? (ui/query "#preview-panel")))
      (ui/assert-visible! "#main-split")
      (is (true? (ui/on-fx-thread #(.isSelected (view-item "Show Preview"))))))
    (testing "the tabs that never show it still don't, with it on"
      (events/dispatch! {:event/type :ui/set-active-tab :tab-id :settings})
      (ui/wait-for! #(nil? (ui/query "#preview-panel")))
      (testing "and off there, it stays off on the grid"
        (press-shortcut-in-main-window! KeyCode/P)
        (ui/wait-for! #(false? (visible?)))
        (events/dispatch! {:event/type :ui/set-active-tab :tab-id :grid})
        (ui/wait-for! #(some? (ui/query "#grid-cell-0-0")))
        (is (nil? (ui/query "#preview-panel")))
        (pick-view-item! "Show Preview")
        (ui/wait-for! #(some? (ui/query "#preview-panel")))))))

(defn- inspector
  ^Node []
  (first (ui/query-all ".inspector-root")))

(defn- showing-popups
  []
  (ui/on-fx-thread #(into [] (filter (fn [^Window w] (and (instance? Popup w) (.isShowing w)))) (Window/getWindows))))

(deftest renderer-inspector-is-dev-only-test
  (is (some? (first (ui/query-all "#main-layout"))) "the starter main window shows")
  (testing "a real menu item's map event: handled once, on the event thread, then the model and the view change"
    (let [handled (atom [])
          handle menu/handle
          visible? #(get-in (state/get-raw-state) [:ui :preview-visible?] true)]
      (ui/assert-visible! "#preview-panel")
      (with-redefs [menu/handle (fn [event]
                                  (when (= :view/toggle-preview (:event/type event))
                                    (swap! handled conj (events/on-event-thread?)))
                                  (handle event))]
        (pick-view-item! "Show Preview")
        (ui/wait-for! #(false? (visible?)))
        (ui/wait-for! #(nil? (ui/query "#preview-panel"))))
      (is (= [true] @handled))))
  (testing "F12 on the main window"
    (press-in-main-window! KeyCode/F12)
    (if (dev-config/validate-renders?)
      (testing "render validation: cljfx.dev's inspector, with the component tree, until the app is unmounted"
        (ui/wait-for! #(some? (inspector)))
        (let [root (inspector)]
          (is (ui/on-fx-thread #(some? (.lookup root ".tree-view")))))
        (app/stop!)
        (ui/wait-for! #(nil? (inspector)))
        (is (empty? (showing-popups))))
      (testing "without render validation: no inspector"
        (ui/sync-fx!)
        (is (nil? (inspector)))
        (is (empty? (showing-popups)))))))

(deftest fullscreen-follows-the-main-window-test
  (let [flag #(get-in (state/get-raw-state) [:ui :fullscreen?])
        main-stage #(ui/main-window)
        stage-full? #(ui/on-fx-thread (fn [] (.isFullScreen ^Stage (main-stage))))]
    (is (identical? (main-stage) (ui/on-fx-thread events/main-stage)) "the effect finds the app's window, not TestFX's")
    (is (not (stage-full?)))
    (ui/set-size! (main-stage) 1000 800)
    (ui/wait-for! #(= [0.0 0.0 1000.0 800.0]
                      (ui/on-fx-thread (fn [] (let [^Stage s (main-stage)]
                                                [(.getX s) (.getY s) (.getWidth s) (.getHeight s)])))))
    (try
      (testing "F11 puts the main window in fullscreen"
        (press-in-main-window! KeyCode/F11)
        (ui/wait-for! #(and (true? (flag)) (stage-full?)))
        (is (true? (ui/on-fx-thread #(.isSelected (view-item "Fullscreen"))))))
      (testing "Escape is E-STOP here: it goes dark and doesn't leave fullscreen"
        (ui/click! (ui/robot) "#grid-cell-0-0")
        (ui/wait-for! #(true? (get-in (state/get-raw-state) [:playback :playing?])))
        (ui/press! (ui/robot) KeyCode/ESCAPE)
        (ui/wait-for! #(and (false? (get-in (state/get-raw-state) [:playback :playing?]))
                            (true? (get-in (state/get-raw-state) [:vibe-runtime :estop?]))))
        (events/flush!)
        (ui/sync-fx!)
        (is (stage-full?))
        (is (true? (flag))))
      (testing "View > Fullscreen leaves it"
        (pick-view-item! "Fullscreen")
        (ui/wait-for! #(and (false? (flag)) (not (stage-full?))))
        (is (false? (ui/on-fx-thread #(.isSelected (view-item "Fullscreen"))))))
      (testing "the OS's own control: the flag follows the window both ways"
        (ui/on-fx-thread #(.setFullScreen ^Stage (main-stage) true))
        (ui/wait-for! #(true? (flag)))
        (ui/on-fx-thread #(.setFullScreen ^Stage (main-stage) false))
        (ui/wait-for! #(false? (flag)))
        (is (false? (ui/on-fx-thread #(.isSelected (view-item "Fullscreen"))))))
      (finally
        (ui/on-fx-thread #(some-> ^Stage (main-stage) (.setFullScreen false)))))))
