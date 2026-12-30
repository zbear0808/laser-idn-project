(ns ^:os-specific laser-show.ui-test.timeline-toolbar-test
  "The timeline's top bar: too narrow, it tucks into » whose items do what the tucked
   controls do, all at one height; wide, nothing tucks. The show's name always shows and
   renames in place."
  (:require [clojure.set :as set]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.show-lock :as show-lock]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control ButtonBase CheckMenuItem Labeled Menu MenuButton MenuItem SeparatorMenuItem TextField ToggleButton]
           [javafx.scene.input KeyCode MouseButton]
           [javafx.scene.robot Robot]
           [javafx.scene.text Text]
           [javafx.stage Stage Window]
           [org.testfx.api FxRobotInterface]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private tuckable-units
  ["timeline-toolbar-position" "timeline-toolbar-tempo" "timeline-toolbar-ruler" "timeline-toolbar-add-track"
   "timeline-toolbar-add-folder" "timeline-toolbar-snap" "timeline-toolbar-quantize" "timeline-toolbar-loop"
   "timeline-toolbar-follow" "timeline-toolbar-automation" "timeline-toolbar-zoom"])

(def ^:private unit-items
  {"timeline-toolbar-position" []
   "timeline-toolbar-tempo" ["timeline-overflow-tempo-lock"]
   "timeline-toolbar-ruler" ["timeline-overflow-ruler"]
   "timeline-toolbar-add-track" ["timeline-overflow-add-track"]
   "timeline-toolbar-add-folder" ["timeline-overflow-add-folder" "timeline-overflow-import-midi"]
   "timeline-toolbar-snap" ["timeline-overflow-snap"]
   "timeline-toolbar-quantize" ["timeline-overflow-quantize-menu"]
   "timeline-toolbar-loop" ["timeline-overflow-loop" "timeline-overflow-loop-range"]
   "timeline-toolbar-follow" ["timeline-overflow-follow"]
   "timeline-toolbar-automation" ["timeline-overflow-automation-mode" "timeline-overflow-draw-mode"]
   "timeline-toolbar-zoom" ["timeline-overflow-zoom-out" "timeline-overflow-zoom-in" "timeline-overflow-zoom-fit"]})

(defn- toolbar-editor-stage ^Stage [] (ui/stage-titled "Timeline Editor"))

