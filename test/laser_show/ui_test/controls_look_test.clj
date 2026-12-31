(ns laser-show.ui-test.controls-look-test
  "Controls keep one height and their whole text: a field beside a dropdown, and the
   toolbar's buttons in a narrow window. Which rule wins: a lit control keeps its own
   colour under the pointer."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.css.core :as css]
            [laser-show.css.theme :as theme]
            [laser-show.events.core :as events]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [java.util List]
           [javafx.css PseudoClass]
           [javafx.scene Scene]
           [javafx.scene.control Button ButtonBase MenuButton ToggleButton]
           [javafx.scene.layout Region StackPane]
           [javafx.scene.paint Color]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- look-height
  [selector]
  (ui/on-fx-thread #(.getHeight ^Region (ui/first-node selector))))

(deftest ^:os-specific fields-dropdowns-and-buttons-are-one-height-test
  (events/dispatch! {:event/type :ui/set-active-tab :tab-id :shows})
  (ui/assert-visible! "#shows-search")
  (let [heights (map look-height ["#shows-search" "#shows-scope" "#shows-new"])]
    (is (<= (- (apply max heights) (apply min heights)) 3.0) (pr-str heights))))

(deftest ^:os-specific the-toolbar-shows-its-words-in-a-narrow-window-test
  (doseq [width [1000 1024]]
    (ui/set-size! (ui/main-window) width 700)
    (testing width
      (doseq [[selector text] {"#estop-btn" "E-STOP" "#blackout-btn" "BLACKOUT" "#tap-tempo-btn" "TAP" "#stream-btn" "Stream"}]
        (is (ui/wait-for! #(= text (last (ui/on-fx-thread (fn [] (mapv (fn [^javafx.scene.text.Text t] (.getText t))
                                                                       (filter (partial instance? javafx.scene.text.Text)
                                                                               (.getChildrenUnmodifiable ^javafx.scene.Parent (ui/first-node selector)))))))))
            selector)
        (is (<= (nth (ui/scene-bounds (ui/first-node selector)) 2) width) selector)))))

(defn- look-of
  [make classes states]
  (ui/on-fx-thread
   #(let [^ButtonBase node (make)
          root (StackPane.)
          scene (Scene. root)]
      (.addAll (.getStylesheets scene) ^List (css/all-stylesheet-urls))
      (.addAll (.getStyleClass node) ^List classes)
      (.add (.getChildren root) node)
      (doseq [state states]
        (.pseudoClassStateChanged node (PseudoClass/getPseudoClass state) true))
      (.applyCss root)
      [(some-> node .getBackground .getFills last .getFill) (.getTextFill node)])))

(deftest ^:os-specific a-lit-control-keeps-its-colour-under-the-pointer-test
  (let [{:keys [orange red bg-base blue]} theme/base-colors
        toggle #(ToggleButton.)
        button #(Button.)
        chip #(MenuButton.)
        web #(Color/web %)]
    (doseq [[make classes lit fill text]
            [[toggle ["tl-mute"] "selected" orange bg-base]
             [toggle ["tl-mute" "tl-arm"] "selected" red bg-base]
             [toggle ["quiet" "tl-automation-arm"] "selected" (str red "33") red]
             [toggle ["quiet"] "selected" (:on-bg theme/computed-colors) blue]
             [toggle ["compact"] "selected" (:on-bg theme/computed-colors) blue]
             [button ["quiet" "tl-re-enable-lit"] nil orange bg-base]
             [button ["tl-mute" "tl-re-enable-lit"] nil orange bg-base]
             [button ["primary"] nil (:primary-bg theme/computed-colors) (:text-primary theme/semantic-colors)]
             [button ["danger"] nil (:danger-bg theme/computed-colors) (:text-primary theme/semantic-colors)]]]
      (is (= [(web fill) (web text)] (look-of make classes (remove nil? [lit]))) (pr-str classes))
      (when-not (#{["primary"] ["danger"]} classes)
        (is (= [(web fill) (web text)] (look-of make classes (remove nil? [lit "hover"]))) (str (pr-str classes) " hovered"))))
    (is (= (web blue) (second (look-of chip ["target-chip"] ["hover"]))))
    (is (= (web (str blue "66")) (first (look-of chip ["target-chip"] ["hover"]))) "a target keeps its tint")))
