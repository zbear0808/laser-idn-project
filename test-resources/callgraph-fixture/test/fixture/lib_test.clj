(ns fixture.lib-test
  (:require [clojure.test :refer [deftest is]]
            [fixture.lib :as lib]
            [fixture.staged :as staged]))

(deftest lib-test
  (is (= :test (lib/test-only)))
  (is (= :dead (lib/dead-root)))
  (is (= 2 (staged/receive 1))))
