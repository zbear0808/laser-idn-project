(ns laser-show.test-runner
  "Entry point for the :test, :test-all, :test-timing, :test-integration and
   :test-ui aliases.

   Wraps cognitect.test-runner, so -d/-n/-r/-v/-i/-e work as usual, and adds:

   - name patterns: positional args select the tests whose ns/name contains
     any of them, ignoring case, e.g. `clj -M:test-ui:win tap-tempo`
   - --list: print the selected tests instead of running them
   - --shard K/N: of the selected tests, run only part K of N (see shard),
     so CI can run one suite as N jobs at the same time
   - --skip-dir: never load the namespaces in a directory. The unit aliases
     skip test/laser_show/ui_test, which needs the :test-ui classpath (TestFX).
   - --times-file FILE: where each test's time goes (default
     test-results/test-times.tsv): seconds<TAB>ns/name, slowest first, a
     test timed from its start to the next one's, so its :each fixture
     counts. The 5 slowest are printed after the run
   - selecting no tests is an error instead of a silent \"Ran 0 tests\",
     and so is an -n namespace that isn't in the -d dirs
   - a namespace that doesn't load is reported (\"Could not load …\") and
     fails the run, but the tests of the others still run
   - quiet output: no \"Testing <ns>\" lines; an error's trace stops at the
     test (trim-harness!); the logs go to a file (the test aliases'
     test-resources/logback-test.xml), whose path is printed as
     \"Log: …\" before and after the run, with a \">>> ns/test\" line where
     each test starts, so a hung run's last one names the test; a failing
     test's WARN and ERROR records are printed under its report
     (quiet-report). The newest 20 log files are kept
   - a Machine: line (test-support.machine) before a run of ^:timing or
     ^:performance tests, and after a red run
   - the rig file (state.persistent/default-rig-file) is a temp folder's,
     unless -Dlaser-show.rig-file says otherwise, and so is the add-ons
     folder (output.addons/addons-dir), unless -Dlaser-show.addons-dir does
     (test-support.isolation)
   - strict events, before any test loads (test-support.strict-events): a
     handler's or an effect's throw, which the app shows as a notice, goes
     on. A test that runs the event itself (event-handler, ordered-pipeline,
     dispatch! without an app), a seeded walk's step too, gets the throw;
     with an app mounted (the UI tests, probe-test) it reaches the agent's
     error handler, which logs it

   Directories are skipped here rather than with a default -r because
   cognitect.test-runner ORs -n with -r, so a fixed -r would stop `-n <ns>`
   from narrowing the run."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :as test]
            [clojure.tools.cli :as cli]
            [clojure.tools.logging :as log]
            [clojure.tools.namespace.find :as find]
            [cognitect.test-runner :as runner]
            [laser-show.test-support.isolation :as isolation]
            [laser-show.test-support.machine :as machine]
            [laser-show.test-support.strict-events :as strict-events])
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
  "On CI, each test's >>> line goes to the console too: a job that hangs
   until its timeout-minutes is cancelled, and its log file may not get
   uploaded, so the console's last >>> line is what names the hung test."
  (some? (System/getenv "CI")))

