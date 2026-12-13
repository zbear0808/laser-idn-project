(ns laser-show.dmx.sacn-test
  "ANSI E1.31-2018 (ESTA, tsp.esta.org/tsp/documents/docs/E1-31-2018.pdf):
   the packets the app reads and sends. One test per receiver SHALL, named
   after its clause. The byte literals come from Table 4-1, Table 4-3 and
   Appendix B's example packets (Tables B-13 and B-14), not from the encoder."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.dmx.sacn :as sacn]))

(defn- octets
  [& xs]
  (byte-array (map unchecked-byte (flatten xs))))

(defn- decode-all
  [^bytes b]
  (sacn/decode b (alength b)))

(defn- with-octet
  [^bytes b i v]
  (let [c (aclone b)]
    (aset c (int i) (unchecked-byte v))
    c))

(defn- with-word
  [^bytes b i v]
  (-> b (with-octet i (bit-shift-right v 8)) (with-octet (inc i) (bit-and v 0xFF))))

(def ^:private acn-id [0x41 0x53 0x43 0x2d 0x45 0x31 0x2e 0x31 0x37 0x00 0x00 0x00])

(def ^:private example-cid [0xef 0x07 0xc8 0xdd 0x00 0x64 0x44 0x01 0xa3 0xa2 0x45 0x9e 0xf8 0xe6 0x14 0x3e])

(def ^:private source-a (concat (map int "Source_A") (repeat 56 0)))

(def ^:private exciting-data (map #(mod % 256) (range 512)))

(def ^:private table-b-13
  (octets 0x00 0x10 0x00 0x00 acn-id
          0x72 0x6e 0x00 0x00 0x00 0x04 example-cid
          0x72 0x58 0x00 0x00 0x00 0x02 source-a
          100 0x1F 0x1A 154 0x00 0x00 0x01
          0x72 0x0b 0x02 0xa1 0x00 0x00 0x00 0x01 0x02 0x01
          0x00 exciting-data))

(def ^:private table-b-14
  (octets 0x00 0x10 0x00 0x00 acn-id
          0x70 0x21 0x00 0x00 0x00 0x08 example-cid
          0x70 0x0b 0x00 0x00 0x00 0x01
          111 0x1F 0x1A 0x00 0x00))

(defn- data-packet
  [slots]
  (let [n (count slots)
        root (+ 110 n)]
    (octets 0x00 0x10 0x00 0x00 acn-id
            (bit-or 0x70 (bit-shift-right root 8)) (bit-and root 0xFF) 0x00 0x00 0x00 0x04 example-cid
            (bit-or 0x70 (bit-shift-right (- root 22) 8)) (bit-and (- root 22) 0xFF) 0x00 0x00 0x00 0x02 source-a
            100 0x00 0x00 7 0x00 0x00 0x01
            (bit-or 0x70 (bit-shift-right (+ 11 n) 8)) (bit-and (+ 11 n) 0xFF) 0x02 0xa1 0x00 0x00 0x00 0x01
            (bit-shift-right (inc n) 8) (bit-and (inc n) 0xFF)
            0x00 slots)))

(def ^:private two-slots (data-packet [0x80 0xFF]))

(defn- reason
  [b]
  (when (= :rejected (:op (decode-all b)))
    (:reason (decode-all b))))

(deftest data-packet-golden-test
  (testing "Table B-13's example E1.31 Data Packet encodes byte for byte"
    (is (= (vec table-b-13)
           (vec (sacn/encode-data {:cid #uuid "ef07c8dd-0064-4401-a3a2-459ef8e6143e"
                                   :source-name "Source_A" :priority 100 :sync-address 7962
                                   :seq 154 :options #{} :universe 1
                                   :data (octets exciting-data)})))))
  (testing "and decodes to its fields"
    (let [m (decode-all table-b-13)]
      (is (= {:op :dmx :protocol :sacn :cid #uuid "ef07c8dd-0064-4401-a3a2-459ef8e6143e"
              :source-name "Source_A" :priority 100 :sync-address 7962 :seq 154
              :preview? false :terminated? false :force-sync? false :universe 1}
             (dissoc m :data)))
      (is (= (vec (octets exciting-data)) (vec (:data m))))))
  (testing "Table 4-1: fewer slots make shorter PDUs, each length counted from its own layer"
    (is (= (vec two-slots)
           (vec (sacn/encode-data {:cid #uuid "ef07c8dd-0064-4401-a3a2-459ef8e6143e"
                                   :source-name "Source_A" :priority 100 :sync-address 0
                                   :seq 7 :options #{} :universe 1 :data (octets 0x80 0xFF)}))))
    (is (= 128 (alength ^bytes two-slots)))
    (is (= [-128 -1] (vec (:data (decode-all two-slots)))))))

(deftest encode-refuses-what-a-source-shall-not-send-test
  (let [ok {:cid #uuid "ef07c8dd-0064-4401-a3a2-459ef8e6143e" :source-name "A" :priority 100
            :sync-address 0 :seq 0 :options #{} :universe 1 :data (byte-array 512)}]
    (is (bytes? (sacn/encode-data ok)))
    (doseq [[clause bad] [["§6.2.3 no priority outside 0 to 200" {:priority 201}]
                          ["§6.2.7 universe 1 to 63999" {:universe 0}]
                          ["§6.2.7 universe 1 to 63999" {:universe 64000}]
                          ["§6.2.7 universe 1 to 63999" {:universe 64214}]
                          ["§6.2.4 a synchronization address is a universe or 0" {:sync-address 64000}]
                          ["§6.2.5 an octet sequence number" {:seq 256}]
                          ["§7.7 no more than 512 data slots" {:data (byte-array 513)}]
                          ["§6.2.2 the source name is null-terminated in 64 octets" {:source-name (apply str (repeat 64 "x"))}]
                          ["§6.2.2 a source name" {:source-name nil}]
                          ["§6.2.6 the options are named bits" {:options #{:loud}}]
                          ["§5.6 the CID is a UUID" {:cid "ef07c8dd"}]]]
      (is (thrown? clojure.lang.ExceptionInfo (sacn/encode-data (merge ok bad))) clause))
    (testing "a 63-octet UTF-8 name fits; the 64th octet is its null"
      (let [b (sacn/encode-data (assoc ok :source-name (apply str (repeat 63 "x"))))]
        (is (= 0 (aget ^bytes b 107)))
        (is (= (apply str (repeat 63 "x")) (:source-name (decode-all b))))))))

(deftest multicast-group-test
  (testing "§9.3.1 Table 9-10: 239.255, then the universe's high and low bytes"
    (is (= "239.255.0.1" (sacn/multicast-group 1)))
    (is (= "239.255.249.255" (sacn/multicast-group 63999)))
    (is (= "239.255.31.26" (sacn/multicast-group 7962)) "Appendix B.2's universe 7962")
    (is (= "239.255.250.214" (sacn/multicast-group sacn/discovery-universe))))
  (testing "§9.1.1 universe 0 and 64000 to 65535, but for 64214, are reserved"
    (doseq [u [0 64000 64213 64215 65535 -1]]
      (is (thrown? clojure.lang.ExceptionInfo (sacn/multicast-group u)) (str u)))))

(deftest defined-parameters-test
  (testing "Appendix A"
    (is (= 5568 sacn/port))
    (is (= 64214 sacn/discovery-universe))
    (is (= 2500 sacn/network-data-loss-timeout-ms))))

(deftest sequence-window-test
  (testing "§6.7.2: discard B after A when, in signed 8-bit arithmetic, -20 < B - A <= 0"
    (is (false? (sacn/in-sequence? 10 10)))
    (is (false? (sacn/in-sequence? 10 250)) "-16")
    (is (true? (sacn/in-sequence? 10 200)) "-66")
    (is (true? (sacn/in-sequence? 10 11)))
    (is (false? (sacn/in-sequence? 10 247)) "-19")
    (is (true? (sacn/in-sequence? 10 246)) "-20")
    (is (true? (sacn/in-sequence? 255 0)) "the sequence wraps")
    (is (false? (sacn/in-sequence? 0 255)) "-1 across the wrap"))
  (testing "with no packet before, any sequence number is in sequence"
    (is (true? (sacn/in-sequence? nil 0)))))

(deftest options-bits-test
  (testing "§6.2.6: bit 7 Preview_Data, bit 6 Stream_Terminated, bit 5 Force_Synchronization"
    (is (= [true false false] ((juxt :preview? :terminated? :force-sync?) (decode-all (with-octet two-slots 112 0x80)))))
    (is (= [false true false] ((juxt :preview? :terminated? :force-sync?) (decode-all (with-octet two-slots 112 0x40)))))
    (is (= [false false true] ((juxt :preview? :terminated? :force-sync?) (decode-all (with-octet two-slots 112 0x20))))))
  (testing "§6.2.6: bits 0 to 4 are reserved and ignored by receivers"
    (is (= (dissoc (decode-all two-slots) :data) (dissoc (decode-all (with-octet two-slots 112 0x1F)) :data))))
  (testing "the encoder sets the bits it is given"
    (is (= 0xE0 (bit-and 0xFF (aget ^bytes (sacn/encode-data {:cid #uuid "ef07c8dd-0064-4401-a3a2-459ef8e6143e"
                                                               :source-name "A" :priority 100 :sync-address 0 :seq 0
                                                               :options #{:preview :terminated :force-sync}
                                                               :universe 1 :data (byte-array 2)})
                                    112))))))

(deftest preamble-size-discard-test
  (testing "§5.1: receivers shall discard the packet if the Preamble Size is not 0x0010"
    (is (= :preamble (reason (with-word two-slots 0 0x0011))))))

(deftest post-amble-size-discard-test
  (testing "§5.2: receivers shall discard the packet if the Post-amble Size is not 0x0000"
    (is (= :post-amble (reason (with-word two-slots 2 0x0001))))))

(deftest acn-packet-identifier-discard-test
  (testing "§5.3: receivers shall discard the packet if the ACN Packet Identifier is not valid"
    (is (= :acn-id (reason (with-octet two-slots 15 0x01))))
    (is (= :acn-id (reason (with-octet two-slots 4 0x61))))))

(deftest root-vector-discard-test
  (testing "§5.5: discard a Root Vector other than VECTOR_ROOT_E131_DATA or VECTOR_ROOT_E131_EXTENDED"
    (is (= :vector (reason (with-octet two-slots 21 0x03))))
    (is (= :vector (reason (with-octet two-slots 18 0x01))))))

(deftest framing-vector-discard-test
  (testing "§6.5: discard a Framing Vector other than the data, synchronization and discovery vectors"
    (is (= :vector (reason (with-octet two-slots 43 0x03))))
    (is (= :vector (reason (with-octet two-slots 43 0x01))) "a synchronization vector under the data root vector")
    (is (= :vector (reason (with-octet table-b-14 43 0x03))))))

(deftest dmp-vector-discard-test
  (testing "§7.2: receivers shall discard the packet if the DMP Vector is not VECTOR_DMP_SET_PROPERTY"
    (is (= :dmp (reason (with-octet two-slots 117 0x03))))))

(deftest address-and-data-type-discard-test
  (testing "§7.3: receivers shall discard the packet if the Address Type & Data Type is not 0xa1"
    (is (= :dmp (reason (with-octet two-slots 118 0xa2))))))

(deftest first-property-address-discard-test
  (testing "§7.4: receivers shall discard the packet if the First Property Address is not 0x0000"
    (is (= :dmp (reason (with-word two-slots 119 0x0001))))))

(deftest address-increment-discard-test
  (testing "§7.5: receivers shall discard the packet if the Address Increment is not 0x0001"
    (is (= :dmp (reason (with-word two-slots 121 0x0002))))))

(deftest pdu-length-test
  (testing "§5.4, §6.1, §7.1: each layer's Flags are 0x7 and its length runs to the packet's last octet"
    (is (= :pdu-length (reason (with-octet two-slots 16 0x60))))
    (is (= :pdu-length (reason (with-octet two-slots 17 0x77))))
    (is (= :pdu-length (reason (with-octet two-slots 39 0x5F))))
    (is (= :pdu-length (reason (with-octet two-slots 115 0x60))))
    (is (= :pdu-length (reason (with-octet two-slots 116 0x0B)))))
  (testing "§7.6: the Property value count is the slots in the packet, the START Code's included"
    (is (= :pdu-length (reason (with-word two-slots 123 0x0002))))))

(deftest slot-count-test
  (testing "§7.7: no more than the DMX512-A limit of 512 data slots"
    (is (= 512 (count (:data (decode-all table-b-13)))))
    (is (= :slots (reason (data-packet (repeat 513 0))))))
  (testing "Table 4-1: a Property value count of 0x0001 carries the START Code alone"
    (is (= [] (vec (:data (decode-all (data-packet []))))))))

(deftest universe-range-test
  (testing "§6.2.7: universe values shall be limited to the range 1 to 63999"
    (is (= :universe (reason (with-word two-slots 113 0))))
    (is (= :universe (reason (with-word two-slots 113 64000))))
    (is (= :universe (reason (with-word two-slots 113 64214))) "the discovery universe carries no data")
    (is (= 63999 (:universe (decode-all (with-word two-slots 113 63999)))))))

(deftest priority-range-test
  (testing "§6.2.3: no priority outside the range of 0 to 200 shall be transmitted"
    (is (= 200 (:priority (decode-all (with-octet two-slots 108 200)))))
    (is (= 0 (:priority (decode-all (with-octet two-slots 108 0)))))
    (is (= :priority (reason (with-octet two-slots 108 201))))))

(deftest source-name-null-terminated-test
  (testing "§6.2.2: the source name shall be null-terminated"
    (is (= :source-name (reason (reduce #(with-octet %1 %2 0x41) two-slots (range 44 108)))))
    (is (= "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
           (:source-name (decode-all (reduce #(with-octet %1 %2 0x41) two-slots (range 44 107)))))))
  (testing "§6.2.2: the name is UTF-8"
    (let [name-bytes (.getBytes "Bühne" "UTF-8")
          b (reduce (fn [b [i v]] (with-octet b (+ 44 i) v)) (with-octet two-slots 50 0) (map-indexed vector name-bytes))]
      (is (= "Bühne" (:source-name (decode-all b)))))))

(deftest alternate-start-code-ignored-test
  (testing "§7.7: an alternate START Code's data is no level data; the app reads none, so the packet is ignored"
    (is (= {:op :ignored :reason :start-code :start-code 0xDD :universe 1}
           (decode-all (with-octet two-slots 125 0xDD)))))
  (testing "§6.2.6: a Stream_Terminated packet is data loss whatever its START Code"
    (is (true? (:terminated? (decode-all (-> two-slots (with-octet 125 0xDD) (with-octet 112 0x40))))))))

(deftest sync-address-ignored-test
  (testing "§6.2.4.1: a receiver without universe synchronization ignores the Synchronization Address and processes the data"
    (is (= :dmx (:op (decode-all table-b-13))))
    (is (= 7962 (:sync-address (decode-all table-b-13))))))

(deftest synchronization-packet-ignored-test
  (testing "§6.5: a receiver without universe synchronization may ignore E1.31 Synchronization Packets (Table B-14)"
    (is (= {:op :ignored :reason :sync} (decode-all table-b-14))))
  (testing "Table 4-2: a Synchronization Packet shorter than 49 octets is short"
    (is (= :short (reason (octets (take 48 table-b-14)))))))

(def ^:private discovery
  (octets 0x00 0x10 0x00 0x00 acn-id
          0x70 0x6E 0x00 0x00 0x00 0x08 example-cid
          0x70 0x58 0x00 0x00 0x00 0x02 source-a
          0x00 0x00 0x00 0x00
          0x70 0x0E 0x00 0x00 0x00 0x01 0x00 0x00
          0x00 0x01 0x00 0x02 0x1F 0x1A))

(deftest universe-discovery-decode-test
  (testing "Table 4-3: a source's universe list"
    (is (= {:op :discovery :cid #uuid "ef07c8dd-0064-4401-a3a2-459ef8e6143e" :source-name "Source_A"
            :page 0 :last-page 0 :universes [1 2 7962]}
           (decode-all discovery))))
  (testing "§8.2: discard a Universe Discovery Layer Vector other than VECTOR_UNIVERSE_DISCOVERY_UNIVERSE_LIST"
    (is (= :vector (reason (with-octet discovery 117 0x02)))))
  (testing "§8.5: the list of universes is numerically sorted"
    (is (= :universe-list (reason (-> discovery (with-word 120 2) (with-word 122 1))))))
  (testing "§8.1: the layer's length runs to its last universe"
    (is (= :pdu-length (reason (with-octet discovery 113 0x0F))))))

(deftest short-packet-test
  (testing "fewer octets than the layers their vectors name"
    (is (= :short (reason (octets (take 37 two-slots)))))
    (is (= :short (reason (octets (take 125 two-slots)))))
    (is (= :short (reason (octets (take 119 discovery))))))
  (testing "only the first len bytes of the buffer are the packet"
    (let [buf (byte-array 700)]
      (System/arraycopy two-slots 0 buf 0 (alength ^bytes two-slots))
      (is (= [-128 -1] (vec (:data (sacn/decode buf (alength ^bytes two-slots)))))))))
