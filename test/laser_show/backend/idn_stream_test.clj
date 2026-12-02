(ns laser-show.backend.idn-stream-test
  "Tests for IDN-Stream packet format compliance with ILDA spec (Revision 002, July 2025)"
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.idn.stream :as stream]
            [laser-show.idn.output-config :as output-config]
            [laser-show.animation.types :as t])
  (:import [java.nio ByteBuffer ByteOrder]))


;; Helper Functions

(defn get-byte [^bytes arr idx]
  (bit-and (aget arr idx) 0xFF))

(defn get-short [^bytes arr idx]
  (let [buf (ByteBuffer/wrap arr)]
    (.order buf ByteOrder/BIG_ENDIAN)
    (.position buf idx)
    (.getShort buf)))

(defn get-int [^bytes arr idx]
  (let [buf (ByteBuffer/wrap arr)]
    (.order buf ByteOrder/BIG_ENDIAN)
    (.position buf idx)
    (.getInt buf)))



;; Channel Message Header Tests (Section 2.1)


(deftest channel-message-header-test
  (testing "Empty frame packet has correct header structure"
    (let [buf (stream/create-packet-buffer)
          packet (stream/empty-frame-packet buf 0 1000000)]
      (is (>= (alength packet) 8) "Packet must be at least 8 bytes")

      (let [total-size (get-short packet 0)
            cnl-byte (get-byte packet 2)
            chunk-type (get-byte packet 3)
            timestamp (get-int packet 4)]

        (is (= (alength packet) total-size) "Total size field must match packet length")
        (is (= 0x02 chunk-type) "Chunk type should be FRAME_SAMPLES (0x02)")
        (is (= 1000000 timestamp) "Timestamp should match input"))))

  (testing "CNL byte structure - bit 7 always set for channel messages"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf1 (stream/create-packet-buffer)
          buf2 (stream/create-packet-buffer)
          packet-with-config (stream/frame->packet-with-config buf1 frame 5 1000 33333)
          packet-without-config (stream/frame->packet buf2 frame 5 1000 33333)
          cnl-with (get-byte packet-with-config 2)
          cnl-without (get-byte packet-without-config 2)]
      (is (bit-test cnl-with 7) "Bit 7 (channel msg) should ALWAYS be set")
      (is (bit-test cnl-without 7) "Bit 7 (channel msg) should ALWAYS be set even without config")))

  (testing "CCLF bit (bit 6) is set when config is present"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf frame 5 1000 33333)
          cnl-byte (get-byte packet 2)]
      (is (bit-test cnl-byte 6) "CCLF bit (bit 6) should be set when config present")
      (is (= 5 (bit-and cnl-byte 0x3F)) "Channel ID should be in lower 6 bits")))

  (testing "CCLF bit (bit 6) is clear when config is absent"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 5 1000 33333)
          cnl-byte (get-byte packet 2)]
      (is (not (bit-test cnl-byte 6)) "CCLF bit (bit 6) should be clear when no config")
      (is (= 5 (bit-and cnl-byte 0x3F)) "Channel ID should be in lower 6 bits"))))


;; Channel Configuration Header Tests (Section 2.2)


(deftest channel-config-header-test
  (testing "Configuration header has correct structure"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf frame 0 1000 33333)
          config-offset 8
          scwc (get-byte packet config-offset)
          cfl (get-byte packet (+ config-offset 1))
          service-id (get-byte packet (+ config-offset 2))
          service-mode (get-byte packet (+ config-offset 3))]

      (is (pos? scwc) "SCWC should be positive (tags present)")
      (is (bit-test cfl 0) "Routing flag should be set")
      (is (= 0 service-id) "Default service ID should be 0")
      (is (= 0x02 service-mode) "Service mode should be GRAPHIC_DISCRETE")))

  (testing "Close flag is set when requested"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf frame 0 1000 33333 :close? true)
          cfl (get-byte packet 9)]
      (is (bit-test cfl 1) "Close flag (bit 1) should be set"))))


;; Service Configuration Tags Tests (Section 3.4)


