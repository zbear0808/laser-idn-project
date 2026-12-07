(ns laser-show.idn.fragmentation-test
  "Tests for IDN-Stream frame fragmentation support."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.idn.fragmentation :as sut]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as idn-stream]))


;; Test Fixtures


(def standard-config output-config/standard-config)  ; 16-bit XY, 8-bit RGB (8 bytes/pt with NOP padding)
(def default-config output-config/default-config)    ; 16-bit XY, 16-bit RGB (10 bytes/pt)
(def compact-config output-config/compact-config)    ; 8-bit XY, 8-bit RGB (6 bytes/pt with NOP padding)

(defn make-test-frame
  "Create a test frame with n points."
  [n]
  (vec (repeat n [0.0 0.0 1.0 1.0 1.0])))


;; The contract's fragments (plans/2026-12-02-idn-conformance/00-overview.md@40257272,
;; C1): five points at 8/8, a 44-octet MTU, a first fragment of 2 samples and
;; one sequel of 3. Expected octets are literals from Stream §2.1, §2.2, §6

(def ^:private c1-frame
  [[-1.0 -1.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0] [0.5 0.5 1.0 0.0 0.0]
   [1.0 1.0 0.0 1.0 0.0] [-0.5 0.5 0.0 0.0 1.0]])

(defn- c1-fragments []
  (sut/frame->fragmented-packets (idn-stream/create-packet-buffer) c1-frame 0 4096 160
                                 :output-config compact-config :service-id 1 :target-mtu 44))

(defn- unsigned-octets [^bytes b]
  (mapv #(bit-and (long %) 0xFF) b))

(deftest first-fragment-octets-test
  (testing "C1's first fragment: channel message header (CNL 0xC0: configuration follows; chunk type
            0x03), configuration, tags X Y R G B NOP, chunk header (duration 160 µs), samples 0 and 1"
    (let [fragments (c1-fragments)]
      (is (= 2 (count fragments)))
      (is (= [0x00 0x28 0xC0 0x03 0x00 0x00 0x10 0x00
              0x03 0x01 0x01 0x02
              0x42 0x00 0x42 0x10 0x52 0x7E 0x52 0x14 0x51 0xCC 0x40 0x00
              0x00 0x00 0x00 0xA0
              0x81 0x81 0x00 0x00 0x00 0x00
              0x00 0x00 0xFF 0xFF 0xFF 0x00]
             (unsigned-octets (first fragments)))))))

(deftest sequel-fragment-octets-test
  (testing "C1's sequel: its channel message header (CNL 0xC0: here the last fragment; chunk type
            0xC0; timestamp 4096 + 1), then samples 2-4 straight after it: a chunk has one header,
            and a sequel no configuration (Stream §2.1, §6)"
    (is (= [0x00 0x1A 0xC0 0xC0 0x00 0x00 0x10 0x01
            0x40 0x40 0xFF 0x00 0x00 0x00
            0x7F 0x7F 0x00 0xFF 0x00 0x00
            0xC0 0x40 0x00 0x00 0xFF 0x00]
           (unsigned-octets (second (c1-fragments)))))))

(defn- data-section-octets
  "A channel message's octets after its header and, unless it is a sequel
   fragment, its configuration (Stream §2.1, §2.2)."
  [^bytes message]
  (let [octets (unsigned-octets message)
        config? (and (< (octets 3) 0xC0) (bit-test (octets 2) 6))]
    (subvec octets (if config? (+ 12 (* 4 (octets 8))) 8))))

