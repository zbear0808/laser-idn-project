(ns laser-show.animation.frame
  "A frame's points read and built here alone. A frame is a Frame, n points
   of x y r g b packed in a double array (point i at 5i), made by builder, or
   [] for none; every reader takes a vector of [x y r g b] points too. A Frame
   is no collection of points: no seq, nth or first, never = to a vector.
   Pure: x … b, channel and the predicates allocate nothing."
  (:refer-clojure :exclude [take])
  (:require [laser-show.animation.types :as t])
  (:import [clojure.lang Counted IHashEq IMeta IObj Indexed Murmur3]
           [java.io Writer]
           [java.util Arrays Map]))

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

(defn finite-at?
  "Are x … b of the point at a[at] … a[at+4], a Frame's array, all finite?"
  [^doubles a ^long at]
  (and (Double/isFinite (aget a at))
       (Double/isFinite (aget a (+ at 1)))
       (Double/isFinite (aget a (+ at 2)))
       (Double/isFinite (aget a (+ at 3)))
       (Double/isFinite (aget a (+ at 4)))))

(defn- point-at
  [f ^long i]
  (if (instance? Indexed f) (.nth ^Indexed f (int i)) (nth f i)))

(defn- value
  [p ^long c]
  (cond
    (instance? Indexed p) (.nth ^Indexed p (int c))
    (instance? Map p) (get p c)
    :else (nth p c)))

(defn- value-or-nil
  [p ^long c]
  (cond
    (instance? Indexed p) (.nth ^Indexed p (int c) nil)
    (instance? Map p) (get p c)
    :else (nth p c nil)))

(defn slot
  "Where channel c (t/X … t/B) of point i sits in Frame f's array; throws
   an IndexOutOfBoundsException for an i outside f."
  ^long [^Frame f ^long i ^long c]
  (when-not (and (<= 0 i) (< i (.-n f)))
    (throw (IndexOutOfBoundsException. (str "Point " i " of a frame of " (.-n f)))))
  (+ (* 5 i) c))

(defn- read-channel
  ^double [f ^long i ^long c]
  (if (instance? Frame f)
    (aget ^doubles (.-a ^Frame f) (slot f i c))
    (double (value (point-at f i) c))))

(defn n
  "How many points frame f has."
  ^long [f]
  (if (instance? Frame f) (.-n ^Frame f) (count f)))

(defn any-points?
  "Has frame f a point? nil has none."
  [f]
  (pos? (n f)))

