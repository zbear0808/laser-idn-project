(ns laser-show.output.discovery-test
  "Scan's broadcast addresses, worked out from the network interfaces as data. Nothing here
   sends anything: interfaces only reads the machine's own list, and IDN's
   discovery is redefined where its devices are read."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.idn.hello :as hello]
            [laser-show.output.discovery :as discovery]
            [laser-show.output.networks :as networks]))

(defn- iface [name & {:keys [up? loopback? broadcasts] :or {up? true loopback? false broadcasts []}}]
  {:name name :up? up? :loopback? loopback? :broadcasts broadcasts})

(deftest broadcast-addresses-from-interfaces-test
  (testing "the broadcast addresses of the interfaces that are up, loopback left out"
    (is (= ["192.168.1.255" "10.0.0.255"]
           (discovery/broadcast-addresses [(iface "lo0" :loopback? true :broadcasts ["127.255.255.255"])
                                           (iface "en0" :broadcasts ["192.168.1.255"])
                                           (iface "en1" :broadcasts ["10.0.0.255"])]))
        "Wi-Fi and Ethernet, both up: in interface order")
    (is (= ["10.0.255.255"] (discovery/broadcast-addresses [(iface "eth0" :broadcasts ["10.0.255.255"])]))
        "a /16")
    (is (= [] (discovery/broadcast-addresses [(iface "lo" :loopback? true :broadcasts ["127.255.255.255"])]))
        "only loopback")
    (is (= [] (discovery/broadcast-addresses [(iface "en0")])) "no IPv4")
    (is (= [] (discovery/broadcast-addresses [])) "no interfaces"))
  (testing "an interface that is down, a point-to-point link with no broadcast, and one address twice"
    (is (= ["10.0.0.255" "172.16.255.255"]
           (discovery/broadcast-addresses [(iface "en0" :up? false :broadcasts ["192.168.1.255"])
                                           (iface "utun0" :broadcasts [nil])
                                           (iface "en1" :broadcasts [nil "10.0.0.255" "10.1.0.255"])
                                           (iface "bridge0" :broadcasts ["10.0.0.255"])
                                           (iface "en2" :broadcasts ["172.16.255.255"])]))
        "one usable IPv4 broadcast per interface, each address once")))

(deftest interfaces-are-data-test
  (let [found (networks/interfaces)]
    (is (vector? found))
    (is (every? #(and (string? (:name %)) (boolean? (:up? %)) (boolean? (:loopback? %)) (vector? (:broadcasts %)))
                found)
        "this machine's interfaces, read as data (nothing is sent)")
    (is (every? #(and (vector? (:networks %))
                      (every? (fn [{:keys [address prefix]}] (and (string? address) (<= 0 prefix 32))) (:networks %)))
                found)
        "each IPv4 address with its prefix length, for \"isn't on this computer's networks\"")
    (is (some #(= {:address "127.0.0.1" :prefix 8} %) (mapcat :networks found)) "loopback is among them")
    (is (every? string? (discovery/broadcast-addresses found)))))

(deftest idn-device-names-test
  (testing "a name field of zeros reads as \"\" (Hello §4.1.2, §4.2.3): a unit without a name is
            named after its address, and a service without one loses its blank :name, so a new
            projector for it is named after the unit (events/handlers/projector.clj)"
    (with-redefs [hello/discover-devices-with-services
                  (fn [& _] [{:address "10.0.0.5" :host-name "" :unit-id "07 01 00 04 A3 93 DB FB" :port 7255
                              :services [{:service-id 1 :service-type 0x01 :name ""}
                                         {:service-id 2 :service-type 0x01 :name "Center"}]
                              :relays []}])]
      (let [[device] (#'discovery/idn-devices {:broadcast-address "10.0.0.255" :timeout-ms 100})]
        (is (= "10.0.0.5" (:host-name device)))
        (is (= [{:service-id 1 :service-type 0x01} {:service-id 2 :service-type 0x01 :name "Center"}]
               (:services device)))))))

(deftest no-answer-text-says-whole-seconds-plainly-test
  (is (= "no answer within 3 s" (discovery/no-answer-text 3000)))
  (is (= "no answer within 1 s" (discovery/no-answer-text 1000)))
  (is (= "no answer within 0.2 s" (discovery/no-answer-text 200)))
  (is (= "no answer within 1.5 s" (discovery/no-answer-text 1500))))

(deftest idn-scans-every-interface-test
  (let [asked (atom nil)]
    (with-redefs [hello/discover-devices-with-services (fn [& args] (reset! asked (vec args)) [])]
      (#'discovery/idn-devices {:broadcast-address "255.255.255.255" :timeout-ms 3000
                                :broadcast-addresses ["192.168.1.255" "10.0.0.255"]})
      (is (= [["255.255.255.255" "192.168.1.255" "10.0.0.255"] 2800] @asked)
          "the limited broadcast, then each network's (a laptop on Wi-Fi with the DAC on Ethernet),
           ending 200 ms before the scan drops a late discoverer")
      (#'discovery/idn-devices {:broadcast-address "255.255.255.255" :timeout-ms 100 :broadcast-addresses []})
      (is (= [["255.255.255.255"] 0] @asked) "no network up: the limited broadcast alone"))))
