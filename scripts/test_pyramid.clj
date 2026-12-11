(ns test-pyramid
  "Where the test pyramid stands on its head, from clj-kondo's analysis and
  the call graph (scripts/callgraph.clj). Run from the repo root:

    clj -M:test-pyramid tests  [--times PATH] [--format text|edn] [--limit 20] [--all]
    clj -M:test-pyramid impure [--times PATH] [--format text|edn] [--limit 20] [--all]
    clj -M:test-pyramid leads  [--times PATH] [--format text|edn] [--limit 20]
    clj -M:test-pyramid why 'laser-show.backend.output-runtime/engine-status'
    clj -M:test-pyramid check

  A src var is impure when it has a marker (the config's :impure table; a
  use of a def that holds an atom or another :mutable value; that def
  itself; a fn name ending in !), or calls an impure src var. A test's
  machinery is the config's :machinery markers in the test, the test
  helpers it reaches and its namespace's fixtures. A test reaches the src
  vars it and its helpers call, and what they call in turn, stopping at
  :reach-stops (the event pipeline, the app and each domain's handle,
  which reach everything). A test with no machinery covers only what it
  reaches within :unit-depth calls of a fn.

  tests: each deftest with machinery, by its seconds times the share of
  what it reaches that is pure (event types it names count as pure: their
  handlers are), so a slow test that mostly reaches pure fns comes first.
  Its leads are the pure fns it reaches that no test calls directly and
  no test without machinery covers.

  impure: each src fn with markers, by how much of it is logic (its lines
  and pure callees over its marker lines and impure callees), weighted by
  its markers' kinds, times 1 + the seconds of the unmarked machinery
  tests that reach it over :slow-scale, and halved when a test calls it
  directly.

  leads: each pure src fn that only machinery tests reach (none calls it
  directly, and no test without machinery covers it), by its lines times
  those tests' seconds: logic that only long tests cover.

  why: a var's own markers, or the shortest call path to a var with some.

  check: the config's names that the tree no longer defines.

  --times is a TSV (seconds, a tab, ns/test) or a folder of them, such as
  CI's test-times-* artifacts, where a test's time is its slowest; default
  test-results/test-times.tsv. Rows the config's :dont-flag names (the
  safety stage, the IDN oracles, ^:timing tests) are left out, and with
  --all shown with the reason; a test the config's :marks name
  (^:os-specific) is shown, with its mark in a column. --limit 0 shows every row.
  --config names the config (scripts/test_pyramid.edn). The output is
  sorted: the same tree and inputs give the same bytes."
  (:require [callgraph :as cg]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str])
  (:import [java.io File]))

(defn read-config
  "The config at path: :callgraph (the call graph's config, from the
  root), :fn-definers, :mutable, the :impure and :machinery marker tables,
  :local-mutation, :kind-weights, :bang-kind, :slow-scale, :marks,
  :observers, :reach-stops, :unit-depth and :dont-flag."
  [path]
  (edn/read-string (slurp path)))

(def analysis-options
  "The analysis the call graph needs, and keywords, Java class uses,
  instance calls and each var's and namespace's metadata."
  (merge cg/analysis-options
         {:keywords true :java-class-usages true :instance-invocations true
          :var-definitions {:meta true} :namespace-definitions {:meta true}}))

(defn analyse
  "The call-graph config the config names and clj-kondo's analysis of the
  repo at root, as [cg-config analysis]."
  [root config]
  (let [cg-config (cg/read-config (str root "/" (:callgraph config)))]
    [cg-config (cg/analyse root cg-config analysis-options)]))

(defn- var-kind [table sym arity]
  (let [k (or (get-in table [:vars sym])
              (get-in table [:namespaces (some-> (namespace sym) symbol)]))]
    (if (map? k) (get k arity) k)))

(defn- class-kind [table {:keys [class method-name]}]
  (let [k (get-in table [:classes class])]
    (if (map? k)
      (or (get k method-name) (get k "*"))
      k)))

(defn- method-kind [table method]
  (some (fn [[re k]] (when (re-find (re-pattern re) method) k))
        (sort-by key (:methods table))))

