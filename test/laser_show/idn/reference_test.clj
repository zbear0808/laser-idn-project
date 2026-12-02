(ns laser-show.idn.reference-test
  "Our IDN decoders, and the encoder where it sends the same format, against
   bytes other people's IDN software and hardware sent (agent practices 07
   §5.2). The fixtures are UDP payloads cut from the Uni Bonn Wireshark
   traces, and each must decode to what the traces' document shows (Matthias
   Frank, \"Understanding IDN: Looking at Wireshark Traces\", 2021-05-26).
   Sources, frames and SHA-256s: test-resources/idn-reference/README.md.

   Every expected value is a literal: from the trace, the document, the specs
   (docs/ILDA-IDN-Stream-rev002.pdf, docs/IDN-Hello-2022-03-27-draft.pdf) or
   Wireshark's IDN dissector (epan/dissectors/packet-idn.c), never one of the
   encoder's constants. The fixtures and these literals come from outside
   this repo: don't edit, regenerate or loosen them to make a test pass; stop
   and report the mismatch. A commit that changes them carries an
   Oracle-change: trailer.

   Where a trace breaks a spec, the test records that producer's deviation
   (plans/2026-12-02-idn-conformance/00-overview.md@40257272); where the traces and
   this repo differ, the difference is an open question in
   plans/2026-12-01-agent-practices-review/as-built/d1.md@40257272. Neither is a
   tolerance here."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.idn.fake-dac :as dac]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as oc]
            [laser-show.idn.stream :as stream])
  (:import [java.nio.file Files]
           [java.security MessageDigest]))

(def ^:private dir "test-resources/idn-reference")

(def ^:private sha-256
  "Each fixture's SHA-256, as cut from the traces on 2026-12-01."
  {"discrete-mode-121.bin" "125831b32f6e7b30f896549c3fc159e9b146c20f518001791a6ce081798e008a"
   "discrete-mode-123.bin" "858c5ba53aef40ba6ef89d5f941fbbe154cc69953c41439890f3c9205f70865e"
   "discrete-mode-125.bin" "3d8d090c14a065b8845701e163e59f3fc2752687d85024b85182696168be44ab"
   "discrete-mode-127.bin" "1930c758e91e7fcbc275bda76a03b30d2ab85b14c40e0050a21abc2c609ff2b8"
   "scan-single-9.bin" "b609378cd8125ef055666fd3442fcddaa300e9b0132247a68917f74b9b93b3e3"
   "scan-single-54.bin" "39150589f38936efacd4563f727a8dd23d0d055c223e44a6b29115bcffc33a10"
   "scan-multiple-17.bin" "43c636ca029c88ccc386355241af90f7906d137444a0bcb6f3b2eab0e5b938d0"})

(defn- fixture ^bytes [name]
  (Files/readAllBytes (.toPath (io/file dir name))))

(defn- hex-sha-256 [^bytes b]
  (apply str (map #(format "%02x" (bit-and (long %) 0xFF))
                  (.digest (MessageDigest/getInstance "SHA-256") b))))

(defn- datagram
  "A fixture as the fake DAC records it, from the trace's sender port."
  [name]
  {:port 40119 :ns 0 :bytes (fixture name)})

(defn- signed-16 [v] (if (>= (long v) 0x8000) (- (long v) 0x10000) v))


