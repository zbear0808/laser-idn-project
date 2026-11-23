(ns laser-show.test-runner-test
  "--shard's split (test-runner/shard-split): every namespace in exactly one
   shard, the same split however the namespaces come, the shards' test
   counts about even."
  (:require [clojure.set :as set]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-runner :as runner]))

(def ^:private ui-test-counts
  "The UI suite's namespaces and test counts at 314 tests (2026-11-22)."
  (into {} (map (fn [[n c]] [(symbol (str "laser-show.ui-test." n "-test")) c]))
        {"addons-settings" 6 "app-lifecycle" 7 "clipboard" 16 "cue-chain-list" 10 "cue-load" 5
         "discovery-drivers" 5 "grid" 10 "keys" 2 "main-window" 13 "menu-bar" 3 "modulator-editor" 6
         "perform" 23 "preview" 10 "projector-drivers" 18 "projectors-layout" 7 "reentry" 2
         "rig-card" 6 "rig-report" 7 "rig-strip" 14 "safety-editor" 8 "settings" 4
         "setup-dialogs" 16 "status-bar" 3 "step-grid" 14 "streaming-status" 10
         "timeline-editor" 26 "timeline-visual" 1 "toolbar" 14 "trigger-editor" 5 "vibes" 14
         "zone-groups-tab" 4 "zone-patterns" 11 "zones" 14}))

(defn- random-counts
  "n namespaces with 0 to 29 tests each, from seed."
  [seed n]
  (let [rng (java.util.Random. seed)]
    (into {} (for [i (range n)] [(symbol (str "some.ns-" i "-test")) (.nextInt rng 30)]))))

(defn- totals [test-counts shards]
  (mapv #(reduce + (map test-counts %)) shards))

(deftest every-namespace-is-in-exactly-one-shard-test
  (doseq [[what counts] [["the UI suite" ui-test-counts]
                         ["the UI suite and a new namespace" (assoc ui-test-counts 'laser-show.ui-test.new-test 9)]
                         ["random" (random-counts 1 40)]
                         ["no tests in some" (merge (random-counts 2 10) {'a-test 0 'b-test 0})]]
          n (range 1 8)]
    (testing (str what ", " n " shards")
      (let [shards (runner/shard-split counts n)]
        (is (= n (count shards)))
        (is (= (set (keys counts)) (apply set/union shards)) "every namespace in a shard")
        (is (= (count counts) (reduce + (map count shards))) "none in two")
        (is (= (reduce + (vals counts)) (reduce + (totals counts shards))) "every test once")))))

(deftest the-split-depends-on-the-namespaces-alone-test
  (testing "the same however the map is built or ordered"
    (let [entries (vec ui-test-counts)
          shuffled (fn [seed] (let [l (java.util.ArrayList. ^java.util.Collection entries)]
                                (java.util.Collections/shuffle l (java.util.Random. seed))
                                l))]
      (doseq [n [2 3 4]
              seed (range 5)]
        (is (= (runner/shard-split ui-test-counts n)
               (runner/shard-split (into (array-map) (shuffled seed)) n)
               (runner/shard-split (into (sorted-map) (shuffled seed)) n)))))))

(deftest shards-have-about-as-many-tests-test
  (doseq [[what counts] [["the UI suite" ui-test-counts] ["random" (random-counts 3 60)]]
          n [2 3 4 5]]
    (testing (str what ", " n " shards: no two differ by more than the largest namespace")
      (let [t (totals counts (runner/shard-split counts n))]
        (is (<= (- (apply max t) (apply min t)) (apply max (vals counts))) (pr-str t)))))
  (testing "the UI suite in 4: within a few tests of a quarter each"
    (is (= [79 79 78 78] (totals ui-test-counts (runner/shard-split ui-test-counts 4))))))

(deftest more-shards-than-namespaces-test
  (is (= [#{'a-test} #{'b-test} #{}] (runner/shard-split {'a-test 3 'b-test 1} 3))))

(deftest shard-option-test
  (let [parse @#'runner/parse-shard]
    (is (= [2 4] (parse "2/4")))
    (is (= [1 1] (parse "1/1")))
    (doseq [bad ["0/4" "5/4" "4" "a/b" "-1/4" "1/0" ""]]
      (is (nil? (parse bad)) bad))))
