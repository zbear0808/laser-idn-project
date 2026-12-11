(ns fx.core-test
  (:require [clojure.test :refer [deftest is]]
            [fx.core :as core]))

(defn- run-slowly [m]
  (Thread/sleep 1)
  (core/runner m))

(deftest total-test
  (is (= 6 (core/total [1 2 3]))))

(deftest deep-test
  (is (= 4 (core/deep-a 2))))

(deftest slow-runner-test
  (is (= -3 (run-slowly {:xs [1] :n 0}))))

(deftest ^:timing timed-test
  (Thread/sleep 1)
  (is (zero? (core/total []))))

(deftest events-test
  (Thread/sleep 1)
  (is (= {:event/type :fx/go} {:event/type :fx/go})))
