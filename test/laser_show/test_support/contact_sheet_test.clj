(ns laser-show.test-support.contact-sheet-test
  "The contact sheet (agent practices 06 §5): sheet! puts each frame in its
   cell, where its docstring says the cells are, and draws it as the
   preview does: a lit segment in the colour of its first point, nothing
   for a blanked move, nothing outside the cell. cue-sheet! sheets a cue of
   a fixture show, each laser as rendered and as it is sent, and after its
   calibration when asked (follow-up #11; routing.legacy-shows-test also
   checks that cue-ticks sees the show clock's frames and makes the
   engines' sent ones), and writes nothing else: no event, no app state,
   no show time, no tick."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.show-time :as show-time]
            [laser-show.events.core :as events]
            [laser-show.routing.legacy-shows-test :as legacy]
            [laser-show.state.core :as state]
            [laser-show.test-support.contact-sheet :as contact-sheet])
  (:import [java.awt.image BufferedImage]
           [java.io File]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]
           [java.util Arrays]
           [javax.imageio ImageIO]))

(defn- temp-png
  "A path for name.png in a new temp folder."
  [name]
  (str (File. (.toFile (Files/createTempDirectory "contact-sheet-test" (make-array FileAttribute 0)))
              (str name ".png"))))

(defn- png ^BufferedImage [path]
  (ImageIO/read (File. ^String path)))

(defn- same-file? [a b]
  (Arrays/equals (Files/readAllBytes (.toPath (File. ^String a))) (Files/readAllBytes (.toPath (File. ^String b)))))

(defn- rgb
  "[r g b] of the pixel at x, y."
  [^BufferedImage img x y]
  (let [v (.getRGB img (int x) (int y))]
    [(bit-and (bit-shift-right v 16) 0xff) (bit-and (bit-shift-right v 8) 0xff) (bit-and v 0xff)]))

(defn- size
  "[width height] of a sheet of n-rows × n-cols cells, drawn with layout's
   :cell and :label-width, as sheet!'s docstring lays them out: cells 1 px
   apart, right of the row labels and below the 18 px row of column
   labels."
  [{:keys [cell label-width]} n-rows n-cols]
  [(+ label-width 1 (* n-cols (inc cell))) (+ 18 1 (* n-rows (inc cell)))])

(defn- origin
  "The top-left pixel of the cell at [row column] of a sheet drawn with
   layout."
  [{:keys [cell label-width]} [r c]]
  [(+ label-width 1 (* c (inc cell))) (+ 18 1 (* r (inc cell)))])

(defn- at
  "[r g b] at x, y inside the cell at rc of img, drawn with layout."
  [img layout rc [x y]]
  (let [[x0 y0] (origin layout rc)]
    (rgb img (+ x0 x) (+ y0 y))))

