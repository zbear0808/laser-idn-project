(ns fc.types
  "Scratch point and frame types for the phase-6 spike's research. Not app code.
   VP5: a point of five ^double fields that acts as a vector.
   PtView: a point that is a view of 5 doubles at off in a shared double[].
   FlatFrame: a frame as one double[] of 5n, a read-only vector of PtViews.
   proxy-frame: the same over clojure.lang.APersistentVector by proxy."
  (:import [clojure.lang IPersistentVector Util Murmur3 RT ArraySeq MapEntry
            SeqIterator LazilyPersistentVector IFn]))

(set! *warn-on-reflection* true)

(definterface IPoint
  (^double getd [^long k]))

(defn- as-pv ^IPersistentVector [p] (LazilyPersistentVector/create p))

(defn pt-equiv [^IPersistentVector p o]
  (cond
    (identical? p o) true
    (instance? IPersistentVector o)
    (let [^IPersistentVector o o n (.count p)]
      (and (== n (.count o))
           (loop [i 0]
             (cond (== i n) true
                   (Util/equiv (.nth p i) (.nth o i)) (recur (inc i))
                   :else false))))
    (instance? java.util.List o)
    (let [^java.util.List o o n (.count p)]
      (and (== n (.size o))
           (loop [i 0]
             (cond (== i n) true
                   (Util/equiv (.nth p i) (.get o (int i))) (recur (inc i))
                   :else false))))
    (instance? clojure.lang.Sequential o) (Util/equiv (.seq p) (seq o))
    :else false))

(defn pt-equals [^IPersistentVector p o]
  (cond
    (identical? p o) true
    (instance? IPersistentVector o)
    (let [^IPersistentVector o o n (.count p)]
      (and (== n (.count o))
           (loop [i 0]
             (cond (== i n) true
                   (Util/equals (.nth p i) (.nth o i)) (recur (inc i))
                   :else false))))
    (instance? java.util.List o) (.equals ^Object (as-pv p) o)
    :else false))

(defn pt-hashcode ^long [^IPersistentVector p]
  (let [n (.count p)]
    (loop [h (int 1) i 0]
      (if (== i n)
        h
        (recur (unchecked-add-int (unchecked-multiply-int 31 h) (Util/hash (.nth p i))) (inc i))))))

(defn pt-seq [^IPersistentVector p]
  (let [n (.count p) a (object-array n)]
    (dotimes [i n] (aset a i (.nth p i)))
    (ArraySeq/create a)))

(defn pt-reduce [^IPersistentVector p ^IFn f init]
  (let [n (.count p)]
    (loop [acc init i 0]
      (if (== i n)
        acc
        (let [acc (.invoke f acc (.nth p i))]
          (if (reduced? acc) @acc (recur acc (inc i))))))))

(defn pt-kvreduce [^IPersistentVector p ^IFn f init]
  (let [n (.count p)]
    (loop [acc init i 0]
      (if (== i n)
        acc
        (let [acc (.invoke f acc i (.nth p i))]
          (if (reduced? acc) @acc (recur acc (inc i))))))))

(defn- idx? [k] (Util/isInteger k))

