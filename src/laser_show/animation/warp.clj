(ns laser-show.animation.warp
  "The maths of projection geometry, pure, over -1..1: Lens's fitted radial
   map and subdivide, which adds points along long lit lines so that a warp
   bends them. No registry: effects and routing share it."
  (:require [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn lens-xy
  "[x' y'] = [x y] · f(r²) / max(f(1), f(2)), f(s) = 1 + k·s: a pincushion
   pre-warp for k > 0 (the corners stay), a barrel one for k < 0 (the edge
   midpoints stay). The divisor keeps the field inside -1..1."
  [^double k ^double x ^double y]
  (let [f (+ 1.0 (* k (+ (* x x) (* y y))))
        s (/ f (Math/max (+ 1.0 k) (+ 1.0 (* 2.0 k))))]
    [(* x s) (* y s)]))

(def ^:const max-step
  "The longest gap a warp leaves between two points of a lit line."
  0.1)

(def ^:private ^:const max-segments
  64)

(defn- finite-xy?
  [pt]
  (and (Double/isFinite (t/channel pt t/X)) (Double/isFinite (t/channel pt t/Y))))

(defn subdivide
  "A transducer over points: before each lit point more than step from the
   point before it, evenly spaced points from that one, in the lit point's
   colour, so no gap is wider than step. A blanked point, the first, and a
   point either side of a non-finite one get none. It holds one point."
  [step]
  (let [step (double step)]
    (fn [rf]
      (let [prev (volatile! nil)]
        (fn
          ([] (rf))
          ([result] (rf result))
          ([result pt]
           (let [p @prev]
             (vreset! prev pt)
             (if (and p (not (t/blanked? pt)) (finite-xy? p) (finite-xy? pt))
               (let [ax (double (p t/X)) ay (double (p t/Y))
                     dx (- (double (pt t/X)) ax) dy (- (double (pt t/Y)) ay)
                     n (Math/min max-segments (long (Math/ceil (/ (Math/hypot dx dy) step))))]
                 (loop [i 1 acc result]
                   (cond
                     (reduced? acc) acc
                     (< i n) (let [f (/ (double i) (double n))]
                               (recur (inc i) (rf acc [(+ ax (* f dx)) (+ ay (* f dy)) (pt t/R) (pt t/G) (pt t/B)])))
                     :else (rf acc pt))))
               (rf result pt)))))))))
