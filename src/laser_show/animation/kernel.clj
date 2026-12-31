(ns laser-show.animation.kernel
  "The point kernel: a PointKernel changes the point x y r g b at a[base] …
   a[base+4] of a double array in place, idx its index in the frame. The
   fns and macros here set a point's channels with the one clamp each kind of
   channel gets. No registry: effects and warp share it."
  (:require [laser-show.animation.colors :as colors]
            [laser-show.animation.types :as t]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(definterface PointKernel
  (^void run [^doubles a ^long base ^long idx]))

(defmacro with-doubles
  "Run body with the names of each [names array] pair of bindings bound to
   that double array's slots, from 0: (with-doubles [[x y] io] …)."
  [bindings & body]
  `(let [~@(mapcat (fn [[names array]]
                     (let [a (gensym "a")]
                       (list* (with-meta a {:tag 'doubles}) array
                              (mapcat (fn [i sym] [sym `(aget ~a ~i)]) (range) names))))
                   (partition 2 bindings))]
     ~@body))

(defn ending-in
  "form, a macro's body that is a vector of n forms or a let ending in one,
   with that vector replaced by write's form for them, so it is never made;
   throws for another."
  [form n write]
  (cond
    (and (vector? form) (= n (count form))) (apply write form)
    (and (seq? form) (= 'let (first form))) (concat (butlast form) [(ending-in (last form) n write)])
    :else (throw (IllegalArgumentException. (str "A body here is a vector of " n ", or a let ending in one, not " (pr-str form))))))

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

(defn zero-rgb!
  "Set r, g and b of the point at a[base] to 0.0; nil, as set-xy! is."
  [^doubles a ^long base]
  (aset a (+ base 2) 0.0)
  (aset a (+ base 3) 0.0)
  (aset a (+ base 4) 0.0)
  nil)

(defn scale-rgb!
  "Multiply r, g and b of the point at a[base] by m, clamped as set-rgb!."
  [^doubles a ^long base ^double m]
  (set-rgb! a base
            (* (aget a (+ base 2)) m)
            (* (aget a (+ base 3)) m)
            (* (aget a (+ base 4)) m)))

(defmacro set-hsv!
  "Set r, g and b of the point at a[base] to HSV h s v (colors/hsv-channel),
   clamped as set-rgb!."
  [a base h s v]
  `(let [h# (double ~h) s# (double ~s) v# (double ~v)]
     (set-rgb! ~a ~base
               (colors/hsv-channel h# s# v# 0)
               (colors/hsv-channel h# s# v# 1)
               (colors/hsv-channel h# s# v# 2))))
