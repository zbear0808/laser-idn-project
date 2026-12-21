(ns laser-show.animation.strokes
  "Strokes into laser points: each stroke a double array x0 y0 x1 y1 …,
   drawn as one lit run after a blanked point, its segments in steps no
   longer than a spacing, and cut to a window in x. Text and an imported SVG
   both draw through it. Pure."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t])
  (:import [laser_show.animation.frame Builder]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defmacro ^:private lit!
  [bld x y r g b]
  `(.add ~bld (t/clamp-coord ~x) (t/clamp-coord ~y) ~r ~g ~b))

(defmacro ^:private dark!
  [bld x y]
  `(.add ~bld (t/clamp-coord ~x) (t/clamp-coord ~y) 0.0 0.0 0.0))

(defn draw-into!
  "Adds to bld the points draw makes of strokes (its arguments after bld):
   x and y clamped to -1..1, colours to 0..1."
  [^Builder bld strokes scale dx lo hi spacing [r g b]]
  (let [strokes (vec strokes)
        n-strokes (count strokes)
        scale (double scale) dx (double dx) lo (double lo) hi (double hi)
        spacing (double spacing)
        r (t/clamp-unit (double r)) g (t/clamp-unit (double g)) b (t/clamp-unit (double b))]
    (dotimes [si n-strokes]
      (let [^doubles s (strokes si)
            n (quot (alength s) 2)]
        (if (= 1 n)
          (let [x (+ dx (* scale (aget s 0))) y (* scale (aget s 1))]
            (when (and (<= lo x) (<= x hi))
              (dark! bld x y)
              (lit! bld x y r g b)))
          (loop [i 1 lit? false]
            (when (< i n)
              (let [ax (+ dx (* scale (aget s (* 2 (dec i)))))
                    ay (* scale (aget s (inc (* 2 (dec i)))))
                    bx (+ dx (* scale (aget s (* 2 i))))
                    by (* scale (aget s (inc (* 2 i))))
                    ddx (- bx ax)
                    ddy (- by ay)
                    inside? (and (<= lo ax) (<= ax hi))
                    ta (/ (- lo ax) ddx)
                    tb (/ (- hi ax) ddx)
                    t0 (if (zero? ddx) (if inside? 0.0 1.0) (Math/max 0.0 (Math/min ta tb)))
                    t1 (if (zero? ddx) (if inside? 1.0 0.0) (Math/min 1.0 (Math/max ta tb)))]
                (if (< t1 t0)
                  (recur (inc i) false)
                  (let [x1 (+ ax (* t0 ddx)) y1 (+ ay (* t0 ddy))
                        x2 (+ ax (* t1 ddx)) y2 (+ ay (* t1 ddy))
                        rx (- x2 x1) ry (- y2 y1)
                        steps (max 1 (long (Math/ceil (/ (Math/sqrt (+ (* rx rx) (* ry ry))) spacing))))]
                    (when (or (not lit?) (pos? t0))
                      (dark! bld x1 y1)
                      (lit! bld x1 y1 r g b))
                    (dotimes [j steps]
                      (let [f (/ (double (inc j)) (double steps))]
                        (lit! bld (+ x1 (* f rx)) (+ y1 (* f ry)) r g b)))
                    (recur (inc i) (>= t1 1.0))))))))))
    nil))

(defn draw
  "The frame of strokes scaled by scale, moved dx in x, lit where lo <= x <= hi,
   in colour rgb: each run opens with a blanked point where its first lit one
   is, and each segment takes max(1, ceil(length / spacing)) steps; [] for
   none."
  [strokes scale dx lo hi spacing rgb]
  (let [bld (frame/builder 256)]
    (draw-into! bld strokes scale dx lo hi spacing rgb)
    (.build bld)))

(defn stroke-count
  "The points draw makes of the one stroke s (a double array) at spacing,
   with no window and scale 1: 2 + the sum over its segments of
   max(1, ceil(length / spacing)), 2 for a single point, 0 for none."
  ^long [^doubles s ^double spacing]
  (let [n (quot (alength s) 2)]
    (loop [i 1 total (if (pos? n) 2 0)]
      (if (< i n)
        (let [rx (- (aget s (* 2 i)) (aget s (* 2 (dec i))))
              ry (- (aget s (inc (* 2 i))) (aget s (inc (* 2 (dec i)))))]
          (recur (inc i) (+ total (max 1 (long (Math/ceil (/ (Math/sqrt (+ (* rx rx) (* ry ry))) spacing)))))))
        total))))

(defn point-count
  "The points draw makes of strokes at spacing, with no window and scale 1."
  ^long [strokes ^double spacing]
  (reduce (fn [^long total s] (+ total (stroke-count s spacing))) 0 strokes))
