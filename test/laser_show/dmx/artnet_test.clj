(ns laser-show.dmx.artnet-test
  "Art-Net 4 (Artistic Licence, Document Revision 1.4dp, 23/10/2025): the
   packets the app reads, as the spec's packet definitions lay them out. The
   byte literals are written from those tables, not from the encoder."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.dmx.artnet :as artnet]))

(defn- art-bytes
  [& xs]
  (byte-array (map unchecked-byte (flatten xs))))

(def ^:private id [0x41 0x72 0x74 0x2D 0x4E 0x65 0x74 0x00])

(defn- decode-all
  [^bytes b]
  (artnet/decode b (alength b)))

(defn- data-vec
  [m]
  (some-> (:data m) vec))

(def ^:private dmx-4
  (art-bytes id 0x00 0x50 0x00 0x0E 0x01 0x00 0x01 0x00 0x00 0x04 0x00 0x80 0xFF 0x07))

(deftest art-dmx-golden-test
  (testing "ArtDmx packet definition: Net 0, Sub-Net 0, Universe 1, Sequence 1, four channels"
    (is (= (vec dmx-4)
           (vec (artnet/encode-dmx {:port-address 1 :seq 1 :physical 0
                                    :data (art-bytes 0x00 0x80 0xFF 0x07)}))))
    (let [m (decode-all dmx-4)]
      (is (= {:op :dmx :protocol :artnet :port-address 1 :seq 1 :physical 0}
             (dissoc m :data)))
      (is (= [0 -128 -1 7] (data-vec m)))))
  (testing "SubUni is the Port-Address's low byte and Net its top seven bits"
    (let [b (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x03 0x34 0x12 0x00 0x02 0x05 0x06)]
      (is (= 0x1234 (:port-address (decode-all b))))
      (is (= 3 (:physical (decode-all b))))
      (is (= (vec b) (vec (artnet/encode-dmx {:port-address 0x1234 :seq 0 :physical 3
                                              :data (art-bytes 0x05 0x06)}))))))
  (testing "a full universe is 530 bytes, Length high byte first"
    (let [b (artnet/encode-dmx {:port-address 1 :seq 255 :physical 0 :data (byte-array 512)})]
      (is (= 530 (alength b)))
      (is (= [0x02 0x00] [(aget b 16) (aget b 17)]))
      (is (= 512 (count (data-vec (decode-all b))))))))

(deftest art-dmx-length-should-be-even-test
  (testing "ArtDmx: the encoder sends an even Length, 2 to 512"
    (doseq [n [0 1 3 511 514]]
      (is (thrown? clojure.lang.ExceptionInfo
                   (artnet/encode-dmx {:port-address 1 :seq 0 :physical 0 :data (byte-array n)}))
          (str n " channels"))))
  (testing "a received odd Length breaks only a SHOULD, so it is read"
    (is (= [9] (data-vec (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x00 0x00 0x01 0x09)))))))

(deftest art-dmx-encode-fields-test
  (testing "the encoder refuses a field the packet definition can't carry"
    (doseq [bad [{:port-address 0} {:port-address 32768} {:seq 256} {:seq -1} {:physical 256}]]
      (is (thrown? clojure.lang.ExceptionInfo
                   (artnet/encode-dmx (merge {:port-address 1 :seq 0 :physical 0 :data (byte-array 2)} bad)))
          (pr-str bad)))))

(deftest port-address-range-test
  (testing "Universe Addressing: Port-Address 0 is deprecated, not invalid: it is read (Q-PR-3-k)"
    (is (= {:op :dmx :protocol :artnet :port-address 0 :seq 0 :physical 0}
           (dissoc (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x00 0x00 0x00 0x02 0x01 0x02)) :data))))
  (testing "Universe Addressing: the encoder sends only the valid range, 1 to 32,767"
    (is (thrown? clojure.lang.ExceptionInfo
                 (artnet/encode-dmx {:port-address 0 :seq 0 :physical 0 :data (byte-array 2)}))))
  (testing "the top of the range"
    (is (= 32767 (:port-address (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0xFF 0x7F 0x00 0x02 0x01 0x02))))))
  (testing "the Port-Address is 15 bits: a Net with bit 7 set is no Port-Address"
    (is (= {:op :rejected :reason :port-address}
           (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x80 0x00 0x02 0x01 0x02))))))

(deftest art-poll-decode-test
  (testing "ArtPoll Minimum Packet Length: 14 bytes is valid, and the missing fields are zero"
    (is (= {:op :poll :flags 0x02 :diag-priority 0x10 :targeted? false
            :target-top 0 :target-bottom 0 :esta-man 0 :oem 0}
           (decode-all (art-bytes id 0x00 0x20 0x00 0x0E 0x02 0x10)))))
  (testing "a full ArtPoll in Targeted Mode (Flags bit 5)"
    (is (= {:op :poll :flags 0x20 :diag-priority 0 :targeted? true
            :target-top 0x0102 :target-bottom 0x0001 :esta-man 0x4142 :oem 0xFFFF}
           (decode-all (art-bytes id 0x00 0x20 0x00 0x0E 0x20 0x00 0x01 0x02 0x00 0x01 0x41 0x42 0xFF 0xFF)))))
  (testing "13 bytes is short"
    (is (= {:op :rejected :reason :short} (decode-all (art-bytes id 0x00 0x20 0x00 0x0E 0x02))))))

