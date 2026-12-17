(ns laser-show.or-defaults-test
  "AGENTS.md's defaults rule in the pure dirs: no new `:or` in a destructuring
   map, and no new `(or (:k m) <literal>)`. Today's sites are in
   test-resources/or-default-baseline.edn, which only shrinks: the test fails
   on a site it doesn't list and on one it lists that is gone. Files are read,
   never loaded."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]])
  (:import [clojure.lang LineNumberingPushbackReader LispReader$Resolver]
           [java.io File StringReader]))

(def ^:private od-baseline-file "test-resources/or-default-baseline.edn")

(def ^:private od-dirs
  ["src/laser_show/animation" "src/laser_show/routing" "src/laser_show/timeline" "src/laser_show/vibes"])

(def ^:private od-resolver
  (proxy [LispReader$Resolver] []
    (currentNS [] 'or-defaults-check)
    (resolveClass [sym] sym)
    (resolveAlias [sym] sym)
    (resolveVar [sym] sym)))

(defn- od-read-all [^String s]
  (binding [*read-eval* false
            *reader-resolver* od-resolver
            *default-data-reader-fn* (fn [tag v] (list 'tagged tag v))]
    (let [rdr (LineNumberingPushbackReader. (StringReader. s))
          eof (Object.)]
      (loop [acc []]
        (let [form (read {:eof eof :read-cond :preserve} rdr)]
          (if (identical? eof form) acc (recur (conj acc form))))))))

(defn- od-literal? [x]
  (or (number? x) (string? x) (keyword? x) (boolean? x) (char? x)
      (and (coll? x) (not (seq? x)) (every? od-literal? (if (map? x) (mapcat identity x) x)))))

(defn- od-lookup? [x]
  (and (seq? x)
       (or (and (keyword? (first x)) (= 2 (count x)))
           (and (contains? #{'get 'get-in} (first x)) (= 3 (count x))))))

(defn- od-lookup-default? [x]
  (and (seq? x) (= 'or (first x)) (>= (count x) 3)
       (od-literal? (last x))
       (boolean (some od-lookup? (butlast (rest x))))))

(defn- od-destructuring-or? [x]
  (and (map? x) (map? (get x :or))))

(defn- od-text [x]
  (binding [*print-meta* false *print-namespace-maps* false]
    (pr-str x)))

(defn- od-owner [form]
  (let [[head nm] (when (seq? form) form)]
    (str (if (symbol? nm) nm head))))

(defn- od-sites
  [s]
  (for [top (od-read-all s)
        x (tree-seq coll? seq top)
        site (cond (od-destructuring-or? x) (map (fn [e] {:or (conj {} e)}) (:or x))
                   (od-lookup-default? x) [x])]
    [(od-owner top) (od-text site)]))

(defn- od-files []
  (->> od-dirs
       (mapcat #(file-seq (io/file %)))
       (filter #(.isFile ^File %))
       (map #(str/replace (.getPath ^File %) File/separator "/"))
       (filter #(str/ends-with? % ".clj"))
       sort))

(defn- od-found []
  (into {} (keep (fn [path] (when-let [sites (seq (od-sites (slurp path)))] [path (vec (sort sites))])))
        (od-files)))

(defn- od-baseline []
  (edn/read-string (slurp od-baseline-file)))

(defn- od-minus [a b]
  (let [fb (frequencies b)]
    (reduce-kv (fn [out site n] (into out (repeat (max 0 (- (long n) (long (get fb site 0)))) site)))
               []
               (frequencies a))))

(deftest the-check-finds-each-kind
  (testing "a destructuring default, in a defn's or a let's binding"
    (is (= [["f" "{:or {b 1}}"]] (od-sites "(defn f [{:keys [b] :or {b 1}}] b)\n")))
    (is (= [["g" "{:or {b 1}}"]] (od-sites "(defn g [m] (let [{:keys [b] :or {b 1}} m] b))\n")))
    (is (= [["g" "{:or {a 0}}"] ["g" "{:or {b 1}}"]] (sort (od-sites "(defn g [{:keys [a b] :or {b 1 a 0}}] b)\n")))
        "one site a defaulted key, so dropping one shrinks the list by one"))
  (testing "a lookup defaulted to a literal: a number, a keyword, an empty or literal collection"
    (is (= [["h" "(or (:k m) 0.0)"]] (od-sites "(defn h [m] (or (:k m) 0.0))\n")))
    (is (= [["h" "(or (get m :k) :none)"]] (od-sites "(defn h [m] (or (get m :k) :none))\n")))
    (is (= [["h" "(or (get-in m [:a :b]) {})"]] (od-sites "(defn h [m] (or (get-in m [:a :b]) {}))\n")))
    (is (= [["h" "(or (:a m) (:b m) [0 1])"]] (od-sites "(defn h [m] (or (:a m) (:b m) [0 1]))\n"))))
  (testing "what isn't one"
    (is (empty? (od-sites "(defn h [m] (or (:k m) default-k))\n")) "a named default")
    (is (empty? (od-sites "(defn h [m] (or (:a m) (:b m)))\n")) "a fallback chain with no literal")
    (is (empty? (od-sites "(defn h [m x] (or x 0))\n")) "no lookup")
    (is (empty? (od-sites "(defn h [m] (or (:k m) (f 0)))\n")) "a call, not a literal")
    (is (empty? (od-sites "(def q {:or [:a :b]})\n")) "a map whose :or isn't a map")))

(deftest no-new-or-defaults-in-the-pure-dirs
  (let [found (od-found)
        baseline (od-baseline)]
    (doseq [path (sort (into (set (keys found)) (keys baseline)))]
      (let [now (get found path [])
            listed (get baseline path [])
            new (od-minus now listed)
            gone (od-minus listed now)]
        (is (empty? new)
            (str path ": a default AGENTS.md's rule forbids (`:or`, or `(or (:k m) <literal>)`): make the argument required, or give the default once where the data is made. "
                 (pr-str new)))
        (is (empty? gone)
            (str path ": gone from the code, so delete it from " od-baseline-file ": " (pr-str gone)))))))
