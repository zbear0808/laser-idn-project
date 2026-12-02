(ns laser-show.test-support.contact-sheet-test
  "The contact sheet (agent practices 06 §5): sheet! puts each frame in its
   cell, where its docstring says the cells are, and draws it as the
   preview does: a lit segment in the colour of its first point, nothing
   for a blanked move, nothing outside the cell."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.contact-sheet :as contact-sheet])
  (:import [java.awt.image BufferedImage]
           [java.io File]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]
           [javax.imageio ImageIO]))

(defn- temp-png
  "A path for name.png in a new temp folder."
  [name]
  (str (File. (.toFile (Files/createTempDirectory "contact-sheet-test" (make-array FileAttribute 0)))
              (str name ".png"))))

(defn- rgb
  "[r g b] of the pixel at x, y."
  [^BufferedImage img x y]
  (let [v (.getRGB img (int x) (int y))]
    [(bit-and (bit-shift-right v 16) 0xff) (bit-and (bit-shift-right v 8) 0xff) (bit-and v 0xff)]))

(def ^:private cell 40)

(def ^:private label-width 50)

(defn- origin
  "The top-left pixel of the cell at row r, column c, as sheet!'s docstring
   lays them out: cell px square, 1 px apart, right of the label column and
   below the 18 px row of column labels."
  [r c]
  [(+ label-width 1 (* c (inc cell))) (+ 18 1 (* r (inc cell)))])

(defn- at
  "[r g b] at x, y inside the cell at row r, column c."
  [img [r c] [x y]]
  (let [[x0 y0] (origin r c)]
    (rgb img (+ x0 x) (+ y0 y))))

(defn- brightest
  "The pixel with the most of channel i among points of the cell at rc: an
   antialiased line lights the rows on either side of its centre."
  [img rc points i]
  (apply max-key #(nth % i) (map #(at img rc %) points)))

(defn- black-cell? [img rc]
  (every? #(= [0 0 0] (at img rc %)) (for [x (range cell) y (range cell)] [x y])))

;; Points [x y r g b]: in a 40 px cell, x -0.5, 0 and 0.5 are 10, 20 and 30
;; px from its left; y 0.5, 0 and -0.5 are 10, 20 and 30 px from its top.

(def ^:private red-line
  "A lit red line across the middle, on past the cell's right edge."
  [[-0.5 0.0 1.0 0.0 0.0] [3.0 0.0 1.0 0.0 0.0]])

(def ^:private travel
  "Two lit points, the blanked move between them going down, across and
   up."
  [[-0.5 0.5 1.0 0.0 0.0] [-0.5 -0.5 0.0 0.0 0.0] [0.5 -0.5 0.0 0.0 0.0] [0.5 0.5 1.0 0.0 0.0]])

(def ^:private green-to-red
  "A segment from a green point to a red one."
  [[-0.5 -0.5 0.0 1.0 0.0] [0.5 -0.5 1.0 0.0 0.0]])

(deftest sheet-draws-each-frame-in-its-cell-test
  (let [path (temp-png "sheet")
        rows [{:label "Master" :frames [red-line nil travel]}
              {:label "Laser 1" :frames [[] green-to-red]}]
        returned (contact-sheet/sheet! path rows {:cell cell :label-width label-width :columns [0 0.25 0.5]})
        img (ImageIO/read (File. ^String path))]
    (is (= path returned) "it returns the path it wrote")
    (is (= [(+ label-width 1 (* 3 (inc cell))) (+ 18 1 (* 2 (inc cell)))] [(.getWidth img) (.getHeight img)])
        "two rows of three cells: the most frames in a row")
    (testing "a lit line is drawn in its cell, in its colour"
      (let [[r g b] (brightest img [0 0] [[20 19] [20 20] [20 21]] 0)]
        (is (<= 128 r) "red")
        (is (= [0 0] [g b]) "and only red"))
      (is (<= 128 (first (brightest img [0 0] [[38 19] [38 20] [38 21]] 0))) "up to the cell's edge"))
    (testing "a segment takes the colour of its first point"
      (let [[r g b] (brightest img [1 1] [[20 29] [20 30] [20 31]] 1)]
        (is (<= 128 g) "green")
        (is (= [0 0] [r b]) "not the red of its second")))
    (testing "a blanked travel move stays black"
      (is (<= 128 (first (brightest img [0 2] [[9 9] [10 9] [9 10] [10 10]] 0))) "its lit start is drawn")
      (is (= [0 0 0] (at img [0 2] [10 20])) "the move down")
      (is (= [0 0 0] (at img [0 2] [20 30])) "across")
      (is (= [0 0 0] (at img [0 2] [30 20])) "and up"))
    (testing "the cell layout"
      (is (black-cell? img [0 1]) "no frame: a black cell, which the line beside it doesn't reach")
      (is (black-cell? img [1 0]) "an empty frame")
      (is (black-cell? img [1 2]) "a row with fewer frames: black at the end")
      (let [[x0 y0] (origin 0 1)
            grey? (fn [[r g b]] (and (= r g b) (< 0 r 128)))]
        (is (grey? (rgb img (dec x0) (+ y0 20))) "a grid line between two columns")
        (is (grey? (rgb img (+ x0 20) (+ y0 cell))) "and between two rows")))))
