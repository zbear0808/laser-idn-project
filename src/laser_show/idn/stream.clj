(ns laser-show.idn.stream
  "IDN-Stream packets (ILDA Digital Network Stream Specification rev 002,
   July 2025: https://www.ilda.com/resources/StandardsDocs/ILDA-IDN-Stream-rev002.pdf)
   from frames of normalized points, at 8 or 16 bits for colour and XY."
  (:require [clojure.tools.logging :as log]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.types :as t]
            [laser-show.idn.output-config :as output-config])
  (:import [clojure.lang IFn Indexed]
           [java.nio ByteBuffer ByteOrder]))

(def ^:const IDN_PORT
  "The UDP port IDN-Hello and IDN-Stream use."
  7255)

;; IDN-Stream §2.1: chunk types
(def ^:const CHUNK_TYPE_VOID 0x00)
(def ^:const CHUNK_TYPE_FRAME_SAMPLES 0x02)

;; IDN-Stream §2.2: service modes
(def ^:const SERVICE_MODE_VOID 0x00)
(def ^:const SERVICE_MODE_GRAPHIC_DISCRETE 0x02)

;; IDN-Stream §3.4: configuration tags
(def ^:const TAG_VOID 0x0000)
(def ^:const TAG_NOP 0x4000)
(def ^:const TAG_PRECISION 0x4010)
(def ^:const TAG_X 0x4200)
(def ^:const TAG_Y 0x4210)

;; IDN-Stream §3.4.8: a colour tag is 0x5www, www the wavelength in nm in 10 bits
(defn- color-tag
  [wavelength-nm]
  (bit-or 0x5000 (bit-and wavelength-nm 0x3FF)))

;; IDN-Stream §3.4.10: the ISP-DB25 wavelengths, in nm
(def ^:const TAG_COLOR_RED (color-tag 638))
(def ^:const TAG_COLOR_GREEN (color-tag 532))
(def ^:const TAG_COLOR_BLUE (color-tag 460))

;; IDN-Stream §2.2: channel configuration flags
(def ^:const CFL_ROUTING 0x01)
(def ^:const CFL_CLOSE 0x02)

;; IDN-Stream §2.2: service ID 0 connects to the default service
(def ^:const DEFAULT_SERVICE_ID 0)

;; IDN-Stream §2.1: Total Size SHALL be 0x0008 to 0xFF00
(def ^:const MAX_MESSAGE_SIZE 0xFF00)

(def tags-16bit-xy-8bit-color
  "Standard ISP-DB25: 16-bit XY, 8-bit RGB (8 bytes per sample with NOP padding)"
  [TAG_X TAG_PRECISION
   TAG_Y TAG_PRECISION
   TAG_COLOR_RED
   TAG_COLOR_GREEN
   TAG_COLOR_BLUE
   TAG_NOP])

(def tags-16bit-xy-16bit-color
  "High precision: 16-bit XY, 16-bit RGB"
  [TAG_X TAG_PRECISION
   TAG_Y TAG_PRECISION
   TAG_COLOR_RED TAG_PRECISION
   TAG_COLOR_GREEN TAG_PRECISION
   TAG_COLOR_BLUE TAG_PRECISION])

(def tags-8bit-xy-8bit-color
  "Compact: 8-bit XY, 8-bit RGB (6 bytes per sample with NOP padding)"
  [TAG_X
   TAG_Y
   TAG_COLOR_RED
   TAG_COLOR_GREEN
   TAG_COLOR_BLUE
   TAG_NOP])

(def tags-8bit-xy-16bit-color
  "High color: 8-bit XY, 16-bit RGB (8 bytes per sample, even tag count)"
  [TAG_X
   TAG_Y
   TAG_COLOR_RED TAG_PRECISION
   TAG_COLOR_GREEN TAG_PRECISION
   TAG_COLOR_BLUE TAG_PRECISION])

(defn get-tags-for-config
  "Get appropriate tag configuration for output config."
  [{:keys [color-bit-depth xy-bit-depth]}]
  (case [xy-bit-depth color-bit-depth]
    [16 8]  tags-16bit-xy-8bit-color
    [16 16] tags-16bit-xy-16bit-color
    [8 8]   tags-8bit-xy-8bit-color
    [8 16]  tags-8bit-xy-16bit-color
    tags-16bit-xy-8bit-color))

(defn calculate-scwc
  "[scwc padded-tags]: tags padded with TAG_VOID to an even count, so the
   tag array is 32-bit aligned (IDN-Stream §3.4.2), and its length in
   32-bit words."
  [tags]
  (let [tag-count (count tags)
        padded-tags (if (odd? tag-count)
                      (conj (vec tags) TAG_VOID)
                      (vec tags))
        scwc (quot (count padded-tags) 2)]
    [scwc padded-tags]))

