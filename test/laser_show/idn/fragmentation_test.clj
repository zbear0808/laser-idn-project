(ns laser-show.idn.fragmentation-test
  "Tests for IDN-Stream frame fragmentation support."
  (:require [clojure.test :refer [deftest testing is]]
            [idn-mock.wire :as wire]
            [laser-show.idn.fragmentation :as fragmentation]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]
            [laser-show.test-support.idn-datagrams :as idn-datagrams]))

(def standard-config output-config/standard-config)
(def default-config output-config/default-config)
(def compact-config output-config/compact-config)

(defn make-test-frame
  "Create a test frame with n points."
  [n]
  (vec (repeat n [0.0 0.0 1.0 1.0 1.0])))

(def ^:private c1-frame
  [[-1.0 -1.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0] [0.5 0.5 1.0 0.0 0.0]
   [1.0 1.0 0.0 1.0 0.0] [-0.5 0.5 0.0 0.0 1.0]])

(defn- c1-fragments []
  (fragmentation/frame->fragmented-packets (stream/create-packet-buffer) c1-frame 0 4096 160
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
            buf (stream/create-packet-buffer)
            fragments (fragmentation/frame->fragmented-packets buf frame 0 1000 16666
                                                               :output-config config :include-config? with-config?
                                                               :target-mtu mtu)
            whole (if with-config?
                    (stream/frame->packet-with-config buf frame 0 1000 16666 :output-config config)
                    (stream/frame->packet buf frame 0 1000 16666 :output-config config))]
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
             [(fragmentation/calculate-max-points-per-fragment config :target-mtu mtu)
              (fragmentation/calculate-max-points-per-fragment config :target-mtu mtu :sequel? true)])
          (str (output-config/config-name config) ", MTU " mtu)))))

(deftest calculate-max-points-per-fragment-test
  (testing "Standard config (16-bit XY, 8-bit RGB = 8 bytes/pt with NOP padding)"
    (let [max-first (fragmentation/calculate-max-points-per-fragment
                     standard-config
                     :target-mtu 1400)
          max-sequel (fragmentation/calculate-max-points-per-fragment
                      standard-config
                      :target-mtu 1400
                      :sequel? true)]
      (is (< max-first max-sequel))
      (is (> max-first 150))
      (is (< max-first 250))))
  
  (testing "Default config (16-bit XY, 16-bit RGB = 10 bytes/pt)"
    (let [max-pts (fragmentation/calculate-max-points-per-fragment 
                   default-config
                   :target-mtu 1400
                   :sequel? true)]
      (is (> max-pts 100))
      (is (< max-pts 180))))
  
  (testing "Compact config (8-bit XY, 8-bit RGB = 6 bytes/pt with NOP padding)"
    (let [max-pts (fragmentation/calculate-max-points-per-fragment
                   compact-config
                   :target-mtu 1400
                   :sequel? true)]
      (is (> max-pts 200))))
  
  (testing "Minimum points enforced"
    (let [max-pts (fragmentation/calculate-max-points-per-fragment 
                   standard-config
                   :target-mtu 50)]
      (is (>= max-pts fragmentation/MIN_POINTS_PER_FRAGMENT)))))

(deftest needs-fragmentation-test
  (testing "Small frame doesn't need fragmentation"
    (let [frame (make-test-frame 100)]
      (is (not (fragmentation/needs-fragmentation? frame standard-config)))))
  
  (testing "Large frame needs fragmentation"
    (let [frame (make-test-frame 500)]
      (is (fragmentation/needs-fragmentation? frame standard-config))))
  
  (testing "Boundary case - exactly at max doesn't need fragmentation"
    (let [max-pts (fragmentation/calculate-max-points-per-fragment 
                   standard-config
                   :target-mtu 1400)
          frame (make-test-frame max-pts)]
      (is (not (fragmentation/needs-fragmentation? frame standard-config)))))
  
  (testing "Boundary case - one over max needs fragmentation"
    (let [max-pts (fragmentation/calculate-max-points-per-fragment 
                   standard-config
                   :target-mtu 1400)
          frame (make-test-frame (inc max-pts))]
      (is (fragmentation/needs-fragmentation? frame standard-config)))))

(deftest fragment-count-test
  (testing "Single fragment for small frames"
    (is (= 1 (fragmentation/fragment-count 100 standard-config))))
  
  (testing "Multiple fragments for large frames"
    (is (> (fragmentation/fragment-count 500 standard-config) 1)))
  
  (testing "Fragment count increases with point count"
    (let [count-500 (fragmentation/fragment-count 500 standard-config)
          count-1000 (fragmentation/fragment-count 1000 standard-config)]
      (is (> count-1000 count-500))))
  
  (testing "Different configs affect fragment count"
    (let [count-standard (fragmentation/fragment-count 1000 standard-config)
          count-default (fragmentation/fragment-count 1000 default-config)]
      (is (> count-default count-standard)))))

(deftest split-frame-into-fragments-test
  (testing "Small frame returns single fragment"
    (let [frame (make-test-frame 100)
          fragments (fragmentation/split-frame-into-fragments frame standard-config)]
      (is (= 1 (count fragments)))
      (is (= frame (first fragments)))))
  
  (testing "Frame split preserves all points"
    (let [frame (make-test-frame 500)
          fragments (fragmentation/split-frame-into-fragments frame standard-config)
          total-points (reduce + (map count fragments))]
      (is (= (count frame) total-points))))
  
  (testing "First fragment is smaller (accounts for config header)"
    (let [frame (make-test-frame 500)
          fragments (fragmentation/split-frame-into-fragments frame standard-config)]
      (when (> (count fragments) 1)
        (is (< (count (first fragments))
               (count (second fragments)))))))
  
  (testing "All fragments are within size limits"
    (let [frame (make-test-frame 1000)
          fragments (fragmentation/split-frame-into-fragments frame standard-config)
          max-first (fragmentation/calculate-max-points-per-fragment
                     standard-config)
          max-sequel (fragmentation/calculate-max-points-per-fragment
                      standard-config :sequel? true)]
      (is (<= (count (first fragments)) max-first))
      (doseq [frag (rest fragments)]
        (is (<= (count frag) max-sequel)))))
  
  (testing "Large frame splits into multiple fragments"
    (let [frame (make-test-frame 1000)
          fragments (fragmentation/split-frame-into-fragments frame standard-config)]
      (is (> (count fragments) 2)))))

