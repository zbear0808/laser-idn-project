(ns laser-show.output.lead-advice-test
  "The lead a test's sends ask for: how much of the lead one used, and the
   margin and limits over the worst."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.output.lead-advice :as lead-advice]))

(deftest used-ms-test
  (doseq [[used lead queued-us took-ns why]
          [[3.0 60 59000 2000000 "asked 1 ms under the lead, sent in 2"]
           [27.0 60 35000 2000000 "asked 25 ms late"]
           [62.0 60 0 2000000 "asked dry"]
           [-38.0 60 100000 2000000 "a keepalive over a full queue"]]]
    (is (= used (lead-advice/used-ms lead {:queued-us queued-us :taken-ns 5000 :sent-ns (+ 5000 took-ns)})) why)))

(deftest advice-test
  (doseq [[worst verdict lead needs]
          [[5.0 :shorter 15 10]
           [9.4 :shorter 15 15]
           [10.0 :shorter 15 15]
           [12.0 :shorter 20 20]
           [16.0 :shorter 25 25]
           [20.0 :same 30 30]
           [22.0 :longer 35 35]
           [29.0 :longer 45 45]
           [40.0 :longer 60 60]
           [41.0 :too-slow 60 65]
           [198.0 :too-slow 60 300]]]
    (is (= {:verdict verdict :lead-ms lead :needs-ms needs :worst-ms worst :worst-at-ms 2000 :current-ms 30}
           (dissoc (lead-advice/advice [{:at-ms 1000 :used-ms 3.0} {:at-ms 2000 :used-ms worst} {:at-ms 3000 :used-ms 4.0}]
                                       lead-advice/limits 30)
                   :stalls))))
  (is (nil? (lead-advice/advice [] lead-advice/limits 30)) "nothing measured, nothing advised")
  (is (= [:same :longer :too-slow] (map #(:verdict (lead-advice/advice [{:at-ms 0 :used-ms %1}] lead-advice/limits %2))
                                        [9.4 12.0 50.0] [15 15 60]))
      "against the lead in use")
  (testing "a longer worst never asks for less, and always gets its margin, inside the limits"
    (let [worsts (mapv #(/ % 10.0) (range 0 1000))
          given (mapv #(lead-advice/advice [{:at-ms 0 :used-ms %}] lead-advice/limits 30) worsts)]
      (is (apply <= (map :lead-ms given)))
      (is (every? #(and (<= 15 (:lead-ms %) 60) (zero? (mod (:lead-ms %) 5))) given))
      (is (every? #(<= (+ (max 5.0 (/ (:worst-ms %) 2.0)) (:worst-ms %)) (:needs-ms %)) given))))
  (testing "stalls: times the lead in use would have run dry, one while they follow within a second"
    (doseq [[n current readings] [[0 30 [[0 29.9]]]
                                  [1 15 [[0 29.9]]]
                                  [1 30 [[0 30.0] [500 55.0] [1500 31.0]]]
                                  [2 30 [[0 30.0] [500 2.0] [1001 31.0]]]]]
      (is (= n (:stalls (lead-advice/advice (mapv #(zipmap [:at-ms :used-ms] %) readings) lead-advice/limits current)))))))
