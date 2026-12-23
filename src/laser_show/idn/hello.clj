(ns laser-show.idn.hello
  "IDN-Hello Protocol Implementation for Clojure
   Based on ILDA Digital Network Hello Protocol Specification (Draft 2022-03-27)"
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.idn.stream :as stream])
  (:import [java.net DatagramSocket DatagramPacket InetAddress]
           [java.nio ByteBuffer ByteOrder]
           [java.nio.charset StandardCharsets]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; IDN-Hello §2.1: commands
(def ^:const CMD_PING_REQUEST 0x08)
(def ^:const CMD_PING_RESPONSE 0x09)
(def ^:const CMD_CLIENT_GROUP_REQUEST 0x0C)
(def ^:const CMD_CLIENT_GROUP_RESPONSE 0x0D)

(def ^:const CMD_SCAN_REQUEST 0x10)
(def ^:const CMD_SCAN_RESPONSE 0x11)
(def ^:const CMD_SERVICE_MAP_REQUEST 0x12)
(def ^:const CMD_SERVICE_MAP_RESPONSE 0x13)

(def ^:const CMD_RT_CHANNEL_MESSAGE 0x40)
(def ^:const CMD_RT_CHANNEL_MESSAGE_ACK 0x41)
(def ^:const CMD_RT_CLOSE 0x44) ; IDN-Hello §6.2.2: graceful close
(def ^:const CMD_RT_CLOSE_ACK 0x45)
(def ^:const CMD_RT_ABORT 0x46)
(def ^:const CMD_RT_ACKNOWLEDGE 0x47)

(def ^:const HEADER_SIZE
  "Bytes in an IDN-Hello packet header (Hello §2.1)."
  4)

(defn put-packet-header!
  "Write the IDN-Hello packet header into buf's first 4 bytes, leaving its
   position: command (0x00-0x7F), client-group (0-15), sequence (0-65535)."
  [^ByteBuffer buf command client-group sequence]
  (.put buf (int 0) (byte command))
  (.put buf (int 1) (byte (bit-and (long client-group) 0x0F)))
  (.putShort buf (int 2) (unchecked-short sequence))
  buf)

(defn create-packet-header
  "A 4-byte IDN-Hello packet header: command (0x00-0x7F), client-group
   (0-15), sequence (0-65535)."
  [command client-group sequence]
  (.array ^ByteBuffer (put-packet-header! (ByteBuffer/allocate HEADER_SIZE) command client-group sequence)))

(defn bytes-to-hex
  "Convert byte array to hex string for debugging"
  [byte-array]
  (str/join " " (map #(format "%02X" (bit-and (long %) 0xFF)) byte-array)))

(defn create-udp-socket
  "Creates a UDP socket for sending IDN messages.
   Optionally binds to a specific port."
  (^DatagramSocket []
   (DatagramSocket.))
  (^DatagramSocket [port]
   (DatagramSocket. (int port))))

(defn send-packet-to
  "Sends packet, its data and length set, as a UDP datagram to an
   already-resolved address and port. Use this on hot paths to avoid a DNS
   lookup per packet; a session reuses one packet for every frame."
  [^DatagramSocket socket ^DatagramPacket packet ^InetAddress address port]
  (.setAddress packet address)
  (.setPort packet (int port))
  (.send socket packet))

(defn send-packet
  "Sends a byte array as a UDP datagram packet to the specified host and port.
   Optional log-fn callback will be called with the packet data for logging."
  ([^DatagramSocket socket ^bytes data ^String host port]
   (send-packet socket data host port nil))
  ([^DatagramSocket socket ^bytes data ^String host port log-fn]
   (send-packet-to socket (DatagramPacket. data (alength data)) (InetAddress/getByName host) port)
   (when log-fn
     (log-fn data))))

(defn receive-packet
  "Receives a UDP packet with optional timeout (in milliseconds)."
  ([^DatagramSocket socket buffer-size]
   (receive-packet socket buffer-size 5000))
  ([^DatagramSocket socket buffer-size timeout-ms]
   (let [buffer (byte-array buffer-size)
         packet (DatagramPacket. buffer buffer-size)]
     (.setSoTimeout socket timeout-ms)
     (try
       (.receive socket packet)
       {:data (java.util.Arrays/copyOf (.getData packet) (.getLength packet))
        :length (.getLength packet)
        :address (.getAddress packet)
        :port (.getPort packet)}
       (catch java.net.SocketTimeoutException _
         (log/debug "Receive timeout")
         nil)))))

(defn send-scan-request
  "Sends a Scan Request through socket to host, a broadcast address to
   find every IDN-Hello device on the network. client-group is 0-15
   (default 0)."
  ([socket host sequence]
   (send-scan-request socket host sequence 0))
  ([socket host sequence client-group]
   (let [header (create-packet-header CMD_SCAN_REQUEST client-group sequence)]
     (send-packet socket header host stream/IDN_PORT))))

(defn- send-service-map-request
  ([socket host sequence]
   (send-service-map-request socket host sequence 0))
  ([socket host sequence client-group]
   (let [header (create-packet-header CMD_SERVICE_MAP_REQUEST client-group sequence)]
     (send-packet socket header host stream/IDN_PORT))))

(defn wrap-channel-message
  "An IDN-Stream channel message with the 4-byte IDN-Hello header put in
   front. :client-group is 0-15 (default 0); :sequence is required: each
   session counts its own."
  ^bytes [^bytes idn-stream-message {:keys [client-group sequence]
                                     :or {client-group 0}}]
  (let [header (create-packet-header CMD_RT_CHANNEL_MESSAGE client-group sequence)
        result (byte-array (+ HEADER_SIZE (alength idn-stream-message)))]
    (System/arraycopy header 0 result 0 HEADER_SIZE)
    (System/arraycopy idn-stream-message 0 result HEADER_SIZE (alength idn-stream-message))
    result))

(defn parse-packet-header
  "Parses the 4-byte IDN-Hello packet header from received data.
   Returns a map with :command (one octet) and :sequence (16 bits), both
   unsigned (Hello §2.1), :client-group and :payload."
  [^bytes data]
  (when (>= (count data) 4)
    (let [buf (ByteBuffer/wrap data)]
      (.order buf ByteOrder/BIG_ENDIAN)
      {:command (bit-and (.get buf) 0xFF)
       :client-group (bit-and (.get buf) 0x0F)
       :sequence (bit-and (.getShort buf) 0xFFFF)
       :payload (when (> (count data) 4)
                  (java.util.Arrays/copyOfRange data 4 (count data)))})))

(defn- name-text
  ^String [^bytes data offset length]
  (let [start (long offset)
        end (+ start (long length))
        stop (long (loop [i start]
               (if (and (< i end) (not (zero? (aget data i))))
                 (recur (inc i))
                 i)))]
    (String. data (int start) (int (- stop start)) StandardCharsets/UTF_8)))

(def ^:private ^:const scan-response-size
  40) ; IDN-Hello §4.1.2: struct size, version, status, a reserved octet, a 16-octet unit ID and a 20-octet host name

(defn parse-scan-response
  "A scan response's device info (unit ID, hostname, protocol version,
   status), or nil unless the struct is Hello §4.1.2's 40 octets or more and
   all of it arrived; a longer one is read for the fields §4.1.2 has."
  [^bytes data]
  (let [struct-size (when (and data (> (alength data) 4)) (bit-and (aget data 4) 0xFF))]
    (when (and struct-size
               (<= scan-response-size (long struct-size))
               (<= (+ 4 (long struct-size)) (alength data)))
      (let [buf (ByteBuffer/wrap data 5 (dec scan-response-size))
            _ (.order buf ByteOrder/BIG_ENDIAN)
            protocol-version (.get buf)
            major-version (bit-shift-right (bit-and protocol-version 0xF0) 4)
            minor-version (bit-and protocol-version 0x0F)
            status (.get buf)
            _ (.get buf)
            unit-id-bytes (byte-array 16)
            _ (.get buf unit-id-bytes)]
        {:struct-size struct-size
         :protocol-version {:major major-version :minor minor-version}
         :status {:malfunction (bit-test status 7)
                  :offline (bit-test status 6)
                  :excluded (bit-test status 5)
                  :occupied (bit-test status 4)
                  :realtime (bit-test status 0)}
         :unit-id (bytes-to-hex unit-id-bytes)
         :host-name (name-text data 24 20)}))))

(def ^:private ^:const service-map-entry-size
  24) ; IDN-Hello §4.2.3: service ID, type, flags, relay number and a 20-octet name

(defn- parse-service-map-entry
 [^bytes data offset entry-size]
 (when (>= (- (alength data) (long offset)) (long entry-size))
   (let [buf (ByteBuffer/wrap data (int offset) service-map-entry-size)]
     (.order buf ByteOrder/BIG_ENDIAN)
     (let [service-id (bit-and (.get buf) 0xFF)
           service-type (bit-and (.get buf) 0xFF)
           flags (.get buf)
           relay-number (bit-and (.get buf) 0xFF)]
       {:service-id service-id
        :service-type service-type
        :flags {:default-service (bit-test flags 0)}
        :relay-number relay-number
        :name (name-text data (+ (long offset) 4) 20)}))))

(defn parse-service-map-response
 "{:relays [...] :services [...]} from a service map response, each entry
   {:service-id :service-type :flags :relay-number :name}, or nil unless its
   header (Hello §4.2.2: ≥ 4 octets) and entries (§4.2.3: ≥ 24) all arrived."
 [^bytes data]
 (when (and data (>= (alength data) 8))
   (let [buf (ByteBuffer/wrap data 4 4)
         _ (.order buf ByteOrder/BIG_ENDIAN)
         struct-size (bit-and (.get buf) 0xFF)
         entry-size (bit-and (.get buf) 0xFF)
         relay-count (bit-and (.get buf) 0xFF)
         service-count (bit-and (.get buf) 0xFF)
         header-end (+ 4 struct-size)
         relay-table-end (+ header-end (* relay-count entry-size))]
     (when (and (<= 4 struct-size)
                (or (zero? (+ relay-count service-count)) (<= service-map-entry-size entry-size))
                (>= (alength data) (+ relay-table-end (* service-count entry-size))))
       {:struct-size struct-size
        :entry-size entry-size
        :relay-count relay-count
        :service-count service-count
        :relays (vec (for [i (range relay-count)]
                       (parse-service-map-entry data (+ header-end (* (long i) entry-size)) entry-size)))
        :services (vec (for [i (range service-count)]
                         (parse-service-map-entry data (+ relay-table-end (* (long i) entry-size)) entry-size)))}))))

;; IDN-Stream §1.2: service types
(def ^:const SERVICE_TYPE_LASER_OUTPUT 0x80)
(def ^:const SERVICE_TYPE_LASER_OUTPUT_PRE_REV002 0x01)

(defn- send-scan-requests
  [socket addresses]
  (let [errors (into [] (keep (fn [address]
                                (try (send-scan-request socket address 1) nil
                                     (catch Exception e
                                       (log/warn (str "Scan request to " address " failed: " (.getMessage e)))
                                       e))))
                     addresses)]
    (when (= (count errors) (count addresses))
      (throw (first errors)))))

(defn discover-devices
  "The IDN-Hello devices that answer a scan of addresses (one broadcast address,
   or several, each sent one request from one socket) within timeout-ms, each
   [unit-id address] once. Throws the first send's error only when every send fails."
  ([addresses]
   (discover-devices addresses 3000))
  ([addresses timeout-ms]
   (let [addresses (into [] (distinct) (if (string? addresses) [addresses] addresses))
         socket (create-udp-socket)]
     (.setBroadcast socket true)
     (try
       (log/info "Scanning for IDN-Hello devices at" (str/join ", " addresses))
       (send-scan-requests socket addresses)
       (loop [devices []
              seen #{}]
         (if-let [response (receive-packet socket 1024 1000)]
           (let [address (.getHostAddress ^InetAddress (:address response))
                 header (parse-packet-header (:data response))]
             (log/debug (format "Received response from %s:%d" address (:port response)))
             (if (= (:command header) CMD_SCAN_RESPONSE)
               (if-let [device-info (parse-scan-response (:data response))]
                 (let [k [(:unit-id device-info) address]]
                   (if (contains? seen k)
                     (recur devices seen)
                     (recur (conj devices (assoc device-info :address address :port (:port response))) (conj seen k))))
                 (do
                   (log/debug "Left out a scan response too short for its struct:"
                              (bytes-to-hex (:data response)))
                   (recur devices seen)))
               (recur devices seen)))
           devices))
       (finally
         (.close socket))))))

(defn- enumerate-device-services
  ([host]
   (enumerate-device-services host 2000))
  ([host timeout-ms]
   (let [socket (create-udp-socket)]
     (try
       (log/debug (format "Sending Service Map Request to %s" host))
       (send-service-map-request socket host 1)
       (if-let [response (receive-packet socket 1024 timeout-ms)]
         (do
           (log/debug (format "Received response from %s:%d, length=%d bytes"
                             (.getHostAddress ^InetAddress (:address response))
                             (:port response)
                             (:length response))) 
           (let [header (parse-packet-header (:data response))
                 cmd-byte (:command header)]
             (log/debug (format "Header: command=0x%02X, client-group=%d, sequence=%d"
                               cmd-byte
                               (:client-group header)
                               (:sequence header)))
             (if (= cmd-byte CMD_SERVICE_MAP_RESPONSE)
               (let [parsed (parse-service-map-response (:data response))]
                 (log/debug (format "Parsed service map: struct-size=%d, entry-size=%d, relay-count=%d, service-count=%d"
                                   (:struct-size parsed)
                                   (:entry-size parsed)
                                   (:relay-count parsed)
                                   (:service-count parsed)))
                 (log/debug (format "Services: %s" (pr-str (:services parsed))))
                 parsed)
               (do
                 (log/warn (format "Unexpected command: expected 0x%02X (SERVICE_MAP_RESPONSE), got 0x%02X"
                                  CMD_SERVICE_MAP_RESPONSE cmd-byte))
                 nil))))
         (do
           (log/debug "No response received (timeout)")
           nil))
       (finally
         (.close socket))))))

(defn filter-laser-services
  "The laser outputs among services: type 0x80 (Stream rev 002 §1.2) and
   0x01, which units made before rev 002 report (§7.2). Other types are left
   out. services are enumerate-device-services' maps."
  [services]
  (filterv #(contains? #{SERVICE_TYPE_LASER_OUTPUT SERVICE_TYPE_LASER_OUTPUT_PRE_REV002} (:service-type %))
           services))

(defn discover-devices-with-services
  "discover-devices of addresses, each device with :services, its laser outputs.
   timeout-ms is the scan's (default 3000), service-timeout-ms each service
   map request's (default 1000)."
  ([addresses]
   (discover-devices-with-services addresses 3000 1000))
  ([addresses timeout-ms]
   (discover-devices-with-services addresses timeout-ms 1000))
  ([addresses timeout-ms service-timeout-ms]
   (let [devices (discover-devices addresses timeout-ms)]
     (vec (for [device devices]
            (let [service-map (enumerate-device-services (:address device) service-timeout-ms)
                  laser-services (when service-map
                                   (filter-laser-services (:services service-map)))]
              (assoc device
                     :services (or laser-services [])
                     :relays (get service-map :relays []))))))))

(defn- await-reply
  [socket ^InetAddress from command deadline-ns]
  (loop []
    (let [left-ms (quot (- (long deadline-ns) (System/nanoTime)) 1000000)]
      (when (pos? left-ms)
        (when-let [reply (receive-packet socket 1024 (int left-ms))]
          (if (and (= from (:address reply))
                   (= command (:command (parse-packet-header (:data reply)))))
            reply
            (recur)))))))

(defn check-unit
  "Whether host:port answers IDN-Hello, from a socket of its own: a unicast scan
   request (§4.1, \"for reachability checks\"), then the service map request, each
   awaited ≤ timeout-ms. {:state :answering|:silent|:failed …}, never a throw."
  [host port timeout-ms]
  (try
    (let [address (InetAddress/getByName host)
          ip (.getHostAddress address)
          wait-ns (* (long timeout-ms) 1000000)]
      (with-open [socket (create-udp-socket)]
        (send-packet socket (create-packet-header CMD_SCAN_REQUEST 0 1) ip port)
        (if-let [reply (await-reply socket address CMD_SCAN_RESPONSE (+ (System/nanoTime) wait-ns))]
          (let [info (parse-scan-response (:data reply))
                _ (send-packet socket (create-packet-header CMD_SERVICE_MAP_REQUEST 0 1) ip port)
                services (some-> (await-reply socket address CMD_SERVICE_MAP_RESPONSE (+ (System/nanoTime) wait-ns))
                                 :data parse-service-map-response :services filter-laser-services)]
            {:state :answering :address ip :unit-name (:host-name info) :unit-id (:unit-id info)
             :status (:status info)
             :outputs (mapv #(select-keys % [:service-id :name]) services)})
          {:state :silent :address ip})))
    (catch Exception e
      {:state :failed :error (u/error-text e) :class (.getName (class e))})))
