(ns laser-show.idn.driver
  "The built-in :idn output driver (plans/2026-11-19-output-drivers/01@639000ae §1):
   IDN-Stream over UDP, wrapped in IDN-Hello. It only handles the wire; the
   streaming engine (backend/streaming_engine.clj) paces the frames, keeps
   the stats and blanks on errors.

   Supports configurable output formats:
   - 8-bit or 16-bit color (RGB)
   - 8-bit or 16-bit position (XY)

   Supports optional application-layer frame fragmentation (Stream §2.1 and
   §6), off by default: §6.2 prefers fragmentation by the transport (IP).

   A session (what :open returns) holds one stream's socket, packet buffer,
   sequence counter, config timer and resolved address. Each engine opens its
   own, so engines streaming to services of one device never interleave
   their sequence numbers."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.timing :as timing]
            [laser-show.dev-config :as dev-config]
            [laser-show.idn.fragmentation :as fragmentation]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream])
  (:import [java.net DatagramSocket InetAddress]))

(def ^:const DEFAULT_CHANNEL_ID 0)

;; IDN-Stream §2.2: on unreliable links the configuration SHALL be present every 200 or 250 ms
(def ^:const CONFIG_RESEND_INTERVAL_MS 200)

(def ^:const DEFAULT_TARGET_MTU 1400)

(defn- open
  [{:keys [host port channel-id service-id output-config target-mtu fragmentation-enabled?]}
   {:keys [id scan-rate fps]}]
  (let [max-samples {true (stream/max-points-per-message output-config true)
                     false (stream/max-points-per-message output-config false)}
        packet-buffer (stream/create-packet-buffer)
        socket (hello/create-udp-socket)]
    {:id id
     :target-host host
     :target-port port
     :channel-id channel-id
     :service-id service-id
     :output-config output-config
     :fps fps
     :frame-interval-us (stream/frame-duration-us fps)
     :scan-rate scan-rate
     :max-samples max-samples
     :target-mtu target-mtu
     :fragmentation-enabled? (boolean fragmentation-enabled?)
     :packet-buffer packet-buffer
     :socket socket
     :target-address (atom nil)
     :last-address (atom nil)
     :start-ns (timing/nanotime)
     :last-config-ns (atom nil)
     :last-send-ns (atom nil)
     :sequence-counter (atom 0)}))

(defn- describe
  [{:keys [host port service-id channel-id output-config fragmentation-enabled?]}]
  (format "%s:%d service %d channel %d (%s, fragmentation=%s)"
          host port service-id channel-id
          (output-config/config-name output-config)
          (if fragmentation-enabled? "enabled" "disabled")))

(defn- current-timestamp-us
  ^long [session ^long now-ns]
  (timing/nanos->micros (- now-ns (long (:start-ns session)))))

(defn config-due?
  "Whether a frame sent at now-ns carries the configuration (Stream §2.2):
   the session's first, and then each one by which the time since the last
   configuration, plus the longer of one frame interval and the gap since
   the frame before (last-send-ns), reaches CONFIG_RESEND_INTERVAL_MS, so
   the frame after it can't come too late while frames keep their pace.
   last-config-ns and last-send-ns are nil before the first."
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
     (if (:fragmentation-enabled? session)
       n
       (min n (long (get (:max-samples session) (boolean include-config?)))))
     (:scan-rate session)
     (:frame-interval-us session))))

(defn- create-idn-stream-packets
  [session frame include-config? timestamp-us duration-us]
  (let [buf (:packet-buffer session)
        channel-id (:channel-id session)
        service-id (:service-id session)
        output-cfg (:output-config session)
        target-mtu (:target-mtu session)
        fragmentation-enabled? (:fragmentation-enabled? session)]
    
    (if (and fragmentation-enabled?
             (fragmentation/needs-fragmentation? frame output-cfg :target-mtu target-mtu))
      (fragmentation/frame->fragmented-packets
       buf frame channel-id timestamp-us duration-us
       :output-config output-cfg
       :service-id service-id
       :include-config? include-config?
       :target-mtu target-mtu)
      [(if include-config?
         (stream/frame->packet-with-config buf frame channel-id timestamp-us duration-us
                                           :service-id service-id
                                           :output-config output-cfg)
         (stream/frame->packet buf frame channel-id timestamp-us duration-us
                               :output-config output-cfg))])))

