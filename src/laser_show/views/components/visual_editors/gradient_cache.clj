(ns laser-show.views.components.visual-editors.gradient-cache
  "The hue gradients the hue editors draw, each made once, as wide as the full-size strip and
   scaled to the one it fills."
  (:require [laser-show.animation.colors :as colors]
            [laser-show.common.util :as u]
            [laser-show.views.components.visual-editors.sizing :as sizing])
  (:import [javafx.scene.image WritableImage]
           [javafx.scene.paint Color]
           [javafx.scene.canvas GraphicsContext]))

(defn- gradient-image
  ^WritableImage [hue->rgb]
  (let [width (int (first (:hue-strip (sizing/dims :full))))
        img (WritableImage. width 1)
        pw (.getPixelWriter img)]
    (dotimes [x width]
      (let [[r g b] (hue->rgb (* (/ (double x) (double width)) 360.0))]
        (.setColor pw x 0 (Color/color r g b 1.0))))
    img))

(defn- hsv-hue->rgb
  [hue]
  (colors/hsv->normalized hue 1.0 1.0))

(defn- oklab-hue->rgb
  [hue]
  (let [[L a b-ok] (colors/oklch->oklab 0.70 0.16 hue)]
    (mapv #(u/clamp % 0.0 1.0) (colors/oklab->rgb L a b-ok))))

(defonce ^{:doc "A delay of the HSV hue wheel's image, 0° to 360° at full saturation and value."}
  hsv-gradient
  (delay (gradient-image hsv-hue->rgb)))

(defonce ^{:doc "A delay of the Oklab hue wheel's image, 0° to 360° at L=0.70 C=0.16."}
  oklab-gradient
  (delay (gradient-image oklab-hue->rgb)))

(defn draw-gradient-strip!
  "Draw a cached gradient image onto the graphics context, stretched to fill the target rect."
  [^GraphicsContext gc ^WritableImage img x y w h]
  (.drawImage gc img (double x) (double y) (double w) (double h)))

(defn draw-shifted-gradient-strip!
  "Draw img into the rect x y w h shifted cyclically by shift-degrees
   (positive shifts right), with two drawImage calls."
  [^GraphicsContext gc ^WritableImage img x y w h shift-degrees]
  (let [x (double x)
        y (double y)
        w (double w)
        h (double h)
        shift-degrees (double shift-degrees)
        img-width (double (.getWidth img))
        pixel-offset (mod (/ (* shift-degrees img-width) 360.0) img-width)
        pixel-offset (mod (+ pixel-offset img-width) img-width)
        right-portion-width (- img-width pixel-offset)
        left-portion-width pixel-offset
        scale-x (/ w img-width)]
    (when (pos? right-portion-width)
      (.drawImage gc img
                  pixel-offset 0.0 right-portion-width 1.0
                  x y (* right-portion-width scale-x) h))
    (when (pos? left-portion-width)
      (.drawImage gc img
                  0.0 0.0 left-portion-width 1.0
                  (+ x (* right-portion-width scale-x)) y (* left-portion-width scale-x) h))))
