(ns laser-show.output.lsps
  "LSPS v1, the Laser Show Point Stream (docs/OUTPUT_DRIVERS.md §3): our
   own one-way UDP point protocol for bridges, and the built-in :lsps driver
   that speaks it, the reference driver for add-on authors. Each frame goes
   out as one or more big-endian datagrams with a 20-byte header; on close,
   one CLOSE packet. The registry registers driver when it loads."
  (:require [clojure.string :as str]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.stream :as stream]
            [laser-show.output.fields :as fields]
            [laser-show.output.sample-format :as sf])
  (:import [java.net DatagramPacket DatagramSocket InetAddress UnknownHostException]
           [java.nio ByteBuffer]
           [java.util.concurrent TimeUnit]
           [java.util.concurrent.locks ReentrantLock]))

(set! *warn-on-reflection* true)

(def ^:const VERSION 1)
(def ^:const HEADER_BYTES 20)
(def ^:const POINT_BYTES 10)
(def ^:const FLAG_LAST 0x01)
(def ^:const FLAG_CLOSE 0x02)

(def ^:const MAX_POINTS
  "The most points a frame can have: the header counts them in 16 bits.
   Longer frames are cut."
  65535)

(def ^:const DEFAULT_PORT 7266)
(def ^:const DEFAULT_MAX_PACKET_BYTES 1400)
(def ^:const MIN_PACKET_BYTES 120)
(def ^:const MAX_PACKET_BYTES
  "The largest UDP payload over IPv4."
  65507)

(def ^:private magic (.getBytes "LSPS" "US-ASCII"))

(def point-layout
  "The points' sample layout (laser-show.output.sample-format)."
  {:byte-order :big :fields [[:x :s16] [:y :s16] [:r :u16] [:g :u16] [:b :u16]]})

(def ^:private compiled-layout (sf/compile-layout point-layout))

(def ^:private close-lock-ms
  100)

(def fields
  "The settings a projector with this driver has (01 §5.4)."
  [{:key :host :label "Host" :type :host :required? true :summary? true
    :hint "The computer the bridge runs on, e.g. 127.0.0.1"}
   (assoc fields/port :default DEFAULT_PORT :summary? true)
   {:key :max-packet-bytes :label "Max packet size (bytes)" :type :int
    :min MIN_PACKET_BYTES :max MAX_PACKET_BYTES :default DEFAULT_MAX_PACKET_BYTES
    :hint "The largest datagram sent. 1400 fits a normal network without fragmenting"}])

(def ^:private defaults
  {:port DEFAULT_PORT :max-packet-bytes DEFAULT_MAX_PACKET_BYTES})

(defn- put-header!
  [^ByteBuffer buf flags sq frame-no total index n duration-us]
  (doto buf
    (.put ^bytes magic)
    (.put (unchecked-byte VERSION))
    (.put (unchecked-byte flags))
    (.putShort (unchecked-short sq))
    (.putShort (unchecked-short frame-no))
    (.putShort (unchecked-short total))
    (.putShort (unchecked-short index))
    (.putShort (unchecked-short n))
    (.putInt (unchecked-int duration-us))))

