(ns laser-show.idn.encoder-wire-test
  "What our IDN encoder sends, as a DAC reads it: idn-mock-receiver's
   decoder (idn-mock.wire), which reads with its own words, as the specs give
   them, never with laser-show.idn.stream's constants. How the decoder and
   the rules themselves behave is that library's own tests."
  (:require [clojure.edn :as edn]
            [clojure.test :refer [deftest is testing]]
            [idn-mock.receiver :as dac]
            [idn-mock.wire :as wire]
            [laser-show.backend.streaming-engine :as se]
            [laser-show.test-support.engines :as test-engines]
            [laser-show.test-support.fake-dac :as fake-dac]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream]))

(def ^:private frame
  [[-1.0 -1.0 0.0 0.0 0.0]
   [0.0 0.0 0.5 0.5 0.5]
   [0.5 0.5 0.999 0.999 0.999]
   [1.0 1.0 1.0 1.0 1.0]])

(def ^:private expected-samples
  {output-config/standard-config [[-32767 -32767 0 0 0] [0 0 127 127 127]
                                  [16383 16383 254 254 254] [32767 32767 255 255 255]]
   output-config/default-config [[-32767 -32767 0 0 0] [0 0 32767 32767 32767]
                                 [16383 16383 65469 65469 65469] [32767 32767 65535 65535 65535]]
   output-config/compact-config [[-127 -127 0 0 0] [0 0 127 127 127]
                                 [64 64 254 254 254] [127 127 255 255 255]]})

(defn- datagram [port sequence ^bytes channel-message]
  {:port port :ns sequence
   :bytes (hello/wrap-channel-message channel-message {:sequence sequence})})

(defn- encoded-stream
  [output-config]
  (let [buf (stream/create-packet-buffer)]
    [(datagram 1000 1 (stream/frame->packet-with-config buf frame 3 1000 16666
                                                        :service-id 3 :output-config output-config))
     (datagram 1000 2 (stream/frame->packet buf frame 3 2000 16666 :output-config output-config))
     (datagram 1000 3 (stream/close-channel-packet 3 3000))
     {:port 1000 :ns 4 :bytes (hello/create-packet-header hello/CMD_RT_CLOSE 0 4)}]))

(def ^:private frame-keys
  [:port :cmd :seq :channel-id :has-config? :service-id :service-mode :chunk-type :timestamp
   :duration-us :once? :close? :tags :samples])

(deftest decodes-what-stream-encodes-test
  (doseq [[output-config samples] expected-samples]
    (testing (output-config/config-name output-config)
      (let [msgs (wire/decode-all (encoded-stream output-config))
            [with-config without-config close rt-close] msgs
            [_ padded-tags] (stream/calculate-scwc (stream/get-tags-for-config output-config))]
        (testing "frame with config"
          (is (= {:port 1000 :cmd wire/cmd-channel-message :seq 1
                  :channel-id 3 :has-config? true :service-id 3
                  :service-mode wire/mode-graphic-discrete
                  :chunk-type wire/chunk-frame-samples :timestamp 1000
                  :duration-us 16666 :once? false :close? false :tags padded-tags
                  :samples samples}
                 (select-keys with-config frame-keys))))
        (testing "frame without config is decoded with the config sent before"
          (is (= {:seq 2 :has-config? false :timestamp 2000 :samples samples}
                 (select-keys without-config [:seq :has-config? :timestamp :samples])))
          (is (not (contains? without-config :service-id))))
        (testing "channel close"
          (is (= {:cmd wire/cmd-channel-message :seq 3 :channel-id 3
                  :chunk-type wire/chunk-void :close? true}
                 (select-keys close [:cmd :seq :channel-id :chunk-type :close?]))))
        (testing "RT close"
          (is (= {:cmd wire/cmd-close :seq 4 :payload nil}
                 (select-keys rt-close [:cmd :seq :payload]))))
        (testing "the whole stream keeps the rules"
          (is (= [] (wire/check (encoded-stream output-config) :commands fake-dac/app-commands)))))))

  (testing "a frame before any config is no frame: the channel isn't open"
    (let [buf (stream/create-packet-buffer)
          [msg] (wire/decode-all [(datagram 1000 1 (stream/frame->packet buf frame 0 0 16666))])]
      (is (= wire/chunk-frame-samples (:chunk-type msg)))
      (is (not (:frame? msg)))
      (is (nil? (:samples msg)))))

  (testing "timestamps decode unsigned"
    (let [buf (stream/create-packet-buffer)
          [msg] (wire/decode-all [(datagram 1000 1 (stream/frame->packet-with-config
                                                   buf frame 0 0xFFFFFFF0 16666))])]
      (is (= 0xFFFFFFF0 (:timestamp msg))))))

(def ^:private dark-first
  [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]])

(deftest a-real-engines-stream-keeps-every-rule-test
  (let [fake (dac/start!)
        engine (test-engines/create-engine "127.0.0.1" (constantly dark-first) :port (:port fake)
                                 :output-config output-config/standard-config)]
    (try
      (se/start! engine)
      (is (dac/wait-for! #(<= 20 (count (dac/frames fake))) 3000))
      (test-engines/stop! engine)
      (is (dac/wait-for! #(= hello/CMD_RT_CLOSE (:cmd (last (dac/messages fake)))) 1000))
      (is (empty? (dac/violations fake :commands fake-dac/app-commands)))
      (finally
        (test-engines/stop! engine)
        (dac/stop! fake)))))

(deftest one-receiver-in-every-alias-test
  (let [coords (keep #(get-in % [:extra-deps 'io.github.zbear0808/idn-mock-receiver])
                     (vals (:aliases (edn/read-string (slurp "deps.edn")))))]
    (is (<= 5 (count coords)) ":dev, :test, :test-all, :test-timing and :test-ui")
    (is (= 1 (count (set coords))) (str "they differ: " (pr-str (set coords))))))
