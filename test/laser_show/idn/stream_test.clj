(ns laser-show.idn.stream-test
  "The exact IDN bytes for edge values in every layout: what the encoder
   sends for NaN, ±Inf, -0.0, ±1 and just past them, the rounding halves and
   non-double channels, through frame->packet and through a driver session,
   pinned against a golden recorded from the encoder before its writers were
   specialised."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [laser-show.animation.frame :as frame]
            [laser-show.common.timing :as timing]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream])
  (:import [java.nio ByteBuffer]
           [java.security MessageDigest]
           [java.util HexFormat Random]))

(def ^:private golden-file "test-resources/idn/encoder-edge-golden.edn")

(def ^:private configs
  {:xy16-c8 output-config/standard-config
   :xy16-c16 output-config/default-config
   :xy8-c8 output-config/compact-config
   :xy8-c16 (output-config/make-config 16 8)
   :map-xy16-c8 {:color-bit-depth 8 :xy-bit-depth 16}
   :map-xy12-c12 {:color-bit-depth 12 :xy-bit-depth 12}
   :map-xy12-c16 {:color-bit-depth 16 :xy-bit-depth 12}})

(def ^:private edge-values
  (vec (concat
        [##NaN ##Inf ##-Inf -0.0 0.0 1.0 -1.0
         (Math/nextUp 1.0) (Math/nextDown 1.0) (Math/nextUp -1.0) (Math/nextDown -1.0)
         1.5 -1.5 1e300 -1e300 Double/MIN_VALUE 0.5 -0.5 0.25 0.99999999 -0.99999999
         0 1 -1 2 (int 1) (float 0.5) 1/3 0.5M]
        (for [k (range -4 5)] (/ (+ k 0.5) 127.0))
        (for [k [1 2 16383 32766 32767]] (/ (double k) 32767.0))
        (for [k [1 2 16383 32766 32767]] (Math/nextDown (/ (double k) 32767.0)))
        (for [k [1 127 128 254 255]] (/ (double k) 255.0))
        (for [k [1 127 128 254 255]] (Math/nextDown (/ (double k) 255.0)))
        (for [k [1 32767 65534 65535]] (/ (double k) 65535.0))
        (for [k [1 32767 65534 65535]] (Math/nextDown (/ (double k) 65535.0)))
        (for [k [-127 -64 -1 1 64 126]] (+ (/ (double k) 127.0) 1e-12))
        (for [k [-127 -64 -1 1 64 126]] (- (/ (double k) 127.0) 1e-12)))))

(def ^:private edge-frame
  (vec (concat
        (mapcat (fn [v] [[v v v v v] [(- v) v (- v) v (- v)]]) edge-values)
        [[0.5 -0.5 1.0 0.0 0.25 :extra]
         (vector-of :double 0.25 -0.25 0.5 0.5 0.5)
         (subvec [9 9 0.75 -0.75 1.0 0.0 0.5] 2)
         {0 0.5 1 -0.5 2 1.0 3 0.0 4 0.25}])))

(def ^:private small-frame
  [[-0.5 0.5 0.0 0.0 0.0] [0.5 -0.5 1.0 0.5 0.25]])

(defn- random-value [^Random rng]
  (case (.nextInt rng 4)
    0 (nth edge-values (.nextInt rng (count edge-values)))
    1 (- (* 3.0 (.nextDouble rng)) 1.5)
    2 (- (* 2.0 (.nextDouble rng)) 1.0)
    3 (+ (/ (double (- (.nextInt rng 255) 127)) 127.0) (* 1e-12 (- (.nextDouble rng) 0.5)))))

(defn- random-frame [^Random rng n]
  (vec (repeatedly n (fn [] [(random-value rng) (random-value rng) (random-value rng)
                             (random-value rng) (random-value rng)]))))

(def ^:private cut-frame (random-frame (Random. 7) 20000))

(defn- hex [^bytes b]
  (.formatHex (HexFormat/of) b))

(defn- sha256 [byte-arrays]
  (let [md (MessageDigest/getInstance "SHA-256")]
    (doseq [^bytes b byte-arrays]
      (.update md b))
    (hex (.digest md))))

(defn- datagram ^bytes [message sequence]
  (hello/wrap-channel-message message {:sequence sequence}))

(defn- sweep [config configured?]
  (let [rng (Random. 42)
        buf (stream/create-packet-buffer)]
    (sha256 (for [_ (range 200)]
              (let [frame (random-frame rng (.nextInt rng 600))
                    ch (.nextInt rng 64)
                    ts (.nextLong rng)
                    dur (.nextInt rng 0x1000000)
                    sequence (.nextInt rng 65536)]
                (datagram (if configured?
                            (stream/frame->packet-with-config buf frame ch ts dur :output-config config)
                            (stream/frame->packet buf frame ch ts dur :output-config config))
                          sequence))))))

