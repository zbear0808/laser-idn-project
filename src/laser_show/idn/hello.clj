(ns laser-show.idn.hello
  "IDN-Hello Protocol Implementation for Clojure
   Based on ILDA Digital Network Hello Protocol Specification (Draft 2022-03-27)"
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.idn.stream :as stream])
  (:import [java.net DatagramSocket DatagramPacket InetAddress]
           [java.nio ByteBuffer ByteOrder]
           [java.nio.charset StandardCharsets]))

(def ^:const LINK_TIMEOUT_MS 1000) ; IDN-Hello §7.2: the link SHALL time out after 1 second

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

(defn create-packet-header
  "Creates a 4-byte IDN-Hello packet header.
   - command: Command byte (0x00-0xFF)
   - client-group: Client group number (0-15)
   - sequence: Sequence number (0-65535, unsigned 16-bit)"
  [command client-group sequence]
  (let [flags (bit-and client-group 0x0F)
        buf (ByteBuffer/allocate 4)]
    (.order buf ByteOrder/BIG_ENDIAN)
    (.put buf (byte command))
    (.put buf (byte flags))
    (.putShort buf (unchecked-short sequence))
    (.array buf)))

(defn bytes-to-hex
  "Convert byte array to hex string for debugging"
  [byte-array]
  (str/join " " (map #(format "%02X" (bit-and % 0xFF)) byte-array)))

(defn create-udp-socket
  "Creates a UDP socket for sending IDN messages.
   Optionally binds to a specific port."
  (^DatagramSocket []
   (DatagramSocket.))
  (^DatagramSocket [port]
   (DatagramSocket. (int port))))

(defn send-packet-to
  "Sends a byte array as a UDP datagram to an already-resolved address.
   Use this on hot paths to avoid a DNS lookup per packet."
  [^DatagramSocket socket ^bytes data ^InetAddress address port]
  (.send socket (DatagramPacket. data (alength data) address (int port))))

(defn send-packet
  "Sends a byte array as a UDP datagram packet to the specified host and port.
   Optional log-fn callback will be called with the packet data for logging."
  ([^DatagramSocket socket ^bytes data ^String host port]
   (send-packet socket data host port nil))
  ([^DatagramSocket socket ^bytes data ^String host port log-fn]
   (send-packet-to socket data (InetAddress/getByName host) port)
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
  "Sends a network scan request to discover IDN-Hello devices.
   Can be sent as broadcast/multicast to discover multiple devices.
   - socket: UDP socket to use
   - host: Target host address (use broadcast address for network scan)
   - sequence: Sequence number for tracking
   - client-group: Client group (0-15, default 0)"
  ([socket host sequence]
   (send-scan-request socket host sequence 0))
  ([socket host sequence client-group]
   (let [header (create-packet-header CMD_SCAN_REQUEST client-group sequence)]
     (send-packet socket header host stream/IDN_PORT))))

(defn send-service-map-request
  "Requests the service map from an IDN-Hello server.
   Returns information about services offered by the server.
   - socket: UDP socket to use
   - host: Target host address
   - sequence: Sequence number for tracking
   - client-group: Client group (0-15, default 0)"
  ([socket host sequence]
   (send-service-map-request socket host sequence 0))
  ([socket host sequence client-group]
   (let [header (create-packet-header CMD_SERVICE_MAP_REQUEST client-group sequence)]
     (send-packet socket header host stream/IDN_PORT))))

(def ^:private sequence-counter (atom 0))

(defn wrap-channel-message
  "Wrap an IDN-Stream channel message with IDN-Hello header for transmission.
   The IDN-Hello header is prepended to the IDN-Stream message.
   
   Per IDN-Hello spec, the packet structure is:
   - IDN-Hello header (4 bytes): command, flags, sequence
   - IDN-Stream channel message (variable length)
   
   Parameters:
   - idn-stream-message: byte array containing the IDN-Stream channel message
   - opts: Optional map with:
     - :client-group - Client group (0-15, default 0)
     - :sequence - Sequence number (default auto-increment)
   
   Returns: byte array with IDN-Hello header + IDN-Stream message"
  (^bytes [idn-stream-message]
   (wrap-channel-message idn-stream-message {}))
  (^bytes [^bytes idn-stream-message {:keys [client-group sequence]
                                      :or {client-group 0}}]
   (let [seq-num (or sequence (swap! sequence-counter #(bit-and (inc %) 0xFFFF)))
         header (create-packet-header CMD_RT_CHANNEL_MESSAGE client-group seq-num)
         result (byte-array (+ 4 (alength idn-stream-message)))]
     (System/arraycopy header 0 result 0 4)
     (System/arraycopy idn-stream-message 0 result 4 (alength idn-stream-message))
     result)))

(defn reset-sequence-counter!
  "Reset the auto-increment sequence counter to 0."
  []
  (reset! sequence-counter 0))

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
        stop (loop [i start]
               (if (and (< i end) (not (zero? (aget data i))))
                 (recur (inc i))
                 i))]
    (String. data (int start) (int (- stop start)) StandardCharsets/UTF_8)))

(def ^:private ^:const scan-response-size
  40) ; IDN-Hello §4.1.2: struct size, version, status, a reserved octet, a 16-octet unit ID and a 20-octet host name

(defn parse-scan-response
  "Parses a scan response packet to extract device information.
   Returns a map with device details including unitID, hostname, protocol
   version, and status, or nil unless the struct is Hello §4.1.2's 40 octets
   or more and all of it arrived (its size SHALL be checked). A longer one, a
   later version's, is read for the fields §4.1.2 has."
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
 "Parse a service map response packet to extract available services, or nil
  unless its header is Hello §4.2.2's 4 octets or more, its entries §4.2.3's
  24 or more (when there are any) and all of them arrived (both sizes SHALL
  be checked).
  
  Response structure:
  - Octet 0-3: IDN-Hello header
  - Octet 4: Struct Size (response header size)
  - Octet 5: Entry Size (size of each table entry)
  - Octet 6: Relay Count (number of relay entries)
  - Octet 7: Service Count (number of service entries)
  - Followed by: Relay table (relay-count × entry-size bytes)
  - Followed by: Service table (service-count × entry-size bytes)
  
  Returns {:relays [...] :services [...]} where each entry contains:
  - :service-id - Service identifier (1-255)
  - :service-type - Type of service (per IDN-Stream spec)
  - :flags - {:default-service true/false}
  - :relay-number - 0 for root services, or relay table index
  - :name - Human-readable service name"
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
                       (parse-service-map-entry data (+ header-end (* i entry-size)) entry-size)))
        :services (vec (for [i (range service-count)]
                         (parse-service-map-entry data (+ relay-table-end (* i entry-size)) entry-size)))}))))

