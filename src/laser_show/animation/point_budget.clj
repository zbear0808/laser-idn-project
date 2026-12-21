(ns laser-show.animation.point-budget
  "Lengthening a frame to the points a buffered driver asked for:
   the frame repeated whole, so it adds no
   position or colour and keeps the content's draw speed. Pure."
  (:require [laser-show.animation.frame :as frame])
  (:import [laser_show.animation.frame Frame]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn- repeat-packed
  [^Frame f ^long k]
  (let [n (.-n f)
        len (* 5 n)
        a (double-array (* k len))]
    (dotimes [i k]
      (System/arraycopy (.-a f) 0 a (* i len) len))
    (frame/of-doubles a (* k n))))

(defn fill
  "frame repeated whole k ≥ 1 times: the fewest copies with at least budget
   points, but no more copies than fit in cap. A nil budget or cap is none;
   an empty frame stays empty, and a frame over cap is left as it is. A
   Frame's copies are a Frame."
  [frame budget cap]
  (let [n (frame/n frame)]
    (if (or (zero? n) (nil? budget) (<= (long budget) n))
      frame
      (let [wanted (quot (+ (long budget) (dec n)) n)
            k (if cap (min wanted (quot (long cap) n)) wanted)]
        (cond
          (<= k 1) frame
          (instance? Frame frame) (repeat-packed frame k)
          :else (into [] (comp (take k) cat) (repeat frame)))))))
