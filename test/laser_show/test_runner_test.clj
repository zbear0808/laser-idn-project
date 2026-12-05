(ns laser-show.test-runner-test
  (:require [clojure.string :as str]
            [clojure.test :as t :refer [deftest is testing]]
            [laser-show.test-runner :as runner]
            [laser-show.test-support.strict-events :as strict])
  (:import [ch.qos.logback.classic Level LoggerContext]
           [ch.qos.logback.classic.spi LoggingEvent]
           [ch.qos.logback.core.read CyclicBufferAppender]
           [java.io File]))

(defn- quick-sample "A var for quiet-report to be told about." [])
(defn- quick-sample-2 "Another." [])

(deftest tests-run-with-strict-events-test
  (is (Boolean/getBoolean strict/property)
      (str "-main turns strict events on before it loads a test, so a test that runs an event itself gets its throw"
           " (events/core.clj strict-events?); run the tests through the runner")))

(deftest every-test-is-in-exactly-one-shard-test
  (doseq [total [0 1 3 4 5 17 355]
          n [1 2 3 4 5]]
    (testing (str total " tests in " n " shards")
      (let [tests (vec (range total))
            parts (mapv #(runner/shard tests % n) (range 1 (inc n)))
            sizes (map count parts)]
        (is (= tests (sort (apply concat parts))))
        (is (<= (- (apply max sizes) (apply min sizes)) 1))))))

(deftest a-shard-takes-every-nth-test-test
  (is (= [1 5 9] (runner/shard (range 12) 2 4)))
  (is (= [0 4 8] (runner/shard (range 12) 1 4)))
  (is (= [] (runner/shard (range 2) 3 4))))

(deftest a-namespace-tag-tags-each-of-its-tests-test
  (let [tagged-ns (doto (create-ns 'laser-show.test-runner-test.tagged-ns)
                    (alter-meta! assoc :os-specific true))
        plain-ns (create-ns 'laser-show.test-runner-test.plain-ns)
        in-tagged (intern tagged-ns 'a-test)
        own-tag (intern plain-ns (with-meta 'b-test {:os-specific true}))
        untagged (intern plain-ns 'c-test)
        keep? (fn [opts v] (boolean ((#'runner/tag-filter opts) v)))]
    (is (= [true true false]
           (mapv #(keep? {:include #{:os-specific}} %) [in-tagged own-tag untagged])))
    (is (= [false false true]
           (mapv #(keep? {:exclude #{:os-specific}} %) [in-tagged own-tag untagged])))))

(def ^:private samples-dir "test/laser_show/runner_samples")

(defn- run-samples
  "Runs execute on the sample tests with options; [exit-code output], the
   output with clojure.test's report in it."
  [options]
  (let [exit (volatile! nil)
        out (with-out-str
              (binding [t/*test-out* *out*]
                (vreset! exit (#'runner/execute (merge {:dir #{samples-dir}} options) []))))]
    [@exit out]))

(defn- temp-times-file []
  (str (doto (File/createTempFile "test-times" ".tsv") (.deleteOnExit))))

(deftest a-namespace-that-wont-load-is-reported-test
  (let [broken (#'runner/load-all '[laser-show.test-runner-test laser-show.no-such-test])]
    (is (= '[laser-show.no-such-test] (mapv first broken)))
    (is (instance? Throwable (second (first broken))))))

(deftest an-unknown-namespace-is-an-error-test
  (let [[exit out] (run-samples {:namespace '#{laser-show.runner-samples.tiny laser-show.no-such-test}
                                 :times-file (temp-times-file)})]
    (is (= 1 exit))
    (is (str/includes? out "laser-show.no-such-test") out)
    (is (not (str/includes? out "Ran ")) "nothing runs")))

(defn- frames [& class-names]
  (into-array StackTraceElement (for [c class-names] (StackTraceElement. c "invoke" "x.clj" 1))))

(defn- class-names [^Throwable t]
  (mapv #(.getClassName ^StackTraceElement %) (.getStackTrace t)))

(deftest an-error-trace-stops-at-the-test-test
  (let [cause (doto (Exception. "cause") (.setStackTrace (frames "app.core$f" "clojure.test$test_var$fn__1" "cognitect.test_runner$test")))
        e (doto (Exception. "boom" cause)
            (.setStackTrace (frames "app.core$g" "laser_show.x_test$a_test" "clojure.test$test_var$fn__1"
                                    "clojure.test$test_var" "cognitect.test_runner$test" "clojure.main")))]
    (is (identical? e (#'runner/trim-harness! e)))
    (is (= ["app.core$g" "laser_show.x_test$a_test"] (class-names e)))
    (is (= ["app.core$f"] (class-names cause)) "a cause too"))
  (let [e (doto (Exception. "elsewhere") (.setStackTrace (frames "java.lang.Thread" "app.core$h")))]
    (#'runner/trim-harness! e)
    (is (= ["java.lang.Thread" "app.core$h"] (class-names e)) "no harness frame: unchanged")))

(deftest only-a-failing-test-prints-its-warnings-test
  (let [buffer (doto (CyclicBufferAppender.) (.setMaxSize 20) (.start))
        logger (.getLogger (LoggerContext.) "laser-show.sample")
        warn! (fn [msg] (.doAppend buffer (LoggingEvent. "x" logger Level/WARN msg (IllegalStateException. "why") nil)))
        reported (atom [])
        report (#'runner/quiet-report #(swap! reported conj (:type %)) buffer (atom {:rows []}))
        out (with-out-str
              (binding [t/*test-out* *out*]
                (report {:type :begin-test-var :var #'quick-sample})
                (warn! "a passing test's warning")
                (report {:type :pass})
                (report {:type :end-test-var :var #'quick-sample})
                (report {:type :begin-test-var :var #'quick-sample})
                (warn! "a failing test's warning")
                (report {:type :fail})
                (report {:type :end-test-var :var #'quick-sample})))]
    (is (not (str/includes? out "a passing test's warning")) out)
    (is (str/includes? out "WARN laser-show.sample - a failing test's warning (java.lang.IllegalStateException: why)") out)
    (is (= [:pass :fail] @reported) "the test boundaries stop at quiet-report")))

(deftest no-testing-lines-test
  (let [file (temp-times-file)
        [exit out] (run-samples {:namespace '#{laser-show.runner-samples.tiny} :exclude #{:timing} :times-file file})]
    (is (= 0 exit) out)
    (is (str/includes? out "Ran 2 tests") out)
    (is (not (str/includes? out "Testing ")) out)))

(deftest times-are-written-test
  (let [file (temp-times-file)
        [exit out] (run-samples {:namespace '#{laser-show.runner-samples.tiny} :exclude #{:timing} :times-file file})
        rows (mapv #(str/split % #"\t") (str/split-lines (slurp file)))]
    (is (= 0 exit) out)
    (is (= #{"laser-show.runner-samples.tiny/quick" "laser-show.runner-samples.tiny/another"} (set (map second rows))))
    (is (every? #(re-matches #"\d+\.\d{3}" (first %)) rows))
    (is (apply >= (map (comp parse-double first) rows)) "slowest first")
    (is (str/includes? out (str "Times: " file)) out)))

(deftest a-timing-run-prints-the-machine-first-test
  (let [[exit out] (run-samples {:namespace '#{laser-show.runner-samples.tiny} :include #{:timing}
                                 :times-file (temp-times-file)})
        machine (str/index-of out "Machine: ")]
    (is (= 0 exit) out)
    (is (and machine (< machine (str/index-of out "Ran 1 test"))) out)))

(deftest an-error-outside-a-test-prints-its-warnings-test
  ;; ui-test.fixtures/skip-unmounted throws at :begin-test-var before it
  ;; reaches quiet-report, then reports the mount's error with no test open
  (let [buffer (doto (CyclicBufferAppender.) (.setMaxSize 20) (.start))
        logger (.getLogger (LoggerContext.) "laser-show.sample")
        warn! (fn [msg] (.doAppend buffer (LoggingEvent. "x" logger Level/WARN msg nil nil)))
        times (atom {:rows []})
        report (#'runner/quiet-report (fn [_]) buffer times)
        out (with-out-str
              (binding [t/*test-out* *out*]
                (report {:type :begin-test-var :var #'quick-sample})
                (warn! "the passing test's warning")
                (report {:type :end-test-var :var #'quick-sample})
                (warn! "the mount's warning")
                (binding [t/*testing-vars* (list #'quick-sample-2)]
                  (report {:type :error :actual (Exception. "didn't mount")}))
                (report {:type :end-test-ns})))]
    (is (str/includes? out "WARN laser-show.sample - the mount's warning") out)
    (is (not (str/includes? out "the passing test's warning")) out)
    (is (= '[laser-show.test-runner-test/quick-sample laser-show.test-runner-test/quick-sample-2]
           (mapv first (:rows @times)))
        "the unmounted test's time is its own, not the test's before it")))

(deftest on-ci-each-test-start-is-printed-test
  (with-redefs-fn {#'runner/print-starts? true}
    (fn []
      (let [report (#'runner/quiet-report (fn [_]) nil (atom {:rows []}))
            out (with-out-str
                  (binding [t/*test-out* *out*]
                    (report {:type :begin-test-var :var #'quick-sample})))]
        (is (= ">>> laser-show.test-runner-test/quick-sample\n" out))))))
