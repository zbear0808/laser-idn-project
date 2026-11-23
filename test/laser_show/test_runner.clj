(ns laser-show.test-runner
  "Entry point for the :test, :test-all, :test-timing, :test-integration and
   :test-ui aliases.

   Wraps cognitect.test-runner, so -d/-n/-r/-v/-i/-e work as usual, and adds:

   - name patterns: positional args select the tests whose ns/name contains
     any of them, ignoring case, e.g. `clj -M:test-ui:win tap-tempo`
   - --list: print the selected tests instead of running them
   - --skip-dir: never load the namespaces in a directory. The unit aliases
     skip test/laser_show/ui_test, which needs the :test-ui classpath (TestFX).
   - --shard I/N: only the I-th of N shards of the namespaces (shard-split),
     for CI jobs that run a suite in parallel, e.g.
     `clj -M:test-ui:mac-arm:test-ui-headless --shard 2/4`; with --list it
     shows that shard's tests
   - selecting no tests is an error instead of a silent \"Ran 0 tests\"
   - the rig file (state.persistent/default-rig-file) is a temp folder's,
     unless -Dlaser-show.rig-file says otherwise
   - so is the add-ons folder (output.addons/addons-dir), unless
     -Dlaser-show.addons-dir says otherwise

   Directories are skipped here rather than with a default -r because
   cognitect.test-runner ORs -n with -r, so a fixed -r would stop `-n <ns>`
   from narrowing the run."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.cli :as cli]
            [clojure.tools.namespace.find :as find]
            [cognitect.test-runner :as runner])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(defn- accumulate [m k v]
  (update m k (fnil conj #{}) v))

(defn- parse-shard
  "\"i/n\" as [i n], or nil unless 1 <= i <= n."
  [s]
  (when-let [[_ i n] (re-matches #"(\d+)/(\d+)" (str s))]
    (let [i (parse-long i) n (parse-long n)]
      (when (<= 1 i n) [i n]))))

(def ^:private cli-options
  (conj runner/cli-options
        ["-l" "--list" "List the selected tests instead of running them."]
        [nil "--skip-dir DIRNAME" "Directory whose namespaces are never loaded."
         :parse-fn str
         :assoc-fn accumulate]
        [nil "--shard I/N" "Only shard I of N (1-based): see shard-split."
         :parse-fn parse-shard
         :validate [some? "--shard takes I/N with 1 <= I <= N, e.g. --shard 2/4"]]))

(defn- namespaces-in [dirs]
  (into (sorted-set) (mapcat #(find/find-namespaces-in-dir (io/file %))) dirs))

(defn- candidate-namespaces
  "Namespaces in the -d dirs minus the --skip-dir ones, narrowed by -n/-r
   the way cognitect.test-runner does it (default: names ending in -test)."
  [{:keys [dir skip-dir] ns-syms :namespace ns-regexes :namespace-regex}]
  (let [skipped (namespaces-in skip-dir)
        regexes (if (or (seq ns-syms) (seq ns-regexes))
                  ns-regexes
                  [#".*\-test$"])]
    (->> (namespaces-in dir)
         (remove skipped)
         (filter #(or (contains? ns-syms %)
                      (some (fn [re] (re-matches re (name %))) regexes))))))

(defn- test-vars [nses]
  (->> nses
       (mapcat (comp vals ns-publics))
       (filter (comp :test meta))
       (sort-by (fn [v]
                  (let [{test-ns :ns line :line} (meta v)]
                    [(str test-ns) (or line 0)])))))

(defn shard-split
  "Split namespaces n ways for --shard: test-counts is {namespace number of
   tests}; returns a vector of n sets of namespaces. Largest first (ties by
   name), each namespace goes to the shard with the fewest tests so far (ties
   to the first), so the shards' test counts come out about even. It depends
   on test-counts alone, so every shard of a run, given the same namespaces,
   computes the same split: each namespace is in exactly one shard, a new one
   too, with no list to keep."
  [test-counts n]
  (->> test-counts
       (sort-by (fn [[ns-sym c]] [(- c) (str ns-sym)]))
       (reduce (fn [{:keys [totals] :as acc} [ns-sym c]]
                 (let [i (first (sort-by (fn [i] [(nth totals i) i]) (range n)))]
                   (-> acc
                       (update-in [:shards i] conj ns-sym)
                       (update-in [:totals i] + c))))
               {:shards (vec (repeat n #{})) :totals (vec (repeat n 0))})
       :shards))

(defn- in-shard
  "The namespaces of nses in shard [i n] (shard-split)."
  [[i n] nses]
  (let [shard (nth (shard-split (into {} (map (juxt identity #(count (test-vars [%])))) nses) n)
                   (dec i))]
    (filterv shard nses)))

(defn- tag-filter
  "-i/-e: keep tests that have any -i metadata key and none of the -e ones."
  [{:keys [include exclude]}]
  (fn [v]
    (let [m (meta v)]
      (and (or (empty? include) (some m include))
           (not-any? m exclude)))))

(defn- name-filter
  "-v and name patterns. Without either, every test passes."
  [{vars :var} patterns]
  (if (or (seq vars) (seq patterns))
    (let [chosen (set (keep resolve vars))
          patterns (mapv str/lower-case patterns)]
      (fn [v]
        (or (contains? chosen v)
            (let [full-name (str/lower-case (str (symbol v)))]
              (some #(str/includes? full-name %) patterns)))))
    (constantly true)))

(defn- describe [selected eligible patterns]
  (let [n (count eligible)]
    (str (when (< (count selected) n)
           (str (count selected) " of "))
         n (if (= 1 n) " test" " tests")
         (when (seq patterns)
           (str " matching " (str/join ", " (map pr-str patterns)))))))

(defn- print-tests
  "Prints tests grouped by namespace. Expects them sorted by namespace."
  [tests]
  (doseq [group (partition-by (comp :ns meta) tests)]
    (println (str "  " (:ns (meta (first group)))))
    (doseq [v group]
      (println (str "    " (:name (meta v)))))))

(defn- execute
  "Lists or runs the selected tests and returns the process exit code."
  [options patterns]
  (let [dirs (or (:dir options) #{"test"})
        all-nses (candidate-namespaces (assoc options :dir dirs))
        _ (run! require all-nses)
        nses (cond->> all-nses (:shard options) (in-shard (:shard options)))
        unresolved (remove resolve (:var options))
        eligible (filterv (tag-filter options) (test-vars nses))
        selected (filterv (name-filter options patterns) eligible)]
    (when-let [[i n] (:shard options)]
      (println (str "Shard " i "/" n ": " (count nses) " of " (count all-nses) " namespaces, "
                    (count eligible) (if (= 1 (count eligible)) " test" " tests"))))
    (cond
      (seq unresolved)
      (do (println "Could not resolve test var(s):" (str/join ", " unresolved))
          (println "-v needs a fully qualified name (some.ns-test/some-test)."
                   "To match part of a name, pass it without -v.")
          1)

      (empty? selected)
      (do (println (str "No tests selected"
                        (when (seq patterns)
                          (str " by " (str/join ", " (map pr-str patterns))))
                        ". Use --list without a pattern to see all tests."))
          1)

      (:list options)
      (do (println (str (describe selected eligible patterns) ":"))
          (print-tests selected)
          0)

      :else
      (do (when (or (seq (:var options)) (seq patterns))
            (println (str "Selected " (describe selected eligible patterns) ":"))
            (print-tests selected))
          (let [{:keys [fail error]}
                (runner/test {:dir dirs
                              :namespace (set (map (comp ns-name :ns meta) selected))
                              :var (set (map symbol selected))})]
            (if (zero? (+ fail error)) 0 1))))))

(defn- print-help [summary]
  (println "\nUSAGE:\n")
  (println "  clj -M:<test alias> [options] [name-pattern ...]\n")
  (println "Name patterns select the tests whose namespace/name contains any of them,")
  (println "ignoring case. For example:\n")
  (println "  clj -M:test-ui:win tap-tempo    UI tests with \"tap-tempo\" in the name")
  (println "  clj -M:test-ui:win --list       list the UI tests without running them")
  (println "  clj -M:win:test history         unit tests with \"history\" in the name")
  (println "  clj -M:test-ui:win --shard 2/4  the second of four shards of the UI tests\n")
  (println summary)
  (println "\nAll options may be repeated for a logical OR effect.")
  (println "If neither -n nor -r is supplied, namespaces ending in '-test' are used."))

(defn- isolate-rig-file!
  "Point the JVM property laser-show.rig-file (state.persistent/default-rig-file)
   at a fresh temp folder unless it is set, so no test can reach the user's
   own rig file (~/LaserShowProjects/rig.edn)."
  []
  (when (str/blank? (System/getProperty "laser-show.rig-file"))
    (let [dir (.toFile (Files/createTempDirectory "laser-show-test-rig" (make-array FileAttribute 0)))]
      (.deleteOnExit dir)
      (System/setProperty "laser-show.rig-file" (str (io/file dir "rig.edn"))))))

(defn- isolate-addons-dir!
  "Point the JVM property laser-show.addons-dir (output.addons/addons-dir) at
   a fresh temp folder unless it is set, so no test can reach the user's own
   add-ons (~/LaserShowProjects/addons). The folder itself isn't made: a
   missing one is what a machine without add-ons has."
  []
  (when (str/blank? (System/getProperty "laser-show.addons-dir"))
    (let [dir (.toFile (Files/createTempDirectory "laser-show-test-addons" (make-array FileAttribute 0)))]
      (.deleteOnExit dir)
      (System/setProperty "laser-show.addons-dir" (str (io/file dir "addons"))))))

(defn -main [& args]
  (isolate-rig-file!)
  (isolate-addons-dir!)
  (let [{:keys [options arguments errors summary]} (cli/parse-opts args cli-options)]
    (cond
      errors (do (run! println errors)
                 (print-help summary)
                 (System/exit 1))
      (:test-help options) (print-help summary)
      :else (System/exit (execute options arguments)))))
