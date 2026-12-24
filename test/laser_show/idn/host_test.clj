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
  (:kind (idn-host/typed-shared host interfaces)))

(deftest certain-without-an-interface-list-test
  (doseq [host ["255.255.255.255" " 255.255.255.255 " "4294967295" "255.255.65535" "::ffff:255.255.255.255"]]
    (is (= {:kind :broadcast :address "255.255.255.255"} (idn-host/typed-shared host [])) (pr-str host)))
  (doseq [host ["224.0.0.0" "224.0.0.1" "239.255.255.255" "ff02::1" "[ff02::1]" "ff0e::1234" "::ffff:239.0.0.1"]]
    (is (= :multicast (kind-of host [])) host)))

(deftest directed-broadcast-test
  (testing "every address of a /22, /24, /30, /31 and /32: only the first and the last of a network with two are shared"
    (doseq [[address prefix size reported] [["10.0.4.9" 22 1024 "10.0.7.255"] ["10.0.4.9" 24 256 "10.0.4.255"]
                                            ["10.0.4.9" 30 4 "10.0.4.11"] ["10.0.4.8" 31 2 "10.0.4.9"]
                                            ["10.0.4.9" 31 2 "10.0.4.9"] ["10.0.4.9" 32 1 "10.0.4.9"]]
            broadcast [reported nil]]
      (let [base (- 9 (mod 9 size))
            text #(str "10.0." (+ 4 (quot % 256)) "." (mod % 256))
            shared (filterv #(kind-of (text %) [(iface address prefix broadcast)]) (range base (+ base size)))]
        (is (= (if (<= prefix 30) [base (+ base size -1)] []) shared) (str address "/" prefix ", " broadcast)))))
  (testing "the same address on a wider network, on another network, or with no list, is one unit's"
    (is (= :broadcast (kind-of "10.0.0.255" [home])))
    (is (nil? (kind-of "10.0.0.255" [(iface "10.0.0.176" 16 "10.0.255.255")])))
    (is (nil? (kind-of "10.0.1.255" [home])))
    (is (nil? (kind-of "10.0.0.255" []))))
  (testing "any interface that is up counts, loopback too"
    (is (= :broadcast (kind-of "10.0.0.255" [(iface "192.168.1.20" 24 "192.168.1.255") home])))
    (is (nil? (kind-of "10.0.0.255" [(assoc home :up? false)])))
    (is (= :broadcast (kind-of "127.255.255.255" [(iface "127.0.0.1" 8 nil :loopback? true)]))))
  (testing "an interface's own broadcast address counts when the prefix doesn't give it, unless its /31 or /32 holds it"
    (is (= :broadcast (kind-of "10.0.0.127" [(iface "10.0.0.176" 24 "10.0.0.127")])))
    (is (nil? (kind-of "10.0.0.9" [(iface "10.0.0.9" 32 "10.0.0.9")])))
    (is (nil? (kind-of "0.0.0.0" [(iface "10.0.0.9" 24 "0.0.0.0")])))))

(deftest odd-interface-data-warns-of-nothing-more-test
  (doseq [odd [{} {:up? true} (iface nil 24 nil) (iface "fe80::1" 24 nil) (iface "10.0.0.176" 0 nil)
               (iface "10.0.0.176" -1 nil) (iface "10.0.0.176" 64 nil) (iface "10.0.0.176" nil nil)]]
    (is (nil? (kind-of "10.0.0.255" [odd])) (pr-str odd))
    (is (= :broadcast (kind-of "255.255.255.255" [odd])) (pr-str odd))))

(deftest one-units-host-test
  (doseq [host ["10.0.0.5" "127.0.0.1" "::1" "fe80::1" "localhost" "truss.local" "1.2.3.4.5" "256.1.1.1" "" "  " nil 7
                "240.0.0.1" "223.255.255.255"]]
    (is (nil? (idn-host/typed-shared host [home])) (pr-str host))))

(deftest shared-host-test
  (let [found (fn [host address] {:state :silent :host host :address address})
        shared (fn [host reach] (idn-host/shared-host host reach [home]))]
    (is (= {:kind :broadcast :address "10.0.0.255"} (shared "10.0.0.255" nil) (shared "all.example" (found "all.example" "10.0.0.255"))
           (shared " all.example " (found "all.example" "10.0.0.255")))
        "as written, or as its check looked it up")
    (is (= {:kind :broadcast :address "10.0.0.255"} (shared "10.0.0.255" (found "10.0.0.5" "10.0.0.5"))))
    (testing "a check of another host counts for nothing"
      (doseq [host ["10.0.0.5" "truss.local" nil 7]]
        (is (nil? (shared host (found "10.0.0.255" "10.0.0.255"))) (pr-str host))
        (is (nil? (idn-host/check-of host (found "10.0.0.255" "10.0.0.255"))))))
    (is (nil? (idn-host/check-of nil nil)))
    (is (nil? (shared "truss.local" {:state :failed :host "truss.local"})) "not looked up")))

(deftest on-network-test
  (let [on? (fn [ip network] (idn-host/on-network? (idn-host/ipv4-bits ip) network))]
    (is (true? (on? "10.1.200.7" {:address "10.1.0.1" :prefix 16})))
    (is (false? (on? "10.2.0.1" {:address "10.1.0.1" :prefix 16})))
    (is (true? (on? "10.0.0.9" {:address "10.0.0.8" :prefix 31})))
    (is (false? (on? "10.0.0.9" {:address "10.0.0.8" :prefix 32})))
    (is (true? (on? "10.0.0.9" {:address "192.0.2.1" :prefix 0})))
    (doseq [odd [{} {:address "10.0.0.8"} {:address "10.0.0.8" :prefix -1} {:address "10.0.0.8" :prefix 33} {:address "fe80::1" :prefix 24}]]
      (is (false? (on? "10.0.0.8" odd)) (pr-str odd))))
  (is (= [167772415 nil nil nil] (mapv idn-host/ipv4-bits ["10.0.0.255" "fe80::1" "truss.local" nil]))))