(defn- vector-body
  "The interface methods a 5-double point type shares."
  [cons-meta]
  `(~'clojure.lang.Counted
    (~'count [~'_] 5)
    ~'clojure.lang.IPersistentCollection
    (~'cons [~'this ~'o] (.cons (as-pv ~'this) ~'o))
    (~'empty [~'_] (with-meta [] ~cons-meta))
    (~'equiv [~'this ~'o] (pt-equiv ~'this ~'o))
    ~'clojure.lang.Seqable
    (~'seq [~'this] (pt-seq ~'this))
    ~'clojure.lang.ILookup
    (~'valAt [~'this ~'k] (.valAt ~'this ~'k nil))
    (~'valAt [~'this ~'k ~'nf]
     (if (idx? ~'k) (.nth ~'this (RT/intCast ~(with-meta 'k {:tag 'Object})) ~'nf) ~'nf))
    ~'clojure.lang.Associative
    (~'containsKey [~'_ ~'k] (and (idx? ~'k) (<= 0 (RT/intCast ~(with-meta 'k {:tag 'Object})) 4)))
    (~'entryAt [~'this ~'k] (when (.containsKey ~'this ~'k) (MapEntry/create ~'k (.valAt ~'this ~'k))))
    (~'assoc [~'this ~'k ~'v]
     (if (idx? ~'k)
       (.assocN ~'this (RT/intCast ~(with-meta 'k {:tag 'Object})) ~'v)
       (throw (IllegalArgumentException. "Key must be integer"))))
    ~'clojure.lang.IPersistentStack
    (~'peek [~'this] (.nth ~'this 4))
    (~'pop [~'this] (.pop (as-pv ~'this)))
    ~'clojure.lang.Reversible
    (~'rseq [~'this] (.rseq ^clojure.lang.Reversible (as-pv ~'this)))
    ~'clojure.lang.IFn
    (~'invoke [~'this ~'k]
     (if (idx? ~'k)
       (.nth ~'this (RT/intCast ~(with-meta 'k {:tag 'Object})))
       (throw (IllegalArgumentException. "Key must be integer"))))
    (~'applyTo [~'this ~'args] (clojure.lang.AFn/applyToHelper ~'this ~'args))
    ~'clojure.lang.IHashEq
    (~'hasheq [~'this] (Murmur3/hashOrdered ~'this))
    ~'clojure.lang.IReduceInit
    (~'reduce [~'this ~'f ~'init] (pt-reduce ~'this ~'f ~'init))
    ~'clojure.lang.IKVReduce
    (~'kvreduce [~'this ~'f ~'init] (pt-kvreduce ~'this ~'f ~'init))
    ~'clojure.lang.Sequential
    ~'java.util.RandomAccess
    ~'java.util.List
    (~'size [~'_] 5)
    (~'isEmpty [~'_] false)
    (~'get [~'this ~'i] (.nth ~'this ~'i))
    (~'contains [~'this ~'o] (boolean (some (fn [e#] (Util/equiv e# ~'o)) (pt-seq ~'this))))
    (~'indexOf [~'this ~'o] (.indexOf ^java.util.List (as-pv ~'this) ~'o))
    (~'toArray [~'this] (RT/seqToArray (pt-seq ~'this)))
    (~'iterator [~'this] (SeqIterator. (pt-seq ~'this)))
    ~'java.lang.Comparable
    (~'compareTo [~'this ~'o] (.compareTo ^Comparable (as-pv ~'this) ~'o))
    ~'Object
    (~'equals [~'this ~'o] (pt-equals ~'this ~'o))
    (~'hashCode [~'this] (unchecked-int (pt-hashcode ~'this)))
    (~'toString [~'this] (RT/printString ~'this))))

(defmacro ^:private defpoint [name fields getd-body assoc-n meta-field with-meta-expr]
  `(deftype ~name ~fields
     IPoint
     (~'getd [~'_ ~'k] ~getd-body)
     clojure.lang.Indexed
     (~'nth [~'this ~'i] (.getd ~'this ~'i))
     (~'nth [~'this ~'i ~'nf] (if (and (<= 0 ~'i) (< ~'i 5)) (.getd ~'this ~'i) ~'nf))
     clojure.lang.IPersistentVector
     (~'length [~'_] 5)
     (~'assocN [~'this ~'i ~'v] ~assoc-n)
     clojure.lang.IMeta
     (~'meta [~'_] ~meta-field)
     clojure.lang.IObj
     (~'withMeta [~'this ~'m] ~with-meta-expr)
     ~@(vector-body meta-field)))

(defpoint VP5 [^double x ^double y ^double r ^double g ^double b _meta]
  (case k 0 x 1 y 2 r 3 g 4 b (throw (IndexOutOfBoundsException. (str k))))
  (if (and (<= 0 i 4) (instance? Double v))
    (let [v (double v)]
      (case i
        0 (VP5. v y r g b _meta) 1 (VP5. x v r g b _meta) 2 (VP5. x y v g b _meta)
        3 (VP5. x y r v b _meta) (VP5. x y r g v _meta)))
    (.assocN (as-pv this) i v))
  _meta
  (VP5. x y r g b m))

(defpoint PtView [^doubles a ^int off]
  (do (when-not (and (<= 0 k) (< k 5)) (throw (IndexOutOfBoundsException. (str k))))
      (aget a (+ off k)))
  (if (and (<= 0 i 4) (instance? Double v))
    (let [c (java.util.Arrays/copyOfRange a off (+ off 5))]
      (aset c i (double v))
      (PtView. c 0))
    (.assocN (as-pv this) i v))
  nil
  (with-meta (as-pv this) m))

;; A minimal deftype, to count bytes only
(deftype P5 [^double x ^double y ^double r ^double g ^double b])

(defn frame-seq [^IPersistentVector f]
  (let [n (.count f)]
    (when (pos? n)
      (RT/chunkIteratorSeq
       (let [i (int-array 1)]
         (reify java.util.Iterator
           (hasNext [_] (< (aget i 0) n))
           (next [_] (let [j (aget i 0)] (aset i 0 (inc j)) (.nth f j)))))))))

(deftype FlatFrame [^doubles a ^int n _meta]
  clojure.lang.Indexed
  (nth [_ i]
    (if (and (<= 0 i) (< i n)) (PtView. a (* 5 i)) (throw (IndexOutOfBoundsException. (str i)))))
  (nth [this i nf] (if (and (<= 0 i) (< i n)) (.nth this i) nf))
  clojure.lang.Counted
  (count [_] n)
  clojure.lang.IPersistentVector
  (length [_] n)
  (assocN [this i v] (.assocN (as-pv this) i v))
  (cons [this o] (.cons (as-pv this) o))
  (empty [_] [])
  (equiv [this o] (pt-equiv this o))
  (seq [this] (frame-seq this))
  (valAt [this k] (.valAt this k nil))
  (valAt [this k nf] (if (idx? k) (.nth this (RT/intCast ^Object k) nf) nf))
  (containsKey [_ k] (and (idx? k) (< -1 (RT/intCast ^Object k) n)))
  (entryAt [this k] (when (.containsKey this k) (MapEntry/create k (.valAt this k))))
  (assoc [this k v] (.assoc (as-pv this) k v))
  (peek [this] (when (pos? n) (.nth this (dec n))))
  (pop [this] (.pop (as-pv this)))
  (rseq [this] (.rseq ^clojure.lang.Reversible (as-pv this)))
  clojure.lang.IMeta
  (meta [_] _meta)
  clojure.lang.IObj
  (withMeta [_ m] (FlatFrame. a n m))
  clojure.lang.IFn
  (invoke [this k] (.nth this (RT/intCast ^Object k)))
  (applyTo [this args] (clojure.lang.AFn/applyToHelper this args))
  clojure.lang.IHashEq
  (hasheq [this] (Murmur3/hashOrdered this))
  clojure.lang.IReduceInit
  (reduce [_ f init]
    (loop [acc init i 0]
      (if (== i n)
        acc
        (let [acc (.invoke ^IFn f acc (PtView. a (* 5 i)))]
          (if (reduced? acc) @acc (recur acc (inc i)))))))
  clojure.lang.Sequential
  java.util.RandomAccess
  java.util.List
  (size [_] n)
  (isEmpty [_] (zero? n))
  (get [this i] (.nth this i))
  (iterator [this] (.iterator ^java.util.List (as-pv this)))
  (toArray [this] (RT/seqToArray (frame-seq this)))
  Object
  (equals [this o] (pt-equals this o))
  (hashCode [this] (unchecked-int (pt-hashcode this)))
  (toString [this] (RT/printString this)))

(defn proxy-frame
  "A frame over double[] a of n points, by proxy of APersistentVector."
  [^doubles a n]
  (let [n (int n)]
    (proxy [clojure.lang.APersistentVector] []
      (nth
        ([i] (let [i (int i)]
               (if (and (<= 0 i) (< i n)) (PtView. a (* 5 i)) (throw (IndexOutOfBoundsException.)))))
        ([i nf] (let [i (int i)] (if (and (<= 0 i) (< i n)) (PtView. a (* 5 i)) nf))))
      (count [] n)
      (cons [o] (.cons (as-pv this) o))
      (assocN [i v] (.assocN (as-pv this) i v))
      (empty [] [])
      (pop [] (.pop (as-pv this))))))

(def ^clojure.core.ArrayManager double-am (:double @#'clojure.core/ams))

(defmacro vof5
  "A vector-of :double of five, built as vector-of builds four: one Vec and
   its double[5] tail."
  [x y r g b]
  `(let [a# (double-array 5)]
     (aset a# 0 (double ~x)) (aset a# 1 (double ~y)) (aset a# 2 (double ~r))
     (aset a# 3 (double ~g)) (aset a# 4 (double ~b))
     (clojure.core.Vec. double-am (int 5) (int 5) clojure.core/EMPTY-NODE a# nil)))

(defmacro vof-get
  "Coordinate k of a vector-of point of at most 32, primitive: its tail."
  [p k]
  `(aget ~(with-meta `(.-tail ~(with-meta p {:tag 'clojure.core.Vec})) {:tag 'doubles}) ~k))
