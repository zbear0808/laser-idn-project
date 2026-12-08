(ns fixture.lib-test
  (:require [clojure.test :refer [deftest is]]
            [fixture.lib :as lib]))

(deftest lib-test
  (is (= :test (lib/test-only)))
  (is (= :dead (lib/dead-root))))
