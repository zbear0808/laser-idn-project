(ns laser-show.input.ltc-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.input.ltc :as ltc]
            [laser-show.input.timecode-hub :as hub]
            [laser-show.test-support.ltc :as enc]
            [laser-show.timeline.timecode :as tc])
  (:import [javax.sound.sampled TargetDataLine]))

(def ^:private t0 (* 1000 1000000000))

(defn- end-ns
  [samples sample-rate]
  (+ t0 (long (/ (* 1e9 (double samples)) (double sample-rate)))))

(defn decode
  "samples (mono) through ltc/step-samples in chunks of chunk frames, the
   first sample at t0. Returns [decoder end-ns]."
  ([^shorts samples sample-rate] (decode ltc/initial-decoder samples sample-rate 256 0))
  ([decoder ^shorts samples sample-rate chunk start]
   (let [n (alength samples)]
     (loop [d decoder i 0]
       (if (>= i n)
         [d (end-ns (+ start n) sample-rate)]
         (let [len (min chunk (- n i))]
           (recur (ltc/step-samples d samples i len 1 0 sample-rate (end-ns (+ start i len) sample-rate))
                  (+ i len))))))))

(defn- at
  ([d t-ns] (hub/position d t-ns {:freewheel-ms 500.0})))

(defn- close? [tolerance a b] (< (Math/abs (- (double a) (double b))) (double tolerance)))

(def ^:private start {:h 1 :m 2 :s 3 :f 0})

(defn- read-at-end
  [pcm sample-rate]
  (let [[d end] (decode pcm sample-rate)]
    [d (at d end)]))

(deftest decodes-every-rate-test
  (testing "25 fps, 01:02:03:00…09 at 48 kHz, read at its end"
    (let [[d p] (read-at-end (enc/pcm (enc/frames start 25 10) 25 {:tail-ms 1}) 48000)]
      (is (= :running (:state p)))
      (is (= 25 (:fps p)))
      (is (= {:h 1 :m 2 :s 3 :f 10 :drop? false} (:tc p)) "ITU-R BR.780-2 §6.10: the frame begins at bit 0, so at the sync word's end it is the next one")
      (is (close? 0.0005 (+ 3723.40 0.001) (:seconds p)))
      (is (= :forward (:direction d)))
      (is (= :ok (:level d)))))
  (testing "every rate, through a frame wrap"
    (doseq [[fps from] [[24 {:h 0 :m 0 :s 9 :f 20}] [25 {:h 10 :m 59 :s 59 :f 20}] [30 {:h 23 :m 0 :s 1 :f 25}]
                        [29.97 {:h 0 :m 0 :s 59 :f 26 :drop? true}]]]
      (let [timecodes (enc/frames from fps 10)
            [_ p] (read-at-end (enc/pcm timecodes fps {:tail-ms 0.5}) 48000)
            expected (tc/seconds->tc (+ (tc/tc->seconds (peek timecodes) fps) (/ 1.0 fps)) fps)]
        (is (= fps (:fps p)) (str fps))
        (is (= expected (:tc p)) (str fps))))))

(deftest drop-frame-flag-reads-29.97-test
  (testing "bit 10 set, 00:09:59;29 → 00:10:00;00; and 00:00:59;29 → 00:01:00;02"
    (doseq [from [{:h 0 :m 9 :s 59 :f 27 :drop? true} {:h 0 :m 0 :s 59 :f 27 :drop? true}]]
      (let [timecodes (enc/frames from 29.97 6)
            [_ p] (read-at-end (enc/pcm timecodes 29.97 {:tail-ms 0.5}) 48000)]
        (is (= 29.97 (:fps p)))
        (is (true? (:drop? (:tc p))))
        (is (= (tc/seconds->tc (+ (tc/tc->seconds (peek timecodes) 29.97) (/ 1.0 29.97)) 29.97) (:tc p)))
        (is (close? 0.002 (+ (tc/tc->seconds (peek timecodes) 29.97) (/ 1.0 29.97)) (:seconds p)))))))