(deftest fixtures-are-as-fetched-test
  (testing "each fixture is the one fetched, octet for octet"
    (doseq [[name sum] sha-256]
      (is (= sum (hex-sha-256 (fixture name))) name)))
  (testing "no file is there that the list doesn't have"
    (is (= (conj (set (keys sha-256)) "README.md")
           (set (remove #(str/starts-with? % ".") (.list (io/file dir)))))))
  (testing "the README gives each one's SHA-256"
    (let [readme (slurp (io/file dir "README.md"))]
      (doseq [[name sum] sha-256]
        (is (str/includes? readme sum) name)))))


;; IDN-laser-discrete-mode.pcapng: frames of 404 samples from one producer

(def ^:private first-ten-as-printed
  "Frame 121's first ten samples, X Y R G B, as page 7 prints them. Wireshark
   shows the 16-bit X and Y words unsigned; they are signed (Stream §3.4.7)."
  [[51216 63104 0 0 0]
   [51216 63424 0 0 0]
   [51472 63936 0 0 0]
   [51784 64224 0 0 0]
   [52200 64512 255 64 64]
   [52608 64704 255 64 64]
   [52608 64704 255 64 64]
   [52608 64704 255 64 64]
   [53072 64320 255 64 64]
   [53408 64304 255 64 64]])

(def ^:private header-keys
  [:cmd :seq :channel-id :has-config? :chunk-type :timestamp :service-id :service-mode :close? :duration-us :once?])

(deftest discrete-frame-with-its-configuration-test
  (let [[msg] (dac/decode-all [(datagram "discrete-mode-121.bin")])]
    (testing "the headers, as pages 6 and 7 show them"
      (is (= {:cmd 0x40            ; Hello §2.1: realtime channel message, IDNCMD_MESSAGE
              :seq 270
              :channel-id 0        ; CNL 0xC0: a channel message with its configuration, channel 0 (Stream §2.1)
              :has-config? true
              :chunk-type 0x02     ; Stream §2.1: frame samples, the entire chunk, IDNCT_LP_FRAME_CHUNK
              :timestamp 198175654
              :service-id 1
              :service-mode 0x02   ; Stream §2.2: laser projector graphic, discrete, IDNSM_LP_GRAPHIC_DISC
              :close? false
              :duration-us 13433
              :once? false}
             (select-keys msg header-keys))))
    (testing "SCWC 4, eight tags: X P Y P R G B VOID (Stream §3.4.2, §3.4.5, §3.4.7, §3.4.11; IDNTAG_COORD_X, IDNTAG_PRECISION, IDNTAG_COORD_Y, IDNTAG_COLOR_RED, _GREEN, _BLUE)"
      (is (= [0x4200 0x4010 0x4210 0x4010 0x527E 0x5214 0x51CC 0x0000] (:tags msg))))
    (testing "404 samples of 7 octets, the first ten as page 7 prints them"
      (is (= 404 (count (:samples msg))))
      (is (= (mapv (fn [[x y r g b]] [(signed-16 x) (signed-16 y) r g b]) first-ten-as-printed)
             (subvec (:samples msg) 0 10))))
    (testing "the first sample is dark (Stream §6.2)"
      (is (= [0 0 0] (subvec (first (:samples msg)) 2 5))))))

(deftest discrete-frame-without-a-configuration-test
  (let [[_ msg] (dac/decode-all (mapv datagram ["discrete-mode-121.bin" "discrete-mode-123.bin"]))]
    (is (= {:cmd 0x40 :seq 271 :channel-id 0 :has-config? false :chunk-type 0x02
            :timestamp 198276634 :duration-us 13433 :once? false}
           (select-keys msg header-keys)))
    (testing "its samples are read with frame 121's configuration"
      (is (= 404 (count (:samples msg))))
      (is (= [0 0 0] (subvec (first (:samples msg)) 2 5))))))

(deftest a-real-producers-stream-test
  (let [datagrams (mapv datagram ["discrete-mode-121.bin" "discrete-mode-123.bin"
                                  "discrete-mode-125.bin" "discrete-mode-127.bin"])
        msgs (dac/decode-all datagrams)]
    (testing "one sequence number more each time (Hello §6), and rising timestamps (Stream §2.1)"
      (is (= [270 271 272 273] (map :seq msgs)))
      (is (apply < (map :timestamp msgs))))
    (testing "the configuration comes with every third message, 301 680 µs apart"
      (is (= [true false false true] (map :has-config? msgs)))
      (is (= 301680 (- (long (:timestamp (nth msgs 3))) (long (:timestamp (nth msgs 0)))))))
    (testing "dac/check finds that and nothing else: Stream §2.2 says the configuration SHALL be
              present every 200 or 250 ms on unreliable links, from one to the next. This
              producer's deviation, recorded, not a tolerance: the rule stays 250 ms
              (plans/2026-12-02-idn-conformance/00-overview.md@40257272, C2)"
      (let [found (dac/check datagrams)]
        (is (= [{:rule :config :port 40119 :seq 273}] (mapv #(select-keys % [:rule :port :seq]) found)))
        (is (str/includes? (str (:detail (first found))) "301680"))))))

(deftest encoder-writes-what-the-producer-wrote-test
  ;; The trace's frames are 16-bit X and Y and 8-bit R, G and B, the format of
  ;; Stream §3.4.11 and our standard-config: encode a frame the same way and
  ;; compare what the two put on the wire
  (let [^bytes ours (hello/wrap-channel-message
                     (stream/frame->packet-with-config (stream/create-packet-buffer)
                                                       [[0.0 0.0 0.0 0.0 0.0] [0.5 -0.5 1.0 0.25 0.25]]
                                                       0 198175654 13433
                                                       :service-id 1 :output-config oc/standard-config)
                     {:sequence 270})
        [theirs mine] (dac/decode-all [(datagram "discrete-mode-121.bin") {:port 1 :ns 0 :bytes ours}])
        same-keys [:cmd :channel-id :has-config? :chunk-type :service-id :service-mode :close? :once?]]
    (testing "the same command, channel, chunk type, service and mode"
      (is (= (select-keys theirs same-keys) (select-keys mine same-keys))))
    (testing "the same CNL and CFL octets: 0xC0, and Routing alone (Stream §2.1, §2.2)"
      (is (= [0xC0 0x01] [(bit-and (aget ours 6) 0xFF) (bit-and (aget ours 13) 0xFF)])))
    (testing "the same words for X, Y, red, green and blue, in the same order"
      (is (= (take 7 (:tags theirs)) (take 7 (:tags mine)))))
    (testing "the eighth word pads the array to 32 bits: VOID, no octet (Stream §3.4.2), or NOP, one
              ignored octet (§3.4.5). The producer sends VOID and 7-octet samples (as-built d1)"
      (is (= 0x0000 (nth (:tags theirs) 7)))
      (is (contains? #{0x0000 0x4000} (nth (:tags mine) 7))))
    (testing "the producer's duration is ours: 404 samples at its 30 000 pts/s (page 7) take
              13 433 µs, the first sample untimed (Stream §6.2)"
      (is (= 13433 (stream/scan-duration-us 404 30000))))))


;; IDN-scan-single-service-units.pcapng and IDN-scan-multiple-service-units.pcapng

(deftest scan-response-test
  (let [b (fixture "scan-single-9.bin")
        parsed (hello/parse-scan-response b)]
    (testing "a scan response (Hello §2.1, IDNCMD_SCAN_RESPONSE), client group 0, sequence 0"
      (is (= [0x11 0 0] ((juxt :command :client-group :sequence) (hello/parse-packet-header b)))))
    (testing "as page 8 shows it"
      (is (= 40 (:struct-size parsed)) "Hello §4.1.2: 40 octets")
      (is (= {:major 0 :minor 1} (:protocol-version parsed)) "0x01, version 0.1 (Hello §1.4)")
      (is (= {:malfunction false :offline false :excluded false :occupied false :realtime true}
             (:status parsed))
          "0x01: RT alone (Hello §4.1.2)")
      (is (= "07 01 00 04 A3 93 DB FB 00 00 00 00 00 00 00 00" (:unit-id parsed))
          "7 octets: category 0x01, the EUI-48 00:04:A3:93:DB:FB, then zeros (Hello §4.1.2)")
      (is (= "Graphics1" (:host-name parsed))
          "the name ends where its zero padding begins (Hello §4.1.2)"))))

(deftest service-map-test
  (testing "a unit with one service, Center (page 9)"
    (let [b (fixture "scan-single-54.bin")
          parsed (hello/parse-service-map-response b)]
      (is (= [0x13 0 1] ((juxt :command :client-group :sequence) (hello/parse-packet-header b)))
          "a service map response (Hello §2.1, IDNCMD_SERVICEMAP_RESPONSE) to request 1")
      (is (= {:struct-size 4 :entry-size 24 :relay-count 0 :service-count 1 :relays []}
             (dissoc parsed :services))
          "Hello §4.2.2, §4.2.3")
      (is (= [{:service-id 1 :service-type 0x80 :flags {:default-service false} :relay-number 0 :name "Center"}]
             (:services parsed))
          "type 0x80, a standard laser projector (Stream §1.2)")
      (is (= (:services parsed) (hello/filter-laser-services (:services parsed))) "a laser output")))
  (testing "a unit with ten (page 10), each of type 0x01"
    (let [parsed (hello/parse-service-map-response (fixture "scan-multiple-17.bin"))]
      (is (= [4 24 0 10] ((juxt :struct-size :entry-size :relay-count :service-count) parsed)))
      (is (= (range 1 11) (map :service-id (:services parsed))))
      (is (= (repeat 10 0x01) (map :service-type (:services parsed))))
      (is (= ["Left 3" "Left 2" "Left 1" "Center" "Right 1" "Right 2" "Right 3"
              "Graphic 1 (Graphic)" "Graphic 2 (Graphic)" "Graphic 3 (Graphic)"]
             (map :name (:services parsed))))
      (is (= (:services parsed) (hello/filter-laser-services (:services parsed)))
          "each a laser output: Stream rev 002 defined the service types (§1.2, §7.2), and a unit
           made before it says 0x01 (Hello §4.2.3 leaves the types to IDN-Stream)"))))
