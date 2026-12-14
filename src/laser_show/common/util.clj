(ns laser-show.common.util
  (:require [clojure.string :as str])
  (:import [java.io File]
           [java.nio.file AccessDeniedException FileAlreadyExistsException FileSystemException NoSuchFileException]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(defn fmod
  "Primitive double modulo - avoids boxing unlike clojure.core/mod.
   Returns the remainder of a/b in the range [0, b) for positive b.
   Semantically equivalent to clojure.core/mod for positive numbers."
  ^double [^double a ^double b]
  (- a (* b (Math/floor (/ a b)))))

(defn mod-double
  "clojure.core/mod on doubles without boxing: the same remainder, sign rule
   and bits (throws for NaN and infinities, as mod does)."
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
      (fn [m k _]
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
  (filter-keys m (complement f)))

(defn remove-vals
  "Takes a map `m` and returns a new map containing only the key-value pairs
  for which `f` returns logical false for the value."
  [m f]
  (filter-vals m (complement f)))

(defn map-into
  "Returns a new collection consisting of `init` with a pair `[(kf x) (vf x)]`
  added for each element `x` in `xs`. If `init` is unspecified, it will default
  to an empty map. If `vf` is unspecified, it will default to `identity`."
  ([key-fn coll] (map-into key-fn identity coll))
  ([key-fn val-fn coll] (map-into {} key-fn val-fn coll))
  ([init key-fn val-fn coll] (into init (map (juxt key-fn val-fn)) coll)))

(defmacro ->map
  "ex > (->map a b c)
   => {:a a, :b b, :c c}"
  [& symbols]
  (map-into keyword symbols))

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
  value is non-nil. A nil m counts as {}."
  [m & kvs]
  (when-not (even? (count kvs))
    (throw (ex-info "assoc-some expects an even number of kv pairs" {})))
  (loop [m (if (nil? m) {} m)
         kvs kvs]
    (if kvs
      (let [v (second kvs)]
        (recur (if (some? v) (assoc m (first kvs) v) m) (nnext kvs)))
      m)))

(defn maps-or-nil?
  "Is xs nil, or a sequential collection of maps? What a saved list of
   items, tracks or effects must be."
  [xs]
  (or (nil? xs) (and (sequential? xs) (every? map? xs))))

(defn seek
  "Equivalent to `(first (filter pred coll))` but eager and faster: a reduce,
   so a vector, a map or a range is walked without a seq."
  [pred coll]
  (reduce (fn [_ x] (when (pred x) (reduced x))) nil coll))

(defn index-where
  "The index of the first x in coll for which (pred x) is truthy, or nil.
   Eager; a vector is walked by index."
  [pred coll]
  (if (instance? clojure.lang.Indexed coll)
    (let [v ^clojure.lang.Indexed coll
          n (.count ^clojure.lang.Counted coll)]
      (loop [i 0]
        (when (< i n)
          (if (pred (.nth v i)) i (recur (unchecked-inc i))))))
    (loop [s (seq coll)
           i 0]
      (when s
        (if (pred (first s)) i (recur (next s) (unchecked-inc i)))))))

(defn insert-at
  "The vector v with x at index i, the elements from i on one further along;
   i is clamped to 0..(count v), so past the end appends. A plain vector,
   not a subvec view that would keep v alive."
  [v i x]
  (let [n (count v)
        i (max 0 (min (long i) n))]
    (-> (into [] (subvec v 0 i)) (conj x) (into (subvec v i)))))

(defn remove-at
  "The vector v without the element at index i, which must be in range."
  [v i]
  (let [i (long i)]
    (into (into [] (subvec v 0 i)) (subvec v (unchecked-inc i)))))

(defn and-list
  "xs (strings) joined for a sentence: \"a\", \"a and b\", \"a, b and c\";
   \"\" for none."
  [xs]
  (let [xs (vec xs)]
    (case (count xs)
      0 ""
      1 (str (nth xs 0))
      (str (str/join ", " (pop xs)) " and " (peek xs)))))

(defn mapv-same
  "mapv f over v, but v itself when f changes no element."
  [f v]
  (if (empty? v)
    v
    (let [v' (mapv f v)]
      (if (every? true? (map identical? v v')) v v'))))

(defn update-same
  "update m k f when m has k, keeping m when f returns the identical value;
   m as it is when it isn't a map or vector (file data can be anything)."
  [m k f]
  (if (and (associative? m) (contains? m k))
    (let [old (get m k)
          new (f old)]
      (if (identical? old new) m (assoc m k new)))
    m))

(defn update-vals-same
  "m with f on each value, m itself when nothing changes; m as it is when
   it isn't a map (file data can be anything)."
  [m f]
  (if (map? m)
    (reduce-kv (fn [acc k v]
                 (let [v' (f v)]
                   (if (identical? v v') acc (assoc acc k v'))))
               m m)
    m))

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

(defn error-text
  "What a notice says of throwable t: its message, else its class's simple
   name (\"NoSuchFileException\")."
  [t]
  (or (not-empty (ex-message t)) (.getSimpleName (class t))))

(defn file-error-text
  "What a notice says of throwable t from writing or reading a file, naming
   it file-name (the one the user knows, not a staging file's): \"no
   permission to write friday.zip\", \"rig.edn doesn't exist\", \"A.zip is
   in the way\" (a file where a folder goes), a file system's reason, else
   error-text."
  [^Throwable t file-name]
  (cond
    (instance? AccessDeniedException t) (str "no permission to write " file-name)
    (instance? NoSuchFileException t) (str file-name " doesn't exist")
    (instance? FileAlreadyExistsException t) (str (.getName (File. (str (.getFile ^FileSystemException t)))) " is in the way")
    (and (instance? FileSystemException t) (.getReason ^FileSystemException t)) (.getReason ^FileSystemException t)
    :else (error-text t)))

(defn cell-label
  "A grid cell's name, as the grid's row letters and column numbers read:
   \"A1\" for [0 0], \"D8\" for col 7, row 3. A nil col or row counts as 0."
  [col row]
  (str (char (+ 65 (long (or row 0)))) (inc (long (or col 0)))))

(defn cell-name
  "What a grid cell is called: its name when it has one, else its
   cell-label (\"A1\")."
  [name col row]
  (or (not-empty name) (cell-label col row)))
