(ns scratch.safety-new
  "A scratch prototype of frame-copying phase 3 (not src): today's
   laser-show.animation.safety clip, intervals and inside check on
   primitive locals, with the same contracts. apply-safety is steps 1-2
   (the core and the reduce check; hold-dark-jumps as it is but for its
   allowed check); apply-safety-3 adds step 3 (hold-dark-jumps by index).
   The pin in scratch/safety_pin.clj compares both with today's code."
  (:require [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t])
  (:import [java.util Iterator]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:private ^:const eps 1e-12)
(def ^:private ^:const min-allowed 1e-6)
(def ^:private ^:const min-blocked 1e-9)

;; A zone as doubles: z = [limit x0 y0 x1 y1, then each blocked area's], as
;; given (apply-safety's zone is normalized first; intervals' and inside?'s
;; aren't, as before). The scratch w per call: [px py dx dy | t0 t1 | the
;; parts A: 2(k+1) | B: 2(k+1)], k blocked areas: a move's parts are at
;; most k+1.

(def ^:private ^:const a-at 6)

(defn- zone-doubles ^doubles [limit blocked]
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

(defn- scratch ^doubles [^doubles z]
  (double-array (+ a-at (alength z))))

(defn- in-rect?
  "The closed rectangle z[r..r+3] holds (x, y)."
  [^doubles z ^long r ^double x ^double y]
  (and (<= (aget z r) x) (<= x (aget z (+ r 2)))
       (<= (aget z (+ r 1)) y) (<= y (aget z (+ r 3)))))

(defn- z-inside? [^doubles z ^double x ^double y]
  (and (in-rect? z 0 x y)
       (loop [r 4]
         (cond (>= r (alength z)) true
               (in-rect? z r x y) false
               :else (recur (+ r 4))))))

(defn inside?
  "Is (x, y) allowed: inside the limit (edges count) and in no blocked area
   (edges count as blocked)?"
  [{:keys [limit blocked]} x y]
  (z-inside? (zone-doubles (or limit (:limit safety/default-safety)) blocked) (double x) (double y)))

(defn- clip!
  "Liang–Barsky: the part [t0 t1] (t in 0..1) of the move w[0..3] =
   px py dx dy inside the closed rectangle z[r..r+3], into w[4], w[5]: 1, or
   0 when none. The edges' order and Math/max, Math/min are clip's."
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
  "subtract: the parts at A (n of them) outside (b0 b1), through B and back
   to A: how many now. (Each loop is in return position: a loop bound in a
   let compiles to a closure, a new object per call.)"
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
  "The limit's part at A, each blocked area's part taken out in turn: how
   many parts."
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
  "intervals, into w: the allowed parts of the move p→q, at A as t0 t1
   pairs, sorted, not overlapping: how many."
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
   as safety/intervals."
  [{:keys [limit blocked]} p q]
  (let [z (zone-doubles (or limit (:limit safety/default-safety)) blocked)
        w (scratch z)
        n (parts! z w p q)]
    (loop [i 0 out (transient [])]
      (if (< i n)
        (recur (inc i) (conj! out [(aget w (+ a-at (* 2 i))) (aget w (+ a-at (* 2 i) 1))]))
        (persistent! out)))))

(defn- full? [^doubles w ^long n]
  (and (== n 1) (== 0.0 (aget w a-at)) (== 1.0 (aget w (inc a-at)))))

(defn- finite-number? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- finite-point? [pt]
  (and (vector? pt) (<= 5 (count pt))
       (finite-number? (pt t/X)) (finite-number? (pt t/Y))
       (finite-number? (pt t/R)) (finite-number? (pt t/G)) (finite-number? (pt t/B))))

(defn- dark-at [^doubles z ^double x ^double y]
  [(Math/max (aget z 0) (Math/min (aget z 2) x))
   (Math/max (aget z 1) (Math/min (aget z 3) y))
   0.0 0.0 0.0])

(defn- dark-copy [pt]
  [(pt t/X) (pt t/Y) 0.0 0.0 0.0])

(defn- cut!
  "q's move from p cut to its n parts at A, onto out (03 §4 step 3)."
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
  "As before, a nil or false point ends the frame (if-let over its seq)."
  [^doubles z ^doubles w frame]
  (let [^Iterator it (clojure.lang.RT/iter frame)]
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

;; Step 2's hold-dark-jumps: today's, its allowed check on the core

(defn- hold-stretch [z w before stretch boundary?]
  (let [moves (partition 2 1 (cond->> stretch before (cons before)))
        held? (or boundary? (some (fn [[a b]] (not (allowed-move? z w a b))) moves))]
    (if held?
      (concat (when before (repeat safety/edge-dwell (dark-copy before)))
              stretch
              (repeat safety/edge-dwell (dark-copy (peek stretch))))
      stretch)))

(defn- hold-dark-jumps [z w points]
  (if-not (some #(not (t/blanked? %)) points)
    points
    (loop [pts (seq points)
           before nil
           stretch []
           out (transient [])]
      (if-let [pt (first pts)]
        (if (t/blanked? pt)
          (recur (next pts) before (conj stretch pt) out)
          (let [out (cond
                      (seq stretch) (reduce conj! out (hold-stretch z w before stretch (nil? before)))
                      (nil? before) (reduce conj! out (repeat (inc safety/edge-dwell) (dark-copy pt)))
                      :else out)]
            (recur (next pts) pt [] (conj! out pt))))
        (persistent!
         (if (seq stretch)
           (reduce conj! out (hold-stretch z w before stretch true))
           (reduce conj! out (repeat safety/edge-dwell (dark-copy before)))))))))

;; Step 3's: by index over clip-frame's vector, no seqs

(defn- conj-n! [out ^long k pt]
  (loop [i 0 out out] (if (< i k) (recur (inc i) (conj! out pt)) out)))

(defn- held?
  "Does the dark stretch points[s0..e) after before (lit) hold a move that
   isn't allowed: before → s0, then each next point?"
  [^doubles z ^doubles w points before s0 e]
  (let [s0 (long s0) e (long e)]
  (or (not (allowed-move? z w before (nth points s0)))
      (loop [j (inc s0)]
        (cond (>= j e) false
              (allowed-move? z w (nth points (dec j)) (nth points j)) (recur (inc j))
              :else true)))))

(defn- conj-range! [out points s0 e]
  (let [s0 (long s0) e (long e)]
    (loop [j s0 out out] (if (< j e) (recur (inc j) (conj! out (nth points j))) out))))

(defn- hold-stretch! [z w out points before s0 e boundary?]
  (let [s0 (long s0) e (long e)]
    (if (or boundary? (held? z w points before s0 e))
      (conj-n! (conj-range! (if before (conj-n! out safety/edge-dwell (dark-copy before)) out) points s0 e)
               safety/edge-dwell (dark-copy (nth points (dec e))))
      (conj-range! out points s0 e))))

(defn- hold-dark-jumps-3 [z w points]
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
                          (nil? before) (conj-n! out (inc safety/edge-dwell) (dark-copy pt))
                          :else out)]
                (recur (inc i) pt -1 (conj! out pt)))))
          (persistent!
           (if (>= s0 0)
             (hold-stretch! z w out points before s0 n true)
             (conj-n! out safety/edge-dwell (dark-copy before)))))))))

(defn- wholly-inside? [^doubles z frame]
  (reduce (fn [_ pt]
            (if (and (finite-point? pt) (in-rect? z 0 (double (pt t/X)) (double (pt t/Y))))
              true
              (reduced false)))
          true frame))

(defn- apply-with [hold s frame]
  (let [{:keys [limit blocked]} (safety/normalize s)]
    (if (and (= [-1.0 -1.0 1.0 1.0] limit) (empty? blocked))
      frame
      (let [z (zone-doubles limit blocked)]
        (cond
          (and (empty? blocked) (wholly-inside? z frame)) frame
          (empty? blocked) (clip-frame z (scratch z) frame)
          :else (let [w (scratch z)] (hold z w (clip-frame z w frame))))))))

(defn apply-safety [s frame] (apply-with hold-dark-jumps s frame))
(defn apply-safety-3 [s frame] (apply-with hold-dark-jumps-3 s frame))