(deftest service-config-tags-test
  (testing "Default tags match ISP-DB25 compatibility (Section 3.4.10/3.4.11)"
    ;; X and Y with 16-bit precision, red 638 nm, green 532 nm, blue 460 nm
    ;; (Stream §3.4.5, §3.4.7, §3.4.10; IDNTAG_* in Wireshark's packet-idn.c),
    ;; then NOP for the eighth octet (§3.4.5). Literal words, so a wrong
    ;; constant can't pass by agreeing with itself (agent practices 07 §2)
    (is (= [0x4200 0x4010 0x4210 0x4010 0x527E 0x5214 0x51CC 0x4000] stream/default-graphic-tags)))

  (testing "Tags are written correctly to packet"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf frame 0 1000 33333)
          tags-offset 12
          read-buf (ByteBuffer/wrap packet)]
      (.order read-buf ByteOrder/BIG_ENDIAN)
      (.position read-buf tags-offset)

      (is (= 0x4200 (.getShort read-buf)) "First tag should be X")
      (is (= 0x4010 (.getShort read-buf)) "Second tag should be PRECISION")
      (is (= 0x4210 (.getShort read-buf)) "Third tag should be Y")
      (is (= 0x4010 (.getShort read-buf)) "Fourth tag should be PRECISION"))))

(deftest tag-words-on-the-wire-test
  (testing "every output config's tag array, as words on the wire (Stream §2.2: SCWC 32-bit words from octet 12)"
    (doseq [[config words] [[output-config/default-config
                             [0x4200 0x4010 0x4210 0x4010 0x527E 0x4010 0x5214 0x4010 0x51CC 0x4010]]
                            [output-config/standard-config
                             [0x4200 0x4010 0x4210 0x4010 0x527E 0x5214 0x51CC 0x4000]]
                            [output-config/compact-config
                             [0x4200 0x4210 0x527E 0x5214 0x51CC 0x4000]]
                            [(output-config/make-config 16 8)
                             [0x4200 0x4210 0x527E 0x4010 0x5214 0x4010 0x51CC 0x4010]]]]
      (let [packet (stream/frame->packet-with-config (stream/create-packet-buffer)
                                                     [(t/make-point 0 0 0 0 0) (t/make-point 0.5 0.5 1.0 1.0 1.0)]
                                                     0 1000 33333 :output-config config)
            scwc (get-byte packet 8)]
        (is (= (count words) (* 2 scwc)) (output-config/config-name config))
        (is (= words (mapv #(bit-and (get-short packet (+ 12 (* 2 %))) 0xFFFF) (range (* 2 scwc))))
            (output-config/config-name config))))))


;; Frame Samples Data Chunk Tests (Section 6.2)


(deftest frame-chunk-header-test
  (testing "Frame chunk header has correct structure"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 33333)
          chunk-offset 8
          flags (get-byte packet chunk-offset)
          duration-hi (get-byte packet (+ chunk-offset 1))
          duration-mid (get-byte packet (+ chunk-offset 2))
          duration-lo (get-byte packet (+ chunk-offset 3))
          duration (bit-or (bit-shift-left duration-hi 16)
                           (bit-shift-left duration-mid 8)
                           duration-lo)]

      (is (= 0 (bit-and flags 0x01)) "Once flag should be clear by default")
      (is (= 33333 duration) "Duration should match input")))

  (testing "Once flag is set when single-scan requested"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 33333 :single-scan? true)
          flags (get-byte packet 8)]
      (is (= 1 (bit-and flags 0x01)) "Once flag should be set"))))


;; Sample Data Tests


(deftest sample-data-test
  (testing "Point data is written in correct format (8-bit color, standard config)"
    ;; Using normalized values: 1.0, 0.5 (128/255), 0.25 (64/255)
    ;; Testing with standard-config (8-bit color, 16-bit XY) for predictable byte values
    (let [point (t/make-point 0.5 -0.5 1.0 0.5 0.25)
          frame (t/make-frame [point])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 33333
                                       :output-config output-config/standard-config)
          sample-offset 12
          read-buf (ByteBuffer/wrap packet)]
      (.order read-buf ByteOrder/BIG_ENDIAN)
      (.position read-buf sample-offset)

      (let [x (.getShort read-buf)
            y (.getShort read-buf)
            r (bit-and (.get read-buf) 0xFF)
            g (bit-and (.get read-buf) 0xFF)
            b (bit-and (.get read-buf) 0xFF)]

        (is (> x 0) "X should be positive for 0.5")
        (is (< y 0) "Y should be negative for -0.5")
        (is (= 255 r) "Red should be 255 (1.0 normalized)")
        (is (= 127 g) "Green should be 127 (0.5 normalized)")
        (is (= 63 b) "Blue should be 63 (0.25 normalized)"))))

  (testing "Multiple points are written sequentially (8-bit color)"
    (let [points [(t/make-point 0 0 1.0 0 0)
                  (t/make-point 0.5 0.5 0 1.0 0)
                  (t/make-point -0.5 -0.5 0 0 1.0)]
          frame (t/make-frame points)
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 33333
                                       :output-config output-config/standard-config)]

      (is (= (+ 12 (* 8 3)) (alength packet))
          "Packet size should be header + 3 points * 8 bytes each")))

  (testing "Multiple points with 16-bit color (default config)"
    (let [points [(t/make-point 0 0 1.0 0 0)
                  (t/make-point 0.5 0.5 0 1.0 0)
                  (t/make-point -0.5 -0.5 0 0 1.0)]
          frame (t/make-frame points)
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 33333)]
      ;; 16-bit XY (4 bytes) + 16-bit RGB (6 bytes) = 10 bytes per point
      (is (= (+ 12 (* 10 3)) (alength packet))
          "Packet size should be header + 3 points * 10 bytes each"))))