(deftest fragments-carry-one-chunk-test
  (testing "a frame's fragments, their data sections joined, are the chunk it has as one message:
            its header and samples, octet for octet (Stream §6)"
    (doseq [config [default-config standard-config compact-config (output-config/make-config 16 8)]
            mtu [576 1400 0xFF04]
            n [2 500 2001]
            with-config? [true false]]
      (let [frame (vec (for [i (range n)] [(- (/ (double i) n) 0.5) 0.25 (if (zero? i) 0.0 1.0) 0.5 0.0]))
            buf (idn-stream/create-packet-buffer)
            fragments (sut/frame->fragmented-packets buf frame 0 1000 16666
                                                     :output-config config :include-config? with-config?
                                                     :target-mtu mtu)
            whole (if with-config?
                    (idn-stream/frame->packet-with-config buf frame 0 1000 16666 :output-config config)
                    (idn-stream/frame->packet buf frame 0 1000 16666 :output-config config))]
        (is (= (data-section-octets whole) (into [] (mapcat data-section-octets) fragments))
            (str (output-config/config-name config) ", MTU " mtu ", " n " points, "
                 (count fragments) " fragments"))))))

(deftest fragment-budget-test
  (testing "samples one fragment holds, its datagram (with the 4-octet Hello header) within the MTU
            and the 0xFF00 message limit: the first has room for the configuration; a sequel is its
            8-octet header and samples (Stream §2.1, §6)"
    (doseq [[config mtu first-fragment sequel] [[default-config 1400 136 138]
                                                [standard-config 1400 170 173]
                                                [compact-config 1400 228 231]
                                                [(output-config/make-config 16 8) 1400 170 173]
                                                [default-config 0xFF04 6524 6527]
                                                [standard-config 0xFF04 8156 8159]
                                                [compact-config 0xFF04 10875 10878]
                                                [(output-config/make-config 16 8) 0xFF04 8156 8159]]]
      (is (= [first-fragment sequel]
             [(sut/calculate-max-points-per-fragment config :target-mtu mtu)
              (sut/calculate-max-points-per-fragment config :target-mtu mtu :sequel? true)])
          (str (output-config/config-name config) ", MTU " mtu)))))


;; calculate-max-points-per-fragment Tests


(deftest calculate-max-points-per-fragment-test
  (testing "Standard config (16-bit XY, 8-bit RGB = 8 bytes/pt with NOP padding)"
    (let [max-first (sut/calculate-max-points-per-fragment
                     standard-config
                     :target-mtu 1400)
          max-sequel (sut/calculate-max-points-per-fragment
                      standard-config
                      :target-mtu 1400
                      :sequel? true)]
      ;; The first fragment has the config and chunk headers, a sequel neither
      (is (< max-first max-sequel))
      ;; Should be reasonable values (around 180-198 for standard config)
      (is (> max-first 150))
      (is (< max-first 250))))
  
  (testing "Default config (16-bit XY, 16-bit RGB = 10 bytes/pt)"
    (let [max-pts (sut/calculate-max-points-per-fragment 
                   default-config
                   :target-mtu 1400
                   :sequel? true)]
      ;; Should be lower than standard due to larger point size
      (is (> max-pts 100))
      (is (< max-pts 180))))
  
  (testing "Compact config (8-bit XY, 8-bit RGB = 6 bytes/pt with NOP padding)"
    (let [max-pts (sut/calculate-max-points-per-fragment
                   compact-config
                   :target-mtu 1400
                   :sequel? true)]
      ;; Should be higher due to smaller point size
      (is (> max-pts 200))))
  
  (testing "Minimum points enforced"
    (let [max-pts (sut/calculate-max-points-per-fragment 
                   standard-config
                   :target-mtu 50)] ; Very small MTU
      (is (>= max-pts sut/MIN_POINTS_PER_FRAGMENT)))))


;; needs-fragmentation? Tests


(deftest needs-fragmentation-test
  (testing "Small frame doesn't need fragmentation"
    (let [frame (make-test-frame 100)]
      (is (not (sut/needs-fragmentation? frame standard-config)))))
  
  (testing "Large frame needs fragmentation"
    (let [frame (make-test-frame 500)]
      (is (sut/needs-fragmentation? frame standard-config))))
  
  (testing "Boundary case - exactly at max doesn't need fragmentation"
    (let [max-pts (sut/calculate-max-points-per-fragment 
                   standard-config
                   :target-mtu 1400)
          frame (make-test-frame max-pts)]
      (is (not (sut/needs-fragmentation? frame standard-config)))))
  
  (testing "Boundary case - one over max needs fragmentation"
    (let [max-pts (sut/calculate-max-points-per-fragment 
                   standard-config
                   :target-mtu 1400)
          frame (make-test-frame (inc max-pts))]
      (is (sut/needs-fragmentation? frame standard-config)))))


