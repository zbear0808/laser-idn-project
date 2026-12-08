(ns test-pyramid-test
  "Tests for scripts/test_pyramid.clj on the fixture project in
  test-resources/test-pyramid-fixture. Run: clj -X:test-pyramid test-pyramid-test/run"
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [clojure.test :as test :refer [deftest is testing]]
            [test-pyramid :as tp]))

(def ^:private fixture-root "test-resources/test-pyramid-fixture")

(def ^:private fixture-opts
  (merge tp/defaults {:config "test-pyramid.edn" :times "times"}))

(def ^:private fixture
  (delay (tp/model fixture-root
                   (tp/read-config (str fixture-root "/test-pyramid.edn"))
                   (tp/read-times (str fixture-root "/times")))))

(defn- kinds [id]
  (set (map :kind (get-in @fixture [:markers id]))))

(deftest markers-name-each-impurity-where-it-is
  (is (= #{:deref :hidden-state} (kinds 'fx.core/lookup)))
  (is (= #{:clock} (kinds 'fx.core/stamp)))
  (is (= #{:bang :mutate} (kinds 'fx.core/bump!)))
  (is (= #{:random} (kinds 'fx.core/fresh-id)))
  (is (= #{:mutable-def} (kinds 'fx.core/!registry)))
  (is (= [{:at 'fx.core/stamp :kind :clock :what 'java.lang.System/currentTimeMillis :line 16}]
         (get-in @fixture [:markers 'fx.core/stamp]))))

(deftest an-atom-a-fn-makes-and-uses-is-no-marker
  (is (nil? (get-in @fixture [:markers 'fx.core/counted])))
  (is (not ((:impure @fixture) 'fx.core/counted))))

(deftest impurity-flows-up-the-call-graph
  (is (= '#{fx.core/!registry fx.core/bump! fx.core/fresh-id fx.core/lookup fx.core/report
            fx.core/runner fx.core/stamp fx.safe/guard fx.wide/summary}
         (:impure @fixture)))
  (is (= [:through '[fx.core/report fx.core/lookup]
          (get-in @fixture [:markers 'fx.core/lookup])]
         (tp/why @fixture 'fx.core/report)))
  (is (nil? (tp/why @fixture 'fx.core/total))))

(deftest times-keep-each-tests-slowest-from-test-times-files
  (is (= {"fx.core-test/slow-runner-test" 3.0 "fx.core-test/events-test" 0.5
          "fx.core-test/timed-test" 1.0 "fx.core-test/total-test" 0.01 "fx.os-test/os-clock-test" 1.0}
         (tp/read-times (str fixture-root "/times"))))
  (is (= {"fx.core-test/slow-runner-test" 2.0 "fx.core-test/events-test" 0.5 "fx.core-test/timed-test" 1.0
          "fx.os-test/os-clock-test" 1.0}
         (tp/read-times (str fixture-root "/times/test-times.tsv"))))
  (is (= {} (tp/read-times (str fixture-root "/no-such-file.tsv")))))

(deftest tests-with-machinery-rank-by-seconds-times-their-pure-share
  (let [rows (tp/test-rows @fixture)]
    (is (= '[fx.core-test/slow-runner-test fx.core-test/timed-test fx.core-test/events-test
             fx.os-test/os-clock-test]
           (mapv :test rows)))
    (is (= {:score 2.25 :secs 3.0 :test 'fx.core-test/slow-runner-test :file "test/fx/core_test.clj" :line 15
            :machinery {:sleep 1} :fixtures {}
            :calls {:pure 0 :impure 1}
            :reach {:pure 6 :impure 2}
            :events []
            :leads '[fx.core/deep-c fx.core/scaled fx.core/uncovered]
            :mark nil
            :dont-flag nil}
           (first rows)))
    (testing "the reach stops at :reach-stops, by name and by pattern"
      (let [reach (:reach (first (filter #(= 'fx.core-test/slow-runner-test (:test %)) (:tests @fixture))))]
        (is (not (contains? reach 'fx.core/hidden-behind-hub)))
        (is (not (contains? reach 'fx.core/behind-pattern)))))
    (testing "an event type it names counts as pure"
      (is (= {:score 0.5 :events [:fx/go]}
             (select-keys (first (filter #(= 'fx.core-test/events-test (:test %)) rows)) [:score :events]))))
    (is (= "^:timing" (:dont-flag (second rows))))
    (testing "a namespace's metadata marks its tests, and a mark doesn't hide a row"
      (is (= {:mark "^:os-specific" :dont-flag nil}
             (select-keys (first (filter #(= 'fx.os-test/os-clock-test (:test %)) rows)) [:mark :dont-flag]))))))

(deftest impure-fns-rank-by-logic-per-marker-and-slow-cover
  (let [rows (tp/impure-rows @fixture)]
    (is (= '[fx.core/stamp fx.wide/summary fx.safe/guard fx.core/bump! fx.core/lookup fx.core/fresh-id] (mapv :var rows)))
    (testing "slow seconds outweigh logic: 1 + seconds / :slow-scale"
      (is (= [44.0 26.0] (mapv :score (take 2 rows)))))
    (is (= {:var 'fx.core/stamp :lines 5 :markers {:clock 1} :pure-callees '[fx.core/scaled fx.core/total]
            :impure-callees [] :tests 0 :tested-pure 1 :slow-secs 3.0 :slow-tests 1}
           (select-keys (first rows) [:var :lines :markers :pure-callees :impure-callees :tests :tested-pure
                                      :slow-secs :slow-tests])))
    (is (= "safety stage" (:dont-flag (nth rows 2))))
    (testing "a marked test's seconds don't weigh a src fn"
      (is (= 0.0 (:slow-secs (first (filter #(= 'fx.core/lookup (:var %)) rows))))))))

(deftest leads-are-pure-fns-only-machinery-tests-reach
  (is (= [{:score 6.0 :secs 3.0 :var 'fx.core/deep-c :file "src/fx/core.clj" :line 49 :lines 2 :tests 1
           :slowest 'fx.core-test/slow-runner-test}
          {:score 6.0 :secs 3.0 :var 'fx.core/scaled :file "src/fx/core.clj" :line 8 :lines 2 :tests 1
           :slowest 'fx.core-test/slow-runner-test}
          {:score 6.0 :secs 3.0 :var 'fx.core/uncovered :file "src/fx/core.clj" :line 34 :lines 2 :tests 1
           :slowest 'fx.core-test/slow-runner-test}]
         (tp/lead-rows @fixture)))
  (testing "a test without machinery covers what it calls and :unit-depth calls on, not further"
    (is (contains? (:unit-reach @fixture) 'fx.core/deep-b))
    (is (not (contains? (:unit-reach @fixture) 'fx.core/deep-c)))))

(deftest near-counts-steps-into-fns-only
  (let [adj {'a #{'table} 'table #{'b} 'b #{'c} 'c #{'d}}
        fn? #{'a 'b 'c 'd}]
    (is (= '#{a table b} (tp/near adj fn? ['a] 1)))
    (is (= '#{a table b c} (tp/near adj fn? ['a] 2)))
    (is (= '#{a table} (tp/near adj fn? ['a] 0)))))

(deftest reports-are-the-same-bytes-each-run
  (doseq [command ["tests" "impure" "leads"]]
    (is (= (tp/report fixture-root command fixture-opts)
           (tp/report fixture-root command fixture-opts)))))

(deftest dont-flag-rows-show-only-with-all
  (is (not (re-find #"timed-test" (tp/report fixture-root "tests" fixture-opts))))
  (is (re-find #"os-clock-test .*\^:os-specific" (tp/report fixture-root "tests" fixture-opts)))
  (is (re-find #"timed-test .*\[\^:timing\]" (tp/report fixture-root "tests" (assoc fixture-opts :all true)))))

(deftest edn-format-reads-back-and-limit-cuts
  (let [rows (edn/read-string (tp/report fixture-root "impure" (assoc fixture-opts :format "edn" :limit "2")))]
    (is (= '[fx.core/stamp fx.wide/summary] (mapv :var rows)))))

(deftest text-format-aligns-its-columns
  (let [[header first-row] (str/split-lines (tp/report fixture-root "leads" fixture-opts))]
    (is (= (.indexOf ^String header "file:line") (.indexOf ^String first-row "src/fx/core.clj:49")))))

(deftest check-names-what-the-config-has-and-the-tree-lacks
  (is (= ["fx.core/gone" "fx.gone" "src/fx/gone.clj"] (tp/stale-config @fixture)))
  (is (= "fx.core/gone is in the config but not the tree\nfx.gone is in the config but not the tree\nsrc/fx/gone.clj is in the config but not the tree\n"
         (tp/report fixture-root "check" fixture-opts))))

(defn run
  "Runs these tests, and exits 0 when they pass."
  [_]
  (let [{:keys [fail error]} (test/run-tests 'test-pyramid-test)]
    (shutdown-agents)
    (System/exit (if (zero? (+ fail error)) 0 1))))