;; Signed XY Tests (Section 3.4.7)


(deftest signed-xy-wire-format-test
  (testing "8-bit XY is written as signed octets (Section 3.4.7)"
    (let [frame (t/make-frame [(t/make-point -1.0 1.0 0 0 0)
                               (t/make-point 0.0 0.0 0 0 0)
                               (t/make-point 0.5 -0.5 0 0 0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 16666
                                       :output-config output-config/compact-config)
          bps (output-config/bytes-per-sample output-config/compact-config)
          xy (fn [i] [(aget ^bytes packet (+ 12 (* i bps)))
                      (aget ^bytes packet (+ 13 (* i bps)))])]
      (is (= [-127 127] (xy 0)) "Edges are -127 (left) and 127 (right)")
      (is (= [0 0] (xy 1)) "Centre is 0x00, not 0x80 (which decodes as -128)")
      (is (= [64 -64] (xy 2)))))

  (testing "16-bit XY is written as big-endian signed shorts (X/Y + precision tag)"
    (let [frame (t/make-frame [(t/make-point -1.0 1.0 0 0 0)
                               (t/make-point 0.0 0.0 0 0 0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 16666
                                       :output-config output-config/standard-config)]
      (is (= -32767 (get-short packet 12)))
      (is (= 32767 (get-short packet 14)))
      (is (= 0x80 (get-byte packet 12)) "MSB first: high octet goes with the X tag")
      (is (= 0 (get-short packet 20)))
      (is (= 0 (get-short packet 22))))))


;; Packet Validation Tests


(deftest packet-validation-test
  (testing "Valid packet passes validation"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000 33333)
          result (stream/validate-packet packet)]
      (is (:valid? result) "Packet should be valid")))

  (testing "Packet info extraction"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf frame 3 5000000 33333)
          info (stream/packet-info packet)]
      (is (= 3 (:channel-id info)))
      (is (= 5000000 (:timestamp info)))
      (is (= 0x02 (:chunk-type info)))
      (is (:has-config? info)))))


;; Close Channel Packet Tests


(deftest close-channel-packet-test
  (testing "Close channel packet has correct structure"
    (let [packet (stream/close-channel-packet 5 1000000)
          info (stream/packet-info packet)]
      (is (= 5 (:channel-id info)))
      (is (= 0x00 (:chunk-type info)) "Chunk type should be VOID")
      (is (:has-config? info) "Should have config header")

      (let [cfl (get-byte packet 9)]
        (is (bit-test cfl 1) "Close flag should be set")))))


;; Sequel fragments (Section 2.1: on chunk types 0xC0-0xFF, CCLF marks the last fragment)


(deftest parse-sequel-header-test
  (testing "a sequel's CCLF bit says it is the last fragment, and no configuration is read from it"
    (let [sequel (fn [cnl] (byte-array (map unchecked-byte [0x00 0x14 cnl 0xC0 0x00 0x00 0x10 0x01
                                                             0x03 0x01 0x01 0x02 0x40 0x40 0xFF 0x00
                                                             0x00 0x00 0x7F 0x7F])))]
      (is (= {:has-config? false :last-fragment? true :chunk-type 0xC0 :timestamp 4097}
             (select-keys (stream/packet-info (sequel 0xC0)) [:has-config? :last-fragment? :chunk-type :timestamp :config])))
      (is (= {:has-config? false :last-fragment? false}
             (select-keys (stream/packet-info (sequel 0x80)) [:has-config? :last-fragment? :config])))))
  (testing "a whole chunk's CCLF bit still says a configuration follows"
    (let [whole (stream/frame->packet-with-config (stream/create-packet-buffer)
                                                  [(t/make-point 0 0 0 0 0) (t/make-point 0.5 0 1 1 1)]
                                                  0 1000 33333)]
      (is (= {:has-config? true :config {:scwc 5 :flags 0x01 :service-id 0 :service-mode 0x02}}
             (select-keys (stream/packet-info whole) [:has-config? :last-fragment? :config]))))))