(defn- get-next-sequence!
  [session]
  (swap! (:sequence-counter session) #(bit-and (inc %) 0xFFFF)))

(defn- target-address!
  ^InetAddress [session]
  (or @(:target-address session)
      (let [address (InetAddress/getByName (:target-host session))]
        (reset! (:last-address session) address)
        (reset! (:target-address session) address))))

(def ^:private stream-log-counter (atom 0))
(def ^:const STREAM_LOG_INTERVAL 300)

(defn- send-frame!
  [session frame]
  (let [{:keys [target-host target-port socket service-id channel-id]} session
        now-ns (timing/nanotime)
        include-config? (config-due? @(:last-config-ns session) @(:last-send-ns session) now-ns
                                     (:frame-interval-us session))
        duration-us (wire-duration-us session frame include-config?)
        idn-packets (create-idn-stream-packets session frame include-config?
                                               (current-timestamp-us session now-ns) duration-us)
        packet-count (count idn-packets)
        log-count (swap! stream-log-counter inc)]
    
    (doseq [idn-packet idn-packets]
      (let [seq-num (get-next-sequence! session)
            hello-packet (hello/wrap-channel-message idn-packet {:sequence seq-num})]
        
        (when (and (dev-config/idn-stream-logging?)
                   (zero? (mod log-count STREAM_LOG_INTERVAL)))
          (log/debug (format "Streaming [%s:%d svc=%d ch=%d]: frame-points=%d, packets=%d, packet-size=%d, seq=%d"
                             target-host target-port service-id channel-id
                             (count frame) packet-count (alength hello-packet) seq-num)))
        
        (hello/send-packet-to socket hello-packet (target-address! session) target-port)))
    (reset! (:last-send-ns session) now-ns)
    (when include-config?
      (reset! (:last-config-ns session) now-ns))
    {:transfers packet-count :duration-us duration-us}))

(defn- on-error
  [session _throwable]
  (reset! (:target-address session) nil))

(defn- send-close-pair!
  [session socket]
  (if-let [address (or @(:target-address session) @(:last-address session))]
    (try
      (let [timestamp-us (current-timestamp-us session (timing/nanotime))
            close-packet (stream/close-channel-packet (:channel-id session) timestamp-us)
            hello-packet (hello/wrap-channel-message close-packet
                                                     {:sequence (get-next-sequence! session)})
            rt-close-packet (hello/create-packet-header hello/CMD_RT_CLOSE 0
                                                        (get-next-sequence! session))]
        (hello/send-packet-to socket hello-packet address (:target-port session))
        (hello/send-packet-to socket rt-close-packet address (:target-port session)))
      (catch Exception e
        (log/error "Error sending close packet:" (.getMessage e))))
    (log/debug "No close pair for" (:id session) "- its host was never resolved")))

(defn- close!
  [session]
  (let [socket (:socket session)]
    (send-close-pair! session socket)
    (.close ^DatagramSocket socket)))

(def driver
  "The :idn driver map (01 §1). Each function calls through its var, so a
   reload of this namespace reaches engines that are already open."
  {:id :idn
   :name "IDN (ILDA Digital Network)"
   :short-name "IDN"
   :api 1
   :transport :network
   :fields [{:key :host :label "Host" :type :host :required? true}
            {:key :port :label "Port" :type :int :min 1 :max 65535 :default stream/IDN_PORT}
            {:key :service-id :label "Service" :type :int :min 0 :max 255 :default 0}]
   :capabilities {:scan-rate {:min stream/MIN_SCAN_RATE
                              :max stream/MAX_SCAN_RATE
                              :default stream/DEFAULT_SCAN_RATE}
                  :max-points-per-frame nil}
   :open (fn [config ctx] (open config ctx))
   :send-frame! (fn [session frame] (send-frame! session frame))
   :close! (fn [session] (close! session))
   :on-error (fn [session throwable] (on-error session throwable))
   :describe (fn [config] (describe config))})
