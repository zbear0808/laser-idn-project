(ns laser-show.test-support.rasterizer
  "Frames drawn into pictures off the FX thread with Java2D, as the preview
   draws them, for the contact sheet. draw! clears a canvas to black, draws
   each segment between drawn points in the first's colour, then a dot on
   each; x and y run -1..1, channels clamp to 0..1. Lines are max(1.5,
   side / 40) px wide, dots 1.5 times that. A canvas belongs to one thread."
  (:require [laser-show.animation.types :as t])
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

(defn- unit ^double [p ^long i]
  (t/clamp-unit (t/channel p i)))

(defn- color-of ^Color [p]
  (Color. (float (unit p t/R)) (float (unit p t/G)) (float (unit p t/B))))

(defn- same-colour?
  [p q]
  (and (some? q)
       (== (unit p t/R) (unit q t/R)) (== (unit p t/G) (unit q t/G)) (== (unit p t/B) (unit q t/B))))

(defn- colour!
  [^Graphics2D g p set-by]
  (if (same-colour? p set-by)
    set-by
    (do (.setColor g (color-of p))
        p)))

(defn- px-x ^double [p ^double w]
  (* (+ (t/channel p t/X) 1.0) 0.5 w))

(defn- px-y ^double [p ^double h]
  (* (- 1.0 (t/channel p t/Y)) 0.5 h))

(defn- paint!
  [^Graphics2D g points ^double w ^double h]
  (let [points (vec points)
        n (count points)
        width (max 1.5 (/ (min w h) 40.0))
        dot (* 1.5 width)
        line (Line2D$Double.)
        oval (Ellipse2D$Double.)]
    (.setRenderingHint g RenderingHints/KEY_ANTIALIASING RenderingHints/VALUE_ANTIALIAS_ON)
    (.setRenderingHint g RenderingHints/KEY_STROKE_CONTROL RenderingHints/VALUE_STROKE_PURE)
    (.setStroke g (BasicStroke. (float width) BasicStroke/CAP_ROUND BasicStroke/JOIN_ROUND))
    (let [set-by (loop [i 0 set-by nil]
                   (if (< i (dec n))
                     (let [p (nth points i)
                           q (nth points (inc i))]
                       (if (and (t/drawn? p) (t/drawn? q))
                         (let [set-by (colour! g p set-by)]
                           (.setLine line (px-x p w) (px-y p h) (px-x q w) (px-y q h))
                           (.draw g line)
                           (recur (inc i) set-by))
                         (recur (inc i) set-by)))
                     set-by))]
      (loop [i 0 set-by set-by]
        (when (< i n)
          (let [p (nth points i)]
            (if (t/drawn? p)
              (let [set-by (colour! g p set-by)]
                (.setFrame oval (- (px-x p w) (/ dot 2.0)) (- (px-y p h) (/ dot 2.0)) dot dot)
                (.fill g oval)
                (recur (inc i) set-by))
              (recur (inc i) set-by))))))))

(defn draw!
  "Clear canvas to opaque black and draw frame on it, [[x y r g b] …] or
   nil, by this namespace's rules. Returns canvas."
  [{:keys [^BufferedImage image ^ints pixels] :as canvas} frame]
  (Arrays/fill pixels (int opaque-black))
  (when (seq frame)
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
