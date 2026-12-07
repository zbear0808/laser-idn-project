(ns laser-show.idn.hello-test
  "Unit tests for IDN-Hello protocol implementation."
  (:require [clojure.test :refer [deftest testing is]]
            [clojure.string :as str]
            [laser-show.idn.hello :as idn]))


;; Test Fixtures - Pre-defined byte arrays for testing


;; Valid scan response: command=0x11, struct-size=40 (Hello §4.1.2: 4 octets, a
;; 16-octet unit ID and a 20-octet host name; a real device's says 40, see
;; reference-test), version=2.5, status=0x91 (malfunction+occupied+realtime)
;; Hostname "TestDAC" starts at byte 24
(def valid-scan-response
  (byte-array [0x11 0x00 0x00 0x00   ; header (command 0x11)
               40 0x25 0x91 0x00     ; struct-size=40, version=2.5, status=0x91, reserved
               0x00 0x00 0x00 0x00   ; bytes 8-11
               0x00 0x00 0x00 0x00   ; bytes 12-15
               0x00 0x00 0x00 0x00   ; bytes 16-19
               0x00 0x00 0x00 0x00   ; bytes 20-23
               0x54 0x65 0x73 0x74   ; "Test" (bytes 24-27)
               0x44 0x41 0x43 0x00   ; "DAC\0" (bytes 28-31)
               0x00 0x00 0x00 0x00   ; padding (bytes 32-35)
               0x00 0x00 0x00 0x00   ; padding (bytes 36-39)
               0x00 0x00 0x00 0x00])); padding (bytes 40-43)


;; Packet Header Tests


(deftest packet-header-test
  (testing "Creates and parses headers correctly"
    (let [header (idn/create-packet-header 0x40 5 258)
          parsed (idn/parse-packet-header header)]
      (is (= 4 (alength header)))
      (is (= 0x40 (:command parsed)))
      (is (= 5 (:client-group parsed)))
      (is (= 258 (:sequence parsed)))))
  
  (testing "Client group is masked to 4 bits"
    (let [header (idn/create-packet-header 0x40 0xFF 1)
          parsed (idn/parse-packet-header header)]
      (is (= 0x0F (:client-group parsed)))))
  
  (testing "Extracts payload when present"
    (let [data (byte-array [0x40 0x00 0x00 0x01 0xAA 0xBB 0xCC])
          parsed (idn/parse-packet-header data)]
      (is (= 3 (alength (:payload parsed))))))
  
  (testing "Returns nil for invalid data"
    (is (nil? (idn/parse-packet-header (byte-array [0x40 0x00]))))
    (is (nil? (idn/parse-packet-header nil))))

  (testing "the command is one octet and the sequence 16 bits, both unsigned (Hello §2.1)"
    (is (= [0xC5 3 0xFFFE]
           ((juxt :command :client-group :sequence)
            (idn/parse-packet-header (byte-array (map unchecked-byte [0xC5 0x03 0xFF 0xFE]))))))))

(deftest command-words-test
  (testing "each command is the Hello draft's word (Hello §2.1; IDNCMD_* in Wireshark's packet-idn.c)"
    (is (= [0x08 0x09 0x0C 0x0D 0x10 0x11 0x12 0x13 0x40 0x41 0x44 0x45 0x46 0x47]
           [idn/CMD_PING_REQUEST idn/CMD_PING_RESPONSE
            idn/CMD_CLIENT_GROUP_REQUEST idn/CMD_CLIENT_GROUP_RESPONSE
            idn/CMD_SCAN_REQUEST idn/CMD_SCAN_RESPONSE
            idn/CMD_SERVICE_MAP_REQUEST idn/CMD_SERVICE_MAP_RESPONSE
            idn/CMD_RT_CHANNEL_MESSAGE idn/CMD_RT_CHANNEL_MESSAGE_ACK
            idn/CMD_RT_CLOSE idn/CMD_RT_CLOSE_ACK
            idn/CMD_RT_ABORT idn/CMD_RT_ACKNOWLEDGE]))))

(deftest bytes-to-hex-test
  (testing "Converts bytes to hex string"
    (is (= "40 00 01 02" (idn/bytes-to-hex (byte-array [0x40 0x00 0x01 0x02]))))
    (is (= "FF" (idn/bytes-to-hex (byte-array [-1]))))
    (is (= "" (idn/bytes-to-hex (byte-array 0))))))


;; Scan Response Parsing Tests


