(ns laser-show.common.util)

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn fmod
  "Primitive double modulo - avoids boxing unlike clojure.core/mod.
   Returns the remainder of a/b in the range [0, b) for positive b.
   Semantically equivalent to clojure.core/mod for positive numbers."
  ^double [^double a ^double b]
  (- a (* b (Math/floor (/ a b)))))

(defn mod-double
  "clojure.core/mod on doubles, without boxing either: the same remainder
   (Numbers/remainder, which throws for NaN and the infinities, as mod does)
   and the same sign rule, so the same bits. fmod is faster but rounds
   otherwise."
  ^double [^double num ^double div]
  (let [m (rem num div)]
    (if (or (zero? m) (= (pos? num) (pos? div)))
      m
      (+ m div))))

(defn clamp
  "Clamps numeric values (inclusive).
  If either boundary is nil, it will be ignored.
  If `x` is nil, the `default` value is returned."
  ([x low]
   (clamp x low nil nil))
  ([x low high]
   (clamp x low high nil))
  ([x low high default]
   (cond
     (nil? x) default
     (and low  (< (double x) (double low))) low
     (and high (> (double x) (double high))) high
     :else x)))

(defn filter-indexed
  ([pred]
   (keep-indexed
    (fn [i x] (when (pred i x) x))))
  ([pred coll]
   (keep-indexed
    (fn [i x] (when (pred i x) x))
    coll)))

(defn remove-indexed
  ([pred]
   (filter-indexed (complement pred)))
  ([pred coll]
   (filter-indexed (complement pred) coll)))

(defn filterv-indexed
  [pred coll]
  (into [] (filter-indexed pred) coll))

(defn removev-indexed
  [pred coll]
  (into [] (remove-indexed pred) coll))

(defn keepv-indexed
  [pred coll]
  (into [] (keep-indexed pred) coll))

(defn mapv-indexed
  [f coll]
  (into [] (map-indexed f) coll))

(defn keepv
  [f coll]
  (into [] (keep f) coll))

(defn removev
  [pred coll]
  (into [] (remove pred) coll))

(defn mapcatv
  [f coll]
  (into [] (mapcat f) coll))

(defn consv
  [x coll]
  (into [x] coll))

(defn concatv
  [& colls]
  (into [] cat colls))

(defn filter-keys
  "Takes a map `m` and returns a new map containing only the key-value pairs
  for which `f` returns logical true for the key."
  [m f]
  (when m
    (persistent!
     (reduce-kv
      (fn [m k v]
        (if (f k) m (dissoc! m k)))
      (transient m)
      m))))


(defn filter-vals
  "Takes a map `m` and returns a new map containing only the key-value pairs
  for which `f` returns logical true for the value."
  [m f]
  (when m
    (persistent!
     (reduce-kv
      (fn [m k v]
        (if (f v) m (dissoc! m k)))
      (transient m)
      m))))

(defn remove-keys
  "Takes a map `m` and returns a new map containing only the key-value pairs
  for which `f` returns logical false for the key."
  [m f]
  (filter-keys (complement f) m))

(defn remove-vals
  "Takes a map `m` and returns a new map containing only the key-value pairs
  for which `f` returns logical false for the value."
  [m f]
  (filter-vals (complement f) m))


(defn map-into
  "Returns a new collection consisting of `init` with a pair `[(kf x) (vf x)]`
  added for each element `x` in `xs`. If `init` is unspecified, it will default
  to an empty map. If `vf` is unspecified, it will default to `identity`."
  ([key-fn coll] (map-into key-fn identity coll))
  ([key-fn val-fn coll] (map-into {} key-fn val-fn coll))
  ([init key-fn val-fn coll] (into init (map (juxt key-fn val-fn)) coll)))


(defmacro ->map [& symbols]
  "ex > (->map a b c)
   => {:a a, :b b, :c c}"
  (map-into keyword symbols)
  #_(zipmap (map keyword symbols) symbols))



(defmacro ->map&
  "ex > (->map& a b :c 42 :d d-value)
   => {:a a, :b b, :c 42, :d d-value}"
  [& args]
  (let [syms (take-while symbol? args)
        kvs  (drop-while symbol? args)
        entries (concat
                 (mapcat (fn [s] [(keyword s) s]) syms)
                 kvs)]
    (apply hash-map entries)))



(defn assoc-some
  "Associates one or more key-value pairs to the given map as long as
  value is non-nil."
  [m & kvs]
  (when-not (even? (count kvs))
    (throw (ex-info "assoc-some expects an even number of kv pairs" {})))
  (into (or m {})
        (comp
         (map vec)
         (filter (comp some? second)))
        (partition 2 kvs)))

(defn merge-in
  "Merges a value into a nested map structure at the given path.
   If no existing value is found at the path, `default` is used as the base
   for the merge."
  [m path value & [default]]
  (let [existing (get-in m path default)
        merged (merge existing value)]
    (assoc-in m path merged)))

(defn- find-chunk-idx
  ^long [pred ^clojure.lang.Indexed chunk]
  (let [n (.count chunk)]
    (loop [idx 0]
      (if (< idx n)
        (if (pred (.nth chunk idx))
          idx
          (recur (unchecked-inc idx)))
        -1))))


(defn seek
  "Equivalent to `(first (filter pred coll))` but eager and faster"
  [pred coll]
  (if (chunked-seq? coll)
    (loop [coll coll]
      (when coll
        (let [chunk (chunk-first coll)
              idx (find-chunk-idx pred chunk)]
          (if (>= idx 0)
            (.nth chunk idx) 
            (recur (chunk-next coll))))))
    (loop [coll (seq coll)]
      (when coll
        (let [x (first coll)]
          (if (pred x)
            x
            (recur (next coll))))))))


(defn exception->map 
  [^Throwable e]
  {:message (.getMessage e)
   :class (-> e .getClass .getName)
   :cause (when-let [cause (.getCause e)]
            (exception->map cause))
   :stacktrace (mapv str (.getStackTrace e))})


(defn sliding
  "Transducer that returns a sliding window of size n with step.
   Similar to partition but as a transducer for better composition.
   Avoids intermediate allocations when composed with other transducers."
  ([^long n]
   (sliding n 1))
  ([^long n ^long step]
   (fn [rf]
     (let [a (java.util.ArrayDeque. n)]
       (fn
         ([] (rf))
         ([result] (rf result))
         ([result input]
          (.add a input)
          (if (= n (.size a))
            (let [v (vec (.toArray a))]
              (dotimes [_ step] (.removeFirst a))
              (rf result v))
            result)))))))


(defn cell-label
  "A grid cell's name, as the grid's row letters and column numbers read:
   \"A1\" for [0 0], \"D8\" for col 7, row 3. A nil col or row counts as 0."
  [col row]
  (str (char (+ 65 (long (or row 0)))) (inc (long (or col 0)))))

(set! *warn-on-reflection* false)
(set! *unchecked-math* false)
