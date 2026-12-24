(ns laser-show.views.components.visual-editors.gradient-cache-test
  "The hue editors' gradients: made for the full-size strip, whichever strip draws first,
   and in the colours their hues have."
  (:require [clojure.test :refer [are deftest is]]
            [laser-show.views.components.visual-editors.gradient-cache :as gradient-cache]
            [laser-show.views.components.visual-editors.sizing :as sizing])
  (:import [javafx.scene.image WritableImage]
           [javafx.scene.paint Color]))

(deftest a-gradient-is-as-wide-as-the-full-size-strip-test
  (doseq [^WritableImage img [@gradient-cache/hsv-gradient @gradient-cache/oklab-gradient]]
    (is (= (first (:hue-strip (sizing/dims :full))) (.getWidth img)))))

(deftest the-hsv-gradient-goes-once-round-the-wheel-test
  (let [img ^WritableImage @gradient-cache/hsv-gradient
        at (fn [part] (.getColor (.getPixelReader img) (int (* part (.getWidth img))) 0))]
    (are [part colour] (= colour (at part))
      0 Color/RED
      1/3 Color/LIME
      2/3 Color/BLUE)))