(def channel-message-header-size
  "Size of channel message header (without configuration)"
  8)

(def channel-config-header-size
  "Size of channel configuration header"
  4)

(defn- service-config-size
  [tags]
  (* 2 (count tags)))

(def frame-chunk-header-size
  "Size of frame samples data chunk header"
  4)

(defn packet-size-with-config
  "Calculate total IDN message size with channel configuration"
  [point-count tags output-config]
  (let [bytes-per-pt (output-config/bytes-per-sample output-config)]
    (+ channel-message-header-size
       channel-config-header-size
       (service-config-size tags)
       frame-chunk-header-size
       (* bytes-per-pt point-count))))

(defn packet-size-without-config
  "Calculate total IDN message size without channel configuration"
  [point-count output-config]
  (let [bytes-per-pt (output-config/bytes-per-sample output-config)]
    (+ channel-message-header-size
       frame-chunk-header-size
       (* bytes-per-pt point-count))))

(def ^:const MAX_PACKET_SIZE
  "Maximum IDN message size for buffer pre-allocation (spec limit 0xFF00)."
  MAX_MESSAGE_SIZE)

(defn max-points-per-message
  "Maximum number of samples that fit in one IDN message of at most
   MAX_MESSAGE_SIZE bytes for the given output config."
  [output-config include-config?]
  (let [bytes-per-pt (output-config/bytes-per-sample output-config)
        [_ padded-tags] (calculate-scwc (get-tags-for-config output-config))
        overhead (if include-config?
                   (packet-size-with-config 0 padded-tags output-config)
                   (packet-size-without-config 0 output-config))]
    (quot (- MAX_MESSAGE_SIZE overhead) bytes-per-pt)))

(defn create-packet-buffer
  "Create a pre-allocated ByteBuffer for packet generation, sized for the
   largest message the spec allows plus headroom bytes ahead of it (0
   without). Each streaming engine should have its own buffer."
  ([]
   (create-packet-buffer 0))
  ([headroom]
   (doto (ByteBuffer/allocate (+ MAX_PACKET_SIZE (long headroom)))
     (.order ByteOrder/BIG_ENDIAN))))

(defn- write-channel-message-header!
  [^ByteBuffer buf total-size channel-id chunk-type timestamp has-config?]
  (let [channel-msg-bit 0x80
        cclf-bit (if has-config? 0x40 0x00)
        cnl-byte (bit-or channel-msg-bit cclf-bit (bit-and channel-id 0x3F))]
    (.putShort buf (unchecked-short total-size))
    (.put buf (unchecked-byte cnl-byte))
    (.put buf (unchecked-byte chunk-type))
    ;; IDN-Stream §2.1: the timestamp is 32-bit unsigned
    (.putInt buf (unchecked-int (bit-and timestamp 0xFFFFFFFF)))))

(defn- write-channel-config-header!
  [^ByteBuffer buf scwc flags service-id service-mode]
  (.put buf (unchecked-byte scwc))
  (.put buf (unchecked-byte flags))
  (.put buf (unchecked-byte service-id))
  (.put buf (unchecked-byte service-mode)))

(defn- write-service-config-tags!
  [^ByteBuffer buf tags]
  (doseq [tag tags]
    (.putShort buf (short tag))))

(defn- write-frame-chunk-header!
  [^ByteBuffer buf flags duration-us]
  (.put buf (unchecked-byte flags))
  (.put buf (unchecked-byte (bit-and (bit-shift-right duration-us 16) 0xFF)))
  (.put buf (unchecked-byte (bit-and (bit-shift-right duration-us 8) 0xFF)))
  (.put buf (unchecked-byte (bit-and duration-us 0xFF))))

(defn- indexed
  ^Indexed [point]
  (if (instance? Indexed point)
    point
    (let [^IFn f point]
      [(f t/X) (f t/Y) (f t/R) (f t/G) (f t/B)])))

(defn- write-xy16-c8
  [^ByteBuffer buf point]
  (let [p (indexed point)]
    (.putShort buf (unchecked-short (output-config/xy->16 (double (.nth p t/X)))))
    (.putShort buf (unchecked-short (output-config/xy->16 (double (.nth p t/Y)))))
    (.put buf (unchecked-byte (output-config/color->8 (double (.nth p t/R)))))
    (.put buf (unchecked-byte (output-config/color->8 (double (.nth p t/G)))))
    (.put buf (unchecked-byte (output-config/color->8 (double (.nth p t/B)))))
    (.put buf (byte 0))))