(deftest art-timecode-decode-test
  (testing "ArtTimeCode packet definition: StreamId 0, 01:02:03:10, Type 1 (EBU)"
    (let [m (decode-all (art-bytes id 0x00 0x97 0x00 0x0E 0x00 0x00 0x0A 0x03 0x02 0x01 0x01))]
      (is (= {:op :timecode :stream-id 0 :frames 10 :seconds 3 :minutes 2 :hours 1 :type 1} m))
      (is (= #{:stream-id :frames :seconds :minutes :hours :type} (set (keys (dissoc m :op))))
          "the fields P2's timecode-hub/on-artnet-tc! takes, and nothing else")))
  (testing "the fields come raw: the hub range-checks them"
    (is (= {:op :timecode :stream-id 7 :frames 200 :seconds 99 :minutes 61 :hours 30 :type 9}
           (decode-all (art-bytes id 0x00 0x97 0x00 0x0E 0x55 0x07 0xC8 0x63 0x3D 0x1E 0x09)))))
  (testing "18 bytes is short"
    (is (= {:op :rejected :reason :short}
           (decode-all (art-bytes id 0x00 0x97 0x00 0x0E 0x00 0x00 0x0A 0x03 0x02 0x01))))))

(deftest art-sync-and-trigger-decode-test
  (testing "ArtSync packet definition"
    (is (= {:op :sync} (decode-all (art-bytes id 0x00 0x52 0x00 0x0E 0x00 0x00)))))
  (testing "ArtTrigger packet definition: Oem 0xFFFF, Key 1 (KeyMacro), SubKey 5, a 512-byte Payload"
    (is (= {:op :trigger :oem 0xFFFF :key 1 :sub-key 5}
           (decode-all (art-bytes id 0x00 0x99 0x00 0x0E 0x00 0x00 0xFF 0xFF 0x01 0x05 (repeat 512 0))))))
  (testing "an ArtTrigger without its fixed 512-byte Payload is short"
    (is (= {:op :rejected :reason :short}
           (decode-all (art-bytes id 0x00 0x99 0x00 0x0E 0x00 0x00 0xFF 0xFF 0x01 0x05 (repeat 511 0)))))))

(deftest opcodes-test
  (testing "Table 1 - OpCodes, transmitted low byte first"
    (is (= [0x2000 0x2100 0x5000 0x5200 0x9700 0x9900]
           [artnet/op-poll artnet/op-poll-reply artnet/op-dmx
            artnet/op-sync artnet/op-time-code artnet/op-trigger])))
  (testing "the port is 0x1936"
    (is (= 6454 artnet/port)))
  (testing "OpNzs, OpPollReply and an opcode the app doesn't read come back ignored, with their opcode"
    (is (= {:op :ignored :opcode 0x5100}
           (decode-all (art-bytes id 0x00 0x51 0x00 0x0E 0x00 0x91 0x01 0x00 0x00 0x02 0x01 0x02))))
    (is (= {:op :ignored :opcode 0x2100} (decode-all (art-bytes id 0x00 0x21 (repeat 197 0)))))
    (is (= {:op :ignored :opcode 0xF800} (decode-all (art-bytes id 0x00 0xF8 0x00 0x0E))))))

(deftest extra-bytes-ignored-test
  (testing "General Notes: extra bytes at the end of a valid received packet are ignored"
    (is (= [1 2] (data-vec (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x00 0x00 0x02 0x01 0x02 0x00 0x00)))))
    (is (= {:op :sync} (decode-all (art-bytes id 0x00 0x52 0x00 0x0E 0x00 0x00 0x00 0x00)))))
  (testing "only the first len bytes of the buffer are the packet"
    (let [buf (byte-array 600)]
      (System/arraycopy dmx-4 0 buf 0 (alength ^bytes dmx-4))
      (is (= [0 -128 -1 7] (data-vec (artnet/decode buf (alength ^bytes dmx-4)))))
      (is (= {:op :rejected :reason :short} (artnet/decode buf 21))))))

(deftest rejects-short-and-foreign-test
  (testing "fewer bytes than an ID and an OpCode"
    (is (= {:op :rejected :reason :short} (decode-all (art-bytes 0x41 0x72 0x74 0x2D 0x4E 0x65 0x74 0x00 0x00)))))
  (testing "Art-Net packet definition: any other packet is ignored"
    (is (= {:op :rejected :reason :id}
           (decode-all (art-bytes 0x41 0x72 0x74 0x2D 0x4E 0x65 0x74 0x21 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x00 0x00 0x02 0x01 0x02))))
    (is (= {:op :rejected :reason :id} (decode-all (byte-array 64)))))
  (testing "ArtPoll ProtVer: ignore a protocol version lower than 14"
    (is (= {:op :rejected :reason :prot-ver}
           (decode-all (art-bytes id 0x00 0x50 0x00 0x0D 0x00 0x00 0x01 0x00 0x00 0x02 0x01 0x02))))
    (is (= {:op :rejected :reason :prot-ver} (decode-all (art-bytes id 0x00 0x20 0x00 0x0D 0x00 0x00))))
    (is (= {:op :rejected :reason :prot-ver}
           (decode-all (art-bytes id 0x00 0x97 0x00 0x0D 0x00 0x00 0x0A 0x03 0x02 0x01 0x01)))))
  (testing "an ArtDmx whose Length runs past the packet"
    (is (= {:op :rejected :reason :short}
           (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x00 0x00 0x04 0x01 0x02 0x03)))))
  (testing "an ArtDmx Length of 0, or more than a universe's 512 channels"
    (is (= {:op :rejected :reason :length}
           (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x00 0x00 0x00))))
    (is (= {:op :rejected :reason :length}
           (decode-all (art-bytes id 0x00 0x50 0x00 0x0E 0x00 0x00 0x01 0x00 0x02 0x02 (repeat 514 0)))))))
