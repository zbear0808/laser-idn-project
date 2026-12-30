(ns laser-show.views.components.visual-editors.gradient-cache-test
  "The hue editors' gradients: made for the full-size strip, whichever strip draws first,
   and in the colours their hues have; and colour keyframes', in the colours they play."
  (:require [clojure.test :refer [are deftest is]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.keyframes :as kf]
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

(deftest a-keyframe-gradient-is-the-colours-that-play-test
  (let [kfs (fn [mode] [{:position 0.0 :params {:red 1.0 :green 0.0 :blue 0.0} :interpolation mode}
                        {:position 0.5 :params {:red 0.0 :green 0.0 :blue 1.0} :interpolation :linear}])
        at (fn [mode x]
             (let [img (gradient-cache/keyframe-gradient (assoc kf/default-config :keyframes (kfs mode))
                                                         (:parameters (effects/get-effect :set-color)) 100.0)
                   c (.getColor (.getPixelReader img) (int x) 0)]
               (mapv #(Math/round (* 255.0 (double %))) [(.getRed c) (.getGreen c) (.getBlue c)])))]
    (is (= [255 0 0] (at :step 40)) "Step: no blend")
    (is (every? #(<= (abs %) 4) (map - [140 83 162] (at :linear 25))) "half way in Oklab")
    (is (not= (at :linear 10) (at :exp-grow 10)) "the shape bends it")
    (is (= [0 0 255] (at :linear 80)) "Clamp holds the last")))