(defn- write-xy16-c16
  [^ByteBuffer buf point]
  (let [p (indexed point)]
    (.putShort buf (unchecked-short (output-config/xy->16 (double (.nth p t/X)))))
    (.putShort buf (unchecked-short (output-config/xy->16 (double (.nth p t/Y)))))
    (.putShort buf (unchecked-short (output-config/color->16 (double (.nth p t/R)))))
    (.putShort buf (unchecked-short (output-config/color->16 (double (.nth p t/G)))))
    (.putShort buf (unchecked-short (output-config/color->16 (double (.nth p t/B)))))))

(defn- write-xy8-c8
  [^ByteBuffer buf point]
  (let [p (indexed point)]
    (.put buf (unchecked-byte (output-config/xy->8 (double (.nth p t/X)))))
    (.put buf (unchecked-byte (output-config/xy->8 (double (.nth p t/Y)))))
    (.put buf (unchecked-byte (output-config/color->8 (double (.nth p t/R)))))
    (.put buf (unchecked-byte (output-config/color->8 (double (.nth p t/G)))))
    (.put buf (unchecked-byte (output-config/color->8 (double (.nth p t/B)))))
    (.put buf (byte 0))))

(defn- write-xy8-c16
  [^ByteBuffer buf point]
  (let [p (indexed point)]
    (.put buf (unchecked-byte (output-config/xy->8 (double (.nth p t/X)))))
    (.put buf (unchecked-byte (output-config/xy->8 (double (.nth p t/Y)))))
    (.putShort buf (unchecked-short (output-config/color->16 (double (.nth p t/R)))))
    (.putShort buf (unchecked-short (output-config/color->16 (double (.nth p t/G)))))
    (.putShort buf (unchecked-short (output-config/color->16 (double (.nth p t/B)))))))

(defn point-writer
  "The fn [buf point] -> buf that puts one point's sample for output-config,
   padded to bytes-per-sample: 16 bits for a depth of 16, 8 for any other."
  [{:keys [color-bit-depth xy-bit-depth]}]
  (if (= xy-bit-depth output-config/BIT_DEPTH_16)
    (if (= color-bit-depth output-config/BIT_DEPTH_16) write-xy16-c16 write-xy16-c8)
    (if (= color-bit-depth output-config/BIT_DEPTH_16) write-xy8-c16 write-xy8-c8)))

(defrecord Encoder
  [write-point
   ^long bytes-per-sample
   padded-tags
   ^long scwc
   ^long configured-overhead
   ^long plain-overhead
   ^long max-configured
   ^long max-plain
   channel-id
   service-id
   service-mode])

(defn encoder
  "How a session's messages are laid out, worked out once: output-config's
   point writer, sample size, padded tags and limits, and the channel-id
   (0-63), service-id and service-mode each message names."
  [output-config channel-id service-id service-mode]
  (let [[scwc padded-tags] (calculate-scwc (get-tags-for-config output-config))]
    (->Encoder (point-writer output-config)
               (output-config/bytes-per-sample output-config)
               padded-tags
               scwc
               (packet-size-with-config 0 padded-tags output-config)
               (packet-size-without-config 0 output-config)
               (max-points-per-message output-config true)
               (max-points-per-message output-config false)
               channel-id
               service-id
               service-mode)))

(defn max-samples
  "How many samples one of enc's messages holds, with or without the
   channel configuration."
  ^long [^Encoder enc include-config?]
  (if include-config? (.-max-configured enc) (.-max-plain enc)))

(def ^:private last-truncation-warn-ms (atom 0))

(defn- limit-points
  [frame ^long max-points]
  (let [point-count (count frame)]
    (if (<= point-count max-points)
      frame
      (let [now (System/currentTimeMillis)
            last-ms @last-truncation-warn-ms]
        (when (and (>= (- now last-ms) 5000)
                   (compare-and-set! last-truncation-warn-ms last-ms now))
          (log/warn "Frame exceeds IDN message size limit (0xFF00). Truncating from"
                    point-count "to" max-points "points."))
        (subvec (vec frame) 0 max-points)))))

(defn write-message!
  "Clear buf and write frame's IDN-Stream message into it from offset, laid
   out by enc (encoder), with the channel configuration when include-config?
   (close? sets its close flag); buf's position ends after it. Points past
   one message are cut. Times in µs."
  [^ByteBuffer buf ^Encoder enc frame offset timestamp-us duration-us include-config? close? single-scan?]
  (let [points (limit-points frame (max-samples enc include-config?))
        total-size (+ (if include-config? (.-configured-overhead enc) (.-plain-overhead enc))
                      (* (.-bytes-per-sample enc) (count points)))
        chunk-flags (if single-scan? 0x01 0x00)]
    (.clear buf)
    (.position buf (int offset))
    (write-channel-message-header! buf total-size (.-channel-id enc)
                                   CHUNK_TYPE_FRAME_SAMPLES timestamp-us include-config?)
    (when include-config?
      (write-channel-config-header! buf (.-scwc enc) (bit-or CFL_ROUTING (if close? CFL_CLOSE 0))
                                    (.-service-id enc) (.-service-mode enc))
      (write-service-config-tags! buf (.-padded-tags enc)))
    (write-frame-chunk-header! buf chunk-flags duration-us)
    (reduce (.-write-point enc) buf points)
    buf))