;; IDN-Stream §1.2: service types
(def ^:const SERVICE_TYPE_VOID 0x00)
(def ^:const SERVICE_TYPE_UART 0x04)
(def ^:const SERVICE_TYPE_DMX512 0x05)
(def ^:const SERVICE_TYPE_MIDI 0x08)
(def ^:const SERVICE_TYPE_LASER_OUTPUT 0x80)
(def ^:const SERVICE_TYPE_AUDIO 0x84)
(def ^:const SERVICE_TYPE_LASER_OUTPUT_PRE_REV002 0x01)

(def service-type-names
  "Human-readable names for IDN service types"
  {0x00 "Void/Unknown"
   0x01 "Laser Projector (before IDN-Stream rev 002)"
   0x04 "Generic UART Interface"
   0x05 "Generic DMX512 Interface"
   0x08 "Generic MIDI Interface"
   0x80 "Standard Laser Projector"
   0x84 "Standard Audio Processing"})

(defn service-type-name
  "Get human-readable name for a service type, or return hex string if unknown"
  [type]
  (get service-type-names type (format "Unknown (0x%02X)" type)))

(defn discover-devices
  "Scans the network for IDN-Hello devices.
   - broadcast-address: Network broadcast address (e.g., '192.168.1.255')
   - timeout-ms: How long to wait for responses (default 3000ms)
   
   Returns a vector of discovered device info maps."
  ([broadcast-address]
   (discover-devices broadcast-address 3000))
  ([broadcast-address timeout-ms]
   (let [socket (create-udp-socket)]
     (.setBroadcast socket true)
     (try
       (log/info "Scanning for IDN-Hello devices...")
       (send-scan-request socket broadcast-address 1)
       
       (loop [devices []]
         (if-let [response (receive-packet socket 1024 1000)]
           (do
             (log/debug (format "Received response from %s:%d"
                               (.getHostAddress ^InetAddress (:address response))
                               (:port response)))
             (let [header (parse-packet-header (:data response))]
               (if (= (:command header) CMD_SCAN_RESPONSE)
                 (if-let [device-info (parse-scan-response (:data response))]
                   (let [full-info (assoc device-info
                                          :address (.getHostAddress ^InetAddress (:address response))
                                          :port (:port response))]
                     (log/debug "Device info:" device-info)
                     (recur (conj devices full-info)))
                   (do
                     (log/debug "Left out a scan response too short for its struct:"
                                (bytes-to-hex (:data response)))
                     (recur devices)))
                 (recur devices))))
           devices))
       (finally
         (.close socket))))))

