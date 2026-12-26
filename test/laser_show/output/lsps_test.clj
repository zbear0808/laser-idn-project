(ns laser-show.output.lsps-test
  "The built-in :lsps driver,
   called directly through :open, :send-frame! and :close!, and received on
   loopback by laser-show.output.lsps-receiver."
  {:clj-kondo/config '{:lint-as {laser-show.output.lsps-receiver/with-receiver clojure.core/let
                                 laser-show.output.lsps-test/with-session clojure.core/let}}}
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.idn.stream :as stream]
            [laser-show.output.driver :as driver]
            [laser-show.output.lsps :as lsps]
            [laser-show.output.lsps-receiver :as rx :refer [with-receiver]]
            [laser-show.test-support.retained :as retained])
  (:import [java.net DatagramPacket DatagramSocket InetAddress SocketException]
           [java.nio ByteBuffer]
           [java.util.concurrent CountDownLatch TimeUnit]
           [java.util.concurrent.locks ReentrantLock]))

(def ^:private ctx {:id :projector-test :scan-rate 25000 :fps 60})

(defn- open!
  ([receiver] (open! receiver {} {}))
  ([receiver config] (open! receiver config {}))
  ([receiver config ctx-overrides]
   ((:open lsps/driver) (merge {:host "127.0.0.1" :port (:port receiver)} config)
                        (merge ctx ctx-overrides))))

(defn- send! [session points] ((:send-frame! lsps/driver) session (frame/from-vectors points) nil))

(defn- close! [session] ((:close! lsps/driver) session))

