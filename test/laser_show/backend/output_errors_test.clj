(ns laser-show.backend.output-errors-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.backend.output-errors :as output-errors]))

(use-fixtures :each (fn [f] (output-errors/clear!) (f) (output-errors/clear!)))

(defn- entries []
  (filterv #(= "laser-show.backend.output-errors" (str (:logger-ns %))) (log-test/the-log)))

(deftest message-says-what-a-driver-said-test
  (testing "an ex-info's message is written for people (a driver's \"E-stop active\"): as it is, so a card has room for it"
    (is (= "E-stop active" (output-errors/message (ex-info "E-stop active" {:reopen? true}))))
    (is (= "clojure.lang.ExceptionInfo" (output-errors/message (ex-info "" {}))) "with nothing to say, its class"))
  (testing "any other throwable keeps its class, which says what failed"
    (is (= "java.net.SocketException: Network is unreachable"
           (output-errors/message (java.net.SocketException. "Network is unreachable"))))
    (is (= "java.lang.NullPointerException" (output-errors/message (NullPointerException.)))))
  (testing "failure adds the java.net exception under it, whose message says which failure of the network it is"
    (doseq [[e expected]
            [[(java.net.SocketException. "Host is down")
              {:message "java.net.SocketException: Host is down" :cause {:class "java.net.SocketException" :message "Host is down"}}]
             [(ex-info "LSPS can't find host x" {} (java.net.UnknownHostException. "x"))
              {:message "LSPS can't find host x" :cause {:class "java.net.UnknownHostException" :message "x"}}]
             [(ex-info "gone" {} (java.net.SocketException.))
              {:message "gone" :cause {:class "java.net.SocketException" :message ""}}]
             [(ex-info "E-stop active" {}) {:message "E-stop active"}]
             ["In use by ShowCtl" {:message "In use by ShowCtl"}]]]
      (is (= expected (output-errors/failure e)))))
  (testing "a later failure of a key replaces both"
    (output-errors/report! [:engine :a] (java.net.SocketException. "Host is down"))
    (is (= {:class "java.net.SocketException" :message "Host is down"} (get-in (output-errors/snapshot) [[:engine :a] :cause])))
    (output-errors/report! [:engine :a] "In use by ShowCtl")
    (is (= {:message "In use by ShowCtl" :count 2} (dissoc (get (output-errors/snapshot) [:engine :a]) :first-ms :last-ms :logged-ms)))))

(deftest logs-once-then-throttled-test
  (let [now (atom 1000)
        e (ex-info "corner pin failed" {})]
    (with-redefs [output-errors/now-ms (fn [] @now)]
      (log-test/with-log
        (testing "the first failure logs a WARN with the stack"
          (output-errors/report! [:effect :a] e)
          (is (= 1 (count (entries))))
          (is (= :warn (:level (first (entries)))))
          (is (identical? e (:throwable (first (entries))))))
        (testing "repeats within 10 s only count"
          (dotimes [i 599]
            (reset! now (+ 1000 (* 16 (inc i))))
            (output-errors/report! [:effect :a] e))
          (is (= 1 (count (entries))))
          (is (= 600 (get-in (output-errors/snapshot) [[:effect :a] :count]))))
        (testing "after 10 s one WARN says how often it failed meanwhile"
          (reset! now 11000)
          (output-errors/report! [:effect :a] e)
          (is (= 2 (count (entries))))
          (let [{:keys [level message throwable]} (second (entries))]
            (is (= :warn level))
            (is (nil? throwable))
            (is (str/includes? message "still failing: 600 times in the last 10 s"))))
        (testing "a new message for the same key waits for the next slot, then logs its stack"
          (let [other (ex-info "bad params" {})]
            (reset! now 12000)
            (output-errors/report! [:effect :a] other)
            (is (= 2 (count (entries))))
            (reset! now 21000)
            (output-errors/report! [:effect :a] other)
            (is (= 3 (count (entries))))
            (is (identical? other (:throwable (nth (entries) 2))))))
        (testing "another key logs on its own"
          (output-errors/report! [:preview] (AssertionError. "boom"))
          (is (= 4 (count (entries)))))))))

(deftest ok-logs-recovery-once-test
  (log-test/with-log
    (let [e (ex-info "provider failed" {})]
      (dotimes [_ 5] (output-errors/report! [:provider :a] e))
      (is (= 1 (count (entries))))
      (output-errors/ok! [:provider :a])
      (is (= 2 (count (entries))))
      (let [{:keys [level message]} (second (entries))]
        (is (= :info level))
        (is (str/includes? message "recovered after 5 failures")))
      (is (not (contains? (output-errors/snapshot) [:provider :a])))
      (output-errors/ok! [:provider :a])
      (output-errors/ok! [:never-failed])
      (is (= 2 (count (entries))) "ok! of a key that isn't failing logs nothing")
      (testing "failing again after recovery logs the stack again"
        (output-errors/report! [:provider :a] e)
        (is (= 3 (count (entries))))
        (is (identical? e (:throwable (nth (entries) 2))))))))

(deftest forget-clears-a-key-without-a-recovery-test
  (log-test/with-log
    (let [e (ex-info "send failed" {})]
      (output-errors/report! [:engine :p] e)
      (output-errors/report! [:engine :q] e)
      (is (= 2 (count (entries))))
      (output-errors/forget! [:engine :p])
      (is (= #{[:engine :q]} (set (keys (output-errors/snapshot)))) "only that key goes")
      (is (= 2 (count (entries))) "and nothing is logged")
      (output-errors/forget! [:never-failed])
      (is (= #{[:engine :q]} (set (keys (output-errors/snapshot)))))
      (testing "the key's next failure logs its stack, as a first one"
        (output-errors/report! [:engine :p] e)
        (is (= 3 (count (entries))))
        (is (identical? e (:throwable (nth (entries) 2))))))))
