(ns laser-show.animation.frame-array-test
  "A Frame's array is read in the listed namespaces alone, and written in
   none: a stage that changes a frame builds a new one. Files are read,
   never loaded."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]])
  (:import [clojure.lang LineNumberingPushbackReader LispReader$Resolver]
           [java.io File StringReader]))

(def ^:private fa-readers
  '#{laser-show.animation.effects.shape
     laser-show.animation.fit-guard
     laser-show.animation.frame
     laser-show.animation.frames
     laser-show.animation.kernel-run
     laser-show.animation.point-budget
     laser-show.animation.safety
     laser-show.animation.warp
     laser-show.idn.frame-rules
     laser-show.idn.stream
     laser-show.routing.compose})

(def ^:private fa-resolver
  (proxy [LispReader$Resolver] []
    (currentNS [] 'frame-array-check)
    (resolveClass [sym] sym)
    (resolveAlias [sym] sym)
    (resolveVar [sym] sym)))

(defn- fa-read-all [^String s]
  (binding [*read-eval* false
            *reader-resolver* fa-resolver
            *default-data-reader-fn* (fn [tag v] (list 'tagged tag v))]
    (let [rdr (LineNumberingPushbackReader. (StringReader. s))
          eof (Object.)]
      (loop [acc []]
        (let [form (read {:eof eof :read-cond :preserve} rdr)]
          (if (identical? eof form) acc (recur (conj acc form))))))))

(defn- fa-field? [x]
  (and (seq? x) (= '.-a (first x))))

(defn- fa-read? [x]
  (or (fa-field? x) (= '(quote .-a) x)))

(defn- fa-bound [top]
  (into #{}
        (comp (filter vector?)
              (mapcat #(partition 2 %))
              (keep (fn [[sym v]] (when (and (symbol? sym) (fa-field? v)) (symbol (name sym))))))
        (tree-seq coll? seq top)))

(def ^:private fa-write-arg
  '{aset 1 clojure.core/aset 1 aset-double 1 clojure.core/aset-double 1
    System/arraycopy 3 java.lang.System/arraycopy 3
    Arrays/fill 1 java.util.Arrays/fill 1 .run 2})

(defn- fa-writes [top]
  (let [bound (fa-bound top)]
    (for [x (tree-seq coll? seq top)
          :when (seq? x)
          :let [arg (get fa-write-arg (first x))]
          :when arg
          :let [target (nth (vec x) arg nil)]
          :when (or (fa-field? target) (and (symbol? target) (contains? bound (symbol (name target)))))]
      (binding [*print-meta* false] (pr-str x)))))

(defn- fa-files []
  (->> (file-seq (io/file "src/laser_show"))
       (filter #(.isFile ^File %))
       (map #(str/replace (.getPath ^File %) File/separator "/"))
       (filter #(str/ends-with? % ".clj"))
       sort))

(defn- fa-ns [forms]
  (some (fn [f] (when (and (seq? f) (= 'ns (first f))) (second f))) forms))

(defn- fa-scan []
  (for [path (fa-files)
        :let [forms (fa-read-all (slurp path))]]
    {:path path
     :ns (fa-ns forms)
     :reads? (boolean (some fa-read? (mapcat #(tree-seq coll? seq %) forms)))
     :writes (vec (mapcat fa-writes forms))}))

(deftest only-the-listed-namespaces-read-a-frames-array-test
  (let [scan (fa-scan)]
    (is (= fa-readers (into #{} (comp (filter :reads?) (map :ns)) scan))
        "a new reader of (.-a frame) goes on the list; one that stopped reading comes off")
    (testing "no namespace writes into a Frame's array"
      (doseq [{:keys [path writes]} scan
              w writes]
        (is (nil? w) path)))))

(deftest the-write-check-sees-a-write-test
  (let [top (first (fa-read-all "(defn f [fr] (let [^doubles a (.-a fr) b (double-array 5)] (aset b 0 1.0) (aset a 0 1.0) (System/arraycopy b 0 (.-a fr) 0 5) (.run k a 0 0)))"))]
    (is (= 3 (count (fa-writes top))) "aset into the array, a copy into it and a kernel run over it; not the new array")))
