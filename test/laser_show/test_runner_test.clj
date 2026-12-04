(ns laser-show.test-runner-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-runner :as runner]
            [laser-show.test-support.strict-events :as strict]))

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
