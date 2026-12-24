(ns laser-show.backend.streaming-engine-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [clojure.tools.logging :as log]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.point-budget :as point-budget]
            [laser-show.animation.show-time :as show-time]
            [laser-show.animation.types :as t]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.common.timing :as timing]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.output.driver :as driver]
            [laser-show.output.recording-driver :as rd]
            [laser-show.profiling.frame-profiler :as profiler])
  (:import [java.net DatagramSocket URL URLClassLoader]
           [java.util.concurrent Semaphore TimeUnit]
           [java.util.concurrent.atomic AtomicLong]
           [java.util.concurrent.locks LockSupport]))

(use-fixtures :each rd/keeps-the-contract)

(deftest close-uses-engine-sequence-test
  (testing "Close packets continue the engine's own sequence and end with IDN-RT close"
    (let [fake (dac/start!)
          engine (test-engines/create-engine "127.0.0.1" (fn [] (t/empty-frame))
                                             :port (:port fake)
                                             :channel-id 3)]
      (try
        (se/start! engine)
        (Thread/sleep 100)
        (test-engines/stop! engine)
        (is (dac/wait-for! #(seq (dac/closed-senders fake)) 1000))
        (let [msgs (dac/messages fake)
              [close rt-close] (take-last 2 msgs)]
          (is (< 2 (count msgs)) "Engine should have streamed some frames")
          (is (= (range 1 (inc (count msgs))) (map :seq msgs))
              "Sequence numbers count up by one, close packets included")
          (is (= {:cmd wire/cmd-channel-message :chunk-type wire/chunk-void :channel-id 3 :close? true}
                 (select-keys close [:cmd :chunk-type :channel-id :close?]))
              "Channel close flag set")
          (is (= {:cmd wire/cmd-close :payload nil} (select-keys rt-close [:cmd :payload]))
              "Graceful close is sent without payload"))
        (finally
          (dac/stop! fake))))))

(deftest target-address-resolved-once-test
  (testing "Engine resolves its host once and reuses the address for every packet"
    (let [fake (dac/start!)
          engine (test-engines/create-engine "127.0.0.1" (fn [] (t/empty-frame))
                                             :port (:port fake))
          lookups (atom 0)
          addresses (atom #{})
          orig-send hello/send-packet-to]
      (try
        (with-redefs [hello/send-packet (fn [& _] (swap! lookups inc))
                      hello/send-packet-to (fn [socket data address port]
                                             (swap! addresses conj (System/identityHashCode address))
                                             (orig-send socket data address port))]
          (se/start! engine)
          (Thread/sleep 100)
          (test-engines/stop! engine))
        (is (zero? @lookups) "No per-packet host-name send path")
        (is (= 1 (count @addresses)) "Same InetAddress instance for every packet")
        (is (dac/wait-for! #(<= 3 @(:arrived fake)) 1000))
        (finally
          (dac/stop! fake))))))

(deftest engine-creation-test
  (testing "Can create engine with frame provider"
    (let [frame-provider (fn [] (t/empty-frame))
          engine (test-engines/create-engine "192.168.1.100" frame-provider)]
      (is (some? engine) "Engine should be created")
      (is (false? (se/running? engine)) "Engine should not be running initially"))))

(deftest engine-creation-with-null-host-test
  (testing "Can create engine with nil host (validation should happen at multi-engine level)"
    (let [frame-provider (fn [] (t/empty-frame))
          engine (test-engines/create-engine nil frame-provider)]
      (is (some? engine) "Engine should be created even with nil host")
      (is (nil? (get-in engine [:driver-config :host])) "Engine should have nil host"))))

(deftest engine-creation-with-blank-host-test
  (testing "Can create engine with blank host (validation should happen at multi-engine level)"
    (let [frame-provider (fn [] (t/empty-frame))
          engine (test-engines/create-engine "" frame-provider)]
      (is (some? engine) "Engine should be created even with blank host")
      (is (= "" (get-in engine [:driver-config :host])) "Engine should have blank host"))))

(deftest engine-stats-test
  (testing "Engine provides stats after creation"
    (let [frame-provider (fn [] (t/empty-frame))
          engine (test-engines/create-engine "192.168.1.100" frame-provider)
          stats (se/get-stats engine)]
      (is (map? stats) "Stats should be a map")
      (is (contains? stats :frames-sent) "Stats should include frames-sent")
      (is (zero? (:frames-sent stats)) "Initial frames-sent should be zero"))))

(def ^:private update-stats #'se/update-stats)

(deftest stats-measure-the-send-rate-test
  (let [target-us 16666
        frames (fn [intervals-us]
                 (reduce (fn [[stats t] dt]
                           (let [t (+ t (* 1000 dt))]
                             [(update-stats stats t 400 1 target-us nil nil) t]))
                         [(se/get-stats (test-engines/create-engine "127.0.0.1" (constantly []))) 0]
                         intervals-us))
        [first-frame] (frames [0])
        [at-60] (frames (repeat 30 16667))
        [at-48] (frames (concat (repeat 30 16667) (repeat 60 20833)))]
    (is (= 1 (:frames-sent first-frame)))
    (is (< (Math/abs (- 60.0 (:send-fps first-frame))) 0.1)
        "before any interval is measured, the target rate")
    (is (= 30 (:frames-sent at-60)))
    (is (< (Math/abs (- 60.0 (:send-fps at-60))) 0.1))
    (is (< (Math/abs (- 48.0 (:send-fps at-48))) 0.2) "follows a slower rate within about 10 frames")
    (is (= 90 (:packets-sent at-48)))))

(deftest stats-report-the-fps-the-projector-draws-test
  (let [run (fn [interval-us duration-us]
              (first (reduce (fn [[stats t] _]
                               (let [t (+ t (* 1000 interval-us))]
                                 [(update-stats stats t duration-us 1 16666 nil nil) t]))
                             [(se/get-stats (test-engines/create-engine "127.0.0.1" (constantly []))) 0]
                             (range 60))))
        near? (fn [expected actual] (< (Math/abs (- expected (double actual))) 0.2))]
    (testing "frames that take 40 ms to draw: 25 fps, set by the scan rate"
      (let [s (run 16667 40000)]
        (is (near? 25.0 (:draw-fps s)))
        (is (near? 60.0 (:send-fps s)))
        (is (true? (:scan-limited? s)))
        (is (= 40000 (:frame-duration-us s)))))
    (testing "frames drawn in 0.4 ms are repeated: the projector gets a new one at the send rate"
      (let [s (run 16667 400)]
        (is (near? 60.0 (:draw-fps s)))
        (is (false? (:scan-limited? s)))))
    (testing "an engine that only manages 48 fps"
      (let [s (run 20833 400)]
        (is (near? 48.0 (:draw-fps s)))
        (is (near? 48.0 (:send-fps s)))
        (is (false? (:scan-limited? s)))))
    (testing "a frame that just fits the interval isn't scan-limited"
      (let [s (run 16667 16680)]
        (is (near? 60.0 (:draw-fps s)))
        (is (false? (:scan-limited? s)))))))

(deftest stats-see-past-send-jitter-test
  (testing "the projector keeps up with the sends on average unless frames take longer to draw
            than the time between them (Stream §3.3), so jitter in the sends alone doesn't make
            the scan rate the limit"
    (let [run (fn [intervals-us duration-us]
                (first (reduce (fn [[stats t] dt]
                                 (let [t (+ t (* 1000 dt))]
                                   [(update-stats stats t duration-us 1 16666 nil nil) t]))
                               [(se/get-stats (test-engines/create-engine "127.0.0.1" (constantly []))) 0]
                               intervals-us)))
          near? (fn [expected actual] (< (Math/abs (- (double expected) (double actual))) 0.3))]
      (testing "an idle projector: empty frames of one interval, 16 666 µs, sent 15.0 and 18.4 ms
                apart in turn"
        (let [s (run (take 60 (cycle [15000 18400])) 16666)]
          (is (false? (:scan-limited? s)))
          (is (near? (:send-fps s) (:draw-fps s)) (str (:draw-fps s) " fps drawn, " (:send-fps s) " sent"))))
      (testing "20 ms frames sent every 16.7 ms: limited by the scan rate, at about 50 fps"
        (let [s (run (repeat 60 16667) 20000)]
          (is (true? (:scan-limited? s)))
          (is (near? 50.0 (:draw-fps s)))
          (is (near? 60.0 (:send-fps s))))))))

(defn- eventually
  [pred]
  (let [deadline (+ (System/currentTimeMillis) 2000)]
    (loop []
      (or (pred)
          (when (< (System/currentTimeMillis) deadline)
            (Thread/sleep 5)
            (recur))))))

(deftest stats-keep-the-frames-fit-record-test
  (testing "the fit guard's record rides on the frame (:fit), and the stats keep the last one sent"
    (let [fake (dac/start!)
          record {:points-in 3000 :points 1800 :guard-fps 13.9 :low? true}
          frame (atom (with-meta (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]) {:fit record}))
          engine (test-engines/create-engine "127.0.0.1" (fn [] @frame) :port (:port fake))]
      (try
        (is (contains? (se/get-stats engine) :fit))
        (is (nil? (:fit (se/get-stats engine))) "none before a frame")
        (se/start! engine)
        (try
          (is (eventually #(= record (:fit (se/get-stats engine)))) "as it came: the engine doesn't look inside")
          (reset! frame nil)
          (is (eventually #(and (nil? (:fit (se/get-stats engine))) (pos? (:frames-sent (se/get-stats engine)))))
              "a frame without one (nothing playing) clears it")
          (reset! frame (with-meta (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0]]) {:fit record}))
          (is (eventually #(= record (:fit (se/get-stats engine)))))
          (finally
            (test-engines/stop! engine)))
        (testing "start! resets it with the other stats"
          (is (= record (:fit (se/get-stats engine))) "kept after a stop")
          (with-redefs-fn {#'se/streaming-loop (fn [_ _ _])}
            (fn []
              (se/start! engine)
              (is (nil? (:fit (se/get-stats engine))))
              (test-engines/stop! engine))))
        (finally
          (dac/stop! fake))))))

(defn- tick-frame
  [tick]
  (let [x (/ (double (mod tick 1000)) 1000.0)]
    (frame/from-vectors [[x 0.0 0.0 0.0 0.0] [x 0.5 1.0 1.0 1.0]])))

(defn- tick-provider
  []
  (when-let [{:keys [tick at-ns]} (show-time/latest)]
    (with-meta (tick-frame tick) {:tick tick :at-ns at-ns})))

(defn- publish!
  []
  (:tick (show-time/publish! {:at-ns (System/nanoTime) :playing? true :cues []})))

(defn- park-until! [deadline-ns]
  (loop []
    (let [wait (- (long deadline-ns) (System/nanoTime))]
      (when (pos? wait)
        (LockSupport/parkNanos wait)
        (recur)))))

(defn- sent
  [fake port published]
  (let [index (into {} (map-indexed (fn [i t] [(mod t 1000) i])) published)]
    (into [] (keep (fn [{:keys [samples timestamp]}]
                     (when-let [[_ [x]] (seq samples)]
                       [(index (Math/round (/ (double x) 32.767))) timestamp])))
          (filter (comp #{port} :port) (dac/frames fake)))))

(defn- local-port
  [engine]
  (dac/wait-for! #(some? @(:session engine)) 1000)
  (.getLocalPort ^DatagramSocket (:socket @(:session engine))))

(defn- with-clock-engine
  ([f] (with-clock-engine {} f))
  ([{:keys [running? skip] :or {running? true}} f]
   (let [fake (dac/start!)]
     (show-time/reset-runtime!)
     (show-time/set-clock-running! running?)
     (let [engine (test-engines/create-engine "127.0.0.1" tick-provider :port (:port fake)
                                    :output-config output-config/standard-config
                                    :frame-signal show-time/frame-signal)]
       (try
         (se/start! engine)
         (f fake engine (local-port engine))
         (finally
           (test-engines/stop! engine)
           (show-time/set-clock-running! false)
           (show-time/reset-runtime!)
           (let [found (dac/violations fake :commands fake-dac/app-commands :skip skip)]
             (is (empty? found) (pr-str (take 3 found))))
           (dac/stop! fake)))))))

(defn- keepalive-repeats-only? [sends]
  (every? (fn [[[i ts] [j ts']]] (or (not= i j) (>= (- ts' ts) 45000)))
          (partition 2 1 sends)))

(deftest engine-sends-once-per-tick-test
  (with-clock-engine
    (fn [fake _ port]
      (let [t0 (System/nanoTime)
            published (vec (for [k (range 30)]
                             (do (park-until! (+ t0 (* k 16666667))) (publish!))))]
        (is (dac/wait-for! #(= 29 (first (peek (sent fake port published)))) 2000) "the last tick goes out")
        (let [sends (sent fake port published)]
          (is (apply <= (map first sends)) "ticks go out in order")
          (is (keepalive-repeats-only? sends)
              "a tick goes out again only as a keepalive, 50 ms after the last send"))))))

(deftest engine-sends-a-late-tick-in-order-test
  (testing "ticks at 0, 26.7 (10 ms late) and 33.3 ms: each goes out, in order, and the
            late one isn't preceded by a resend of the one before (A1, A2)"
    (with-clock-engine
      (fn [fake _ port]
        (let [t0 (System/nanoTime)
              a (publish!)
              _ (park-until! (+ t0 26700000))
              b (publish!)
              _ (dac/wait-for! #(some #{1} (map first (sent fake port [a b]))) 1000)
              _ (park-until! (+ t0 33300000))
              c (publish!)
              published [a b c]]
          (is (dac/wait-for! #(= 2 (first (peek (sent fake port published)))) 1000))
          (let [sends (sent fake port published)]
            (is (= [0 1 2] (dedupe (map first sends))))
            (is (keepalive-repeats-only? sends))))))))

(deftest ^:timing new-tick-goes-out-without-the-minimum-gap-test
  (testing "a tick published just after the last send goes out at once, not half an interval
            later (A2). Under load a single try can be slow, so 3 of 5 must be"
    (with-clock-engine
      (fn [fake _ port]
        (let [sent-index? (fn [published i]
                            (let [deadline (+ (System/nanoTime) 1000000000)]
                              (loop []
                                (cond
                                  (some #{i} (map first (sent fake port published))) true
                                  (> (System/nanoTime) deadline) false
                                  :else (do (LockSupport/parkNanos 200000) (recur))))))
              gaps (vec (for [_ (range 5)]
                          (let [a (publish!)]
                            (sent-index? [a] 0)
                            (let [b (publish!)]
                              (sent-index? [a b] 1)
                              (let [sends (sent fake port [a b])
                                    ts-of (fn [i] (some (fn [[j ts]] (when (= i j) ts)) sends))]
                                (Thread/sleep 60)
                                (- (ts-of 1) (ts-of 0)))))))]
          (is (<= 3 (count (filter #(< % 8000) gaps))) (str "µs from one tick's frame to the next: " (vec gaps))))))))

(deftest engine-resends-when-no-tick-comes-test
  (with-clock-engine
    (fn [fake _ port]
      (let [a (publish!)]
        (Thread/sleep 300)
        (let [sends (sent fake port [a])]
          (is (<= 3 (count sends)) "the newest tick again as a keepalive")
          (is (keepalive-repeats-only? sends) "every 50 ms, not every frame interval"))))))

(deftest frame-signal-loses-no-wakeup-test
  (testing "a tick published while an engine checks for one, or just after, wakes it at once;
            a missed wake-up would wait the full 2 s"
    (show-time/set-clock-running! true)
    (try
      (let [{:keys [tick await]} show-time/frame-signal
            slow (count (filter #(> % 500000000)
                                (for [_ (range 300)]
                                  (let [seen (tick)
                                        ready (promise)
                                        waited (future
                                                 (deliver ready true)
                                                 (let [t0 (System/nanoTime)]
                                                   (await seen (+ t0 2000000000) (constantly true))
                                                   (- (System/nanoTime) t0)))]
                                    @ready
                                    (let [until (+ (System/nanoTime) (rand-int 20000))]
                                      (while (< (System/nanoTime) until)))
                                    (publish!)
                                    @waited))))]
        (is (zero? slow) (str slow " of 300 waits missed their tick")))
      (finally
        (show-time/set-clock-running! false)
        (show-time/reset-runtime!)))))

(deftest frame-signal-wake-ends-a-wait-that-should-stop-test
  (testing "a wait for a tick whose keep-waiting? turned false ends at :wake!, not at its deadline"
    (show-time/set-clock-running! true)
    (try
      (let [{:keys [tick await wake!]} show-time/frame-signal
            waiting? (atom true)
            entered (promise)
            waited (future
                     (let [t0 (System/nanoTime)]
                       (await (tick) (+ t0 2000000000) (fn [] (deliver entered true) @waiting?))
                       (- (System/nanoTime) t0)))]
        (deref entered 1000 nil)
        (Thread/sleep 20)
        (reset! waiting? false)
        (wake!)
        (is (< (long (deref waited 3000 Long/MAX_VALUE)) 1000000000)
            "woken at once, not at the 2 s deadline"))
      (finally
        (show-time/set-clock-running! false)
        (show-time/reset-runtime!)))))

(deftest engine-records-tick-to-send-test
  (with-clock-engine
    (fn [fake engine port]
      (let [published (vec (repeatedly 5 #(do (Thread/sleep 17) (publish!))))]
        (is (dac/wait-for! #(= 4 (first (peek (sent fake port published)))) 2000))
        (let [{:keys [tick-to-send-us]} (se/get-stats engine)]
          (is (number? tick-to-send-us))
          (is (< 0.0 tick-to-send-us 50000.0) (str tick-to-send-us " µs from publish to send")))))))

(defn- frames-in-500-ms [fake port]
  (Thread/sleep 200)
  (let [since (System/nanoTime)]
    (Thread/sleep 500)
    (filterv (comp #{port} :port) (dac/frames fake :since-ns since))))

(deftest engine-without-a-signal-paces-itself-test
  (let [fake (dac/start!)
        engine (test-engines/create-engine "127.0.0.1" (constantly (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]))
                                 :port (:port fake) :output-config output-config/standard-config)]
    (try
      (se/start! engine)
      (let [fs (frames-in-500-ms fake (local-port engine))]
        (is (<= 15 (count fs) 32) (str (count fs) " frames in 500 ms at its own 60 fps")))
      (finally
        (test-engines/stop! engine)
        (is (empty? (dac/violations fake :commands fake-dac/app-commands)))
        (dac/stop! fake)))))

(deftest engine-paces-itself-while-no-clock-runs-test
  (testing "with a frame signal but no clock running (start-test!): its own 60 fps, and empty
            frames while there is no tick yet (A5)"
    (with-clock-engine {:running? false}
      (fn [fake _ port]
        (let [fs (frames-in-500-ms fake port)]
          (is (<= 15 (count fs) 32) (str (count fs) " frames in 500 ms"))
          (is (every? #(= [] (:samples %)) fs))
          (testing "and a tick published by hand is sent at that pace too"
            (let [a (publish!)]
              (is (dac/wait-for! #(seq (sent fake port [a])) 1000)))))))))

(deftest failing-sends-wait-for-the-next-tick-test
  (testing "once sends start failing (the network went away) and no tick comes, the engine
            tries once per keepalive interval instead of spinning on the error path"
    (let [failing? (atom false)
          attempts (atom 0)
          send-packet-to hello/send-packet-to]
      (with-redefs [hello/send-packet-to (fn [& args]
                                           (if @failing?
                                             (do (swap! attempts inc)
                                                 (throw (java.net.SocketException. "test: Network is unreachable")))
                                             (apply send-packet-to args)))]
        (with-clock-engine {:skip [:sequence :config]}
          (fn [fake engine port]
            (let [a (publish!)]
              (is (dac/wait-for! #(seq (sent fake port [a])) 1000) "a frame goes out first")
              (Thread/sleep 100)
              (reset! failing? true)
              (Thread/sleep 300)
              (reset! failing? false)
              (is (<= 2 @attempts 30) (str @attempts " sends tried in 300 ms"))
              (is (.isAlive ^Thread @(:thread engine))))))))
    (output-errors/clear!)))

(def ^:private longest-send-gap-ms
  {1 200.0 3 200.0 5 200.0 10 135.0 20 85.0})

(def ^:private own-send-pace-ms
  {1 200.0 3 200.0 5 200.0 10 100.0 20 50.0})

(defn- send-gaps-ms
  [frames]
  (let [ts (mapv :timestamp frames)]
    (mapv #(/ (- (long %2) (long %1)) 1000.0) ts (rest ts))))

(deftest longest-send-gap-by-frame-rate-test
  (testing "3 intervals, one interval and 35 ms, or 200 ms, whichever is least: 60 fps keeps its
            keepalive of 3 intervals"
    (let [max-gap-ns #'se/max-gap-ns]
      (is (= {120 24999999 60 49999998 30 68333333 20 85000000 10 135000000 6 200000000 5 200000000
              1 200000000}
             (into {} (for [fps [120 60 30 20 10 6 5 1]]
                        [fps (max-gap-ns (quot 1000000000 fps))]))))))
  (testing "an engine asked for less than 5 fps runs at 5, a frame every 200 ms, and says so to its
            driver (:fps in :open's ctx)"
    (is (= [5 5 5 6 60] (mapv #(:fps (se/create-driver-engine (:driver (rd/recording-driver)) {} (constantly [])
                                                               :fps %))
                              [1 3 5 6 60])))))

(deftest engine-sends-again-before-the-longest-gap-test
  (testing "at 1, 3, 5, 10 and 20 fps, paced by itself and by a show clock whose ticks stop, an
            engine sends the newest frame again before its longest gap passes, so its IDN config is
            never more than 250 ms from the last (Stream §2.2) and its link never idles for the
            1 s timeout (Hello §7.2)"
    (let [fake (dac/start!)
          frame (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])
          cases (vec (for [fps [1 3 5 10 20] clock? [false true]] [fps clock?]))
          ticks-ended (atom nil)
          ended (atom nil)]
      (show-time/reset-runtime!)
      (show-time/set-clock-running! true)
      (let [engines (mapv (fn [[fps clock?]]
                            (test-engines/create-engine "127.0.0.1" (constantly frame) :port (:port fake) :fps fps
                                              :output-config output-config/standard-config
                                              :frame-signal (when clock? show-time/frame-signal)))
                          cases)
            ports (atom [])]
        (try
          (run! se/start! engines)
          (reset! ports (mapv local-port engines))
          (let [t0 (System/nanoTime)]
            (doseq [k (range 18)]
              (park-until! (+ t0 (* k 16666667)))
              (publish!)))
          (reset! ticks-ended (System/nanoTime))
          (Thread/sleep 1200)
          (finally
            (reset! ended (System/nanoTime))
            (se/stop-all! engines)
            (show-time/set-clock-running! false)
            (show-time/reset-runtime!)))
        (is (dac/wait-for! #(= (count engines) (count (dac/closed-senders fake)))
                           2000)
            "every engine sent its close pair")
        (doseq [[[fps clock?] port] (map vector cases @ports)
                :let [label (str fps " fps, " (if clock? "paced by the clock" "paced by itself"))
                      fs (filterv #(and (= port (:port %)) (<= (long (:ns %)) (long @ended))) (dac/frames fake))
                      gaps (send-gaps-ms fs)
                      tail (when (seq fs) (/ (- (long @ended) (long (:ns (peek fs)))) 1e6))
                      steady (send-gaps-ms (filterv #(> (long (:ns %)) (+ (long @ticks-ended) 250000000)) fs))
                      pace ((if clock? longest-send-gap-ms own-send-pace-ms) fps)]]
          (is (<= 4 (count gaps)) (str label ": " (count gaps) " gaps"))
          (is (every? #(<= % (+ (longest-send-gap-ms fps) 30.0)) (cond-> gaps tail (conj tail)))
              (str label ": gaps of " (vec (distinct (map #(Math/round (double %)) gaps)))
                   " ms, then " (some-> tail double Math/round) " ms to the stop"))
          (is (and (<= 2 (count steady)) (every? #(<= (- pace 15.0) % (+ pace 30.0)) steady))
              (str label ": every " pace " ms once the ticks are gone, not "
                   (vec (distinct (map #(Math/round (double %)) steady))))))
        (let [found (dac/violations fake :commands fake-dac/app-commands)]
          (is (empty? found) (pr-str (take 5 found))))
        (dac/stop! fake)))))

(deftest engine-paces-itself-once-the-clock-stops-test
  (testing "a 10 fps engine that 60 ticks a second paced for 1 s paces itself once the clock
            stops: a frame every 100 ms from then, not first the 5 s of deadlines the ticks ran up"
    (let [fake (dac/start!)
          frame (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])
          engine (test-engines/create-engine "127.0.0.1" (constantly frame) :port (:port fake) :fps 10
                                   :output-config output-config/standard-config :frame-signal show-time/frame-signal)
          stopped (atom nil)]
      (show-time/reset-runtime!)
      (show-time/set-clock-running! true)
      (try
        (se/start! engine)
        (let [port (local-port engine)
              t0 (System/nanoTime)]
          (doseq [k (range 60)]
            (park-until! (+ t0 (* k 16666667)))
            (publish!))
          (reset! stopped (System/nanoTime))
          (show-time/set-clock-running! false)
          (Thread/sleep 700)
          (let [looked (System/nanoTime)
                fs (filterv (comp #{port} :port) (dac/frames fake))
                [before after] (split-with #(< (long (:ns %)) (long @stopped)) fs)
                gaps (send-gaps-ms (cons (last before) after))
                tail (/ (- looked (long (:ns (peek fs)))) 1e6)]
            (is (<= 6 (count after)) (str (count after) " frames in the 700 ms after the clock stopped"))
            (is (every? #(<= % 130.0) (conj gaps tail))
                (str "gaps of " (vec (distinct (map #(Math/round (double %)) gaps))) " ms from the last tick's frame, then "
                     (Math/round (double tail)) " ms without one"))))
        (finally
          (test-engines/stop! engine)
          (show-time/set-clock-running! false)
          (show-time/reset-runtime!)
          (let [found (dac/violations fake :commands fake-dac/app-commands)]
            (is (empty? found) (pr-str (take 5 found))))
          (dac/stop! fake))))))

(defn- calls-of [kind calls]
  (filterv #(= kind (first %)) calls))

(defn- dark-tail-lane-lit
  [frames]
  (into [] (comp (filter frame/any-points?) (map frame/->vectors)) frames))

(defn- start-driver-engine!
  [rec provider & opts]
  (se/start! (apply se/create-driver-engine (:driver rec) {:k 1} provider :id :rec opts)))

(deftest driver-gets-sanitized-frames-test
  (testing "C-1: the driver gets the provider's frame after sanitize-frame: the NaN point is
            dropped, and a dark copy goes in front of the lit first point"
    (let [rec (rd/recording-driver)
          engine (start-driver-engine! rec (constantly (frame/from-vectors [[0 0 1 1 1] [##NaN 0 1 1 1] [0.5 0.5 1 0 0]])))]
      (try
        (is (dac/wait-for! #(<= 3 (count @(:frames rec))) 2000))
        (finally
          (test-engines/stop! engine)))
      (is (seq (dark-tail-lane-lit @(:frames rec))) "lit frames went out")
      (is (every? #(= [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0] [0.5 0.5 1.0 0.0 0.0]] %) (dark-tail-lane-lit @(:frames rec))))
      (let [[kind config ctx] (first @(:calls rec))]
        (is (= [:open {:k 1} {:id :rec :scan-rate 25000 :fps 60}] [kind config (dissoc ctx :cancelled?)])
            "opened with its config and the engine's context")
        (is (fn? (:cancelled? ctx)) "which can say the open was given up on (G3)"))
      (is (= #{"output-streaming-rec"} (set (map second (calls-of :send @(:threads rec)))))
          "sent on the engine's own thread, named for a driver other than IDN"))))

(defn- latched-signal
  [ends waiting?]
  (let [sem (Semaphore. 0)]
    {:tick (constantly 0)
     :running? (constantly true)
     :wake! (fn [] (.release sem))
     :await (fn [_seen deadline-ns keep-waiting?]
              (reset! waiting? true)
              (let [left (- (long deadline-ns) (System/nanoTime))
                    woken? (and (keep-waiting?) (pos? left) (.tryAcquire sem left TimeUnit/NANOSECONDS))]
                (reset! waiting? false)
                (swap! ends conj [(if woken? :wake :deadline) (System/nanoTime)])))}))

(deftest stop-wakes-a-waiting-engine-at-once-test
  (testing "stop-all! wakes an engine waiting for a tick, which would otherwise wait to its
            keepalive deadline (200 ms at 5 fps)"
    (let [ends (atom [])
          waiting? (atom false)
          rec (rd/recording-driver)
          engine (start-driver-engine! rec (constantly (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0]])) :fps 5
                                       :frame-signal (latched-signal ends waiting?))]
      (try
        (is (dac/wait-for! #(and @waiting? (seq (calls-of :send @(:calls rec)))) 2000))
        (Thread/sleep 20)
        (let [t0 (System/nanoTime)]
          (se/stop-all! [engine])
          (let [[how at] (peek @ends)]
            (is (= :wake how) "the wait ended at the stop's wake")
            (is (< (- (long at) t0) 150000000) "within 150 ms of the stop")))
        (finally
          (test-engines/stop! engine))))))

(deftest record-outcome-does-not-hash-the-frame-test
  (testing "a send's outcome goes on the thumbnail without hashing the frame's points"
    (let [hashes (AtomicLong.)
          point (fn [] (reify
                         Object
                         (hashCode [_] (.incrementAndGet hashes) 0)
                         clojure.lang.IHashEq
                         (hasheq [_] (.incrementAndGet hashes) 0)))
          driver {:id :test/hash :send-frame! (fn [_ _ _] {:transfers 1 :duration-us 100.0})}
          engine (se/create-driver-engine driver {} (constantly []) :id :hash)
          owner (#'se/open-observation! engine (#'se/claim-run! engine))
          frame (vec (repeatedly 500 point))]
      (#'se/send-frame! engine frame ::session owner :normal (#'se/instant-ctx))
      (is (zero? (.get hashes)) (str (.get hashes) " point hashes for one send"))
      (is (identical? frame (get-in (se/thumbnail engine) [:last-ok :frame])) "the outcome is recorded"))))

(deftest one-stats-update-per-frame-test
  (testing "each frame sent writes the stats once"
    (let [rec (rd/recording-driver)
          seen (atom [0 0])
          engine (se/create-driver-engine (:driver rec) {:k 1} (constantly (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0]])) :id :rec)]
      (add-watch (:stats engine) ::count (fn [_ _ _ stats] (swap! seen (fn [[writes _]] [(inc writes) (:frames-sent stats)]))))
      (se/start! engine)
      (try
        (is (dac/wait-for! #(<= 2 (second @seen)) 2000))
        (let [[w0 f0] @seen]
          (is (dac/wait-for! #(<= (+ f0 10) (second @seen)) 2000))
          (let [[w1 f1] @seen]
            (is (<= (- w1 w0) (inc (- f1 f0))) (str (- w1 w0) " stats writes for " (- f1 f0) " frames"))))
        (finally
          (test-engines/stop! engine))))))

(deftest stop-all-warns-of-a-thread-still-running-after-its-join-test
  (with-redefs [se/STOP_JOIN_MS 100]
    (let [rec (rd/recording-driver {:block-send-ms {0 1500}})
          engine (start-driver-engine! rec (constantly (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0]])) :id :stuck-send)
          warnings (atom [])]
      (is (dac/wait-for! #(seq (calls-of :send @(:calls rec))) 1000) "the first send is under way")
      (with-redefs [log/log* (fn [_ level _ message] (when (= :warn level) (swap! warnings conj (str message))))]
        (se/stop-all! [engine]))
      (is (some #(re-find #"stuck-send" %) @warnings) (pr-str @warnings)))))

(deftest driver-error-calls-on-error-then-blanks-test
  (let [rec (rd/recording-driver {:fail-send? #{0}})
        engine (start-driver-engine! rec (constantly (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])))]
    (try
      (is (dac/wait-for! #(<= 4 (count @(:calls rec))) 2000))
      (finally
        (test-engines/stop! engine)
        (output-errors/clear!)))
    (is (= [[:send 2] [:on-error] [:send 0]] (subvec (vec (rest @(:calls rec))) 0 3))
        "the failed send, :on-error, then an empty frame")
    (is (every? #(= [:send 2] %) (drop-last se/DARK_FRAMES (subvec (vec (butlast (rest @(:calls rec)))) 3)))
        "then the frames again")
    (is (= (repeat se/DARK_FRAMES [:send 0]) (take-last se/DARK_FRAMES (butlast @(:calls rec))))
        "and the dark tail before the close")
    (is (= [:close] (peek @(:calls rec))))))

(defn- tick-of
  [f]
  (when (frame/any-points? f)
    (Math/round (* 1000.0 (frame/x f 0)))))

(defn- with-paced-driver-engine
  ([rec f] (with-paced-driver-engine rec {} f))
  ([rec opts f]
   (show-time/reset-runtime!)
   (show-time/set-clock-running! true)
   (let [engine (apply start-driver-engine! rec (:provider opts tick-provider)
                       (mapcat identity (merge {:frame-signal show-time/frame-signal} (dissoc opts :provider))))]
     (try
       (f engine)
       (finally
         (test-engines/stop! engine)
         (show-time/set-clock-running! false)
         (show-time/reset-runtime!))))))

(defn- sent-ticks [rec]
  (into [] (keep #(some-> (tick-of %) (mod 1000))) @(:frames rec)))

(defn- first-send-at
  [rec tick]
  (let [frames @(:frames rec)
        sends (keep-indexed (fn [i [kind]] (when (= :send kind) i)) @(:calls rec))]
    (when-let [k (first (keep-indexed (fn [i f] (when (= (mod tick 1000) (some-> (tick-of f) (mod 1000))) i))
                                      frames))]
      (nth sends k nil))))

(defn- woken-signal
  [woken]
  (assoc show-time/frame-signal :tick #(reset! woken ((:tick show-time/frame-signal)))))

(deftest device-paced-driver-waits-for-ready-test
  (testing "not ready twice, then ready: that tick's frame goes out then"
    (let [woken-for (atom nil)
          slow-tick (atom nil)
          polls (atom 0)
          rec (rd/recording-driver {:ready (fn []
                                             (if (and @slow-tick (= @slow-tick @woken-for))
                                               (< 2 (swap! polls inc))
                                               true))})]
      (with-paced-driver-engine rec {:frame-signal (woken-signal woken-for) :fps 5}
        (fn [engine]
          (let [a (publish!)]
            (is (dac/wait-for! #(some #{(mod a 1000)} (sent-ticks rec)) 1000) "a ready driver gets the tick at once")
            (reset! slow-tick (inc a))
            (let [b (publish!)
                  at (dac/wait-for! #(first-send-at rec b) 1000)
                  calls @(:calls rec)]
              (is (= (inc a) b))
              (is (some? at) "b's frame goes out")
              (when at
                (is (= [[:ready? false] [:ready? false] [:ready? true] [:send 2]]
                       (subvec calls (max 0 (- at 3)) (inc at)))
                    "asked again until it is ready, then sent"))
              (is (zero? (:frames-skipped (se/get-stats engine)))))))))))

(deftest device-paced-driver-skips-a-tick-test
  (testing "not ready for a whole interval: nothing is made or sent for that tick, it
            counts as skipped and as seen, so the engine waits for the next one"
    (let [woken-for (atom nil)
          blocked-tick (atom nil)
          made (atom [])
          provider (fn [] (let [f (tick-provider)] (swap! made conj (:tick (meta f))) f))
          rec (rd/recording-driver {:ready #(not (and @blocked-tick (= @blocked-tick @woken-for)))})]
      (with-paced-driver-engine rec {:frame-signal (woken-signal woken-for) :fps 5 :provider provider}
        (fn [engine]
          (let [a (publish!)]
            (is (dac/wait-for! #(some #{(mod a 1000)} (sent-ticks rec)) 1000))
            (reset! blocked-tick (inc a))
            (let [b (publish!)]
              (is (= (inc a) b))
              (is (dac/wait-for! #(= 1 (:frames-skipped (se/get-stats engine))) 1000))
              (let [polls (count (calls-of :ready? @(:calls rec)))]
                (Thread/sleep 20)
                (is (= polls (count (calls-of :ready? @(:calls rec))))
                    "not asked again before the next tick (or the keepalive)"))
              (let [c (publish!)]
                (is (dac/wait-for! #(some #{(mod c 1000)} (sent-ticks rec)) 1000) "the next tick goes out")
                (is (not-any? #{(mod b 1000)} (sent-ticks rec)) "the skipped tick never did")
                (is (not-any? #{b} @made) "nor was the frame provider asked for it")
                (is (= 1 (:frames-skipped (se/get-stats engine))))))))))))

(deftest driver-result-defaults-test
  (let [frame-result #'se/frame-result
        engine (se/create-driver-engine (:driver (rd/recording-driver)) {} (constantly []) :id :rec)
        three (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 -0.5 1.0 0.0 0.0] [1.0 1.0 0.0 0.0 1.0]])
        warnings (atom 0)]
    (testing "as given"
      (is (= [5 23960] (frame-result engine three {:transfers 5 :duration-us 23960}))))
    (testing "nil, or a key missing: 1 transfer, the frame's duration at the scan rate"
      (is (= [1 80] (frame-result engine three nil)) "(3 - 1) / 25 000 s")
      (is (= [1 16666] (frame-result engine [] nil)) "an empty frame lasts one frame interval")
      (is (= [5 80] (frame-result engine three {:transfers 5})))
      (is (= [1 23960] (frame-result engine three {:duration-us 23960}))))
    (with-redefs [log/log* (fn [_ level _ _] (when (= :warn level) (swap! warnings inc)))]
      (testing "a value of the wrong kind counts as missing, and is logged once per engine"
        (is (= [1 80] (frame-result engine three {:transfers -1})))
        (is (= [1 80] (frame-result engine three {:transfers "5" :duration-us ##NaN})))
        (is (= [1 80] (frame-result engine three :sent)))
        (is (= 1 @warnings)))
      (is (= [1 80] (frame-result engine three nil)))
      (is (= 1 @warnings) "nil isn't wrong"))
    (testing "the stats count the driver's transfers and duration"
      (let [rec (rd/recording-driver {:result (constantly {:transfers 5 :duration-us 23960})})
            engine (start-driver-engine! rec (constantly three))]
        (try
          (is (dac/wait-for! #(<= 3 (:frames-sent (se/get-stats engine))) 2000))
          (let [{:keys [frames-sent packets-sent frame-duration-us]} (se/get-stats engine)]
            (is (= (* 5 frames-sent) packets-sent))
            (is (= 23960 frame-duration-us)))
          (finally
            (test-engines/stop! engine)))))))

(deftest close-runs-once-test
  (testing "C-4: a session is closed once, on its own output-close-<id> thread"
    (let [rec (rd/recording-driver)
          engine (start-driver-engine! rec (constantly []))]
      (is (dac/wait-for! #(seq (calls-of :send @(:calls rec))) 2000))
      (test-engines/stop! engine)
      (test-engines/stop! engine)
      (#'se/close! engine)
      (is (= [[:close]] (calls-of :close @(:calls rec))))
      (is (= [[:close "output-close-rec"]] (calls-of :close @(:threads rec))))
      (is (nil? @(:session engine)) "the session is gone")
      (is (= [:close] (peek @(:calls rec))) "nothing is sent after it"))))

(deftest open-runs-on-the-streaming-thread-test
  (testing "C-7: start! returns at once, and the session is opened on the engine's own thread"
    (let [rec (rd/recording-driver {:block-open-ms {0 300}})
          t0 (System/nanoTime)
          engine (start-driver-engine! rec (constantly []))
          ms (/ (- (System/nanoTime) t0) 1e6)]
      (try
        (is (< ms 200) (str "start! took " ms " ms"))
        (is (nil? @(:session engine)) "not open yet")
        (is (dac/wait-for! #(seq (calls-of :send @(:calls rec))) 2000))
        (is (= {:config {:k 1}} @(:session engine)))
        (is (= [[:open "output-streaming-rec"]] (calls-of :open @(:threads rec))))
        (finally
          (test-engines/stop! engine))))))

(def ^:private lit-frame (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]))

(defn- kinds [calls]
  (mapv first calls))

(defn- engine-error []
  (get-in (output-errors/snapshot) [[:engine :rec] :message]))

(defn- check-reopen!
  [rec failed]
  (let [engine (start-driver-engine! rec (constantly lit-frame))]
    (try
      (is (dac/wait-for! #(seq (calls-of :close @(:calls rec))) 2000) "the session is closed")
      (let [t0 (System/nanoTime)]
        (is (re-find failed (str (engine-error))) "the error is reported under [:engine id]")
        (is (nil? @(:session engine)) "and the session is cleared")
        (is (= 1 (count (calls-of :open @(:calls rec)))) "not opened again at once")
        (is (dac/wait-for! #(= 2 (count (calls-of :open @(:calls rec)))) 3000) "then opened again")
        (let [ms (/ (- (System/nanoTime) t0) 1e6)]
          (is (< (- se/REOPEN_MS 150) ms (+ se/REOPEN_MS 1000)) (str "reopened " ms " ms after the close"))))
      (is (dac/wait-for! #(nil? (engine-error)) 2000) "the error clears once a frame goes out again")
      (is (some? @(:session engine)))
      (finally
        (test-engines/stop! engine)
        (output-errors/clear!)))
    (let [calls @(:calls rec)]
      (is (not-any? #{[:on-error] [:send 0]} (take-while #(not= [:close] %) calls))
          "no :on-error and no blanking frame to the dead session")
      (is (= [:close :close] (kinds (calls-of :close calls))) "each session closed once (C-4): one by the reopen, one by Stop")
      (is (= #{"output-close-rec"} (set (map second (calls-of :close @(:threads rec))))))
      (is (= #{"output-streaming-rec"} (set (map second (calls-of :open @(:threads rec))))))
      calls)))

(deftest reopen-error-closes-and-reopens-test
  (with-redefs [se/REOPEN_MS 300]
    (testing "G1: a send throws {:reopen? true}"
      (let [rec (rd/recording-driver {:fail-send? #(when (= 3 %) {:reopen? true})})
            calls (check-reopen! rec #"test: send 3 failed")]
        (is (= [:open :send :send :send :send :close :open :send] (subvec (kinds calls) 0 8))
            "the fourth send fails, the session is closed, then a new one streams")))
    (testing "G1: :ready? throws {:reopen? true}"
      (let [rec (rd/recording-driver {:ready (constantly true) :fail-ready? #(when (= 2 %) {:reopen? true})})
            calls (check-reopen! rec #"test: ready\? 2 failed")]
        (is (= [:open :ready? :send :ready? :send :ready? :close :open :ready? :send] (subvec (kinds calls) 0 10))
            "nothing is sent to the session after its :ready? asked for the reopen")))))

(deftest error-without-reopen-keeps-the-session-test
  (testing "without :reopen? (here false), an error is handled as before: :on-error, the blanking
            frame, and the same session goes on"
    (let [rec (rd/recording-driver {:fail-send? #(when (= 2 %) {:reopen? false})})
          engine (start-driver-engine! rec (constantly lit-frame))]
      (try
        (is (dac/wait-for! #(some? @(:session engine)) 1000))
        (let [session @(:session engine)]
          (is (dac/wait-for! #(<= 8 (count (calls-of :send @(:calls rec)))) 2000))
          (is (identical? session @(:session engine)) "the session is kept"))
        (finally
          (test-engines/stop! engine)
          (output-errors/clear!)))
      (let [calls @(:calls rec)]
        (is (= [[:send 2] [:send 2] [:send 2] [:on-error] [:send 0] [:send 2]] (subvec (vec (rest calls)) 0 6)))
        (is (= 1 (count (calls-of :open calls))) "opened once")
        (is (= [[:close]] (calls-of :close calls)) "closed once, by Stop")
        (is (= [:close] (peek calls)))))))

(defn- dark-tail-lane-tail
  [calls]
  (let [before-close (vec (take-while #(not= [:close] %) calls))]
    (subvec before-close (max 0 (- (count before-close) 4)))))

(deftest stop-all-interrupted-still-joins-each-engine-test
  (testing "C-13: an interrupt during stop-all! ends no engine's join early, and stays set"
    (let [rec-a (rd/recording-driver)
          rec-b (rd/recording-driver)
          engines [(start-driver-engine! rec-a (constantly lit-frame))
                   (start-driver-engine! rec-b (constantly lit-frame) :id :rec-b)]
          interrupted-after (promise)
          stopper (Thread. (fn []
                             (se/stop-all! engines)
                             (deliver interrupted-after (Thread/interrupted))))]
      (is (dac/wait-for! #(and (<= 3 (count (calls-of :send @(:calls rec-a))))
                               (<= 3 (count (calls-of :send @(:calls rec-b))))) 2000))
      (.start stopper)
      (LockSupport/parkNanos 5000000)
      (.interrupt stopper)
      (.join stopper 3000)
      (is (true? (deref interrupted-after 0 nil)))
      (doseq [rec [rec-a rec-b]]
        (is (= [[:send 0] [:send 0] [:send 0]] (subvec (dark-tail-lane-tail @(:calls rec)) 1)))
        (is (= [:close] (peek @(:calls rec))))))))

(deftest stop-sends-a-dark-tail-before-the-close-test
  (testing "C-13: Stop sends [] DARK_FRAMES times, an interval apart, on the streaming thread, then closes"
    (let [rec (rd/recording-driver)
          engine (start-driver-engine! rec (constantly lit-frame))]
      (is (dac/wait-for! #(<= 3 (count (calls-of :send @(:calls rec)))) 2000))
      (test-engines/stop! engine)
      (let [calls @(:calls rec)]
        (is (= 3 se/DARK_FRAMES))
        (is (= [[:send 2] [:send 0] [:send 0] [:send 0]] (dark-tail-lane-tail calls)))
        (is (= [:close] (peek calls)))
        (is (= #{"output-streaming-rec"} (set (map second (calls-of :send @(:threads rec)))))))))
  (testing "a device-paced driver is asked :ready? before each, and a dark frame it isn't ready for is skipped"
    (let [ready (atom true)
          rec (rd/recording-driver {:ready (fn [] @ready)
                                    :unchecked {:c-13 "test: the driver is never ready for the tail"}})
          engine (start-driver-engine! rec (constantly lit-frame))]
      (is (dac/wait-for! #(<= 3 (count (calls-of :send @(:calls rec)))) 2000))
      (reset! ready false)
      (let [sent (count (calls-of :send @(:calls rec)))
            t0 (System/nanoTime)]
        (test-engines/stop! engine)
        (is (< (/ (- (System/nanoTime) t0) 1e6) 500) "each wait is at most one interval")
        (is (= [] (filterv #(= [:send 0] %) (drop sent (calls-of :send @(:calls rec))))))))))

(deftest reopen-gets-no-dark-tail-test
  (with-redefs [se/REOPEN_MS 5000]
    (let [rec (rd/recording-driver {:fail-send? #(when (= 2 %) {:reopen? true})})
          engine (start-driver-engine! rec (constantly lit-frame))]
      (try
        (is (dac/wait-for! #(seq (calls-of :close @(:calls rec))) 2000))
        (finally
          (test-engines/stop! engine)
          (output-errors/clear!)))
      (is (= [:open :send :send :send :close] (kinds @(:calls rec)))
          "C-8: the dead session gets its close and nothing else"))))

(deftest stuck-send-gets-its-close-without-a-tail-test
  (with-redefs [se/STOP_JOIN_MS 100]
    (let [rec (rd/recording-driver {:block-send-ms {1 1500}})
          engine (start-driver-engine! rec (constantly lit-frame) :id :stuck-tail)]
      (is (dac/wait-for! #(pos? @(:blocked rec)) 2000) "the second send is stuck")
      (se/stop-all! [engine])
      (is (dac/wait-for! #(zero? @(:blocked rec)) 2000) "the close ended it")
      (Thread/sleep 100)
      (is (= [:open :send :send :close] (kinds @(:calls rec))) "C-4: closed under it, and nothing sent after"))))

(deftest never-sent-gets-no-tail-test
  (let [rec (rd/recording-driver {:block-open-ms {0 300}})
        engine (start-driver-engine! rec (constantly lit-frame))]
    (Thread/sleep 50)
    (test-engines/stop! engine)
    (is (dac/wait-for! #(= [:open :close] (kinds @(:calls rec))) 2000) (pr-str @(:calls rec)))))

(defn- late-tail-cutoff
  ^long [engine]
  (- (long @(:stop-deadline engine)) (quot (timing/fps->interval-nanos 5) 4)))

(defn- late-tail-held-engine
  [ready-of]
  (let [armed (atom false)
        stuck (promise)
        refs (promise)
        rec (rd/recording-driver
             (cond-> {:result (fn [frame]
                                (when (and (frame/any-points? frame) (compare-and-set! armed true false))
                                  (deliver stuck true)
                                  (let [e (:engine @refs)]
                                    (dac/wait-for! #(not (se/running? e)) 2000)
                                    (park-until! (+ (late-tail-cutoff e) 1000000))))
                                nil)}
               ready-of (assoc :ready (ready-of refs))))
        engine (start-driver-engine! rec (constantly lit-frame) :fps 5)]
    (deliver refs {:rec rec :engine engine})
    {:rec rec :engine engine :armed armed :stuck stuck}))

(defn- late-tail-stop!
  [{:keys [rec engine armed stuck]}]
  (is (dac/wait-for! #(<= 2 (count (calls-of :send @(:calls rec)))) 2000))
  (reset! armed true)
  (is (deref stuck 2000 false) "a lit send is under way")
  (let [stopper (doto (Thread. ^Runnable #(se/stop-all! [engine]) "output-lifecycle") (.start))]
    (is (dac/wait-for! #(not (se/running? engine)) 2000))
    stopper))

(defn- second-run [calls]
  (rest (drop-while #(not= [:close] %) calls)))

(deftest lit-send-late-for-the-tail-gets-one-dark-frame-test
  (testing "C-13: a lit send that returns past the tail's cutoff, while the stop still waits for its deadline, gets one [] at once before the close"
    (with-redefs [se/STOP_JOIN_MS 400]
      (let [{:keys [rec] :as held} (late-tail-held-engine nil)
            stopper (late-tail-stop! held)]
        (.join ^Thread stopper 3000)
        (is (= [[:send 2] [:send 0]] (take-last 2 (dark-tail-lane-tail @(:calls rec)))))
        (is (= [:close] (peek @(:calls rec))))))))

(defn- ready-once-closed
  [refs]
  (fn []
    (let [{:keys [rec engine]} @refs]
      (when-not (se/running? engine)
        (dac/wait-for! #(some #{[:close]} @(:calls rec)) 3000))
      true)))

(deftest late-dark-frame-after-a-slow-ready-goes-nowhere-test
  (testing "C-3: the late []'s :ready? that returns after the stop closed the session under it sends nothing"
    (with-redefs [se/STOP_JOIN_MS 400]
      (let [{:keys [rec engine] :as held} (late-tail-held-engine ready-once-closed)
            ^Thread streaming @(:thread engine)
            stopper (late-tail-stop! held)]
        (.join ^Thread stopper 3000)
        (.join streaming 3000)
        (is (not (.isAlive streaming)))
        (is (= [:close] (peek (filterv #(not= :ready? (first %)) @(:calls rec)))))))))

(deftest a-second-stop-keeps-the-first-stops-deadline-test
  (testing "a second stop-all! while the first waits leaves the first's deadline, which its join and the tail share"
    (with-redefs [se/STOP_JOIN_MS 400]
      (let [{:keys [rec engine] :as held} (late-tail-held-engine nil)
            stopper (late-tail-stop! held)
            deadline @(:stop-deadline engine)]
        (park-until! (+ (System/nanoTime) 5000000))
        (is (= [] (se/stop-all! [engine])) "the second stop has nothing to stop")
        (is (= deadline @(:stop-deadline engine)))
        (.join ^Thread stopper 3000)
        (testing "and a restart's stop gets a deadline of its own"
          (se/start! engine)
          (is (dac/wait-for! #(<= 2 (count (calls-of :send (second-run @(:calls rec))))) 2000))
          (test-engines/stop! engine)
          (is (< (long deadline) (long @(:stop-deadline engine))))
          (is (= [[:send 2] [:send 0] [:send 0] [:send 0]] (dark-tail-lane-tail (second-run @(:calls rec))))))))))

(deftest stop-gives-up-at-its-deadline-not-before-test
  (testing "C-4: a stop whose engine still sends closes its session under it at the deadline, never before"
    (with-redefs [se/STOP_JOIN_MS 100]
      (let [rec (rd/recording-driver {:block-send-ms {1 1500}})
            engine (start-driver-engine! rec (constantly lit-frame) :id :stuck-tail)
            closed-at (atom nil)]
        (is (dac/wait-for! #(pos? @(:blocked rec)) 2000) "the second send is stuck")
        (add-watch (:session engine) ::closed (fn [_ _ old new] (when (and old (nil? new)) (reset! closed-at (System/nanoTime)))))
        (se/stop-all! [engine])
        (is (some? @closed-at) "the stop closed the session")
        (is (when-let [t @closed-at] (<= (long @(:stop-deadline engine)) (long t))))))))

(defn- until-cancelled
  [seen then]
  (fn [_ _ {:keys [cancelled?]}]
    (swap! seen conj [:first (cancelled?)])
    (let [deadline (+ (System/nanoTime) 3000000000)]
      (loop []
        (cond
          (cancelled?) (do (swap! seen conj [:cancelled (System/nanoTime)])
                           (then))
          (< (System/nanoTime) deadline) (do (Thread/sleep 2) (recur)))))))

(deftest open-sees-cancelled-after-stop-test
  (testing "G3: ctx's :cancelled? is false while the engine runs and true once it stops, so a
            long :open can give up; one that throws then isn't reported, and Stop doesn't wait
            out STOP_JOIN_MS"
    (let [seen (atom [])
          rec (rd/recording-driver {:on-open (until-cancelled seen #(throw (ex-info "test: open gave up" {})))})
          engine (start-driver-engine! rec (constantly lit-frame))
          ^Thread thread @(:thread engine)]
      (is (dac/wait-for! #(seq @seen) 1000) "the open is under way")
      (Thread/sleep 50)
      (is (= [[:first false]] @seen) "not cancelled while it runs")
      (let [t0 (System/nanoTime)]
        (test-engines/stop! engine)
        (let [ms (/ (- (System/nanoTime) t0) 1e6)
              [_ at] (second @seen)]
          (is (< ms 300) (str "Stop took " ms " ms"))
          (is (some? at) "the open saw it")
          (when at
            (is (< (/ (- at t0) 1e6) 100) "within a few ms of Stop"))))
      (is (= [:open] (kinds @(:calls rec))) "nothing sent, nothing to close")
      (is (nil? (engine-error)) "an open given up on while stopping isn't reported")
      (is (not (.isAlive thread)) "the streaming thread has ended")))
  (testing "an :open that returns a session after Stop anyway: that session is closed at once, and
            never sent to"
    (let [seen (atom [])
          rec (rd/recording-driver {:on-open (until-cancelled seen (constantly nil))})
          engine (start-driver-engine! rec (constantly lit-frame))]
      (is (dac/wait-for! #(seq @seen) 1000))
      (test-engines/stop! engine)
      (is (dac/wait-for! #(= [:open :close] (kinds @(:calls rec))) 1000) (pr-str @(:calls rec)))
      (is (nil? @(:session engine)))
      (is (nil? (engine-error))))))

(deftest driver-max-points-is-honoured-test
  (testing "F-5 (C-12): a driver's :max-points-per-frame cuts the frame before :send-frame!, ending on a dark hold"
    (let [rec (rd/recording-driver {:id :test/small-dac})
          lit (fn [i] [(/ i 10.0) 0.0 1.0 1.0 1.0])
          frame (frame/from-vectors (into [[0.0 0.0 0.0 0.0 0.0]] (map lit (range 1 10))))
          engine (se/start! (se/create-driver-engine (assoc-in (:driver rec) [:capabilities :max-points-per-frame] 4)
                                                     {} (constantly frame) :id :rec))]
      (try
        (is (dac/wait-for! #(<= 3 (count @(:frames rec))) 2000))
        (finally
          (test-engines/stop! engine)))
      (is (every? #(= [[0.0 0.0 0.0 0.0 0.0] (lit 1) (lit 2) [0.2 0.0 0.0 0.0 0.0]] %) (dark-tail-lane-lit @(:frames rec))))))
  (testing "no limit, or one that isn't a count, sends the frame whole"
    (doseq [limit [nil 0 -3 ##NaN "4" 1e30]]
      (let [rec (rd/recording-driver {:id :test/any-dac})
            frame (frame/from-vectors (into [[0.0 0.0 0.0 0.0 0.0]] (for [i (range 1 12)] [(/ i 12.0) 0.0 1.0 1.0 1.0])))
            engine (se/start! (se/create-driver-engine (assoc-in (:driver rec) [:capabilities :max-points-per-frame] limit)
                                                       {} (constantly frame) :id :rec))]
        (try
          (is (dac/wait-for! #(seq @(:frames rec)) 2000))
          (finally
            (test-engines/stop! engine)))
        (is (every? #(= (frame/->vectors frame) %) (dark-tail-lane-lit @(:frames rec))) (pr-str limit))))))

(deftest busy-message-test
  (doseq [[data message] [[{:busy? true :holder "ShowCtl on 10.0.0.3"} "In use by ShowCtl on 10.0.0.3"]
                          [{:busy? true :holder "  ShowCtl  "} "In use by ShowCtl"]
                          [{:busy? true :holder (apply str (repeat 300 "h"))} (str "In use by " (apply str (repeat 200 "h")))]
                          [{:busy? true} "In use by another program"]
                          [{:busy? true :holder 42} "In use by another program"]
                          [{:busy? true :holder "  "} "In use by another program"]]]
    (is (= message (se/busy-message (ex-info "test: busy" data))) (pr-str data))))

(defn- polled-engine
  [rec]
  (se/create-driver-engine (:driver rec) {} (constantly []) :id :polled))

(deftest poll-driver-status-asks-only-a-running-session-test
  (let [loader (URLClassLoader. (into-array URL []) (.getContextClassLoader (Thread/currentThread)))
        loaders (atom #{})
        rec (rd/recording-driver {:unchecked {:c-7 "it opens a session and polls :status from the test's own thread"}
                                  :status (fn [_]
                                            (swap! loaders conj (.getContextClassLoader (Thread/currentThread)))
                                            {:level :warning :message "Interlock open" :info {:f inc :n 1}})})
        e (se/create-driver-engine (assoc (:driver rec) ::driver/loader loader) {} (constantly []) :id :polled)
        asked #(count (calls-of :status @(:calls rec)))]
    (testing "C-9: not asked before there is a session, nor while the engine isn't running"
      (is (nil? (se/poll-driver-status! e)))
      (reset! (:running? e) true)
      (is (nil? (se/poll-driver-status! e)))
      (reset! (:running? e) false)
      (reset! (:session e) ((:open (:driver rec)) {} {:id :polled}))
      (is (nil? (se/poll-driver-status! e)))
      (is (zero? (asked))))
    (testing "running with a session: asked on the calling thread, with the driver's own loader, and kept sanitized"
      (reset! (:running? e) true)
      (is (= {:level :warning :message "Interlock open" :info {:n 1}} (se/poll-driver-status! e)))
      (is (= {:level :warning :message "Interlock open" :info {:n 1}} (se/driver-status e)))
      (is (= [[:status (.getName (Thread/currentThread))]] (calls-of :status @(:threads rec))))
      (is (= #{loader} @loaders)))
    (testing "once it stops, the last status goes"
      (reset! (:running? e) false)
      (is (nil? (se/poll-driver-status! e)))
      (is (nil? (se/driver-status e)))
      (is (= 1 (asked))))))

(deftest poll-driver-status-ignores-what-throws-test
  (let [mode (atom :ok)
        rec (rd/recording-driver {:unchecked {:c-7 "it opens a session and polls :status from the test's own thread"}
                                  :status (fn [_]
                                            (case @mode
                                              :ok {:level :warning :message "Interlock open"}
                                              :throw (throw (ex-info "test: status broke" {}))
                                              :error (throw (StackOverflowError. "test: status overflowed"))
                                              :string "fine"))})
        e (polled-engine rec)
        warnings (atom [])]
    (reset! (:session e) ((:open (:driver rec)) {} {:id :polled}))
    (reset! (:running? e) true)
    (output-errors/clear!)
    (with-redefs [log/log* (fn [_ level _ message]
                             (when (and (= :warn level) (re-find #":status" (str message)))
                               (swap! warnings conj message)))]
      (is (= {:level :warning :message "Interlock open"} (se/poll-driver-status! e)))
      (doseq [m [:throw :throw :error :error :string :string]]
        (reset! mode m)
        (is (nil? (se/poll-driver-status! e)) (str m ": nothing"))
        (is (nil? (se/driver-status e)) (str m ": and the status before it is gone"))))
    (is (= 7 (count (calls-of :status @(:calls rec)))) "asked each time")
    (is (= 1 (count @warnings)) (str "any throwable, an Error too, logged once: " (pr-str @warnings)))
    (is (nil? (get (output-errors/snapshot) [:engine :polled])) "and not an error of the engine")))

(deftest push-driver-unchanged-by-pull-test
  (testing "a push driver: the provider is called with no request, each tick's frame goes out
            once and in order, as the provider made it, and the driver is asked nothing else"
    (let [provider-args (atom #{})
          rec (rd/recording-driver)
          provider (fn [& args] (swap! provider-args conj (count args)) (tick-provider))]
      (show-time/reset-runtime!)
      (show-time/set-clock-running! true)
      (let [engine (start-driver-engine! rec provider :frame-signal show-time/frame-signal)]
        (try
          (let [t0 (System/nanoTime)
                published (vec (for [k (range 10)]
                                 (do (park-until! (+ t0 (* k 16666667)))
                                     (let [tick (publish!)]
                                       (dac/wait-for! #(some #{(mod tick 1000)} (sent-ticks rec)) 1000)
                                       tick))))]
            (is (= (mapv #(mod % 1000) published) (vec (dedupe (sent-ticks rec))))
                "every tick, in order")
            (is (every? #(= (tick-frame (tick-of %)) %) (filter frame/any-points? @(:frames rec))))
            (is (zero? (:frames-skipped (se/get-stats engine)))))
          (finally
            (test-engines/stop! engine)
            (show-time/set-clock-running! false)
            (show-time/reset-runtime!))))
      (is (= #{0} @provider-args) "provider called with no request")
      (is (= #{:open :send :close} (set (map first @(:calls rec))))))))

(deftest open-waits-for-its-slot-test
  (let [opened (promise)
        rec (rd/recording-driver {:id :test/slotted :on-open (fn [_ _ _] (deliver opened (System/nanoTime)))})
        engine (se/create-driver-engine (:driver rec) {} (constantly []) :id :slotted)
        t0 (System/nanoTime)]
    (se/start! engine 200)
    (try
      (let [at (deref opened 3000 nil)]
        (is at "the driver opened")
        (is (<= 200 (/ (- (long at) t0) 1e6)) "no sooner than its slot"))
      (finally (se/stop-all! [engine])))))

(deftest stop-during-the-slot-calls-no-driver-test
  (let [rec (rd/recording-driver {:id :test/slotted})
        engine (se/create-driver-engine (:driver rec) {} (constantly []) :id :slotted)]
    (se/start! engine 5000)
    (Thread/sleep 100)
    (let [t0 (System/nanoTime)]
      (se/stop-all! [engine])
      (is (< (/ (- (System/nanoTime) t0) 1e6) 200) "the stop ends the wait at once"))
    (is (= [] @(:calls rec)) "no :open, :send-frame! or :close!")
    (is (not (se/running? engine)))))

(defn- latency-samples
  [engine-id]
  (:samples (first (filter #(= [:test/recording engine-id] [(:driver-id %) (:projector-id %)])
                           (profiler/send-samples)))))

(defn- park-ms!
  [ms]
  (let [until (+ (System/nanoTime) (timing/ms->nanos ms))]
    (while (< (System/nanoTime) until)
      (LockSupport/parkNanos (- until (System/nanoTime))))))

(defn- median-of [xs]
  (nth (sort xs) (quot (count xs) 2)))

(defn- slow-provider
  [park-ms]
  (let [n (AtomicLong. 5000000)]
    (fn provide
      ([] (provide nil))
      ([request]
       (park-ms! park-ms)
       (with-meta (cond-> (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])
                    request (point-budget/fill (:point-budget request) (:max-points request)))
         {:tick (.incrementAndGet n) :at-ns (System/nanoTime)})))))

(defn- parking-result
  [park-ms]
  (fn [_frame]
    (park-ms! park-ms)
    nil))

(deftest sends-record-each-part-test
  (testing "each send records the projector's frame (the provider) and the driver's send apart,
            the tick it drew, and for a buffered driver its device queue"
    (doseq [[kind opts id] [[:push {} (keyword (gensym "latency-push-"))]
                            [:pull {:fifo {:capacity 8192 :scan-rate 30000}} (keyword (gensym "latency-pull-"))]]]
      (let [rec (rd/recording-driver (assoc opts :result (parking-result 1)))
            engine (start-driver-engine! rec (slow-provider 6) :id id :lead-ms-of (constantly 20))]
        (try
          (is (dac/wait-for! #(<= 5 (:frames-sent (se/get-stats engine))) 3000))
          (finally
            (test-engines/stop! engine)))
        (let [samples (latency-samples id)]
          (is (= (count samples) (:frames-sent (se/get-stats engine))) (str kind ": one sample a send, and none for the dark tail"))
          (is (every? #(<= (timing/ms->nanos 1) (:send-ns %)) samples) (str kind ": the driver's 1 ms in the send"))
          (is (every? #(<= (timing/ms->nanos 6) (:frame-ns %)) samples) (str kind ": the provider's 6 ms in the frame"))
          (is (< (median-of (map :send-ns samples)) (median-of (map :frame-ns samples)))
              (str kind ": and not in the send, which holds only the driver's 1 ms"))
          (is (every? #(< 5000000 (long (:tick %))) samples) (str kind ": the tick its frame drew"))
          (is (apply < (map :sent-ns samples)))
          (if (= :pull kind)
            (is (some #(some? (:queued-us %)) samples) "the device queue the pull step saw")
            (is (every? #(nil? (:queued-us %)) samples) "a push driver has none")))))))

(deftest recovery-and-dark-frames-record-nothing-test
  (let [id (keyword (gensym "latency-recover-"))
        rec (rd/recording-driver {:fail-send? #{0}})
        engine (start-driver-engine! rec (slow-provider 0) :id id)]
    (try
      (is (dac/wait-for! #(<= 3 (:frames-sent (se/get-stats engine))) 2000))
      (finally
        (test-engines/stop! engine)
        (output-errors/clear!)))
    (is (< (count (latency-samples id)) (count (calls-of :send @(:calls rec))))
        "the failed send, its blank and the dark tail went out")
    (is (= (count (latency-samples id)) (:frames-sent (se/get-stats engine)))
        "and only the sends that returned a frame are timed")))
