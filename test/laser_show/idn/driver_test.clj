(ns laser-show.idn.driver-test
  "The :idn driver's configuration cadence (Stream §2.2; the timelines of
   plans/2026-12-02-idn-conformance/00-overview.md, C2) on a fake clock:
   timing/nanotime is redefined, so each message's timestamp is exactly when
   the test sends its frame. The driver sends to a fake DAC on loopback, and
   fake-dac/check measures from one configuration to the next."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.common.timing :as timing]
            [laser-show.idn.driver :as driver]
            [laser-show.idn.fake-dac :as dac]
            [laser-show.idn.output-config :as oc]))

(def ^:private lit
  [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])

(defn- stream-at!
  "The datagrams the :idn driver sends for (frame-at t) at each time t of
   times-ms (ms after it opens), for a projector at fps, then its close pair."
  [fps times-ms frame-at]
  (let [fake (dac/start!)
        clock (atom 0)
        {:keys [open send-frame! close!]} driver/driver]
    (try
      (with-redefs [timing/nanotime (fn ^long [] (long @clock))]
        (let [session (open {:host "127.0.0.1" :port (:port fake) :output-config oc/standard-config}
                            {:id :driver-test :scan-rate 25000 :fps fps})]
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

(defn- config-frames
  "Which frames, counted from 0, carried the configuration."
  [datagrams]
  (into [] (keep-indexed (fn [i m] (when (:has-config? m) i)))
        (filter #(= 0x02 (:chunk-type %)) (dac/decode-all datagrams))))

(deftest config-every-12th-frame-at-60-fps-test
  (testing "timeline A: at 60 fps the configuration goes with every 12th frame, 200 ms apart"
    (let [sent (stream-at! 60 (map #(/ (* % 1000.0) 60) (range 37)) (constantly lit))]
      (is (= [0 12 24 36] (config-frames sent)))
      (is (= [] (dac/check sent))))))
