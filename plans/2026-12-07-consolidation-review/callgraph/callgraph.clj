(ns callgraph
  "A var call graph of src, dev and test, built from clj-kondo's analysis,
  with the app's roots: what the app can't reach, what only tests reach, why
  a var is reached, and who calls a var. Run from the repo root:

    clj -M:callgraph dead
    clj -M:callgraph why laser-show.animation.colors/oklab->rgb
    clj -M:callgraph callers laser-show.input.router/register-handler!
    clj -M:callgraph callees laser-show.app/start!
    clj -M:callgraph ns-single
    clj -M:callgraph dot laser-show.input.router/on-note! > on-note.dot
    clj -M:callgraph edn > callgraph.edn

  A var is reached from a root through a call or a reference in its body, a
  top-level form of a namespace that a reached namespace requires, a quoted
  symbol (requiring-resolve), or a def a root macro's call makes."
  (:require [clj-kondo.core :as kondo]
            [clojure.string :as str]))

(def ^:private config
  {:paths ["src" "dev" "test" "test-resources/addons"]
   :roots '[laser-show.app/-main]
   :root-namespaces '[laser-show.app]
   :root-macros '[laser-show.state.core/defstate]
   :api-namespaces '[laser-show.output.api]})

(defn- area [root filename]
  (let [rel (str/replace filename (str root "/") "")]
    (cond (str/starts-with? rel "src/") :src
          (str/starts-with? rel "dev/") :dev
          (str/starts-with? rel "test-resources/addons/") :addon
          :else :test)))

(defn- analyse [root]
  (:analysis
   (kondo/run! {:lint (mapv #(str root "/" %) (:paths config))
                :parallel true
                :cache false
                :config-dir (str root "/.clj-kondo")
                :config {:output {:analysis true}
                         :analysis {:keywords false :symbols true}}})))

(defn- var-node [sym] [(symbol (namespace sym)) (symbol (name sym))])

(defn- load-node [ns-sym] [ns-sym :load])

(defn- enclosing-fn [defs-by-file]
  (fn [filename row]
    (some (fn [d] (when (<= (:row d) row (:end-row d)) [(:ns d) (:name d)]))
          (defs-by-file filename))))

(defn build
  "The graph of the repo at root: :defs by [ns name], :edges as a map of
  node to the nodes it reaches, :rev the reverse, and :roots."
  [root]
  (let [a (analyse root)
        defs (into {} (map (fn [d] [[(:ns d) (:name d)] (assoc d :area (area root (:filename d)) :file (str/replace (:filename d) (str root "/") ""))]))
                   (:var-definitions a))
        enclosing (enclosing-fn (group-by :filename (:var-definitions a)))
        from (fn [u] (if-let [fv (:from-var u)]
                       [(:from u) fv]
                       (or (enclosing (:filename u) (:row u)) (load-node (:from u)))))
        ns-areas (into {} (map (fn [n] [(:name n) (area root (:filename n))])) (:namespace-definitions a))
        pairs (concat
               (for [u (:var-usages a) :let [t [(:to u) (:name u)]] :when (defs t)] [(from u) t])
               (for [s (:symbols a) :let [t (var-node (:symbol s))] :when (defs t)] [(from s) t])
               (for [n (:namespace-usages a)] [(load-node (:from n)) (load-node (:to n))])
               (for [[k d] defs] [k (load-node (:ns d))]))
        edges (reduce (fn [m [f t]] (update m f (fnil conj #{}) t)) {} pairs)
        rev (reduce (fn [m [f t]] (update m t (fnil conj #{}) f)) {} pairs)
        macro-defs (for [u (:var-usages a)
                         :when (some #{(symbol (str (:to u)) (str (:name u)))} (:root-macros config))
                         d (:var-definitions a)
                         :when (and (= (:filename d) (:filename u)) (<= (:row u) (:row d) (:end-row u)))]
                     [(:ns d) (:name d)])
        api-defs (for [[k d] defs :when (and (some #{(:ns d)} (:api-namespaces config)) (not (:private d)))] k)
        area-roots (fn [ar] (concat (for [[k d] defs :when (= ar (:area d))] k)
                                    (for [[n na] ns-areas :when (= ar na)] (load-node n))))]
    {:defs defs
     :edges edges
     :rev rev
     :roots {:app (concat (map var-node (:roots config)) (map load-node (:root-namespaces config)) macro-defs api-defs)
             :dev (area-roots :dev)
             :test (area-roots :test)
             :addon (area-roots :addon)}}))

(defn reach
  "Every node reached from roots along g."
  [g roots]
  (loop [seen (set roots) todo (vec roots)]
    (if-let [n (peek todo)]
      (let [nxt (remove seen (g n))]
        (recur (into seen nxt) (into (pop todo) nxt)))
      seen)))

(defn path
  "The shortest path along g from a root to target, or nil."
  [g roots target]
  (loop [parent (zipmap roots (repeat nil))
         todo (into clojure.lang.PersistentQueue/EMPTY roots)]
    (when-let [n (peek todo)]
      (if (= n target)
        (reverse (take-while some? (iterate parent n)))
        (let [nxt (remove #(contains? parent %) (g n))]
          (recur (into parent (map (fn [x] [x n]) nxt)) (into (pop todo) nxt)))))))

(defn- label [[n v]] (str n "/" (if (= v :load) "<load>" v)))

(defn- structural? [d]
  (or (#{'clojure.core/defrecord 'clojure.core/deftype} (:defined-by d))
      (= '-main (:name d))))

(defn dead
  "Rows for the src vars the app's roots don't reach: kind (none, test-only
  or dev-only), how (direct: nothing in src or dev uses it; transitive: only
  dead src code does), file:line, var and its test callers."
  [{:keys [defs edges rev roots]}]
  (let [app (reach edges (:app roots))
        dev (reach edges (concat (:dev roots) (:addon roots)))
        tst (reach edges (:test roots))]
    (for [[k d] (sort-by (juxt (comp :filename val) (comp :row val)) defs)
          :when (and (= :src (:area d)) (not (app k)) (not (structural? d)))
          :let [callers (disj (rev k) k)
                in-code (filter #(#{:src :dev} (get-in defs [% :area])) callers)]]
      [(cond (dev k) "dev-only" (tst k) "test-only" :else "none")
       (if (seq in-code) "transitive" "direct")
       (str (:file d) ":" (:row d))
       (label k)
       (count (filter #(= :test (get-in defs [% :area])) callers))])))

(defn- ns-single [{:keys [defs edges]}]
  (let [src? #(= :src (get-in defs [% :area]))
        deps (frequencies (for [[f ts] edges :when (src? f) t ts
                                :when (and (src? t) (not= (first f) (first t)))]
                            [(first f) (first t)]))]
    (->> (group-by (comp second key) deps)
         (keep (fn [[t fs]] (when (= 1 (count fs)) [t (ffirst (first fs)) (val (first fs))])))
         sort)))

(defn- dot [{:keys [edges rev]} target]
  (let [nodes (into (reach rev [target]) (reach edges [target]))
        keep? (fn [n] (and (nodes n) (not= :load (second n))))]
    (str "digraph callgraph {\n"
         (str/join (for [f nodes :when (keep? f) t (edges f) :when (keep? t)]
                     (str "  \"" (label f) "\" -> \"" (label t) "\";\n")))
         "}\n")))

(defn -main
  "Prints the report a command names: dead, why, callers, callees,
  ns-single, dot or edn."
  [command & [target]]
  (let [root (System/getProperty "user.dir")
        g (build root)
        t (some-> target symbol var-node)
        print-rows (fn [rows] (doseq [r rows] (println (str/join "\t" r))))]
    (case command
      "dead" (print-rows (dead g))
      "why" (println (str/join "\n  -> " (map label (path (:edges g) (:app (:roots g)) t))))
      "callers" (print-rows (map (juxt (comp name #(get-in g [:defs % :area] :load)) label) (sort-by label (disj (reach (:rev g) [t]) t))))
      "callees" (print-rows (map (juxt (comp name #(get-in g [:defs % :area] :load)) label) (sort-by label (disj (reach (:edges g) [t]) t))))
      "ns-single" (print-rows (ns-single g))
      "dot" (print (dot g t))
      "edn" (prn (select-keys g [:edges :roots])))
    (shutdown-agents)))
