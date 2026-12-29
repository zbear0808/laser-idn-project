(ns laser-show.status.lead-test-test
  "The words of Settings → Buffer: what a result says and offers, why the test
   can't start, and what this computer uses now, also from a bad settings.edn."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.status.lead-test :as lead-test]))

(def ^:private drivers {:fifo {:buffered? true} :idn {:buffered? false}})

(defn- state
  [streaming? & lasers]
  {:projectors (zipmap (range) lasers)
   :backend {:output {:drivers drivers} :streaming {:running? streaming?}}})

(def ^:private fifo {:driver :fifo :enabled? true})

(deftest why-not-test
  (doseq [[starts-with state] [[nil (state false fifo)]
                               ["Stop streaming" (state true fifo)]
                               ["Nothing to test" (state false {:driver :idn :enabled? true} (assoc fifo :enabled? false))]
                               ["Nothing to test" (state false)]]]
    (is (if starts-with
          (str/starts-with? (str (lead-test/why-not state)) starts-with)
          (nil? (lead-test/why-not state))))))

(defn- measured
  [verdict lead-ms stalls]
  (lead-test/result-texts {:outcome :measured :verdict verdict :lead-ms lead-ms :current-ms 30 :stalls stalls
                           :worst-ms 9.42 :worst-at-ms 1798545720000 :lasers 16}))

(deftest result-texts-test
  (is (= {:headline "This computer can use 15 ms. Lasers react 15 ms sooner." :use-ms 15 :verdict :shorter}
         (dissoc (measured :shorter 15 0) :detail)))
  (is (re-matches #"The slowest moment used 9.4 ms, at \d\d:\d\d:\d\d, with 16 lasers\." (:detail (measured :shorter 15 0))))
  (is (nil? (:use-ms (measured :same 30 0))) "nothing to change")
  (let [{:keys [headline detail use-ms]} (measured :longer 45 2)]
    (is (= 45 use-ms))
    (is (str/includes? headline "15 ms later, and FB3 and FB4 draw for up to that much longer after E-STOP"))
    (is (str/ends-with? detail "With 30 ms, lasers would have gone dark 2 times.")))
  (is (str/starts-with? (:headline (measured :too-slow 60 1)) "This computer needs more than the 60 ms allowed"))
  (doseq [outcome [:no-queue :stopped :streaming :failed]]
    (is (= [:headline] (keys (lead-test/result-texts {:outcome outcome}))) (str outcome " offers nothing"))))

(deftest progress-test
  (is (= {:part 0.5 :text "About 6 minutes left. Streaming ends the test."} (lead-test/progress {:done-secs 330 :total-secs 660})))
  (is (= "About 1 minute left. Streaming ends the test." (:text (lead-test/progress {:done-secs 660 :total-secs 660}))))
  (is (= 0.0 (:part (lead-test/progress {})))))

(deftest now-texts-test
  (let [now (fn [output lead-ms & lasers] (lead-test/now-texts (assoc-in (apply state false lasers) [:config :output] output) lead-ms))
        tested {:lead-ms 15 :lead-test {:at-ms 1798545720000 :worst-ms 9.4 :lasers 1}}]
    (is (= {:headline "This computer keeps 30 ms of light queued for each laser with a buffer (the default)." :default? true :details []}
           (now nil 30 fifo)))
    (is (re-matches #"From a test on 2\d Dec 2026, \d\d:\d\d with 1 laser\." (first (:details (now tested 15 fifo)))))
    (is (str/ends-with? (first (:details (now tested 15 fifo fifo))) "2 are on now, so test again."))
    (is (str/starts-with? (first (:details (now nil 30 (assoc fifo :lead-ms 30) fifo))) "1 laser keeps the Lead set on its card."))
    (testing "a settings.edn with anything in it still reads"
      (doseq [bad [##NaN ##Inf "x" nil [] {}]]
        (is (= [] (:details (now {:lead-ms 15 :lead-test {:at-ms bad :lasers bad}} 15 fifo))) (pr-str bad))
        (is (= [] (:details (now {:lead-ms 15 :lead-test bad} 15 fifo))) (pr-str bad))))))