(deftest inverted-signal-decodes-test
  (testing "ITU-R BR.780-2 §6.8, biphase mark has no polarity"
    (let [[_ p] (read-at-end (enc/pcm (enc/frames start 25 10) 25 {:tail-ms 1 :polarity -1}) 48000)]
      (is (= {:h 1 :m 2 :s 3 :f 10 :drop? false} (:tc p)))
      (is (close? 0.0005 3723.401 (:seconds p))))))

(deftest reverse-play-decodes-test
  (testing "the sample order reversed reads backwards (ITU-R BR.780-2 §6.6: bits 64 and 79 give the direction)"
    (let [pcm (enc/reversed (enc/pcm (enc/frames start 25 10) 25 {:lead-ms 1}))
          [d end] (decode pcm 48000)
          p (at d end)]
      (is (= :reverse (:direction d)))
      (is (= :running (:state p)))
      (is (close? 0.002 (- 3723.0 0.001) (:seconds p)) "at the end it is at the first frame's start")
      (is (> (:seconds (at d (- end 20000000))) (:seconds p)) "falling"))))

(deftest varispeed-and-44k-decode-test
  (testing "44.1 kHz, and ±3 % speed; the rate settles at the first wrap"
    (let [timecodes (enc/frames {:h 1 :m 2 :s 3 :f 20} 25 10)
          expected {:h 1 :m 2 :s 4 :f 5 :drop? false}]
      (doseq [[sr speed] [[44100 1.0] [48000 1.03] [48000 0.97] [44100 0.97]]]
        (let [[_ p] (read-at-end (enc/pcm timecodes 25 {:sample-rate sr :speed speed :tail-ms 0.5}) sr)]
          (is (= 25 (:fps p)) (str sr " " speed))
          (is (= expected (:tc p)) (str sr " " speed)))))))

(deftest noise-never-syncs-test
  (testing "two good frames then noise: sync needs 3 in a row"
    (let [[d end] (decode (enc/join (enc/pcm (enc/frames start 25 2) 25 {}) (enc/noise 48000 9000 7)) 48000)]
      (is (= {:state :stopped :seconds nil} (select-keys (at d end) [:state :seconds])))))
  (testing "noise alone, at any level, never syncs"
    (doseq [seed (range 1 6) amplitude [300 3000 30000]]
      (let [[d end] (decode (enc/noise 96000 amplitude seed) 48000)]
        (is (= :stopped (:state (at d end))) (str seed " " amplitude))
        (is (nil? (:seconds (at d end))))))))

(deftest repeated-frame-is-stopped-test
  (testing "a paused generator repeats its frame: located, not running"
    (let [[d end] (decode (enc/pcm (repeat 5 {:h 1 :m 0 :s 0 :f 0}) 25 {}) 48000)
          p (at d end)]
      (is (= :stopped (:state p)))
      (is (= 3600.0 (:seconds p))))))

(deftest freewheel-and-stop-test
  (testing "silence 300 ms: freewheel, still moving; 600 ms: stopped where it stopped"
    (let [pcm (enc/pcm (enc/frames start 25 10) 25 {:tail-ms 1})
          [d end] (decode pcm 48000)
          silence (short-array 48000)
          [d300 end300] (decode d (java.util.Arrays/copyOf silence 14400) 48000 256 (alength pcm))
          p300 (at d300 end300)
          [d600 end600] (decode d (java.util.Arrays/copyOf silence 28800) 48000 256 (alength pcm))
          p600 (at d600 end600)]
      (is (= :running (:state (at d end))))
      (is (= :freewheel (:state p300)))
      (is (close? 0.002 (+ 3723.40 0.001 0.3) (:seconds p300)))
      (is (= :stopped (:state p600)))
      (is (close? 0.001 3723.40 (:seconds p600)))
      (is (= :none (:level d600)) "the silence reads no signal"))))

(deftest frames-stamped-by-sample-index-test
  (testing "a frame decoded at sample i of a chunk of n read at end-ns is stamped end-ns − (n − i) / rate"
    (let [pcm (enc/pcm (enc/frames start 25 6) 25 {:tail-ms 20})
          [whole] (decode ltc/initial-decoder pcm 48000 (alength pcm) 0)
          [chunked] (decode pcm 48000)
          tail-ns 20000000]
      (is (close? 25000 (:anchor-ns whole) (:anchor-ns chunked)) "one chunk or many: the same stamp (within one sample)")
      (is (close? 25000 (- (end-ns (alength pcm) 48000) tail-ns) (:anchor-ns whole)) "the last transition, 20 ms before the end"))))