(defn enumerate-device-services
  "Query a discovered device for its available services/outputs.
   Sends a Service Map Request and parses the response.
   
   - host: Device IP address
   - timeout-ms: Response timeout (default 2000ms)
   
   Returns {:relays [...] :services [...]} or nil if no response.
   Each service entry contains:
   - :service-id - Unique service identifier (1-255)
   - :service-type - Type of service: 0x80 for a laser output, 0x01 from a
     unit made before IDN-Stream rev 002 (filter-laser-services)
   - :name - Human-readable service name
   - :flags - {:default-service true/false}"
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
  "The laser outputs among services: type 0x80, IDN-Stream rev 002's
   standard laser projector (Stream §1.2), and type 0x01. Hello §4.2.3 leaves
   service types to IDN-Stream, which first defined them in rev 002 (§7.2);
   units made before then report 0x01, the number of the Laser Projector
   Graphic service mode (Stream §2.2), and Wireshark's dissector reads the
   field with the service mode names too. Other types (void, DMX512, audio …)
   are left out.
   
   - services: Vector of service maps from enumerate-device-services
   
   Returns filtered vector of laser output services."
  [services]
  (filterv #(contains? #{SERVICE_TYPE_LASER_OUTPUT SERVICE_TYPE_LASER_OUTPUT_PRE_REV002} (:service-type %))
           services))

(defn discover-devices-with-services
  "Discover devices and enumerate their services in one operation.
   
   - broadcast-address: Network broadcast address (e.g., '192.168.1.255')
   - timeout-ms: How long to wait for scan responses (default 3000ms)
   - service-timeout-ms: Timeout for each service map request (default 1000ms)
   
   Returns a vector of device maps, each with an additional :services key
   containing the laser output services available on that device."
  ([broadcast-address]
   (discover-devices-with-services broadcast-address 3000 1000))
  ([broadcast-address timeout-ms]
   (discover-devices-with-services broadcast-address timeout-ms 1000))
  ([broadcast-address timeout-ms service-timeout-ms]
   (let [devices (discover-devices broadcast-address timeout-ms)]
     (vec (for [device devices]
            (let [service-map (enumerate-device-services (:address device) service-timeout-ms)
                  laser-services (when service-map
                                   (filter-laser-services (:services service-map)))]
              (assoc device
                     :services (or laser-services [])
                     :relays (get service-map :relays []))))))))
