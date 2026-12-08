(ns ^:os-specific fx.os-test
  (:require [clojure.test :refer [deftest is]]
            [fx.core :as core]))

(deftest os-clock-test
  (Thread/sleep 1)
  (is (= 6 (core/total [1 2 3])))
  (is (nil? (core/lookup :none))))
