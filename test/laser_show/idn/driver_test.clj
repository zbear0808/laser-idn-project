(ns laser-show.idn.driver-test
  "The :idn driver's configuration cadence (IDN-Stream §2.2) on a fake clock:
   timing/nanotime is redefined, so each message's timestamp is exactly when
   the test sends its frame. The driver sends to a fake DAC on loopback, and
   idn-mock.wire/check measures from one configuration to the next."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.common.timing :as timing]
            [laser-show.dev-config :as dev-config]
            [laser-show.idn.driver :as idn-driver]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config])
  (:import [java.net DatagramSocket InetAddress NoRouteToHostException UnknownHostException]
           [java.util Random]))

(def ^:private lit
  (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]))

(defn- stream-at!
  [ctx times-ms frame-at]
  (let [fake (dac/start!)
        clock (atom 0)
        {:keys [open send-frame! close!]} idn-driver/driver]
    (try
      (with-redefs [timing/nanotime (fn ^long [] (long @clock))]
        (let [session (open {:host "127.0.0.1" :port (:port fake) :channel-id 0 :service-id 0
                             :output-config output-config/standard-config}
                            (merge {:id :driver-test :scan-rate 25000 :fps 60} ctx))]
          (try
            (doseq [t times-ms]
              (reset! clock (Math/round (* (double t) 1e6)))
              (send-frame! session (frame/from-vectors (frame-at t)) nil))
            (finally
              (close! session)))))
      (let [n (+ 2 (count times-ms))]
        (dac/wait-for! #(= n (count @(:received fake))) 2000))
      @(:received fake)
      (finally
        (dac/stop! fake)))))

(defn- frame-messages [datagrams]
  (filterv #(= 0x02 (:chunk-type %)) (wire/decode-all datagrams)))

(defn- config-frames
  [datagrams]
  (into [] (keep-indexed (fn [i m] (when (:has-config? m) i))) (frame-messages datagrams)))

(defn- at-60-fps
  [from to]
  (map #(/ (* % 1000.0) 60) (range from to)))

(defn- drawn-for
  [ms]
  (into [[-0.5 0.0 0.0 0.0 0.0]] (for [i (range ms)] [(- (/ (double i) ms) 0.5) 0.0 1.0 1.0 1.0])))

(def ^:private jitter-seeds
  (cond
    (System/getenv "IDN_FUZZ_SEED") [(parse-long (System/getenv "IDN_FUZZ_SEED"))]
    (System/getenv "IDN_FUZZ_SEEDS") (range 1 (inc (parse-long (System/getenv "IDN_FUZZ_SEEDS"))))
    :else [1]))

(deftest config-every-11th-or-12th-frame-at-60-fps-test
  (testing "timeline A: at 60 fps the 11th frame after a configuration misses the rule's 200 ms by
            less than 1 µs (183.333 ms on, plus the 16 666 µs interval), so on an exact clock the
            12th carries the next, 200 ms on"
    (let [sent (stream-at! {} (at-60-fps 0 37) (constantly lit))]
      (is (= [0 12 24 36] (config-frames sent)))
      (is (= [] (wire/check sent :commands fake-dac/app-commands)))))
  (testing "frames 16 666 666 ns apart, as the engine sends them, each up to 1 ms early or late (a
            seeded clock): the 11th or the 12th carries the next configuration, about half the time
            each, 181-202 ms on, under 250"
    (doseq [seed jitter-seeds]
      (let [rng (Random. (long seed))
            times (vec (for [k (range 361)]
                         (/ (+ 10000000 (* k 16666666) (- (.nextInt rng 2000001) 1000000)) 1e6)))
            sent (stream-at! {} times (constantly lit))
            configs (config-frames sent)
            apart (mapv - (rest configs) configs)
            ms-apart (mapv #(- (times %2) (times %1)) configs (rest configs))]
        (is (= #{11 12} (set apart)) (str "seed " seed " (IDN_FUZZ_SEED=" seed "): frames apart " apart))
        (is (every? #(< 181.0 % 202.0) ms-apart) (str "seed " seed ": ms apart " ms-apart))
        (is (= [] (wire/check sent :commands fake-dac/app-commands)) (str "seed " seed))))))

(deftest config-at-most-250-ms-apart-test
  (testing "timeline B: frames 150 ms apart each carry it, lit or empty (an empty frame lasts the
            150 ms interval on the wire)"
    (doseq [frame [lit []]]
      (let [sent (stream-at! {:fps 20/3} (range 0 1500 150) (constantly frame))]
        (is (= (vec (range 10)) (config-frames sent)) (if (frame/any-points? frame) "lit" "empty"))
        (is (= [] (wire/check sent :commands fake-dac/app-commands)) (if (frame/any-points? frame) "lit" "empty")))))
  (testing "timeline C: frames at most 120 ms apart, at 0, 80, 199 and 319 ms"
    (let [sent (stream-at! {:fps 25/3} [0 80 199 319] (constantly lit))]
      (is (= [0 1 2 3] (config-frames sent)))
      (is (= [] (wire/check sent :commands fake-dac/app-commands)))))
  (testing "timeline D: 60 fps; the config's frame went out 1 ms late, then the clock stalls and a
            keepalive comes 52 ms after the last tick"
    (let [sent (stream-at! {} (concat [0.0] (map #(- % 1.0) (at-60-fps 1 13)) [251.0]) (constantly lit))]
      (is (= [0 12] (config-frames sent)) "the frame at 199 ms carries it")
      (is (= [] (wire/check sent :commands fake-dac/app-commands)))))
  (testing "timeline E: at 60 fps, frames that take 120 or 300 ms to draw change nothing"
    (doseq [ms [120 300]]
      (let [sent (stream-at! {:scan-rate 1000} (at-60-fps 0 37) (constantly (drawn-for ms)))]
        (is (every? #(= (* ms 1000) (:duration-us %)) (frame-messages sent)) (str ms " ms"))
        (is (= [0 12 24 36] (config-frames sent)) (str ms " ms"))
        (is (= [] (wire/check sent :commands fake-dac/app-commands)) (str ms " ms"))))))

(deftest frames-over-250-ms-apart-test
  (testing "timeline F: frames 300 ms apart each carry it, and check still finds each 300 ms gap,
            which no rule in the driver can close: an engine sends frames that far apart only while its
            frame provider takes that long (output-lifecycle-test/slow-projector-rate-test), and
            otherwise sends again before the longest gap
            (streaming-engine-test/engine-sends-again-before-the-longest-gap-test)"
    (let [sent (stream-at! {:fps 10/3} (range 0 1500 300) (constantly lit))
          found (wire/check sent :commands fake-dac/app-commands)]
      (is (= [0 1 2 3 4] (config-frames sent)))
      (is (= [:config :config :config :config] (mapv :rule found)))
      (is (every? #(str/includes? (:detail %) "300000") found)))))

(deftest loopback-hosts-and-names-are-sent-to-test
  (testing "an address or a name of one unit gets its frame and its close pair"
    (doseq [host ["127.0.0.1" "localhost"]]
      (let [fake (dac/start!)
            {:keys [open send-frame! close!]} idn-driver/driver]
        (try
          (let [session (open {:host host :port (:port fake) :channel-id 0 :service-id 0
                               :output-config output-config/standard-config}
                              {:id :driver-test :scan-rate 25000 :fps 60})]
            (try
              (send-frame! session lit nil)
              (finally
                (close! session))))
          (is (dac/wait-for! #(= 3 (count @(:received fake))) 2000) host)
          (is (= [0x40 0x40 0x44] (mapv :cmd (dac/messages fake))) host)
          (finally
            (dac/stop! fake)))))))

(defn- open-to
  [host]
  ((:open idn-driver/driver) {:host host :port 7255 :channel-id 0 :service-id 0 :output-config output-config/standard-config}
                             {:id :driver-test :scan-rate 25000 :fps 60}))

(defn- thrown-by
  [f]
  (try (f) nil (catch Exception e e)))

(defn- sending-nothing
  [names f]
  (let [sent (atom [])]
    (with-redefs-fn {#'idn-driver/resolve-host (fn [host] (InetAddress/getByName (get @names host host)))
                     #'hello/send-packet-to (fn [^DatagramSocket socket _ ^InetAddress address _]
                                              (swap! sent conj [(.getHostAddress address) (.getBroadcast socket)]))}
      #(f sent))))

(deftest a-host-more-than-one-unit-takes-is-sent-to-test
  (let [{:keys [send-frame! close!]} idn-driver/driver]
    (doseq [[host address] [["255.255.255.255" "255.255.255.255"] ["192.0.2.255" "192.0.2.255"] ["192.0.2.0" "192.0.2.0"]
                            ["239.255.0.1" "239.255.0.1"] ["ff02::1" "ff02:0:0:0:0:0:0:1"] ["all.example" "192.0.2.255"]]]
      (sending-nothing
       (atom {"all.example" "192.0.2.255"})
       (fn [sent]
         (let [session (open-to host)]
           (send-frame! session lit nil)
           (close! session)
           (is (= (repeat 3 [address true]) @sent)
               (str host ": a frame and its close pair, on a socket the OS lets broadcast"))))))))

(deftest a-session-that-sent-no-frame-sends-no-close-pair-test
  (sending-nothing
   (atom {})
   (fn [sent]
     ((:close! idn-driver/driver) (open-to "192.0.2.7"))
     (is (= [] @sent)))))

(deftest a-host-is-looked-up-again-after-an-error-test
  (let [{:keys [send-frame! on-error close!]} idn-driver/driver
        sent-to (fn [f]
                  (let [names (atom {"truss.example" "192.0.2.7"})]
                    (sending-nothing names (fn [sent]
                                             (let [session (open-to "truss.example")]
                                               (send-frame! session lit nil)
                                               (swap! names assoc "truss.example" "192.0.2.9")
                                               (f session)
                                               (close! session)
                                               (mapv first @sent))))))
        failed #(on-error % (NoRouteToHostException. "No route to host"))]
    (is (= ["192.0.2.7" "192.0.2.7" "192.0.2.7" "192.0.2.7"] (sent-to #(send-frame! % lit nil))) "no error: no look-up")
    (is (= ["192.0.2.7" "192.0.2.9" "192.0.2.9" "192.0.2.9"] (sent-to #(do (failed %) (send-frame! % lit nil)))))
    (is (= ["192.0.2.7" "192.0.2.7" "192.0.2.7"] (sent-to failed)) "the close pair goes where the last frame went")))

(deftest a-name-that-is-not-found-leaves-no-socket-test
  (let [socket (atom nil)
        create hello/create-udp-socket]
    (with-redefs-fn {#'hello/create-udp-socket (fn ^DatagramSocket [] (reset! socket (create)))
                     #'idn-driver/resolve-host (fn [host] (throw (UnknownHostException. host)))}
      #(is (instance? UnknownHostException (thrown-by (fn [] (open-to "truss.example"))))))
    (is (true? (some-> ^DatagramSocket @socket .isClosed)))))

(deftest sequence-wraps-at-16-bits-test
  (testing "a session whose counter stands at 65534 numbers two frames and the close pair 65535, 0, 1 and 2"
    (let [fake (dac/start!)
          {:keys [open send-frame! close!]} idn-driver/driver]
      (try
        (let [session (open {:host "127.0.0.1" :port (:port fake) :channel-id 0 :service-id 0
                             :output-config output-config/standard-config}
                            {:id :driver-test :scan-rate 25000 :fps 60})]
          (reset! (:sequence-counter session) 65534)
          (try
            (send-frame! session lit nil)
            (send-frame! session lit nil)
            (finally
              (close! session))))
        (dac/wait-for! #(= 4 (count @(:received fake))) 2000)
        (is (= [[0x40 65535] [0x40 0] [0x40 1] [0x44 2]]
               (mapv (juxt :cmd :seq) (dac/messages fake))))
        (finally
          (dac/stop! fake))))))

(deftest config-due-looks-one-frame-ahead-test
  (testing "Stream §2.2: the first frame carries the configuration, then each by which the time since
            the last one, plus one frame interval, reaches 200 ms"
    (doseq [[label last-ns last-send-ns now-ns interval-us due?]
            [["the first frame" nil nil 5000000000 16666 true]
             ["60 fps, 183.333999 ms on: the next frame would still be under 200 ms" 1000000000 1166667999 1183333999 16666 false]
             ["60 fps, 183.334 ms on: the next would be 200 ms on" 1000000000 1166668000 1183334000 16666 true]
             ["60 fps, the next frame" 1000000000 1000000000 1016666000 16666 false]
             ["6 fps, 33.333999 ms on" 1000000000 1000000000 1033333999 166666 false]
             ["6 fps, 33.334 ms on" 1000000000 1000000000 1033334000 166666 true]
             ["6 fps, the next frame: every frame carries it" 1000000000 1000000000 1166666000 166666 true]
             ["a stalled clock, 250 ms on" 1000000000 1000000000 1250000000 16666 true]
             ["60 fps, frames 90 ms apart, 180 ms on: the next would be 270 ms on" 1000000000 1090000000 1180000000 16666 true]
             ["60 fps, frames 90 ms apart, 90 ms on" 1000000000 1000000000 1090000000 16666 false]
             ["60 fps, frames 150 ms apart, 150 ms on: the next would be 300 ms on" 1000000000 1000000000 1150000000 16666 true]]]
      (is (= due? (idn-driver/config-due? last-ns last-send-ns now-ns interval-us)) label))))

(deftest config-at-most-250-ms-apart-when-frames-come-slower-than-their-rate-test
  (testing "timeline G: a 60 fps projector whose frames come 90, 130 or 150 ms apart (a slow frame
            provider) gets the configuration within 250 ms: the look-ahead is the gap before, not
            the 16.7 ms interval"
    (doseq [gap [90 130 150 180]]
      (let [sent (stream-at! {} (range 0 1500 gap) (constantly lit))]
        (is (= [] (wire/check sent :commands fake-dac/app-commands)) (str gap " ms apart"))))))

(deftest frames-count-for-the-stream-log-only-while-it-is-on-test
  (let [counter @#'idn-driver/stream-log-counter
        logging? (dev-config/idn-stream-logging?)]
    (try
      (dev-config/set-idn-stream-logging! false)
      (let [before @counter]
        (stream-at! {} (at-60-fps 0 5) (constantly lit))
        (is (= before @counter) "logging off: no frame touches the shared counter"))
      (dev-config/set-idn-stream-logging! true)
      (let [before @counter]
        (stream-at! {} (at-60-fps 0 5) (constantly lit))
        (is (= (+ before 5) @counter) "logging on: each frame counts"))
      (finally
        (dev-config/set-idn-stream-logging! logging?)))))
