(ns laser-show.output.lsps
  "LSPS v1, the Laser Show Point Stream: our own
   UDP point protocol for bridges, and the built-in :lsps driver that speaks
   it, the reference driver for add-on authors. Each frame goes out as
   big-endian datagrams with a 24-byte header, then one CLOSE packet; with
   :listen-replies? on, the bridge's replies feed buffer-state. The registry registers driver when it loads."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.timing :as timing]
            [laser-show.common.util :as u]
            [laser-show.common.worker :as worker]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.stream :as stream]
            [laser-show.output.fields :as fields]
            [laser-show.output.loopback :as loopback]
            [laser-show.output.sample-format :as sf])
  (:import [java.net DatagramPacket DatagramSocket InetAddress SocketException UnknownHostException]
           [java.nio ByteBuffer]
           [java.util.concurrent TimeUnit]
           [java.util.concurrent.locks ReentrantLock]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const VERSION 1)
(def ^:const HEADER_BYTES 24)
(def ^:const REPLY_BYTES 24)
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

(def ^:const REPLY_STALE_MS
  "A reply older than this leaves the queue unknown."
  1000)

(def ^:private ^:const REPLY_RETRY_MS 50)

(def ^:private magic (.getBytes "LSPS" "US-ASCII"))

(def ^:private reply-magic (vec (.getBytes "LSPR" "US-ASCII")))

(def ^:private ^:const sent-kept 64)

(def ^:private reply-join-ms 100)

(def point-layout
  "The points' sample layout (laser-show.output.sample-format)."
  {:byte-order :big :fields [[:x :s16] [:y :s16] [:r :u16] [:g :u16] [:b :u16]]})

(def ^:private compiled-layout (sf/compile-layout point-layout))

(def ^:private close-lock-ms
  100)

(def fields
  "The settings a projector with this driver has."
  [{:key :host :label "Host" :type :host :required? true :summary? true
    :hint "The computer the bridge runs on, e.g. 127.0.0.1"}
   (assoc fields/port :default DEFAULT_PORT :summary? true)
   {:key :max-packet-bytes :label "Max packet size (bytes)" :type :int
    :min MIN_PACKET_BYTES :max MAX_PACKET_BYTES :default DEFAULT_MAX_PACKET_BYTES
    :hint "The largest datagram sent. 1400 fits a normal network without fragmenting"}
   {:key :listen-replies? :label "Read bridge replies" :type :boolean :default false
    :hint "The bridge says how full its queue is, so the app keeps it filled"}])

(def ^:private defaults
  {:port DEFAULT_PORT :max-packet-bytes DEFAULT_MAX_PACKET_BYTES :listen-replies? false})