(deftest frame->fragmented-packets-test
  (let [buf (stream/create-packet-buffer)
        channel-id 0
        timestamp-us 1000000
        duration-us 16666]
    
    (testing "Small frame produces single packet"
      (let [frame (make-test-frame 100)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)]
        (is (= 1 (count packets)))
        (is (instance? (Class/forName "[B") (first packets)))))
    
    (testing "Large frame produces multiple packets"
      (let [frame (make-test-frame 500)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)]
        (is (> (count packets) 1))
        (doseq [pkt packets]
          (is (instance? (Class/forName "[B") pkt)))))
    
    (testing "First packet has correct chunk type (0x03 for first fragment)"
      (let [frame (make-test-frame 500)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config
                     :include-config? true)
            [first-msg] (wire/decode-all (idn-datagrams/datagrams packets))]
        (is (= stream/CHUNK_TYPE_FRAME_SAMPLES_FIRST (:chunk-type first-msg)))))
    
    (testing "Sequel packets have correct chunk type (0xC0)"
      (let [frame (make-test-frame 500)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)
            sequels (rest (wire/decode-all (idn-datagrams/datagrams packets)))]
        (is (seq sequels))
        (is (every? #(= stream/CHUNK_TYPE_FRAME_SAMPLES_SEQUEL (:chunk-type %)) sequels))))
    
    (testing "Only the last sequel packet has CCLF set, which on a sequel marks the last fragment"
      (let [frame (make-test-frame 500)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config)
            infos (rest (wire/decode-all (idn-datagrams/datagrams packets)))]
        (is (< 2 (count packets)))
        (is (= (concat (repeat (- (count packets) 2) false) [true]) (map :last-fragment? infos)))
        (is (not-any? :has-config? infos) "a sequel carries no configuration")))))

(deftest fragmentation-stats-test
  (testing "Stats for small frame"
    (let [frame (make-test-frame 100)
          stats (fragmentation/fragmentation-stats frame standard-config)]
      (is (= 100 (:point-count stats)))
      (is (not (:needs-fragmentation? stats)))
      (is (= 1 (:fragment-count stats)))
      (is (= [100] (:points-per-fragment stats)))))
  
  (testing "Stats for large frame"
    (let [frame (make-test-frame 500)
          stats (fragmentation/fragmentation-stats frame standard-config)]
      (is (= 500 (:point-count stats)))
      (is (:needs-fragmentation? stats))
      (is (> (:fragment-count stats) 1))
      (is (= 500 (reduce + (:points-per-fragment stats)))))))

(deftest packet-validation-test
  (let [buf (stream/create-packet-buffer)
        channel-id 0
        timestamp-us 1000000
        duration-us 16666]
    
    (testing "All generated packets are valid"
      (let [frame (make-test-frame 500)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config
                     :include-config? true)]
        (is (= [] (wire/check (idn-datagrams/datagrams packets) :skip [:frame]))
            "the fragments keep every rule but :frame: the test frame's first point is lit")))
    
    (testing "Packet sizes are within MTU"
      (let [frame (make-test-frame 1000)
            packets (fragmentation/frame->fragmented-packets 
                     buf frame channel-id timestamp-us duration-us
                     :output-config standard-config
                     :target-mtu 1400)]
        (doseq [pkt packets]
          (is (<= (+ (alength pkt) fragmentation/IDN_HELLO_HEADER_SIZE) 1400)
              (str "Packet too large: " (alength pkt) " bytes")))))))

(deftest edge-cases-test
  (testing "Empty frame"
    (let [buf (stream/create-packet-buffer)
          frame []
          packets (fragmentation/frame->fragmented-packets 
                   buf frame 0 1000000 16666
                   :output-config standard-config)]
      (is (= 1 (count packets)))))
  
  (testing "Very large frame respects max fragments"
    (let [frag-count (fragmentation/fragment-count 10000 standard-config)]
      (is (<= frag-count fragmentation/MAX_FRAGMENTS_PER_FRAME))))

  (testing "Large target MTU is capped at the 0xFF00 message limit"
    (let [buf (stream/create-packet-buffer)
          frame (make-test-frame 10000)
          packets (fragmentation/frame->fragmented-packets
                   buf frame 0 1000000 16666
                   :output-config default-config
                   :target-mtu 100000)]
      (is (> (count packets) 1))
      (doseq [pkt packets]
        (is (<= (alength pkt) stream/MAX_MESSAGE_SIZE)))
      (is (= [] (wire/check (idn-datagrams/datagrams packets) :skip [:frame])))
      (is (some #(> (alength %) 32767) packets)
          "Fragments over 32 KB should encode without throwing")))
  
  (testing "Custom MTU affects fragmentation"
    (let [frame (make-test-frame 300)
          stats-default (fragmentation/fragmentation-stats frame standard-config :target-mtu 1400)
          stats-small (fragmentation/fragmentation-stats frame standard-config :target-mtu 500)]
      (is (>= (:fragment-count stats-small) (:fragment-count stats-default))))))
