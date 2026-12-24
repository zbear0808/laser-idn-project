(ns laser-show.idn.host-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.idn.host :as idn-host]))

(defn- iface
  [address prefix broadcast & {:as more}]
  (merge {:name "en0" :up? true :loopback? false :broadcasts (if broadcast [broadcast] [])
          :networks [{:address address :prefix prefix}]}
         more))

(def ^:private home (iface "10.0.0.176" 24 "10.0.0.255"))

(defn- kind-of
  [host interfaces]
  (:kind (idn-host/typed-refusal host interfaces)))

(deftest certain-without-an-interface-list-test
  (doseq [host ["255.255.255.255" " 255.255.255.255 " "4294967295" "255.255.65535" "::ffff:255.255.255.255"]]
    (is (= {:kind :broadcast :address "255.255.255.255"} (idn-host/typed-refusal host [])) (pr-str host)))
  (doseq [host ["224.0.0.0" "224.0.0.1" "239.255.255.255" "ff02::1" "[ff02::1]" "ff0e::1234" "::ffff:239.0.0.1"]]
    (is (= :multicast (kind-of host [])) host)))

(deftest directed-broadcast-test
  (testing "every address of a /22, /24, /30, /31 and /32: only the first and the last of a network with two are refused"
    (doseq [[address prefix size] [["10.0.4.9" 22 1024] ["10.0.4.9" 24 256] ["10.0.4.9" 30 4] ["10.0.4.9" 31 2] ["10.0.4.9" 32 1]]]
      (let [base (- 9 (mod 9 size))
            text #(str "10.0." (+ 4 (quot % 256)) "." (mod % 256))
            refused (filterv #(kind-of (text %) [(iface address prefix nil)]) (range base (+ base size)))]
        (is (= (if (<= prefix 30) [base (+ base size -1)] []) refused) (str "/" prefix)))))
  (testing "the same address on a wider network, on another network, or with no list, is one unit's"
    (is (= :broadcast (kind-of "10.0.0.255" [home])))
    (is (nil? (kind-of "10.0.0.255" [(iface "10.0.0.176" 16 "10.0.255.255")])))
    (is (nil? (kind-of "10.0.1.255" [home])))
    (is (nil? (kind-of "10.0.0.255" []))))
  (testing "any interface that is up counts, loopback too"
    (is (= :broadcast (kind-of "10.0.0.255" [(iface "192.168.1.20" 24 "192.168.1.255") home])))
    (is (nil? (kind-of "10.0.0.255" [(assoc home :up? false)])))
    (is (= :broadcast (kind-of "127.255.255.255" [(iface "127.0.0.1" 8 nil :loopback? true)]))))
  (testing "an interface's own broadcast address counts when the prefix doesn't give it, unless it is the computer's own"
    (is (= :broadcast (kind-of "10.0.0.127" [(iface "10.0.0.176" 24 "10.0.0.127")])))
    (is (nil? (kind-of "10.0.0.9" [(iface "10.0.0.9" 32 "10.0.0.9")])))
    (is (nil? (kind-of "0.0.0.0" [(iface "10.0.0.9" 24 "0.0.0.0")])))))

(deftest odd-interface-data-refuses-nothing-more-test
  (doseq [odd [{} {:up? true} (iface nil 24 nil) (iface "fe80::1" 24 nil) (iface "10.0.0.176" 0 nil)
               (iface "10.0.0.176" -1 nil) (iface "10.0.0.176" 64 nil) (iface "10.0.0.176" nil nil)]]
    (is (nil? (kind-of "10.0.0.255" [odd])) (pr-str odd))
    (is (= :broadcast (kind-of "255.255.255.255" [odd])) (pr-str odd))))

(deftest one-units-host-test
  (doseq [host ["10.0.0.5" "127.0.0.1" "::1" "fe80::1" "localhost" "truss.local" "1.2.3.4.5" "256.1.1.1" "" "  " nil 7
                "240.0.0.1" "223.255.255.255"]]
    (is (nil? (idn-host/typed-refusal host [home])) (pr-str host))))