(defmacro ^:private with-session
  [[name init] & body]
  `(let [~name ~init]
     (try
       ~@body
       (finally
         (when-not @(:closed? ~name) (close! ~name))))))

(defn- hex->ints [s]
  (mapv #(Integer/parseInt % 16) (re-seq #"[0-9A-F]{2}" s)))

(defn- frame-of
  [n]
  (vec (for [i (range n)]
         (if (zero? i)
           [-1.0 0.0 0.0 0.0 0.0]
           [(- (* 2.0 (/ i (max 1 (dec n)))) 1.0) 0.25 1.0 0.0 0.0]))))

(def ^:private hand-points
  [[[0 0 0 0 0] [0 0 0 0 0]]
   [[0.5 -0.5 1 0 0] [16384 -16384 65535 0 0]]
   [[1 1 0 0 1] [32767 32767 0 0 65535]]
   [[-1 -1 0.5 0.5 0.5] [-32767 -32767 32768 32768 32768]]
   [[0.25 -0.25 0.2 0 0] [8192 -8192 13107 0 0]]
   [[2.0 -2.0 1.5 -0.5 0] [32767 -32767 65535 0 0]]])

(defn- hand-frame [n] (vec (take n (cycle (map first hand-points)))))

(defn- hand-wire [n] (vec (take n (cycle (map second hand-points)))))

(defn- datagram
  ^bytes [[flags sq frame total index n duration-us] points]
  (let [buf (ByteBuffer/allocate (+ 24 (* 10 (count points))))]
    (.put buf (.getBytes "LSPS" "US-ASCII"))
    (.put buf (byte 1))
    (.put buf (unchecked-byte flags))
    (doseq [v [sq frame total index n]] (.putShort buf (unchecked-short v)))
    (.putInt buf (unchecked-int duration-us))
    (.putInt buf 0)
    (doseq [p points v p] (.putShort buf (unchecked-short v)))
    (.array buf)))

(defn- pkt [header points] (rx/decode (datagram header points)))

(deftest lsps-driver-is-registered-test
  (is (= [] (driver/validate lsps/driver)))
  (is (identical? lsps/driver (driver/lookup :lsps)) "requiring the registry registers it")
  (is (= {:id :lsps :name "LSPS point stream (UDP)" :short-name "LSPS" :transport :network :fields (:fields lsps/driver)
          :capabilities {:scan-rate {:min stream/MIN_SCAN_RATE :max stream/MAX_SCAN_RATE
                                     :default stream/DEFAULT_SCAN_RATE}
                         :max-points-per-frame 65535}
          :discover? false :buffered? true :addon nil}
         (get (driver/descriptors) :lsps)))
  (is (= [:lsps {:host "h" :port 7266 :max-packet-bytes 1400 :listen-replies? false}]
         (driver/projector-config {:driver :lsps :driver-config {:host "h" :port 7266}}))
      "the projector's config: the field defaults filled in")
  (is (= {:port 7266 :max-packet-bytes 1400 :listen-replies? false} (driver/field-defaults (:fields lsps/driver))))
  (is (= "127.0.0.1:7266" ((:describe lsps/driver) {:host "127.0.0.1" :port 7266})))
  (is (= "bridge.local:7266" ((:describe lsps/driver) {:host "bridge.local"})) "the default port"))

(deftest three-point-frame-bytes-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (reset! (:next-sequence session) 41)
      (reset! (:next-frame session) 7)
      (is (= {:transfers 1 :duration-us 80}
             (send! session [[0 0 0 0 0] [0.5 -0.5 1 0 0] [1 1 0 0 1]])))
      (rx/wait-for-packets! receiver 1)
      (is (= [(hex->ints (str "4C 53 50 53 01 01 00 29 00 07 00 03 00 00 00 03 00 00 00 50 00 00 00 00"
                              "0000 0000 0000 0000 0000"
                              "4000 C000 FFFF 0000 0000"
                              "7FFF 7FFF 0000 0000 FFFF"))]
             (rx/raw receiver))
          "three points, byte for byte: one 54-byte packet, pushed, so present in 0 µs"))))

(deftest large-frame-splits-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (let [frame (hand-frame 600)]
        (is (= {:transfers 5 :duration-us 23960} (send! session frame)))
        (let [packets (rx/wait-for-packets! receiver 5)]
          (is (= [[0x00 0 137] [0x00 137 137] [0x00 274 137] [0x00 411 137] [0x01 548 52]]
                 (mapv (juxt :flags :index :count) packets))
              "600 points in five packets of at most 137")
          (is (every? #(= [600 23960 0] ((juxt :total :duration-us :frame) %)) packets))
          (is (= [0 1 2 3 4] (map :sequence packets)))
          (is (= [1394 1394 1394 1394 544] (map :size packets)))
          (is (= (mapv hex->ints ["4C 53 50 53 01 00 00 00 00 00 02 58 00 00 00 89 00 00 5D 98 00 00 00 00"
                                  "4C 53 50 53 01 00 00 01 00 00 02 58 00 89 00 89 00 00 5D 98 00 00 00 00"
                                  "4C 53 50 53 01 00 00 02 00 00 02 58 01 12 00 89 00 00 5D 98 00 00 00 00"
                                  "4C 53 50 53 01 00 00 03 00 00 02 58 01 9B 00 89 00 00 5D 98 00 00 00 00"
                                  "4C 53 50 53 01 01 00 04 00 00 02 58 02 24 00 34 00 00 5D 98 00 00 00 00"])
                 (mapv #(subvec % 0 24) (rx/raw receiver)))
              "the five headers, byte for byte")
          (is (= (hex->ints (str "0000 0000 0000 0000 0000"
                                 "4000 C000 FFFF 0000 0000"
                                 "7FFF 7FFF 0000 0000 FFFF"
                                 "8001 8001 8000 8000 8000"
                                 "2000 E000 3333 0000 0000"
                                 "7FFF 8001 FFFF 0000 0000"))
                 (subvec (first (rx/raw receiver)) 24 84))
              "the points: round half away from zero, clamped")
          (is (= [] (rx/violations packets 1400)))
          (is (= [{:frame 0 :total 600 :duration-us 23960 :points (hand-wire 600)}]
                 (rx/frames packets))
              "L-4: the points in order"))))))

(deftest empty-frame-is-one-dark-packet-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (is (= {:transfers 1 :duration-us 16666} (send! session [])))
      (let [[p :as packets] (rx/wait-for-packets! receiver 1)]
        (is (= 1 (count packets)))
        (is (= {:flags 0x01 :total 0 :index 0 :count 0 :duration-us 16666 :size 24 :points [] :frame 0}
               (select-keys p [:flags :total :index :count :duration-us :size :points :frame]))
            "an empty frame: go dark, lasting a frame interval at 60 fps")
        (is (= [(hex->ints "4C 53 50 53 01 01 00 00 00 00 00 00 00 00 00 00 00 00 41 1A 00 00 00 00")] (rx/raw receiver))
            "the empty frame, byte for byte"))))
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver {} {:fps 30})]
      (is (= {:transfers 1 :duration-us 33333} (send! session [])) "at 30 fps"))))

(deftest close-packet-bytes-test
  (with-receiver [receiver (rx/start!)]
    (close! (open! receiver))
    (rx/wait-for-packets! receiver 1)
    (is (= [(hex->ints "4C 53 50 53 01 02 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00")] (rx/raw receiver))
        "the CLOSE packet, byte for byte: a stream that sent nothing else")))

(deftest stop-sends-close-test
  (with-receiver [receiver (rx/start!)]
    (let [session (open! receiver)]
      (send! session (frame-of 3))
      (send! session [])
      (close! session)
      (let [packets (rx/wait-for-packets! receiver 3)
            p (last packets)]
        (is (= 3 (count packets)))
        (is (= {:flags 0x02 :close? true :last? false :sequence 2 :frame 0 :total 0 :index 0 :count 0
                :duration-us 0 :size 24}
               (select-keys p [:flags :close? :last? :sequence :frame :total :index :count :duration-us :size]))
            "the CLOSE packet, numbered after the frames")
        (is (= [] (rx/violations packets 1400))))
      (is (.isClosed ^DatagramSocket (:socket session)) "then the socket is closed")
      (is (thrown? Exception (send! session (frame-of 3))) "nothing is sent after close!")
      (close! session)
      (is (= 3 (count @(:received receiver))) "a second close! sends nothing"))))

(deftest a-new-session-starts-its-own-sequence-test
  (testing "after a CLOSE (a restart, a new port, an undo) the next session counts from 0: L-2 holds per stream"
    (with-receiver [receiver (rx/start!)]
      (let [first-session (open! receiver)]
        (send! first-session (frame-of 3))
        (close! first-session))
      (let [second-session (open! receiver)]
        (send! second-session (frame-of 3))
        (close! second-session))
      (let [packets (rx/wait-for-packets! receiver 4)]
        (is (= [[0 false] [1 true] [0 false] [1 true]] (mapv (juxt :sequence :close?) packets)))
        (is (= [] (rx/violations packets 1400)))
        (is (= [{:rule :sequence :sequence 0 :packet 1 :detail "0, expected 1"}]
               (filterv #(= :sequence (:rule %)) (rx/violations [(first packets) (nth packets 2)] 1400)))
            "a sequence that starts again without a CLOSE still breaks L-2")))))

(deftest close-while-a-send-is-stuck-test
  (testing "C-4: a send stuck on the streaming thread holds the session's send lock;
            close! doesn't wait for it, closes the socket and still says CLOSE"
    (with-receiver [receiver (rx/start!)]
      (let [session (open! receiver)
            locked (CountDownLatch. 1)
            release (CountDownLatch. 1)
            stuck (future
                    (let [^ReentrantLock lock (:lock session)]
                      (.lock lock)
                      (try
                        (.countDown locked)
                        (.await release 5 TimeUnit/SECONDS)
                        (finally
                          (.unlock lock)))))]
        (try
          (.await locked 1 TimeUnit/SECONDS)
          (let [t0 (System/nanoTime)]
            (close! session)
            (is (< (/ (- (System/nanoTime) t0) 1e6) 400) "close! returns well within CLOSE_MS (500 ms)"))
          (is (.isClosed ^DatagramSocket (:socket session)))
          (let [[p] (rx/wait-for-packets! receiver 1)]
            (is (:close? p) "the CLOSE packet arrives anyway")
            (is (= 0 (:sequence p))))
          (finally
            (.countDown release)
            @stuck))))))

(deftest sequence-wraps-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (reset! (:next-sequence session) 0xFFFE)
      (reset! (:next-frame session) 0xFFFF)
      (is (= 3 (:transfers (send! session (frame-of 300)))))
      (send! session [])
      (close! session)
      (let [packets (rx/wait-for-packets! receiver 5)]
        (is (= [0xFFFE 0xFFFF 0 1 2] (map :sequence packets)) "L-2, close included")
        (is (= [0xFFFF 0xFFFF 0xFFFF 0] (map :frame (butlast packets))) "the frame number wraps too")
        (is (= [] (rx/violations packets 1400)))))))

(deftest duration-follows-scan-rate-test
  (doseq [[rate n expected] [[25000 600 23960] [30000 601 20000] [100000 2 10] [1000 3 2000] [25000 2 40]]]
    (with-receiver [receiver (rx/start!)]
      (with-session [session (open! receiver {} {:scan-rate rate})]
        (let [{:keys [transfers duration-us]} (send! session (frame-of n))
              packets (rx/wait-for-packets! receiver transfers)]
          (is (= expected duration-us) (str n " points at " rate))
          (is (= transfers (count packets)))
          (is (every? #(= expected (:duration-us %)) packets)))))))

(deftest frame-is-cut-at-65535-points-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver {:max-packet-bytes 65507})]
      (let [frame (hand-frame 70000)
            {:keys [transfers duration-us]} (send! session frame)
            packets (rx/wait-for-packets! receiver 11)]
        (is (= 11 transfers) "6,548 points a packet")
        (is (= 2621360 duration-us) "the duration counts only what was sent: 65,534 / 25,000 s")
        (is (= 11 (count packets)))
        (is (every? #(= 65535 (:total %)) packets))
        (is (= [] (rx/violations packets 65507)))
        (is (= (conj (hand-wire 65534) [16384 -16384 0 0 0]) (:points (first (rx/frames packets))))
            "F-5 (C-12): the frame's first 65,534 points, then a dark copy of the last (point 65,533, the cycle's second), so the cut ends on a hold")))))

(deftest duration-uses-all-32-bits-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver {:max-packet-bytes 65507} {:scan-rate 1000})]
      (let [{:keys [transfers duration-us]} (send! session (hand-frame 65535))]
        (is (= 65534000 duration-us) "65,534 / 1,000 s, past IDN's 24-bit 0xFFFFFF")
        (let [packets (rx/wait-for-packets! receiver transfers)]
          (is (= 11 transfers (count packets)))
          (is (every? #(= 65534000 (:duration-us %)) packets)))))))

(deftest packets-never-exceed-max-size-test
  (testing "L-1 to L-3 over 64 random frame sizes and packet sizes"
    (let [rng (java.util.Random. 20261120)]
      (with-receiver [receiver (rx/start!)]
        (dotimes [_ 64]
          (let [mpb (+ 120 (.nextInt rng (if (.nextBoolean rng) 200 9000)))
                n (let [k (.nextInt rng 2000)] (if (= 1 k) 2 k))
                per-packet (quot (- mpb 24) 10)
                before (count @(:received receiver))
                session (open! receiver {:max-packet-bytes mpb})
                {:keys [transfers]} (send! session (frame-of n))
                expected (max 1 (long (Math/ceil (/ n (double per-packet)))))]
            (close! session)
            (is (= expected transfers) (str n " points in " mpb "-byte packets"))
            (rx/wait-for! #(>= (count @(:received receiver)) (+ before transfers 1)) 2000)
            (let [packets (subvec (rx/packets receiver) before (+ before transfers 1))]
              (is (= [] (rx/violations packets mpb)) (str n " points in " mpb "-byte packets, then CLOSE"))
              (is (every? #(<= (:count %) per-packet) packets))
              (is (= n (reduce + (map :count packets))))
              (is (:close? (peek packets))))))))))

(deftest open-checks-its-config-test
  (with-receiver [receiver (rx/start!)]
    (doseq [[config message] [[{:host nil} #"needs a host"]
                              [{:host "  "} #"needs a host"]
                              [{:port 0} #"port must be 1–65535"]
                              [{:port "7266"} #"port must be 1–65535"]
                              [{:max-packet-bytes 119} #"packet size must be 120–65507"]
                              [{:max-packet-bytes 65508} #"packet size must be 120–65507"]
                              [{:host "no-such-host.invalid"} #"can't find host no-such-host.invalid"]]]
      (is (thrown-with-msg? clojure.lang.ExceptionInfo message (open! receiver config)) (pr-str config))))
  (testing "the defaults, and the host resolved once, at open"
    (let [session ((:open lsps/driver) {:host " 127.0.0.1 "} ctx)]
      (try
        (is (= 7266 (:port session)))
        (is (= 137 (:points-per-packet session)))
        (is (= "127.0.0.1" (.getHostAddress ^java.net.InetAddress (:address session))))
        (finally
          (close! session))))))

(deftest decode-reads-example-1-test
  (is (= {:flags 0x01 :last? true :close? false :sequence 41 :frame 7 :total 3 :index 0 :count 3
          :duration-us 80 :present-in-us 0 :size 54 :points [[0 0 0 0 0] [16384 -16384 65535 0 0] [32767 32767 0 0 65535]]}
         (rx/decode (byte-array (map unchecked-byte
                                     (hex->ints (str "4C 53 50 53 01 01 00 29 00 07 00 03 00 00 00 03 00 00 00 50 00 00 00 00"
                                                     "0000 0000 0000 0000 0000"
                                                     "4000 C000 FFFF 0000 0000"
                                                     "7FFF 7FFF 0000 0000 FFFF")))))))
  (is (= 0xFFFFFFFF (:duration-us (pkt [1 0 0 0 0 0 -1] []))) "the duration is unsigned"))

(deftest decode-rejects-what-it-cannot-read-test
  (let [example (datagram [1 0 0 2 0 2 40] [[0 0 0 0 0] [100 100 1 1 1]])
        rule (comp :rule :violation rx/decode byte-array)]
    (is (= {:size 0 :violation {:rule :short :detail "0 bytes, shorter than the 24-byte header"}}
           (rx/decode (byte-array 0))))
    (is (= :short (rule (take 23 example))))
    (is (= :length (rule (take 30 example))) "a datagram cut inside its points")
    (is (= :length (rule (concat example [0 0]))) "bytes past the header's count")
    (is (= :length (rule (concat example (repeat 10 0)))) "a whole point more than the count")
    (is (= :magic (rule (.getBytes "GET / HTTP/1.1\r\nHost: x\r\n" "US-ASCII"))))
    (is (= :version (rule (assoc (vec example) 4 2))))
    (is (nil? (:points (rx/decode (byte-array (take 30 example))))))
    (let [rng (java.util.Random. 20261213)]
      (dotimes [_ 500]
        (let [b (byte-array (.nextInt rng 80))]
          (.nextBytes rng b)
          (when (and (< 5 (alength b)) (.nextBoolean rng))
            (System/arraycopy (byte-array (map unchecked-byte [0x4C 0x53 0x50 0x53 1])) 0 b 0 5))
          (let [p (rx/decode b)]
            (is (or (:violation p) (= (alength b) (+ 24 (* 10 (count (:points p))))))
                (str "garbage never throws: " (vec b)))))))))

(deftest violations-name-each-rule-test
  (let [two [[0 0 0 0 0] [1 1 1 1 1]]
        rules (fn rules
                ([ps] (rules ps 1400))
                ([ps mpb] (set (map :rule (rx/violations ps mpb)))))]
    (is (= #{} (rules [(pkt [1 0 0 2 0 2 40] two) (pkt [1 1 1 0 0 0 16666] []) (pkt [2 2 0 0 0 0 0] [])
                       (pkt [1 0 0 0 0 0 16666] [])]))
        "a frame, an empty frame, CLOSE, and a new stream from 0")
    (is (= #{} (rules [(pkt [1 0xFFFF 0xFFFF 0 0 0 1] []) (pkt [1 0 0 0 0 0 1] [])])) "both counters wrap at 16 bits")
    (is (= #{} (rules [(pkt [0 9 4 4 0 2 60] two) (pkt [1 10 4 4 2 2 60] two)]))
        "a receiver that starts mid-stream takes the first numbers it sees")
    (is (= #{:sequence} (rules [(pkt [1 0 0 0 0 0 1] []) (pkt [1 2 1 0 0 0 1] [])])) "L-2: a gap")
    (is (= #{:sequence} (rules [(pkt [1 0 0 0 0 0 1] []) (pkt [1 0 1 0 0 0 1] [])])) "L-2: a repeat")
    (is (= #{:sequence} (rules [(pkt [2 0 0 0 0 0 0] []) (pkt [1 5 0 0 0 0 1] [])])) "L-2: not 0 after CLOSE")
    (is (= #{:frame-number} (rules [(pkt [1 0 0 0 0 0 1] []) (pkt [1 1 2 0 0 0 1] [])])) "a frame number skipped")
    (is (= #{:frame-number} (rules [(pkt [2 0 0 0 0 0 0] []) (pkt [1 0 3 0 0 0 1] [])])) "not frame 0 after CLOSE")
    (is (= #{:frame-number} (rules [(pkt [0 0 0 4 0 2 60] two) (pkt [1 1 1 4 2 2 60] two)]))
        "one frame's packets carry one number")
    (is (= #{:duration} (rules [(pkt [0 0 0 4 0 2 60] two) (pkt [1 1 0 4 2 2 61] two)])) "duration changes in a frame")
    (is (= #{:duration} (rules [(pkt [1 0 0 2 0 2 0] two)])) "a duration under 1 µs")
    (is (= #{:total} (rules [(pkt [0 0 0 4 0 2 60] two) (pkt [1 1 0 5 2 2 60] two)])) "the total changes in a frame")
    (is (= #{:last} (rules [(pkt [1 0 0 4 0 2 60] two)])) "L-1: LAST before the total")
    (is (= #{:last} (rules [(pkt [0 0 0 2 0 2 60] two)])) "L-1: the total without LAST")
    (is (= #{:last} (rules [(pkt [0 0 0 0 0 0 16666] [])])) "L-1: an empty frame without LAST")
    (is (= #{:index :incomplete} (rules [(pkt [0 0 0 6 0 2 60] two) (pkt [1 1 0 6 4 2 60] two)])) "L-1: a gap in the indexes")
    (is (= #{:index} (rules [(pkt [1 0 0 4 2 2 60] two)])) "L-1: a frame that doesn't start at 0")
    (is (= #{:incomplete} (rules [(pkt [0 0 0 4 0 2 60] two) (pkt [2 1 0 0 0 0 0] [])])) "a frame cut short by CLOSE")
    (is (= #{:incomplete} (rules [(pkt [0 0 0 4 0 2 60] two) (pkt [1 1 1 2 0 2 40] two)])) "a frame cut short by the next")
    (is (= #{:count} (rules [(pkt [0 0 0 2 0 0 40] []) (pkt [1 1 0 2 0 2 40] two)])) "a packet of no points")
    (is (= #{:count} (rules [(pkt [1 0 0 1 0 2 40] two)])) "L-1: points past the total")
    (is (= #{:close} (rules [(pkt [2 0 3 0 0 0 0] [])])) "CLOSE with a frame number")
    (is (= #{:close} (rules [(pkt [2 0 0 0 0 0 5] [])])) "CLOSE with a duration")
    (is (= #{:flags} (rules [(pkt [5 0 0 0 0 0 1] [])])) "an unknown flag bit")
    (is (= #{:flags} (rules [(pkt [3 0 0 0 0 0 0] [])])) "LAST and CLOSE together")
    (is (= #{:point} (rules [(pkt [1 0 0 2 0 2 40] [[0 0 0 0 0] [-32768 0 1 1 1]])])) "L-4: −32768 is out of range")
    (is (= #{:size} (rules [(pkt [1 0 0 11 0 11 400] (repeat 11 [0 0 0 0 0]))] 120)) "L-3: 134 bytes over 120")
    (is (= #{:short} (rules [(rx/decode (byte-array 3))])) "what decode found")
    (is (= [{:rule :frame-number :frame 2 :packet 1 :detail "frame 2, expected 1"}]
           (rx/violations [(pkt [1 0 0 0 0 0 1] []) (pkt [1 1 2 0 0 0 1] [])] 1400))
        "each names its packet")))

(deftest frames-reassemble-as-a-bridge-does-test
  (let [two [[0 0 0 0 0] [1 1 1 1 1]]]
    (is (= [] (rx/frames [(pkt [0 0 0 4 0 2 60] two) (pkt [2 1 0 0 0 0 0] []) (pkt [1 0 0 4 2 2 60] two)]))
        "CLOSE ends a session: its frame 0's start doesn't join the next session's frame 0")
    (is (= [{:frame 1 :total 2 :duration-us 40 :points two}]
           (rx/frames [(pkt [0 0 0 4 0 2 60] two) (pkt [1 2 1 2 0 2 40] two)]))
        "a frame missing a packet is dropped, the next one drawn")
    (is (= [] (rx/frames [(pkt [0 0 0 4 0 2 60] two) (rx/decode (byte-array 5)) (pkt [1 2 0 4 2 2 60] two)]))
        "a datagram decode can't read counts as lost")
    (is (= [{:frame 0 :total 0 :duration-us 16666 :points []}] (rx/frames [(pkt [1 0 0 0 0 0 16666] [])]))
        "an empty frame, go dark")))

(deftest receiver-outlives-a-socket-error-test
  (let [calls (atom 0)
        socket (proxy [DatagramSocket] [0 (InetAddress/getByName "127.0.0.1")]
                 (receive [^DatagramPacket p]
                   (case (long (swap! calls inc))
                     1 (throw (SocketException. "ICMP port unreachable"))
                     2 (do (System/arraycopy (byte-array [1 2 3]) 0 (.getData p) 0 3)
                           (.setLength p 3))
                     (do (.close ^DatagramSocket this)
                         (throw (SocketException. "Socket closed"))))))
        received (atom [])]
    (#'rx/receive-loop socket received)
    (is (= [[1 2 3]] (mapv (comp vec :bytes) @received))
        "a SocketException on an open socket doesn't end the loop; only a closed socket does")))

(deftest header-carries-present-in-us-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (let [now (System/nanoTime)]
        ((:send-frame! lsps/driver) session (frame/from-vectors (frame-of 3)) {:point-budget 900 :present-at-ns (+ now 40000000)
                                                          :rendered-at-ns now :tick nil})
        ((:send-frame! lsps/driver) session (frame/from-vectors (frame-of 300)) {:point-budget 300 :present-at-ns (- now 5000000)
                                                            :rendered-at-ns now :tick nil})
        ((:send-frame! lsps/driver) session (frame/from-vectors (frame-of 3)) {:point-budget nil :present-at-ns now
                                                          :rendered-at-ns now :tick nil})
        ((:send-frame! lsps/driver) session [] {:point-budget 900 :present-at-ns (+ now 40000000)
                                                :rendered-at-ns now :tick nil}))
      (close! session)
      (let [packets (rx/wait-for-packets! receiver 7)
            [first-frame & more] (map :present-in-us packets)]
        (is (<= 30000 first-frame 40000) "a budgeted frame says when its first point plays")
        (is (= [0 0 0 0 0 0] more) "late, pushed, empty and close say 0")
        (is (= [] (rx/violations packets 1400)))))))

(deftest reply-example-bytes-test
  (is (= (hex->ints "4C 53 50 52 01 00 00 00 00 00 04 B0 00 00 10 00 00 00 75 30 00 00 00 07")
         (mapv #(bit-and (long %) 0xFF)
               (rx/reply-bytes {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :frame 7})))
      "a reply of 1,200 queued of 4,096 at 30,000 pps for frame 7, byte for byte"))

(deftest reply-drives-buffer-state-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver {:listen-replies? true})]
      (send! session (frame-of 3))
      (rx/wait-for-packets! receiver 1)
      (is (nil? (lsps/buffer-state session (System/nanoTime))) "no reply yet")
      (rx/reply! receiver (.getBytes "LSPX 24 bytes of garbage" "US-ASCII"))
      (rx/reply! receiver (rx/reply-bytes {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :frame 0}))
      (is (rx/wait-for! #(lsps/buffer-state session (System/nanoTime)) 2000))
      (let [now (System/nanoTime)
            {:keys [queued-points] :as state} (lsps/buffer-state session now)]
        (is (= {:capacity-points 4096 :scan-rate 30000 :measured? true}
               (dissoc state :queued-points)))
        (is (<= 0 queued-points 1200) "drained at the reported rate since the reply")
        (is (= {:scan-rate 30000} (lsps/session-info session)))
        (send! session (frame-of 500))
        (is (<= 500 (:queued-points (lsps/buffer-state session now)) 1700)
            "a frame sent after the echoed one counts until a reply covers it")
        (is (nil? (lsps/buffer-state session (+ now 1100000000))) "a reply older than 1 s is unknown")))))

(deftest a-reply-of-another-length-is-ignored-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver {:listen-replies? true})]
      (let [seen (atom [])
            reply #(rx/reply-bytes {:queued-points % :capacity-points 4096 :scan-rate 30000 :frame 0})]
        (add-watch (:reply session) ::seen (fn [_ _ _ r] (swap! seen conj (:queued-points r))))
        (send! session (frame-of 3))
        (rx/wait-for-packets! receiver 1)
        (rx/reply! receiver (java.util.Arrays/copyOf ^bytes (reply 1) 25))
        (rx/reply! receiver (java.util.Arrays/copyOf ^bytes (reply 2) 60))
        (rx/reply! receiver (java.util.Arrays/copyOf ^bytes (reply 3) 23))
        (rx/reply! receiver (reply 1200))
        (is (rx/wait-for! #(= 1200 (peek @seen)) 2000))
        (is (= [1200] @seen) "a reply is 24 bytes: one byte more or less isn't one")))))

(deftest reply-the-driver-cannot-place-is-unknown-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver {:listen-replies? true})]
      (send! session (frame-of 3))
      (rx/wait-for-packets! receiver 1)
      (rx/reply! receiver (rx/reply-bytes {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :frame 99}))
      (is (rx/wait-for! #(= 99 (:frame @(:reply session))) 2000))
      (is (nil? (lsps/buffer-state session (System/nanoTime))) "an echo not among the frames sent: unknown")
      (is (= {:scan-rate 30000} (lsps/session-info session)))
      (swap! (:reply session) update :at-ns - (* 1100 1000000))
      (is (nil? (lsps/session-info session)) "a reply older than 1 s gives no scan rate"))))

(deftest a-session-keeps-only-its-last-frames-sent-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (dotimes [_ 200] (send! session [[0.0 0.0 1.0 0.0 0.0]]))
      (let [sent @(:sent session)]
        (is (= (mapv #(vector % 1) (range 136 200)) sent) "the last 64, by frame number")
        (is (= 64 (retained/held sent)) "the older ones can be collected")))))

(deftest no-reply-means-push-test
  (with-receiver [receiver (rx/start!)]
    (with-session [session (open! receiver)]
      (send! session (frame-of 3))
      (rx/wait-for-packets! receiver 1)
      (rx/reply! receiver (rx/reply-bytes {:queued-points 1200 :capacity-points 4096 :scan-rate 30000 :frame 0}))
      (rx/wait-for! (constantly false) 50)
      (is (nil? (lsps/buffer-state session (System/nanoTime))) ":listen-replies? off reads no reply")
      (is (nil? (lsps/session-info session)))
      (is (nil? (:reply-thread session)))))
  (is (= {:port 7266 :max-packet-bytes 1400 :listen-replies? false} (driver/field-defaults (:fields lsps/driver)))))