(defn- next-sequence!
  ^long [session]
  (let [[sq _] (swap-vals! (:next-sequence session) #(bit-and (inc (long %)) 0xFFFF))]
    sq))

(defn- next-frame!
  ^long [session]
  (let [[n _] (swap-vals! (:next-frame session) #(bit-and (inc (long %)) 0xFFFF))]
    n))

(defn- send-buffer! [session ^ByteBuffer buf]
  (let [^DatagramPacket packet (:packet session)]
    (.setLength packet (.position buf))
    (.send ^DatagramSocket (:socket session) packet)))

(defn- check-config
  [config]
  (let [{:keys [host port max-packet-bytes] :as config} (merge defaults config)
        host (when (string? host) (str/trim host))]
    (when (str/blank? host)
      (throw (ex-info "LSPS needs a host" {:config config})))
    (when-not (fields/whole-in-range fields/port port)
      (throw (ex-info (str "LSPS port must be " (:min fields/port) "–" (:max fields/port) ", not " (pr-str port))
                      {:config config})))
    (when-not (and (int? max-packet-bytes) (<= MIN_PACKET_BYTES max-packet-bytes MAX_PACKET_BYTES))
      (throw (ex-info (str "LSPS packet size must be " MIN_PACKET_BYTES "–" MAX_PACKET_BYTES
                           " bytes, not " (pr-str max-packet-bytes))
                      {:config config})))
    (assoc config :host host)))

(defn- resolve-host ^InetAddress [host]
  (try
    (InetAddress/getByName host)
    (catch UnknownHostException e
      (throw (ex-info (str "LSPS can't find host " host) {:host host} e)))))

(defn- open
  [config ctx]
  (let [{:keys [host port max-packet-bytes]} (check-config config)
        address (resolve-host host)
        socket (DatagramSocket.)]
    (try
      (when (< (.getSendBufferSize socket) (long max-packet-bytes))
        (.setSendBufferSize socket max-packet-bytes))
      (let [buf (ByteBuffer/allocate max-packet-bytes)]
        {:host host
         :port port
         :address address
         :socket socket
         :max-packet-bytes max-packet-bytes
         :points-per-packet (quot (- (long max-packet-bytes) HEADER_BYTES) POINT_BYTES)
         :scan-rate (long (:scan-rate ctx))
         :frame-interval-us (stream/frame-duration-us (:fps ctx))
         :buffer buf
         :packet (DatagramPacket. (.array buf) 0 address (int port))
         :next-sequence (atom 0)
         :next-frame (atom 0)
         :lock (ReentrantLock.)
         :closed? (atom false)})
      (catch Throwable t
        (.close socket)
        (throw t)))))

(defn- send-frame!
  [session frame _ctx]
  (let [^ReentrantLock lock (:lock session)
        ^ByteBuffer buf (:buffer session)
        frame (frame-rules/cut-frame frame MAX_POINTS)
        total (count frame)
        duration-us (if (zero? total)
                      (long (:frame-interval-us session))
                      (stream/draw-duration-us total (:scan-rate session)))
        per-packet (long (:points-per-packet session))
        frame-no (next-frame! session)]
    (.lock lock)
    (try
      (if (zero? total)
        (do (.clear buf)
            (put-header! buf FLAG_LAST (next-sequence! session) frame-no 0 0 0 duration-us)
            (send-buffer! session buf)
            {:transfers 1 :duration-us duration-us})
        (loop [index 0
               transfers 0]
          (if (< index total)
            (let [n (min per-packet (- total index))
                  end (+ index n)]
              (.clear buf)
              (put-header! buf (if (= end total) FLAG_LAST 0) (next-sequence! session)
                           frame-no total index n duration-us)
              (sf/encode-points! compiled-layout buf frame index end)
              (send-buffer! session buf)
              (recur end (inc transfers)))
            {:transfers transfers :duration-us duration-us})))
      (finally
        (.unlock lock)))))

(defn- close-packet ^bytes [session]
  (let [buf (ByteBuffer/allocate HEADER_BYTES)]
    (put-header! buf FLAG_CLOSE (next-sequence! session) 0 0 0 0 0)
    (.array buf)))

(defn- close!
  [session]
  (when (compare-and-set! (:closed? session) false true)
    (let [^ReentrantLock lock (:lock session)
          ^DatagramSocket socket (:socket session)
          send-close! (fn [^DatagramSocket s]
                        (let [data (close-packet session)]
                          (.send s (DatagramPacket. data (alength data)
                                                    ^InetAddress (:address session)
                                                    (int (:port session))))))]
      (if (.tryLock lock close-lock-ms TimeUnit/MILLISECONDS)
        (try
          (try
            (send-close! socket)
            (finally
              (.close socket)))
          (finally
            (.unlock lock)))
        (do
          (.close socket)
          (with-open [s (DatagramSocket.)]
            (send-close! s)))))
    nil))

(defn- describe
  [config]
  (let [{:keys [host port]} (merge defaults config)]
    (str host ":" port)))

(def driver
  "The built-in :lsps output driver."
  {:id :lsps
   :name "LSPS point stream (UDP)"
   :short-name "LSPS"
   :transport :network
   :fields fields
   :capabilities {:scan-rate stream/scan-rate-capabilities
                  :max-points-per-frame MAX_POINTS}
   :open open
   :send-frame! send-frame!
   :close! close!
   :describe describe})