(defn- message-bytes
  ^bytes [^ByteBuffer buf]
  (let [result (byte-array (.position buf))]
    (.position buf 0)
    (.get buf result)
    result))

(defn frame->packet-with-config
  "The IDN-Stream message bytes for frame with its channel configuration;
   buf is cleared and written, points past one message cut. channel-id 0-63,
   times in µs. Options: :service-id :service-mode :output-config :close? :single-scan?"
  [^ByteBuffer buf frame channel-id timestamp-us duration-us & {:keys [service-id service-mode output-config close? single-scan?]
                                                                :or {service-id DEFAULT_SERVICE_ID
                                                                     service-mode SERVICE_MODE_GRAPHIC_DISCRETE
                                                                     output-config output-config/default-config
                                                                     close? false
                                                                     single-scan? false}}]
  (message-bytes (write-message! buf (encoder output-config channel-id service-id service-mode)
                                 frame 0 timestamp-us duration-us true close? single-scan?)))

(defn frame->packet
  "The IDN-Stream message bytes for frame without the channel
   configuration; buf, the cut, channel-id and times as in
   frame->packet-with-config. Options: :output-config, :single-scan?."
  [^ByteBuffer buf frame channel-id timestamp-us duration-us & {:keys [output-config single-scan?]
                                                                :or {output-config output-config/default-config
                                                                     single-scan? false}}]
  (message-bytes (write-message! buf (encoder output-config channel-id DEFAULT_SERVICE_ID
                                              SERVICE_MODE_GRAPHIC_DISCRETE)
                                 frame 0 timestamp-us duration-us false false single-scan?)))

(defn close-channel-packet
  "Create a packet to close a channel.
   Uses Void chunk type with Close flag set."
  [channel-id timestamp-us]
  (let [total-size (+ channel-message-header-size channel-config-header-size)
        buf (ByteBuffer/allocate total-size)]

    (.order buf ByteOrder/BIG_ENDIAN)

    (write-channel-message-header! buf total-size channel-id
                                   CHUNK_TYPE_VOID timestamp-us true)
    (write-channel-config-header! buf 0 CFL_CLOSE 0 SERVICE_MODE_VOID)

    (.array buf)))

(defn frame-duration-us
  "Calculate frame duration in microseconds for given FPS"
  [fps]
  (long (/ 1000000 fps)))

(def ^:const DEFAULT_SCAN_RATE
  "Points per second a projector draws unless it is set otherwise."
  25000)

(def ^:const MIN_SCAN_RATE
  "Slowest scan rate a projector can be set to. At this rate the largest
   message (about 9 300 samples at 16/8) still takes less time than the 24-bit
   duration field holds (16.7 s)."
  1000)

(def ^:const MAX_SCAN_RATE
  "Fastest scan rate a projector can be set to."
  100000)

(def scan-rate-capabilities
  "A driver's :capabilities :scan-rate for the full MIN-MAX range."
  {:min MIN_SCAN_RATE :max MAX_SCAN_RATE :default DEFAULT_SCAN_RATE})

(defn clamp-scan-rate
  "rate (pts/s) rounded and clamped to MIN_SCAN_RATE-MAX_SCAN_RATE, or nil
   unless rate is a finite number."
  [rate]
  (when-let [r (cue-timing/finite rate)]
    (-> (Math/round (double r))
        (max MIN_SCAN_RATE)
        (min MAX_SCAN_RATE))))

(defn draw-duration-us
  "How long samples take to draw at scan-rate (pts/s), in µs: the first
   isn't timed (Stream §6.2), so round(10^6 × (samples − 1) / scan-rate),
   at least 1."
  ^long [^long samples ^long scan-rate]
  (max 1 (Math/round (/ (* 1e6 (dec samples)) scan-rate))))

(defn scan-duration-us
  "draw-duration-us, at most the 24-bit duration field's."
  ^long [^long samples ^long scan-rate]
  (min 0xFFFFFF (draw-duration-us samples scan-rate)))

(defn frame-scan-duration-us
  "How long a frame of n points lasts, in µs: interval-us, one frame
   interval (frame-duration-us), when n is 0, else scan-duration-us of n
   at scan-rate."
  ^long [^long n scan-rate interval-us]
  (if (zero? n)
    (long interval-us)
    (scan-duration-us n scan-rate)))