;; fragment-count Tests


(deftest fragment-count-test
  (testing "Single fragment for small frames"
    (is (= 1 (sut/fragment-count 100 standard-config))))
  
  (testing "Multiple fragments for large frames"
    (is (> (sut/fragment-count 500 standard-config) 1)))
  
  (testing "Fragment count increases with point count"
    (let [count-500 (sut/fragment-count 500 standard-config)
          count-1000 (sut/fragment-count 1000 standard-config)]
      (is (> count-1000 count-500))))
  
  (testing "Different configs affect fragment count"
    ;; Default config has larger points (10 bytes vs 8 bytes)
    ;; so it should need more fragments
    (let [count-standard (sut/fragment-count 1000 standard-config)
          count-default (sut/fragment-count 1000 default-config)]
      (is (> count-default count-standard)))))


;; split-frame-into-fragments Tests


(deftest split-frame-into-fragments-test
  (testing "Small frame returns single fragment"
    (let [frame (make-test-frame 100)
          fragments (sut/split-frame-into-fragments frame standard-config)]
      (is (= 1 (count fragments)))
      (is (= frame (first fragments)))))
  
  (testing "Frame split preserves all points"
    (let [frame (make-test-frame 500)
          fragments (sut/split-frame-into-fragments frame standard-config)
          total-points (reduce + (map count fragments))]
      (is (= (count frame) total-points))))
  
  (testing "First fragment is smaller (accounts for config header)"
    (let [frame (make-test-frame 500)
          fragments (sut/split-frame-into-fragments frame standard-config)]
      (when (> (count fragments) 1)
        ;; First fragment has config overhead, sequel fragments don't
        (is (< (count (first fragments))
               (count (second fragments)))))))
  
  (testing "All fragments are within size limits"
    (let [frame (make-test-frame 1000)
          fragments (sut/split-frame-into-fragments frame standard-config)
          max-first (sut/calculate-max-points-per-fragment
                     standard-config)
          max-sequel (sut/calculate-max-points-per-fragment
                      standard-config :sequel? true)]
      (is (<= (count (first fragments)) max-first))
      (doseq [frag (rest fragments)]
        (is (<= (count frag) max-sequel)))))
  
  (testing "Large frame splits into multiple fragments"
    (let [frame (make-test-frame 1000)
          fragments (sut/split-frame-into-fragments frame standard-config)]
      (is (> (count fragments) 2)))))


;; frame->fragmented-packets Tests


(deftest frame->fragmented-packets-test
  (let [buf (idn-stream/create-packet-buffer)
        channel-id 0
        timestamp-us 1000000
        duration-us 16666]
    
    (testing "Small frame produces single packet"
      (let [frame (make-test-frame 100)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)]
        (is (= 1 (count packets)))
        (is (instance? (Class/forName "[B") (first packets)))))
    
    (testing "Large frame produces multiple packets"
      (let [frame (make-test-frame 500)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)]
        (is (> (count packets) 1))
        (doseq [pkt packets]
          (is (instance? (Class/forName "[B") pkt)))))
    
    (testing "First packet has correct chunk type (0x03 for first fragment)"
      (let [frame (make-test-frame 500)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config
                     :include-config? true)
            first-packet (first packets)
            info (idn-stream/parse-channel-message-header first-packet)]
        (is (= idn-stream/CHUNK_TYPE_FRAME_SAMPLES_FIRST (:chunk-type info)))))
    
    (testing "Sequel packets have correct chunk type (0xC0)"
      (let [frame (make-test-frame 500)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)
            sequel-packets (rest packets)]
        (doseq [pkt sequel-packets]
          (let [info (idn-stream/parse-channel-message-header pkt)]
            (is (= idn-stream/CHUNK_TYPE_FRAME_SAMPLES_SEQUEL (:chunk-type info)))))))
    
    (testing "Only the last sequel packet has CCLF set, which on a sequel marks the last fragment"
      (let [frame (make-test-frame 500)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)
            infos (map idn-stream/parse-channel-message-header (rest packets))]
        (is (< 2 (count packets)))
        (is (= (concat (repeat (- (count packets) 2) false) [true]) (map :last-fragment? infos)))
        (is (not-any? :has-config? infos) "a sequel carries no configuration")))))


