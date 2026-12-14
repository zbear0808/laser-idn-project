(ns callgraph-test
  "Tests for scripts/callgraph.clj on the fixture project in
  test-resources/callgraph-fixture. Run: clj -X:callgraph callgraph-test/run"
  (:require [callgraph :as cg]
            [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :as test :refer [deftest is testing]]))

(def ^:private fixture-root "test-resources/callgraph-fixture")

(def ^:private fixture-config
  (delay (cg/read-config (str fixture-root "/callgraph.edn"))))

(def ^:private fixture
  (delay (cg/build fixture-root @fixture-config)))

(defn- dead-rows []
  (set (map (juxt :var :class :how :test-callers) (cg/dead @fixture-config @fixture))))

(deftest nodes-carry-their-file-line-and-origin
  (let [nodes (:nodes @fixture)]
    (is (= {:kind :var :ns 'fixture.lib :name 'helper :file "src/fixture/lib.clj" :line 4
            :origin :src :defined-by 'clojure.core/defn}
           (nodes 'fixture.lib/helper)))
    (is (= :dev (:origin (nodes 'fixture.user/go))))
    (is (= :test (:origin (nodes 'fixture.lib-test/lib-test))))
    (is (= {:kind :load :ns 'fixture.lib :name '<load> :file "src/fixture/lib.clj" :line 1 :origin :src}
           (nodes 'fixture.lib/<load>)))
    (is (:private (nodes 'fixture.api/internal)))))

(deftest edges-carry-their-kinds-origin-and-sites
  (let [edge (fn [f t] (first (filter #(and (= f (:from %)) (= t (:to %))) (:edges @fixture))))]
    (is (= {:from 'fixture.lib/used :to 'fixture.lib/helper :kinds #{:call} :origin :src
            :sites [["src/fixture/lib.clj" 8]]}
           (edge 'fixture.lib/used 'fixture.lib/helper)))
    (is (= #{:ref} (:kinds (edge 'fixture.lib/<load> 'fixture.lib/registered))))
    (is (= #{:quoted} (:kinds (edge 'fixture.app/-main 'fixture.lib/resolved))))
    (is (= #{:require} (:kinds (edge 'fixture.app/<load> 'fixture.lib/<load>))))
    (is (= #{:in-ns} (:kinds (edge 'fixture.lib/helper 'fixture.lib/<load>))))
    (is (= :test (:origin (edge 'fixture.lib-test/lib-test 'fixture.lib/test-only))))
    (is (nil? (edge 'fixture.lib/countdown 'fixture.lib/countdown)))))

(deftest hook-made-defs-say-who-made-them
  (is (= 'clojure.core/def (get-in @fixture [:nodes 'fixture.app/timing-initial :defined-by])))
  (is (= 'fixture.macros/defslot-named (get-in @fixture [:nodes 'fixture.app/playback-initial :defined-by]))))

(deftest roots
  (let [app (get-in @fixture [:roots :app])]
    (is (every? app '[fixture.app/-main fixture.app/<load> fixture.lib/kept fixture.app/settings
                      fixture.app/timing-initial fixture.app/playback-initial fixture.api/published]))
    (is (not (app 'fixture.api/internal)))
    (testing "a public var a :keep-regex matches"
      (is (app 'fixture.lib/SPEC_VALUE))
      (is (not (app 'fixture.lib/PRIVATE_VALUE))))
    (is (= '#{fixture.app/-main} (get-in @fixture [:roots :main])))
    (is (= '#{fixture.user/go fixture.user/<load>} (get-in @fixture [:roots :dev])))))

(deftest dead-vars
  (is (= '#{[fixture.api/internal "none" "direct" 0]
            [fixture.lib/PRIVATE_VALUE "none" "direct" 0]
            [fixture.lib/test-only "test-only" "direct" 1]
            [fixture.lib/dead-root "test-only" "direct" 1]
            [fixture.lib/dead-helper "test-only" "transitive" 0]
            [fixture.lib/dev-only "dev-only" "direct" 0]}
         (dead-rows))))

(deftest calls-inside-a-type-or-a-reify-are-reached
  (let [app (cg/reach (cg/adjacency @fixture cg/all-kinds) (get-in @fixture [:roots :app]))]
    (testing "a deftype's methods, through its constructor"
      (is (= #{:constructs} (:kinds (first (filter #(= ['fixture.lib/->Box 'fixture.lib/Box] [(:from %) (:to %)])
                                                   (:edges @fixture))))))
      (is (app 'fixture.lib/in-type)))
    (testing "a reify's methods, through the fn that makes it"
      (is (app 'fixture.lib/in-reify)))))

(deftest staged-vars-leave-the-dead-list
  (is (not-any? #(= "fixture.staged" (namespace %)) (map first (dead-rows))))
  (is (= '[[fixture.staged/decode "test-only"] [fixture.staged/receive "test-only"]]
         (map (juxt :var :class) (cg/staged @fixture-config @fixture)))))

(deftest uncalled-vars
  (is (= '[fixture.api/internal fixture.lib/PRIVATE_VALUE]
         (sort (map :var (cg/uncalled @fixture-config @fixture))))))

(deftest the-repo-has-no-src-var-without-a-caller
  (testing "a new one is called, deleted, or named in scripts/callgraph.edn"
    (let [config (cg/read-config "scripts/callgraph.edn")]
      (is (= [] (map :var (cg/uncalled config (cg/build "." config))))))))

(deftest internal-vars
  (testing "public fns only their own namespace uses, less the roots and :keep-public"
    (is (= '[fixture.lib/helper fixture.lib/registered fixture.lib/kept-helper]
           (map :var (cg/internal (cg/read-config (str fixture-root "/callgraph.edn")) @fixture)))))
  (testing "a macro's expansion reads as a use from inside the namespace"
    (is (some #{'fixture.lib/expanded} (map :var (cg/internal {} @fixture))))))

(deftest why-a-var-is-reached
  (testing "from -main first, though a keep var reaches it in fewer steps"
    (is (= [:main '[fixture.app/-main fixture.app/start fixture.lib/used fixture.lib/helper]]
           (cg/why @fixture 'fixture.lib/helper))))
  (is (= [:main '[fixture.app/-main fixture.app/<load> fixture.lib/<load> fixture.lib/registered]]
         (cg/why @fixture 'fixture.lib/registered)))
  (testing "then from the app's other roots"
    (is (= [:app '[fixture.lib/kept fixture.lib/kept-helper]]
           (cg/why @fixture 'fixture.lib/kept-helper))))
  (is (= [:test '[fixture.lib-test/lib-test fixture.lib/dead-root fixture.lib/dead-helper]]
         (cg/why @fixture 'fixture.lib/dead-helper)))
  (is (nil? (cg/why @fixture 'fixture.api/internal))))

(deftest callers-and-callees
  (is (= '{fixture.lib/used 1 fixture.lib/kept 1 fixture.app/start 2 fixture.app/-main 3}
         (cg/neighbours @fixture :callers 'fixture.lib/helper nil)))
  (is (= '{fixture.lib/used 1 fixture.lib/kept 1}
         (cg/neighbours @fixture :callers 'fixture.lib/helper 1)))
  (is (= '{fixture.app/start 1 fixture.lib/countdown 1 fixture.lib/resolved 1 fixture.lib/expanding 1
           fixture.lib/used 2 fixture.lib/expanded 2 fixture.lib/helper 3}
         (cg/neighbours @fixture :callees 'fixture.app/-main nil))))

(deftest ns-single
  (is (some #{['fixture.registry 'fixture.lib 1]} (cg/ns-single @fixture))))

(deftest the-written-graph-reads-back
  (let [f (io/file "target/callgraph-test/callgraph.edn")]
    (io/make-parents f)
    (with-open [w (io/writer f)] (cg/write-edn w @fixture))
    (is (= (cg/dead @fixture-config @fixture) (cg/dead @fixture-config (edn/read-string (slurp f)))))))

(deftest dot-names-the-edges-between-its-nodes
  (let [dot (cg/->dot @fixture '#{fixture.lib/used fixture.lib/helper})]
    (is (re-find #"\"fixture.lib/used\" -> \"fixture.lib/helper\";" dot))
    (is (not (re-find #"<load>" dot)))))

(defn- synthetic [defined-by usages]
  {:namespace-definitions [{:name 'm.core :filename "/r/src/m/core.clj" :row 1}]
   :var-definitions [{:ns 'm.core :name 'a-initial :defined-by defined-by
                      :filename "/r/src/m/core.clj" :row 3 :end-row 5}]
   :var-usages usages})

(deftest a-root-macro-roots-its-defs-before-and-after-the-hook-names-it
  (let [config {:paths {"src" :src} :root-macros '[m.state/defstate]}
        app #(get-in (cg/graph "/r" config %) [:roots :app])]
    (testing "the hook's def says clojure.core/def: the def inside the macro's call"
      (is (contains? (app (synthetic 'clojure.core/def
                                     [{:from 'm.core :to 'm.state :name 'defstate :arity 2
                                       :filename "/r/src/m/core.clj" :row 3 :end-row 5}]))
                     'm.core/a-initial)))
    (testing "the hook's def says the macro"
      (is (contains? (app (synthetic 'm.state/defstate [])) 'm.core/a-initial)))
    (testing "a plain def"
      (is (not (contains? (app (synthetic 'clojure.core/def [])) 'm.core/a-initial))))))

(defn run
  "Runs these tests, and exits 0 when they pass."
  [_]
  (let [{:keys [fail error]} (test/run-tests 'callgraph-test)]
    (shutdown-agents)
    (System/exit (if (zero? (+ fail error)) 0 1))))
