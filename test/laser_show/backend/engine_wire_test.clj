(ns laser-show.backend.engine-wire-test
  "One streaming engine with a fixed frame provider, observed on the fake DAC."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [idn-mock.receiver :as dac]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as oe]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as oc]
            [laser-show.idn.stream :as stream]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]))

(def ^:dynamic *dac* nil)

(def ^:private engines (atom []))

(def ^:private broken-on-purpose (atom #{}))

(defn- breaks!
  "The test breaks these stream rules on purpose (idn-mock.wire/check), so the
   fixture's check leaves them out."
  [& rules]
  (swap! broken-on-purpose into rules))

(defn- with-fake-dac
  "Each test streams to its own fake DAC. Afterwards every engine is stopped
   and everything that arrived is checked against the stream rules."
  [f]
  (let [fake (dac/start!)]
    (reset! broken-on-purpose #{})
    (try
      (binding [*dac* fake] (f))
      (finally
        (run! se/stop! @engines)
        (reset! engines [])
        (let [found (dac/violations fake :commands #{0x40 0x44} :skip @broken-on-purpose)]
          (is (empty? found) (str "the stream breaks IDN rules: " (pr-str (take 5 found)))))
        (dac/stop! fake)))))

(use-fixtures :each with-fake-dac)

(defn- start-engine!
  "Start an engine streaming provider to the fake DAC. It is stopped after the
   test even when the test fails."
  [provider & opts]
  (let [engine (apply se/create-engine "127.0.0.1" provider :port (:port *dac*) opts)]
    (swap! engines conj engine)
    (se/start! engine)))

(defn- first-frame-message
  "The first message in msgs that carries a frame, whole (0x02) or its
   first fragment (0x03), whether the decoder counted it as one or not."
  [msgs]
  (first (filter (comp #{0x02 0x03} :chunk-type) msgs)))

(defn- port-of
  "The engine's source port, which identifies it on the fake DAC (once its
   streaming thread has opened the session)."
  [engine]
  (dac/wait-for! #(some? @(:session engine)) 1000)
  (.getLocalPort ^java.net.DatagramSocket (:socket @(:session engine))))

(defn- wait-for-frames! [n]
  (dac/wait-for! #(>= (count (dac/frames *dac*)) n) 3000))

(def ^:private frame
  [[-1.0 -1.0 0.0 0.0 0.0]
   [0.0 0.0 0.5 0.5 0.5]
   [0.5 0.5 0.999 0.999 0.999]
   [1.0 1.0 1.0 1.0 1.0]])

(defn- close-pair? [[close rt-close]]
  (and (= hello/CMD_RT_CHANNEL_MESSAGE (:cmd close))
       (= stream/CHUNK_TYPE_VOID (:chunk-type close))
       (:close? close)
       (= hello/CMD_RT_CLOSE (:cmd rt-close))
       (nil? (:payload rt-close))))


(deftest sequence-counts-up-including-close-test
  (let [engine (start-engine! (constantly frame))]
    (is (wait-for-frames! 5))
    (se/stop! engine)
    (is (dac/wait-for! #(close-pair? (take-last 2 (dac/messages *dac*))) 1000))
    (let [msgs (dac/messages *dac*)]
      (is (= (range 1 (inc (count msgs))) (map :seq msgs))
          "1, 2, 3, … with no gaps, close packets included")
      (is (= 1 (count (set (map :port msgs)))) "one sender"))))

(deftest first-message-carries-config-test
  (doseq [output-config [oc/standard-config oc/default-config oc/compact-config]]
    (testing (oc/config-name output-config)
      (let [engine (start-engine! (constantly frame) :channel-id 5 :service-id 5
                                  :output-config output-config)
            port (port-of engine)
            _ (is (dac/wait-for! #(seq (filter (comp #{port} :port) (dac/frames *dac*))) 3000))
            first-msg (first (filter (comp #{port} :port) (dac/messages *dac*)))
            [_ padded-tags] (stream/calculate-scwc (stream/get-tags-for-config output-config))]
        (se/stop! engine)
        (is (= {:seq 1 :channel-id 5 :has-config? true :service-id 5
                :service-mode stream/SERVICE_MODE_GRAPHIC_DISCRETE :close? false
                :tags padded-tags}
               (select-keys first-msg [:seq :channel-id :has-config? :service-id
                                       :service-mode :close? :tags])))))))

(defn- config-to-config-us
  "µs between the frames from port that carried the configuration."
  [port]
  (let [ts (into [] (comp (filter (comp #{port} :port)) (filter :has-config?) (map :timestamp))
                 (dac/frames *dac*))]
    (mapv - (rest ts) ts)))

(deftest config-repeats-within-250ms-test
  (testing "From one config to the next at most 250 ms (engine clock; Stream §2.2): at 60 fps, and at
            6 fps (frames 166.7 ms apart) lit and empty. The fixture's check holds every frame to it too"
    (doseq [[fps provided frames-to-wait] [[60 frame 30] [6 frame 6] [6 [] 6]]]
      (let [engine (start-engine! (constantly provided) :fps fps :output-config oc/standard-config)
            port (port-of engine)
            mine #(filterv (comp #{port} :port) (dac/frames *dac*))
            label (str fps " fps, " (if (seq provided) "lit" "empty"))]
        (is (dac/wait-for! #(<= frames-to-wait (count (mine))) 3000) label)
        (se/stop! engine)
        (is (:has-config? (first-frame-message (filterv (comp #{port} :port) (dac/messages *dac*)))) label)
        (let [gaps (config-to-config-us port)]
          (is (seq gaps) (str label ": the config repeats"))
          (is (every? #(<= % 250000) gaps) (str label ": " gaps " µs from config to config")))))))

(deftest samples-match-quantized-input-test
  (doseq [[output-config expected]
          {oc/standard-config [[-32767 -32767 0 0 0] [0 0 127 127 127]
                               [16383 16383 254 254 254] [32767 32767 255 255 255]]
           oc/default-config [[-32767 -32767 0 0 0] [0 0 32767 32767 32767]
                              [16383 16383 65469 65469 65469] [32767 32767 65535 65535 65535]]
           oc/compact-config [[-127 -127 0 0 0] [0 0 127 127 127]
                              [64 64 254 254 254] [127 127 255 255 255]]}]
    (testing (oc/config-name output-config)
      (let [engine (start-engine! (constantly frame) :output-config output-config)
            port (port-of engine)
            mine #(filterv (comp #{port} :port) (dac/frames *dac*))]
        (is (dac/wait-for! #(<= 3 (count (mine))) 3000))
        (se/stop! engine)
        (let [fs (mine)]
          (is (some :has-config? fs))
          (is (some (complement :has-config?) fs))
          (is (every? #(= expected (:samples %)) fs)))))))

(deftest idle-provider-sends-empty-frames-test
  (state/init-state! (domains/build-initial-state))
  (state/assoc-in-state! [:playback :playing?] false)
  (let [provider (:frame-provider (me/create-engine-for-projector
                                   :idle {:host "127.0.0.1" :zone-groups [:all]}))
        engine (start-engine! provider)]
    (is (wait-for-frames! 5))
    (se/stop! engine)
    (let [fs (dac/frames *dac*)]
      (is (seq fs))
      (is (every? #(= [] (:samples %)) fs) "every frame message has 0 samples"))))

(deftest stop-sends-close-pair-then-silence-test
  (let [engine (start-engine! (constantly frame) :channel-id 2 :service-id 2)]
    (is (wait-for-frames! 3))
    (se/stop! engine)
    (is (dac/wait-for! #(close-pair? (take-last 2 (dac/messages *dac*))) 1000))
    (let [[close] (take-last 2 (dac/messages *dac*))]
      (is (= 2 (:channel-id close))))
    (is (dac/quiet? *dac* 300) "nothing arrives after the close pair")
    (is (not (se/running? engine)))))


;; Phase 2: nothing unsafe reaches the wire

(def ^:private dark-then-lit
  "[d(-0.5,0) [0.5 0 1 1 1]] on the wire (16/8)"
  [[-16383 0 0 0 0] [16383 0 255 255 255]])

(defn- frames-after
  "Frame messages after the first n."
  [n]
  (vec (drop n (dac/frames *dac*))))

(deftest nan-point-is-filtered-test
  (start-engine! (constantly [[-0.5 0.0 0.0 0.0 0.0] [##NaN ##NaN 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]])
                 :output-config oc/standard-config)
  (is (wait-for-frames! 5))
  (is (every? #(= dark-then-lit (:samples %)) (dac/frames *dac*))
      "the NaN point is gone, the rest arrives"))

(deftest nil-point-is-filtered-test
  (let [calls (atom 0)
        good [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]
        bad [[-0.5 0.0 0.0 0.0 0.0] [nil 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]]
        engine (start-engine! (fn [] (if (<= (swap! calls inc) 5) good bad))
                              :output-config oc/standard-config)]
    (is (wait-for-frames! 15) "frames keep arriving after the bad ones start")
    (is (every? #(= dark-then-lit (:samples %)) (frames-after 5)))
    (is (se/running? engine))))

(deftest error-in-provider-keeps-the-engine-alive-test
  (let [calls (atom 0)
        failing? (atom true)
        engine (start-engine! (fn []
                                (if (and (> (swap! calls inc) 3) @failing?)
                                  (throw (AssertionError. "test: Assert failed"))
                                  [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]))
                              :id :wire-test :output-config oc/standard-config)]
    (is (wait-for-frames! 10))
    (is (.isAlive ^Thread @(:thread engine)) "the thread survives the Error")
    (is (every? #(= [] (:samples %)) (frames-after 3)) "each failed frame goes out empty")
    (is (< 3 (get-in (oe/snapshot) [[:engine :wire-test] :count] 0))
        "reported under the engine's key")
    (let [n (count (dac/frames *dac*))]
      (reset! failing? false)
      (is (dac/wait-for! #(= dark-then-lit (:samples (last (dac/frames *dac*)))) 2000)
          "frames come back when the provider recovers")
      (is (< n (count (dac/frames *dac*)))))
    (is (dac/wait-for! #(not (contains? (oe/snapshot) [:engine :wire-test])) 1000)
        "recovery clears the key")))

(deftest first-sample-is-dark-test
  (testing "a frame that starts lit gets a dark copy of its first point"
    (start-engine! (constantly [[0.5 0.5 1.0 1.0 1.0] [-0.5 0.5 1.0 1.0 1.0]])
                   :output-config oc/standard-config)
    (is (wait-for-frames! 3))
    (is (every? #(= [[16383 16383 0 0 0] [16383 16383 255 255 255] [-16383 16383 255 255 255]]
                    (:samples %))
                (dac/frames *dac*)))))

(deftest send-error-keeps-the-engine-alive-test
  (breaks! :sequence)
  (let [sends (atom 0)
        send-packet-to hello/send-packet-to]
    (with-redefs [hello/send-packet-to (fn [& args]
                                         (when (= 4 (swap! sends inc))
                                           (throw (AssertionError. "test: send failed")))
                                         (apply send-packet-to args))]
      (let [engine (start-engine! (constantly [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])
                                  :output-config oc/standard-config)]
        (is (wait-for-frames! 10))
        (is (.isAlive ^Thread @(:thread engine)) "the thread survives the failed send")
        (let [fs (dac/frames *dac*)]
          (is (= [] (:samples (nth fs 3))) "an empty frame replaces the one that failed")
          (is (every? #(= dark-then-lit (:samples %)) (concat (take 3 fs) (drop 4 fs)))))
        (se/stop! engine)))))

(deftest failed-sends-leave-the-config-due-test
  (testing "Stream §2.2: sends that fail while the config falls due (the network went away) don't
            count as sending it, so the first frame once they work again carries it"
    ;; Nothing reaches the DAC for 300 ms, so the config can't be there every 250 ms
    (breaks! :sequence :config)
    (let [failing? (atom false)
          send-packet-to hello/send-packet-to]
      (with-redefs [hello/send-packet-to (fn [& args]
                                           (if @failing?
                                             (throw (java.net.SocketException. "test: Network is unreachable"))
                                             (apply send-packet-to args)))]
        (start-engine! (constantly [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])
                       :id :wire-outage :output-config oc/standard-config)
        ;; The decoder counts a frame only on a channel a configuration opened,
        ;; so the first frame message, counted or not, is the one to ask
        (is (dac/wait-for! #(:has-config? (first-frame-message (dac/messages *dac*))) 3000) "the first frame carries it")
        ;; From just after it, for longer than its resend interval: it falls due while sends fail
        (reset! failing? true)
        (Thread/sleep 300)
        (let [recovered (System/nanoTime)]
          (reset! failing? false)
          (is (dac/wait-for! #(seq (dac/frames *dac* :since-ns recovered)) 2000) "frames come back")
          (is (:has-config? (first (dac/frames *dac* :since-ns recovered)))
              "with the config, 300 ms after the last one the DAC got"))))
    (oe/clear!)))


;; Phase 5: timing on the monotonic clock

(defn- timestamps-of
  "Engine-clock timestamps (µs) of the messages from port, in arrival order."
  [port msgs]
  (into [] (comp (filter (comp #{port} :port)) (keep :timestamp)) msgs))

(deftest timestamps-are-monotonic-microseconds-test
  (let [engine (start-engine! (constantly frame))
        port (port-of engine)]
    (is (wait-for-frames! 20))
    (se/stop! engine)
    (is (dac/wait-for! #(close-pair? (take-last 2 (dac/messages *dac*))) 1000))
    (let [ts (timestamps-of port (dac/messages *dac*))]
      (is (< 20 (count ts)))
      (is (apply < ts) "strictly increasing, the close message included")
      (is (not-every? #(zero? (mod % 1000)) ts) "not whole milliseconds"))))

(deftest late-frame-skips-instead-of-bursting-test
  (let [calls (atom 0)
        engine (start-engine! (fn []
                                (when (= 10 (swap! calls inc))
                                  (Thread/sleep 50))
                                frame))
        port (port-of engine)]
    (is (wait-for-frames! 25))
    (se/stop! engine)
    (let [ts (timestamps-of port (dac/frames *dac*))
          gaps (mapv - (rest ts) ts)]
      (is (every? #(>= % 8000) gaps)
          (str "no two frames less than 8 ms apart (engine clock), µs gaps: " gaps))
      (is (<= 16000 (nth gaps 9))
          "the frame after the slow one comes an interval later: the missed ones are skipped"))))

(deftest ^:timing engine-holds-60-fps-test
  (testing "Deadline pacing holds 60 fps over 2 s, after a 1 s warm-up (p12, p13)"
    (start-engine! (constantly frame))
    (Thread/sleep 1000)
    (let [since (System/nanoTime)]
      (Thread/sleep 2000)
      (let [n (count (dac/frames *dac* :since-ns since))]
        (is (<= 118 n 122) (str n " frames in 2 s"))))))


;; Phase 5: the frame duration follows the projector's scan rate

(defn- lit-points
  "n lit points along a line; on the wire they gain a dark first sample."
  [n]
  (vec (for [i (range n)] [(- (/ (double i) n) 0.5) 0.0 1.0 1.0 1.0])))

(defn- frames-from [port]
  (filterv (comp #{port} :port) (dac/frames *dac*)))

(deftest duration-follows-scan-rate-test
  (testing "at the default 25 000 pts/s (p10)"
    (let [points (atom (lit-points 10))
          engine (start-engine! #(deref points) :output-config oc/standard-config)
          port (port-of engine)]
      (is (dac/wait-for! #(<= 3 (count (frames-from port))) 3000))
      (is (every? #(= [11 400] [(count (:samples %)) (:duration-us %)]) (frames-from port))
          "10 lit points go out as 11 samples, drawn in 400 µs")
      (reset! points (lit-points 1000))
      (is (dac/wait-for! #(<= 3 (count (filter (comp #{1001} count :samples) (frames-from port)))) 3000))
      (is (every? #(= 40000 (:duration-us %)) (filter (comp #{1001} count :samples) (frames-from port)))
          "1 001 samples take 40 ms")
      (se/stop! engine)))
  (testing "the projector's own scan rate"
    (let [engine (start-engine! (constantly (lit-points 10)) :scan-rate 50000
                                :output-config oc/standard-config)
          port (port-of engine)]
      (is (dac/wait-for! #(seq (frames-from port)) 3000))
      (is (= 200 (:duration-us (first (frames-from port)))))
      (se/stop! engine)))
  (testing "an empty frame keeps the frame interval"
    (let [engine (start-engine! (constantly []))
          port (port-of engine)]
      (is (dac/wait-for! #(seq (frames-from port)) 3000))
      (is (= 16666 (:duration-us (first (frames-from port)))))
      (se/stop! engine))))

(deftest draw-fps-follows-the-scan-rate-test
  (testing "1 001 samples at 25 000 pts/s take 40 ms to draw: 25 fps, set by the scan rate"
    (let [engine (start-engine! (constantly (lit-points 1000)) :output-config oc/standard-config)]
      (is (dac/wait-for! #(< 40 (:frames-sent (se/get-stats engine))) 3000))
      (let [{:keys [draw-fps send-fps scan-limited?]} (se/get-stats engine)]
        (is (< 24.0 draw-fps 26.0) (str "draw-fps " draw-fps))
        (is (< 40.0 send-fps) "the engine still sends at its own rate")
        (is (true? scan-limited?)))
      (se/stop! engine)))
  (testing "11 samples are drawn faster than they're sent: the projector gets the send rate"
    (let [engine (start-engine! (constantly (lit-points 10)) :output-config oc/standard-config)]
      (is (dac/wait-for! #(< 40 (:frames-sent (se/get-stats engine))) 3000))
      (let [{:keys [draw-fps send-fps scan-limited?]} (se/get-stats engine)]
        (is (= draw-fps send-fps))
        (is (false? scan-limited?)))
      (se/stop! engine))))