(defn- queued-line
  [^shorts pcm channels]
  (let [data (byte-array (* 2 channels (alength pcm)))
        !read (atom 0)]
    (dotimes [i (alength pcm)]
      (aset data (* 2 channels i) (unchecked-byte (aget pcm i)))
      (aset data (inc (* 2 channels i)) (unchecked-byte (bit-shift-right (aget pcm i) 8))))
    (reify TargetDataLine
      (^int read [_ ^bytes buf ^int offset ^int length]
        (let [from (long @!read)
              n (min length (- (alength data) from))]
          (System/arraycopy data from buf offset n)
          (swap! !read + n)
          (int n)))
      (available [_] (int (- (alength data) (long @!read))))
      (getBufferSize [_] (alength data)))))

(deftest a-lines-impossible-queue-is-kept-within-its-buffer-test
  (doseq [[available queued-ms] [[-5000 0.0] [-1 0.0] [1000000 (/ 2048 48.0)] [Integer/MAX_VALUE (/ 2048 48.0)]]]
    (testing (str available " bytes queued")
      (let [running? (atom true)
            line (reify TargetDataLine
                   (^int read [_ ^bytes _ ^int _ ^int length] length)
                   (available [_] (int available))
                   (getBufferSize [_] 4096))
            before (System/nanoTime)
            !end (promise)]
        (ltc/read-loop! {:line line :channels 1 :sample-rate 48000}
                        (fn [_ _ end-ns] (deliver !end end-ns) (reset! running? false))
                        running?)
        (is (<= (- before 1) (+ (long @!end) (long (* 1e6 (double queued-ms)))) (+ (System/nanoTime) 1)))))))

(deftest queued-audio-is-not-stamped-as-new-test
  (doseq [[channels sample-rate] [[1 48000] [2 44100]]]
    (testing (str "a buffer of audio handed over at once, " channels " channels at " sample-rate)
      (let [pcm (enc/pcm (enc/frames start 25 8) 25 {:sample-rate sample-rate})
            total (alength pcm)
            frames->ns #(* 1e9 (/ (double %) sample-rate))
            !chunks (atom [])
            !decoder (atom ltc/initial-decoder)
            before (System/nanoTime)
            _ (ltc/read-loop! {:line (queued-line pcm channels) :channels channels :sample-rate sample-rate}
                              (fn [samples frames end-ns]
                                (swap! !decoder ltc/step-samples samples 0 frames channels 0 sample-rate end-ns)
                                (swap! !chunks conj [frames end-ns (System/nanoTime)]))
                              (atom true))
            chunks @!chunks
            queued (map #(- total %) (reductions + (map first chunks)))]
        (is (= total (reduce + (map first chunks))))
        (is (every? true? (map (fn [[_ end-ns after] left]
                                 (<= (- before (frames->ns left) 1) end-ns (- after (frames->ns left) -1)))
                               chunks queued))
            "each chunk's end is as long ago as the audio still queued behind it")
        (is (= {:h 1 :m 2 :s 3 :f 8 :drop? false} (:tc @!decoder)))))))

(deftest invalid-bcd-is-dropped-and-counted-test
  (testing "ITU-R BR.780-2 §5.2: a BCD digit above 9 isn't a time address: dropped, counted, never a frame"
    (let [good (enc/frames start 25 4)
          bad (assoc (enc/codeword {:h 1 :m 2 :s 3 :f 4} 25) 0 0 1 1 2 0 3 1)
          [d end] (decode (enc/pcm (concat (take 2 good) [bad] (drop 2 good)) 25 {}) 48000)]
      (is (= 1 (:dropped d)))
      (is (= :stopped (:state (at d end))) "the bad frame breaks the run"))))

(deftest level-test
  (doseq [[amplitude level] [[0 :none] [60 :none] [600 :low] [12000 :ok] [40000 :clip]]]
    (let [[d] (decode (enc/pcm (enc/frames start 25 3) 25 {:amplitude amplitude}) 48000)]
      (is (= level (:level d)) (str amplitude)))))
