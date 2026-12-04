(ns laser-show.idn.driver-test
  "The :idn driver's configuration cadence (Stream §2.2; the timelines of
   plans/2026-12-02-idn-conformance/00-overview.md@40257272, C2) on a fake clock:
   timing/nanotime is redefined, so each message's timestamp is exactly when
   the test sends its frame. The driver sends to a fake DAC on loopback, and
   idn-mock.wire/check measures from one configuration to the next."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.common.timing :as timing]
            [laser-show.idn.driver :as driver]
            [laser-show.idn.output-config :as oc])
  (:import [java.util Random]))

(def ^:private lit
  [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])

(defn- stream-at!
  "The datagrams the :idn driver sends for (frame-at t) at each time t of
   times-ms (ms after it opens), for a projector at ctx's :fps (default 60)
   and :scan-rate (default 25 000), then its close pair."
  [ctx times-ms frame-at]
  (let [fake (dac/start!)
        clock (atom 0)
        {:keys [open send-frame! close!]} driver/driver]
    (try
      (with-redefs [timing/nanotime (fn ^long [] (long @clock))]
        (let [session (open {:host "127.0.0.1" :port (:port fake) :output-config oc/standard-config}
                            (merge {:id :driver-test :scan-rate 25000 :fps 60} ctx))]
          (try
            (doseq [t times-ms]
              (reset! clock (Math/round (* (double t) 1e6)))
              (send-frame! session (frame-at t)))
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
  "Which frames, counted from 0, carried the configuration."
  [datagrams]
  (into [] (keep-indexed (fn [i m] (when (:has-config? m) i))) (frame-messages datagrams)))

(defn- at-60-fps
  "Frame times in ms at 60 fps, frames from to below to."
  [from to]
  (map #(/ (* % 1000.0) 60) (range from to)))

(defn- drawn-for
  "A lit frame that takes ms to draw at 1 000 pts/s: ms + 1 samples, the
   first not timed (Stream §6.2)."
  [ms]
  (into [[-0.5 0.0 0.0 0.0 0.0]] (for [i (range ms)] [(- (/ (double i) ms) 0.5) 0.0 1.0 1.0 1.0])))

(def ^:private jitter-seeds
  "The seeds of the jittered clock: one, IDN_FUZZ_SEED=<seed>; 1 to n,
   IDN_FUZZ_SEEDS=<n>; else 1."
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
      (is (= [] (wire/check sent :commands #{0x40 0x44})))))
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
        (is (= [] (wire/check sent :commands #{0x40 0x44})) (str "seed " seed))))))

(deftest config-at-most-250-ms-apart-test
  (testing "timeline B: frames 150 ms apart each carry it, lit or empty (an empty frame lasts the
            150 ms interval on the wire)"
    (doseq [frame [lit []]]
      (let [sent (stream-at! {:fps 20/3} (range 0 1500 150) (constantly frame))]
        (is (= (vec (range 10)) (config-frames sent)) (if (seq frame) "lit" "empty"))
        (is (= [] (wire/check sent :commands #{0x40 0x44})) (if (seq frame) "lit" "empty")))))
  (testing "timeline C: frames at most 120 ms apart, at 0, 80, 199 and 319 ms"
    (let [sent (stream-at! {:fps 25/3} [0 80 199 319] (constantly lit))]
      (is (= [0 1 2 3] (config-frames sent)))
      (is (= [] (wire/check sent :commands #{0x40 0x44})))))
  (testing "timeline D: 60 fps; the config's frame went out 1 ms late, then the clock stalls and a
            keepalive comes 52 ms after the last tick"
    (let [sent (stream-at! {} (concat [0.0] (map #(- % 1.0) (at-60-fps 1 13)) [251.0]) (constantly lit))]
      (is (= [0 12] (config-frames sent)) "the frame at 199 ms carries it")
      (is (= [] (wire/check sent :commands #{0x40 0x44})))))
  (testing "timeline E: at 60 fps, frames that take 120 or 300 ms to draw change nothing"
    (doseq [ms [120 300]]
      (let [sent (stream-at! {:scan-rate 1000} (at-60-fps 0 37) (constantly (drawn-for ms)))]
        (is (every? #(= (* ms 1000) (:duration-us %)) (frame-messages sent)) (str ms " ms"))
        (is (= [0 12 24 36] (config-frames sent)) (str ms " ms"))
        (is (= [] (wire/check sent :commands #{0x40 0x44})) (str ms " ms"))))))

(deftest frames-over-250-ms-apart-test
  (testing "timeline F: frames 300 ms apart each carry it, and check still finds each 300 ms gap,
            which no rule in the driver can close; no engine sends frames that far apart
            (streaming-engine-test/engine-sends-again-before-the-longest-gap-test)"
    (let [sent (stream-at! {:fps 10/3} (range 0 1500 300) (constantly lit))
          found (wire/check sent :commands #{0x40 0x44})]
      (is (= [0 1 2 3 4] (config-frames sent)))
      (is (= [:config :config :config :config] (mapv :rule found)))
      (is (every? #(str/includes? (:detail %) "300000") found)))))
