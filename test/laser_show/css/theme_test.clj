(ns laser-show.css.theme-test
  "The theme's derived colours are real colours."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.css.canvas :as canvas]
            [laser-show.css.theme :as theme])
  (:import [javafx.scene.paint Color]))

(deftest computed-colors-have-no-nil-test
  (testing "every computed colour is a hex colour"
    (doseq [[k v] theme/computed-colors]
      (is (and (string? v) (re-matches #"#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?" v))
          (str k " is " (pr-str v)))))
  (testing "a cell with a cue is the border grey, and lighter on hover"
    (is (= "#505050" (:cell-content theme/computed-colors)))
    (is (= "#656565" (:cell-content-hover theme/computed-colors)))))

(deftest state-tokens-contrast-test
  (doseq [[tone {:keys [bg word]}] theme/band-colors
          text [word (:text-secondary theme/semantic-colors)]
          :let [light (canvas/luminance (Color/web text))
                dark (canvas/luminance (Color/web bg))]]
    (is (<= 4.5 (/ (+ light 0.05) (+ dark 0.05))) (str (name tone) ": " text " on " bg))))