(defn marker-sites
  "The sites in analysis a that table marks, as maps of :at (the node that
  holds the site, by user and held-by), :kind, :what and :line. A var's
  entry (its own, else its namespace's) is a kind, or a map of arity to
  kind; a class's is a kind, or a
  map of method name (\"*\" for any other) to kind; :methods maps a regex
  of an instance method's name to a kind."
  [a table user held-by]
  (concat
   (for [u (:var-usages a)
         :let [sym (cg/var-id (:to u) (:name u)) k (var-kind table sym (:arity u))]
         :when k]
     {:at (user u) :kind k :what sym :line (:row u)})
   (for [u (:java-class-usages a)
         :when (and (:row u) (not (:import u)))
         :let [k (class-kind table u) h (held-by u)]
         :when (and k h)]
     {:at h :kind k :what (symbol (:class u) (str (:method-name u))) :line (:row u)})
   (for [u (:instance-invocations a)
         :let [u (assoc u :row (:name-row u)) k (method-kind table (:method-name u)) h (held-by u)]
         :when (and k h)]
     {:at h :kind k :what (symbol (str "." (:method-name u))) :line (:row u)})))

(defn- lint-as [d]
  (:defined-by->lint-as d))

(defn- holders-of [a held-by var-syms classes]
  (set (concat (for [u (:var-usages a)
                     :when (var-syms (cg/var-id (:to u) (:name u)))
                     :let [h (held-by u)] :when h]
                 h)
               (for [u (:java-class-usages a)
                     :when (and (:row u) (not (:import u)) (classes (:class u)))
                     :let [h (held-by u)] :when h]
                 h))))

(defn- by-node [sites]
  (update-vals (group-by :at sites) #(vec (sort-by (juxt :line :kind (comp str :what)) (distinct %)))))

(defn- event-types [a]
  (for [[_ ks] (sort-by key (group-by :filename (:keywords a)))
        [k nxt] (partition 2 1 (sort-by (juxt :row :col) ks))
        :when (and (= 'event (:ns k)) (= "type" (:name k)) (:ns nxt))]
    {:from-var (:from-var k) :from (:from k) :row (:row k) :filename (:filename k)
     :event (keyword (str (:ns nxt)) (:name nxt))}))

(defn- src-markers [config a g defs user held-by src? fn-like?]
  (let [nodes (:nodes g)
        def-like? #(#{'clojure.core/def 'clojure.core/defonce} (lint-as (defs %)))
        makers (holders-of a held-by (get-in config [:mutable :vars]) (get-in config [:mutable :classes]))
        mutable (set (filter #(and (src? %) (def-like? %)) makers))
        local-makers (set (filter fn-like? makers))
        own (->> (marker-sites a (:impure config) user held-by)
                 (filter #(src? (:at %)))
                 (remove #(and (local-makers (:at %)) ((:local-mutation config) (:kind %)))))
        hidden (for [e (:edges g)
                     :when (and (src? (:from e)) (mutable (:to e)) (some cg/use-kinds (:kinds e)))]
                 {:at (:from e) :kind :hidden-state :what (:to e) :line (second (first (:sites e)))})
        made (for [v mutable] {:at v :kind :mutable-def :what v :line (get-in nodes [v :line])})
        banged (for [[id n] nodes
                     :when (and (src? id) (fn-like? id) (str/ends-with? (str (:name n)) "!"))]
                 {:at id :kind (:bang-kind config) :what id :line (:line n)})]
    (by-node (concat own hidden made banged))))

(defn- round2 [x]
  (/ (Math/round (* 100.0 x)) 100.0))

(defn- ratio [n d]
  (if (zero? d) 0.0 (round2 (/ (double n) d))))

(defn- dont-flag-test [config id meta scope ns-uses]
  (let [df (:dont-flag config)]
    (or (some (fn [[k reason]] (when (get meta k) reason)) (sort-by key (:test-meta df)))
        (get-in df [:test-namespaces (symbol (namespace id))])
        (some (fn [[used reason]] (when (some #(contains? (ns-uses %) used) scope) reason))
              (sort-by key (:test-uses df))))))

(defn read-times
  "Each test's seconds, by \"ns/name\", from the TSV at path, or from
  every test-times*.tsv under it when it is a folder, keeping a test's
  slowest. Empty when nothing is there."
  [path]
  (let [f (io/file path)
        files (cond (.isDirectory f) (sort-by str (filter #(re-matches #"test-times.*\.tsv" (.getName ^File %)) (file-seq f)))
                    (.exists f) [f]
                    :else [])]
    (reduce (fn [acc [secs t]] (update acc t (fnil max secs) secs))
            {}
            (for [file files
                  line (str/split-lines (slurp file))
                  :let [[s t] (str/split line #"\t")
                        secs (some-> s parse-double)]
                  :when (and t secs)]
              [secs t]))))

(defn near
  "The nodes adj reaches from starts within depth steps, a step being an
  edge into a node that step? holds for: other nodes, such as a def of
  data between two fns, cost nothing."
  [adj step? starts depth]
  (loop [dist (zipmap starts (repeat 0))
         todo (into clojure.lang.PersistentQueue/EMPTY starts)]
    (if-let [n (peek todo)]
      (let [d (dist n)
            nxt (for [v (adj n)
                      :let [dv (if (step? v) (inc d) d)]
                      :when (and (<= dv depth) (or (not (contains? dist v)) (< dv (dist v))))]
                  [v dv])]
        (recur (into dist nxt) (into (pop todo) (map first) nxt)))
      (set (keys dist)))))

(defn model
  "What the commands read, for the repo at root under config, with times
  (by read-times): the :graph; :markers, each src var's own markers;
  :impure, the src vars that are; :tests, each deftest with machinery as
  a map of :test, :file, :line, :secs, :machinery and :fixtures (marker
  sites), :calls (the src vars it and its helpers call), :reach, :near
  (what its calls reach within :unit-depth calls of a fn; a def on the
  way costs none), :events, :mark and :dont-flag; :unit-reach, the :near of the
  tests with no machinery; and :test-callers, each var's count of direct
  test callers."
  [root config times]
  (let [[cg-config a] (analyse root config)
        g (cg/graph root cg-config a)
        nodes (:nodes g)
        user (cg/user-of a)
        held-by (cg/holder a)
        defs (into {} (for [d (:var-definitions a)] [(cg/var-id (:ns d) (:name d)) d]))
        src? #(and (= :src (get-in nodes [% :origin])) (= :var (get-in nodes [% :kind])))
        test-node? #(= :test (get-in nodes [% :origin]))
        fn-like? #((:fn-definers config) (lint-as (defs %)))
        markers (src-markers config a g defs user held-by src? fn-like?)
        use-adj (cg/adjacency g cg/use-kinds)
        src-adj (into {} (for [[k vs] use-adj :when (src? k)] [k (set (filter src? vs))]))
        rev (reduce-kv (fn [m from tos] (reduce #(update %1 %2 (fnil conj #{}) from) m tos)) {} src-adj)
        impure (cg/reach rev (keys markers))
        test-adj (into {} (for [[k vs] use-adj] [k (set (filter test-node? vs))]))
        test-callers (frequencies (for [[k vs] use-adj :when (test-node? k) v vs :when (src? v)] v))
        stops (:reach-stops config)
        stop-res (map re-pattern (:var-patterns stops))
        stop? #(or (contains? (:vars stops) %)
                   (contains? (:namespaces stops) (symbol (namespace %)))
                   (some (fn [re] (re-find re (str %))) stop-res))
        step-adj #(remove stop? (src-adj %))
        machinery (by-node (marker-sites a (:machinery config) user held-by))
        mach-vars (set (keys (get-in config [:machinery :vars])))
        ns-uses (update-vals (group-by user (:var-usages a)) #(set (map :to %)))
        events (update-vals (group-by user (event-types a)) #(set (map :event %)))
        ns-meta (into {} (map (juxt :name :meta)) (:namespace-definitions a))
        tests (for [[id n] nodes
                    :when (and (test-node? id) (= 'clojure.test/deftest (lint-as (defs id))))
                    :let [own (cg/reach test-adj [id])
                          fixtures (remove own (cg/reach test-adj [(cg/load-id (:ns n))]))
                          own-sites (vec (mapcat machinery (sort-by str own)))
                          fixture-sites (vec (mapcat machinery (sort-by str fixtures)))
                          calls (->> (mapcat use-adj own) (filter src?)
                                     (remove mach-vars) (remove (:observers config)) set)
                          starts (remove stop? calls)
                          reach (cg/reach step-adj starts)
                          close (near step-adj fn-like? starts (:unit-depth config))
                          meta (merge (ns-meta (:ns n)) (:meta (defs id)))]]
                {:test id :file (:file n) :line (:line n) :secs (get times (str id) 0.0)
                 :machinery? (boolean (seq (concat own-sites fixture-sites)))
                 :machinery own-sites :fixtures fixture-sites
                 :calls calls :reach reach :near close
                 :events (set (mapcat events own))
                 :mark (some (fn [[k mark]] (when (get meta k) mark)) (sort-by key (:marks config)))
                 :dont-flag (dont-flag-test config id meta (into own fixtures) ns-uses)})]
    {:graph g :defs defs :config config :markers markers :impure impure
     :src-adj src-adj :fn-like? fn-like?
     :tests (vec (sort-by (comp str :test) (filter :machinery? tests)))
     :unit-reach (into #{} (comp (remove :machinery?) (mapcat :near)) tests)
     :test-callers test-callers}))

(defn- kind-counts [sites]
  (into (sorted-map) (frequencies (map :kind sites))))

(defn- slow-cover [tests]
  (reduce (fn [acc t]
            (reduce #(update %1 %2 (fnil (fn [[s ts]] [(+ s (:secs t)) (conj ts (:test t))]) [0.0 []])) acc (:reach t)))
          {}
          (remove :dont-flag tests)))

(defn- lead? [m id]
  (let [{:keys [impure fn-like? test-callers unit-reach]} m]
    (and (fn-like? id) (not (impure id)) (not (test-callers id)) (not (unit-reach id)))))

(defn- leads-of [m reach]
  (vec (sort-by str (filter #(lead? m %) reach))))

(defn test-rows
  "The machinery tests of model m, slowest that mostly reach pure fns
  first: :score (seconds times the pure share of what it reaches and the
  event types it names), :secs, :test, :file, :line, :machinery and
  :fixtures (kind to count), :calls and :reach (pure and impure counts),
  :events, :leads (the pure fns it reaches that no test calls directly
  and no test without machinery covers), :mark (the reason of the first
  of the config's :marks its metadata or its namespace's has: shown, not
  hidden) and :dont-flag."
  [m]
  (let [impure (:impure m)]
    (->> (for [{:keys [secs reach events calls] :as t} (:tests m)
               :let [pure-reach (count (remove impure reach))
                     share (ratio (+ pure-reach (count events)) (+ (count reach) (count events)))]]
           {:score (round2 (* secs share)) :secs secs :test (:test t) :file (:file t) :line (:line t)
            :machinery (kind-counts (:machinery t)) :fixtures (kind-counts (:fixtures t))
            :calls {:pure (count (remove impure calls)) :impure (count (filter impure calls))}
            :reach {:pure pure-reach :impure (- (count reach) pure-reach)}
            :events (vec (sort events))
            :leads (leads-of m reach)
            :mark (:mark t)
            :dont-flag (:dont-flag t)})
         (sort-by (juxt (comp - :score) (comp - :secs) (comp str :test))))))

(defn- dont-flag-src [config id file]
  (let [df (:dont-flag config)]
    (or (get-in df [:src-vars id]) (get-in df [:src-files file]))))

(defn impure-rows
  "The src fns of model m with markers (a name ending in ! alone isn't
  one here) but those the :impure table names, best candidates first: :score is (lines + 3 × pure callees)
  / (marker lines + impure callees), times its heaviest marker kind's
  weight (the config's :kind-weights), times 1 + :slow-secs / the
  config's :slow-scale, and halved when a test calls it directly. Each row also has :var, :file,
  :line, :lines, :markers (kind to count), :sites (each
  marker's [line kind what]), :pure-callees, :impure-callees, :tests (its
  direct test callers), :tested-pure (its pure callees a test calls),
  :slow-secs and :slow-tests (the machinery tests that reach it, but
  marked ones: a mark is a judgement call, and its time is its slowest
  OS's) and :dont-flag."
  [m]
  (let [{:keys [graph defs markers impure src-adj fn-like? config test-callers]} m
        cover (slow-cover (remove :mark (:tests m)))]
    (->> (for [[id all-sites] markers
               :let [sites (remove #(= (:bang-kind config) (:kind %)) all-sites)]
               :when (and (fn-like? id) (seq sites) (not (get-in config [:impure :vars id])))
               :let [n (get-in graph [:nodes id])
                     d (defs id)
                     lines (inc (- (:end-row d) (:row d)))
                     held (set (map :what (filter #(= :hidden-state (:kind %)) sites)))
                     callees (remove held (disj (set (src-adj id)) id))
                     pure (sort-by str (remove impure callees))
                     impure-callees (sort-by str (filter impure callees))
                     [secs ts] (get cover id [0.0 []])]]
           {:score (round2 (* (ratio (+ lines (* 3 (count pure))) (+ (count (distinct (map :line sites))) (count impure-callees)))
                              (apply max (map (:kind-weights config) (map :kind sites)))
                              (+ 1.0 (/ secs (:slow-scale config)))
                              (if (contains? test-callers id) 0.5 1.0)))
            :var id :file (:file n) :line (:line n) :lines lines
            :markers (kind-counts sites)
            :sites (mapv (juxt :line :kind :what) sites)
            :pure-callees (vec pure) :impure-callees (vec impure-callees)
            :tests (get test-callers id 0)
            :tested-pure (count (filter test-callers pure))
            :slow-secs (round2 secs) :slow-tests (count ts)
            :dont-flag (dont-flag-src config id (:file n))})
         (sort-by (juxt (comp - :score) (comp str :var))))))

(defn lead-rows
  "The pure src fns of model m that no test calls directly and no test
  without machinery covers, but machinery tests reach: :score (its lines
  times :secs, those tests' seconds), :var, :file, :line, :lines, :tests
  (how many reach it) and :slowest (the slowest of them)."
  [m]
  (let [{:keys [graph defs]} m
        secs-of (into {} (map (juxt :test :secs)) (:tests m))]
    (->> (for [[id [secs ts]] (slow-cover (:tests m))
               :when (lead? m id)
               :let [n (get-in graph [:nodes id]) d (defs id)]]
           (let [lines (inc (- (:end-row d) (:row d)))]
             {:score (round2 (* secs lines)) :secs (round2 secs) :var id :file (:file n) :line (:line n)
              :lines lines
              :tests (count ts)
              :slowest (first (sort-by (juxt (comp - secs-of) str) ts))}))
         (sort-by (juxt (comp - :score) (comp str :var))))))

(defn why
  "Why src var id of model m is impure: [:own sites] for its own markers,
  [:through path sites] for the shortest call path to a var with some, or
  nil when it is pure."
  [m id]
  (let [{:keys [markers impure src-adj]} m]
    (cond (markers id) [:own (markers id)]
          (impure id) (let [dist (cg/walk src-adj id nil)
                            target (first (sort-by (juxt dist str) (filter markers (keys dist))))]
                        [:through (cg/path src-adj [id] target) (markers target)]))))

(defn stale-config
  "The names in model m's config that the tree doesn't define, sorted: a
  var or namespace counts when its namespace's first segment is one of
  the tree's (so a library's names are left alone), and a file under
  :dont-flag :src-files when the graph has no node in it."
  [m]
  (let [{:keys [graph config]} m
        nodes (:nodes graph)
        nss (set (map (comp str :ns) (vals nodes)))
        files (set (map :file (vals nodes)))
        ours? (set (map #(first (str/split % #"\.")) nss))
        mine? #(ours? (first (str/split (str %) #"\.")))
        vars (concat (keys (get-in config [:impure :vars])) (keys (get-in config [:machinery :vars]))
                     (:observers config) (get-in config [:reach-stops :vars])
                     (keys (get-in config [:dont-flag :src-vars])))
        namespaces (concat (keys (get-in config [:impure :namespaces])) (keys (get-in config [:machinery :namespaces]))
                           (get-in config [:reach-stops :namespaces]) (keys (get-in config [:dont-flag :test-namespaces]))
                           (keys (get-in config [:dont-flag :test-uses])))]
    (vec (sort (concat (for [v vars :when (and (mine? (namespace v)) (not (nodes v)))] (str v))
                       (for [n namespaces :when (and (mine? n) (not (nss (str n))))] (str n))
                       (for [f (keys (get-in config [:dont-flag :src-files])) :when (not (files f))] f))))))

(defn- counts-str [m]
  (str/join " " (for [[k v] m] (str (name k) ":" v))))

(defn- names-str [syms limit]
  (str/join " " (concat (take limit (map str syms))
                        (when (> (count syms) limit) [(str "+" (- (count syms) limit))]))))

(defn- pad [s width]
  (str s (apply str (repeat (- width (count s)) " "))))

(defn- aligned [header rows]
  (let [all (cons header rows)
        widths (apply map (fn [& cells] (apply max (map count cells))) (map butlast all))]
    (str/join (for [r all]
                (str (str/trimr (str/join "  " (concat (map pad (butlast r) widths) [(last r)]))) "\n")))))

(defn- fmt [x]
  (format "%.2f" (double x)))

(defn- file-line [r]
  (str (:file r) ":" (:line r)))

(defn- flagged [s r]
  (str s (when-let [df (:dont-flag r)] (str " [" df "]"))))

(defn- test-text [rows]
  (aligned ["score" "secs" "file:line" "test" "machinery" "fixtures" "reach p/i" "events" "mark" "leads"]
           (for [r rows]
             [(fmt (:score r)) (fmt (:secs r)) (file-line r) (str (:test r))
              (counts-str (:machinery r)) (str/join "," (map name (keys (:fixtures r))))
              (str (get-in r [:reach :pure]) "/" (get-in r [:reach :impure]))
              (str (count (:events r)))
              (or (:mark r) "-")
              (flagged (names-str (:leads r) 3) r)])))

(defn- impure-text [rows]
  (aligned ["score" "file:line" "var" "markers" "lines" "callees p/i" "tests" "slow s" "sites"]
           (for [r rows]
             [(fmt (:score r)) (file-line r) (str (:var r))
              (counts-str (:markers r)) (str (:lines r))
              (str (count (:pure-callees r)) "/" (count (:impure-callees r)))
              (str (:tests r) "+" (:tested-pure r))
              (str (fmt (:slow-secs r)) "/" (:slow-tests r))
              (flagged (str/join " " (for [[line k what] (take 2 (:sites r))] (str line ":" (name k) ":" what))) r)])))

(defn- lead-text [rows]
  (aligned ["score" "secs" "file:line" "var" "lines" "tests" "slowest"]
           (for [r rows]
             [(fmt (:score r)) (fmt (:secs r)) (file-line r) (str (:var r)) (str (:lines r)) (str (:tests r)) (str (:slowest r))])))

(defn- edn-lines [rows]
  (str "[\n" (str/join (for [r rows] (str " " (pr-str r) "\n"))) "]\n"))

(defn- parse-args [args]
  (loop [opts {:positional []} [a & more :as all] args]
    (cond (empty? all) opts
          (= a "--all") (recur (assoc opts :all true) more)
          (#{"--times" "--format" "--limit" "--config"} a) (recur (assoc opts (keyword (subs a 2)) (first more)) (rest more))
          :else (recur (update opts :positional conj a) more))))

(def defaults
  "The options a command line leaves out."
  {:config "scripts/test_pyramid.edn" :times "test-results/test-times.tsv" :format "text" :limit "20"})

(defn- shown [opts rows]
  (let [limit (parse-long (:limit opts))]
    (cond->> (if (:all opts) rows (remove :dont-flag rows))
      (pos? limit) (take limit))))

(defn- under [root path]
  (if (.isAbsolute (io/file path)) path (str root "/" path)))

(defn report
  "What command prints for the repo at root under opts (the command
  line's, over defaults)."
  [root command opts]
  (let [m (model root (read-config (under root (:config opts))) (read-times (under root (:times opts))))
        out (fn [rows text] (if (= "edn" (:format opts)) (edn-lines rows) (text rows)))]
    (case command
      "tests" (out (shown opts (test-rows m)) test-text)
      "impure" (out (shown opts (impure-rows m)) impure-text)
      "leads" (out (shown opts (lead-rows m)) lead-text)
      "check" (str/join (for [s (stale-config m)] (str s " is in the config but not the tree\n")))
      "why" (let [id (symbol (first (:positional opts)))
                  [how a b] (why m id)
                  site-lines #(str/join (for [s %] (str "  " (:line s) " " (name (:kind s)) " " (:what s) "\n")))]
              (case how
                :own (str id " has its own markers:\n" (site-lines a))
                :through (str (str/join " -> " a) ", whose last has:\n" (site-lines b))
                (str id " is pure, or not a src var\n"))))))

(defn -main
  "Runs a command: tests, impure, leads, why or check."
  [command & args]
  (print (report "." command (merge defaults (parse-args args))))
  (flush)
  (shutdown-agents))
