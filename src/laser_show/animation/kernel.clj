(ns laser-show.animation.kernel
  "The point kernel: a PointKernel changes the point x y r g b at a[base] …
   a[base+4] of a double array in place, idx its index in the frame. The
   macros here set a point's channels with the one clamp each kind of
   channel gets. No registry: effects and warp share it."
  (:require [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(definterface PointKernel
  (^void run [^doubles a ^long base ^long idx]))

(def ^:const no-number-bits
  "The bits of the NaN a run puts in a channel whose value isn't a number,
   when it reads that channel leniently."
  0x7ff8dead0000beef)

(defn- no-number?
  [^double v]
  (== (Double/doubleToRawLongBits v) no-number-bits))

(defn not-a-number!
  "Throws the ClassCastException number-read throws. Public for its inline
   expansion."
  []
  (throw (ClassCastException. "A point's channel is not a number")))

(defn number-read
  "Channel value v as a kernel reads it: v, or a ClassCastException when v
   stands for a channel that isn't a number. Expanded inline."
  {:inline (fn [v]
             `(let [v# (double ~v)]
                (when (== (Double/doubleToRawLongBits v#) no-number-bits) (not-a-number!))
                v#))
   :inline-arities #{1}}
  ^double [^double v]
  (when (no-number? v) (not-a-number!))
  v)

(defn value-read
  "Channel value v as a resolver that takes objects gets it: nil when v
   stands for a channel that isn't a number, else v. Public for at's
   expansion."
  [^double v]
  (when-not (no-number? v) v))

(defmacro set-xy!
  "Set x and y of the point at a[base], each as t/bound-xy leaves it; nil,
   so a kernel's void run that ends with it boxes no double."
  [a base x y clamp?]
  `(let [a# ~(with-meta a {:tag 'doubles}) base# (long ~base) clamp?# ~clamp?
         x# (t/bound-xy ~x clamp?#) y# (t/bound-xy ~y clamp?#)]
     (aset a# base# x#)
     (aset a# (unchecked-inc base#) y#)
     nil))

(defmacro set-rgb!
  "Set r, g and b of the point at a[base], each clamped to 0..1
   (t/clamp-unit: NaN and -0.0 kept); nil, as set-xy! is."
  [a base r g b]
  `(let [a# ~(with-meta a {:tag 'doubles}) base# (long ~base)
         r# (t/clamp-unit ~r) g# (t/clamp-unit ~g) b# (t/clamp-unit ~b)]
     (aset a# (unchecked-add base# 2) r#)
     (aset a# (unchecked-add base# 3) g#)
     (aset a# (unchecked-add base# 4) b#)
     nil))

(defmacro dark?
  "t/blanked-rgb? of the point at a[base], read in its order: a channel it
   reaches that isn't a number throws (number-read), as t/blanked? does."
  [a base]
  `(let [a# ~(with-meta a {:tag 'doubles}) base# (long ~base)]
     (t/blanked-rgb? (number-read (aget a# (unchecked-add base# 2)))
                     (number-read (aget a# (unchecked-add base# 3)))
                     (number-read (aget a# (unchecked-add base# 4))))))