(defn- namespaces-in [dirs]
  (into (sorted-set) (mapcat #(find/find-namespaces-in-dir (io/file %))) dirs))

(defn- available-namespaces
  "Namespaces in the -d dirs minus the --skip-dir ones."
  [{:keys [dir skip-dir]}]
  (let [skipped (namespaces-in skip-dir)]
    (into (sorted-set) (remove skipped) (namespaces-in dir))))

(defn- candidate-namespaces
  "Of available, the namespaces -n/-r name, the way cognitect.test-runner
   narrows them (default: names ending in -test)."
  [{ns-syms :namespace ns-regexes :namespace-regex} available]
  (let [regexes (if (or (seq ns-syms) (seq ns-regexes))
                  ns-regexes
                  [#".*\-test$"])]
    (filter #(or (contains? ns-syms %)
                 (some (fn [re] (re-matches re (name %))) regexes))
            available)))

(defn- load-all
  "Requires each of nses. The ones that threw, as [[ns throwable] …]: one
   test file that doesn't compile mustn't stop a run of the others."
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
  "-i/-e: keep tests that have any -i metadata key and none of the -e ones.
   A test has its namespace's metadata keys as well as its own, so
   (ns ^:os-specific some-test) tags every test in it."
  [{:keys [include exclude]}]
  (fn [v]
    (let [m (merge (meta (:ns (meta v))) (meta v))]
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

(defn shard
  "Part k of n (1-based) of tests: every nth test, from the kth. The tests
   come sorted by namespace and line, so each part takes some of every
   namespace and the parts take about as long as each other, however slow
   one namespace is. Their sizes differ by one test at most."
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
  "Prints tests grouped by namespace. Expects them sorted by namespace."
  [tests]
  (doseq [group (partition-by (comp :ns meta) tests)]
    (println (str "  " (:ns (meta (first group)))))
    (doseq [v group]
      (println (str "    " (:name (meta v)))))))

(defn- timed?
  "A ^:timing or ^:performance test, by its own or its namespace's tag."
  [v]
  (let [m (merge (meta (:ns (meta v))) (meta v))]
    (or (:timing m) (:performance m))))

(defn- print-machine! []
  (let [busy (machine/other-busy-jvms)]
    (println (str "Machine: " (machine/describe busy)
                  (when (seq busy)
                    ". Not alone on the machine: timings from this run are not evidence (AGENTS.md, Parallel Agents)")))))

(defn- log-file
  "The test aliases' log file (test-resources/logback-test.xml), or nil
   under another logback configuration (a :dev REPL's)."
  []
  ;; logback sets the property as it configures itself, on first use
  (LoggerFactory/getILoggerFactory)
  (System/getProperty "laser-show.test-log"))

(defn- prune-logs!
  "Deletes all but the newest kept-logs .log files in log's folder. The
   names are timestamps, so they sort by age."
  [log]
  (when-let [dir (.getParentFile (.getAbsoluteFile (io/file log)))]
    (doseq [^File f (->> (.listFiles dir)
                         (filter #(str/ends-with? (.getName ^File %) ".log"))
                         (sort-by #(.getName ^File %) #(compare %2 %1))
                         (drop kept-logs))]
      (.delete f))))

(defn- warnings-buffer
  "logback-test.xml's WARNINGS appender, the last WARN and ERROR records,
   or nil under another configuration."
  ^CyclicBufferAppender []
  (let [factory (LoggerFactory/getILoggerFactory)]
    (when (instance? LoggerContext factory)
      (let [a (.getAppender (.getLogger ^LoggerContext factory Logger/ROOT_LOGGER_NAME) "WARNINGS")]
        (when (instance? CyclicBufferAppender a) a)))))

(defn- print-warnings
  "Prints the records in buffer, one line each."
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
  "Cuts the trace of t, and of each of its causes, at its first
   clojure.test$test_var frame: what is below it is clojure.test's,
   cognitect's and clojure.main's, the same in every error. Returns t."
  [^Throwable t]
  (doseq [^Throwable c (take-while some? (iterate #(.getCause ^Throwable %) t))]
    (let [frames (.getStackTrace c)
          own (take-while #(not (str/starts-with? (.getClassName ^StackTraceElement %) "clojure.test$test_var"))
                          frames)]
      (when (< (count own) (alength frames))
        (.setStackTrace c (into-array StackTraceElement own)))))
  t)

(defn- close-timing
  "times with its open test's time, to now, in :rows."
  [times now]
  (if-let [{:keys [test started]} (:open times)]
    (-> times
        (update :rows conj [test (/ (- now started) 1e9)])
        (dissoc :open))
    times))

(defn- start-timing
  "times with test's time starting now, the open one's ended."
  [times test now]
  (assoc (close-timing times now) :open {:test test :started now}))

(defn- quiet-report
  "clojure.test's report, bound around the run: the one hook for the test
   boundaries, which stop here rather than going on to report (the UI
   fixtures' wrappers of it pass them down to this). No Testing <ns> line;
   each test's start is logged as >>> ns/test instead (and printed, on CI:
   print-starts?), and starts its time in times (an atom of
   {:rows [[test seconds] …]}); a test that failed or errored gets what
   buffer (warnings-buffer, may be nil) holds from its start printed under
   it; an error's trace is trimmed (trim-harness!).

   A failure or error with no test open (ui-test.fixtures/skip-unmounted
   throws at :begin-test-var before passing it on, and
   report-unmount-errors! reports after :end-test-var) gets what was logged
   since the last test ended printed under it, and, when it names a test of
   its own in *testing-vars*, starts that test's time."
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
  "Writes rows ([test seconds] …) to path, slowest first, and returns them
   in that order."
  [path rows]
  (let [rows (sort-by second > rows)]
    (io/make-parents path)
    (spit path (apply str (for [[test seconds] rows] (format "%.3f\t%s\n" seconds test))))
    rows))

(defn- print-slowest [rows]
  (doseq [[i [test seconds]] (map-indexed vector (take 5 rows))]
    (println (format "%s%6.2fs %s" (if (zero? i) "Slowest: " "         ") seconds test))))

(defn- run-selected
  "Runs selected and returns the exit code: 1 when a test failed or a
   namespace in broken didn't load."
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
  "execute, once each -n namespace is known to be in available."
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

      ;; Only when fewer tests are selected than there are shards: the
      ;; other shards run them.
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
  "Lists or runs the selected tests and returns the process exit code."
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

(defn -main [& args]
  (System/setProperty strict-events/property "true")
  (isolation/isolate!)
  (let [{:keys [options arguments errors summary]} (cli/parse-opts args cli-options)]
    (cond
      errors (do (run! println errors)
                 (print-help summary)
                 (System/exit 1))
      (:test-help options) (print-help summary)
      :else (System/exit (execute options arguments)))))
