(ns laser-show.idn.hello-test
  "Unit tests for IDN-Hello protocol implementation."
  (:require [clojure.test :refer [deftest testing is]]
            [clojure.string :as str]
            [idn-mock.receiver :as dac]
            [laser-show.common.timing :as timing]
            [laser-show.idn.hello :as hello]
            [laser-show.test-support.alloc :as alloc]
            [laser-show.test-support.fake-dac :as fake-dac]))

(def valid-scan-response
  (byte-array [0x11 0x00 0x00 0x00
               40 0x25 0x91 0x00
               0x00 0x00 0x00 0x00
               0x00 0x00 0x00 0x00
               0x00 0x00 0x00 0x00
               0x00 0x00 0x00 0x00
               0x54 0x65 0x73 0x74
               0x44 0x41 0x43 0x00
               0x00 0x00 0x00 0x00
               0x00 0x00 0x00 0x00
               0x00 0x00 0x00 0x00]))

(deftest packet-header-test
  (testing "Creates and parses headers correctly"
    (let [header (hello/create-packet-header 0x40 5 258)
          parsed (hello/parse-packet-header header)]
      (is (= 4 (alength header)))
      (is (= 0x40 (:command parsed)))
      (is (= 5 (:client-group parsed)))
      (is (= 258 (:sequence parsed)))))
  
  (testing "Client group is masked to 4 bits"
    (let [header (hello/create-packet-header 0x40 0xFF 1)
          parsed (hello/parse-packet-header header)]
      (is (= 0x0F (:client-group parsed)))))
  
  (testing "Extracts payload when present"
    (let [data (byte-array [0x40 0x00 0x00 0x01 0xAA 0xBB 0xCC])
          parsed (hello/parse-packet-header data)]
      (is (= 3 (alength (:payload parsed))))))
  
  (testing "Returns nil for invalid data"
    (is (nil? (hello/parse-packet-header (byte-array [0x40 0x00]))))
    (is (nil? (hello/parse-packet-header nil))))

  (testing "the command is one octet and the sequence 16 bits, both unsigned (Hello §2.1)"
    (is (= [0xC5 3 0xFFFE]
           ((juxt :command :client-group :sequence)
            (hello/parse-packet-header (byte-array (map unchecked-byte [0xC5 0x03 0xFF 0xFE]))))))))

(deftest command-words-test
  (testing "each command is the Hello draft's word (Hello §2.1; IDNCMD_* in Wireshark's packet-idn.c)"
    (is (= [0x08 0x09 0x0C 0x0D 0x10 0x11 0x12 0x13 0x40 0x41 0x44 0x45 0x46 0x47]
           [hello/CMD_PING_REQUEST hello/CMD_PING_RESPONSE
            hello/CMD_CLIENT_GROUP_REQUEST hello/CMD_CLIENT_GROUP_RESPONSE
            hello/CMD_SCAN_REQUEST hello/CMD_SCAN_RESPONSE
            hello/CMD_SERVICE_MAP_REQUEST hello/CMD_SERVICE_MAP_RESPONSE
            hello/CMD_RT_CHANNEL_MESSAGE hello/CMD_RT_CHANNEL_MESSAGE_ACK
            hello/CMD_RT_CLOSE hello/CMD_RT_CLOSE_ACK
            hello/CMD_RT_ABORT hello/CMD_RT_ACKNOWLEDGE]))))

(deftest bytes-to-hex-test
  (testing "Converts bytes to hex string"
    (is (= "40 00 01 02" (hello/bytes-to-hex (byte-array [0x40 0x00 0x01 0x02]))))
    (is (= "FF" (hello/bytes-to-hex (byte-array [-1]))))
    (is (= "" (hello/bytes-to-hex (byte-array 0))))))

