(ns laser-show.animation.frame
  "A frame's points read and built here alone, so what a frame is made of
   can change in one namespace. Today a frame is a vector of [x y r g b]
   points (animation.types); a channel is read by .nth on an Indexed point,
   by get on a map, else by nth, as sanitize-frame's check read it. Pure:
   x … b, channel and the predicates allocate nothing."
  (:require [laser-show.animation.types :as t])
  (:import [clojure.lang Indexed]
           [java.util Map]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(definterface Builder
  (^void add [^double x ^double y ^double r ^double g ^double b])
  (build []))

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

(defn n
  "How many points frame f has."
  ^long [f]
  (count f))

(defn x
  "Point i's x in f, -1 (left) to 1 (right). Throws an
   IndexOutOfBoundsException for an i outside f, and a ClassCastException or
   NullPointerException where the point has no number."
  ^double [f ^long i]
  (double (value (point-at f i) t/X)))

(defn y
  "Point i's y in f, -1 (down) to 1 (up); throws as x does."
  ^double [f ^long i]
  (double (value (point-at f i) t/Y)))

(defn r
  "Point i's red in f, 0 to 1; throws as x does."
  ^double [f ^long i]
  (double (value (point-at f i) t/R)))

(defn g
  "Point i's green in f, 0 to 1; throws as x does."
  ^double [f ^long i]
  (double (value (point-at f i) t/G)))

(defn b
  "Point i's blue in f, 0 to 1; throws as x does."
  ^double [f ^long i]
  (double (value (point-at f i) t/B)))

(defn indexed-at
  "Point i of f as an Indexed whose 0 … 4 are x … b as x … b read them: the
   point itself when it is Indexed, else its five channels. For a reader
   that wants all five of a point with one lookup."
  ^Indexed [f ^long i]
  (let [p (point-at f i)]
    (if (instance? Indexed p)
      p
      [(value p t/X) (value p t/Y) (value p t/R) (value p t/G) (value p t/B)])))

(defn read-point!
  "Point i of f into a[0 … 4] as x … b read it, finding the point once:
   for a reader that wants all five. Throws as x does. Returns nil."
  [f ^long i ^doubles a]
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
          (aset a 4 (double (value p t/B)))))
    nil))

(defn channel
  "Channel c (t/X … t/B) of point i in f, read as x … b read it, as a
   drawing reads a point that may be bad: NaN where the point has no number
   there (nil, text, a short point)."
  ^double [f ^long i ^long c]
  (let [v (value-or-nil (point-at f i) c)]
    (if (number? v) (double v) Double/NaN)))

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
  "Point i of f as an [x y r g b] vector: the point itself when it is one,
   else its five channels read as x … b read them. For the REPL, tests and
   readers off the per-frame path."
  [f ^long i]
  (let [p (point-at f i)]
    (if (vector? p)
      p
      [(double (value p t/X)) (double (value p t/Y))
       (double (value p t/R)) (double (value p t/G)) (double (value p t/B))])))

(defn ->vectors
  "f as a vector of its points, each as point reads it; [] for none. For the
   REPL, tests and readers off the per-frame path."
  [f]
  (let [cnt (n f)]
    (loop [i 0 out (transient [])]
      (if (< i cnt)
        (recur (inc i) (conj! out (point f i)))
        (persistent! out)))))

(defn- box
  [^double v]
  (if (or (== v 1.0) (== 0 (Double/doubleToRawLongBits v)))
    (t/unit-box v)
    v))

(deftype VectorBuilder [^:unsynchronized-mutable points]
  Builder
  (add [_ x y r g b]
    (set! points (conj! points [(box x) (box y) (box r) (box g) (box b)])))
  (build [_]
    (let [out (persistent! points)]
      (if (zero? (count out)) [] out))))

(defn builder
  "A Builder for a frame of n points: add stores five doubles as given (the
   caller clamps), build returns the frame, [] for none. Its 0.0 and 1.0 are
   t/unit-box's boxes, so a point is make-point's, bit for bit. One thread."
  ^laser_show.animation.frame.Builder [_n]
  (->VectorBuilder (transient [])))