;; Timestamp Wrapping Tests (Section 2.1 - "Wraps must be taken care of on consumer side")


(deftest timestamp-wrapping-test
  (testing "Normal timestamp values work correctly"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000000 33333)
          timestamp (get-int packet 4)]
      (is (= 1000000 timestamp) "Normal timestamp should be written correctly")))

  (testing "Timestamp near 32-bit signed max works without overflow"
    ;; Integer/MAX_VALUE = 2147483647
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          large-timestamp 2147483647
          packet (stream/frame->packet buf frame 0 large-timestamp 33333)
          read-timestamp (get-int packet 4)]
      (is (= large-timestamp read-timestamp) "Max signed int timestamp should work")))

  (testing "Timestamp beyond 32-bit signed max wraps correctly"
    ;; Test value that would overflow signed int but fits in unsigned 32-bit
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          ;; 3000000000 is beyond Integer/MAX_VALUE but within unsigned 32-bit range
          overflow-timestamp 3000000000
          packet (stream/frame->packet buf frame 0 overflow-timestamp 33333)
          read-timestamp (get-int packet 4)]
      ;; When read as signed int, this will be negative, but that's expected
      ;; The bit pattern is preserved correctly
      (is (= (unchecked-int (bit-and overflow-timestamp 0xFFFFFFFF)) read-timestamp)
          "Timestamp should wrap correctly within 32-bit range")))

  (testing "Timestamp wrapping at 32-bit unsigned boundary"
    ;; Test at the unsigned 32-bit max: 4294967295 (0xFFFFFFFF)
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          max-unsigned-32 0xFFFFFFFF
          packet (stream/frame->packet buf frame 0 max-unsigned-32 33333)
          read-timestamp (get-int packet 4)]
      (is (= -1 read-timestamp) "Max unsigned 32-bit reads as -1 in signed int (0xFFFFFFFF)")))

  (testing "Very large timestamp beyond 32-bit wraps around"
    ;; Test with value much larger than 32-bit max
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          ;; Simulate ~36+ minutes of streaming (beyond signed int max)
          very-large-timestamp 5000000000
          packet (stream/frame->packet buf frame 0 very-large-timestamp 33333)
          read-timestamp (get-int packet 4)
          expected (unchecked-int (bit-and very-large-timestamp 0xFFFFFFFF))]
      (is (= expected read-timestamp)
          "Very large timestamp should wrap by masking to lower 32 bits")))

  (testing "Timestamp wrapping in packet-with-config"
    ;; Verify the fix also works in packet-with-config variant
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          overflow-timestamp 3000000000
          packet (stream/frame->packet-with-config buf frame 0 overflow-timestamp 33333)
          read-timestamp (get-int packet 4)]
      (is (= (unchecked-int (bit-and overflow-timestamp 0xFFFFFFFF)) read-timestamp)
          "Timestamp wrapping should work in packet-with-config too")))

  (testing "Close channel packet handles large timestamps"
    (let [overflow-timestamp 3000000000
          packet (stream/close-channel-packet 0 overflow-timestamp)
          read-timestamp (get-int packet 4)]
      (is (= (unchecked-int (bit-and overflow-timestamp 0xFFFFFFFF)) read-timestamp)
          "Close packet should handle large timestamps correctly"))))


;; Large Message Tests (Section 2.1 - Total Size up to 0xFF00)


(defn- n-points [n]
  (vec (repeat n (t/make-point 0.25 -0.25 1.0 0.5 0.0))))