(deftest parse-scan-response-test
  (testing "Parses valid scan response"
    (let [parsed (idn/parse-scan-response valid-scan-response)]
      (is (= 40 (:struct-size parsed)))
      (is (= {:major 2 :minor 5} (:protocol-version parsed)))
      (is (:malfunction (:status parsed)))
      (is (:occupied (:status parsed)))
      (is (:realtime (:status parsed)))
      (is (not (:offline (:status parsed))))
      (is (str/starts-with? (:host-name parsed) "TestDAC"))))
  
  (testing "Returns nil for too-short response"
    (is (nil? (idn/parse-scan-response (byte-array 20)))))

  (testing "the host name ends where its zero padding begins (Hello §4.1.2)"
    (is (= "TestDAC" (:host-name (idn/parse-scan-response valid-scan-response))))
    (is (= "TestDAC" (:host-name (idn/parse-scan-response (doto (aclone ^bytes valid-scan-response)
                                                             (aset-byte 34 (byte 0x58))))))
        "an octet past the first 0x00 isn't part of the name")
    (let [full (aclone ^bytes valid-scan-response)]
      (doseq [[i c] (map-indexed vector "Twenty-octet-name-OK")]
        (aset-byte full (+ 24 i) (byte (int c))))
      (is (= "Twenty-octet-name-OK" (:host-name (idn/parse-scan-response full)))
          "a name that fills its 20 octets has no 0x00, and all of them are the name"))
    (let [utf-8 (aclone ^bytes valid-scan-response)]
      (doseq [[i b] (map-indexed vector [0x4C 0xC3 0xA4 0x73 0x65 0x72 0x00 0x00])]
        (aset-byte utf-8 (+ 24 i) (unchecked-byte b)))
      (is (= "Läser" (:host-name (idn/parse-scan-response utf-8))) "UTF-8")))

  (testing "the struct size SHALL be checked (Hello §4.1.2): a reply too short for its struct is nil"
    (is (nil? (idn/parse-scan-response (java.util.Arrays/copyOf ^bytes valid-scan-response 40)))
        "36 octets after the header")
    (is (nil? (idn/parse-scan-response (doto (aclone ^bytes valid-scan-response) (aset-byte 4 (byte 36)))))
        "a struct size of 36, under §4.1.2's 40")
    (is (nil? (idn/parse-scan-response (doto (aclone ^bytes valid-scan-response) (aset-byte 4 (byte 48)))))
        "a struct size of 48 with 40 octets sent")
    (is (nil? (idn/parse-scan-response (byte-array [0x11 0 0 0]))) "the header alone")
    (is (nil? (idn/parse-scan-response nil))))

  (testing "a longer struct, a later version's, is read for the fields §4.1.2 has"
    (let [b (byte-array 52)]
      (System/arraycopy valid-scan-response 0 b 0 44)
      (aset-byte b 4 (byte 48))
      (is (= {:struct-size 48 :host-name "TestDAC" :protocol-version {:major 2 :minor 5}}
             (select-keys (idn/parse-scan-response b) [:struct-size :host-name :protocol-version]))))))

(defn- map-entry-octets
  "A service map entry (Hello §4.2.3): service ID, type, flags, relay
   number, the name padded to 20 octets with zeros, then extra octets."
  [[service-id service-type flags relay-number name] extra]
  (let [name-octets (.getBytes ^String name "UTF-8")]
    (concat [service-id service-type flags relay-number] name-octets
            (repeat (- 20 (count name-octets)) 0) extra)))

