(ns laser-show.animation.safety-as-before
  "The safety stage's clip as it was before its rewrite on primitive locals:
   lines 29-38, 47-48 and 94-287 of src/laser_show/animation/safety.clj at
   b3a22dc8, verbatim. It is the old side of
   laser-show.animation.safety-as-before-test, the pin that compares
   apply-safety, intervals and inside? with these (plans/
   2026-12-04-frame-copying §8.5, the owner's yes in §11 Q1). normalize,
   default-safety and edge-dwell are laser-show.animation.safety's own: the
   rewrite leaves them as they are. When the pin fails, fix the new code or
   stop and report (AGENTS.md, Safety Stage); never edit this copy to make
   it pass."
  (:require [laser-show.animation.safety :refer [default-safety edge-dwell normalize]]
            [laser-show.animation.types :as t]))


(def ^:private ^:const eps 1e-12)

(def ^:private ^:const min-allowed
  "Allowed parts of a move shorter than this (in t, 0..1) are dropped."
  1e-6)

(def ^:private ^:const min-blocked
  "Blocked parts of a move shorter than this (in t) are ignored: a touch at a
   corner. Smaller than min-allowed, so a near miss stays cut."
  1e-9)

(defn- finite-number? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- in-rect? [[x0 y0 x1 y1] x y]
  (let [x (double x) y (double y)]
    (and (<= (double x0) x (double x1)) (<= (double y0) y (double y1)))))

(defn inside?
  "Is (x, y) allowed: inside the limit (edges count) and in no blocked area
   (edges count as blocked)?"
  [{:keys [limit blocked]} x y]
  (and (in-rect? (or limit (:limit default-safety)) x y)
       (not-any? #(in-rect? % x y) blocked)))

(defn- clip
  "Liang–Barsky: the part [t0 t1] of p + t·d, t in 0..1, inside the closed
   rectangle, or nil."
  [[x0 y0 x1 y1] px py dx dy]
  (let [px (double px) py (double py) dx (double dx) dy (double dy)]
    (loop [edges [[(- dx) (- px (double x0))]
                  [dx (- (double x1) px)]
                  [(- dy) (- py (double y0))]
                  [dy (- (double y1) py)]]
           t0 0.0
           t1 1.0]
      (if-let [[p q] (first edges)]
        (let [p (double p) q (double q)]
          (cond
            (zero? p) (if (< q (- eps)) nil (recur (rest edges) t0 t1))
            (neg? p) (recur (rest edges) (Math/max t0 (/ q p)) t1)
            :else (recur (rest edges) t0 (Math/min t1 (/ q p)))))
        (when (<= t0 t1) [t0 t1])))))

(defn- subtract
  "The parts of parts (sorted [a b] intervals) outside [b0 b1]."
  [parts b0 b1]
  (into []
        (mapcat (fn [[a b :as part]]
                  (if (or (<= b b0) (>= a b1))
                    [part]
                    (cond-> []
                      (< a b0) (conj [a b0])
                      (< b1 b) (conj [b1 b])))))
        parts))

(defn intervals
  "The parts [[t0 t1] …] of the move p→q (t from 0 to 1) that are allowed:
   the limit clipped with Liang–Barsky, then each blocked area's part taken
   out. Sorted, not overlapping. Allowed parts shorter than 1e-6 are dropped,
   and a blocked part shorter than 1e-9 (a touch at a corner) is ignored. A
   zero-length move (a dwell) is [[0 1]] where it is allowed, else []."
  [{:keys [limit blocked]} p q]
  (let [px (double (p t/X)) py (double (p t/Y))
        dx (- (double (q t/X)) px) dy (- (double (q t/Y)) py)
        limit (or limit (:limit default-safety))]
    (if (and (< (Math/abs dx) eps) (< (Math/abs dy) eps))
      (if (inside? {:limit limit :blocked blocked} (q t/X) (q t/Y)) [[0.0 1.0]] [])
      (if-let [[t0 t1] (clip limit px py dx dy)]
        (->> blocked
             (reduce (fn [parts b]
                       (if-let [[b0 b1] (clip b px py dx dy)]
                         (if (< (- (double b1) (double b0)) min-blocked) parts (subtract parts b0 b1))
                         parts))
                     [[t0 t1]])
             (filterv (fn [[a b]] (>= (- (double b) (double a)) min-allowed))))
        []))))


;; apply-safety


(defn- finite-point? [pt]
  (and (vector? pt) (<= 5 (count pt))
       (finite-number? (pt t/X)) (finite-number? (pt t/Y))
       (finite-number? (pt t/R)) (finite-number? (pt t/G)) (finite-number? (pt t/B))))

(defn- clamp-to [[x0 y0 x1 y1] x y]
  [(Math/max (double x0) (Math/min (double x1) (double x)))
   (Math/max (double y0) (Math/min (double y1) (double y)))])

(defn- dark-at [limit x y]
  (let [[cx cy] (clamp-to limit x y)]
    [cx cy 0.0 0.0 0.0]))

(defn- dark-copy [pt]
  [(pt t/X) (pt t/Y) 0.0 0.0 0.0])

(defn- in-limit-point? [limit pt]
  (in-rect? limit (pt t/X) (pt t/Y)))

(defn- along [p q t]
  (let [t (double t)
        px (double (p t/X)) py (double (p t/Y))]
    [(+ px (* t (- (double (q t/X)) px)))
     (+ py (* t (- (double (q t/Y)) py)))]))

(defn- full? [parts]
  (and (= 1 (count parts))
       (let [[a b] (first parts)] (and (== 0.0 (double a)) (== 1.0 (double b))))))

(defn- clip-frame
  "Steps 1-3 of 03 §4: drop non-finite points, move dark points into the
   limit, and cut every lit move to its allowed parts."
  [{:keys [limit] :as s} frame]
  (loop [points (seq frame)
         p nil
         out (transient [])]
    (if-let [q (first points)]
      (cond
        (not (finite-point? q))
        (recur (next points) p out)

        (t/blanked? q)
        (recur (next points) q
               (conj! out (if (in-limit-point? limit q) q (dark-at limit (q t/X) (q t/Y)))))

        :else
        (let [parts (intervals s (or p q) q)
              colour (subvec q t/R (inc t/B))
              lit-at (fn [tb]
                       (if (== 1.0 (double tb))
                         q
                         (let [[x y] (along (or p q) q tb)
                               [cx cy] (clamp-to limit x y)]
                           (into [cx cy] colour))))]
          (if (full? parts)
            (recur (next points) q (conj! out q))
            (let [out (reduce (fn [out [a b]]
                                (let [out (if (> (double a) 0.0)
                                            (let [[x y] (along (or p q) q a)]
                                              (conj! out (dark-at limit x y)))
                                            out)]
                                  (conj! out (lit-at b))))
                              out
                              parts)
                  ends-early? (or (empty? parts) (< (double (second (peek parts))) 1.0))]
              (recur (next points) q
                     (cond-> out ends-early? (conj! (dark-at limit (q t/X) (q t/Y)))))))))
      (persistent! out))))

(defn- allowed-move? [s a b]
  (full? (intervals s a b)))

(defn- hold-stretch
  "A dark stretch (stretch, after the lit point before it, or nil at the
   frame's start), held edge-dwell samples at both ends when one of its moves
   isn't allowed. The jumps into and out of the frame count as not allowed."
  [s before stretch boundary?]
  (let [moves (partition 2 1 (cond->> stretch before (cons before)))
        held? (or boundary? (some (fn [[a b]] (not (allowed-move? s a b))) moves))]
    (if held?
      (concat (when before (repeat edge-dwell (dark-copy before)))
              stretch
              (repeat edge-dwell (dark-copy (peek stretch))))
      stretch)))

(defn- hold-dark-jumps
  "Step 4 of 03 §4, for zones with blocked areas: the light switches only
   where the beam stands still."
  [s points]
  (if-not (some #(not (t/blanked? %)) points)
    points
    (loop [pts (seq points)
           before nil     ; the last lit point, nil before the first
           stretch []     ; the dark points since it
           out (transient [])]
      (if-let [pt (first pts)]
        (if (t/blanked? pt)
          (recur (next pts) before (conj stretch pt) out)
          (let [out (cond
                      (seq stretch) (reduce conj! out (hold-stretch s before stretch (nil? before)))
                      (nil? before) (reduce conj! out (repeat (inc edge-dwell) (dark-copy pt)))
                      :else out)]
            (recur (next pts) pt [] (conj! out pt))))
        (persistent!
         (if (seq stretch)
           (reduce conj! out (hold-stretch s before stretch true))
           (reduce conj! out (repeat edge-dwell (dark-copy before)))))))))

(defn apply-safety
  "frame inside zone s (03 §4): lit moves cut to their allowed parts, every
   point moved into the limit, non-finite points dropped, and with blocked
   areas the light switched only where the beam stands still. The default
   zone, or a frame that is already wholly inside a zone with no blocked
   areas, comes back as it is (identical?)."
  [s frame]
  (let [{:keys [limit blocked] :as s} (normalize s)]
    (cond
      (and (= [-1.0 -1.0 1.0 1.0] limit) (empty? blocked)) frame

      (and (empty? blocked)
           (every? #(and (finite-point? %) (in-limit-point? limit %)) frame))
      frame

      (empty? blocked) (clip-frame s frame)

      :else (hold-dark-jumps s (clip-frame s frame)))))
