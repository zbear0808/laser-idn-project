(ns laser-show.common.build-info-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.common.build-info :as build-info]))

(deftest version-is-dev-off-the-jar-test
  (is (= "dev" (build-info/version))))