;; fragmentation-stats Tests


(deftest fragmentation-stats-test
  (testing "Stats for small frame"
    (let [frame (make-test-frame 100)
          stats (sut/fragmentation-stats frame standard-config)]
      (is (= 100 (:point-count stats)))
      (is (not (:needs-fragmentation? stats)))
      (is (= 1 (:fragment-count stats)))
      (is (= [100] (:points-per-fragment stats)))))
  
  (testing "Stats for large frame"
    (let [frame (make-test-frame 500)
          stats (sut/fragmentation-stats frame standard-config)]
      (is (= 500 (:point-count stats)))
      (is (:needs-fragmentation? stats))
      (is (> (:fragment-count stats) 1))
      ;; Sum of points per fragment should equal total
      (is (= 500 (reduce + (:points-per-fragment stats)))))))


;; Packet Validation Tests


(deftest packet-validation-test
  (let [buf (idn-stream/create-packet-buffer)
        channel-id 0
        timestamp-us 1000000
        duration-us 16666]
    
    (testing "All generated packets are valid"
      (let [frame (make-test-frame 500)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config
                     :include-config? true)]
        (doseq [pkt packets]
          (let [result (idn-stream/validate-packet pkt)]
            (is (:valid? result) 
                (str "Packet validation failed: " (:error result)))))))
    
    (testing "Packet sizes are within MTU"
      (let [frame (make-test-frame 1000)
            packets (sut/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config
                     :target-mtu 1400)]
        (doseq [pkt packets]
          ;; IDN packet + 4 bytes for IDN-Hello header should fit
          (is (<= (+ (alength pkt) sut/IDN_HELLO_HEADER_SIZE) 1400)
              (str "Packet too large: " (alength pkt) " bytes")))))))


;; Edge Cases


(deftest edge-cases-test
  (testing "Empty frame"
    (let [buf (idn-stream/create-packet-buffer)
          frame []
          packets (sut/frame->fragmented-packets 
                   buf frame 0 1000000 16666
                   :output-config standard-config)]
      (is (= 1 (count packets)))))
  
  (testing "Very large frame respects max fragments"
    (let [frame (make-test-frame 10000)
          frag-count (sut/fragment-count 10000 standard-config)]
      (is (<= frag-count sut/MAX_FRAGMENTS_PER_FRAME))))

  (testing "Large target MTU is capped at the 0xFF00 message limit"
    (let [buf (idn-stream/create-packet-buffer)
          frame (make-test-frame 10000)
          packets (sut/frame->fragmented-packets
                   buf frame 0 1000000 16666
                   :output-config default-config
                   :target-mtu 100000)]
      (is (> (count packets) 1))
      (doseq [pkt packets]
        (is (<= (alength pkt) idn-stream/MAX_MESSAGE_SIZE))
        (is (:valid? (idn-stream/validate-packet pkt))))
      (is (some #(> (alength %) 32767) packets)
          "Fragments over 32 KB should encode without throwing")))
  
  (testing "Custom MTU affects fragmentation"
    (let [frame (make-test-frame 300)
          ;; With default MTU (1400), might not need fragmentation
          stats-default (sut/fragmentation-stats frame standard-config :target-mtu 1400)
          ;; With smaller MTU (500), should need more fragments
          stats-small (sut/fragmentation-stats frame standard-config :target-mtu 500)]
      (is (>= (:fragment-count stats-small) (:fragment-count stats-default))))))
