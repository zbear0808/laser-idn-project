(ns render-cadence.check
  (:require [render-cadence.probe :as probe]))

(let [blank [0 0 0.0 0.0 0.0]
      one [0 0 0.0 (/ 1.0 15.0) 1.0]
      two [0 0 0.0 (/ 2.0 15.0) 1.0]
      a (#'probe/stamp-chunk 10000000 [blank one one] nil 1000)
      b (#'probe/stamp-chunk 11000000 [one two] nil 1000)
      c (#'probe/stamp-chunk 18000000 [two] nil 1000)
      r (#'probe/report [a b c] [[1 8000000] [2 9000000] [3 16000000]] 10500000 20000000)]
  (assert (= [[1 1]] (:marks a)))
  (assert (= [[0 1] [1 2]] (:marks b)))
  (assert (= [{:wire-ms 2.0 :play-ms 3.0} {:wire-ms 2.0 :play-ms 5.0}] (:samples r)))
  (assert (= 1 (:missed r)))
  (assert (= [3.0] (:fifo-gaps r)))
  (let [mixed (#'probe/report [(assoc a :duration-ns 5000000) b c] [[2 9000000]] 10500000 20000000)]
    (assert (= [{:wire-ms 2.0 :play-ms 7.0}] (:samples mixed)))
    (assert (= [1.0] (:fifo-gaps mixed)))))
