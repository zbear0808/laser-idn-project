(ns alias-sweep
  "Renames every alias in src, test and dev to the one :consistent-alias in
  .clj-kondo/config.edn names for its namespace.
  Run from the repo root:

    clj -Sdeps '{:deps {clj-kondo/clj-kondo {:mvn/version \"2026.10.26\"}}}' -M scripts/alias_sweep.clj

  It edits only the spans kondo's analysis reports: `:as old` in a require,
  `old/x` and `#'old/x`, and `::old/x`. It is idempotent. It refuses the run
  when two namespaces share a table alias, or a namespace outside the table
  uses one, and refuses a file whose aliases would name two namespaces. It
  skips namespaces whose :config-in-ns turns the linter off, and prints every
  `old/` left in a changed file (comments, strings, docstrings) to fix by hand."
  (:require [clj-kondo.core :as kondo]
            [clojure.edn :as edn]
            [clojure.string :as str]))

(def ^:private config-file ".clj-kondo/config.edn")

(def ^:private lint-paths ["src" "test" "dev"])

(defn- read-config []
  (edn/read-string (slurp config-file)))

(defn- exempt-namespaces [config]
  (->> (:config-in-ns config)
       (keep (fn [[ns-sym ns-config]]
               (when (= :off (get-in ns-config [:linters :consistent-alias :level]))
                 ns-sym)))
       set))

(defn- analyze []
  (:analysis (kondo/run! {:lint lint-paths
                          :parallel true
                          :config {:output {:format :edn}
                                   :analysis {:namespace-usages true
                                              :var-usages true
                                              :keywords true}}})))

(defn- table-problems [table namespace-usages]
  (let [shared (->> table (group-by val) (filter #(< 1 (count (val %)))) (map key))
        aliases (set (vals table))
        outside (->> namespace-usages
                     (filter #(and (aliases (:alias %)) (not (contains? table (:to %)))))
                     (map (juxt :alias :to :filename))
                     distinct)]
    (concat (map #(str "two namespaces in the table share the alias " %) shared)
            (map (fn [[a to file]] (str file ": " to " is aliased " a ", a table alias")) outside))))

(defn- line-starts [^String text]
  (->> (range (count text))
       (filter #(= \newline (.charAt text (int %))))
       (map inc)
       (cons 0)
       vec))

(defn- offset [starts row col]
  (+ (nth starts (dec row)) (dec col)))

(defn- edit-at [^String text starts {:keys [row col old new]}]
  (let [start (offset starts row col)
        prefix (first (filter #(.startsWith text (str % old) (int start)) ["" "#'" "::"]))]
    (when prefix
      {:start (+ start (count prefix)) :old old :new new})))

(defn- file-spans [table usages]
  (let [{nss :namespace-usages vars :var-usages kws :keywords} usages
        renamed (fn [ns-sym alias]
                  (when-let [canonical (get table ns-sym)]
                    (when (and alias (not= alias canonical))
                      {:old (str alias) :new (str canonical)})))]
    (concat
     (keep (fn [u] (some-> (renamed (:to u) (:alias u))
                           (assoc :row (:alias-row u) :col (:alias-col u))))
           nss)
     (keep (fn [u] (some-> (renamed (:to u) (:alias u))
                           (assoc :row (:name-row u) :col (:name-col u))))
           vars)
     (keep (fn [u] (some-> (renamed (:ns u) (:alias u))
                           (assoc :row (:row u) :col (:col u))))
           kws))))

(defn- final-aliases [table nss]
  (->> nss
       (filter :alias)
       (map (fn [u] [(get table (:to u) (:alias u)) (:to u)]))
       distinct
       (group-by first)))

(defn- leftovers [^String text olds]
  (for [[i line] (map-indexed vector (str/split-lines text))
        old olds
        :when (re-find (re-pattern (str "(?<![\\w.*+!?<>=/:-])" (java.util.regex.Pattern/quote old) "/")) line)]
    (str (inc i) " " old "/: " (str/trim line))))

(defn- sweep-file [table filename usages]
  (let [text (slurp filename)
        starts (line-starts text)
        aliases (final-aliases table (:namespace-usages usages))
        clashes (keep (fn [[a nss]] (when (< 1 (count nss)) a)) aliases)
        spans (distinct (filter :row (file-spans table usages)))
        edits (map #(edit-at text starts %) spans)
        mismatched (keep (fn [[s e]] (when-not e (str (:row s) ":" (:col s) " " (:old s))))
                         (map vector spans edits))]
    (cond
      (empty? spans) nil
      (seq clashes) {:refused (str "would alias two namespaces as " (str/join ", " clashes))}
      (seq mismatched) {:refused (str "text doesn't match kondo's span at " (str/join ", " mismatched))}
      :else
      (let [edits (distinct edits)
            new-text (reduce (fn [^String t {:keys [start old new]}]
                               (str (subs t 0 start) new (subs t (+ start (count old)))))
                             text
                             (sort-by :start > edits))
            olds (sort (remove #(contains? aliases (symbol %)) (distinct (map :old spans))))]
        (spit filename new-text)
        {:edits (count edits) :leftovers (leftovers new-text olds)}))))

(defn- by-file [analysis exempt]
  (let [group (fn [k] (group-by :filename (remove #(exempt (:from %)) (get analysis k))))
        nss (group :namespace-usages)
        vars (group :var-usages)
        kws (group :keywords)]
    (into (sorted-map)
          (for [f (distinct (concat (keys nss) (keys vars) (keys kws)))]
            [f {:namespace-usages (get nss f) :var-usages (get vars f) :keywords (get kws f)}]))))

(defn -main []
  (let [config (read-config)
        table (get-in config [:linters :consistent-alias :aliases])
        exempt (exempt-namespaces config)
        analysis (analyze)
        problems (table-problems table (remove #(exempt (:from %)) (:namespace-usages analysis)))]
    (when (seq problems)
      (run! println problems)
      (System/exit 1))
    (let [results (keep (fn [[f usages]] (some->> (sweep-file table f usages) (merge {:file f})))
                        (by-file analysis exempt))
          refused (filter :refused results)]
      (doseq [{:keys [file edits leftovers]} (remove :refused results)]
        (println (str file ": " edits " edits"))
        (doseq [l leftovers] (println (str "  left by hand " l))))
      (doseq [{:keys [file refused]} refused]
        (println (str file ": refused, " refused)))
      (println (str (count (remove :refused results)) " files changed, " (count refused) " refused"))
      (System/exit (if (seq refused) 1 0)))))

(-main)
