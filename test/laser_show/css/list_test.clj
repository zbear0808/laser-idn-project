(ns laser-show.css.list-test
  "A group header's drop target shows the drop colour at every depth: its
   depth's border never outranks it, whatever order the rules are written in."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.css.core :as css]
            [laser-show.css.theme :as theme]
            [laser-show.views.harness :as harness])
  (:import [javafx.scene Scene]
           [javafx.scene.layout BorderStroke HBox StackPane]
           [javafx.scene.paint Color]))

(defn- hex [^Color c]
  (let [byte (fn [v] (Math/round (* 255.0 (double v))))]
    (format "#%02x%02x%02x" (byte (.getRed c)) (byte (.getGreen c)) (byte (.getBlue c)))))

(defn- border-colour
  [classes]
  (harness/on-fx
   (fn []
     (let [header (HBox.)
           root (StackPane.)
           scene (Scene. root 100 100)]
       (.addAll (.getStyleClass header) ^java.util.Collection classes)
       (.add (.getChildren root) header)
       (.addAll (.getStylesheets scene) ^java.util.Collection (css/all-stylesheet-urls))
       (.applyCss root)
       (some-> header .getBorder .getStrokes ^BorderStroke first .getLeftStroke hex)))))

(deftest drop-target-beats-the-depth-border-test
  (let [drop-blue (:drop-target-border theme/computed-colors)]
    (doseq [d (range 4)
            :let [depth-colour (theme/category-colors (keyword (str "depth-" d)))]]
      (testing (str "depth " d)
        (is (= (.toLowerCase ^String depth-colour) (border-colour ["group-header" (str "group-depth-" d)]))
            "at rest, the depth's colour")
        (doseq [state ["group-header-drop-into" "group-header-drop-before" "group-header-drop-after"]]
          (is (= (.toLowerCase ^String drop-blue) (border-colour ["group-header" (str "group-depth-" d) state]))
              state))))))
