(ns laser-show.backend.dark-latch-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.backend.dark-latch :as dark-latch])
  (:import [java.util.concurrent CountDownLatch]))

(use-fixtures :each (fn [f]
                      (dark-latch/release! (dark-latch/generation))
                      (try (f)
                           (finally (dark-latch/release! (dark-latch/generation))))))

(deftest engage-and-release-test
  (is (false? (dark-latch/engaged?)))
  (let [g0 (dark-latch/generation)
        g1 (dark-latch/engage!)]
    (is (= (inc g0) g1 (dark-latch/generation)) "every engage! bumps the generation")
    (is (true? (dark-latch/engaged?)))
    (is (true? (dark-latch/release! g1)))
    (is (false? (dark-latch/engaged?)))
    (is (= g1 (dark-latch/generation)) "a release keeps it")))

(deftest a-late-release-never-undoes-a-press-test
  (testing "a release stamped before a later press"
    (let [g (dark-latch/engage!)
          stamped (dark-latch/generation)]
      (is (= g stamped))
      (dark-latch/engage!)
      (is (false? (dark-latch/release! stamped)))
      (is (true? (dark-latch/engaged?)) "still dark: the later press stands")
      (is (true? (dark-latch/release! (dark-latch/generation))))))
  (testing "engages racing releases of the generation each saw: dark unless the last release saw the last engage!"
    (let [n 5000
          start (CountDownLatch. 1)
          released (atom [])
          releaser (future (.await start)
                           (dotimes [_ n]
                             (let [g (dark-latch/generation)]
                               (when (dark-latch/release! g)
                                 (swap! released conj g)))))
          engager (future (.await start) (dotimes [_ n] (dark-latch/engage!)))]
      (.countDown start)
      @releaser
      @engager
      (is (= (not= (dark-latch/generation) (peek @released)) (dark-latch/engaged?)))))
  (testing "nil, from an event nobody stamped, releases nothing"
    (dark-latch/engage!)
    (is (false? (dark-latch/release! nil)))
    (is (true? (dark-latch/engaged?)))))
