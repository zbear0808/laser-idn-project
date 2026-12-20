(ns laser-show.css.stylesheets-test
  "Every stylesheet the app loads parses as JavaFX CSS with no error, and the theme
   replaces each of Modena's blue highlights with its own colours."
  (:require [cljfx.css :as fx-css]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.css.core :as css]
            [laser-show.css.theme :as theme])
  (:import [java.net URL]
           [java.util.logging Level Logger]
           [javafx.css CssParser]))

(defn- parse-errors
  [^String text]
  (let [errors (CssParser/errorsProperty)
        logger (Logger/getLogger "javafx.css")
        level (.getLevel logger)]
    (.clear errors)
    (.setLevel logger Level/OFF)
    (try
      (.parse (CssParser.) "stylesheets-test" text)
      (finally (.setLevel logger level)))
    (mapv str errors)))

(deftest every-stylesheet-parses-test
  (testing "a value CSS can't read is an error"
    (is (seq (parse-errors ".a { -fx-shape: ; }"))))
  (doseq [url (css/all-stylesheet-urls)]
    (is (= [] (parse-errors (slurp (URL. url)))) url)))

(deftest the-root-overrides-modena-highlights-test
  (let [root (slurp (URL. (::fx-css/url theme/theme)))]
    (doseq [lookup ["-fx-accent" "-fx-focus-color" "-fx-faint-focus-color"
                    "-fx-selection-bar" "-fx-selection-bar-non-focused"
                    "-fx-control-inner-background"]]
      (is (str/includes? root (str lookup ":")) lookup))))