(defn- in-editor ^Node [selector]
  (ui/on-fx-thread #(.lookup (.getRoot (.getScene (toolbar-editor-stage))) selector)))

(defn- shown-in-tree? [^Node n]
  (every? #(.isVisible ^Node %) (take-while some? (iterate #(.getParent ^Node %) n))))

(defn- toolbar-buttons []
  (ui/on-fx-thread
   #(->> (tree-seq (fn [n] (instance? Parent n))
                   (fn [^Parent p] (seq (.getChildrenUnmodifiable p)))
                   (.lookup (.getRoot (.getScene (toolbar-editor-stage))) "#timeline-toolbar"))
         (filter (fn [n] (and (instance? ButtonBase n) (shown-in-tree? n))))
         vec)))

(defn- toolbar-shown-text [^Labeled l]
  (some-> ^Text (.lookup l ".text") .getText))

(defn- button-fit
  [^Labeled b]
  (ui/on-fx-thread
   (fn []
     (let [g (.getGraphic b)
           bounds (.localToScene b (.getBoundsInLocal b))
           t (.getText b)]
       {:id (.getId b)
        :wide-enough? (>= (+ 0.5 (.getWidth b)) (.prefWidth b -1))
        :graphic-whole? (or (nil? g)
                            (and (.isVisible g)
                                 (>= (+ 0.5 (.getWidth (.getLayoutBounds g))) (.prefWidth g -1))
                                 (or (not (instance? Labeled g))
                                     (= (.getText ^Labeled g) (toolbar-shown-text g)))))
        :text-whole? (or (empty? t) (= t (toolbar-shown-text b)))
        :in-window? (and (<= 0.0 (.getMinX bounds)) (<= (.getMaxX bounds) (+ 0.5 (.getWidth (.getScene b)))))
        :height (Math/round (.getHeight b))}))))

(defn- toolbar-size! [width]
  (ui/set-size! (toolbar-editor-stage) width 700)
  (ui/wait-for! #(= (double width) (ui/on-fx-thread (fn [] (.getWidth (toolbar-editor-stage)))))))

(defn- open-toolbar-editor-at! [width]
  (show-editor/new-show-from-cue! 0 0)
  (ui/wait-for! show-editor/editor-shown?)
  (toolbar-size! width))

(defn- toolbar-settled? [pred]
  (try (ui/wait-for! pred)
       (catch clojure.lang.ExceptionInfo _ false)))

(defn- all-fit? [fits]
  (every? (fn [{:keys [wide-enough? graphic-whole? text-whole? in-window?]}]
            (and wide-enough? graphic-whole? text-whole? in-window?))
          fits))

(defn- tucked-units []
  (ui/on-fx-thread #(set (remove (fn [id] (shown-in-tree? (in-editor (str "#" id)))) tuckable-units))))

(defn- overflow-button ^MenuButton [] (in-editor "#timeline-overflow"))

(defn- overflow-items []
  (ui/on-fx-thread #(vec (.getItems (overflow-button)))))

(defn- shown-item-ids []
  (ui/on-fx-thread #(set (keep (fn [^MenuItem it]
                                 (when (and (.isVisible it) (not (instance? SeparatorMenuItem it))) (.getId it)))
                               (.getItems (overflow-button))))))

(defn- expected-item-ids [tucked]
  (set (mapcat unit-items tucked)))

(defn- assert-bar-fits! [width]
  (testing (str "at " width " px every shown button is as wide as its icon and text need, inside the window")
    (toolbar-settled? #(all-fit? (mapv button-fit (toolbar-buttons))))
    (doseq [fit (mapv button-fit (toolbar-buttons))]
      (is (:wide-enough? fit) (str (:id fit) " is narrower than it wants"))
      (is (:graphic-whole? fit) (str (:id fit) "'s icon is cut"))
      (is (:text-whole? fit) (str (:id fit) "'s text is cut"))
      (is (:in-window? fit) (str (:id fit) " is outside the window")))
    (is (= 1 (count (set (map :height (mapv button-fit (toolbar-buttons))))))
        "the bar's buttons share one height"))
  (testing "transport, record, E-STOP, BLACKOUT, the name and the panel toggles never tuck"
    (doseq [id ["#timeline-toolbar-title" "#timeline-toolbar-transport" "#timeline-record"
                "#timeline-estop-btn" "#timeline-blackout-btn"
                "#timeline-toolbar-panels"]]
      (is (ui/on-fx-thread #(shown-in-tree? (in-editor id))) id))))

(defn- assert-overflow-holds-the-tucked! []
  (testing "» shows, and its menu holds exactly the tucked controls"
    (ui/wait-for! #(ui/on-fx-thread (fn [] (shown-in-tree? (overflow-button)))))
    (is (seq (tucked-units)))
    (ui/wait-for! #(= (expected-item-ids (tucked-units)) (shown-item-ids)))
    (is (= (expected-item-ids (tucked-units)) (shown-item-ids)))))

(defn- fire-item! [^MenuItem item]
  (ui/on-fx-thread #(.fire item)))

(defn- item-by-id [items id]
  (some #(when (= id (.getId ^MenuItem %)) %) items))

(defn- loop-on? []
  (boolean (get-in (state/get-raw-state) (conj (shows/show-path (show-editor/dialog-show)) :loop :enabled?))))

(deftest timeline-toolbar-tucks-what-doesnt-fit-test
  (open-toolbar-editor-at! 960)
  (assert-bar-fits! 960)
  (assert-overflow-holds-the-tucked!)
  (toolbar-size! 580)
  (assert-bar-fits! 580)
  (assert-overflow-holds-the-tucked!)
  (testing "at 580 px the loop toggle and the snap dropdown are tucked"
    (is (contains? (tucked-units) "timeline-toolbar-loop"))
    (is (contains? (tucked-units) "timeline-toolbar-snap")))
  (let [robot (ui/robot)]
    (ui/click! robot "#timeline-overflow")
    (ui/wait-for! #(ui/on-fx-thread (fn [] (.isShowing (overflow-button)))))
    (testing "Loop in the menu shows the toggle's state and flips the loop as the toggle does"
      (let [was (loop-on?)
            item (item-by-id (overflow-items) "timeline-overflow-loop")]
        (is (= was (ui/on-fx-thread #(.isSelected ^javafx.scene.control.CheckMenuItem item))))
        (fire-item! item)
        (ui/wait-for! #(= (not was) (loop-on?)))
        (ui/wait-for! #(= (not was) (ui/on-fx-thread (fn [] (.isSelected ^javafx.scene.control.CheckMenuItem item)))))))
    (testing "the Snap submenu sets the snap value, as the dropdown does"
      (let [^Menu snap (item-by-id (overflow-items) "timeline-overflow-snap")
            quarter (item-by-id (ui/on-fx-thread #(vec (.getItems snap))) "timeline-overflow-snap-1-4")]
        (fire-item! quarter)
        (ui/wait-for! #(= 1.0 (get-in (state/get-raw-state) [:ui :timeline-prefs :snap :value])))
        (ui/wait-for! #(= "1/4" (ui/on-fx-thread
                                  (fn [] (first (.getValue ^javafx.scene.control.ComboBox
                                                           (in-editor "#timeline-snap-value")))))))))
    (ui/on-fx-thread #(.hide (overflow-button)))))

(deftest loop-range-in-the-menu-test
  (open-toolbar-editor-at! 580)
  (let [robot (ui/robot)
        ^Robot keyboard (ui/on-fx-thread #(Robot.))
        loop-of #(get-in (state/get-raw-state) (conj (shows/show-path (show-editor/dialog-show)) :loop))
        field "#timeline-overflow-loop-range-field"
        open? #(ui/on-fx-thread (fn [] (.isShowing (overflow-button))))
        press! (fn [& codes]
                 (doseq [^KeyCode code codes]
                   (ui/on-fx-thread #(do (.keyPress keyboard code) (.keyRelease keyboard code)))
                   (ui/sync-fx!)))
        in-field! (fn []
                    (when-not (open?) (ui/click! robot "#timeline-overflow"))
                    (ui/wait-for! #(ui/visible? field))
                    (ui/on-fx-thread #(doto ^TextField (ui/query field) .requestFocus .selectAll)))]
    (events/write-state! assoc-in (conj (shows/show-path (show-editor/dialog-show)) :timeline/length) 64.0)
    (testing "typed in the open menu, Enter sets the range and leaves Loop on"
      (in-field!)
      (press! KeyCode/DIGIT9 KeyCode/MINUS KeyCode/DIGIT1 KeyCode/DIGIT2 KeyCode/ENTER)
      (ui/wait-for! #(= {:enabled? true :start 32.0 :duration 16.0} (loop-of)))
      (ui/assert-text! field "9–12"))
    (testing "Escape closes the menu and drops what was half typed"
      (in-field!)
      (press! KeyCode/DIGIT2 KeyCode/MINUS KeyCode/DIGIT3)
      (ui/assert-text! field "2-3")
      (press! KeyCode/ESCAPE)
      (ui/wait-for! #(not (open?)))
      (is (events/flush!))
      (is (= 32.0 (:start (loop-of))))
      (in-field!)
      (ui/assert-text! field "9–12"))))

(defn- zoom-slider-width []
  (ui/on-fx-thread #(.getWidth ^javafx.scene.layout.Region (in-editor "#timeline-zoom-slider"))))

(defn- zoom-slider-pref []
  (ui/on-fx-thread #(.prefWidth ^javafx.scene.layout.Region (in-editor "#timeline-zoom-slider") -1)))

(deftest a-little-too-narrow-only-zoom-is-in-the-menu-test
  (open-toolbar-editor-at! 1600)
  (let [gave-way? (loop [width 1580 gave-way? false]
                    (toolbar-size! width)
                    (ui/sync-fx!)
                    (if (and (empty? (tucked-units)) (> width 960))
                      (recur (- width 20) (or gave-way? (< (zoom-slider-width) (zoom-slider-pref))))
                      gave-way?))]
    (is (true? gave-way?) "the zoom slider gives way before anything tucks"))
  (is (= #{"timeline-toolbar-zoom"} (tucked-units)))
  (assert-overflow-holds-the-tucked!))

(defn- tempo-lock-shown []
  [(ui/on-fx-thread #(.isSelected ^ToggleButton (in-editor "#timeline-tempo-lock")))
   (ui/on-fx-thread #(.isSelected ^CheckMenuItem (item-by-id (.getItems (overflow-button)) "timeline-overflow-tempo-lock")))])

(deftest a-refused-tempo-lock-shows-what-applies-test
  (open-toolbar-editor-at! 1400)
  (let [robot (ui/robot)
        tempo #(get-in (state/get-raw-state) (conj (shows/show-path (show-editor/dialog-show)) :timeline/tempo-bpm))
        click! #(ui/click-node! robot (in-editor "#timeline-tempo-lock"))
        choose! (fn []
                  (let [^CheckMenuItem item (item-by-id (overflow-items) "timeline-overflow-tempo-lock")]
                    (ui/on-fx-thread #(do (.setSelected item (not (.isSelected item)))
                                          (.fire item)))))]
    (doseq [locked? [false true]]
      (when (not= locked? (some? (tempo)))
        (click!))
      (ui/wait-for! #(and (= locked? (some? (tempo))) (= [locked? locked?] (tempo-lock-shown))))
      (show-lock/lock! true)
      (doseq [[control act!] {"the bar's button" click! "the menu's item" choose!}]
        (testing (str control ", the tempo " (if locked? "locked" "following"))
          (show-lock/attempt! :timeline/apply-op act!)
          (is (ui/wait-for! #(= [locked? locked?] (tempo-lock-shown))))
          (is (= locked? (some? (tempo))))))
      (show-lock/lock! false))))

(defn- inspector-toggle-right []
  (nth (ui/scene-bounds (in-editor "#timeline-panel-toggle-right")) 2))

(deftest timeline-toolbar-keeps-one-row-when-wide-test
  (open-toolbar-editor-at! 1600)
  (events/write-state! assoc-in (conj (shows/show-path (show-editor/dialog-show)) :timeline/chase) :mtc)
  (testing "at 1600 px, the MTC chip showing, the panel toggles end the bar at the right"
    (ui/wait-for! #(some? (in-editor "#timeline-mtc-chip")))
    (ui/wait-for! #(< (- 1600 40) (inspector-toggle-right) 1600)))
  (testing "nothing tucks and » hides"
    (ui/wait-for! #(empty? (tucked-units)))
    (ui/wait-for! #(not (ui/on-fx-thread (fn [] (shown-in-tree? (overflow-button)))))))
  (testing "every button is centred on one line"
    (ui/wait-for! #(= 1 (count (set (ui/on-fx-thread
                                     (fn [] (mapv (fn [^Node b] (Math/round (.getCenterY (.localToScene b (.getBoundsInLocal b)))))
                                                  (toolbar-buttons))))))))))

(deftest timeline-chase-tooltips-name-the-timecode-source-test
  (open-toolbar-editor-at! 1400)
  (events/write-state! #(-> %
                            (assoc-in (conj (shows/show-path (show-editor/dialog-show)) :timeline/chase) :mtc)
                            (assoc-in [:backend :timecode] {:source :ltc :state :running :fps 25 :text "01:02:03:10"})))
  (ui/wait-for! #(some? (in-editor "#timeline-mtc-chip")))
  (let [tip (fn [id] (ui/on-fx-thread #(some-> ^javafx.scene.control.Control (in-editor id) .getTooltip .getText)))
        ids ["#timeline-to-start" "#timeline-play" "#timeline-stop"]]
    (ui/wait-for! #(= "Following LTC (Settings → Timecode)" (tip "#timeline-play")))
    (is (= (repeat 3 "Following LTC (Settings → Timecode)") (map tip ids)))
    (testing "after BLACKOUT ▶ brings the light back, and only it"
      (is (not (ui/enabled? "#timeline-play")))
      (events/write-state! assoc-in [:vibe-runtime :blackout?] true)
      (ui/wait-for! #(ui/enabled? "#timeline-play"))
      (is (= "Play what BLACKOUT holds (Space)" (tip "#timeline-play")))
      (is (not (or (ui/enabled? "#timeline-to-start") (ui/enabled? "#timeline-stop")))))))

(deftest timeline-toolbar-fits-the-default-editor-test
  (show-editor/new-show-from-cue! 0 0)
  (ui/wait-for! show-editor/editor-shown?)
  (ui/wait-for! #(= 1280.0 (ui/on-fx-thread (fn [] (.getWidth (toolbar-editor-stage))))))
  (doseq [[estop? text] [[false "E-STOP"] [true "E-STOP ON · hold 1 s"]]]
    (testing (str "at the editor's default width, the button reading " text ", only zoom, Bars | Time, the tempo and Automation Mode may tuck")
      (events/write-state! assoc-in [:vibe-runtime :estop?] estop?)
      (ui/wait-for! #(= text (.getText ^Labeled (in-editor "#timeline-estop-btn"))))
      (ui/wait-for! #(contains? (tucked-units) "timeline-toolbar-zoom"))
      (is (set/subset? (tucked-units) #{"timeline-toolbar-zoom" "timeline-toolbar-ruler" "timeline-toolbar-tempo" "timeline-toolbar-automation"}))
      (assert-bar-fits! 1280)
      (assert-overflow-holds-the-tucked!))))

(defn- popup-item-node
  [text]
  (ui/on-fx-thread
   #(some (fn [^Window w]
            (when (and (instance? javafx.stage.PopupWindow w) (.isShowing w))
              (some (fn [^Node n]
                      (when (some (fn [^Node l] (and (instance? Labeled l) (= text (.getText ^Labeled l))))
                                  (.getChildrenUnmodifiable ^Parent n))
                        n))
                    (.lookupAll (.getRoot (.getScene w)) ".menu-item"))))
          (Window/getWindows))))

(defn- click-popup-item! [robot text]
  (ui/wait-for! #(some? (popup-item-node text)))
  (ui/click-node! robot (popup-item-node text)))

(deftest a-snap-value-off-the-list-shows-itself-test
  (show-editor/new-show-from-cue! 0 0)
  (ui/wait-for! show-editor/editor-shown?)
  (let [reads! (fn [text] (is (ui/wait-for! #(= text (ui/combo-text "#timeline-snap-value")))))
        snap! (fn [beats] (events/write-state! assoc-in [:ui :timeline-prefs :snap :value] beats))]
    (reads! "1/16")
    (testing "one the ruler's new list doesn't have"
      (events/dispatch! {:event/type :timeline/set-ruler-mode :mode :time})
      (reads! "0.250")
      (events/dispatch! {:event/type :timeline/set-ruler-mode :mode :bars})
      (reads! "1/16"))
    (testing "one set while the list stays, then another, then a listed one"
      (snap! 0.3)
      (reads! "0.300")
      (snap! 0.7)
      (reads! "0.700")
      (snap! 1.0)
      (reads! "1/4"))))

(deftest timeline-overflow-radios-keep-their-mark-test
  (open-toolbar-editor-at! 640)
  (ui/wait-for! #(contains? (tucked-units) "timeline-toolbar-ruler"))
  (ui/wait-for! #(contains? (tucked-units) "timeline-toolbar-snap"))
  (let [robot (ui/robot)
        radio (fn [menu-id id]
                (let [^Menu menu (item-by-id (overflow-items) menu-id)]
                  (item-by-id (ui/on-fx-thread #(vec (.getItems menu))) id)))
        selected? #(ui/on-fx-thread (fn [] (.isSelected ^javafx.scene.control.RadioMenuItem %)))]
    (doseq [[menu-text menu-id choice id] [["Ruler" "timeline-overflow-ruler" "Bars" "timeline-overflow-ruler-Bars"]
                                           ["Snap" "timeline-overflow-snap" "1/16" "timeline-overflow-snap-1-16"]]]
      (testing (str "clicking " menu-text " ▸ " choice ", already chosen, leaves it marked")
        (is (selected? (radio menu-id id)))
        (ui/on-fx-thread #(.show (overflow-button)))
        (click-popup-item! robot menu-text)
        (click-popup-item! robot choice)
        (ui/wait-for! #(not (ui/on-fx-thread (fn [] (.isShowing (overflow-button))))))
        (ui/wait-for! #(selected? (radio menu-id id)))
        (is (selected? (radio menu-id id)))))))

(defn- sub-item [^Menu menu id]
  (item-by-id (ui/on-fx-thread #(vec (.getItems menu))) id))

(deftest record-quantization-radios-keep-their-mark-test
  (let [robot (ui/robot)
        selected? #(ui/on-fx-thread (fn [] (.isSelected ^javafx.scene.control.RadioMenuItem %)))
        check! (fn [^MenuButton button path off]
                 (testing (str "clicking " (last path) ", already chosen, leaves it marked")
                   (is (selected? (off)))
                   (ui/on-fx-thread #(.show button))
                   (doseq [text path] (click-popup-item! robot text))
                   (ui/wait-for! #(not (ui/on-fx-thread (fn [] (.isShowing button)))))
                   (ui/wait-for! #(selected? (off)))
                   (is (nil? (get-in (state/get-raw-state) [:ui :timeline-prefs :quantize :record])))))]
    (open-toolbar-editor-at! 1400)
    (ui/wait-for! #(< (- 1400 40) (inspector-toggle-right) 1400))
    (check! (in-editor "#timeline-quantize-menu") ["Record Quantization" "Off"]
            #(-> (item-by-id (ui/on-fx-thread (fn [] (vec (.getItems ^MenuButton (in-editor "#timeline-quantize-menu")))))
                             "timeline-record-quantization")
                 (sub-item "timeline-record-quantization-off")))
    (toolbar-size! 640)
    (ui/wait-for! #(contains? (tucked-units) "timeline-toolbar-quantize"))
    (check! (overflow-button) ["Quantize" "Record Quantization" "Off"]
            #(-> (item-by-id (overflow-items) "timeline-overflow-quantize-menu")
                 (sub-item "timeline-overflow-record-quantization")
                 (sub-item "timeline-overflow-record-quantization-off")))))

(defn- show-name [] (get-in (state/get-raw-state) (conj (shows/show-path (show-editor/dialog-show)) :name)))

(defn- rename-in-field! [robot text]
  (ui/wait-for! #(some? (in-editor ".dialog-name-field")))
  (ui/fill! robot ".dialog-name-field" text)
  (ui/submit! robot ".dialog-name-field"))

(defn- rename-item ^MenuItem []
  (item-by-id (ui/on-fx-thread #(vec (.getItems (.getContextMenu ^javafx.scene.control.Control
                                                                  (in-editor "#timeline-show-name-label")))))
              "timeline-rename-show"))

(deftest timeline-show-name-renames-in-the-bar-test
  (open-toolbar-editor-at! 1280)
  (let [robot (ui/robot)]
    (testing "a double-click on the name in the bar edits it in place; Enter renames the show"
      (ui/wait-for! #(some? (in-editor "#timeline-show-name-label")))
      (.doubleClickOn ^FxRobotInterface robot (in-editor "#timeline-show-name-label")
                      (into-array MouseButton [MouseButton/PRIMARY]))
      (rename-in-field! robot "Opening")
      (ui/wait-for! #(= "Opening" (show-name)))
      (ui/wait-for! #(= "Opening" (some-> ^Labeled (in-editor "#timeline-show-name-label") .getText))))
    (testing "the name's menu has Rename show…, which edits it in place too"
      (let [rename (rename-item)]
        (is (= "Rename show…" (ui/on-fx-thread #(.getText ^MenuItem rename))))
        (fire-item! rename)
        (rename-in-field! robot "Encore")
        (ui/wait-for! #(= "Encore" (show-name)))))
    (testing "at 640 px a long name still shows, shortened with an ellipsis, inside the window"
      (let [long-name "The very long name of a show that takes the whole bar"]
        (fire-item! (rename-item))
        (rename-in-field! robot long-name)
        (ui/wait-for! #(= long-name (show-name)))
        (toolbar-size! 640)
        (ui/wait-for! #(let [^Labeled l (in-editor "#timeline-show-name-label")
                             shown (ui/on-fx-thread (fn [] (some-> l toolbar-shown-text)))
                             [x0 _ x1 _] (ui/scene-bounds l)]
                         (and (ui/on-fx-thread (fn [] (shown-in-tree? l)))
                              (str/ends-with? (str shown) "...")
                              (< 3 (count shown))
                              (<= 0 x0) (<= x1 640))))))))

(deftest loop-selection-test
  (open-toolbar-editor-at! 1280)
  (let [robot (ui/robot)
        sid (show-editor/dialog-show)
        t1 (:id (model/first-leaf-track
                 (get-in (state/get-raw-state) (conj (shows/show-path sid) :tracks))))]
    (events/dispatch! {:event/type :timeline/select-time :show-id sid
                       :from 2.0 :to 6.0 :lanes [{:track t1 :take nil}]})
    (ui/wait-for! #(some? (get-in (state/get-raw-state) [:ui :timeline-editor sid :time-selection])))
    (ui/focus! robot "#timeline-canvas")
    (ui/press! robot (ui/shortcut-key-code) javafx.scene.input.KeyCode/L)
    (ui/wait-for! #(= {:enabled? true :start 2.0 :duration 4.0}
                      (select-keys (get-in (state/get-raw-state) (conj (shows/show-path sid) :loop))
                                   [:enabled? :start :duration])))))
