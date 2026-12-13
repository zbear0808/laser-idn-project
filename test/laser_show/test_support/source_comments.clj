(ns laser-show.test-support.source-comments
  "AGENTS.md's comment rule, as code.
   Clojure source keeps no `;` comment except one citing a spec for a value,
   no private var has a docstring, and `(comment …)` blocks live only in
   dev/user.clj. `strip` rewrites a file's text to follow the rule, `findings`
   lists where a file breaks it, and `same-code?` checks that a rewrite left
   the code the reader sees alone. Run as `clj -M:strip-comments [--check]
   <paths…>`."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [rewrite-clj.node :as n]
            [rewrite-clj.zip :as z])
  (:import [clojure.lang IMeta LineNumberingPushbackReader LispReader$Resolver]
           [java.io File StringReader]
           [java.util.regex Pattern]))

(def roots
  "The paths the rule covers, from the repo's root."
  ["src" "test" "dev" "build.clj" "scripts" ".clj-kondo/hooks" ".agents/skills" "test-resources/addons"
   "test-resources/callgraph-fixture" "test-resources/test-pyramid-fixture"])

(def exempt
  "Files the rule leaves alone: the IDN reference test's contents come from
   outside the repo (AGENTS.md, Outside Oracles)."
  #{"test/laser_show/idn/reference_test.clj"})

(def comment-blocks-allowed
  "The one file whose `(comment …)` blocks stay."
  #{"dev/user.clj"})

(def ^:private spec-citation
  #"(?:IDN-Stream|IDN-Hello|IDTF|ILDA|ISP-DB25|LSPS v1|MIDI 1\.0|Pro DJ Link|rekordbox|ITU-R BR\.780-2|Art-Net 4|ANSI E1\.31-\d{4}) (?:§ ?\d|Section \d|[A-Z][\w-]*(?: [A-Z][\w-]*)*:)")

(def ^:private workaround-text
  #"(?i)\b(?:workaround|work-around|work around|for now|todo|fixme|xxx|hack)\b")

(defn keep-comment?
  "True when a `;` comment cites a spec by name then section, as in
   `IDN-Stream §2.1:` or `MIDI 1.0 Channel Mode Messages:`, the one kind that
   stays."
  [text]
  (boolean (and (re-find spec-citation text) (not (re-find workaround-text text)))))

(defn workaround-text?
  "True when a docstring excuses code as temporary."
  [text]
  (boolean (re-find workaround-text text)))

(defn- line-starts [^String s]
  (loop [i 0 acc [0]]
    (let [j (.indexOf s "\n" (int i))]
      (if (neg? j) acc (recur (inc j) (conj acc (inc j)))))))

(defn- offset [starts [row col]]
  (+ (long (nth starts (dec (long row)))) (dec (long col))))

(defn- locs [^String s]
  (->> (z/of-string* s {:track-position? true})
       (iterate z/next*)
       (take-while (complement z/end?))))

(defn- top-level? [loc]
  (= :forms (some-> (z/up* loc) z/node n/tag)))

(defn- string-node? [node]
  (and (#{:token :multi-line} (n/tag node))
       (string? (n/sexpr node))))

(defn- children-locs [loc]
  (->> (z/down* loc)
       (iterate z/right*)
       (take-while some?)
       (remove #(#{:whitespace :newline :comma :comment :uneval} (n/tag (z/node %))))))

(defn- private-name? [name-node]
  (and (= :meta (n/tag name-node))
       (let [[m target] (remove n/whitespace-or-comment? (n/children name-node))
             v (n/sexpr m)]
         (or (= :private v)
             (and (map? v) (true? (:private v)))
             (private-name? target)))))

(def ^:private doc-ops '#{defn defn- defmacro defmulti def})

(def doc-line-caps
  "The most non-blank lines a public docstring may take, by the form that
   holds it."
  {'ns 5 'defn 3 'defmacro 3 'defmulti 3 'def 3 'defonce 3 'defstate 3})

(def ^:private safety-stage-files
  #"(?:animation/safety|idn/frame_rules|events/safety_guard)[^/]*\.clj$")

(def ^:private safety-stage-vars
  {"src/laser_show/backend/multi_engine.clj" '#{guard-safety projector-frame engine-inputs}
   "src/laser_show/animation/test_pattern.clj" '#{min-brightness max-brightness clamp-brightness}})

(defn- doc-lines [node]
  (count (remove str/blank? (str/split-lines (n/string node)))))

(defn- name-sym [nm-node]
  (if (= :meta (n/tag nm-node))
    (name-sym (last (remove n/whitespace-or-comment? (n/children nm-node))))
    (n/sexpr nm-node)))

(defn- long-docstring-loc
  [path loc]
  (when (= :list (n/tag (z/node loc)))
    (let [[op nm doc & more] (children-locs loc)
          op-sym (some-> op z/node n/sexpr)
          cap (when (symbol? op-sym) (doc-line-caps op-sym))]
      (when (and cap nm doc
                 (or (= 'ns op-sym) (seq more))
                 (string-node? (z/node doc))
                 (not (private-name? (z/node nm)))
                 (> (long (doc-lines (z/node doc))) (long cap))
                 (not (and path (re-find safety-stage-files path)))
                 (not (some-> (get safety-stage-vars path) (contains? (name-sym (z/node nm))))))
        doc))))

(defn- private-docstring-loc
  [loc]
  (when (= :list (n/tag (z/node loc)))
    (let [[op nm doc & more] (children-locs loc)
          op-sym (some-> op z/node n/sexpr)]
      (when (and (symbol? op-sym) (doc-ops op-sym) nm doc (seq more)
                 (or (= 'defn- op-sym) (private-name? (z/node nm)))
                 (string-node? (z/node doc)))
        doc))))

(defn- meta-chain [name-node-loc]
  (when (= :meta (n/tag (z/node name-node-loc)))
    (let [[m target] (children-locs name-node-loc)]
      (cons m (meta-chain target)))))

(defn- private-meta-doc-entries
  [loc]
  (when (= :list (n/tag (z/node loc)))
    (let [[op nm] (children-locs loc)
          op-sym (some-> op z/node n/sexpr)]
      (when (and (symbol? op-sym) (or (doc-ops op-sym) (= 'defonce op-sym)) nm
                 (or (= 'defn- op-sym) (private-name? (z/node nm))))
        (for [m (meta-chain nm)
              :when (= :map (n/tag (z/node m)))
              :let [entries (partition 2 (children-locs m))]
              [i [k v]] (map-indexed vector entries)
              :when (= :doc (n/sexpr (z/node k)))]
          {:key k :value v
           :prev (when (pos? i) (second (nth entries (dec i))))
           :next (when (< (inc i) (count entries)) (first (nth entries (inc i))))})))))

(defn- comment-block? [loc]
  (and (= :list (n/tag (z/node loc)))
       (= 'comment (some-> (first (children-locs loc)) z/node n/sexpr))))

(defn- span [starts loc]
  (let [[from to] (z/position-span loc)]
    [(offset starts from) (offset starts to)]))

(defn- blank-before? [^String s from]
  (str/blank? (subs s (inc (.lastIndexOf s "\n" (int (dec (long from))))) from)))

(defn- line-range
  [^String s [from to]]
  (let [line-start (inc (.lastIndexOf s "\n" (int (dec (long from)))))
        nl (.indexOf s "\n" (int (dec (long to))))
        line-end (if (neg? nl) (count s) (inc nl))]
    (if (and (str/blank? (subs s line-start from))
             (str/blank? (subs s to line-end)))
      [line-start line-end]
      [from to])))

(defn- comment-cut [^String s [from to]]
  (if (blank-before? s from)
    (line-range s [from to])
    (let [ws-start (loop [i from]
                     (if (and (pos? i) (#{\space \tab \,} (.charAt s (dec i))))
                       (recur (dec i))
                       i))
          end (if (= \newline (.charAt s (dec (long to)))) (dec (long to)) to)]
      [ws-start end])))

(defn- docstring-cut [starts doc-loc]
  (let [[from to] (span starts doc-loc)
        next-start (some->> (z/right* doc-loc)
                            (iterate z/right*)
                            (take-while some?)
                            (remove #(#{:whitespace :newline :comma} (n/tag (z/node %))))
                            first
                            (span starts)
                            first)]
    [from (or next-start to)]))

(defn- meta-doc-cut [starts {:keys [key value prev next]}]
  (cond next [(first (span starts key)) (first (span starts next))]
        prev [(second (span starts prev)) (second (span starts value))]
        :else [(first (span starts key)) (second (span starts value))]))

(defn- skip-whitespace [^String s pos]
  (loop [i (long pos)]
    (if (and (< i (count s)) (Character/isWhitespace (.charAt s (int i))))
      (recur (inc i))
      i)))

(defn- after-opener? [^String s from]
  (and (pos? (long from))
       (#{\( \[ \{} (.charAt s (dec (long from))))
       (not (and (> (long from) 1) (= \\ (.charAt s (- (long from) 2)))))))

(defn- join-after-opener
  [^String s [from to :as cut]]
  (if (after-opener? s from)
    [from (skip-whitespace s to)]
    cut))

(defn- merge-cuts [cuts]
  (reduce (fn [acc [from to]]
            (let [[pf pt] (peek acc)]
              (if (and pt (<= (long from) (long pt)))
                (conj (pop acc) [pf (max (long pt) (long to))])
                (conj acc [from to]))))
          []
          (sort cuts)))

(defn- line-blank-at? [^String s pos]
  (let [nl (.indexOf s "\n" (int pos))]
    (and (not (neg? nl)) (str/blank? (subs s pos nl)))))

(defn- line-blank-before? [^String s from]
  (or (zero? (long from))
      (let [prev-start (inc (.lastIndexOf s "\n" (int (- (long from) 2))))]
        (str/blank? (subs s prev-start (dec (long from)))))))

(defn- whole-lines? [^String s [from to]]
  (and (or (zero? (long from)) (= \newline (.charAt s (dec (long from)))))
       (or (= (long to) (count s)) (= \newline (.charAt s (dec (long to)))))))

(defn- collapse-blank
  [^String s [from to :as cut]]
  (if (and (whole-lines? s cut) (< (long to) (count s))
           (line-blank-before? s from) (line-blank-at? s to))
    [from (inc (.indexOf s "\n" (int to)))]
    cut))

(defn- settle-cuts [^String s cuts]
  (loop [cuts (merge-cuts cuts)]
    (let [joined (merge-cuts (map #(join-after-opener s %) cuts))]
      (if (= joined cuts) cuts (recur joined)))))

(defn- apply-cuts [^String s cuts]
  (let [sb (StringBuilder.)
        end (reduce (fn [pos [from to]]
                      (.append sb s (int pos) (int from))
                      to)
                    0
                    (map #(collapse-blank s %) (settle-cuts s cuts)))]
    (.append sb s (int end) (count s))
    (str sb)))

(defn- whitespace-runs
  [^String s]
  (let [starts (line-starts s)]
    (->> (locs s)
         (filter #(#{:whitespace :newline :comma} (n/tag (z/node %))))
         (map #(span starts %))
         (reduce (fn [acc [from to]]
                   (let [[pf pt] (peek acc)]
                     (if (= pt from) (conj (pop acc) [pf to]) (conj acc [from to]))))
                 [])
         (keep (fn [[from to]]
                 (let [text (subs s from to)
                       newlines (count (filter #{\newline} text))
                       indent (subs text (inc (.lastIndexOf text "\n")))]
                   (cond (and (zero? (long from)) (pos? newlines)) [from to indent]
                         (and (= (long to) (count s)) (pos? newlines)) [from to "\n"]
                         (and (> newlines 1) (after-opener? s from)) [from to (str "\n" indent)]
                         (and (> newlines 1) (#{\) \] \}} (.charAt s (int to)))) [from to (str "\n" indent)]
                         (> newlines 2) [from to (str "\n\n" indent)])))))))

(defn- collapse-blank-lines [^String s]
  (let [sb (StringBuilder.)
        end (reduce (fn [pos [from to replacement]]
                      (.append sb s (int pos) (int from))
                      (.append sb ^String replacement)
                      to)
                    0
                    (whitespace-runs s))]
    (.append sb s (int end) (count s))
    (str sb)))

(defn- comment-locs [locs]
  (filter #(and (= :comment (n/tag (z/node %)))
                (not (str/starts-with? (n/string (z/node %)) "#!"))
                (not (keep-comment? (n/string (z/node %)))))
          locs))

(defn strip
  "The text of a source file with the rule applied: comments that don't cite
   a spec removed with the lines they leave empty, private docstrings removed,
   top-level `(comment …)` blocks removed unless `keep-blocks?`, and no more
   than one blank line in a row."
  [^String s keep-blocks?]
  (let [starts (line-starts s)
        all (locs s)
        blocks (if keep-blocks? [] (filter #(and (top-level? %) (comment-block? %)) all))
        first-pass (apply-cuts s (merge-cuts
                                  (concat (map #(comment-cut s (span starts %)) (comment-locs all))
                                          (map #(line-range s (span starts %)) blocks))))
        starts2 (line-starts first-pass)
        tops (filter top-level? (locs first-pass))
        docs (keep private-docstring-loc tops)
        meta-docs (mapcat private-meta-doc-entries tops)]
    (collapse-blank-lines
     (apply-cuts first-pass (merge-cuts (concat (map #(docstring-cut starts2 %) docs)
                                                (map #(meta-doc-cut starts2 %) meta-docs)))))))

(defn- row-of [loc] (first (z/position loc)))

(defn findings
  "Where the text of a source file breaks the rule, as maps of :kind
   (:comment, :private-docstring, :comment-block, :excuse-docstring or
   :long-docstring), :line and :text. `path` names the file for the
   safety stage's exemption from the docstring cap."
  ([^String s keep-blocks?] (findings s keep-blocks? nil))
  ([^String s keep-blocks? path]
   (let [all (locs s)
         tops (filter top-level? all)]
     (concat
      (for [loc tops :let [doc (long-docstring-loc path loc)] :when doc]
        {:kind :long-docstring :line (row-of doc) :text (first (str/split-lines (str (n/sexpr (z/node doc)))))})
      (for [loc (comment-locs all)]
        {:kind :comment :line (row-of loc) :text (str/trim (n/string (z/node loc)))})
      (for [loc tops :let [doc (private-docstring-loc loc)] :when doc]
        {:kind :private-docstring :line (row-of doc) :text (n/sexpr (z/node doc))})
      (for [loc tops {:keys [value]} (private-meta-doc-entries loc)]
        {:kind :private-docstring :line (row-of value) :text (str (n/sexpr (z/node value)))})
      (when-not keep-blocks?
        (for [loc all :when (comment-block? loc)]
          {:kind :comment-block :line (row-of loc) :text (first (str/split-lines (n/string (z/node loc))))}))
      (for [loc all
            :when (string-node? (z/node loc))
            :let [text (n/sexpr (z/node loc))]
            :when (and (workaround-text? text)
                       (some-> (z/up* loc) z/node n/tag #{:list})
                       (let [[op _ doc] (children-locs (z/up* loc))]
                         (and doc (= (z/node doc) (z/node loc))
                              (#{'ns 'defn 'defmacro 'defmulti 'def 'defprotocol}
                               (some-> op z/node n/sexpr)))))]
        {:kind :excuse-docstring :line (row-of loc) :text text})))))

(def ^:private resolver
  (proxy [LispReader$Resolver] []
    (currentNS [] 'reader-check)
    (resolveClass [sym] sym)
    (resolveAlias [sym] sym)
    (resolveVar [sym] sym)))

(defn- read-all [^String s]
  (binding [*read-eval* false
            *reader-resolver* resolver
            *default-data-reader-fn* (fn [tag v] (list 'tagged tag v))]
    (let [rdr (LineNumberingPushbackReader. (StringReader. s))
          eof (Object.)]
      (loop [acc []]
        (let [form (read {:eof eof :read-cond :preserve} rdr)]
          (if (identical? eof form) acc (recur (conj acc form))))))))

(defn- comparable [x]
  (let [v (cond (instance? Pattern x) (list 'regex (str x))
                (and (double? x) (Double/isNaN x)) 'NaN
                (symbol? x) (symbol (namespace x) (str/replace (name x) #"__\d+" "__N"))
                (seq? x) (list* 'list (map comparable x))
                (vector? x) (list* 'vector (map comparable x))
                (map? x) (list 'map (into {} (map (fn [[k v]] [(comparable k) (comparable v)])) x))
                (set? x) (list 'set (into #{} (map comparable) x))
                :else x)
        m (when (instance? IMeta x) (not-empty (dissoc (meta x) :line :column)))]
    (if m (list 'meta (comparable m) v) v)))

(defn- private-def? [form]
  (and (seq? form)
       (contains? (conj doc-ops 'defonce) (first form))
       (let [[op nm] form]
         (and (symbol? nm) (or (= 'defn- op) (:private (meta nm)))))))

(defn- expected-form [form]
  (if (private-def? form)
    (let [[op nm doc & more] form
          nm (vary-meta nm dissoc :doc)]
      (with-meta (if (and (doc-ops op) (string? doc) (seq more))
                   (list* op nm more)
                   (list* op nm (drop 2 form)))
        (meta form)))
    form))

(defn same-code?
  "True when `new` reads as `old` with its private docstrings and, unless
   `keep-blocks?`, its top-level `(comment …)` blocks taken out."
  [^String old ^String new keep-blocks?]
  (= (map comparable (cond->> (map expected-form (read-all old))
                       (not keep-blocks?) (remove #(and (seq? %) (= 'comment (first %))))))
     (map (comp comparable expected-form) (read-all new))))

(defn- rel [^File f]
  (let [root (.getCanonicalPath (io/file "."))]
    (str/replace (subs (.getCanonicalPath f) (inc (count root))) File/separatorChar \/)))

(defn source-files
  "The Clojure files under `paths` that the rule covers, as repo-relative
   paths."
  [paths]
  (->> paths
       (mapcat #(file-seq (io/file %)))
       (filter #(.isFile ^File %))
       (map rel)
       (filter #(re-find #"\.(clj|cljc|cljs|bb)$" %))
       (remove exempt)
       sort))

(defn -main
  "Rewrites the files under the given paths to follow the rule, or with
   --check lists what breaks it. Exits 1 when a rewrite would change the code
   the reader sees, or when --check finds something."
  [& args]
  (let [check? (some #{"--check"} args)
        paths (remove #{"--check"} args)
        bad (atom 0)]
    (doseq [path (source-files (if (seq paths) paths roots))
            :let [old (slurp path)
                  keep-blocks? (contains? comment-blocks-allowed path)]]
      (if check?
        (doseq [{:keys [kind line text]} (findings old keep-blocks? path)]
          (swap! bad inc)
          (println (str path ":" line ": " (name kind) ": " text)))
        (let [new (strip old keep-blocks?)]
          (cond (= old new) nil
                (not (same-code? old new keep-blocks?))
                (do (swap! bad inc) (println (str path ": the rewrite changes the code; left as it was")))
                :else (spit path new)))))
    (shutdown-agents)
    (System/exit (if (pos? (long @bad)) 1 0))))
