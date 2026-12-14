(ns laser-show.output.scan-rate-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.output.scan-rate :as scan-rate]))

(deftest too-fast-test
  (is (= 40000 scan-rate/warn-above))
  (doseq [[rate expected] [[25000 false] [39999 false] [40000 false] [40001 true] [100000 true]
                           [##NaN false] [##Inf false] [nil false] ["50000" false]]]
    (is (= expected (scan-rate/too-fast? rate)) (pr-str rate))))
