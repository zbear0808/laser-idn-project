(ns laser-show.test-support.fake-dac-test
  (:require [clojure.test :as test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [laser-show.idn.hello :as hello]
            [laser-show.test-support.fake-dac :as fake-dac])
  (:import [java.net DatagramPacket DatagramSocket InetAddress]))

(defn- send-abort! [fake]
  (with-open [s (DatagramSocket. 0 (InetAddress/getLoopbackAddress))]
    (let [b (hello/create-packet-header hello/CMD_RT_ABORT 0 1)]
      (.send s (DatagramPacket. b (alength b) (InetAddress/getLoopbackAddress) (int (:port fake)))))
    (dac/wait-for! #(pos? @(:arrived fake)) 2000)))

(defn- checked-reports [skip-rules]
  (let [seen (atom [])
        arrived (atom nil)
        skip (atom #{:left-over})]
    (binding [test/report (fn [m] (swap! seen conj (:type m)))]
      (fake-dac/with-checked-dac skip (fn [fake]
                                        (is (= #{} @skip) "reset for each test")
                                        (swap! skip into skip-rules)
                                        (reset! arrived (send-abort! fake)))))
    (conj @seen (boolean @arrived))))

(deftest with-checked-dac-fails-on-a-broken-stream-test
  (testing "an abort is a command laser-show never sends"
    (is (= [:pass :fail true] (checked-reports #{}))))
  (testing "the rule it breaks, skipped"
    (is (= [:pass :pass true] (checked-reports #{:hello-header})))))

(deftest a-fake-dac-has-a-port-the-os-never-hands-out-test
  (let [fakes [(fake-dac/start!) (fake-dac/start! {:name "Other"})]
        [held other] (map :port fakes)]
    (try
      (is (every? #(<= 20000 % 29999) [held other]))
      (is (not= held other))
      (testing "a port another fake DAC holds is passed over, though both set SO_REUSEADDR"
        (is (< held (#'fake-dac/free-port (range held (+ held 100))))))
      (finally (run! dac/stop! fakes)))))
