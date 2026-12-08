(ns integration.idn-hello-test
  "Integration tests for IDN-Hello protocol - tests that send actual network packets.
   These tests should only be run when you want to test against real network infrastructure."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.idn.hello :as hello]))

(deftest send-to-dac-test
  (testing "Send to registered and non-existent DACs"
    (hello/clear-dac-registry!)
    (hello/register-dac! :test-dac {:address "127.0.0.1" :port 7255})
    (let [socket (hello/create-udp-socket)]
      (try
        (is (false? (hello/send-to-dac! :nonexistent socket (byte-array [0x00]))))
        (is (true? (hello/send-to-dac! :test-dac socket (byte-array [0x00]))))
        (finally (.close socket))))))

(deftest send-to-all-dacs-test
  (testing "Sends to all registered DACs"
    (hello/clear-dac-registry!)
    (let [socket (hello/create-udp-socket)]
      (try
        (is (empty? (hello/send-to-all-dacs! socket (byte-array [0x00]))))
        
        (hello/register-dac! :dac1 {:address "127.0.0.1" :port 7255})
        (hello/register-dac! :dac2 {:address "127.0.0.1" :port 7256})
        (let [results (hello/send-to-all-dacs! socket (byte-array [0x00]))]
          (is (= 2 (count results)))
          (is (every? true? (vals results))))
        (finally (.close socket))))))
