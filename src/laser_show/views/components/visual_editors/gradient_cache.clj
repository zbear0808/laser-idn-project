(ns laser-show.views.components.visual-editors.gradient-cache
  "The hue gradients the hue editors draw, each made once, as wide as the full-size strip and
   scaled to the one it fills; and the gradients colour keyframes play."
  (:require [laser-show.animation.colors :as colors]
            [laser-show.animation.keyframes :as kf]
            [laser-show.common.util :as u]
            [laser-show.views.components.visual-editors.sizing :as sizing])
  (:import [javafx.scene.image WritableImage]
           [javafx.scene.paint Color]
           [javafx.scene.canvas GraphicsContext]))

(defn- strip-image
  ^WritableImage [width x->rgb]
  (let [width (int width)
        img (WritableImage. width 1)
        pw (.getPixelWriter img)]
    (dotimes [x width]
      (let [[r g b] (x->rgb x)]
        (.setColor pw x 0 (Color/color r g b 1.0))))
    img))

(defn- gradient-image
  ^WritableImage [hue->rgb]
  (let [width (int (first (:hue-strip (sizing/dims :full))))]
    (strip-image width #(hue->rgb (* (/ (double %) (double width)) 360.0)))))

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

(def ^:private most-gradients-kept 64)

(def ^:private widest-gradient 4096)

(defonce ^:private keyframe-gradients
  (atom {}))

(defn keyframe-gradient
  "The image, one pixel high, of the colour keyframe animation config of an effect with
   parameters specs plays over one period, a pixel for each of width up to a limit. Kept
   while few are."
  ^WritableImage [config specs width]
  (let [width (long (u/clamp (Math/ceil (double width)) 1 widest-gradient))
        k [(select-keys config [:keyframes :edge-behavior :driver]) specs width]]
    (or (get @keyframe-gradients k)
        (let [img (strip-image width #(kf/colour-at config specs (/ (+ (double %) 0.5) (double width))))]
          (swap! keyframe-gradients #(assoc (if (< (count %) (long most-gradients-kept)) % {}) k img))
          img))))

(defn- unsmoothed!
  [^GraphicsContext gc draw!]
  (let [smoothing? (.isImageSmoothing gc)]
    (.setImageSmoothing gc false)
    (draw!)
    (.setImageSmoothing gc smoothing?)))

(defn draw-gradient-strip!
  "Draw a cached gradient image onto the graphics context, stretched to fill the target rect.
   Unsmoothed: smoothing an image one pixel high blends in what is outside it."
  [^GraphicsContext gc ^WritableImage img x y w h]
  (unsmoothed! gc #(.drawImage gc img (double x) (double y) (double w) (double h))))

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
    (unsmoothed! gc
                 (fn []
                   (when (pos? right-portion-width)
                     (.drawImage gc img
                                 pixel-offset 0.0 right-portion-width 1.0
                                 x y (* right-portion-width scale-x) h))
                   (when (pos? left-portion-width)
                     (.drawImage gc img
                                 0.0 0.0 left-portion-width 1.0
                                 (+ x (* right-portion-width scale-x)) y (* left-portion-width scale-x) h))))))