(defn x
  "Point i's x in f, -1 (left) to 1 (right). Throws an IndexOutOfBoundsException
   for an i outside f, and on a vector a ClassCastException or
   NullPointerException where the point has no number."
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

(defn- frame-point
  [^Frame f ^long i]
  (let [^doubles a (.-a f) at (slot f i 0)]
    [(box (aget a at)) (box (aget a (+ at 1))) (box (aget a (+ at 2)))
     (box (aget a (+ at 3))) (box (aget a (+ at 4)))]))

(defn indexed-at
  "Point i of f as an Indexed of x … b as x … b read them, for one lookup: a
   vector's Indexed point itself, else its five channels; on a Frame a new
   [x y r g b]."
  ^Indexed [f ^long i]
  (if (instance? Frame f)
    (frame-point f i)
    (let [p (point-at f i)]
      (if (instance? Indexed p)
        p
        [(value p t/X) (value p t/Y) (value p t/R) (value p t/G) (value p t/B)]))))

(defn read-point!
  "Point i of f into a[0 … 4] as x … b read it, finding the point once:
   for a reader that wants all five. Throws as x does. Returns nil."
  [f ^long i ^doubles a]
  (if (instance? Frame f)
    (System/arraycopy (.-a ^Frame f) (slot f i 0) a 0 5)
    (let [p (point-at f i)]
      (if (instance? Indexed p)
        (let [p ^Indexed p]
          (aset a 0 (double (.nth p (int t/X))))
          (aset a 1 (double (.nth p (int t/Y))))
          (aset a 2 (double (.nth p (int t/R))))
          (aset a 3 (double (.nth p (int t/G))))
          (aset a 4 (double (.nth p (int t/B)))))
        (do (aset a 0 (double (value p t/X)))
            (aset a 1 (double (value p t/Y)))
            (aset a 2 (double (value p t/R)))
            (aset a 3 (double (value p t/G)))
            (aset a 4 (double (value p t/B)))))))
  nil)

(defn channel
  "Channel c (t/X … t/B) of point i in f, read as x … b read it, as a
   drawing reads a point that may be bad: NaN where a vector's point has no
   number there (nil, text, a short point)."
  ^double [f ^long i ^long c]
  (if (instance? Frame f)
    (aget ^doubles (.-a ^Frame f) (slot f i c))
    (let [v (value-or-nil (point-at f i) c)]
      (if (number? v) (double v) Double/NaN))))

(defn blanked-at?
  "Whether point i of f is dark: every colour below 1e-6 by channel, a NaN
   counting as dark."
  [f ^long i]
  (not (or (>= (channel f i t/R) 1e-6)
           (>= (channel f i t/G) 1e-6)
           (>= (channel f i t/B) 1e-6))))

(defn drawn-at?
  "Whether the preview and the rasterizer draw point i of f: finite x, y and
   colour by channel, with a colour at least 1e-6. Stricter than
   (not (blanked-at? f i))."
  [f ^long i]
  (let [r (channel f i t/R) g (channel f i t/G) b (channel f i t/B)]
    (and (Double/isFinite (channel f i t/X)) (Double/isFinite (channel f i t/Y))
         (Double/isFinite r) (Double/isFinite g) (Double/isFinite b)
         (or (>= r 1e-6) (>= g 1e-6) (>= b 1e-6)))))

(defn point
  "Point i of f as an [x y r g b] vector: a new one on a Frame; on a vector
   the point itself when it is one, else its five channels read as x … b
   read them. For the REPL, tests and readers off the per-frame path."
  [f ^long i]
  (if (instance? Frame f)
    (frame-point f i)
    (let [p (point-at f i)]
      (if (vector? p)
        p
        [(double (value p t/X)) (double (value p t/Y))
         (double (value p t/R)) (double (value p t/G)) (double (value p t/B))]))))

(defn ->vectors
  "f as a vector of its points, each as point reads it; [] for none. For the
   REPL, tests and readers off the per-frame path."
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
  (addPoints [this f from to]
    (let [k (- to from)]
      (when (pos? k)
        (if (instance? Frame f)
          (let [^Frame f f
                len (* 5 k)]
            (slot f from 0)
            (slot f (dec to) 0)
            (when (> (+ at len) (alength a))
              (set! a (Arrays/copyOf a (int (max (+ at len) (* 2 (alength a)))))))
            (System/arraycopy (.-a f) (* 5 from) a at len)
            (set! at (+ at len))
            nil)
          (loop [i from]
            (when (< i to)
              (.add this (x f i) (y f i) (r f i) (g f i) (b f i))
              (recur (inc i))))))))
  (build [_]
    (let [out (of-doubles a (quot at 5))]
      (set! a nil)
      (set! at 0)
      out)))

(defn builder
  "A one-thread Builder for about n points (it grows): add stores five doubles
   as given (the caller clamps), addClamped the same with x and y clamped to
   -1..1 (t/clamp-coord), addPoints copies points from … to (exclusive) of a
   frame, build returns the Frame, [] for none, once."
  ^laser_show.animation.frame.Builder [n]
  (->FrameBuilder (double-array (* 5 (max 0 (long n)))) 0))

(defn from-vectors
  "The Frame of points, a seqable of [x y r g b] points whose channels are
   numbers (each read as x … b read it, throwing where one isn't); [] for
   none. For tests, the REPL and a reader of vectors."
  [points]
  (if (instance? Frame points)
    points
    (let [v (vec points)
          cnt (count v)
          ^Builder bld (builder cnt)]
      (.addPoints bld v 0 cnt)
      (.build bld))))

(defn take
  "The first k points of f: f itself when it has no more than k, [] when
   k is 0 or less; a Frame's shares f's array."
  [f ^long k]
  (let [cnt (n f)]
    (cond
      (<= cnt k) f
      (<= k 0) []
      (instance? Frame f) (Frame. (.-a ^Frame f) k nil)
      :else (subvec (vec f) 0 k))))

(defmethod print-method Frame [f ^Writer w]
  (.write w "#frame ")
  (print-method (->vectors f) w))
