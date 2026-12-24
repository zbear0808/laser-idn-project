(ns laser-show.idn.driver
  "The built-in :idn output driver: IDN-Stream over UDP in IDN-Hello, at 8 or 16
   bits. It only handles the wire; the streaming engine paces, keeps stats and
   blanks. Each engine has its own session, so engines on one device's services
   never interleave sequence numbers. A host is looked up at :open and after an
   error, and refused when more than one unit can take its packets (idn.host)."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.common.timing :as timing]
            [laser-show.dev-config :as dev-config]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.host :as idn-host]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.output.fields :as fields]
            [laser-show.output.networks :as networks])
  (:import [java.net BindException DatagramPacket DatagramSocket InetAddress]
           [java.nio ByteBuffer]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

(def ^:const DEFAULT_CHANNEL_ID 0)

;; IDN-Stream §2.2: on unreliable links the configuration SHALL be present every 200 or 250 ms
(def ^:const CONFIG_RESEND_INTERVAL_MS 200)

(defn- describe
  [{:keys [host port service-id channel-id output-config]}]
  (format "%s:%d service %d channel %d (%s)"
          host port service-id channel-id
          (output-config/config-name output-config)))

(defn- current-timestamp-us
  ^long [session ^long now-ns]
  (timing/nanos->micros (- now-ns (long (:start-ns session)))))

(defn config-due?
  "Whether a frame sent at now-ns carries the configuration (Stream §2.2):
   the session's first, then each by which the time since the last one, plus
   the longer of a frame interval and the last gap, reaches CONFIG_RESEND_INTERVAL_MS."
  [last-config-ns last-send-ns ^long now-ns ^long frame-interval-us]
  (or (nil? last-config-ns)
      (>= (+ (- now-ns (long last-config-ns))
             (max (* 1000 frame-interval-us)
                  (if last-send-ns (- now-ns (long last-send-ns)) 0)))
          (timing/ms->nanos CONFIG_RESEND_INTERVAL_MS))))

(defn- wire-duration-us
  ^long [session frame include-config?]
  (let [n (count frame)]
    (stream/frame-scan-duration-us
     (min n (stream/max-samples (:encoder session) include-config?))
     (:scan-rate session)
     (:frame-interval-us session))))

(defn- get-next-sequence!
  [session]
  (swap! (:sequence-counter session) #(bit-and (inc (long %)) 0xFFFF)))

(defn- resolve-host
  ^InetAddress [host]
  (InetAddress/getByName host))

(def ^:const RECHECK_MS
  "While the OS refuses an accepted address's packets, it is checked against
   the network interfaces again at most this often."
  1000)

(defn- check-address!
  [session address]
  (when-not (= address (:address @(:accepted session)))
    (when-let [kind (idn-host/refusal address (networks/interfaces))]
      (throw (ex-info (idn-host/refusal-message (:target-host session) address kind) {:reopen? true})))
    (reset! (:accepted session) {:address address :at-ns (timing/nanotime)})))

(defn- target-address!
  ^InetAddress [session]
  (or @(:target-address session)
      (let [address (resolve-host (:target-host session))]
        (check-address! session address)
        (reset! (:target-address session) address))))

(defn- new-session
  [{:keys [host port channel-id service-id output-config]}
   {:keys [id scan-rate fps]}
   socket]
  (let [packet-buffer (stream/create-packet-buffer hello/HEADER_SIZE)]
    {:id id
     :target-host host
     :target-port port
     :channel-id channel-id
     :service-id service-id
     :output-config output-config
     :fps fps
     :frame-interval-us (stream/frame-duration-us fps)
     :scan-rate scan-rate
     :encoder (stream/encoder output-config channel-id service-id stream/SERVICE_MODE_GRAPHIC_DISCRETE)
     :packet-buffer packet-buffer
     :packet (DatagramPacket. (.array ^ByteBuffer packet-buffer) 0 0)
     :socket socket
     :target-address (atom nil)
     :accepted (atom nil)
     :last-address (atom nil)
     :start-ns (timing/nanotime)
     :last-config-ns (atom nil)
     :last-send-ns (atom nil)
     :sequence-counter (atom 0)}))

(defn- open
  [config ctx]
  (let [socket (hello/create-udp-socket)]
    (try
      (.setBroadcast socket false)
      (doto (new-session config ctx socket)
        (target-address!))
      (catch Throwable t
        (.close socket)
        (throw t)))))

(def ^:private stream-log-counter (atom 0))
(def ^:const STREAM_LOG_INTERVAL 300)

(defn- log-send!
  [session frame length seq-num]
  (when (zero? (rem (long (swap! stream-log-counter inc)) STREAM_LOG_INTERVAL))
    (log/debug (format "Streaming [%s:%d svc=%d ch=%d]: frame-points=%d, packets=1, packet-size=%d, seq=%d"
                       (:target-host session) (:target-port session) (:service-id session)
                       (:channel-id session) (count frame) length seq-num))))

(defn- send-frame!
  [session frame]
  (let [^ByteBuffer buf (:packet-buffer session)
        ^DatagramPacket packet (:packet session)
        now-ns (timing/nanotime)
        include-config? (config-due? @(:last-config-ns session) @(:last-send-ns session) now-ns
                                     (:frame-interval-us session))
        duration-us (wire-duration-us session frame include-config?)]
    (stream/write-message! buf (:encoder session) frame hello/HEADER_SIZE
                           (current-timestamp-us session now-ns) duration-us include-config? false false)
    (let [address (target-address! session)
          seq-num (get-next-sequence! session)
          length (.position buf)]
      (reset! (:last-address session) address)
      (hello/put-packet-header! buf hello/CMD_RT_CHANNEL_MESSAGE 0 seq-num)
      (.setLength packet length)
      (when (dev-config/idn-stream-logging?)
        (log-send! session frame length seq-num))
      (hello/send-packet-to (:socket session) packet address (:target-port session)))
    (reset! (:last-send-ns session) now-ns)
    (when include-config?
      (reset! (:last-config-ns session) now-ns))
    {:transfers 1 :duration-us duration-us}))

(defn- os-refused?
  [^Throwable e]
  (or (instance? BindException e)
      (str/includes? (str/lower-case (str (.getMessage e))) "permission denied")))

(defn- recheck-due?
  [session]
  (when-let [{:keys [at-ns]} @(:accepted session)]
    (<= (timing/ms->nanos RECHECK_MS) (- (timing/nanotime) (long at-ns)))))

(defn- on-error
  [session throwable]
  (reset! (:target-address session) nil)
  (when (and (os-refused? throwable) (recheck-due? session))
    (reset! (:accepted session) nil)))

(defn- datagram
  ^DatagramPacket [^bytes data]
  (DatagramPacket. data (alength data)))

(defn- send-close-pair!
  [session socket]
  (if-let [address @(:last-address session)]
    (try
      (let [timestamp-us (current-timestamp-us session (timing/nanotime))
            close-packet (stream/close-channel-packet (:channel-id session) timestamp-us)
            hello-packet (hello/wrap-channel-message close-packet
                                                     {:sequence (get-next-sequence! session)})
            rt-close-packet (hello/create-packet-header hello/CMD_RT_CLOSE 0
                                                        (get-next-sequence! session))]
        (hello/send-packet-to socket (datagram hello-packet) address (:target-port session))
        (hello/send-packet-to socket (datagram rt-close-packet) address (:target-port session)))
      (catch Exception e
        (log/error "Error sending close packet:" (.getMessage e))))
    (log/debug "No close pair for" (:id session) "- it never sent a frame")))

(defn- close!
  [session]
  (let [socket (:socket session)]
    (send-close-pair! session socket)
    (.close ^DatagramSocket socket)))

(def driver
  "The :idn driver map. Each function calls through its var, so a
   reload of this namespace reaches engines that are already open."
  {:id :idn
   :name "IDN (ILDA Digital Network)"
   :short-name "IDN"
   :transport :network
   :fields [{:key :host :label "Host" :type :host :required? true}
            (assoc fields/port :default stream/IDN_PORT)
            {:key :service-id :label "Service" :type :int :min 0 :max 255 :default 0}]
   :capabilities {:scan-rate stream/scan-rate-capabilities
                  :max-points-per-frame nil}
   :open (fn [config ctx] (open config ctx))
   :send-frame! (fn [session frame _ctx] (send-frame! session frame))
   :close! (fn [session] (close! session))
   :on-error (fn [session throwable] (on-error session throwable))
   :describe (fn [config] (describe config))})
