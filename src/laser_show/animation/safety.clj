(ns laser-show.animation.safety
  "Safety zones: where a projector's light may go. Pure frame-to-frame
   functions, no state (plans/2026-11-19-zones/03-phase-z1-safety.md §4).

   A zone is {:limit [x0 y0 x1 y1] :blocked [[x0 y0 x1 y1] …]} in the
   projector's output coordinates (-1..1, after its calibration effects):
   light stays inside the limit and out of every blocked area. The limit's
   edges count as inside; a blocked area's edges count as blocked.

   apply-safety runs last on every frame a projector sends: a lit move that
   leaves the limit or enters a blocked area is cut at the edge, and the part
   outside stays dark; every point, dark or lit, is moved into the limit; and
   with blocked areas, around each dark jump that crosses anything not
   allowed the light switches only while the beam stands still (edge-dwell).
   The default zone changes nothing: the frame comes back identical?."
  (:require [laser-show.animation.types :as t])
  (:import [clojure.lang RT]
           [java.util Iterator]))


(def default-safety
  "The zone that changes nothing: the whole range, nothing blocked."
  {:limit [-1.0 -1.0 1.0 1.0] :blocked []})

(def ^:const edge-dwell
  "How many dark samples hold the beam still at each end of a dark jump that
   crosses something not allowed. 1 in v1; the hardware check sets the real
   value."
  1)

(def ^:private ^:const eps 1e-12)

(def ^:private ^:const min-allowed
  "Allowed parts of a move shorter than this (in t, 0..1) are dropped."
  1e-6)

(def ^:private ^:const min-blocked
  "Blocked parts of a move shorter than this (in t) are ignored: a touch at a
   corner. Smaller than min-allowed, so a near miss stays cut."
  1e-9)


;; normalize


(defn- bad [message data]
  (throw (ex-info message (assoc data ::unreadable true))))

(defn- finite-number? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- clamp1 ^double [^double v]
  (Math/max -1.0 (Math/min 1.0 v)))

(defn- rect
  "A rectangle as four doubles, corners ordered, clamped to -1..1. Throws for
   anything that isn't four finite numbers."
  [r what]
  (when-not (and (sequential? r) (= 4 (count r)) (every? finite-number? r))
    (bad (str "A safety " what " needs four numbers: " (pr-str r)) {:rect r}))
  (let [[a b c d] r
        a (double a) b (double b) c (double c) d (double d)]
    [(clamp1 (Math/min a c)) (clamp1 (Math/min b d)) (clamp1 (Math/max a c)) (clamp1 (Math/max b d))]))

