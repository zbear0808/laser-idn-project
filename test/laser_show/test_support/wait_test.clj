(ns laser-show.test-support.wait-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.wait :as wait]))

(defn- ms-since [t0] (/ (- (System/nanoTime) t0) 1e6))

(defn- answers
  [& vs]
  (let [calls (atom 0)]
    [calls (fn [] (nth vs (min (dec (count vs)) (dec (swap! calls inc)))))]))

(deftest until-returns-the-first-truthy-value-test
  (testing "truthy at the first poll: at once"
    (let [[calls pred] (answers 7)
          t0 (System/nanoTime)]
      (is (= 7 (wait/until pred)))
      (is (= 1 @calls))
      (is (< (ms-since t0) 50))))
  (testing "nil, nil, then :ok: at the third poll"
    (let [[calls pred] (answers nil nil :ok)]
      (is (= :ok (wait/until pred)))
      (is (= 3 @calls))))
  (testing "a throw is thrown"
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"boom"
                          (wait/until #(throw (ex-info "boom" {})))))))

(deftest until-gives-up-after-its-timeout-test
  (let [polls (atom [])
        t0 (System/nanoTime)]
    (is (nil? (wait/until #(do (swap! polls conj (ms-since t0)) nil) {:timeout-ms 50})))
    (is (<= 50 (last @polls)) "the last poll is at or after the deadline")
    (is (< (ms-since t0) 500) "and it stops there")
    (is (< 1 (count @polls)))))

(deftest holds-for-is-false-from-the-first-falsy-poll-test
  (testing "falsy from 40 ms: false at the next poll"
    (let [t0 (System/nanoTime)]
      (is (false? (wait/holds-for 100 #(< (ms-since t0) 40))))
      (is (< (ms-since t0) 95))))
  (testing "falsy at once"
    (is (false? (wait/holds-for 100 (constantly nil)))))
  (testing "a throw is thrown"
    (is (thrown-with-msg? clojure.lang.ExceptionInfo #"boom"
                          (wait/holds-for 100 #(throw (ex-info "boom" {})))))))

(deftest holds-for-polls-to-the-end-of-its-window-test
  (testing "truthy throughout: true after at least the window"
    (let [t0 (System/nanoTime)]
      (is (true? (wait/holds-for 100 (constantly :yes))))
      (is (<= 100 (ms-since t0)))))
  (testing "falsy from 95 ms on: false, since the last poll is at or after 100 ms"
    (let [t0 (System/nanoTime)]
      (is (false? (wait/holds-for 100 #(< (ms-since t0) 95)))))))
