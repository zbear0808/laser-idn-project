(ns laser-show.backend.idn-stream-test
  "Tests for IDN-Stream packet format compliance with ILDA spec (Revision 002, July 2025)"
  (:require [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.frame :as frame]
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
                                                     [[0.0 0.0 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]]
                                                     0 1000 33333 :output-config config)
            scwc (get-byte packet 8)]
        (is (= (count words) (* 2 scwc)) (output-config/config-name config))
        (is (= words (mapv #(bit-and (get-short packet (+ 12 (* 2 %))) 0xFFFF) (range (* 2 scwc))))
            (output-config/config-name config))))))

(deftest packet-validation-test
  (testing "A configured frame and one without keep every rule a DAC reads them by"
    (let [frame [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0]]
          buf (stream/create-packet-buffer)
          configured (stream/frame->packet-with-config buf frame 0 1000 33333)
          plain (stream/frame->packet buf frame 0 2000 33333)]
      (is (= [] (wire/check (idn-datagrams/datagrams [configured plain]))))))

  (testing "A DAC reads the headers as written"
    (let [frame [[0.0 0.0 1.0 1.0 1.0]]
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

(defn- size-problems [packet]
  (filterv (comp #{:message-size} :rule) (wire/check (idn-datagrams/datagrams [packet]))))

(defn- n-points [n]
  (vec (repeat n [0.25 -0.25 1.0 0.5 0.0])))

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
    (is (= 16666 (stream/frame-duration-us 60)) "60 FPS = ~16666 us")
    (is (thrown? IllegalArgumentException (stream/frame-duration-us 0)))
    (is (thrown? IllegalArgumentException (stream/frame-duration-us -5)))))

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

(def ^:private p1c-packed
  (safety/apply-safety {:limit [-1.0 -1.0 1.0 1.0] :blocked [[-0.5 -0.2 0.5 0.2]]}
                       (frame/from-vectors (into (mapv (fn [[x y r g b]] [(* 0.5 x) y r g b]) (p1c-line 50 -0.5))
                                                 (p1c-line 7000 0.5)))))

(def ^:private p1c-frame
  (frame/->vectors p1c-packed))

(defn- p1c-frames-on-the-wire
  []
  (let [fake (dac/start! {:keep 12})
        engine (test-engines/create-engine "127.0.0.1" (constantly p1c-packed) :port (:port fake) :fps 10)]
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