(deftest parse-scan-response-test
  (testing "Parses valid scan response"
    (let [parsed (hello/parse-scan-response valid-scan-response)]
      (is (= 40 (:struct-size parsed)))
      (is (= {:major 2 :minor 5} (:protocol-version parsed)))
      (is (:malfunction (:status parsed)))
      (is (:occupied (:status parsed)))
      (is (:realtime (:status parsed)))
      (is (not (:offline (:status parsed))))
      (is (str/starts-with? (:host-name parsed) "TestDAC"))))
  
  (testing "Returns nil for too-short response"
    (is (nil? (hello/parse-scan-response (byte-array 20)))))

  (testing "the host name ends where its zero padding begins (Hello §4.1.2)"
    (is (= "TestDAC" (:host-name (hello/parse-scan-response valid-scan-response))))
    (is (= "TestDAC" (:host-name (hello/parse-scan-response (doto (aclone ^bytes valid-scan-response)
                                                               (aset-byte 34 (byte 0x58))))))
        "an octet past the first 0x00 isn't part of the name")
    (let [full (aclone ^bytes valid-scan-response)]
      (doseq [[i c] (map-indexed vector "Twenty-octet-name-OK")]
        (aset-byte full (+ 24 i) (byte (int c))))
      (is (= "Twenty-octet-name-OK" (:host-name (hello/parse-scan-response full)))
          "a name that fills its 20 octets has no 0x00, and all of them are the name"))
    (let [utf-8 (aclone ^bytes valid-scan-response)]
      (doseq [[i b] (map-indexed vector [0x4C 0xC3 0xA4 0x73 0x65 0x72 0x00 0x00])]
        (aset-byte utf-8 (+ 24 i) (unchecked-byte b)))
      (is (= "Läser" (:host-name (hello/parse-scan-response utf-8))) "UTF-8")))

  (testing "the struct size SHALL be checked (Hello §4.1.2): a reply too short for its struct is nil"
    (is (nil? (hello/parse-scan-response (java.util.Arrays/copyOf ^bytes valid-scan-response 40)))
        "36 octets after the header")
    (is (nil? (hello/parse-scan-response (doto (aclone ^bytes valid-scan-response) (aset-byte 4 (byte 36)))))
        "a struct size of 36, under §4.1.2's 40")
    (is (nil? (hello/parse-scan-response (doto (aclone ^bytes valid-scan-response) (aset-byte 4 (byte 48)))))
        "a struct size of 48 with 40 octets sent")
    (is (nil? (hello/parse-scan-response (byte-array [0x11 0 0 0]))) "the header alone")
    (is (nil? (hello/parse-scan-response nil))))

  (testing "a longer struct, a later version's, is read for the fields §4.1.2 has"
    (let [b (byte-array 52)]
      (System/arraycopy valid-scan-response 0 b 0 44)
      (aset-byte b 4 (byte 48))
      (is (= {:struct-size 48 :host-name "TestDAC" :protocol-version {:major 2 :minor 5}}
             (select-keys (hello/parse-scan-response b) [:struct-size :host-name :protocol-version]))))))

(defn- map-entry-octets
  [[service-id service-type flags relay-number name] extra]
  (let [name-octets (.getBytes ^String name "UTF-8")]
    (concat [service-id service-type flags relay-number] name-octets
            (repeat (- 20 (count name-octets)) 0) extra)))

