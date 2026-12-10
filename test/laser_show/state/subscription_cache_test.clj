(ns laser-show.state.subscription-cache-test
  (:require [clojure.core.cache :as cache]
            [clojure.test :refer [deftest is testing]]
            [laser-show.state.subscription-cache :as sc]))

(defn- filled
  [c ks]
  (reduce #(cache/miss %1 %2 [:v %2]) c ks))

(defn- entry-count [c] (count (seq c)))

(deftest lookup-finds-both-generations-test
  (let [c (filled (sc/two-generation-cache {} 4) (range 6))]
    (testing "0-3 filled young, 4 rotated it to old, 5 joined the new young"
      (is (= [:v 0] (cache/lookup c 0)))
      (is (= [:v 5] (cache/lookup c 5)))
      (is (cache/has? c 3))
      (is (nil? (cache/lookup c 9)))
      (is (= ::none (cache/lookup c 9 ::none))))))

(deftest hit-on-young-is-identity-test
  (let [c (filled (sc/two-generation-cache {} 4) [:a :b])]
    (is (identical? c (cache/hit c :a)) "no new cache, no allocation")))

(deftest hit-on-old-promotes-test
  (let [c (filled (sc/two-generation-cache {} 2) [:a :b :c])
        promoted (cache/hit c :a)
        rotated (filled promoted [:d :e])]
    (is (not (identical? c promoted)))
    (is (= [:v :a] (cache/lookup rotated :a)) "copied into young, so it outlives the old generation")
    (is (nil? (cache/lookup rotated :b)) "the old generation it wasn't promoted from is gone")))

(deftest bounded-by-two-generations-test
  (let [c (filled (sc/two-generation-cache {} 4096) (range 65536))]
    (is (<= 4096 (entry-count c) 8192))
    (is (= (entry-count c) (count c)))
    (is (cache/has? c 65535))
    (is (not (cache/has? c 0)))))

(deftest untouched-for-two-generations-is-dropped-test
  (let [c (filled (sc/two-generation-cache {} 3) [:a :b :c])
        c (filled c [:d :e :f])
        c (filled c [:g])]
    (is (not (cache/has? c :a)))
    (is (cache/has? c :d))
    (is (cache/has? c :g))))

(deftest re-missing-a-key-in-a-full-young-does-not-rotate-test
  (let [c (filled (sc/two-generation-cache {} 2) [:a :b])
        c (cache/miss c :a [:new :a])
        c (cache/miss c :c [:v :c])]
    (is (= [:new :a] (cache/lookup c :a)))
    (is (cache/has? c :b))))

(deftest evict-removes-from-both-test
  (let [c (filled (sc/two-generation-cache {} 2) [:a :b :c])
        c (cache/miss c :a [:again :a])
        c (cache/evict c :a)]
    (is (not (cache/has? c :a)))
    (is (nil? (cache/lookup c :a)))
    (is (identical? c (cache/evict c :zzz)) "nothing to evict: the same cache")))

(deftest seq-has-each-key-once-test
  (let [c (filled (sc/two-generation-cache {} 2) [:a :b :c])
        c (cache/hit c :a)]
    (is (= #{:a :b :c} (set (map key (seq c)))))
    (is (= 3 (entry-count c)) ":a is in both generations, and seq gives it once")
    (is (= 3 (count c)) "and count agrees")
    (is (= [:v :a] (val (first (filter #(= :a (key %)) (seq c))))))
    (is (nil? (seq (sc/two-generation-cache {} 2))))))

(defn- recomputed
  [generation working-count garbage-count renders]
  (let [n-recomputed (atom 0)
        render (fn [c n]
                 (reduce (fn [c k]
                           (when (and (pos? n) (number? k) (not (cache/has? c k)))
                             (swap! n-recomputed inc))
                           (cache/miss c k [:v k]))
                         c
                         (concat (range working-count) (map #(vector :garbage n %) (range garbage-count)))))]
    (reduce render (sc/two-generation-cache {} generation) (range renders))
    @n-recomputed))

(deftest a-working-set-under-half-a-generation-survives-rotation-test
  (testing "each render looks up then re-misses its working set, as cljfx does with every
            dirty entry, and adds descriptions no render uses again: while that is at most half
            a generation, nothing of the working set is ever recomputed"
    (is (= 0 (recomputed 4096 1500 548 60))))
  (testing "a working set bigger than a generation is recomputed, so the test above can fail"
    (is (pos? (recomputed 4096 5000 0 10)))))

(deftest seed-starts-young-test
  (let [c (cache/seed (sc/two-generation-cache {} 4) {:a 1})]
    (is (= 1 (cache/lookup c :a)))
    (is (= 1 (entry-count c)))))

(deftest factory-gives-the-app-s-cache-test
  (let [c (sc/factory {})]
    (is (satisfies? cache/CacheProtocol c))
    (is (= 8192 (entry-count (filled c (range 8192)))) "two generations of 4096")))
