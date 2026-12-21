(ns laser-show.test-support.rasterizer
  "Frames drawn into pictures off the FX thread with Java2D, as the preview
   draws them, for the contact sheet. draw! clears a canvas to black, draws
   each segment between drawn points in the first's colour, then a dot on
   each; x and y run -1..1, channels clamp to 0..1. Lines are max(1.5,
   side / 40) px wide, dots 1.5 times that. A canvas belongs to one thread."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t])
  (:import [java.awt BasicStroke Color Graphics2D RenderingHints]
           [java.awt.geom Ellipse2D$Double Line2D$Double]
           [java.awt.image BufferedImage DataBufferInt DirectColorModel WritableRaster]
           [java.io ByteArrayOutputStream]
           [java.util Arrays]
           [javax.imageio IIOImage ImageIO ImageWriteParam ImageWriter]
           [javax.imageio.stream MemoryCacheImageOutputStream]))

(def ^:private opaque-black (unchecked-int 0xFF000000))

(defn canvas
  "A width × height canvas to draw! on: {:image (TYPE_INT_ARGB) :pixels
   (its int[], 0xAARRGGBB row by row) :rgb (the same pixels without alpha,
   which jpeg encodes)}."
  [width height]
  (let [image (BufferedImage. (int width) (int height) BufferedImage/TYPE_INT_ARGB)
        raster (.getRaster image)
        rgb (BufferedImage. (DirectColorModel. 24 0xFF0000 0xFF00 0xFF)
                            (.createWritableChild raster 0 0 (int width) (int height) 0 0 (int-array [0 1 2]))
                            false
                            nil)]
    {:image image
     :pixels (.getData ^DataBufferInt (.getDataBuffer ^WritableRaster raster))
     :rgb rgb}))

(defn- unit ^double [f ^long i ^long c]
  (t/clamp-unit (frame/channel f i c)))

(defn- color-of ^Color [f ^long i]
  (Color. (float (unit f i t/R)) (float (unit f i t/G)) (float (unit f i t/B))))

(defn- same-colour?
  [f ^long i ^long j]
  (and (<= 0 j)
       (== (unit f i t/R) (unit f j t/R)) (== (unit f i t/G) (unit f j t/G)) (== (unit f i t/B) (unit f j t/B))))

(defn- colour!
  ^long [^Graphics2D g f ^long i ^long set-by]
  (if (same-colour? f i set-by)
    set-by
    (do (.setColor g (color-of f i))
        i)))

(defn- px-x ^double [f ^long i ^double w]
  (* (+ (frame/channel f i t/X) 1.0) 0.5 w))

(defn- px-y ^double [f ^long i ^double h]
  (* (- 1.0 (frame/channel f i t/Y)) 0.5 h))

(defn- paint!
  [^Graphics2D g points ^double w ^double h]
  (let [points (if (frame/frame? points) points (vec points))
        n (frame/n points)
        width (max 1.5 (/ (min w h) 40.0))
        dot (* 1.5 width)
        line (Line2D$Double.)
        oval (Ellipse2D$Double.)]
    (.setRenderingHint g RenderingHints/KEY_ANTIALIASING RenderingHints/VALUE_ANTIALIAS_ON)
    (.setRenderingHint g RenderingHints/KEY_STROKE_CONTROL RenderingHints/VALUE_STROKE_PURE)
    (.setStroke g (BasicStroke. (float width) BasicStroke/CAP_ROUND BasicStroke/JOIN_ROUND))
    (let [set-by (loop [i 0 set-by -1]
                   (if (< i (dec n))
                     (let [j (inc i)]
                       (if (and (frame/drawn-at? points i) (frame/drawn-at? points j))
                         (let [set-by (colour! g points i set-by)]
                           (.setLine line (px-x points i w) (px-y points i h) (px-x points j w) (px-y points j h))
                           (.draw g line)
                           (recur (inc i) set-by))
                         (recur (inc i) set-by)))
                     set-by))]
      (loop [i 0 set-by set-by]
        (when (< i n)
          (if (frame/drawn-at? points i)
            (let [set-by (colour! g points i set-by)]
              (.setFrame oval (- (px-x points i w) (/ dot 2.0)) (- (px-y points i h) (/ dot 2.0)) dot dot)
              (.fill g oval)
              (recur (inc i) set-by))
            (recur (inc i) set-by)))))))

(defn draw!
  "Clear canvas to opaque black and draw frame on it, a Frame, [[x y r g b]
   …] or nil, by this namespace's rules. Returns canvas."
  [{:keys [^BufferedImage image ^ints pixels] :as canvas} frame]
  (Arrays/fill pixels (int opaque-black))
  (when (pos? (frame/n frame))
    (let [g (.createGraphics image)]
      (try
        (paint! g frame (.getWidth image) (.getHeight image))
        (finally
          (.dispose g)))))
  canvas)

(defn jpeg
  "The canvas's pixels as a baseline JPEG, byte[], at quality 0..1
   (javax.imageio's compression quality)."
  ^bytes [{:keys [^BufferedImage rgb]} quality]
  (let [^ImageWriter writer (.next (ImageIO/getImageWritersByFormatName "jpeg"))
        out (ByteArrayOutputStream.)
        stream (MemoryCacheImageOutputStream. out)
        param (doto (.getDefaultWriteParam writer)
                (.setCompressionMode ImageWriteParam/MODE_EXPLICIT)
                (.setCompressionQuality (float quality)))]
    (try
      (.setOutput writer stream)
      (.write writer nil (IIOImage. rgb nil nil) param)
      (.flush stream)
      (.toByteArray out)
      (finally
        (.dispose writer)
        (.close stream)))))
