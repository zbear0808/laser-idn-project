(ns laser-show.views.components.figure-view-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.figure-view :as figure-view]))

(deftest the-figure-runs-at-the-tempo-test
  (let [start (figure-view/advance nil 1000000000 120.0)
        on (figure-view/advance start 1050000000 120.0)]
    (is (= {:now-ns 1000000000 :time-ms 0.0 :effective-beats 0.0} start))
    (is (= {:now-ns 1050000000 :time-ms 50.0 :effective-beats 0.1} on))
    (testing "a new tempo goes on from where it is"
      (is (= 0.175 (:effective-beats (figure-view/advance on 1100000000 90.0)))))
    (testing "a window hidden for a minute goes on where it was"
      (is (= 150.0 (:time-ms (figure-view/advance on 61050000000 120.0)))))))