(deftest large-message-test
  (testing "Message over 32,767 bytes encodes with unsigned Total Size"
    (let [buf (stream/create-packet-buffer)
          ;; 4000 points * 10 bytes = 40,000 bytes > Short/MAX_VALUE
          packet (stream/frame->packet buf (n-points 4000) 0 1000 16666
                                       :output-config output-config/default-config)
          expected (+ 12 (* 10 4000))]
      (is (= expected (alength packet)))
      (is (= expected (bit-and (get-short packet 0) 0xFFFF)))
      (is (= expected (:total-size (stream/packet-info packet))))
      (is (:valid? (stream/validate-packet packet)))))

  (testing "Message with config over 32,767 bytes encodes"
    (let [buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf (n-points 5000) 0 1000 16666
                                                   :output-config output-config/standard-config)]
      (is (> (alength packet) 32767))
      (is (:valid? (stream/validate-packet packet)))))

  (testing "Frames above the 0xFF00 limit are truncated to fit, never exceeding it"
    (doseq [cfg [output-config/default-config output-config/standard-config
                 output-config/compact-config (output-config/make-config 16 8)]
            with-config? [true false]]
      (let [buf (stream/create-packet-buffer)
            max-pts (stream/max-points-per-message cfg with-config?)
            packet (if with-config?
                     (stream/frame->packet-with-config buf (n-points 20000) 0 1000 16666
                                                       :output-config cfg)
                     (stream/frame->packet buf (n-points 20000) 0 1000 16666
                                           :output-config cfg))
            sample-bytes (* max-pts (output-config/bytes-per-sample cfg))]
        (is (<= (alength packet) stream/MAX_MESSAGE_SIZE))
        (is (> (+ (alength packet) (output-config/bytes-per-sample cfg)) stream/MAX_MESSAGE_SIZE)
            "Truncation should keep as many points as fit")
        (is (= sample-bytes (- (alength packet) (if with-config?
                                                  (stream/packet-size-with-config
                                                   0 (second (stream/calculate-scwc
                                                              (stream/get-tags-for-config cfg)))
                                                   cfg)
                                                  12))))
        (is (:valid? (stream/validate-packet packet))))))

  (testing "Packet buffer holds a maximum-size message"
    (is (= 0xFF00 (.capacity (stream/create-packet-buffer))))))


;; Utility Function Tests


(deftest utility-functions-test
  (testing "Frame duration calculation"
    (is (= 33333 (stream/frame-duration-us 30)) "30 FPS = ~33333 us")
    (is (= 16666 (stream/frame-duration-us 60)) "60 FPS = ~16666 us"))

  (testing "Packet size calculations with standard config (16-bit XY, 8-bit color)"
    (let [config output-config/standard-config]
      (is (= 12 (stream/packet-size-without-config 0 config)) "Empty frame: 8 + 4 = 12")
      (is (= 20 (stream/packet-size-without-config 1 config)) "1 point: 8 + 4 + 8 = 20")
      (is (= 28 (stream/packet-size-without-config 2 config)) "2 points: 8 + 4 + 16 = 28")))

  (testing "Packet size calculations with default config (16-bit color, 16-bit XY)"
    (let [config output-config/default-config]
      ;; 16-bit XY (4 bytes) + 16-bit RGB (6 bytes) = 10 bytes per point
      (is (= 12 (stream/packet-size-without-config 0 config)) "Empty frame: 8 + 4 = 12")
      (is (= 22 (stream/packet-size-without-config 1 config)) "1 point: 8 + 4 + 10 = 22")
      (is (= 32 (stream/packet-size-without-config 2 config)) "2 points: 8 + 4 + 20 = 32")))

  (testing "Packet size calculations with compact config (8-bit XY, 8-bit color)"
    (let [config output-config/compact-config]
      ;; 8-bit XY (2 bytes) + 8-bit RGB (3 bytes) + 1 NOP padding = 6 bytes per point
      (is (= 12 (stream/packet-size-without-config 0 config)) "Empty frame: 8 + 4 = 12")
      (is (= 18 (stream/packet-size-without-config 1 config)) "1 point: 8 + 4 + 6 = 18")
      (is (= 24 (stream/packet-size-without-config 2 config)) "2 points: 8 + 4 + 12 = 24"))))


;; Frame duration from the scan rate (plans/2026-11-16-output-runtime/05@aa01c324 §7)


(deftest scan-duration-examples-test
  (testing "round(10^6 × (samples − 1) / scan rate): the first sample isn't timed (Stream §6.2)"
    (doseq [[samples rate expected] [[2 25000 40]
                                     [11 25000 400]
                                     [418 25000 16680]
                                     [501 25000 20000]
                                     [1001 25000 40000]
                                     [3001 25000 120000]
                                     [3001 50000 60000]
                                     [3 30000 67]]]
      (is (= expected (stream/scan-duration-us samples rate))
          (str samples " samples at " rate " pts/s"))))
  (testing "at least 1 µs, at most what the 24-bit field holds"
    (is (= 1 (stream/scan-duration-us 1 25000)))
    (is (= 0xFFFFFF (stream/scan-duration-us 20000 1000)))))

(deftest clamp-scan-rate-test
  (is (= 25000 stream/DEFAULT_SCAN_RATE))
  (doseq [[rate expected] [[25000 25000] [1000 1000] [100000 100000]
                           [500 1000] [0 1000] [-5 1000] [200000 100000]
                           [27500.4 27500]
                           [nil nil] ["25000" nil] [##NaN nil] [##Inf nil]]]
    (is (= expected (stream/clamp-scan-rate rate)) (pr-str rate))))
