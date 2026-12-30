(ns laser-show.test-runner
  "The :test, :test-timing and :test-ui aliases' runner, around
   cognitect.test-runner (-d -n -r -v -i -e) with name patterns, --list,
   --shard K/N, --skip-dir and --times-file; no tests selected or an unloadable
   namespace fails; quiet output with the log in a file; a Machine: line; the
   user's files isolated and strict events on before any test loads."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :as test]
            [clojure.tools.cli :as cli]
            [clojure.tools.logging :as log]
            [clojure.tools.namespace.find :as ns-find]
            [cognitect.test-runner :as runner]
            [laser-show.test-support.isolation :as isolation]
            [laser-show.test-support.machine :as machine]
            [laser-show.test-support.strict-events :as strict])
  (:import [ch.qos.logback.classic Logger LoggerContext]
           [ch.qos.logback.classic.spi ILoggingEvent IThrowableProxy]
           [ch.qos.logback.core.read CyclicBufferAppender]
           [java.io File]
           [org.slf4j LoggerFactory]))

(defn- accumulate [m k v]
  (update m k (fnil conj #{}) v))

(defn- parse-shard [s]
  (when-let [[_ k n] (re-matches #"(\d+)/(\d+)" s)]
    [(parse-long k) (parse-long n)]))

(def ^:private cli-options
  (conj runner/cli-options
        ["-l" "--list" "List the selected tests instead of running them."]
        [nil "--shard K/N" "Run only part K of N of the selected tests, e.g. 2/4."
         :parse-fn parse-shard
         :validate [(fn [[k n]] (and k n (<= 1 k n))) "Must be K/N with 1 <= K <= N, e.g. 2/4."]]
        [nil "--skip-dir DIRNAME" "Directory whose namespaces are never loaded."
         :parse-fn str
         :assoc-fn accumulate]
        [nil "--times-file FILE" "Where each test's time goes (default test-results/test-times.tsv)."]))

(def ^:private default-times-file "test-results/test-times.tsv")

(def ^:private kept-logs 20)

(def ^:private print-starts?
  (some? (System/getenv "CI")))

(defn- namespaces-in [dirs]
  (into (sorted-set) (mapcat #(ns-find/find-namespaces-in-dir (io/file %))) dirs))

(defn- available-namespaces
  [{:keys [dir skip-dir]}]
  (let [skipped (namespaces-in skip-dir)]
    (into (sorted-set) (remove skipped) (namespaces-in dir))))

(defn- candidate-namespaces
  [{ns-syms :namespace ns-regexes :namespace-regex} available]
  (let [regexes (if (or (seq ns-syms) (seq ns-regexes))
                  ns-regexes
                  [#".*\-test$"])]
    (filter #(or (contains? ns-syms %)
                 (some (fn [re] (re-matches re (name %))) regexes))
            available)))

(defn- load-all
  [nses]
  (into [] (keep (fn [ns] (try (require ns) nil (catch Throwable t [ns t])))) nses))

(defn- print-broken [broken]
  (doseq [[ns t] broken]
    (println (str "Could not load " ns ": " (ex-message t)
                  (some->> (ex-cause t) ex-message (str " "))))))

(defn- test-vars [nses]
  (->> nses
       (mapcat (comp vals ns-publics))
       (filter (comp :test meta))
       (sort-by (fn [v]
                  (let [{test-ns :ns line :line} (meta v)]
                    [(str test-ns) (or line 0)])))))

(defn- tag-filter
  [{:keys [include exclude]}]
  (fn [v]
    (let [m (merge (meta (:ns (meta v))) (meta v))]
      (and (or (empty? include) (some m include))
           (not-any? m exclude)))))

(defn- name-filter
  [{vars :var} patterns]
  (if (or (seq vars) (seq patterns))
    (let [chosen (set (keep resolve vars))
          patterns (mapv str/lower-case patterns)]
      (fn [v]
        (or (contains? chosen v)
            (let [full-name (str/lower-case (str (symbol v)))]
              (some #(str/includes? full-name %) patterns)))))
    (constantly true)))

(defn shard
  "Part k of n (1-based) of tests, sorted by namespace and line: every nth
   from the kth, so each part takes some of every namespace; sizes differ by
   one at most."
  [tests k n]
  (into [] (comp (drop (dec k)) (take-nth n)) tests))

(defn- describe [selected eligible patterns [k n]]
  (let [total (count eligible)]
    (str (when (< (count selected) total)
           (str (count selected) " of "))
         total (if (= 1 total) " test" " tests")
         (when (seq patterns)
           (str " matching " (str/join ", " (map pr-str patterns))))
         (when k
           (str ", shard " k "/" n)))))

(defn- print-tests
  [tests]
  (doseq [group (partition-by (comp :ns meta) tests)]
    (println (str "  " (:ns (meta (first group)))))
    (doseq [v group]
      (println (str "    " (:name (meta v)))))))

(defn- timed?
  [v]
  (let [m (merge (meta (:ns (meta v))) (meta v))]
    (or (:timing m) (:performance m))))

(defn- print-machine! []
  (let [busy (machine/other-busy-jvms)]
    (println (str "Machine: " (machine/describe busy)
                  (when (seq busy)
                    ". Not alone on the machine: timings from this run are not evidence (AGENTS.md, Parallel Agents)")))))

(defn- log-file
  []
  (LoggerFactory/getILoggerFactory)
  (System/getProperty "laser-show.test-log"))

(defn- prune-logs!
  [log]
  (when-let [dir (.getParentFile (.getAbsoluteFile (io/file log)))]
    (doseq [^File f (->> (.listFiles dir)
                         (filter #(str/ends-with? (.getName ^File %) ".log"))
                         (sort-by #(.getName ^File %) #(compare %2 %1))
                         (drop kept-logs))]
      (.delete f))))

(defn- warnings-buffer
  ^CyclicBufferAppender []
  (let [factory (LoggerFactory/getILoggerFactory)]
    (when (instance? LoggerContext factory)
      (let [a (.getAppender (.getLogger ^LoggerContext factory Logger/ROOT_LOGGER_NAME) "WARNINGS")]
        (when (instance? CyclicBufferAppender a) a)))))

(defn- print-warnings
  [^CyclicBufferAppender buffer]
  (when (pos? (.getLength buffer))
    (test/with-test-out
      (println "  logged meanwhile:")
      (dotimes [i (.getLength buffer)]
        (let [^ILoggingEvent e (.get buffer i)
              ^IThrowableProxy t (.getThrowableProxy e)]
          (println (str "    " (.getLevel e) " " (.getLoggerName e) " - " (.getFormattedMessage e)
                        (when t (str " (" (.getClassName t) ": " (.getMessage t) ")")))))))))

(defn- trim-harness!
  [^Throwable t]
  (doseq [^Throwable c (take-while some? (iterate #(.getCause ^Throwable %) t))]
    (let [frames (.getStackTrace c)
          own (take-while #(not (str/starts-with? (.getClassName ^StackTraceElement %) "clojure.test$test_var"))
                          frames)]
      (when (< (count own) (alength frames))
        (.setStackTrace c (into-array StackTraceElement own)))))
  t)

(defn- close-timing
  [times now]
  (if-let [{:keys [test started]} (:open times)]
    (-> times
        (update :rows conj [test (/ (- now started) 1e9)])
        (dissoc :open))
    times))

(defn- start-timing
  [times test now]
  (assoc (close-timing times now) :open {:test test :started now}))

(defn- quiet-report
  [report ^CyclicBufferAppender buffer times]
  (let [failed? (volatile! false)
        in-test? (volatile! false)
        warnings! (fn []
                    (when buffer
                      (print-warnings buffer)
                      (.reset buffer)))
        problem! (fn [m]
                   (if @in-test?
                     (do (vreset! failed? true) (report m))
                     (let [v (first test/*testing-vars*)
                           test (some-> v symbol)]
                       (when (and test (not= test (:test (:open @times))))
                         (swap! times start-timing test (System/nanoTime)))
                       (report m)
                       (warnings!))))]
    (fn [m]
      (case (:type m)
        (:begin-test-ns :end-test-ns) (swap! times close-timing (System/nanoTime))
        :begin-test-var (let [test (symbol (:var m))]
                          (swap! times start-timing test (System/nanoTime))
                          (log/info ">>>" test)
                          (when print-starts? (test/with-test-out (println ">>>" test)))
                          (vreset! failed? false)
                          (vreset! in-test? true)
                          (when buffer (.reset buffer)))
        :end-test-var (do (vreset! in-test? false)
                          (if @failed? (warnings!) (when buffer (.reset buffer))))
        :fail (problem! m)
        :error (problem! (cond-> m (instance? Throwable (:actual m)) (update :actual trim-harness!)))
        (report m)))))

(defn- write-times!
  [path rows]
  (let [rows (sort-by second > rows)]
    (io/make-parents path)
    (spit path (apply str (for [[test seconds] rows] (format "%.3f\t%s\n" seconds test))))
    rows))

(defn- print-slowest [rows]
  (doseq [[i [test seconds]] (map-indexed vector (take 5 rows))]
    (println (format "%s%6.2fs %s" (if (zero? i) "Slowest: " "         ") seconds test))))

(defn- run-selected
  [options dirs selected selected-line broken]
  (let [log (log-file)
        times (atom {:rows []})
        times-file (or (:times-file options) default-times-file)]
    (when log (prune-logs! log))
    (when (or selected-line log)
      (println (str/join " " (remove nil? [selected-line (some->> log (str "Log: "))]))))
    (when (some timed? selected) (print-machine!))
    (let [{:keys [fail error]}
          (binding [test/report (quiet-report test/report (warnings-buffer) times)]
            (runner/test {:dir dirs
                          :namespace (set (map (comp ns-name :ns meta) selected))
                          :var (set (map symbol selected))}))
          red? (pos? (+ fail error (count broken)))]
      (when (seq broken)
        (println (str (count broken) " namespace(s) could not load (above): "
                      (str/join ", " (map first broken)))))
      (when red? (print-machine!))
      (print-slowest (write-times! times-file (:rows (swap! times close-timing (System/nanoTime)))))
      (println (str/join "  " (remove nil? [(some->> log (str "Log: ")) (str "Times: " times-file)])))
      (if red? 1 0))))

(defn- execute-loaded
  [options patterns dirs available]
  (let [nses (candidate-namespaces options available)
        broken (load-all nses)
        _ (print-broken broken)
        nses (remove (set (map first broken)) nses)
        unresolved (remove resolve (:var options))
        eligible (filterv (tag-filter options) (test-vars nses))
        matched (filterv (name-filter options patterns) eligible)
        [k n :as part] (:shard options)
        selected (if part (shard matched k n) matched)]
    (cond
      (seq unresolved)
      (do (println "Could not resolve test var(s):" (str/join ", " unresolved))
          (println "-v needs a fully qualified name (some.ns-test/some-test)."
                   "To match part of a name, pass it without -v.")
          1)

      (empty? matched)
      (do (println (str "No tests selected"
                        (when (seq patterns)
                          (str " by " (str/join ", " (map pr-str patterns))))
                        ". Use --list without a pattern to see all tests."))
          1)

      (empty? selected)
      (do (println (str "Shard " k "/" n " has no tests: "
                        (describe matched eligible patterns nil) " in all."))
          (if (seq broken) 1 0))

      (:list options)
      (do (println (str (describe selected eligible patterns part) ":"))
          (print-tests selected)
          (if (seq broken) 1 0))

      :else
      (run-selected options dirs selected
                    (when (or (seq (:var options)) (seq patterns) part)
                      (str "Selected " (describe selected eligible patterns part) "."))
                    broken))))

(defn- execute
  [options patterns]
  (let [dirs (or (:dir options) #{"test"})
        available (available-namespaces (assoc options :dir dirs))
        unknown (remove available (:namespace options))]
    (if (seq unknown)
      (do (println (str "No test namespace " (str/join ", " unknown) " in " (str/join ", " dirs)
                        (when (seq (:skip-dir options))
                          (str " (skipping " (str/join ", " (:skip-dir options)) ")"))
                        "."))
          1)
      (execute-loaded options patterns dirs available))))

(defn- print-help [summary]
  (println "\nUSAGE:\n")
  (println "  clj -M:<test alias> [options] [name-pattern ...]\n")
  (println "Name patterns select the tests whose namespace/name contains any of them,")
  (println "ignoring case. For example:\n")
  (println "  clj -M:test-ui:win tap-tempo    UI tests with \"tap-tempo\" in the name")
  (println "  clj -M:test-ui:win --list       list the UI tests without running them")
  (println "  clj -M:test-ui:win --shard 2/4  the second of 4 parts of the UI tests")
  (println "  clj -M:win:test history         unit tests with \"history\" in the name\n")
  (println summary)
  (println "\nAll options may be repeated for a logical OR effect.")
  (println "If neither -n nor -r is supplied, namespaces ending in '-test' are used."))

(defn run
  "Run the tests the command line args select; the exit status. The caller isolates the
   user's files and turns strict events on first."
  [args]
  (let [{:keys [options arguments errors summary]} (cli/parse-opts args cli-options)]
    (cond
      errors (do (run! println errors)
                 (print-help summary)
                 1)
      (:test-help options) (do (print-help summary) 0)
      :else (execute options arguments))))

(defn -main [& args]
  (System/setProperty strict/property "true")
  (isolation/isolate!)
  (System/exit (run args)))