(defn- service-map-reply
  [entry-size relays services & {:keys [extra] :or {extra []}}]
  (byte-array (map unchecked-byte
                   (concat [0x13 0x00 0x00 0x01 4 entry-size (count relays) (count services)]
                           (mapcat #(map-entry-octets % extra) relays)
                           (mapcat #(map-entry-octets % extra) services)))))

(deftest parse-service-map-response-test
  (testing "names end at their zero padding (Hello §4.2.3), a relay's and a service's alike"
    (let [parsed (hello/parse-service-map-response
                  (service-map-reply 24 [[0 0 0 1 "Bridge"]] [[1 0x80 1 0 "Center"] [2 0x80 0 1 "Left"]]))]
      (is (= [{:service-id 0 :service-type 0 :flags {:default-service false} :relay-number 1 :name "Bridge"}]
             (:relays parsed)))
      (is (= [{:service-id 1 :service-type 0x80 :flags {:default-service true} :relay-number 0 :name "Center"}
              {:service-id 2 :service-type 0x80 :flags {:default-service false} :relay-number 1 :name "Left"}]
             (:services parsed)))))
  (testing "a later version's longer entry: the name is still octets 4-23"
    (is (= ["Center"]
           (mapv :name (:services (hello/parse-service-map-response
                                   (service-map-reply 28 [] [[1 0x80 0 0 "Center"]] :extra [0x41 0x42 0x43 0x44])))))))
  (testing "the struct and entry sizes SHALL be checked (Hello §4.2.2): too small, or cut short, is nil"
    (is (nil? (hello/parse-service-map-response (service-map-reply 2 [] [[1 0x80 0 0 "A"]])))
        "an entry size under §4.2.3's 24 octets")
    (is (nil? (hello/parse-service-map-response (doto (service-map-reply 24 [] [[1 0x80 0 0 "A"]])
                                                  (aset-byte 4 (byte 2)))))
        "a struct size under §4.2.2's 4 octets")
    (is (nil? (hello/parse-service-map-response
               (java.util.Arrays/copyOf ^bytes (service-map-reply 24 [] [[1 0x80 0 0 "A"] [2 0x80 0 0 "B"]]) 40)))
        "the second entry cut short")
    (is (nil? (hello/parse-service-map-response (byte-array [0x13 0 0 1 4 24]))) "the header cut short"))
  (testing "no entries need no entry size"
    (is (= {:relays [] :services []}
           (select-keys (hello/parse-service-map-response (service-map-reply 0 [] [])) [:relays :services])))))

(deftest filter-laser-services-test
  (testing "laser outputs: type 0x80, IDN-Stream rev 002's standard laser projector (§1.2), and 0x01,
            which units made before rev 002 report (Hello §4.2.3 leaves types to IDN-Stream). Not
            0x81-0x83, the versions §1.2 keeps the low two bits for (the owner's decision #23)"
    (is (= [1 2] (mapv :service-id (hello/filter-laser-services
                                    [{:service-id 1 :service-type 0x80} {:service-id 2 :service-type 0x01}
                                     {:service-id 3 :service-type 0x00} {:service-id 4 :service-type 0x05}
                                     {:service-id 5 :service-type 0x84} {:service-id 6 :service-type 0x02}
                                     {:service-id 7 :service-type 0x81} {:service-id 8 :service-type 0x83}]))))))

(deftest discover-devices-leaves-out-malformed-replies-test
  (testing "a scan response that doesn't parse is left out, and the scan goes on (Hello §4.1.2)"
    (let [from-loopback #(hash-map :data % :address (java.net.InetAddress/getLoopbackAddress) :port 7255)
          replies (atom [(from-loopback (byte-array (concat [0x11 0 0 0] (repeat 36 0))))
                         (from-loopback valid-scan-response)])]
      (with-redefs [hello/send-packet (fn [& _] nil)
                    hello/receive-packet (fn [& _] (let [[r] @replies] (swap! replies rest) r))]
        (is (= ["TestDAC"] (mapv :host-name (hello/discover-devices-with-services ["127.255.255.255"] 100))))))))

(deftest wrap-channel-message-test
  (testing "Wraps message with header"
    (let [input-msg (byte-array [0xAA 0xBB 0xCC])
          wrapped (hello/wrap-channel-message input-msg {:client-group 5 :sequence 1000})
          parsed (hello/parse-packet-header wrapped)]
      (is (= 7 (alength wrapped)))
      (is (= hello/CMD_RT_CHANNEL_MESSAGE (:command parsed)))
      (is (= 5 (:client-group parsed)))
      (is (= 1000 (:sequence parsed)))
      (is (= 3 (alength (:payload parsed)))))))

(deftest wrap-channel-message-allocates-only-the-packet-test
  (testing "Wrapping, done for every packet sent, allocates about the packet itself
            (a reflective alength made it about 90 KB per call)"
    (let [msg (byte-array 8024)
          wrap #(hello/wrap-channel-message msg {:sequence 1})]
      (when (alloc/counts-allocations?)
        (dotimes [_ 2000] (wrap))
        (let [before (alloc/allocated-bytes)
              _ (dotimes [_ 1000] (wrap))
              per-call (/ (- (alloc/allocated-bytes)
                             before)
                          1000.0)]
          (is (< per-call (* 2 (+ 4 (alength msg))))
              (str per-call " bytes allocated per call")))))))

(deftest create-udp-socket-test
  (testing "Creates functional socket"
    (let [socket (hello/create-udp-socket)]
      (try
        (is (not (.isClosed socket)))
        (finally (.close socket))))
    (let [socket (hello/create-udp-socket 0)]
      (try
        (is (pos? (.getLocalPort socket)))
        (finally (.close socket))))))

(defn- fl-hex [^bytes b] (apply str (map #(format "%02x" (bit-and % 0xFF)) b)))

(defn- fl-scan
  [addresses & {:keys [replies fail?] :or {replies [] fail? (constantly false)}}]
  (let [sent (atom [])
        queue (atom replies)]
    (with-redefs [hello/send-packet (fn [_ data host port & _]
                                      (when (fail? host) (throw (java.net.SocketException. (str "No route to " host))))
                                      (swap! sent conj [host port (fl-hex data)]))
                  hello/receive-packet (fn [& _] (let [[r] @queue] (swap! queue rest) r))]
      (let [found (hello/discover-devices-with-services addresses 100)]
        {:sent @sent :found found}))))

(defn- fl-reply
  [address]
  {:data valid-scan-response :address (java.net.InetAddress/getByName address) :port 7255})

(deftest scan-requests-as-before-test
  (is (= [["255.255.255.255" 7255 "10000001"]] (:sent (fl-scan ["255.255.255.255"])))
      "one address: one scan request to it, on IDN's port (IDN-Hello §4.1.1)"))

(deftest every-address-gets-one-scan-request-test
  (is (= [["255.255.255.255" 7255 "10000001"] ["192.168.1.255" 7255 "10000001"] ["10.0.0.255" 7255 "10000001"]]
         (:sent (fl-scan ["255.255.255.255" "192.168.1.255" "192.168.1.255" "10.0.0.255"])))
      "each distinct address once, in order, from one socket"))

(deftest a-unit-heard-twice-is-listed-once-test
  (let [{:keys [found]} (fl-scan ["255.255.255.255" "192.168.1.255"]
                                 :replies [(fl-reply "192.168.1.50") (fl-reply "192.168.1.50") (fl-reply "10.0.0.50")])]
    (is (= ["192.168.1.50" "10.0.0.50"] (mapv :address found))
        "the same unit from the same address is one row; from another address (a second cable) it's another")))

(deftest one-failing-address-skips-only-itself-test
  (let [{:keys [sent found]} (fl-scan ["255.255.255.255" "10.0.0.255"]
                                      :fail? #{"10.0.0.255"}
                                      :replies [(fl-reply "192.168.1.50")])]
    (is (= [["255.255.255.255" 7255 "10000001"] ["192.168.1.50" 7255 "12000001"]] sent)
        "the other address is scanned, and the unit that answers is asked for its service map")
    (is (= ["192.168.1.50"] (mapv :address found)) "the scan doesn't fail")))

(deftest every-address-failing-rethrows-test
  (is (thrown-with-msg? java.net.SocketException #"No route to 255.255.255.255"
                        (fl-scan ["255.255.255.255" "10.0.0.255"] :fail? (constantly true)))
      "the first send's exception, as a scan with one address throws it"))

(defn- w2d-scan-reply
  [n]
  (let [b (aclone ^bytes valid-scan-response)]
    (aset-byte b 23 (byte n))
    b))

(defn- w2d-scan
  [units budget-ms & {:keys [map-send-fails? receive-fails-at]}]
  (let [clock-ns (atom 0)
        asked (atom {})
        inboxes (atom {})
        timeouts (atom [])
        sent (atom [])
        ms #(* 1000000 (long %))
        post! (fn [socket at-ns address data]
                (swap! inboxes update socket (fnil conj []) {:at at-ns :data data :port 7255
                                                             :address (java.net.InetAddress/getByName address)}))]
    (with-redefs [timing/nanotime (fn ^long [] (long @clock-ns))
                  hello/send-packet
                  (fn [socket ^bytes data host port & _]
                    (swap! sent conj [host port (aget data 0)])
                    (if (= hello/CMD_SCAN_REQUEST (aget data 0))
                      (doseq [[n {:keys [address scan-at]}] (map-indexed vector units), at scan-at]
                        (post! socket (ms at) address (w2d-scan-reply (inc n))))
                      (let [{:keys [address map-after services lost-requests]} (first (filter #(= host (:address %)) units))]
                        (when map-send-fails? (throw (java.net.SocketException. "No route to host")))
                        (when (and map-after (< (or lost-requests 0) (get (swap! asked update host (fnil inc 0)) host)))
                          (post! socket (+ @clock-ns (ms map-after)) address (service-map-reply 24 [] services))))))
                  hello/receive-packet
                  (fn [socket _ timeout-ms]
                    (swap! timeouts conj timeout-ms)
                    (let [{:keys [at] :as packet} (first (sort-by :at (get @inboxes socket)))
                          until (+ @clock-ns (ms timeout-ms))]
                      (when (and receive-fails-at (<= (ms receive-fails-at) (or at until)))
                        (throw (java.net.SocketException. "Network is down")))
                      (if (and at (<= at until))
                        (do (swap! inboxes update socket (fn [ps] (filterv #(not (identical? packet %)) ps)))
                            (swap! clock-ns max at)
                            packet)
                        (do (reset! clock-ns until) nil))))]
      (let [found (hello/discover-devices-with-services ["255.255.255.255"] budget-ms)]
        {:found (mapv (fn [d] [(:address d) (mapv :service-id (:services d))]) found)
         :relays (mapv :relays found)
         :took-ms (quot @clock-ns 1000000)
         :timeouts @timeouts
         :sent @sent}))))

(def ^:private w2d-one-output [[1 0x80 1 0 "Laser"]])

(deftest units-whose-maps-never-come-are-kept-test
  (let [{:keys [found relays took-ms]} (w2d-scan (for [n [5 6 7]] {:address (str "10.0.0." n) :scan-at [n]}) 2800)]
    (is (= [["10.0.0.5" []] ["10.0.0.6" []] ["10.0.0.7" []]] found) "no services: its default one")
    (is (= [[] [] []] relays))
    (is (= 2800 took-ms) "three missing maps don't lengthen the scan")))

(deftest slow-service-maps-dont-hide-units-test
  (let [{:keys [found took-ms]} (w2d-scan [{:address "10.0.0.5" :scan-at [5] :map-after 2600 :services w2d-one-output}
                                           {:address "10.0.0.6" :scan-at [10] :map-after 2000
                                            :services [[1 0x80 1 0 "Left"] [2 0x80 0 0 "Right"]]}
                                           {:address "10.0.0.7" :scan-at [1500] :map-after 5 :services w2d-one-output}
                                           {:address "10.0.0.8" :scan-at [2790] :map-after 100 :services w2d-one-output}
                                           {:address "10.0.0.9" :scan-at [2900] :map-after 5 :services w2d-one-output}]
                                          2800)]
    (is (= [["10.0.0.5" [1]] ["10.0.0.6" [1 2]] ["10.0.0.7" [1]] ["10.0.0.8" []]] found)
        "every unit that answered by 2,800 ms, each with its own map if that came too")
    (is (= 2800 took-ms))))

(deftest a-unit-that-keeps-answering-ends-with-the-scan-test
  (let [{:keys [found took-ms timeouts sent]}
        (w2d-scan [{:address "10.0.0.5" :scan-at (range 5 9000 600) :map-after 5 :services w2d-one-output}] 2800)]
    (is (= [["10.0.0.5" [1]]] found) "listed once")
    (is (= 2800 took-ms))
    (is (= [["255.255.255.255" 7255 0x10] ["10.0.0.5" 7255 0x12]] sent) "and asked for its map once")
    (is (every? pos? timeouts) "a timeout of 0 would wait for ever")))

(deftest a-map-request-that-cant-be-sent-keeps-the-unit-test
  (is (= [["10.0.0.5" []] ["10.0.0.6" []]]
         (:found (w2d-scan [{:address "10.0.0.5" :scan-at [5]} {:address "10.0.0.6" :scan-at [6]}] 2800
                           :map-send-fails? true)))))

(deftest a-receive-error-keeps-the-units-already-found-test
  (is (= [["10.0.0.5" [1]] ["10.0.0.6" []]]
         (:found (w2d-scan [{:address "10.0.0.5" :scan-at [5] :map-after 5 :services w2d-one-output}
                            {:address "10.0.0.6" :scan-at [20]}
                            {:address "10.0.0.7" :scan-at [900]}]
                           2800 :receive-fails-at 500))))
  (is (thrown-with-msg? java.net.SocketException #"Network is down"
                        (w2d-scan [{:address "10.0.0.5" :scan-at [900]}] 2800 :receive-fails-at 500))
      "with none found the scan says why, not that there are no units"))

(deftest a-unit-that-answers-again-without-a-map-is-asked-again-test
  (let [{:keys [found sent]} (w2d-scan [{:address "10.0.0.5" :scan-at [5 30 60] :map-after 5 :lost-requests 1
                                         :services [[1 0x80 1 0 "Left"] [2 0x80 0 0 "Right"]]}]
                                       2800)]
    (is (= [["10.0.0.5" [1 2]]] found))
    (is (= [["255.255.255.255" 7255 0x10] ["10.0.0.5" 7255 0x12] ["10.0.0.5" 7255 0x12]] sent)
        "again at its second answer, not at its third: the map had come")))

(deftest the-largest-service-map-is-read-test
  (with-open [unit (java.net.DatagramSocket. 0 (java.net.InetAddress/getLoopbackAddress))]
    (.setSoTimeout unit 5000)
    (let [entries (fn [service-type] (for [n (range 1 256)] [n service-type 0 0 (str "Out " n)]))
          ^bytes service-map (service-map-reply 24 (entries 0) (entries 0x80))
          answer! (fn [^bytes reply]
                    (let [request (java.net.DatagramPacket. (byte-array 64) 64)]
                      (.receive unit request)
                      (.send unit (java.net.DatagramPacket. reply (alength reply) (.getSocketAddress request)))))
          answering (future (.setSendBufferSize unit 65535) (answer! valid-scan-response) (answer! service-map))]
      (is (= 12248 (alength service-map)) "255 relays and 255 services, the most its one-octet counts hold (Hello §4.2.2)")
      (is (= (range 1 256) (map :service-id (:outputs (hello/check-unit "127.0.0.1" (.getLocalPort unit) 2000)))))
      @answering)))

(deftest scan-finds-units-over-loopback-test
  (let [left (fake-dac/start! {:name "Left"})
        right (fake-dac/start! {:name "Right" :services [{:id 3 :name "A"} {:id 4 :name "B"}]})]
    (try
      (with-redefs [hello/send-scan-request (fn [socket _ sequence]
                                              (doseq [{:keys [port]} [left right]]
                                                (hello/send-packet socket (hello/create-packet-header hello/CMD_SCAN_REQUEST 0 sequence)
                                                                   "127.0.0.1" port)))]
        (is (= {"Left" [(:port left) [1]] "Right" [(:port right) [3 4]]}
               (into {} (map (juxt :host-name (juxt :port #(mapv :service-id (:services %)))))
                     (hello/discover-devices-with-services ["127.0.0.1"] 500)))
            "two units at one address, each asked at the port it answered from"))
      (finally (dac/stop! left) (dac/stop! right)))))

(defn- fl-service-map-response
  []
  (byte-array (concat [0x13 0 0 1 4 24 0 1]
                      [1 0x80 0 0] (map int "Laser") (repeat 15 0))))

(deftest check-sends-only-hello-requests-test
  (let [sent (atom [])
        loopback (java.net.InetAddress/getByName "127.0.0.1")]
    (testing "an answer: the scan request, then the service map request, to host:port"
      (let [replies (atom [{:data valid-scan-response :address loopback :port 7300}
                           {:data (fl-service-map-response) :address loopback :port 7300}])]
        (with-redefs [hello/send-packet (fn [_ data host port & _] (swap! sent conj [host port (fl-hex data)]))
                      hello/receive-packet (fn [& _] (let [[r] @replies] (swap! replies rest) r))]
          (is (= {:state :answering :address "127.0.0.1" :unit-name "TestDAC" :unit-id (str/join " " (repeat 16 "00"))
                  :status {:malfunction true :offline false :excluded false :occupied true :realtime true}
                  :outputs [{:service-id 1 :name "Laser"}]}
                 (hello/check-unit "127.0.0.1" 7300 50)))
          (is (= [["127.0.0.1" 7300 "10000001"] ["127.0.0.1" 7300 "12000001"]] @sent)))))
    (testing "nothing answers: the scan request alone"
      (reset! sent [])
      (with-redefs [hello/send-packet (fn [_ data host port & _] (swap! sent conj [host port (fl-hex data)]))
                    hello/receive-packet (fn [& _] nil)]
        (is (= {:state :silent :address "127.0.0.1"} (hello/check-unit "127.0.0.1" 7300 50)))
        (is (= [["127.0.0.1" 7300 "10000001"]] @sent))))
    (testing "an answer from another address doesn't count"
      (let [replies (atom [{:data valid-scan-response :address (java.net.InetAddress/getByName "10.9.9.9") :port 7300}])]
        (with-redefs [hello/send-packet (fn [& _] nil)
                      hello/receive-packet (fn [& _] (let [[r] @replies] (swap! replies rest) r))]
          (is (= :silent (:state (hello/check-unit "127.0.0.1" 7300 50)))))))))

(deftest check-unit-answers-test
  (let [fake (fake-dac/start! {:name "StageMate Truss"})]
    (try
      (is (= {:state :answering :address "127.0.0.1" :unit-name "StageMate Truss"}
             (select-keys (hello/check-unit "127.0.0.1" (:port fake) 1000) [:state :address :unit-name])))
      (is (= [1] (mapv :service-id (:outputs (hello/check-unit "127.0.0.1" (:port fake) 1000))))
          "its laser output, from the service map")
      (finally (dac/stop! fake)))))

(deftest check-unit-silent-test
  (let [fake (fake-dac/start! {:respond? false})
        t0 (System/nanoTime)]
    (try
      (is (= {:state :silent :address "127.0.0.1"} (hello/check-unit "127.0.0.1" (:port fake) 200)))
      (is (< (- (System/nanoTime) t0) (* 2 200 1000000)) "within twice the timeout")
      (finally (dac/stop! fake)))))

(deftest check-unit-unknown-host-test
  (let [{:keys [state class error]} (hello/check-unit "x.invalid" 7255 100)]
    (is (= :failed state) "a name that doesn't resolve is a result, not a throw")
    (is (= "java.net.UnknownHostException" class))
    (is (string? error))))
