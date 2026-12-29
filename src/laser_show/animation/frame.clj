(ns laser-show.animation.frame
  "A frame's points read and built here alone: a Frame, n points x y r g b in a
   double array (point i at 5i), or [] for none, made by builder, of-doubles,
   from-vectors and take, never written after. No seq or nth; Frames are = by
   their bits, never = to a vector; from-vectors and ->vectors take and give
   [x y r g b] vectors. Pure: x … b, channel and the predicates allocate nothing."
  (:refer-clojure :exclude [take])
  (:require [laser-show.animation.types :as t])
  (:import [clojure.lang Counted IHashEq IMeta IObj Murmur3]
           [java.io Writer]
           [java.util Arrays]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(definterface Builder
  (^void add [^double x ^double y ^double r ^double g ^double b])
  (^void addClamped [^double x ^double y ^double r ^double g ^double b])
  (^void addPoints [f ^long from ^long to])
  (build []))

(defn- bits-hash
  ^long [^doubles a ^long n]
  (let [len (* 5 n)]
    (loop [i 0 h 1]
      (if (< i len)
        (let [v (Double/doubleToLongBits (aget a i))]
          (recur (inc i) (+ (* 31 h) (bit-xor v (unsigned-bit-shift-right v 32)))))
        (long (Murmur3/mixCollHash (unchecked-int h) (unchecked-int n)))))))

(defn- same-bits?
  [^doubles a ^doubles b ^long n]
  (Arrays/equals a 0 (int (* 5 n)) b 0 (int (* 5 n))))

(deftype Frame [^doubles a ^long n meta]
  Counted
  (count [_] (int n))
  IMeta
  (meta [_] meta)
  IObj
  (withMeta [_ m] (Frame. a n m))
  IHashEq
  (hasheq [_] (unchecked-int (bits-hash a n)))
  Object
  (hashCode [_] (unchecked-int (bits-hash a n)))
  (equals [this other]
    (or (identical? this other)
        (and (instance? Frame other)
             (== n (.-n ^Frame other))
             (same-bits? a (.-a ^Frame other) n))))
  (toString [_] (str "Frame of " n " points")))

(defn frame?
  "Is f a Frame?"
  [f]
  (instance? Frame f))

(defn of-doubles
  "The frame of the first n points of a, x y r g b of point i at 5i …
   5i+4: a Frame that owns a from here on, so a is never written again;
   [] when n is 0."
  [^doubles a ^long n]
  (if (zero? n) [] (Frame. a n nil)))

(defmacro dark-at?
  "Is the point at a[at] … a[at+4], a Frame's array, dark: t/blanked-rgb? of
   its colours, read in that order. A macro, so a per-point check costs no
   call."
  [a at]
  `(let [a# ~(with-meta a {:tag 'doubles}) at# (long ~at)]
     (t/blanked-rgb? (aget a# (unchecked-add at# 2)) (aget a# (unchecked-add at# 3)) (aget a# (unchecked-add at# 4)))))

(defmacro do-points
  "Run body for each point index i from from to to (exclusive), with at bound
   to 5i, where the point's x sits in a Frame's array. A primitive long loop."
  [[i at from to] & body]
  `(let [to# (long ~to)]
     (loop [~i (long ~from)]
       (when (< ~i to#)
         (let [~at (* 5 ~i)] ~@body)
         (recur (unchecked-inc ~i))))))

(defn finite-at?
  "Are x … b of the point at a[at] … a[at+4], a Frame's array, all finite?"
  [^doubles a ^long at]
  (and (Double/isFinite (aget a at))
       (Double/isFinite (aget a (+ at 1)))
       (Double/isFinite (aget a (+ at 2)))
       (Double/isFinite (aget a (+ at 3)))
       (Double/isFinite (aget a (+ at 4)))))

(defn- not-a-frame
  ^long [f]
  (throw (IllegalArgumentException.
          (str "A frame is a Frame or [], not a " (.getName (class f)) ": frame/from-vectors makes one of [x y r g b] points"))))

(defn n
  "How many points frame f, a Frame, [] or nil, has; throws an
   IllegalArgumentException for anything else with points."
  ^long [f]
  (if (instance? Frame f)
    (.-n ^Frame f)
    (let [c (count f)]
      (if (zero? c) 0 (not-a-frame f)))))

(defn slot
  "Where channel c (t/X … t/B) of point i sits in frame f's array; throws
   an IndexOutOfBoundsException for an i outside f ([] has no point)."
  ^long [f ^long i ^long c]
  (let [cnt (n f)]
    (when-not (and (<= 0 i) (< i cnt))
      (throw (IndexOutOfBoundsException. (str "Point " i " of a frame of " cnt)))))
  (+ (* 5 i) c))

(defn- read-channel
  ^double [f ^long i ^long c]
  (let [at (slot f i c)]
    (aget ^doubles (.-a ^Frame f) at)))

(defn any-points?
  "Has frame f a point? nil has none."
  [f]
  (pos? (n f)))

(defn x
  "Point i's x in f, -1 (left) to 1 (right). Throws an IndexOutOfBoundsException
   for an i outside f."
  ^double [f ^long i]
  (read-channel f i t/X))

(defn y
  "Point i's y in f, -1 (down) to 1 (up); throws as x does."
  ^double [f ^long i]
  (read-channel f i t/Y))

(defn r
  "Point i's red in f, 0 to 1; throws as x does."
  ^double [f ^long i]
  (read-channel f i t/R))

(defn g
  "Point i's green in f, 0 to 1; throws as x does."
  ^double [f ^long i]
  (read-channel f i t/G))

(defn b
  "Point i's blue in f, 0 to 1; throws as x does."
  ^double [f ^long i]
  (read-channel f i t/B))

(defn- box
  [^double v]
  (if (or (== v 1.0) (== 0 (Double/doubleToRawLongBits v)))
    (t/unit-box v)
    v))

(defn read-point!
  "Point i of f into a[0 … 4] as x … b read it, finding the point once:
   for a reader that wants all five. Throws as x does. Returns nil."
  [f ^long i ^doubles a]
  (let [at (slot f i 0)]
    (System/arraycopy (.-a ^Frame f) at a 0 5))
  nil)

(defn channel
  "Channel c (t/X … t/B) of point i in f; throws as x does."
  ^double [f ^long i ^long c]
  (read-channel f i c))

(defn blanked-at?
  "Whether point i of f is dark: every colour below 1e-6 by channel, a NaN
   counting as dark. Reads every channel, as t/blanked-rgb? explains; throws
   as x does."
  [f ^long i]
  (let [at (slot f i 0)
        ^doubles a (.-a ^Frame f)]
    (dark-at? a at)))

(defmacro drawn?
  "Whether the preview and the rasterizer draw the point x y r g b: all
   finite, with a colour at least 1e-6. A macro, so a per-point check costs
   no call."
  [x y r g b]
  `(let [r# (double ~r) g# (double ~g) b# (double ~b)]
     (and (Double/isFinite ~x) (Double/isFinite ~y)
          (Double/isFinite r#) (Double/isFinite g#) (Double/isFinite b#)
          (or (>= r# 1e-6) (>= g# 1e-6) (>= b# 1e-6)))))

(defn drawn-at?
  "Whether the preview and the rasterizer draw point i of f: drawn? of its
   x y r g b. Stricter than (not (blanked-at? f i))."
  [f ^long i]
  (drawn? (channel f i t/X) (channel f i t/Y) (channel f i t/R) (channel f i t/G) (channel f i t/B)))

(def ^:private no-doubles (double-array 0))

(defn array
  "Frame f's double array, point i's x y r g b at 5i … 5i+4 for i below
   (n f); an empty array for []. Read it, never write it: f owns it."
  ^doubles [f]
  (if (instance? Frame f) (.-a ^Frame f) no-doubles))

(defn point
  "Point i of f as a new [x y r g b] vector, 0.0 and 1.0 boxed as
   t/unit-box shares them; throws as x does."
  [f ^long i]
  (let [at (slot f i 0)
        ^doubles a (.-a ^Frame f)]
    [(box (aget a at)) (box (aget a (+ at 1))) (box (aget a (+ at 2)))
     (box (aget a (+ at 3))) (box (aget a (+ at 4)))]))

(defn ->vectors
  "f as a vector of its points, each as point gives it; [] for none. For
   the REPL, tests and readers off the per-frame path."
  [f]
  (let [cnt (n f)]
    (loop [i 0 out (transient [])]
      (if (< i cnt)
        (recur (inc i) (conj! out (point f i)))
        (persistent! out)))))

(deftype FrameBuilder [^:unsynchronized-mutable ^doubles a ^:unsynchronized-mutable ^long at]
  Builder
  (add [_ x y r g b]
    (when (> (+ at 5) (alength a))
      (set! a (Arrays/copyOf a (int (max (+ at 5) (* 2 (alength a)))))))
    (aset a at x)
    (aset a (+ at 1) y)
    (aset a (+ at 2) r)
    (aset a (+ at 3) g)
    (aset a (+ at 4) b)
    (set! at (+ at 5))
    nil)
  (addClamped [this x y r g b]
    (.add this (t/clamp-coord x) (t/clamp-coord y) r g b))
  (addPoints [_ f from to]
    (let [k (- to from)]
      (when (pos? k)
        (let [len (* 5 k)]
          (slot f from 0)
          (slot f (dec to) 0)
          (when (> (+ at len) (alength a))
            (set! a (Arrays/copyOf a (int (max (+ at len) (* 2 (alength a)))))))
          (System/arraycopy (.-a ^Frame f) (* 5 from) a at len)
          (set! at (+ at len))
          nil))))
  (build [_]
    (let [out (of-doubles a (quot at 5))]
      (set! a nil)
      (set! at 0)
      out)))

(defn builder
  "A one-thread Builder for about n points (it grows): add stores five doubles
   as given, addClamped with x and y clamped (t/clamp-coord), addPoints copies
   points from … to (exclusive) of a Frame, build gives the Frame or [] once."
  ^laser_show.animation.frame.Builder [n]
  (->FrameBuilder (double-array (* 5 (max 0 (long n)))) 0))

(defn from-vectors
  "The Frame of points, [x y r g b] points whose first five values are numbers
   (read with nth and double, throwing where one isn't), or points itself when
   a Frame; [] for none. For tests and the REPL."
  [points]
  (if (instance? Frame points)
    points
    (let [v (vec points)
          cnt (count v)
          ^Builder bld (builder cnt)]
      (dotimes [i cnt]
        (let [p (nth v i)]
          (.add bld (double (nth p 0)) (double (nth p 1)) (double (nth p 2)) (double (nth p 3)) (double (nth p 4)))))
      (.build bld))))

(defn take
  "The first k points of f: f itself when it has no more than k, [] when
   k is 0 or less, else a Frame sharing f's array."
  [f ^long k]
  (let [cnt (n f)]
    (cond
      (<= cnt k) f
      (<= k 0) []
      :else (Frame. (.-a ^Frame f) k nil))))

(defn twin
  "Another Frame over f's array, = to f but not identical? to it, where what
   tells pictures apart by identity must see two; [] for []."
  [f]
  (let [cnt (n f)]
    (if (zero? cnt) [] (Frame. (.-a ^Frame f) cnt nil))))

(defmethod print-method Frame [f ^Writer w]
  (.write w "#frame ")
  (print-method (->vectors f) w))
