(ns laser-show.animation.strokes
  "Strokes into laser points: each stroke a double array x0 y0 x1 y1 …,
   drawn as one lit run after a blanked point, its segments in steps no
   longer than a spacing, and cut to a window in x. Text and an imported SVG
   both draw through it. Pure."
  (:require [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn draw
  "The points of strokes, each scaled by scale, then moved dx in x, lit
   only where lo <= x <= hi, in colour rgb [r g b]: a stroke's run opens
   with a blanked point where its first lit one is, and each segment takes
   max(1, ceil(length / spacing)) steps."
  [strokes scale dx lo hi spacing [r g b]]
  (let [strokes (vec strokes)
        n-strokes (count strokes)
        scale (double scale) dx (double dx) lo (double lo) hi (double hi)
        spacing (double spacing) r (double r) g (double g) b (double b)]
    (loop [si 0 out (transient [])]
      (if (< si n-strokes)
        (let [^doubles s (strokes si)
              n (quot (alength s) 2)]
          (recur
           (inc si)
           (if (= 1 n)
             (let [x (+ dx (* scale (aget s 0))) y (* scale (aget s 1))]
               (if (and (<= lo x) (<= x hi))
                 (-> out (conj! (t/blanked-point x y)) (conj! (t/make-point x y r g b)))
                 out))
             (loop [i 1 out out lit? false]
               (if (< i n)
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
                     (recur (inc i) out false)
                     (let [x1 (+ ax (* t0 ddx)) y1 (+ ay (* t0 ddy))
                           x2 (+ ax (* t1 ddx)) y2 (+ ay (* t1 ddy))
                           out (if (or (not lit?) (pos? t0))
                                 (-> out (conj! (t/blanked-point x1 y1)) (conj! (t/make-point x1 y1 r g b)))
                                 out)
                           rx (- x2 x1) ry (- y2 y1)
                           steps (max 1 (long (Math/ceil (/ (Math/sqrt (+ (* rx rx) (* ry ry))) spacing))))
                           out (loop [k 1 out out]
                                 (if (<= k steps)
                                   (let [f (/ (double k) (double steps))]
                                     (recur (inc k) (conj! out (t/make-point (+ x1 (* f rx)) (+ y1 (* f ry)) r g b))))
                                   out))]
                       (recur (inc i) out (>= t1 1.0)))))
                 out)))))
        (persistent! out)))))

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
