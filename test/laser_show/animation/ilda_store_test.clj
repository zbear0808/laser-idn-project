(ns laser-show.animation.ilda-store-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.ilda-store :as store]
            [laser-show.test-support.ilda :as ilda-support]))

(use-fixtures :each ilda-support/with-empty-store)

(def ^:private ghost-bytes
  (delay (ilda-support/fixture-bytes "GHOST.ild")))

(defn- decoded-points [sha]
  (.get ^java.util.concurrent.atomic.AtomicLong (:decoded-points (get @@#'store/files sha))))

(defn- kept-frames [sha n]
  (count (filter #(some? (store/cached sha %)) (range n))))

(defn- put-ghost! [sha]
  (store/put! sha "GHOST.ild" @ghost-bytes (ilda/index @ghost-bytes)))

(deftest frame-hit-is-identical-test
  (put-ghost! "g")
  (let [a (ilda/frame "g" 10)
        b (ilda/frame "g" 10)]
    (is (true? (frame/frame? a)) "the store keeps Frames")
    (is (pos? (count a)))
    (is (identical? a b))
    (is (= a (ilda/decode-frame @ghost-bytes (nth (:frames (:index (store/entry "g"))) 10))))))

(deftest put-keeps-the-first-copy-test
  (put-ghost! "g")
  (let [first-index (:index (store/entry "g"))]
    (store/put! "g" "other.ild" (byte-array 0) {:frames []})
    (is (identical? first-index (:index (store/entry "g"))))
    (is (= "GHOST.ild" (:name (store/entry "g"))))))

(deftest budget-clears-other-files-test
  (put-ghost! "a")
  (put-ghost! "b")
  (let [frame-a (ilda/frame "a" 1)]
    (is (identical? frame-a (store/cached "a" 1)))
    (with-redefs [store/decoded-point-budget (+ (count frame-a) 10)]
      (let [frame-b (ilda/frame "b" 2)]
        (is (some? (store/cached "b" 2)))
        (is (identical? frame-b (store/cached "b" 2)))
        (is (nil? (store/cached "a" 1)) "a's frames were cleared for b's")
        (is (= frame-a (ilda/frame "a" 1)) "and decode again the same")))))

(deftest budget-caps-one-file-too-test
  (put-ghost! "g")
  (with-redefs [store/decoded-point-budget 10000]
    (doseq [i (range 916)]
      (ilda/frame "g" i))
    (testing "a file bigger than the budget keeps no more than the budget"
      (is (<= (decoded-points "g") 10000))
      (is (< 0 (kept-frames "g" 916) 916))
      (is (some? (store/cached "g" 915)) "the frame just decoded stays"))
    (testing "the count is the frames kept"
      (is (= (decoded-points "g")
             (reduce + (keep #(some-> (store/cached "g" %) count) (range 916))))))))

(deftest racing-decodes-keep-one-test
  (put-ghost! "g")
  (let [frames (->> (range 8)
                    (mapv (fn [_] (future (ilda/frame "g" 500))))
                    (mapv deref))]
    (is (every? #(identical? (first frames) %) frames))))

(deftest bytes-of-test
  (put-ghost! "g")
  (is (= #{"g"} (set (keys (store/bytes-of ["g" "missing"])))))
  (is (identical? @ghost-bytes (get (store/bytes-of ["g"]) "g"))))
