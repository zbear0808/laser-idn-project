(ns laser-show.test-support.contact-sheet-test
  "The contact sheet: sheet! draws each frame in its cell as the preview does
   (lit segments in their first point's colour, nothing for a blank or outside
   the cell); cue-sheet! sheets a fixture cue as rendered, sent and calibrated,
   writing no event, state, show time or tick."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.test-support.contact-sheet :as contact-sheet]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.rig-shows :as rig-shows])
  (:import [java.awt.image BufferedImage]
           [java.io File]
           [javax.imageio ImageIO]))

(defn- temp-png
  [name]
  (str (File. (test-files/temp-dir! "contact-sheet-test")
              (str name ".png"))))

(defn- png ^BufferedImage [path]
  (ImageIO/read (File. ^String path)))

(defn- rgb
  [^BufferedImage img x y]
  (let [v (.getRGB img (int x) (int y))]
    [(bit-and (bit-shift-right v 16) 0xff) (bit-and (bit-shift-right v 8) 0xff) (bit-and v 0xff)]))

(defn- size
  [{:keys [cell label-width]} n-rows n-cols]
  [(+ label-width 1 (* n-cols (inc cell))) (+ 18 1 (* n-rows (inc cell)))])

(defn- origin
  [{:keys [cell label-width]} [r c]]
  [(+ label-width 1 (* c (inc cell))) (+ 18 1 (* r (inc cell)))])

(defn- at
  [img layout rc [x y]]
  (let [[x0 y0] (origin layout rc)]
    (rgb img (+ x0 x) (+ y0 y))))

(defn- brightest
  [img layout rc points i]
  (apply max-key #(nth % i) (map #(at img layout rc %) points)))

(defn- black-cell? [img {:keys [cell] :as layout} rc]
  (every? #(= [0 0 0] (at img layout rc %)) (for [x (range cell) y (range cell)] [x y])))

(def ^:private small {:cell 40 :label-width 50})

(def ^:private red-line
  (frame/from-vectors [[-0.5 0.0 1.0 0.0 0.0] [3.0 0.0 1.0 0.0 0.0]]))

(def ^:private travel
  (frame/from-vectors [[-0.5 0.5 1.0 0.0 0.0] [-0.5 -0.5 0.0 0.0 0.0] [0.5 -0.5 0.0 0.0 0.0] [0.5 0.5 1.0 0.0 0.0]]))

(def ^:private green-to-red
  (frame/from-vectors [[-0.5 -0.5 0.0 1.0 0.0] [0.5 -0.5 1.0 0.0 0.0]]))

(deftest sheet-draws-each-frame-in-its-cell-test
  (let [path (temp-png "sheet")
        rows [{:label "Master" :frames [red-line nil travel]}
              {:label "Laser 1" :frames [[] green-to-red]}]
        returned (contact-sheet/sheet! path rows (assoc small :columns [0 0.25 0.5]))
        img (png path)]
    (is (= path returned) "it returns the path it wrote")
    (is (= (size small 2 3) [(.getWidth img) (.getHeight img)]) "two rows of three cells: the most frames in a row")
    (testing "a lit line is drawn in its cell, in its colour"
      (let [[r g b] (brightest img small [0 0] [[20 19] [20 20] [20 21]] 0)]
        (is (<= 128 r) "red")
        (is (= [0 0] [g b]) "and only red"))
      (is (<= 128 (first (brightest img small [0 0] [[38 19] [38 20] [38 21]] 0))) "up to the cell's edge"))
    (testing "a segment takes the colour of its first point"
      (let [[r g b] (brightest img small [1 1] [[20 29] [20 30] [20 31]] 1)]
        (is (<= 128 g) "green")
        (is (= [0 0] [r b]) "not the red of its second")))
    (testing "a blanked travel move stays black"
      (is (<= 128 (first (brightest img small [0 2] [[9 9] [10 9] [9 10] [10 10]] 0))) "its lit start is drawn")
      (is (= [0 0 0] (at img small [0 2] [10 20])) "the move down")
      (is (= [0 0 0] (at img small [0 2] [20 30])) "across")
      (is (= [0 0 0] (at img small [0 2] [30 20])) "and up"))
    (testing "the cell layout"
      (is (black-cell? img small [0 1]) "no frame: a black cell, which the line beside it doesn't reach")
      (is (black-cell? img small [1 0]) "an empty frame")
      (is (black-cell? img small [1 2]) "a row with fewer frames: black at the end")
      (let [[x0 y0] (origin small [0 1])
            grey? (fn [[r g b]] (and (= r g b) (< 0 r 128)))]
        (is (grey? (rgb img (dec x0) (+ y0 20))) "a grid line between two columns")
        (is (grey? (rgb img (+ x0 20) (+ y0 40))) "and between two rows")))))

(deftest cue-sheet-writes-only-its-png-test
  (state/init-state! (rig-shows/open-show "timeline"))
  (let [app-state (state/get-raw-state)
        runtime @show-time/!runtime
        tick (show-time/latest)
        dispatched (atom [])
        path (temp-png "pure")]
    (with-redefs [events/dispatch! #(swap! dispatched conj %)]
      (contact-sheet/cue-sheet! path [:show (tg/cid 0 0)] {:cell 16}))
    (is (.exists (File. ^String path)))
    (is (identical? app-state (state/get-raw-state)) "app state as it was")
    (is (identical? runtime @show-time/!runtime) "show time as it was")
    (is (identical? tick (show-time/latest)) "no tick published, so no laser is sent one")
    (is (empty? @dispatched) "no event")))