(defn- put-header!
  [^ByteBuffer buf flags sq frame-no total index n duration-us present-in-us]
  (doto buf
    (.put ^bytes magic)
    (.put (unchecked-byte VERSION))
    (.put (unchecked-byte flags))
    (.putShort (unchecked-short sq))
    (.putShort (unchecked-short frame-no))
    (.putShort (unchecked-short total))
    (.putShort (unchecked-short index))
    (.putShort (unchecked-short n))
    (.putInt (unchecked-int duration-us))
    (.putInt (unchecked-int present-in-us))))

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
    (when-not (boolean? (:listen-replies? config))
      (throw (ex-info (str "LSPS :listen-replies? must be true or false, not " (pr-str (:listen-replies? config)))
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

(defn- u32 ^long [^ByteBuffer b ^long at] (bit-and (.getInt b (int at)) 0xFFFFFFFF))

(defn- read-reply
  [^bytes data ^long n]
  (let [b (ByteBuffer/wrap data 0 n)]
    (when (and (= REPLY_BYTES n)
               (= reply-magic (mapv #(aget data (int %)) (range 4)))
               (= VERSION (aget data 4)))
      {:queued-points (u32 b 8)
       :capacity-points (u32 b 12)
       :scan-rate (u32 b 16)
       :frame (bit-and (u32 b 20) 0xFFFF)})))

(defn- reply-loop
  [^DatagramSocket socket ^InetAddress address reply]
  (let [room (inc REPLY_BYTES)
        data (byte-array room)
        packet (DatagramPacket. data room)
        warned? (volatile! false)]
    (loop []
      (when-not (.isClosed socket)
        (try
          (.setLength packet room)
          (.receive socket packet)
          (when (= address (.getAddress packet))
            (when-let [r (read-reply data (.getLength packet))]
              (reset! reply (assoc r :at-ns (System/nanoTime)))))
          (catch SocketException e
            (when-not (.isClosed socket)
              (when-not @warned?
                (vreset! warned? true)
                (log/warn e "LSPS reply reader: socket error, retrying"))
              (timing/park-until (+ (System/nanoTime) (timing/ms->nanos REPLY_RETRY_MS))
                                 #(not (.isClosed socket)))))
          (catch Throwable t
            (log/warn t "LSPS reply reader failed to read a reply")))
        (recur)))))

(defn- start-reply-thread
  ^Thread [^DatagramSocket socket address host port reply]
  (doto (worker/daemon-thread (str "lsps-replies-" host ":" port)
                              #(reply-loop socket address reply))
    (.start)))

(defn- open
  [config ctx]
  (let [{:keys [host port max-packet-bytes listen-replies?]} (check-config config)
        address (resolve-host host)
        socket (DatagramSocket.)]
    (try
      (when (< (.getSendBufferSize socket) (long max-packet-bytes))
        (.setSendBufferSize socket max-packet-bytes))
      (let [buf (ByteBuffer/allocate max-packet-bytes)
            reply (atom nil)]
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
         :closed? (atom false)
         :reply reply
         :sent (atom [])
         :reply-thread (when listen-replies?
                         (start-reply-thread socket address host port reply))})
      (catch Throwable t
        (.close socket)
        (throw t)))))

(defn- present-in-us
  ^long [{:keys [point-budget present-at-ns]}]
  (if (and point-budget present-at-ns)
    (min 0xFFFFFFFF (max 0 (quot (- (long present-at-ns) (System/nanoTime)) 1000)))
    0))

(defn- record-sent! [session frame-no n]
  (swap! (:sent session) #(u/last-n (conj % [frame-no n]) sent-kept)))

(defn- send-frame!
  [session frame ctx]
  (let [^ReentrantLock lock (:lock session)
        ^ByteBuffer buf (:buffer session)
        frame (frame-rules/cut-frame frame MAX_POINTS)
        total (count frame)
        duration-us (if (zero? total)
                      (long (:frame-interval-us session))
                      (stream/draw-duration-us total (:scan-rate session)))
        per-packet (long (:points-per-packet session))
        frame-no (next-frame! session)
        present-us (if (zero? total) 0 (present-in-us ctx))]
    (record-sent! session frame-no total)
    (.lock lock)
    (try
      (if (zero? total)
        (do (.clear buf)
            (put-header! buf FLAG_LAST (next-sequence! session) frame-no 0 0 0 duration-us 0)
            (send-buffer! session buf)
            {:transfers 1 :duration-us duration-us})
        (loop [index 0
               transfers 0]
          (if (< index total)
            (let [n (min per-packet (- total index))
                  end (+ index n)]
              (.clear buf)
              (put-header! buf (if (= end total) FLAG_LAST 0) (next-sequence! session)
                           frame-no total index n duration-us present-us)
              (sf/encode-points! compiled-layout buf frame index end)
              (send-buffer! session buf)
              (recur end (inc transfers)))
            {:transfers transfers :duration-us duration-us})))
      (finally
        (.unlock lock)))))

(defn- close-packet ^bytes [session]
  (let [buf (ByteBuffer/allocate HEADER_BYTES)]
    (put-header! buf FLAG_CLOSE (next-sequence! session) 0 0 0 0 0 0)
    (.array buf)))

(defn- close-socket!
  [session]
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
          (send-close! s))))
    (when-let [^Thread t (:reply-thread session)]
      (.join t (long reply-join-ms)))))

(defn- close!
  [session]
  (when (compare-and-set! (:closed? session) false true)
    (try
      (close-socket! session)
      (finally
        (loopback/close-sink! session)))
    nil))

(defn- sent-after
  [sent echo]
  (let [later (drop-while #(not= echo (first %)) sent)]
    (when (seq later)
      (reduce + 0 (map second (rest later))))))

(defn- fresh-reply
  [session now-ns]
  (let [{:keys [scan-rate at-ns] :as reply} @(:reply session)]
    (when (and at-ns (pos? (long scan-rate))
               (< (- (long now-ns) (long at-ns)) (* REPLY_STALE_MS 1000000)))
      reply)))

(defn buffer-state
  "The bridge's queue from its latest reply as a :buffer-state map,
   drained since, plus frames sent after the echoed one; nil without a reply
   newer than REPLY_STALE_MS whose echoed frame was recently sent."
  [session now-ns]
  (when-let [{:keys [queued-points capacity-points scan-rate frame at-ns]} (fresh-reply session now-ns)]
    (when-let [after (sent-after @(:sent session) frame)]
      (let [drained (quot (* (max 0 (- (long now-ns) (long at-ns))) (long scan-rate)) 1000000000)
            queued (+ (long queued-points) (long after))]
        {:queued-points (min (long capacity-points) (max 0 (- queued drained)))
         :capacity-points capacity-points
         :scan-rate scan-rate
         :measured? true}))))

(defn session-info
  "`{:scan-rate n}` from the bridge's latest reply, or nil when none is newer
   than REPLY_STALE_MS."
  [session]
  (when-let [{:keys [scan-rate]} (fresh-reply session (System/nanoTime))]
    {:scan-rate scan-rate}))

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
   :open-dry (fn [config ctx] (loopback/open-dry open config ctx))
   :send-frame! send-frame!
   :close! close!
   :buffer-state buffer-state
   :session-info session-info
   :describe describe})
