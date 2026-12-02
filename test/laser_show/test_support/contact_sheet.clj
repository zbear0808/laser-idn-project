(ns laser-show.test-support.contact-sheet
  "Contact sheets (agent practices 06): frames over time as one PNG, a row
   per laser and a column per beat, drawn with Java2D as the preview draws
   a frame (views.components.preview), so no JavaFX is needed. A sheet is
   evidence to look at, not a test: nothing compares it with anything.

   sheet! draws rows of frames."
  (:require [clojure.java.io :as io])
  (:import [java.awt BasicStroke Color Font Graphics2D RenderingHints]
           [java.awt.geom Ellipse2D$Double Line2D$Double]
           [java.awt.image BufferedImage]
           [java.io File]
           [javax.imageio ImageIO]))


;; A frame in a cell: the preview's draw-lines! and draw-dots!
;; (views/components/preview.clj) on a Graphics2D

(defn- value
  "Point p's i-th value, or NaN if it isn't a number."
  ^double [p ^long i]
  (let [v (nth p i nil)]
    (if (number? v) (double v) Double/NaN)))

(defn- drawn?
  "Is point p drawn: its x and y finite, its channels finite and one of
   them lit? A point whose channels are all below 1e-6 is blanked (as
   t/blanked?)."
  [p]
  (let [r (value p 2) g (value p 3) b (value p 4)]
    (and (Double/isFinite (value p 0)) (Double/isFinite (value p 1))
         (Double/isFinite r) (Double/isFinite g) (Double/isFinite b)
         (or (>= r 1e-6) (>= g 1e-6) (>= b 1e-6)))))

(defn- clamp01 ^double [^double v]
  (Math/max 0.0 (Math/min 1.0 v)))

(defn- color-of ^Color [p]
  (Color. (float (clamp01 (value p 2))) (float (clamp01 (value p 3))) (float (clamp01 (value p 4)))))

(defn- px-x ^double [p ^double side]
  (* (+ (value p 0) 1.0) 0.5 side))

(defn- px-y ^double [p ^double side]
  (* (- 1.0 (value p 1)) 0.5 side))

(defn- draw-frame!
  "points in the side × side square at g's origin: each segment between
   two drawn points in the colour of the first, as the laser draws it, then
   a dot on each drawn point."
  [^Graphics2D g points ^double side]
  (let [width (max 1.5 (/ side 40.0))
        dot (* 1.5 width)]
    (.setStroke g (BasicStroke. (float width) BasicStroke/CAP_ROUND BasicStroke/JOIN_ROUND))
    (doseq [[p q] (partition 2 1 points)
            :when (and (drawn? p) (drawn? q))]
      (.setColor g (color-of p))
      (.draw g (Line2D$Double. (px-x p side) (px-y p side) (px-x q side) (px-y q side))))
    (doseq [p points
            :when (drawn? p)]
      (.setColor g (color-of p))
      (.fill g (Ellipse2D$Double. (- (px-x p side) (/ dot 2.0)) (- (px-y p side) (/ dot 2.0)) dot dot)))))


;; The sheet

(def ^:private header-height
  "The row of column labels, in px."
  18)

(def ^:private gap
  "The grid line between two cells, in px."
  1)

(def ^:private grid-color (Color. 64 64 64))

(def ^:private margin-color (Color. 24 24 24))

(def ^:private text-color (Color. 200 200 200))

(defn- text
  "A label as drawn: a number (a beat) as 0, 0.25 or 1.5, nil as nothing."
  ^String [v]
  (cond
    (nil? v) ""
    (and (number? v) (== (double v) (Math/rint (double v)))) (str (long v))
    (number? v) (str (double v))
    :else (str v)))

(defn- label!
  "v (text) at the top left of the w × h box at x, y, cut off at its edge."
  [^Graphics2D g x y w h v]
  (let [s (text v)]
    (when (seq s)
      (let [box ^Graphics2D (.create g (int x) (int y) (int w) (int h))]
        (try
          (.setColor box text-color)
          (.drawString box s (int 4) (int 13))
          (finally
            (.dispose box)))))))

(defn sheet!
  "Draw rows of frames to a PNG at path, making its folders, and return
   path. rows: [{:label \"Laser 1\" :frames [frame …]} …], usually the
   master view's row and then one per laser; a frame is [[x y r g b] …], x
   and y in -1..1 (+y up), r, g and b in 0..1, and nil or [] is none.

   Each frame gets a black cell and is drawn as the preview draws it
   (views.components.preview/draw-preview): each segment between two drawn
   points in the colour of the first, a dot on each drawn point. A blanked
   point (every channel below 1e-6) draws nothing, nor does a segment to or
   from one, and nothing is drawn outside the cell.

   opts:
   - :columns, a label for each column (a number, a beat, is drawn as 0,
     0.25 or 1.5); :corner, the label above the row labels;
   - :cell, a cell's side in px (default 80); :label-width, the width of
     the row labels' column in px (default 96).

   The cells are :cell px square, 1 px apart on a grey grid, right of the
   row labels and below an 18 px row of column labels. There are as many
   columns as the longest row has frames, or as :columns has labels, if
   more; a shorter row's last cells are black."
  ([path rows] (sheet! path rows {}))
  ([path rows {:keys [columns corner cell label-width] :or {cell 80 label-width 96}}]
   (let [rows (mapv #(update % :frames vec) rows)
         columns (vec columns)
         cell (long cell)
         label-width (long label-width)
         n-cols (long (apply max (count columns) (map (comp count :frames) rows)))
         step (+ cell gap)
         width (+ label-width gap (* n-cols step))
         height (+ header-height gap (* (count rows) step))
         x-of (fn [c] (+ label-width gap (* (long c) step)))
         y-of (fn [r] (+ header-height gap (* (long r) step)))
         img (BufferedImage. (int width) (int height) BufferedImage/TYPE_INT_RGB)
         g (.createGraphics img)]
     (try
       (.setRenderingHint g RenderingHints/KEY_ANTIALIASING RenderingHints/VALUE_ANTIALIAS_ON)
       (.setRenderingHint g RenderingHints/KEY_STROKE_CONTROL RenderingHints/VALUE_STROKE_PURE)
       (.setRenderingHint g RenderingHints/KEY_TEXT_ANTIALIASING RenderingHints/VALUE_TEXT_ANTIALIAS_ON)
       (.setColor g margin-color)
       (.fillRect g 0 0 width height)
       (.setColor g grid-color)
       (.fillRect g label-width header-height (- width label-width) (- height header-height))
       (.setFont g (Font. Font/SANS_SERIF Font/PLAIN 11))
       (label! g 0 0 label-width header-height corner)
       (dotimes [c n-cols]
         (label! g (x-of c) 0 cell header-height (get columns c)))
       (doseq [[r {:keys [label frames]}] (map-indexed vector rows)]
         (label! g 0 (y-of r) label-width cell label)
         (dotimes [c n-cols]
           (let [box ^Graphics2D (.create g (int (x-of c)) (int (y-of r)) (int cell) (int cell))]
             (try
               (.setColor box Color/BLACK)
               (.fillRect box 0 0 cell cell)
               (draw-frame! box (get frames c) (double cell))
               (finally
                 (.dispose box))))))
       (finally
         (.dispose g)))
     (io/make-parents (io/file path))
     (ImageIO/write img "png" ^File (io/file path))
     path)))
