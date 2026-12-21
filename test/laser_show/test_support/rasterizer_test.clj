(ns laser-show.test-support.rasterizer-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.rasterizer :as rasterizer])
  (:import [java.awt.image BufferedImage]
           [java.io ByteArrayInputStream]
           [javax.imageio ImageIO]))

(def ^:private black (unchecked-int 0xFF000000))

(defn- drawn
  [w h frame]
  (let [c (rasterizer/canvas w h)]
    (rasterizer/draw! c frame)
    c))

(defn- pixel
  ^long [{:keys [^BufferedImage image]} x y]
  (.getRGB image (int x) (int y)))

(defn- argb
  [c x y]
  (let [v (pixel c x y)]
    [(bit-and (bit-shift-right v 24) 0xff) (bit-and (bit-shift-right v 16) 0xff)
     (bit-and (bit-shift-right v 8) 0xff) (bit-and v 0xff)]))

(defn- pixels
  [{:keys [^ints pixels]}]
  (vec pixels))

(defn- all-black?
  [c]
  (every? #(= black %) (pixels c)))

(deftest canvas-is-an-argb-image-and-its-own-pixels-test
  (let [{:keys [^BufferedImage image ^ints pixels] :as c} (rasterizer/canvas 8 4)]
    (is (= BufferedImage/TYPE_INT_ARGB (.getType image)))
    (is (= [8 4] [(.getWidth image) (.getHeight image)]))
    (is (= 32 (alength pixels)))
    (rasterizer/draw! c [[0.0 0.0 1.0 1.0 1.0]])
    (is (some #(not= black %) (vec pixels)) "draw! writes the image's own buffer, which :pixels is")
    (is (identical? c (rasterizer/draw! c [])) "draw! returns the canvas")
    (is (all-black? c) "and clears it to opaque black first")))

(deftest draws-by-the-preview-rules-test
  (testing "no points: all opaque black"
    (is (all-black? (drawn 4 4 [])))
    (is (all-black? (drawn 4 4 nil))))
  (testing "a segment in its first point's colour, none from an unlit point"
    (let [c (drawn 4 4 [[-1 0 0 0 0] [0 0 1 0 0] [1 0 1 0 0]])]
      (doseq [x [2 3]]
        (let [[a r g b] (argb c x 2)]
          (is (= [255 0 0] [a g b]) (str "column " x ": opaque, and only red"))
          (is (<= 128 r) (str "column " x ": the lit segment's red"))))
      (is (> 32 (second (argb c 0 2))) "the unlit segment from x = -1 draws nothing: only the dot's antialiased edge")))
  (testing "no segment from a lit point to a blanked one, though it would take the lit one's colour"
    (let [c (drawn 8 8 [[-0.5 0 1 1 1] [0.5 0 0 0 0]])]
      (is (<= 128 (second (argb c 2 4))) "the lit point's dot")
      (is (= black (pixel c 4 4)) "nothing at the segment's midpoint")
      (is (= black (pixel c 4 3)))))
  (testing "a segment takes the colour of its first point, not its second"
    (let [c (drawn 8 8 [[-0.5 0 0 1 0] [0.5 0 1 0 0]])
          [_ r g _] (argb c 3 4)]
      (is (<= 128 g))
      (is (zero? r))))
  (testing "colour channels are clamped to 0..1"
    (is (= (pixels (drawn 4 4 [[0 0 1.0 0.0 0.5] [0.5 0 1.0 0.0 0.5]]))
           (pixels (drawn 4 4 [[0 0 2.0 -1 0.5] [0.5 0 3.0 -0.5 0.5]])))))
  (testing "x across the width and y up the height, on a canvas that isn't square"
    (let [c (drawn 8 4 [[0.5 0.5 1 1 1]])]
      (is (every? #(<= 128 (second (apply argb c %))) [[5 0] [6 0] [5 1] [6 1]])
          "(0.5, 0.5) is the corner of pixel (6, 1) of 8 × 4")
      (is (every? #(= black (apply pixel c %)) [[1 2] [0 3] [3 1]])))))

(deftest non-finite-points-are-skipped-test
  (let [lone (pixels (drawn 4 4 [[0 0 1 1 1]]))]
    (doseq [bad [[##NaN 0 1 1 1] [0 ##Inf 1 1 1] [0.5 0.5 ##NaN 1 1] [0.5 0.5 1 1 ##-Inf]
                 [0.5 0.5 "1" 1 1] [0.5 0.5 nil 1 1] [0.5 0.5 1 1] []]]
      (is (= lone (pixels (drawn 4 4 [bad [0 0 1 1 1]])))
          (str (pr-str bad) " before a lit point: only that point's dot"))
      (is (= lone (pixels (drawn 4 4 [[0 0 1 1 1] bad])))
          (str (pr-str bad) " after it: the same")))))

(deftest off-canvas-points-are-clipped-test
  (let [c (drawn 4 4 [[5 5 1 1 1] [0 0 1 1 1]])]
    (is (<= 128 (second (argb c 3 1))) "the segment from (5, 5) is drawn where it crosses the canvas, as the preview draws it")
    (is (= black (pixel c 0 3)) "and nowhere else"))
  (is (all-black? (drawn 4 4 [[5 5 1 1 1] [-5 5 1 1 1]])) "a segment wholly off the canvas draws nothing"))

(deftest line-width-follows-the-shorter-side-test
  (let [thin (drawn 40 40 [[-1 0 1 1 1] [1 0 1 1 1]])
        thick (drawn 400 400 [[-1 0 1 1 1] [1 0 1 1 1]])
        lit-rows (fn [c x h] (count (filter #(< 64 (second (argb c x %))) (range h))))]
    (is (<= 1 (lit-rows thin 10 40) 2) "1.5 px at 40 px")
    (is (<= 10 (lit-rows thick 100 400) 11) "side / 40 at 400 px")))

(deftest jpeg-encodes-the-canvas-test
  (let [c (drawn 128 128 [[-1 0 1 0 0] [1 0 1 0 0]])
        ^bytes bytes (rasterizer/jpeg c 0.9)
        img (ImageIO/read (ByteArrayInputStream. bytes))]
    (is (= [0xFF 0xD8] [(bit-and (aget bytes 0) 0xff) (bit-and (aget bytes 1) 0xff)]) "a JPEG's SOI marker")
    (is (= [128 128] [(.getWidth img) (.getHeight img)]))
    (let [v (.getRGB img 64 64)]
      (is (< 160 (bit-and (bit-shift-right v 16) 0xff)) "the red line")
      (is (> 64 (bit-and v 0xff))))
    (let [v (.getRGB img 64 8)]
      (is (> 32 (bit-and (bit-shift-right v 16) 0xff)) "on black"))
    (is (> (alength bytes) (alength ^bytes (rasterizer/jpeg c 0.1))) "lower quality, fewer bytes")))

(deftest a-frame-draws-as-its-vectors-test
  (let [rng (java.util.Random. 20261221)]
    (dotimes [_ 40]
      (let [points (vec (repeatedly (.nextInt rng 30)
                                    #(vector (- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0)
                                             (if (.nextBoolean rng) 0.0 (.nextDouble rng)) (.nextDouble rng)
                                             (if (zero? (.nextInt rng 9)) ##NaN (* 1.5 (.nextDouble rng))))))]
        (is (= (pixels (drawn 16 12 points)) (pixels (drawn 16 12 (frame/from-vectors points))))
            (pr-str points))))))