(defn- brightest
  "The pixel with the most of channel i among points of the cell at rc: an
   antialiased line lights the rows on either side of its centre."
  [img layout rc points i]
  (apply max-key #(nth % i) (map #(at img layout rc %) points)))

(defn- black-cell? [img {:keys [cell] :as layout} rc]
  (every? #(= [0 0 0] (at img layout rc %)) (for [x (range cell) y (range cell)] [x y])))

(defn- text-in?
  "Is any pixel of the label column (label-width wide) between rows y0 and
   y1 of img text, not the margin's grey?"
  [img label-width y0 y1]
  (boolean (some #(not= [24 24 24] (apply rgb img %)) (for [x (range label-width) y (range y0 y1)] [x y]))))

(defn- label-pixels
  "The pixels of row r's label box in img, drawn with layout: label-width
   wide, a cell high."
  [img {:keys [cell label-width]} r]
  (let [y0 (+ 18 1 (* r (inc cell)))]
    (for [x (range label-width) y (range y0 (+ y0 cell))] (rgb img x y))))


;; sheet!

(def ^:private small {:cell 40 :label-width 50})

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

(deftest sheet-draws-a-label-line-by-line-test
  (let [one (temp-png "one-line")
        two (temp-png "two-lines")
        ;; Row 0's label box starts at y 19; its first line's text sits on
        ;; y 32, the second's 13 px lower
        second-line? #(text-in? (png %) 50 (+ 19 16) (+ 19 28))]
    (contact-sheet/sheet! one [{:label "Laser 1" :frames [[]]}] small)
    (contact-sheet/sheet! two [{:label "Laser 1\nsent" :frames [[]]}] small)
    (is (text-in? (png two) 50 19 (+ 19 15)) "its first line")
    (is (second-line? two) "a \\n starts a second line below it")
    (is (not (second-line? one)) "which a one-line label leaves empty")
    (testing "in a row too short for two lines, they go on one"
      (let [short-row {:cell 16 :label-width 96}
            one (temp-png "one-line-16")
            two (temp-png "two-lines-16")]
        (contact-sheet/sheet! one [{:label "Laser 1" :frames [[]]}] short-row)
        (contact-sheet/sheet! two [{:label "Laser 1\nsent" :frames [[]]}] short-row)
        (is (not= (label-pixels (png one) short-row 0) (label-pixels (png two) short-row 0))
            "so the second line still shows")))))


;; cue-sheet!

(deftest cue-sheet-draws-the-master-view-and-each-laser-at-each-beat-test
  (let [opened (legacy/open-show "starter")
        layout {:cell 32 :label-width 96}
        path (temp-png "starter-0-0")
        returned (contact-sheet/cue-sheet! path [0 0] {:state opened :cell 32})
        img (png path)]
    (is (= path returned))
    (is (= (size layout 9 17) [(.getWidth img) (.getHeight img)])
        "the master view, then Lasers 1-3 and Crowd (Laser 4 is off), each rendered and sent, at 0, ¼ … 4 beats")
    (is (not (black-cell? img layout [0 0])) "its circle in the master view at beat 0")
    (is (not (black-cell? img layout [1 16])) "and on Laser 1 at beat 4")
    (is (not (black-cell? img layout [2 16])) "which it is sent")
    (is (every? #(black-cell? img layout %) (for [r [7 8] c (range 17)] [r c])) "never on Crowd, which All leaves out")
    (testing "without :state, the app's"
      (let [again (temp-png "again")]
        (state/init-state! opened)
        (contact-sheet/cue-sheet! again [0 0] {:cell 32})
        (is (same-file? path again))))
    (testing ":beats and :cell"
      (let [p (temp-png "two-beats")]
        (contact-sheet/cue-sheet! p [0 0] {:state opened :beats [0 2] :cell 20})
        (is (= (size {:cell 20 :label-width 96} 9 2) (let [img (png p)] [(.getWidth img) (.getHeight img)])))))
    (testing "at 16 px cells, too short for a label's two lines"
      (let [p (temp-png "small-cells")
            small-cells {:cell 16 :label-width 96}]
        (contact-sheet/cue-sheet! p [0 0] {:state opened :beats [0] :cell 16})
        (is (not= (label-pixels (png p) small-cells 1) (label-pixels (png p) small-cells 2))
            "Laser 1's render and sent rows still name their stage")))))

(defn- rows-drawn
  "The rows cue-sheet! hands sheet! for k in state with opts."
  [state k opts]
  (let [rows (atom nil)]
    (with-redefs [contact-sheet/sheet! (fn [path rs _] (reset! rows rs) path)]
      (contact-sheet/cue-sheet! (temp-png "rows") k (assoc opts :state state)))
    @rows))

(deftest cue-sheet-labels-each-laser-row-with-its-stage-test
  (let [opened (legacy/open-show "starter")]
    (is (= ["Master" "Laser 1\nrender" "Laser 1\nsent" "Laser 2\nrender" "Laser 2\nsent"
            "Laser 3\nrender" "Laser 3\nsent" "Crowd\nrender" "Crowd\nsent"]
           (mapv :label (rows-drawn opened [0 0] {:beats [0]})))
        "by default what it renders and what it is sent, under each laser's name")
    (is (= ["Master"
            "Laser 1\nsent" "Laser 1\ncalibrated" "Laser 1\nrender"
            "Laser 2\nsent" "Laser 2\ncalibrated" "Laser 2\nrender"
            "Laser 3\nsent" "Laser 3\ncalibrated" "Laser 3\nrender"
            "Crowd\nsent" "Crowd\ncalibrated" "Crowd\nrender"]
           (mapv :label (rows-drawn opened [0 0] {:beats [0] :stages [:sent :calibrated :render]})))
        ":stages chooses them, the calibrated one too, and their order")))

(def ^:private lift
  "A calibration that moves every point up by 0.5."
  {:id #uuid "00000000-0000-4000-8000-0000000000a1" :effect-id :translate :enabled? true :params {:x 0.0 :y 0.5}})

(defn- line-on-the-rig
  "The starter show with its [0 0] cue a white line across the middle, x
   -0.5 to 0.5, played on Lasers 1-3: Laser 1's calibration lifts it by
   0.5; Laser 3's safety zone ends at x 0.25 and blocks x -0.3 to 0."
  []
  (-> (legacy/open-show "starter")
      (assoc-in [:chains :cue-chains [0 0] :items 0 :preset-id] :horizontal-line)
      (assoc-in [:chains :projector-effects :p1 :items] [lift])
      (assoc-in [:projectors :p3 :safety] {:limit [-1.0 -1.0 0.25 1.0] :blocked [[-0.3 -1.0 0.0 1.0]]})))

;; In a 40 px cell, x -0.4, -0.15, 0, 0.125 and 0.4 are 12, 17, 20, 22 and
;; 28 px from its left; the line at y 0 lights the rows 19 and 20 from its
;; top, lifted to y 0.5 the rows 9 and 10.

(def ^:private cell-40 {:cell 40 :label-width 96})

(defn- lit-at?
  "Is the line lit in column x of the cell at rc, across row y and the rows
   either side of it?"
  [img rc x y]
  (<= 128 (first (brightest img cell-40 rc [[x (dec y)] [x y] [x (inc y)]] 0))))

(defn- dark-at? [img rc x y]
  (every? #(= [0 0 0] (at img cell-40 rc %)) [[x (dec y)] [x y] [x (inc y)]]))

(defn- cell-pixels [img rc]
  (for [x (range 40) y (range 40)] (at img cell-40 rc [x y])))

(def ^:private every-stage [:render :calibrated :sent])

(deftest cue-sheet-draws-a-laser-after-its-calibration-test
  (let [path (temp-png "calibrated")
        _ (contact-sheet/cue-sheet! path [0 0] {:state (line-on-the-rig) :beats [0] :cell 40 :stages every-stage})
        img (png path)]
    (testing "Laser 1's render row: the line where the cue draws it"
      (is (lit-at? img [1 0] 20 20))
      (is (dark-at? img [1 0] 20 10)))
    (testing "its calibrated row: lifted by its calibration"
      (is (lit-at? img [2 0] 20 10))
      (is (dark-at? img [2 0] 20 20)))
    (is (= (cell-pixels img [2 0]) (cell-pixels img [3 0]))
        "with no safety zone, Laser 1 is sent its calibrated frame")
    (is (= (cell-pixels img [4 0]) (cell-pixels img [5 0]))
        "and Laser 2, with no calibration, the frame it renders")))

(deftest cue-sheet-draws-what-a-laser-is-sent-test
  (let [path (temp-png "sent")
        _ (contact-sheet/cue-sheet! path [0 0] {:state (line-on-the-rig) :beats [0] :cell 40 :stages every-stage})
        img (png path)]
    (testing "Laser 3's calibrated row: the whole line, before its safety zone"
      (is (lit-at? img [8 0] 17 20) "across the blocked area")
      (is (lit-at? img [8 0] 28 20) "and past the limit"))
    (testing "its sent row: the line inside its safety zone"
      (is (lit-at? img [9 0] 12 20) "lit left of the blocked area")
      (is (lit-at? img [9 0] 22 20) "and between it and the limit")
      (is (dark-at? img [9 0] 17 20) "the blanked move across the blocked area stays dark")
      (is (dark-at? img [9 0] 28 20) "and nothing is drawn past the limit"))))

(deftest cue-sheet-leaves-the-test-pattern-out-test
  (let [opened (legacy/open-show "starter")
        plain (temp-png "plain")
        patterned (temp-png "patterned")]
    (contact-sheet/cue-sheet! plain [0 0] {:state opened :beats [0 1] :cell 16 :stages every-stage})
    (contact-sheet/cue-sheet! patterned [0 0] {:state (update opened :projector-ui assoc
                                                              :calibrating-projector-id :p1
                                                              :identify {:p2 2000})
                                               :beats [0 1] :cell 16 :stages every-stage})
    (is (same-file? plain patterned)
        "Laser 1 calibrating and Laser 2 flashing Identify are sheeted with the cue on them")))

(deftest cue-sheet-sheets-a-show-test
  (let [opened (legacy/open-show "timeline")
        id (random-uuid)
        with-show (assoc-in opened [:chains :shows id] (get-in opened [:chains :cue-chains [0 0]]))
        by-key (temp-png "by-key")
        layout {:cell 16 :label-width 96}]
    (contact-sheet/cue-sheet! by-key [:show id] {:state with-show :cell 16})
    (is (not (black-cell? (png by-key) layout [0 0])) "by its playback key, [:show id]")
    (let [by-id (temp-png "by-id")]
      (contact-sheet/cue-sheet! by-id id {:state with-show :cell 16})
      (is (same-file? by-key by-id) "or by its id"))
    (let [chasing (temp-png "chasing")]
      (contact-sheet/cue-sheet! chasing [:show id] {:state (assoc-in with-show [:chains :shows id :timeline/chase] :mtc)
                                                    :cell 16})
      (is (same-file? by-key chasing) "one that follows timecode as if played by hand"))))

(deftest cue-sheet-writes-only-its-png-test
  (state/init-state! (legacy/open-show "timeline"))
  (let [app-state (state/get-raw-state)
        runtime @show-time/!runtime
        tick (show-time/latest)
        dispatched (atom [])
        path (temp-png "pure")]
    (with-redefs [events/dispatch! #(swap! dispatched conj %)]
      (contact-sheet/cue-sheet! path [0 0] {:cell 16}))
    (is (.exists (File. ^String path)))
    (is (identical? app-state (state/get-raw-state)) "app state as it was")
    (is (identical? runtime @show-time/!runtime) "show time as it was")
    (is (identical? tick (show-time/latest)) "no tick published, so no laser is sent one")
    (is (empty? @dispatched) "no event")))

(deftest cue-sheet-says-what-is-missing-test
  (with-redefs [state/get-raw-state (constantly nil)]
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No app state"
                          (contact-sheet/cue-sheet! (temp-png "no-state") [0 0]))
        "no app running and no :state"))
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No cue at \[7 3\]"
                        (contact-sheet/cue-sheet! (temp-png "no-cue") [7 3] {:state (legacy/open-show "starter")}))
      "an empty cell")
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"stages: any of :render, :calibrated and :sent"
                        (contact-sheet/cue-sheet! (temp-png "no-stage") [0 0] {:state (legacy/open-show "starter")
                                                                                :stages [:render :wire]}))
      "a stage there is none of"))
