(ns ^:os-specific laser-show.ui-test.timeline-toolbar-test
  "The timeline editor's top bar. Too narrow for one row, it tucks its
   secondary controls into the » menu, whose items do what the tucked
   controls do; what shows keeps the room its icon or text needs, inside
   the window, at one height. Wide, nothing tucks and » hides. The show's
   name always shows, and renames in place: by a double-click or its menu's
   Rename show…."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.state.core :as state]
            [laser-show.timeline.shows :as shows]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control ButtonBase Labeled Menu MenuButton MenuItem SeparatorMenuItem]
           [javafx.scene.input MouseButton]
           [javafx.scene.text Text]
           [javafx.stage Stage Window]
           [org.testfx.api FxRobotInterface]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private tuckable-units
  ["timeline-toolbar-position" "timeline-toolbar-tempo" "timeline-toolbar-ruler" "timeline-toolbar-add-track"
   "timeline-toolbar-add-folder" "timeline-toolbar-snap" "timeline-toolbar-quantize" "timeline-toolbar-loop"
   "timeline-toolbar-follow" "timeline-toolbar-zoom"])

(def ^:private unit-items
  {"timeline-toolbar-position" []
   "timeline-toolbar-tempo" ["timeline-overflow-tempo-lock"]
   "timeline-toolbar-ruler" ["timeline-overflow-ruler"]
   "timeline-toolbar-add-track" ["timeline-overflow-add-track"]
   "timeline-toolbar-add-folder" ["timeline-overflow-add-folder"]
   "timeline-toolbar-snap" ["timeline-overflow-snap"]
   "timeline-toolbar-quantize" ["timeline-overflow-quantize"]
   "timeline-toolbar-loop" ["timeline-overflow-loop"]
   "timeline-toolbar-follow" ["timeline-overflow-follow"]
   "timeline-toolbar-zoom" ["timeline-overflow-zoom-out" "timeline-overflow-zoom-in" "timeline-overflow-zoom-fit"]})

(defn- toolbar-editor-stage ^Stage []
  (ui/on-fx-thread
   #(some (fn [^Window w]
            (when (and (instance? Stage w) (.isShowing w)
                       (some-> (.getTitle ^Stage w) (.startsWith "Timeline Editor")))
              w))
          (Window/getWindows))))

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
  (testing "transport, record, the name and the panel toggles never tuck"
    (doseq [id ["#timeline-toolbar-title" "#timeline-toolbar-transport" "#timeline-record"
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
  (toolbar-size! 640)
  (assert-bar-fits! 640)
  (assert-overflow-holds-the-tucked!)
  (testing "at 640 px the loop toggle and the snap dropdown are tucked"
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
                                  (fn [] (.getValue ^javafx.scene.control.ComboBox (in-editor "#timeline-snap-value"))))))))
    (ui/on-fx-thread #(.hide (overflow-button)))))

(deftest timeline-toolbar-keeps-one-row-when-wide-test
  (open-toolbar-editor-at! 1400)
  (testing "wide, nothing tucks and » hides"
    (ui/wait-for! #(empty? (tucked-units)))
    (ui/wait-for! #(not (ui/on-fx-thread (fn [] (shown-in-tree? (overflow-button)))))))
  (testing "every button is centred on one line"
    (toolbar-settled? #(all-fit? (mapv button-fit (toolbar-buttons))))
    (is (= 1 (count (set (ui/on-fx-thread
                          (fn [] (mapv (fn [^Node b] (Math/round (.getCenterY (.localToScene b (.getBoundsInLocal b)))))
                                       (toolbar-buttons)))))))))
  (testing "and the panel toggles end it at the right"
    (let [[_ _ x1 _] (ui/scene-bounds (ui/query "#timeline-inspector-toggle"))]
      (is (< (- 1400 40) x1 1400)))))

(defn- show-name [] (get-in (state/get-raw-state) (conj (shows/show-path (show-editor/dialog-show)) :name)))

(defn- rename-in-field! [robot text]
  (ui/wait-for! #(some? (in-editor ".dialog-name-field")))
  (ui/fill! robot ".dialog-name-field" text)
  (ui/submit! robot ".dialog-name-field"))

(defn- rename-item ^MenuItem []
  (item-by-id (ui/on-fx-thread #(vec (.getItems (.getContextMenu ^javafx.scene.control.Control
                                                                  (in-editor "#timeline-show-name")))))
              "timeline-rename-show"))

(deftest timeline-show-name-renames-in-the-bar-test
  (open-toolbar-editor-at! 1280)
  (let [robot (ui/robot)]
    (testing "a double-click on the name in the bar edits it in place; Enter renames the show"
      (ui/wait-for! #(some? (in-editor "#timeline-show-name")))
      (.doubleClickOn ^FxRobotInterface robot (in-editor "#timeline-show-name")
                      (into-array MouseButton [MouseButton/PRIMARY]))
      (rename-in-field! robot "Opening")
      (ui/wait-for! #(= "Opening" (show-name)))
      (ui/wait-for! #(= "Opening" (some-> ^Labeled (in-editor "#timeline-show-name") .getText))))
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
        (ui/wait-for! #(let [^Labeled l (in-editor "#timeline-show-name")
                             shown (ui/on-fx-thread (fn [] (some-> l toolbar-shown-text)))
                             [x0 _ x1 _] (ui/scene-bounds l)]
                         (and (ui/on-fx-thread (fn [] (shown-in-tree? l)))
                              (str/ends-with? (str shown) "...")
                              (< 3 (count shown))
                              (<= 0 x0) (<= x1 640))))))))
