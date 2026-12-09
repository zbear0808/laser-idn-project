(ns ^:os-specific laser-show.ui-test.timeline-toolbar-test
  "The timeline editor's top bar. At the editor's narrowest width it wraps:
   every button, toggle and menu button keeps the room its icon or text
   needs, none falls outside the window, and they share one height. Wide,
   it stays one row, its panel toggles at the right end."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.show-editor :as show-editor]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node Parent]
           [javafx.scene.control ButtonBase Labeled]
           [javafx.scene.text Text]
           [javafx.stage Stage Window]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- toolbar-editor-stage ^Stage []
  (ui/on-fx-thread
   #(some (fn [^Window w]
            (when (and (instance? Stage w) (.isShowing w)
                       (some-> (.getTitle ^Stage w) (.startsWith "Timeline Editor")))
              w))
          (Window/getWindows))))

(defn- toolbar-node ^Parent []
  (ui/on-fx-thread #(.lookup (.getRoot (.getScene (toolbar-editor-stage))) "#timeline-toolbar")))

(defn- toolbar-buttons []
  (ui/on-fx-thread
   #(->> (tree-seq (fn [n] (instance? Parent n))
                   (fn [^Parent p] (seq (.getChildrenUnmodifiable p)))
                   (toolbar-node))
         (filter (fn [n] (and (instance? ButtonBase n) (.isVisible ^Node n))))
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

(defn- open-toolbar-editor-at! [width]
  (show-editor/new-show-from-cue! 0 0)
  (ui/wait-for! show-editor/editor-shown?)
  (ui/set-size! (toolbar-editor-stage) width 700)
  (ui/wait-for! #(= (double width) (ui/on-fx-thread (fn [] (.getWidth (toolbar-editor-stage)))))))

(defn- toolbar-settled? [pred]
  (try (ui/wait-for! pred)
       (catch clojure.lang.ExceptionInfo _ false)))

(defn- all-fit? [fits]
  (every? (fn [{:keys [wide-enough? graphic-whole? text-whole? in-window?]}]
            (and wide-enough? graphic-whole? text-whole? in-window?))
          fits))

(deftest timeline-toolbar-buttons-keep-their-icons-when-narrow-test
  (open-toolbar-editor-at! 960)
  (testing "at 960 px every button in the bar is as wide as its icon and text need, inside the window"
    (is (<= 20 (count (toolbar-buttons))))
    (toolbar-settled? #(all-fit? (mapv button-fit (toolbar-buttons))))
    (doseq [fit (mapv button-fit (toolbar-buttons))]
      (is (:wide-enough? fit) (str (:id fit) " is narrower than it wants"))
      (is (:graphic-whole? fit) (str (:id fit) "'s icon is cut"))
      (is (:text-whole? fit) (str (:id fit) "'s text is cut"))
      (is (:in-window? fit) (str (:id fit) " is outside the window"))))
  (testing "and the bar's buttons share one height"
    (is (= 1 (count (set (map :height (mapv button-fit (toolbar-buttons))))))
        (pr-str (group-by :height (mapv button-fit (toolbar-buttons)))))))

(deftest timeline-toolbar-keeps-one-row-when-wide-test
  (open-toolbar-editor-at! 1400)
  (testing "wide, the bar is one row: every button is centred on the same line"
    (toolbar-settled? #(all-fit? (mapv button-fit (toolbar-buttons))))
    (is (= 1 (count (set (ui/on-fx-thread
                          (fn [] (mapv (fn [^Node b] (Math/round (.getCenterY (.localToScene b (.getBoundsInLocal b)))))
                                       (toolbar-buttons)))))))))
  (testing "and the panel toggles end it at the right"
    (let [[_ _ x1 _] (ui/scene-bounds (ui/query "#timeline-inspector-toggle"))]
      (is (< (- 1400 40) x1 1400)))))
