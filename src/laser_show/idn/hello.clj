(ns laser-show.idn.hello
  "IDN-Hello Protocol Implementation for Clojure
   Based on ILDA Digital Network Hello Protocol Specification (Draft 2022-03-27)"
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.idn.stream :as stream])
  (:import [java.io IOException]
           [java.net DatagramSocket DatagramPacket InetAddress]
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
  [socket host port]
  (send-packet socket (create-packet-header CMD_SERVICE_MAP_REQUEST 0 1) host port))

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

(defn filter-laser-services
  "The laser outputs among services: type 0x80 (Stream rev 002 §1.2) and
   0x01, which units made before rev 002 report (§7.2). Other types are left
   out. services are parse-service-map-response's maps."
  [services]
  (filterv #(contains? #{SERVICE_TYPE_LASER_OUTPUT SERVICE_TYPE_LASER_OUTPUT_PRE_REV002} (:service-type %))
           services))

(def ^:private ^:const max-datagram-size 65535)

(defn- receive-before
  [socket deadline-ns]
  (let [left-ms (timing/nanos->ms (- (long deadline-ns) (timing/nanotime)))]
    (when (pos? left-ms)
      (receive-packet socket max-datagram-size (int left-ms)))))

(defn- next-scan-reply
  [socket deadline-ns devices]
  (try
    (receive-before socket deadline-ns)
    (catch IOException e
      (when (empty? devices) (throw e))
      (log/warn (str "The IDN scan ended early, keeping the units already found: " (.getMessage e))))))

(defn- ask-for-service-map
  [socket {:keys [address port]}]
  (try
    (send-service-map-request socket address port)
    (catch Exception e
      (log/warn (str "Service map request to " address " failed: " (.getMessage e))))))

(defn- scanned-device
  [data address port]
  (if-let [device (parse-scan-response data)]
    (assoc device :address address :port port)
    (log/debug "Left out a scan response too short for its struct:" (bytes-to-hex data))))

(defn- with-service-map
  [device service-map]
  (assoc device
         :services (filter-laser-services (:services service-map))
         :relays (get service-map :relays [])))

(defn discover-devices-with-services
  "The devices that answer a scan of addresses within timeout-ms (it takes all of
   it): each [unit-id address] once, :services its laser outputs, [] when its map
   didn't come. Throws when every send fails, or a receive does with none found."
  [addresses timeout-ms]
  (let [addresses (into [] (distinct) addresses)
        deadline-ns (+ (timing/nanotime) (timing/ms->nanos timeout-ms))
        source (juxt :address :port)
        same-unit? (fn [a b] (= ((juxt :unit-id :address) a) ((juxt :unit-id :address) b)))]
    (log/info "Scanning for IDN-Hello devices at" (str/join ", " addresses))
    (with-open [socket (create-udp-socket)]
      (.setBroadcast socket true)
      (send-scan-requests socket addresses)
      (loop [devices []
             service-maps {}]
        (if-let [{:keys [data port] from :address} (next-scan-reply socket deadline-ns devices)]
          (let [address (.getHostAddress ^InetAddress from)
                command (:command (parse-packet-header data))]
            (cond
              (= CMD_SCAN_RESPONSE command)
              (if-let [device (scanned-device data address port)]
                (let [known (u/seek #(same-unit? device %) devices)]
                  (when-not (and known (contains? service-maps (source known)))
                    (ask-for-service-map socket (or known device)))
                  (recur (if known devices (conj devices device)) service-maps))
                (recur devices service-maps))

              (= CMD_SERVICE_MAP_RESPONSE command)
              (let [service-map (parse-service-map-response data)]
                (recur devices (cond-> service-maps service-map (assoc [address port] service-map))))

              :else (recur devices service-maps)))
          (mapv #(with-service-map % (get service-maps (source %))) devices))))))

(defn- await-reply
  [socket ^InetAddress from command deadline-ns]
  (loop []
    (when-let [reply (receive-before socket deadline-ns)]
      (if (and (= from (:address reply))
               (= command (:command (parse-packet-header (:data reply)))))
        reply
        (recur)))))

(defn check-unit
  "Whether host:port answers IDN-Hello, from a socket of its own: a unicast scan
   request (§4.1, \"for reachability checks\"), then the service map request, each
   awaited ≤ timeout-ms. {:state :answering|:silent|:failed …}, never a throw."
  [host port timeout-ms]
  (try
    (let [address (InetAddress/getByName host)
          ip (.getHostAddress address)
          wait-ns (timing/ms->nanos timeout-ms)]
      (with-open [socket (create-udp-socket)]
        (send-packet socket (create-packet-header CMD_SCAN_REQUEST 0 1) ip port)
        (if-let [reply (await-reply socket address CMD_SCAN_RESPONSE (+ (timing/nanotime) wait-ns))]
          (let [info (parse-scan-response (:data reply))
                _ (send-service-map-request socket ip port)
                services (some-> (await-reply socket address CMD_SERVICE_MAP_RESPONSE (+ (timing/nanotime) wait-ns))
                                 :data parse-service-map-response :services filter-laser-services)]
            {:state :answering :address ip :unit-name (:host-name info) :unit-id (:unit-id info)
             :status (:status info)
             :outputs (mapv #(select-keys % [:service-id :name]) services)})
          {:state :silent :address ip})))
    (catch Exception e
      {:state :failed :error (u/error-text e) :class (.getName (class e))})))
