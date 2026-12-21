(ns laser-show.animation.kernel-run
  "A run of PointKernels over a Frame in one pass, each changing only the
   channels its :touches declares, r g b read as 0 when no kernel of the run
   reads or writes them: scratch until a point changes, then one copy each
   kernel sweeps. And the clamp kernels a chain ends with."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k])
  (:import [laser_show.animation.frame Frame]
           [laser_show.animation.kernel PointKernel]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def clamp-xy-kernel
  "A PointKernel bounding x and y as t/bound-xy does: a finite coordinate
   clamped to -1..1, one that isn't left as it is."
  (reify PointKernel
    (run [_ a base _]
      (k/set-xy! a base (aget a base) (aget a (inc base)) true))))

(def clamp-rgb-kernel
  "A PointKernel clamping r, g and b to 0..1 (t/clamp-unit), NaN and -0.0
   left as they are."
  (reify PointKernel
    (run [_ a base _]
      (k/set-rgb! a base (aget a (+ base 2)) (aget a (+ base 3)) (aget a (+ base 4))))))

(def ^:private ^:const touch-xy 1)
(def ^:private ^:const touch-rgb 2)

(defn- writes
  ^long [touches]
  (case touches :xy touch-xy (:rgb :rgb-write) touch-rgb 3))

(defn- reads
  ^long [touches]
  (case touches :xy touch-xy :rgb touch-rgb :rgb-write 0 3))

(defn- covers
  ^long [touches]
  (if (= :rgb-write touches) touch-rgb 0))

(defn- plan
  ^long [^long write ^long strict]
  (bit-or write (bit-shift-left strict 2)))

(defn run-plan
  "The plan of stages from … to (exclusive), each {:kernel :touches}: the
   channels the run writes, and those it reads strictly, for run-kernels."
  ^long [stages ^long from ^long to]
  (loop [i from write 0 strict 0 covered 0]
    (if (< i to)
      (let [t (:touches (nth stages i))]
        (recur (inc i)
               (bit-or write (writes t))
               (bit-or strict (bit-and (reads t) (bit-not covered)))
               (bit-or covered (covers t))))
      (plan write strict))))

(defn- same-point?
  [^doubles s ^doubles in ^long base]
  (and (== (Double/doubleToRawLongBits (aget s 0)) (Double/doubleToRawLongBits (aget in base)))
       (== (Double/doubleToRawLongBits (aget s 1)) (Double/doubleToRawLongBits (aget in (+ base 1))))
       (== (Double/doubleToRawLongBits (aget s 2)) (Double/doubleToRawLongBits (aget in (+ base 2))))
       (== (Double/doubleToRawLongBits (aget s 3)) (Double/doubleToRawLongBits (aget in (+ base 3))))
       (== (Double/doubleToRawLongBits (aget s 4)) (Double/doubleToRawLongBits (aget in (+ base 4))))))

(defn- sweep!
  [^doubles a ^long from ^long n ^PointKernel kernel]
  (loop [i from base (* 5 from)]
    (when (< i n)
      (.run kernel a base i)
      (recur (inc i) (+ base 5)))))

(defn- keep-unwritten!
  [^doubles a ^doubles in ^long from ^long write]
  (loop [base (* 5 from)]
    (when (< base (alength a))
      (when (zero? (bit-and write touch-xy))
        (aset a base (aget in base))
        (aset a (+ base 1) (aget in (+ base 1))))
      (when (zero? (bit-and write touch-rgb))
        (aset a (+ base 2) (aget in (+ base 2)))
        (aset a (+ base 3) (aget in (+ base 3)))
        (aset a (+ base 4) (aget in (+ base 4))))
      (recur (+ base 5)))))

(defn- zero-rgb!
  [^doubles a ^long from]
  (loop [base (* 5 from)]
    (when (< base (alength a))
      (aset a (+ base 2) 0.0)
      (aset a (+ base 3) 0.0)
      (aset a (+ base 4) 0.0)
      (recur (+ base 5)))))

(defn- run-frame-kernels
  [^Frame f ^objects kernels ^long plan]
  (let [n (.-n f)
        ^doubles in (.-a f)
        m (alength kernels)
        s (double-array 5)
        wxy (bit-and plan touch-xy)
        wrgb (bit-and plan touch-rgb)
        rgb-read (bit-or wrgb (bit-and (bit-shift-right plan 2) touch-rgb))]
    (loop [i 0]
      (if (< i n)
        (let [base (* 5 i)]
          (System/arraycopy in base s 0 5)
          (when (zero? rgb-read) (zero-rgb! s 0))
          (dotimes [k m]
            (.run ^PointKernel (aget kernels k) s 0 i))
          (when (zero? wxy) (aset s 0 (aget in base)) (aset s 1 (aget in (+ base 1))))
          (when (zero? wrgb) (System/arraycopy in (+ base 2) s 2 3))
          (if (same-point? s in base)
            (recur (inc i))
            (let [len (* 5 n)
                  a (double-array len)]
              (System/arraycopy in 0 a 0 len)
              (System/arraycopy s 0 a base 5)
              (when (zero? rgb-read) (zero-rgb! a (inc i)))
              (dotimes [k m]
                (sweep! a (inc i) n (aget kernels k)))
              (keep-unwritten! a in (inc i) (bit-or wxy wrgb))
              (frame/of-doubles a n))))
        f))))

(defn run-kernels
  "frame, a Frame or [], through kernels, a run planned by run-plan: a
   Frame, or frame itself when no point changed."
  [frame ^objects kernels ^long plan]
  (if (frame/any-points? frame)
    (run-frame-kernels frame kernels plan)
    frame))

(defn run-kernel
  "frame through one PointKernel touching touches (:xy :rgb :all); frame
   itself when no point changed. For a frame-op's kernel half."
  [frame kernel touches]
  (run-kernels frame (object-array [kernel]) (plan (writes touches) (reads touches))))
