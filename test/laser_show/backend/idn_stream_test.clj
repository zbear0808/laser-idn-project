(ns laser-show.backend.idn-stream-test
  "Tests for IDN-Stream packet format compliance with ILDA spec (Revision 002, July 2025)"
  (:require [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.safety :as safety]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.idn.stream :as stream]
            [laser-show.idn.output-config :as output-config]
            [laser-show.animation.types :as t]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.test-support.idn-datagrams :as idn-datagrams])
  (:import [java.nio ByteBuffer ByteOrder]))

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

(deftest channel-message-header-test
  (testing "Empty frame packet has correct header structure"
    (let [buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf (t/empty-frame) 0 1000000 0)]
      (is (>= (alength packet) 8) "Packet must be at least 8 bytes")

      (let [total-size (get-short packet 0)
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

(deftest service-config-tags-test
  (testing "Standard-config tags match ISP-DB25 compatibility (Section 3.4.10/3.4.11)"
    (is (= [0x4200 0x4010 0x4210 0x4010 0x527E 0x5214 0x51CC 0x4000] stream/tags-16bit-xy-8bit-color)))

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

(deftest sample-data-test
  (testing "Point data is written in correct format (8-bit color, standard config)"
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
      (is (= (+ 12 (* 10 3)) (alength packet))
          "Packet size should be header + 3 points * 10 bytes each"))))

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

(deftest packet-validation-test
  (testing "A configured frame and one without keep every rule a DAC reads them by"
    (let [frame (t/make-frame [(t/make-point 0 0 0 0 0) (t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          configured (stream/frame->packet-with-config buf frame 0 1000 33333)
          plain (stream/frame->packet buf frame 0 2000 33333)]
      (is (= [] (wire/check (idn-datagrams/datagrams [configured plain]))))))

  (testing "A DAC reads the headers as written"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf frame 3 5000000 33333)
          [msg] (wire/decode-all (idn-datagrams/datagrams [packet]))]
      (is (= {:channel-id 3 :timestamp 5000000 :chunk-type 0x02 :has-config? true}
             (select-keys msg [:channel-id :timestamp :chunk-type :has-config?]))))))

(deftest close-channel-packet-test
  (testing "Close channel packet: a void chunk with a configuration whose Close flag is set"
    (let [[msg] (wire/decode-all (idn-datagrams/datagrams [(stream/close-channel-packet 5 1000000)]))]
      (is (= {:channel-id 5 :chunk-type 0x00 :has-config? true :close? true}
             (select-keys msg [:channel-id :chunk-type :has-config? :close?]))))))

(deftest timestamp-wrapping-test
  (testing "Normal timestamp values work correctly"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf frame 0 1000000 33333)
          timestamp (get-int packet 4)]
      (is (= 1000000 timestamp) "Normal timestamp should be written correctly")))

  (testing "Timestamp near 32-bit signed max works without overflow"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          large-timestamp 2147483647
          packet (stream/frame->packet buf frame 0 large-timestamp 33333)
          read-timestamp (get-int packet 4)]
      (is (= large-timestamp read-timestamp) "Max signed int timestamp should work")))

  (testing "Timestamp beyond 32-bit signed max wraps correctly"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          overflow-timestamp 3000000000
          packet (stream/frame->packet buf frame 0 overflow-timestamp 33333)
          read-timestamp (get-int packet 4)]
      (is (= (unchecked-int (bit-and overflow-timestamp 0xFFFFFFFF)) read-timestamp)
          "Timestamp should wrap correctly within 32-bit range")))

  (testing "Timestamp wrapping at 32-bit unsigned boundary"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          max-unsigned-32 0xFFFFFFFF
          packet (stream/frame->packet buf frame 0 max-unsigned-32 33333)
          read-timestamp (get-int packet 4)]
      (is (= -1 read-timestamp) "Max unsigned 32-bit reads as -1 in signed int (0xFFFFFFFF)")))

  (testing "Very large timestamp beyond 32-bit wraps around"
    (let [frame (t/make-frame [(t/make-point 0 0 1.0 1.0 1.0)])
          buf (stream/create-packet-buffer)
          very-large-timestamp 5000000000
          packet (stream/frame->packet buf frame 0 very-large-timestamp 33333)
          read-timestamp (get-int packet 4)
          expected (unchecked-int (bit-and very-large-timestamp 0xFFFFFFFF))]
      (is (= expected read-timestamp)
          "Very large timestamp should wrap by masking to lower 32 bits")))

  (testing "Timestamp wrapping in packet-with-config"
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

(defn- size-problems [packet]
  (filterv (comp #{:message-size} :rule) (wire/check (idn-datagrams/datagrams [packet]))))

(defn- n-points [n]
  (vec (repeat n (t/make-point 0.25 -0.25 1.0 0.5 0.0))))

(deftest large-message-test
  (testing "Message over 32,767 bytes encodes with unsigned Total Size"
    (let [buf (stream/create-packet-buffer)
          packet (stream/frame->packet buf (n-points 4000) 0 1000 16666
                                       :output-config output-config/default-config)
          expected (+ 12 (* 10 4000))]
      (is (= expected (alength packet)))
      (is (= expected (bit-and (get-short packet 0) 0xFFFF)))
      (is (= [] (size-problems packet)))))

  (testing "Message with config over 32,767 bytes encodes"
    (let [buf (stream/create-packet-buffer)
          packet (stream/frame->packet-with-config buf (n-points 5000) 0 1000 16666
                                                   :output-config output-config/standard-config)]
      (is (> (alength packet) 32767))
      (is (= [] (size-problems packet)))))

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
        (is (= [] (size-problems packet))))))

  (testing "Packet buffer holds a maximum-size message"
    (is (= 0xFF00 (.capacity (stream/create-packet-buffer))))))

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
      (is (= 12 (stream/packet-size-without-config 0 config)) "Empty frame: 8 + 4 = 12")
      (is (= 22 (stream/packet-size-without-config 1 config)) "1 point: 8 + 4 + 10 = 22")
      (is (= 32 (stream/packet-size-without-config 2 config)) "2 points: 8 + 4 + 20 = 32")))

  (testing "Packet size calculations with compact config (8-bit XY, 8-bit color)"
    (let [config output-config/compact-config]
      (is (= 12 (stream/packet-size-without-config 0 config)) "Empty frame: 8 + 4 = 12")
      (is (= 18 (stream/packet-size-without-config 1 config)) "1 point: 8 + 4 + 6 = 18")
      (is (= 24 (stream/packet-size-without-config 2 config)) "2 points: 8 + 4 + 12 = 24"))))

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