(defn- message-pins [config]
  (let [buf (stream/create-packet-buffer)
        plain (fn [frame ch ts dur & opts]
                (apply stream/frame->packet buf frame ch ts dur :output-config config opts))
        configured (fn [frame ch ts dur & opts]
                     (apply stream/frame->packet-with-config buf frame ch ts dur :output-config config opts))]
    {:plain (hex (datagram (plain edge-frame 0 1000 16666) 0x1234))
     :configured (hex (datagram (configured edge-frame 3 1000 16666) 0x1234))
     :plain-single-scan (hex (datagram (plain small-frame 63 0x1000000005 0x1234567 :single-scan? true) 0xFFFF))
     :configured-close (hex (datagram (configured small-frame 5 0xFFFFFFFF 0
                                                  :service-id 7 :close? true :single-scan? true)
                                      0))
     :plain-empty (hex (datagram (plain [] 1 2000 16666) 1))
     :configured-empty (hex (datagram (configured [] 1 2000 16666) 1))
     :plain-cut (sha256 [(datagram (plain cut-frame 0 1000 16666) 2)])
     :configured-cut (sha256 [(datagram (configured cut-frame 0 1000 16666) 2)])
     :plain-sweep (sweep config false)
     :configured-sweep (sweep config true)}))

(def ^:private session-sends
  [[0 edge-frame] [1 edge-frame] [2 []] [3 cut-frame] [250 small-frame]])

(defn- session-datagrams [config]
  (let [fake (dac/start!)
        clock (atom 0)
        {:keys [open send-frame! close!]} idn-driver/driver]
    (try
      (with-redefs [timing/nanotime (fn ^long [] (long @clock))]
        (let [session (open {:host "127.0.0.1" :port (:port fake) :channel-id 9 :service-id 4
                             :output-config config}
                            {:id :stream-test :scan-rate 25000 :fps 60})]
          (try
            (doseq [[ms frame] session-sends]
              (reset! clock (* (long ms) 1000000))
              (send-frame! session frame nil))
            (finally
              (close! session)))))
      (let [n (+ 2 (count session-sends))]
        (dac/wait-for! #(= n (count @(:received fake))) 2000))
      (mapv :bytes @(:received fake))
      (finally
        (dac/stop! fake)))))

(defn- session-pins [config]
  (mapv (fn [^bytes b] (sha256 [b])) (session-datagrams config)))

(defn- encoder-pins []
  (into (sorted-map)
        (for [[k config] configs]
          [k (assoc (message-pins config) :session (session-pins config))])))

(defn record-encoder-edge-golden!
  "Write encoder-edge-golden.edn from today's encoder, when a change means
   the wire bytes to differ."
  []
  (io/make-parents golden-file)
  (with-open [w (io/writer golden-file)]
    (binding [*out* w
              *print-namespace-maps* false]
      (println ";; The IDN bytes for edge values in every layout, from")
      (println ";; (laser-show.idn.stream-test/record-encoder-edge-golden!): datagrams as hex,")
      (println ";; the long frame, the seeded sweeps and the session's datagrams as SHA-256.")
      (pprint/pprint (encoder-pins)))))

(deftest every-layout-edge-values-match-the-golden-test
  (let [golden (edn/read-string (slurp golden-file))
        now (encoder-pins)]
    (is (= (set (keys golden)) (set (keys now))) "every layout")
    (doseq [[config pins] golden
            [pin expected] pins]
      (testing (str config " " pin)
        (is (= expected (get-in now [config pin])))))))

(deftest writer-is-chosen-once-per-session-test
  (let [chosen (atom 0)
        point-writer stream/point-writer]
    (with-redefs [stream/point-writer (fn [config]
                                        (swap! chosen inc)
                                        (point-writer config))]
      (let [sent (session-datagrams output-config/standard-config)]
        (is (= (+ 2 (count session-sends)) (count sent)) "every frame and the close pair went out")
        (is (= 1 @chosen) "the session's open chose it, and no frame did")))))

(deftest a-point-writer-refuses-a-point-outside-its-frame-test
  (let [f (frame/take (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0] [0.5 0.6 1.0 1.0 1.0]]) 2)]
    (doseq [config [output-config/standard-config output-config/default-config output-config/compact-config (output-config/make-config 16 8)]
            :let [write (stream/point-writer config)]]
      (is (some? (write (ByteBuffer/allocate 16) f 1)))
      (doseq [i [-1 2]]
        (is (thrown-with-msg? IndexOutOfBoundsException #"Point -?\d of a frame of 2" (write (ByteBuffer/allocate 16) f i))
            (str "point " i ", the array running on past the frame's two"))))))
