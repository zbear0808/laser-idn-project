(ns laser-show.animation.kernel-run
  "A run of PointKernels over a frame in one pass, each changing only the
   channels its :touches declares, r g b read as 0 when no kernel of the run
   reads or writes them: on a Frame, scratch until a point changes, then one
   copy each kernel sweeps; on a vector, scratch a point. And the clamp
   kernels a chain ends with."
  (:require [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.types :as t])
  (:import [clojure.lang AFn IFn Indexed ITransientCollection PersistentVector]
           [java.util.function Supplier]
           [laser_show.animation.frame Frame]
           [laser_show.animation.kernel PointKernel]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def clamp-xy-kernel
  "A PointKernel bounding x and y as t/clamp-point-xy does: a finite
   coordinate clamped to -1..1, one that isn't left as it is."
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

(defn- value-at
  [pt ^long i]
  (try
    (cond
      (instance? Indexed pt) (.nth ^Indexed pt (int i) nil)
      (instance? IFn pt) (.invoke ^IFn pt i)
      :else (nth pt i nil))
    (catch Exception _ nil)))

(defn- strict
  ^double [pt ^long i]
  (if (instance? Indexed pt)
    (double (.nth ^Indexed pt (int i)))
    (double (.invoke ^IFn pt i))))

(defn- lenient
  ^double [pt ^long i]
  (let [v (value-at pt i)]
    (if (instance? Number v) (.doubleValue ^Number v) (Double/longBitsToDouble k/no-number-bits))))

(defn- read-point!
  [pt ^doubles a ^long plan]
  (let [strict-bits (bit-shift-right plan 2)]
    (if (zero? (bit-and strict-bits touch-xy))
      (do (aset a 0 (lenient pt 0)) (aset a 1 (lenient pt 1)))
      (do (aset a 0 (strict pt 0)) (aset a 1 (strict pt 1))))
    (cond
      (not (zero? (bit-and strict-bits touch-rgb)))
      (do (aset a 2 (strict pt 2)) (aset a 3 (strict pt 3)) (aset a 4 (strict pt 4)))
      (not (zero? (bit-and plan touch-rgb)))
      (do (aset a 2 (lenient pt 2)) (aset a 3 (lenient pt 3)) (aset a 4 (lenient pt 4)))
      :else
      (do (aset a 2 0.0) (aset a 3 0.0) (aset a 4 0.0)))
    nil))

(defn- box
  [^double v]
  (if (or (== v 1.0) (== 0 (Double/doubleToRawLongBits v))) (t/unit-box v) v))

(defn- same-bits?
  [^doubles a ^doubles in ^long i]
  (== (Double/doubleToRawLongBits (aget a i)) (Double/doubleToRawLongBits (aget in i))))

(defn- channel-out
  [pt ^doubles a ^doubles in ^long i]
  (if (same-bits? a in i) (value-at pt i) (box (aget a i))))

(defn- written
  [pt ^doubles a ^doubles in ^long touch]
  (let [xy? (not (zero? (bit-and touch touch-xy)))
        rgb? (not (zero? (bit-and touch touch-rgb)))]
    (if (and (or (not xy?) (and (same-bits? a in 0) (same-bits? a in 1)))
             (or (not rgb?) (and (same-bits? a in 2) (same-bits? a in 3) (same-bits? a in 4))))
      pt
      [(if xy? (channel-out pt a in 0) (value-at pt 0))
       (if xy? (channel-out pt a in 1) (value-at pt 1))
       (if rgb? (channel-out pt a in 2) (value-at pt 2))
       (if rgb? (channel-out pt a in 3) (value-at pt 3))
       (if rgb? (channel-out pt a in 4) (value-at pt 4))])))

(defn- changed-from
  [frame ^long i q]
  (let [^ITransientCollection out (reduce conj! (transient []) (subvec frame 0 i))]
    (.conj out q)))

(defn- odd-read
  ^double [v strict]
  (if (zero? (long strict))
    (if (instance? Number v) (.doubleValue ^Number v) (Double/longBitsToDouble k/no-number-bits))
    (.doubleValue ^Number v)))

(defmacro ^:private read-channel
  [arr i strict]
  `(let [v# (aget ~arr ~i)]
     (if (instance? Double v#) (.doubleValue ^Double v#) (odd-read v# ~strict))))

(defmacro ^:private same?
  [a i v]
  `(== (Double/doubleToRawLongBits (aget ~a ~i)) (Double/doubleToRawLongBits ~v)))

(defmacro ^:private boxed
  [v]
  `(let [v# ~v]
     (if (or (== v# 1.0) (== 0 (Double/doubleToRawLongBits v#))) (t/unit-box v#) (Double/valueOf v#))))

(defmacro ^:private out-channel
  [arr a i v write]
  `(if (or (zero? ~write) (same? ~a ~i ~v)) (aget ~arr ~i) (boxed (aget ~a ~i))))

(defmacro ^:private run-all!
  [kernels m a i]
  `(loop [k# 0]
     (when (< k# ~m)
       (.run ^PointKernel (aget ~kernels k#) ~a 0 ~i)
       (recur (unchecked-inc k#)))))

(defmacro ^:private run-hoisted!
  [k0 k1 k2 kernels m a i]
  `(do (.run ~k0 ~a 0 ~i)
       (when (> ~m 1)
         (.run ~k1 ~a 0 ~i)
         (when (> ~m 2)
           (.run ~k2 ~a 0 ~i)
           (when (> ~m 3)
             (loop [k# 3]
               (when (< k# ~m)
                 (.run ^PointKernel (aget ~kernels k#) ~a 0 ~i)
                 (recur (unchecked-inc k#)))))))))

(defn- other-point
  [pt ^objects kernels plan i]
  (let [m (alength kernels) i (long i) a (double-array 5) in (double-array 5)]
    (read-point! pt a (long plan))
    (System/arraycopy a 0 in 0 5)
    (run-all! kernels m a i)
    (written pt a in (long plan))))

(definterface ^:private Run
  (start [frame ^"[Ljava.lang.Object;" kernels ^long plan])
  (finish [])
  (^boolean idle []))

(deftype KernelRun [^:unsynchronized-mutable frame
                    ^:unsynchronized-mutable ^"[Ljava.lang.Object;" kernels
                    ^:unsynchronized-mutable ^PointKernel k0
                    ^:unsynchronized-mutable ^PointKernel k1
                    ^:unsynchronized-mutable ^PointKernel k2
                    ^:unsynchronized-mutable ^long m
                    ^:unsynchronized-mutable ^long plan
                    ^:unsynchronized-mutable ^long wxy
                    ^:unsynchronized-mutable ^long wrgb
                    ^:unsynchronized-mutable ^long sxy
                    ^:unsynchronized-mutable ^long srgb
                    ^:unsynchronized-mutable ^long rgb-read
                    ^:unsynchronized-mutable ^long i
                    ^:unsynchronized-mutable busy
                    ^"[D" a]
  Run
  (start [this f ks p]
    (set! frame f)
    (set! kernels ks)
    (set! m (long (alength ks)))
    (set! k0 (aget ks 0))
    (set! k1 (when (> m 1) (aget ks 1)))
    (set! k2 (when (> m 2) (aget ks 2)))
    (set! plan p)
    (set! wxy (bit-and p touch-xy))
    (set! wrgb (bit-and p touch-rgb))
    (set! sxy (bit-and (bit-shift-right p 2) touch-xy))
    (set! srgb (bit-and (bit-shift-right p 2) touch-rgb))
    (set! rgb-read (bit-or wrgb srgb))
    (set! i 0)
    (set! busy true)
    this)
  (idle [_]
    (nil? busy))
  (finish [this]
    (set! frame nil)
    (set! kernels nil)
    (set! k0 nil)
    (set! k1 nil)
    (set! k2 nil)
    (set! busy nil)
    this)
  IFn
  (invoke [_ out pt]
    (let [idx i
          q (if (and (instance? PersistentVector pt) (== 5 (.count ^PersistentVector pt)))
              (let [^objects p (.arrayFor ^PersistentVector pt 0)
                    x (read-channel p 0 sxy)
                    y (read-channel p 1 sxy)
                    rgb? (zero? rgb-read)
                    r (if rgb? 0.0 (read-channel p 2 srgb))
                    g (if rgb? 0.0 (read-channel p 3 srgb))
                    b (if rgb? 0.0 (read-channel p 4 srgb))]
                (aset a 0 x) (aset a 1 y) (aset a 2 r) (aset a 3 g) (aset a 4 b)
                (run-hoisted! k0 k1 k2 kernels m a idx)
                (if (and (or (zero? wxy) (and (same? a 0 x) (same? a 1 y)))
                         (or (zero? wrgb) (and (same? a 2 r) (same? a 3 g) (same? a 4 b))))
                  pt
                  [(out-channel p a 0 x wxy) (out-channel p a 1 y wxy)
                   (out-channel p a 2 r wrgb) (out-channel p a 3 g wrgb) (out-channel p a 4 b wrgb)]))
              (other-point pt kernels plan idx))]
      (set! i (unchecked-inc idx))
      (if (nil? out)
        (if (identical? q pt) nil (changed-from frame idx q))
        (.conj ^ITransientCollection out q))))
  (applyTo [this args]
    (AFn/applyToHelper this args)))

(def ^:private ^ThreadLocal runs
  (ThreadLocal/withInitial
   (reify Supplier
     (get [_] (KernelRun. nil nil nil nil nil 0 0 0 0 0 0 0 0 nil (double-array 5))))))

(defn- run-vector-kernels
  [frame ^objects kernels ^long plan]
  (let [^KernelRun held (.get runs)
        ^KernelRun run (if (.idle held) held (KernelRun. nil nil nil nil nil 0 0 0 0 0 0 0 0 nil (double-array 5)))]
    (try
      (.start run frame kernels plan)
      (let [out (reduce run nil frame)]
        (if (nil? out) frame (persistent! out)))
      (finally (.finish run)))))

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
  [^doubles a ^long from ^long n]
  (loop [base (* 5 from)]
    (when (< base (* 5 n))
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
          (when (zero? rgb-read) (zero-rgb! s 0 1))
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
              (when (zero? rgb-read) (zero-rgb! a (inc i) n))
              (dotimes [k m]
                (sweep! a (inc i) n (aget kernels k)))
              (keep-unwritten! a in (inc i) (bit-or wxy wrgb))
              (frame/of-doubles a n))))
        f))))

(defn run-kernels
  "frame through kernels, a run planned by run-plan: a Frame for a Frame,
   frame itself when no point changed."
  [frame ^objects kernels ^long plan]
  (if (instance? Frame frame)
    (run-frame-kernels frame kernels plan)
    (run-vector-kernels frame kernels plan)))

(defn run-kernel
  "frame through one PointKernel touching touches (:xy :rgb :all); frame
   itself when no point changed. For a frame-op's kernel half."
  [frame kernel touches]
  (run-kernels frame (object-array [kernel]) (plan (writes touches) (reads touches))))
