(ns laser-show.warm-runner-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.files :as test-files]
            [laser-show.warm-runner :as warm]))

(deftest a-changed-file-unloads-all-that-depend-on-it-test
  (test-files/with-temp-dir
    "warm-runner-test"
    (fn [dir]
      (let [file #(io/file dir (str % ".clj"))
            before {(str (file "base")) {:stamp [1 1] :ns 'base :deps #{}}
                    (str (file "user")) {:stamp [1 1] :ns 'user-of-base :deps '#{base}}
                    (str (file "top")) {:stamp [1 1] :ns 'top :deps '#{user-of-base}}
                    (str (file "other")) {:stamp [1 1] :ns 'other :deps #{}}}
            stale #(:stale (warm/stale-namespaces before %))]
        (testing "a change reaches its dependents' dependents, and nothing else"
          (is (= '#{base user-of-base top} (stale (assoc-in before [(str (file "base")) :stamp] [2 1]))))
          (is (= '#{other} (stale (assoc-in before [(str (file "other")) :stamp] [1 2]))))
          (is (= #{} (stale before))))
        (testing "a deleted file and a dropped require still reach who used them"
          (is (= '#{base user-of-base top} (stale (dissoc before (str (file "base"))))))
          (is (= '#{base user-of-base top}
                 (stale (-> before
                            (assoc-in [(str (file "base")) :stamp] [2 1])
                            (assoc-in [(str (file "user")) :deps] #{}))))))
        (testing "a file whose ns form can't be read keeps its namespace, so it is unloaded and the run reports it"
          (spit (file "broken") "(ns broken.sample (:require [clojure.set]))")
          (let [good (warm/read-sources {} [dir])]
            (spit (file "broken") "(ns broken.sample (:require [clojure.set])")
            (is (= '#{broken.sample} (:stale (warm/stale-namespaces good (warm/read-sources good [dir])))))))))))

(deftest an-unloaded-namespace-forgets-its-deleted-vars-test
  (let [n 'laser-show.runner-samples.tiny]
    (require n)
    (intern n 'deleted-since)
    (is (= 1 (warm/unload! [n 'laser-show.never-loaded])))
    (require n)
    (is (ns-resolve n 'quick))
    (is (nil? (ns-resolve n 'deleted-since)))))

(deftest a-namespace-that-failed-to-load-loads-once-fixed-test
  (let [n 'laser-show.runner-samples.tiny]
    (require n)
    (remove-ns n)
    (require n)
    (is (nil? (find-ns n)) "as a failed load leaves it: require takes it for loaded")
    (warm/unload! [])
    (require n)
    (is (ns-resolve n 'quick))))