(defn normalize
  "A zone in its stored form: the defaults filled in, every number a double,
   each rectangle's corners ordered and clamped to -1..1. It never makes the
   allowed area larger: nothing is grown, moved or dropped. Malformed data
   (a missing corner, a non-number, a NaN, a limit with no width or height)
   throws, so the safety stage fails closed."
  [s]
  (cond
    (nil? s) default-safety
    (not (map? s)) (bad "A safety zone must be a map" {:zone s})
    :else
    (let [limit (if (contains? s :limit) (rect (:limit s) "limit") (:limit default-safety))
          [x0 y0 x1 y1] limit
          blocked (:blocked s [])]
      (when-not (and (> x1 x0) (> y1 y0))
        (bad "A safety limit needs a width and a height" {:limit limit}))
      (when-not (sequential? blocked)
        (bad "Blocked areas must be a list of rectangles" {:blocked blocked}))
      {:limit limit
       :blocked (mapv #(rect % "blocked area") blocked)})))

(defn identity?
  "The whole range and nothing blocked: apply-safety changes nothing."
  [s]
  (let [{:keys [limit blocked]} (normalize s)]
    (and (= [-1.0 -1.0 1.0 1.0] limit) (empty? blocked))))


;; Geometry


;; A zone's rectangles as one double[] a call: z = [the limit's x0 y0 x1 y1,
;; then each blocked area's]. apply-safety's zone is normalized first;
;; intervals' and inside?'s are taken as given. The scratch w a call, for
;; one move at a time: [px py dx dy | t0 t1 | parts A: 2(k+1) | parts B:
;; 2(k+1)], k blocked areas, as a move's allowed parts are at most k+1.
;; Nothing a lit point passes through is boxed or put in a vector, so the
;; stage allocates for the points it makes only.

(def ^:private ^:const a-at 6)

(defn- zone-doubles
  "limit then blocked's rectangles in a double[] (z, above). blocked must be
   a list of rectangles, and each rectangle four numbers: anything else
   throws here."
  ^doubles [limit blocked]
  (let [bs (vec blocked)
        z (double-array (* 4 (inc (count bs))))
        put! (fn [^long at r]
               (aset z at (double (nth r 0 nil)))
               (aset z (+ at 1) (double (nth r 1 nil)))
               (aset z (+ at 2) (double (nth r 2 nil)))
               (aset z (+ at 3) (double (nth r 3 nil))))]
    (put! 0 limit)
    (dotimes [i (count bs)] (put! (* 4 (inc i)) (bs i)))
    z))

(defn- scratch
  "A move's scratch (w, above) for zone z."
  ^doubles [^doubles z]
  (double-array (+ a-at (alength z))))

(defn- in-rect?
  "Does the closed rectangle z[r..r+3] hold (x, y)?"
  [^doubles z ^long r ^double x ^double y]
  (and (<= (aget z r) x) (<= x (aget z (+ r 2)))
       (<= (aget z (+ r 1)) y) (<= y (aget z (+ r 3)))))

(defn- z-inside?
  "Is (x, y) inside z's limit and in none of its blocked areas?"
  [^doubles z ^double x ^double y]
  (and (in-rect? z 0 x y)
       (loop [r 4]
         (cond (>= r (alength z)) true
               (in-rect? z r x y) false
               :else (recur (+ r 4))))))

(defn inside?
  "Is (x, y) allowed: inside the limit (edges count) and in no blocked area
   (edges count as blocked)?"
  [{:keys [limit blocked]} x y]
  (z-inside? (zone-doubles (or limit (:limit default-safety)) blocked) (double x) (double y)))

(defn- clip!
  "Liang–Barsky: the part [t0 t1] (t in 0..1) of the move w[0..3] = px py
   dx dy inside the closed rectangle z[r..r+3], into w[4] and w[5]: 1, or 0
   when there is none. The edges are taken left, right, bottom, top, each t
   by Math/max or Math/min, so the parts are the same bits as ever."
  ^long [^doubles z ^long r ^doubles w]
  (let [px (aget w 0) py (aget w 1) dx (aget w 2) dy (aget w 3)]
    (loop [e 0 t0 0.0 t1 1.0]
      (if (== e 4)
        (if (<= t0 t1) (do (aset w 4 t0) (aset w 5 t1) 1) 0)
        (let [p (if (== e 0) (- dx) (if (== e 1) dx (if (== e 2) (- dy) dy)))
              q (if (== e 0) (- px (aget z r))
                    (if (== e 1) (- (aget z (+ r 2)) px)
                        (if (== e 2) (- py (aget z (+ r 1))) (- (aget z (+ r 3)) py))))]
          (cond
            (zero? p) (if (< q (- eps)) 0 (recur (inc e) t0 t1))
            (neg? p) (recur (inc e) (Math/max t0 (/ q p)) t1)
            :else (recur (inc e) t0 (Math/min t1 (/ q p)))))))))

(defn- subtract!
  "The n parts at A without (b0 b1), written through B and back to A: how
   many there are now. Each loop is in return position: one bound in a let
   compiles to a closure, an object a call."
  ^long [^doubles w ^long n ^double b0 ^double b1]
  (let [b-at (+ a-at (quot (- (alength w) a-at) 2))]
    (loop [i 0 o 0]
      (if (< i n)
        (let [a (aget w (+ a-at (* 2 i)))
              b (aget w (+ a-at (* 2 i) 1))]
          (if (or (<= b b0) (>= a b1))
            (do (aset w (+ b-at (* 2 o)) a) (aset w (+ b-at (* 2 o) 1) b) (recur (inc i) (inc o)))
            (let [o (if (< a b0)
                      (do (aset w (+ b-at (* 2 o)) a) (aset w (+ b-at (* 2 o) 1) b0) (inc o))
                      o)
                  o (if (< b1 b)
                      (do (aset w (+ b-at (* 2 o)) b1) (aset w (+ b-at (* 2 o) 1) b) (inc o))
                      o)]
              (recur (inc i) o))))
        (do (System/arraycopy w b-at w a-at (* 2 o))
            o)))))

(defn- cut-blocked!
  "The limit's part, at A, with each blocked area's part taken out in turn,
   but one shorter than min-blocked (a touch at a corner): how many parts."
  ^long [^doubles z ^doubles w]
  (loop [r 4 n 1]
    (if (< r (alength z))
      (recur (+ r 4)
             (if (and (== 1 (clip! z r w))
                      (not (< (- (aget w 5) (aget w 4)) min-blocked)))
               (subtract! w n (aget w 4) (aget w 5))
               n))
      n)))

(defn- drop-short!
  "The n parts at A without those shorter than min-allowed: how many."
  ^long [^doubles w ^long n]
  (loop [i 0 o 0]
    (if (< i n)
      (let [a (aget w (+ a-at (* 2 i)))
            b (aget w (+ a-at (* 2 i) 1))]
        (if (>= (- b a) min-allowed)
          (do (aset w (+ a-at (* 2 o)) a) (aset w (+ a-at (* 2 o) 1) b) (recur (inc i) (inc o)))
          (recur (inc i) o)))
      o)))

(defn- parts!
  "intervals of the move p→q in z, into w: its allowed parts at A as t0 t1
   pairs, sorted, not overlapping. How many."
  ^long [^doubles z ^doubles w p q]
  (let [px (double (p t/X)) py (double (p t/Y))
        qx (double (q t/X)) qy (double (q t/Y))
        dx (- qx px) dy (- qy py)]
    (if (and (< (Math/abs dx) eps) (< (Math/abs dy) eps))
      (if (z-inside? z qx qy)
        (do (aset w a-at 0.0) (aset w (inc a-at) 1.0) 1)
        0)
      (do (aset w 0 px) (aset w 1 py) (aset w 2 dx) (aset w 3 dy)
          (if (zero? (clip! z 0 w))
            0
            (do (aset w a-at (aget w 4))
                (aset w (inc a-at) (aget w 5))
                (drop-short! w (cut-blocked! z w))))))))

(defn intervals
  "The parts [[t0 t1] …] of the move p→q (t from 0 to 1) that are allowed:
   the limit clipped with Liang–Barsky, then each blocked area's part taken
   out. Sorted, not overlapping. Allowed parts shorter than 1e-6 are dropped,
   and a blocked part shorter than 1e-9 (a touch at a corner) is ignored. A
   zero-length move (a dwell) is [[0 1]] where it is allowed, else []. The
   zone's rectangles must be a list of four numbers each, or it throws."
  [{:keys [limit blocked]} p q]
  (let [z (zone-doubles (or limit (:limit default-safety)) blocked)
        w (scratch z)
        n (parts! z w p q)]
    (loop [i 0 out (transient [])]
      (if (< i n)
        (recur (inc i) (conj! out [(aget w (+ a-at (* 2 i))) (aget w (+ a-at (* 2 i) 1))]))
        (persistent! out)))))


;; apply-safety


(defn- full?
  "Are w's n parts the whole move, [0 1]?"
  [^doubles w ^long n]
  (and (== n 1) (== 0.0 (aget w a-at)) (== 1.0 (aget w (inc a-at)))))

(defn- finite-point? [pt]
  (and (vector? pt) (<= 5 (count pt))
       (finite-number? (pt t/X)) (finite-number? (pt t/Y))
       (finite-number? (pt t/R)) (finite-number? (pt t/G)) (finite-number? (pt t/B))))

(defn- dark-at
  "A dark point at (x, y) moved into z's limit."
  [^doubles z ^double x ^double y]
  [(Math/max (aget z 0) (Math/min (aget z 2) x))
   (Math/max (aget z 1) (Math/min (aget z 3) y))
   0.0 0.0 0.0])

(defn- dark-copy [pt]
  [(pt t/X) (pt t/Y) 0.0 0.0 0.0])

(defn- cut!
  "q's move from p cut to its n allowed parts in w onto out: a dark point
   where each part starts after p, the part's end lit (q itself when it is
   q), and a dark point at q when the last part ends before it."
  [^doubles z ^doubles w out p q n]
  (let [n (long n)
        px (double (p t/X)) py (double (p t/Y))
        qx (double (q t/X)) qy (double (q t/Y))]
    (loop [i 0 out out]
      (if (< i n)
        (let [a (aget w (+ a-at (* 2 i)))
              b (aget w (+ a-at (* 2 i) 1))
              out (if (> a 0.0)
                    (conj! out (dark-at z (+ px (* a (- qx px))) (+ py (* a (- qy py)))))
                    out)]
          (recur (inc i)
                 (conj! out (if (== 1.0 b)
                              q
                              [(Math/max (aget z 0) (Math/min (aget z 2) (+ px (* b (- qx px)))))
                               (Math/max (aget z 1) (Math/min (aget z 3) (+ py (* b (- qy py)))))
                               (q t/R) (q t/G) (q t/B)]))))
        (if (or (zero? n) (< (aget w (+ a-at (* 2 (dec n)) 1)) 1.0))
          (conj! out (dark-at z qx qy))
          out)))))

(defn- clip-frame
  "Steps 1-3 of 03 §4: drop non-finite points, move dark points into the
   limit, and cut every lit move to its allowed parts. A nil or false point
   ends the frame, as it always has."
  [^doubles z ^doubles w frame]
  (let [^Iterator it (RT/iter frame)]
    (loop [p nil out (transient [])]
      (if-let [q (when (.hasNext it) (.next it))]
        (cond
          (not (finite-point? q)) (recur p out)

          (t/blanked? q)
          (let [qx (double (q t/X)) qy (double (q t/Y))]
            (recur q (conj! out (if (in-rect? z 0 qx qy) q (dark-at z qx qy)))))

          :else
          (let [from (or p q)
                n (parts! z w from q)]
            (recur q (if (full? w n) (conj! out q) (cut! z w out from q n)))))
        (persistent! out)))))

(defn- allowed-move? [^doubles z ^doubles w a b]
  (full? w (parts! z w a b)))

(defn- conj-n!
  "out with pt added k times."
  [out ^long k pt]
  (loop [i 0 out out] (if (< i k) (recur (inc i) (conj! out pt)) out)))

(defn- conj-range!
  "out with points[s0..e) added."
  [out points ^long s0 ^long e]
  (loop [j s0 out out] (if (< j e) (recur (inc j) (conj! out (nth points j))) out)))

(defn- held?
  "Does the dark stretch points[s0..e) after before (lit) hold a move that
   isn't allowed: before to s0, then each point to the next?"
  [^doubles z ^doubles w points before s0 e]
  (let [s0 (long s0) e (long e)]
    (or (not (allowed-move? z w before (nth points s0)))
        (loop [j (inc s0)]
          (cond (>= j e) false
                (allowed-move? z w (nth points (dec j)) (nth points j)) (recur (inc j))
                :else true)))))

(defn- hold-stretch!
  "The dark stretch points[s0..e) onto out, after the lit point before it
   (nil at the frame's start), held edge-dwell samples at both ends when
   one of its moves isn't allowed. The jumps into and out of the frame
   count as not allowed (boundary?)."
  [z w out points before s0 e boundary?]
  (let [s0 (long s0) e (long e)]
    (if (or boundary? (held? z w points before s0 e))
      (conj-n! (conj-range! (if before (conj-n! out edge-dwell (dark-copy before)) out) points s0 e)
               edge-dwell (dark-copy (nth points (dec e))))
      (conj-range! out points s0 e))))

(defn- hold-dark-jumps
  "Step 4 of 03 §4, for zones with blocked areas: the light switches only
   where the beam stands still. By index over clip-frame's vector, a dark
   stretch as where it starts."
  [z w points]
  (if-not (reduce (fn [_ pt] (if (t/blanked? pt) false (reduced true))) false points)
    points
    (let [n (count points)]
      (loop [i 0 before nil s0 -1 out (transient [])]
        (if (< i n)
          (let [pt (nth points i)]
            (if (t/blanked? pt)
              (recur (inc i) before (if (neg? s0) i s0) out)
              (let [out (cond
                          (>= s0 0) (hold-stretch! z w out points before s0 i (nil? before))
                          (nil? before) (conj-n! out (inc edge-dwell) (dark-copy pt))
                          :else out)]
                (recur (inc i) pt -1 (conj! out pt)))))
          (persistent!
           (if (>= s0 0)
             (hold-stretch! z w out points before s0 n true)
             (conj-n! out edge-dwell (dark-copy before)))))))))

(defn- wholly-inside?
  "Is every point of frame five finite numbers inside z's limit? Through
   its iterator, no seq a point; a frame that has neither iterator nor seq
   throws, as every? did."
  [^doubles z frame]
  (let [^Iterator it (RT/iter frame)]
    (loop []
      (if (.hasNext it)
        (let [pt (.next it)]
          (if (and (finite-point? pt) (in-rect? z 0 (double (pt t/X)) (double (pt t/Y))))
            (recur)
            false))
        true))))

(defn apply-safety
  "frame inside zone s (03 §4): lit moves cut to their allowed parts, every
   point moved into the limit, non-finite points dropped, and with blocked
   areas the light switched only where the beam stands still. The default
   zone, or a frame that is already wholly inside a zone with no blocked
   areas, comes back as it is (identical?)."
  [s frame]
  (let [{:keys [limit blocked]} (normalize s)]
    (if (and (= [-1.0 -1.0 1.0 1.0] limit) (empty? blocked))
      frame
      (let [z (zone-doubles limit blocked)]
        (cond
          (and (empty? blocked) (wholly-inside? z frame)) frame
          (empty? blocked) (clip-frame z (scratch z) frame)
          :else (let [w (scratch z)] (hold-dark-jumps z w (clip-frame z w frame))))))))


;; Editing


(defn- contains-rect? [[ox0 oy0 ox1 oy1] [ix0 iy0 ix1 iy1]]
  (let [e 1e-9]
    (and (<= (- ox0 e) ix0) (<= (- oy0 e) iy0) (<= ix1 (+ ox1 e)) (<= iy1 (+ oy1 e)))))

(defn- intersection [[ax0 ay0 ax1 ay1] [bx0 by0 bx1 by1]]
  (let [x0 (max ax0 bx0) y0 (max ay0 by0) x1 (min ax1 bx1) y1 (min ay1 by1)]
    (when (and (> (- x1 x0) 1e-9) (> (- y1 y0) 1e-9))
      [x0 y0 x1 y1])))

(defn- readable [s]
  (try (normalize s) (catch clojure.lang.ExceptionInfo _ nil)))

(defn widens?
  "May new let light somewhere old doesn't? True when new's limit pokes out
   of old's, or the part of an old blocked area that lies inside new's limit
   isn't inside one of new's blocked areas. Both are normalized first, with
   1e-9 for rounding; a zone that can't be read allows nothing. Sound (it
   never says no to a change that lets light somewhere new) and conservative
   (one blocked area split in two counts as widening)."
  [old new]
  (let [o (readable old)
        n (readable new)]
    (cond
      (nil? n) false
      (nil? o) true
      :else (boolean
             (or (not (contains-rect? (:limit o) (:limit n)))
                 (some (fn [b]
                         (when-let [part (intersection b (:limit n))]
                           (not-any? #(contains-rect? % part) (:blocked n))))
                       (:blocked o)))))))

(defn mirror-x
  "The zone mirrored left to right: each rectangle [x0 y0 x1 y1] becomes
   [-x1 y0 -x0 y1]."
  [s]
  (let [flip (fn [[x0 y0 x1 y1]] [(- x1) y0 (- x0) y1])]
    (-> (normalize s)
        (update :limit flip)
        (update :blocked #(mapv flip %)))))
