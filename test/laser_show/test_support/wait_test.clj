(ns laser-show.test-support.wait-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.wait :as wait]))

(defn- ms-since [t0] (/ (- (System/nanoTime) t0) 1e6))

(deftest until-gives-up-after-its-timeout-test
  (let [polls (atom [])
        t0 (System/nanoTime)]
    (is (nil? (wait/until #(do (swap! polls conj (ms-since t0)) nil) {:timeout-ms 50})))
    (is (<= 50 (last @polls)) "the last poll is at or after the deadline")
    (is (< (ms-since t0) 500) "and it stops there")
    (is (< 1 (count @polls)))))

(deftest holds-for-is-false-from-the-first-falsy-poll-test
  (let [t0 (System/nanoTime)]
    (is (false? (wait/holds-for 100 #(< (ms-since t0) 40))))
    (is (< (ms-since t0) 95))))