(deftest frame-scan-duration-us-test
  (is (= 16666 (stream/frame-scan-duration-us 0 25000 16666)) "an empty frame: one frame interval")
  (is (= 16680 (stream/frame-scan-duration-us 418 25000 16666)) "else its points' scan time"))

(deftest clamp-scan-rate-test
  (is (= 25000 stream/DEFAULT_SCAN_RATE))
  (doseq [[rate expected] [[25000 25000] [1000 1000] [100000 100000]
                           [500 1000] [0 1000] [-5 1000] [200000 100000]
                           [27500.4 27500]
                           [nil nil] ["25000" nil] [##NaN nil] [##Inf nil]]]
    (is (= expected (stream/clamp-scan-rate rate)) (pr-str rate))))

(defn- p1c-line
  [n y]
  (mapv (fn [i] [(+ -1.0 (/ (* 2.0 i) (dec n))) y 1.0 1.0 1.0]) (range n)))

(def ^:private p1c-frame
  (safety/apply-safety {:limit [-1.0 -1.0 1.0 1.0] :blocked [[-0.5 -0.2 0.5 0.2]]}
                       (into (mapv (fn [[x y r g b]] [(* 0.5 x) y r g b]) (p1c-line 50 -0.5))
                             (p1c-line 7000 0.5))))

(defn- p1c-frames-on-the-wire
  []
  (let [fake (dac/start! {:keep 12})
        engine (test-engines/create-engine "127.0.0.1" (constantly p1c-frame) :port (:port fake) :fps 10)]
    (try
      (se/start! engine)
      (is (dac/wait-for! #(<= 6 (count (dac/frames fake))) 5000))
      (test-engines/stop! engine)
      (is (empty? (dac/violations fake :commands fake-dac/app-commands)))
      (filterv (comp seq :samples) (dac/frames fake))
      (finally
        (test-engines/stop! engine)
        (dac/stop! fake)))))

(defn- lit-sample? [[_ _ r g b]]
  (pos? (+ (long r) (long g) (long b))))

(defn- near-input?
  [[sx sy :as sample] [x y :as pt]]
  (and (<= (abs (- (long sx) (Math/round (* 32767.0 (double x))))) 1)
       (<= (abs (- (long sy) (Math/round (* 32767.0 (double y))))) 1)
       (= (lit-sample? sample) (not (t/blanked? pt)))))

(deftest over-limit-frame-is-cut-test
  (testing "04 #1 (P1c): a frame the safety zone ends dark, over one message, is cut to 6,524 samples where the config goes with it, the frame's first 6,523 as they were"
    (is (= 7057 (count p1c-frame)))
    (is (t/blanked? (peek p1c-frame)) "the safety zone ends it dark")
    (is (not (t/blanked? (nth p1c-frame 6523))) "its 6,524th point is lit")
    (is (= 6524 (stream/max-points-per-message output-config/default-config true)))
    (let [with-config (filterv :has-config? (p1c-frames-on-the-wire))]
      (is (seq with-config))
      (doseq [{:keys [samples]} with-config]
        (is (= 6524 (count samples)))
        (is (every? true? (map near-input? (subvec samples 0 6523) p1c-frame)))))))

(deftest over-limit-frame-ends-dark-test
  (testing "F-5 (04 MR1, P1c): the engine cuts the frame to what fits one message with the config, before the driver, and ends it on a dark hold of its last kept point"
    (let [frames (p1c-frames-on-the-wire)]
      (is (some :has-config? frames))
      (is (some (complement :has-config?) frames))
      (doseq [{:keys [samples has-config?]} frames]
        (testing (if has-config? "with the config" "without")
          (is (= 6524 (count samples)) "every message the same frame, whether the config goes with it or not")
          (is (every? true? (map near-input? (subvec samples 0 6523) p1c-frame)))
          (is (not (lit-sample? (peek samples))) "it ends dark")
          (is (= (subvec (nth samples 6522) 0 2) (subvec (peek samples) 0 2))
              "where its last kept point was, so the jump back to the start is held"))))))
