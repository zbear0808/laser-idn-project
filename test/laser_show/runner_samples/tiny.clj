(ns laser-show.runner-samples.tiny
  "Tests for laser-show.test-runner-test to run through the runner's
   execute. The namespace's name doesn't end in -test, so no alias runs
   them by itself."
  (:require [clojure.test :refer [deftest is]]))

(deftest quick (is true))

(deftest another (is true))

(deftest ^:timing timed (is true))