(defn- service-map-reply
  "A service map response (Hello §4.2.2) to request 1: struct size 4,
   entry-size, then the relay and service entries."
  [entry-size relays services & {:keys [extra] :or {extra []}}]
  (byte-array (map unchecked-byte
                   (concat [0x13 0x00 0x00 0x01 4 entry-size (count relays) (count services)]
                           (mapcat #(map-entry-octets % extra) relays)
                           (mapcat #(map-entry-octets % extra) services)))))

(deftest parse-service-map-response-test
  (testing "names end at their zero padding (Hello §4.2.3), a relay's and a service's alike"
    (let [parsed (idn/parse-service-map-response
                  (service-map-reply 24 [[0 0 0 1 "Bridge"]] [[1 0x80 1 0 "Center"] [2 0x80 0 1 "Left"]]))]
      (is (= [{:service-id 0 :service-type 0 :flags {:default-service false} :relay-number 1 :name "Bridge"}]
             (:relays parsed)))
      (is (= [{:service-id 1 :service-type 0x80 :flags {:default-service true} :relay-number 0 :name "Center"}
              {:service-id 2 :service-type 0x80 :flags {:default-service false} :relay-number 1 :name "Left"}]
             (:services parsed)))))
  (testing "a later version's longer entry: the name is still octets 4-23"
    (is (= ["Center"]
           (mapv :name (:services (idn/parse-service-map-response
                                   (service-map-reply 28 [] [[1 0x80 0 0 "Center"]] :extra [0x41 0x42 0x43 0x44])))))))
  (testing "the struct and entry sizes SHALL be checked (Hello §4.2.2): too small, or cut short, is nil"
    (is (nil? (idn/parse-service-map-response (service-map-reply 2 [] [[1 0x80 0 0 "A"]])))
        "an entry size under §4.2.3's 24 octets")
    (is (nil? (idn/parse-service-map-response (doto (service-map-reply 24 [] [[1 0x80 0 0 "A"]])
                                                (aset-byte 4 (byte 2)))))
        "a struct size under §4.2.2's 4 octets")
    (is (nil? (idn/parse-service-map-response
               (java.util.Arrays/copyOf ^bytes (service-map-reply 24 [] [[1 0x80 0 0 "A"] [2 0x80 0 0 "B"]]) 40)))
        "the second entry cut short")
    (is (nil? (idn/parse-service-map-response (byte-array [0x13 0 0 1 4 24]))) "the header cut short"))
  (testing "no entries need no entry size"
    (is (= {:relays [] :services []}
           (select-keys (idn/parse-service-map-response (service-map-reply 0 [] [])) [:relays :services])))))

(deftest filter-laser-services-test
  (testing "laser outputs: type 0x80, IDN-Stream rev 002's standard laser projector (§1.2), and 0x01,
            which units made before rev 002 report (Hello §4.2.3 leaves types to IDN-Stream). Not
            0x81-0x83, the versions §1.2 keeps the low two bits for (the owner's decision #23)"
    (is (= [1 2] (mapv :service-id (idn/filter-laser-services
                                    [{:service-id 1 :service-type 0x80} {:service-id 2 :service-type 0x01}
                                     {:service-id 3 :service-type 0x00} {:service-id 4 :service-type 0x05}
                                     {:service-id 5 :service-type 0x84} {:service-id 6 :service-type 0x02}
                                     {:service-id 7 :service-type 0x81} {:service-id 8 :service-type 0x83}]))))))

(deftest discover-devices-leaves-out-malformed-replies-test
  (testing "a scan response that doesn't parse is left out, and the scan goes on (Hello §4.1.2)"
    (let [from-loopback #(hash-map :data % :address (java.net.InetAddress/getLoopbackAddress) :port 7255)
          replies (atom [(from-loopback (byte-array (concat [0x11 0 0 0] (repeat 36 0))))
                         (from-loopback valid-scan-response)])]
      (with-redefs [idn/send-scan-request (fn [& _] nil)
                    idn/receive-packet (fn [& _] (let [[r] @replies] (swap! replies rest) r))]
        (is (= ["TestDAC"] (mapv :host-name (idn/discover-devices "127.255.255.255" 100))))))))


;; Wrap Channel Message Tests


(deftest wrap-channel-message-test
  (testing "Wraps message with header"
    (idn/reset-sequence-counter!)
    (let [input-msg (byte-array [0xAA 0xBB 0xCC])
          wrapped (idn/wrap-channel-message input-msg {:client-group 5 :sequence 1000})
          parsed (idn/parse-packet-header wrapped)]
      (is (= 7 (alength wrapped)))
      (is (= idn/CMD_RT_CHANNEL_MESSAGE (:command parsed)))
      (is (= 5 (:client-group parsed)))
      (is (= 1000 (:sequence parsed)))
      (is (= 3 (alength (:payload parsed))))))
  
  (testing "Auto-increments sequence"
    (idn/reset-sequence-counter!)
    (let [parsed1 (idn/parse-packet-header (idn/wrap-channel-message (byte-array [0x00])))
          parsed2 (idn/parse-packet-header (idn/wrap-channel-message (byte-array [0x00])))]
      (is (= 1 (- (:sequence parsed2) (:sequence parsed1)))))))

(deftest wrap-channel-message-allocates-only-the-packet-test
  (testing "Wrapping, done for every packet sent, allocates about the packet itself
            (a reflective alength made it about 90 KB per call)"
    (let [mx (java.lang.management.ManagementFactory/getThreadMXBean)
          msg (byte-array 8024)
          wrap #(idn/wrap-channel-message msg {:sequence 1})]
      (when (and (instance? com.sun.management.ThreadMXBean mx)
                 (.isThreadAllocatedMemorySupported ^com.sun.management.ThreadMXBean mx))
        (dotimes [_ 2000] (wrap))
        (let [before (.getCurrentThreadAllocatedBytes ^com.sun.management.ThreadMXBean mx)
              _ (dotimes [_ 1000] (wrap))
              per-call (/ (- (.getCurrentThreadAllocatedBytes ^com.sun.management.ThreadMXBean mx)
                             before)
                          1000.0)]
          (is (< per-call (* 2 (+ 4 (alength msg))))
              (str per-call " bytes allocated per call")))))))


;; Socket Tests


(deftest create-udp-socket-test
  (testing "Creates functional socket"
    (let [socket (idn/create-udp-socket)]
      (try
        (is (not (.isClosed socket)))
        (finally (.close socket))))
    (let [socket (idn/create-udp-socket 0)]
      (try
        (is (pos? (.getLocalPort socket)))
        (finally (.close socket))))))


;; DAC Registry Tests


(deftest dac-registry-test
  (testing "Register, update, and unregister DACs"
    (idn/clear-dac-registry!)
    (is (empty? (idn/list-dacs)))
    
    (idn/register-dac! :dac1 {:address "192.168.1.101"})
    (idn/register-dac! :dac2 {:address "192.168.1.102" :client-group 5})
    (is (= 2 (count (idn/list-dacs))))
    
    (let [dac1 (idn/get-dac :dac1)]
      (is (= "192.168.1.101" (:address dac1)))
      (is (= idn/IDN_HELLO_PORT (:port dac1)))
      (is (= 0 (:client-group dac1))))
    
    (idn/update-dac! :dac1 {:client-group 3})
    (is (= 3 (:client-group (idn/get-dac :dac1))))
    
    (idn/update-dac! :nonexistent {:address "1.2.3.4"})
    (is (nil? (idn/get-dac :nonexistent)))
    
    (idn/unregister-dac! :dac1)
    (is (= 1 (count (idn/list-dacs))))
    
    (idn/clear-dac-registry!)
    (is (empty? (idn/list-dacs)))))


;; Per-DAC Sequence Counter Tests


(deftest dac-sequence-counter-test
  (testing "Independent sequence counters per DAC"
    (idn/reset-all-dac-sequences!)
    (is (= 1 (idn/get-dac-sequence :dac-a)))
    (is (= 2 (idn/get-dac-sequence :dac-a)))
    (is (= 1 (idn/get-dac-sequence :dac-b)))
    (is (= 3 (idn/get-dac-sequence :dac-a)))
    (is (= 2 (idn/get-dac-sequence :dac-b)))
    
    (idn/reset-dac-sequence! :dac-a)
    (is (= 1 (idn/get-dac-sequence :dac-a)))
    (is (= 3 (idn/get-dac-sequence :dac-b)))))

(deftest dac-sequence-wrap-test
  (testing "Sequence wraps at 16-bit boundary"
    (idn/reset-all-dac-sequences!)
    (dotimes [_ 65534] (idn/get-dac-sequence :wrap-test))
    (is (= 65535 (idn/get-dac-sequence :wrap-test)))
    (is (= 0 (idn/get-dac-sequence :wrap-test)))
    (is (= 1 (idn/get-dac-sequence :wrap-test)))))


;; Available DACs Filter Tests


(deftest get-available-dacs-test
  (testing "Filters DACs by status"
    (idn/clear-dac-registry!)
    (idn/register-dac! :good {:address "1.1.1.1" :status {:offline false :malfunction false :excluded false :occupied false}})
    (idn/register-dac! :offline {:address "1.1.1.2" :status {:offline true :malfunction false :excluded false :occupied false}})
    (idn/register-dac! :bad {:address "1.1.1.3" :status {:offline false :malfunction true :excluded false :occupied false}})
    (idn/register-dac! :occupied {:address "1.1.1.4" :status {:offline false :malfunction false :excluded false :occupied true}})
    (idn/register-dac! :no-status {:address "1.1.1.5"})
    
    (let [available (set (idn/get-available-dacs))]
      (is (contains? available :good))
      (is (contains? available :occupied))
      (is (contains? available :no-status))
      (is (not (contains? available :offline)))
      (is (not (contains? available :bad))))
    
    (let [available (set (idn/get-available-dacs {:exclude-occupied true}))]
      (is (not (contains? available :occupied))))))

;; Network send tests (send-to-dac!, send-to-all-dacs!) have been moved to
;; test/integration/idn_hello_test.clj since they send actual UDP packets.
