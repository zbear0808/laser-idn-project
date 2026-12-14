(ns callgraph
  "A var call graph of the repo from clj-kondo's analysis, and analyses over it:
  clj -M:callgraph graph [--out DIR] [--dot] | dead | why VAR | callers VAR
  [--depth n] [--dot] | callees VAR [--depth n] [--dot] | ns-single, with
  --config (scripts/callgraph.edn) and --graph FILE. Quote vars in the shell.
  What a node, an edge and a root are: the architecture-review skill."
  (:require [clj-kondo.core :as kondo]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io File Writer]))

(defn read-config
  "The config at path: :paths (each linted path's origin), :config-dir, the
  roots (:roots, :root-namespaces, :root-macros, :api-namespaces), and :keep,
  :keep-regex, :keep-public and :staged, each with the reason it stays."
  [path]
  (edn/read-string (slurp path)))

(defn- canonical [path]
  (.getCanonicalPath (io/file path)))

(def analysis-options
  "The clj-kondo analysis the graph needs: quoted symbols, no keywords."
  {:keywords false :symbols true})

(defn analyse
  "clj-kondo's analysis of the config's paths under root, with options
  (analysis-options, or more for a caller that reads more), reading and
  writing no cache."
  [root config options]
  (let [dir (canonical root)]
    (:analysis
     (kondo/run! {:lint (mapv #(str dir "/" %) (keys (:paths config)))
                  :parallel true
                  :cache false
                  :config-dir (str dir "/" (:config-dir config))
                  :config {:output {:analysis true}
                           :analysis options}}))))

(defn var-id
  "The id of the var var-name in ns-sym."
  [ns-sym var-name]
  (symbol (str ns-sym) (str var-name)))

(defn load-id
  "The id of ns-sym's top-level forms."
  [ns-sym]
  (symbol (str ns-sym) "<load>"))

(defn- relative [root filename]
  (str/replace-first filename (str (canonical root) "/") ""))

(defn- origin-of [paths rel]
  (some (fn [[p o]] (when (or (= rel p) (str/starts-with? rel (str p "/"))) o))
        (sort-by (comp - count key) paths)))

(defn- defined-by [d]
  (set (keep d [:defined-by :defined-by->lint-as])))

(defn- inside? [outer inner]
  (and (= (:filename outer) (:filename inner))
       (<= (:row outer) (:row inner) (:end-row outer))))

(defn- app-roots [config nodes a]
  (let [macros (set (:root-macros config))
        macro-calls (filter #(macros (var-id (:to %) (:name %))) (:var-usages a))
        kept-patterns (map re-pattern (keys (:keep-regex config)))]
    (set (concat (filter nodes (concat (:roots config) (keys (:keep config))))
                 (for [[id n] nodes
                       :when (and (= :var (:kind n))
                                  (not (:private n))
                                  (some #(re-matches % (str id)) kept-patterns))]
                   id)
                 (map load-id (:root-namespaces config))
                 (for [d (:var-definitions a)
                       :when (or (some macros (defined-by d))
                                 (some #(inside? % d) macro-calls))]
                   (var-id (:ns d) (:name d)))
                 (for [[id n] nodes
                       :when (and (= :var (:kind n))
                                  (some #{(:ns n)} (:api-namespaces config))
                                  (not (:private n)))]
                   id)))))

(defn holder
  "A fn of a site (a map with :filename and :row) to the id of analysis a's
  var whose form holds its line, or nil."
  [a]
  (let [defs-by-file (group-by :filename (:var-definitions a))]
    (fn [u] (some #(when (inside? % u) (var-id (:ns %) (:name %))) (defs-by-file (:filename u))))))

(defn user-of
  "A fn of one of analysis a's uses to the node that holds it: the var
  kondo says holds it, else the var whose form holds its line, else its
  namespace's top-level forms."
  [a]
  (let [vars (set (map #(var-id (:ns %) (:name %)) (:var-definitions a)))
        held-by (holder a)]
    (fn [u]
      (let [held (some->> (:from-var u) (var-id (:from u)))]
        (if (contains? vars held)
          held
          (or (held-by u) (load-id (:from u))))))))

(def ^:private type-defs
  '#{clojure.core/deftype clojure.core/defrecord})

(defn graph
  "The graph of analysis a under root: :nodes by id, :edges sorted by from
  and to (kinds, origin, sites), and :roots (:main, :app, each origin's but
  src). A type's constructors reach the type, which holds its methods' uses."
  [root config a]
  (let [rel #(relative root %)
        origin #(origin-of (:paths config) (rel %))
        var-nodes (into {}
                        (for [d (:var-definitions a)]
                          [(var-id (:ns d) (:name d))
                           (cond-> {:kind :var :ns (:ns d) :name (:name d)
                                    :file (rel (:filename d)) :line (:row d)
                                    :origin (origin (:filename d))
                                    :defined-by (:defined-by d)}
                             (:private d) (assoc :private true))]))
        load-nodes (into {}
                         (for [n (:namespace-definitions a)]
                           [(load-id (:name n))
                            {:kind :load :ns (:name n) :name '<load>
                             :file (rel (:filename n)) :line (:row n)
                             :origin (origin (:filename n))}]))
        nodes (merge load-nodes var-nodes)
        from (user-of a)
        site (fn [u f t kind] {:from f :to t :kind kind :file (rel (:filename u)) :line (:row u)})
        sites (concat
               (for [u (:var-usages a)
                     :let [t (var-id (:to u) (:name u))]
                     :when (var-nodes t)]
                 (site u (from u) t (if (:arity u) :call :ref)))
               (for [s (:symbols a)
                     :when (qualified-symbol? (:symbol s))
                     :let [t (var-id (namespace (:symbol s)) (name (:symbol s)))]
                     :when (var-nodes t)]
                 (site s (from s) t :quoted))
               (for [u (:namespace-usages a)
                     :when (load-nodes (load-id (:to u)))]
                 (site u (load-id (:from u)) (load-id (:to u)) :require))
               (for [[id n] var-nodes]
                 {:from id :to (load-id (:ns n)) :kind :in-ns :file (:file n) :line (:line n)})
               (for [[_ n] var-nodes
                     :when (type-defs (:defined-by n))
                     :let [[_ type-name] (re-matches #"(?:map)?->(.+)" (str (:name n)))
                           t (some->> type-name (var-id (:ns n)))]
                     :when (var-nodes t)]
                 {:from (var-id (:ns n) (:name n)) :to t :kind :constructs :file (:file n) :line (:line n)}))
        edges (->> sites
                   (filter #(and (nodes (:from %)) (not= (:from %) (:to %))))
                   (group-by (juxt :from :to))
                   (map (fn [[[f t] ss]]
                          {:from f :to t
                           :kinds (into (sorted-set) (map :kind) ss)
                           :origin (:origin (nodes f))
                           :sites (vec (sort (distinct (map (juxt :file :line) ss))))}))
                   (sort-by (juxt (comp str :from) (comp str :to)))
                   vec)
        origins (disj (set (vals (:paths config))) :src)]
    {:nodes (into (sorted-map-by #(compare (str %1) (str %2))) nodes)
     :edges edges
     :roots (into {:main (set (filter nodes (:roots config)))
                   :app (app-roots config nodes a)}
                  (for [o origins]
                    [o (set (for [[id n] nodes :when (= o (:origin n))] id))]))}))

(defn build
  "The graph of the repo at root, under config."
  [root config]
  (graph root config (analyse root config analysis-options)))

(def all-kinds
  "Every kind of edge."
  #{:call :ref :quoted :require :in-ns :constructs})

(def use-kinds
  "The kinds of edge that a var's body or a top-level form makes, and a
  type's constructor makes to the type."
  #{:call :ref :quoted :constructs})

(defn adjacency
  "Each node's successors along g's edges of kinds."
  [g kinds]
  (reduce (fn [m {:keys [from to] :as e}]
            (if (some kinds (:kinds e))
              (update m from (fnil conj #{}) to)
              m))
          {}
          (:edges g)))

(defn reverse-adjacency
  "Each node's predecessors along g's edges of kinds."
  [g kinds]
  (reduce-kv (fn [m from tos] (reduce #(update %1 %2 (fnil conj #{}) from) m tos))
             {}
             (adjacency g kinds)))

(defn reach
  "Every node reached from roots along adj, roots included."
  [adj roots]
  (loop [seen (set roots) todo (vec roots)]
    (if-let [n (peek todo)]
      (let [nxt (remove seen (adj n))]
        (recur (into seen nxt) (into (pop todo) nxt)))
      seen)))

(defn walk
  "The nodes start reaches along adj within depth steps, or with no limit
  when depth is nil, as a map of node to its distance."
  [adj start depth]
  (loop [dist {start 0} frontier [start] d 0]
    (if (or (empty? frontier) (and depth (>= d depth)))
      (dissoc dist start)
      (let [nxt (distinct (remove dist (mapcat adj frontier)))]
        (recur (into dist (map #(vector % (inc d))) nxt) nxt (inc d))))))

(defn path
  "The shortest path along adj from one of roots to target, or nil."
  [adj roots target]
  (loop [parent (zipmap roots (repeat nil))
         todo (into clojure.lang.PersistentQueue/EMPTY roots)]
    (when-let [n (peek todo)]
      (if (= n target)
        (reverse (take-while some? (iterate parent n)))
        (let [nxt (remove #(contains? parent %) (adj n))]
          (recur (into parent (map (fn [x] [x n]) nxt)) (into (pop todo) nxt)))))))

(defn- root-classes [g]
  (concat [:main :app] (sort (disj (set (keys (:roots g))) :main :app))))

(defn why
  "How target is reached: [class path], class the first of :main, :app, :dev
  and :test whose roots reach it, path the shortest from one; nil when none."
  [g target]
  (let [adj (adjacency g all-kinds)]
    (some (fn [c] (some->> (path adj (get-in g [:roots c]) target) (vector c)))
          (root-classes g))))

(defn- structural? [n]
  (or (type-defs (:defined-by n))
      (= '-main (:name n))))

(defn- unreached [g]
  (let [nodes (:nodes g)
        adj (adjacency g all-kinds)
        rev (reverse-adjacency g use-kinds)
        app (reach adj (get-in g [:roots :app]))
        dev (reach adj (get-in g [:roots :dev]))
        tst (reach adj (get-in g [:roots :test]))
        origin-of-node #(get-in nodes [% :origin])]
    (for [[id n] (sort-by (juxt (comp :file val) (comp :line val)) nodes)
          :when (and (= :var (:kind n)) (= :src (:origin n)) (not (app id)) (not (structural? n)))
          :let [callers (disj (rev id) id)]]
      {:var id :file (:file n) :line (:line n)
       :class (cond (dev id) "dev-only" (tst id) "test-only" :else "none")
       :how (if (some #(= :src (origin-of-node %)) callers) "transitive" "direct")
       :test-callers (count (filter #(= :test (origin-of-node %)) callers))})))

(defn- staged? [config]
  (let [patterns (map re-pattern (keys (:staged config)))]
    (fn [{id :var}] (some #(re-matches % (str id)) patterns))))

(defn dead
  "The src vars no app root reaches, in file order, as maps of :var, :file,
  :line, :class (none, dev-only, test-only), :how (direct, transitive) and
  :test-callers; records' vars, -main and what :staged matches are left out."
  [config g]
  (remove (staged? config) (unreached g)))

(defn uncalled
  "dead's rows of class none: src vars no root of any origin reaches."
  [config g]
  (filter #(= "none" (:class %)) (dead config g)))

(defn staged
  "The unreached src vars that config's :staged matches, as dead's maps: code
  built before its caller, each pattern with the plan step that wires it."
  [config g]
  (filter (staged? config) (unreached g)))

(defn internal
  "The public src fns and macros the app reaches that only their own namespace
  uses, in file order, as dead's maps (:class internal, :how own-ns); roots and
  what :keep-public matches are left out."
  [config g]
  (let [nodes (:nodes g)
        app (reach (adjacency g all-kinds) (get-in g [:roots :app]))
        roots (get-in g [:roots :app])
        rev (reverse-adjacency g use-kinds)
        kept (map re-pattern (keys (:keep-public config)))]
    (for [[id n] (sort-by (juxt (comp :file val) (comp :line val)) nodes)
          :let [users (disj (rev id) id)]
          :when (and (= :src (:origin n))
                     (#{'clojure.core/defn 'clojure.core/defmacro} (:defined-by n))
                     (not (:private n))
                     (app id)
                     (not (roots id))
                     (not-any? #(re-matches % (str id)) kept)
                     (seq users)
                     (every? #(= (:ns n) (get-in nodes [% :ns])) users))]
      {:var id :file (:file n) :line (:line n) :class "internal" :how "own-ns" :test-callers 0})))

(defn neighbours
  "The callers (:callers) or callees (:callees) of target through uses
  (:call, :ref, :quoted), within depth steps or with no limit when depth
  is nil, as a map of node to its distance."
  [g direction target depth]
  (walk (case direction
          :callers (reverse-adjacency g use-kinds)
          :callees (adjacency g use-kinds))
        target depth))

(defn ns-single
  "The src namespaces that exactly one other src namespace uses, as
  [namespace its-user var-pairs]."
  [g]
  (let [nodes (:nodes g)
        src-ns #(when (= :src (get-in nodes [% :origin])) (get-in nodes [% :ns]))
        deps (frequencies (for [e (:edges g)
                                :when (some use-kinds (:kinds e))
                                :let [f (src-ns (:from e)) t (src-ns (:to e))]
                                :when (and f t (not= f t))]
                            [f t]))]
    (->> (group-by (comp second key) deps)
         (keep (fn [[t fs]] (when (= 1 (count fs)) [t (ffirst (first fs)) (val (first fs))])))
         (sort-by (comp str first)))))

(def ^:private origin-colours
  {:src "black" :dev "blue" :test "gray"})

(defn ->dot
  "Graphviz dot of g's nodes in ids, or all of them when ids is nil, and
  the edges between them but :in-ns: src nodes are black, dev blue, test
  gray, and top-level forms are boxes."
  [g ids]
  (let [in? (if ids (set ids) (:nodes g))
        q #(str "\"" % "\"")]
    (str "digraph callgraph {\n"
         (str/join (for [[id n] (:nodes g) :when (in? id)]
                     (str "  " (q id) " [color=" (origin-colours (:origin n))
                          (when (= :load (:kind n)) " shape=box") "];\n")))
         (str/join (for [e (:edges g)
                         :when (and (in? (:from e)) (in? (:to e)) (not= #{:in-ns} (:kinds e)))]
                     (str "  " (q (:from e)) " -> " (q (:to e)) ";\n")))
         "}\n")))

(defn write-edn
  "Writes g to w as EDN, one node or edge to a line."
  [^Writer w g]
  (binding [*out* w]
    (println "{:nodes")
    (println " {")
    (doseq [[id n] (:nodes g)] (println (str "  " (pr-str id) " " (pr-str n))))
    (println " }")
    (println " :edges")
    (println " [")
    (doseq [e (:edges g)] (println (str "  " (pr-str e))))
    (println " ]")
    (println (str " :roots " (pr-str (:roots g))))
    (println "}")))

(defn- parse-args [args]
  (loop [opts {:positional []} [a & more :as all] args]
    (cond (empty? all) opts
          (= a "--dot") (recur (assoc opts :dot true) more)
          (#{"--out" "--depth" "--graph" "--config"} a) (recur (assoc opts (keyword (subs a 2)) (first more)) (rest more))
          :else (recur (update opts :positional conj a) more))))

(def ^:private defaults
  {:out "target/callgraph" :config "scripts/callgraph.edn"})

(defn- load-graph [root opts]
  (if-let [f (:graph opts)]
    (edn/read-string (slurp f))
    (build root (read-config (:config opts)))))

(defn- print-rows [rows]
  (doseq [r rows] (println (str/join "\t" r))))

(defn- file-line [{:keys [file line]}]
  (str file ":" line))

(defn- known! [g id]
  (when-not (contains? (:nodes g) id)
    (binding [*out* *err*] (println (str id " is not in the graph")))
    (System/exit 1)))

(defn- run [root command opts]
  (let [g (load-graph root opts)
        target (some-> (first (:positional opts)) symbol)
        depth (some-> (:depth opts) parse-long)]
    (case command
      "graph" (let [dir (io/file (:out opts))]
                (.mkdirs dir)
                (with-open [w (io/writer (io/file dir "callgraph.edn"))] (write-edn w g))
                (when (:dot opts) (spit (io/file dir "callgraph.dot") (->dot g nil)))
                (println (str "Wrote " (count (:nodes g)) " nodes and " (count (:edges g)) " edges to " (.getPath ^File dir))))
      "dead" (let [config (read-config (:config opts))]
               (print-rows (map (juxt :class :how file-line :var :test-callers)
                                (concat (dead config g) (internal config g))))
               (binding [*out* *err*]
                 (println (str (count (staged config g)) " staged vars left out (:staged in " (:config opts) ")"))))
      "why" (do (known! g target)
                (if-let [[c p] (why g target)]
                  (println (str (name c) " root " (str/join "\n  -> " p)))
                  (println (str target " is reached from no root"))))
      ("callers" "callees") (do (known! g target)
                                (let [found (neighbours g (keyword command) target depth)]
                                  (if (:dot opts)
                                    (print (->dot g (conj (set (keys found)) target)))
                                    (print-rows (for [[id d] (sort-by (juxt val (comp str key)) found)]
                                                  [d (name (get-in g [:nodes id :origin])) id (file-line (get-in g [:nodes id]))])))))
      "ns-single" (print-rows (ns-single g)))))

(defn -main
  "Runs a command: graph, dead, why, callers, callees or ns-single."
  [command & args]
  (run (System/getProperty "user.dir") command (merge defaults (parse-args args)))
  (flush)
  (shutdown-agents))
