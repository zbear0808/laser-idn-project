(ns laser-show.idn.wire-property-test
  "IDN wire round trip (agent practices 08 §5.1). Random frames of 0 to 7,000
   points, in every output config, from timestamps near 2^32 and sequence
   numbers near 2^16, go out through stream/frame->packet-with-config and
   stream/frame->packet, wrapped as the driver sends them, and come back
   through the fake DAC, idn-mock-receiver's decoder, which reads with its
   own literal words (its idn-mock.reference-test checks it against other
   people's IDN traffic). For every
   case and config:
   - the stream keeps the rules (idn-mock.wire/check)
   - no message is over 0xFF00 octets (Stream §2.1)
   - a message holds its frame's points, cut to as many as fit one message:
     stream/max-points-per-message, and then one more would not have fitted
   - its timestamp is the frame's mod 2^32 and its duration the frame's
   - -1.0 and 1.0 reach the ends of the signed range, 0.0 and 1.0 those of
     the colour range, and so does anything past them
   - every value is within one step of its input, and a larger input never
     gives a smaller value (quantization is monotonic)
   With fragmentation on (idn-fragmented-round-trip-test), frames of up to
   12,000 points, often just over a config's one-message limit, go out
   through fragmentation/frame->fragmented-packets at a random target MTU,
   and the fake DAC puts them back together (Stream §2.1, §6): every point
   comes back uncut, no datagram is over the MTU, and every sequel but the
   last is full (plans/2026-12-02-idn-conformance/00-overview.md@40257272, C1).
   A failure prints the seed, the case and what broke. One seed:
   IDN_FUZZ_SEED=<seed>; seeds 1 to n: IDN_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [idn-mock.wire :as wire]
            [laser-show.idn.fragmentation :as fragmentation]
            [laser-show.idn.hello :as hello]
            [laser-show.idn.output-config :as output-config]
            [laser-show.idn.stream :as stream])
  (:import [java.util Arrays SplittableRandom]))

(def ^:private cases-per-seed 25)

(def ^:private seeds
  (cond
    (System/getenv "IDN_FUZZ_SEED") [(parse-long (System/getenv "IDN_FUZZ_SEED"))]
    (System/getenv "IDN_FUZZ_SEEDS") (range 1 (inc (parse-long (System/getenv "IDN_FUZZ_SEEDS"))))
    :else [20261201]))

(def ^:private configs
  [output-config/default-config output-config/standard-config output-config/compact-config (output-config/make-config 16 8)])

(defn- coordinate
  ^double [^SplittableRandom rng]
  (let [p (.nextDouble rng)]
    (cond
      (< p 0.1) -1.0
      (< p 0.2) 1.0
      (< p 0.25) 0.0
      (< p 0.3) (* (if (< (.nextDouble rng) 0.5) -1.0 1.0) (+ 1.0 (.nextDouble rng)))
      :else (- (* 2.0 (.nextDouble rng)) 1.0))))

(defn- colour
  ^double [^SplittableRandom rng]
  (let [p (.nextDouble rng)]
    (cond
      (< p 0.15) 0.0
      (< p 0.3) 1.0
      (< p 0.35) (+ 1.0 (.nextDouble rng))
      (< p 0.4) (- (.nextDouble rng))
      :else (.nextDouble rng))))

(defn- point-count
  ^long [^SplittableRandom rng]
  (let [p (.nextDouble rng)
        limit (long (stream/max-points-per-message output-config/default-config true))]
    (cond
      (< p 0.1) 0
      (< p 0.2) (+ 2 (.nextInt rng 8))
      (< p 0.4) (+ (- limit 8) (.nextInt rng 16))
      :else (+ 2 (.nextInt rng 6999)))))

(defn- frame-of
  [^SplittableRandom rng n]
  (if (zero? n)
    []
    (into [[(coordinate rng) (coordinate rng) 0.0 0.0 0.0]]
          (repeatedly (dec n) #(vector (coordinate rng) (coordinate rng) (colour rng) (colour rng) (colour rng))))))

(defn- random-frame
  [^SplittableRandom rng]
  (frame-of rng (point-count rng)))

(defn- random-case
  [^SplittableRandom rng]
  {:frames [(random-frame rng) (random-frame rng)]
   :durations [(inc (.nextInt rng 0xFFFFFF)) (inc (.nextInt rng 0xFFFFFF))]
   :ts (+ (- 0x100000000 50000) (.nextInt rng 100000))
   :seq (+ 0xFFF0 (.nextInt rng 32))})

(def ^:private frame-us 16666)

(defn- encode
  [{:keys [frames durations ts] start-seq :seq} config]
  (let [buf (stream/create-packet-buffer)
        ts (long ts)
        start-seq (long start-seq)
        [a b] frames
        [da db] durations
        messages [(stream/frame->packet-with-config buf a 0 ts da :output-config config)
                  (stream/frame->packet buf b 0 (+ ts frame-us) db :output-config config)
                  (stream/close-channel-packet 0 (+ ts (* 2 frame-us)))]]
    (conj (vec (map-indexed (fn [i m] {:port 7000 :ns i
                                       :bytes (hello/wrap-channel-message m {:sequence (+ start-seq i)})})
                            messages))
          {:port 7000 :ns 3 :bytes (hello/create-packet-header hello/CMD_RT_CLOSE 0 (+ start-seq 3))})))

(defn- clamp ^double [v lo hi] (max (double lo) (min (double hi) (double v))))

(defn- sample-octets
  [tags]
  (count (filter #(#{4 5} (bit-shift-right (long %) 12)) tags)))

(defn- value-problems
  [kind inputs outputs lo hi scale]
  (let [lo (double lo)
        hi (double hi)
        scale (double scale)
        ^doubles ins (double-array inputs)
        ^longs outs (long-array outputs)
        n (alength ins)
        top (long scale)
        bottom (long (* lo scale))
        steps (loop [i 0 acc []]
                (if (or (= i n) (= 3 (count acc)))
                  acc
                  (let [c (clamp (aget ins i) lo hi)
                        out (aget outs i)
                        bad? (or (not (< (Math/abs (- (double out) (* c scale))) 1.0))
                                 (and (== c hi) (not= out top))
                                 (and (== c lo) (not= out bottom))
                                 (and (== c 0.0) (not= out 0)))]
                    (recur (inc i) (cond-> acc
                                     bad? (conj (str kind " of sample " i ": " (aget ins i) " sent as " out)))))))
        ^longs by-input (long-array n)
        _ (dotimes [i n]
            (aset by-input i (bit-or (bit-shift-left (Math/round (* (/ (- (clamp (aget ins i) lo hi) lo) (- hi lo))
                                                                     17592186044416.0))
                                                     17)
                                     (+ (aget outs i) 32768))))
        _ (Arrays/sort by-input)
        backwards (loop [i 1 acc []]
                    (if (or (>= i n) (= 3 (count acc)))
                      acc
                      (let [a (- (bit-and (aget by-input (dec i)) 0x1FFFF) 32768)
                            b (- (bit-and (aget by-input i) 0x1FFFF) 32768)]
                        (recur (inc i) (cond-> acc
                                         (< b a) (conj (str kind ": a larger input sent as " b ", after " a)))))))]
    (into steps backwards)))

(defn- sample-problems
  [label sent samples config]
  (let [[xy-scale colour-scale] [(if (= 16 (:xy-bit-depth config)) 32767 127)
                                 (if (= 16 (:color-bit-depth config)) 65535 255)]]
    (concat
     (value-problems (str label ", x") (map #(% 0) sent) (map #(% 0) samples) -1.0 1.0 xy-scale)
     (value-problems (str label ", y") (map #(% 1) sent) (map #(% 1) samples) -1.0 1.0 xy-scale)
     (mapcat (fn [i k] (value-problems (str label ", " k) (map #(% i) sent) (map #(% i) samples) 0.0 1.0 colour-scale))
             [2 3 4] ["red" "green" "blue"]))))

(defn- message-problems
  [{:keys [samples timestamp duration-us has-config?]} ^bytes bytes frame ts duration config with-config? tags]
  (let [n (count frame)
        fit (long (stream/max-points-per-message config with-config?))
        sent (take fit frame)
        total (- (alength bytes) 4)
        octets (sample-octets tags)
        header (+ 12 (if with-config? (+ 4 (* 2 (count tags))) 0))
        label (if with-config? "with config" "without")]
    (concat
     (when (> total 0xFF00) [(str label ": " total " octets, over 0xFF00")])
     (when (not= has-config? with-config?) [(str label ": decoded :has-config? " has-config?)])
     (when (not= (long timestamp) (bit-and (long ts) 0xFFFFFFFF))
       [(str label ": timestamp " timestamp " for " ts)])
     (when (not= duration-us duration) [(str label ": duration " duration-us " for " duration)])
     (when (not= (count samples) (min n fit))
       [(str label ": " (count samples) " samples for a frame of " n ", " fit " fit")])
     (when (not= total (+ header (* (count samples) octets)))
       [(str label ": " total " octets for " (count samples) " samples of " octets)])
     (when (and (> n fit) (<= (+ total octets) 0xFF00))
       [(str label ": cut to " (count samples) " samples, but one more would fit in " total " octets")])
     (when (= (count samples) (count sent))
       (sample-problems label sent samples config)))))

(defn- problems
  [{:keys [frames durations ts] :as test-case} config]
  (let [datagrams (encode test-case config)
        [with without] (wire/decode-all datagrams)
        tags (:tags with)]
    (concat
     (map #(str "check: " (pr-str %)) (wire/check datagrams :commands #{0x40 0x44}))
     (message-problems with (:bytes (nth datagrams 0)) (frames 0) ts (durations 0) config true tags)
     (message-problems without (:bytes (nth datagrams 1)) (frames 1) (+ (long ts) frame-us) (durations 1)
                       config false tags))))

(defn- summary
  [{:keys [frames] :as test-case}]
  (-> test-case
      (dissoc :frames)
      (assoc :points (mapv count frames))))

(defn- walk
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (loop [i 0]
      (when (< i cases-per-seed)
        (let [c (random-case rng)]
          (or (some (fn [config]
                      (when-let [ps (seq (problems c config))]
                        {:case i :config (output-config/config-name config) :problems ps :input (summary c)}))
                    configs)
              (recur (inc i))))))))

(deftest idn-wire-round-trip-test
  (doseq [seed seeds]
    (let [failure (walk seed)]
      (when failure
        (println (str "IDN FUZZ FAILURE, seed " seed " (IDN_FUZZ_SEED=" seed "), case " (:case failure)
                      ", " (:config failure) ":\n"
                      (str/join "\n" (take 10 (:problems failure)))
                      "\nInput: " (pr-str (:input failure)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))

(def ^:private fragmented-cases-per-seed 10)

(def ^:private one-message-limits
  (mapv #(long (stream/max-points-per-message % true)) configs))

(defn- fragmented-point-count
  ^long [^SplittableRandom rng]
  (let [p (.nextDouble rng)]
    (cond
      (< p 0.1) 0
      (< p 0.2) (+ 2 (.nextInt rng 8))
      (< p 0.6) (+ (- (long (nth one-message-limits (.nextInt rng (count one-message-limits)))) 8)
                   (.nextInt rng 24))
      :else (+ 2 (.nextInt rng 11999)))))

(defn- target-mtu
  ^long [^SplittableRandom rng]
  (let [p (.nextDouble rng)]
    (cond
      (< p 0.4) 1400
      (< p 0.8) (+ 576 (.nextInt rng 8425))
      :else 0xFF04)))

(defn- random-fragmented-case
  [^SplittableRandom rng]
  {:frames [(frame-of rng (fragmented-point-count rng)) (frame-of rng (fragmented-point-count rng))]
   :durations [(inc (.nextInt rng 0xFFFFFF)) (inc (.nextInt rng 0xFFFFFF))]
   :ts (+ (- 0x100000000 50000) (.nextInt rng 100000))
   :seq (+ 0xFFF0 (.nextInt rng 32))
   :mtu (target-mtu rng)})

(defn- encode-fragmented
  [{:keys [frames durations ts mtu] start-seq :seq} config]
  (let [buf (stream/create-packet-buffer)
        ts (long ts)
        start-seq (long start-seq)
        [a b] frames
        [da db] durations
        messages (concat (fragmentation/frame->fragmented-packets buf a 0 ts da :output-config config :target-mtu mtu)
                         (fragmentation/frame->fragmented-packets buf b 0 (+ ts frame-us) db :output-config config
                                                                  :include-config? false :target-mtu mtu)
                         [(stream/close-channel-packet 0 (+ ts (* 2 frame-us)))])
        n (count messages)]
    (conj (vec (map-indexed (fn [i m] {:port 7000 :ns i
                                       :bytes (hello/wrap-channel-message m {:sequence (+ start-seq i)})})
                            messages))
          {:port 7000 :ns n :bytes (hello/create-packet-header hello/CMD_RT_CLOSE 0 (+ start-seq n))})))

(defn- fragmented-frame-problems
  [msg frame ts duration config with-config?]
  (let [{:keys [samples timestamp duration-us has-config?]} msg
        label (if with-config? "with config" "without")]
    (if (nil? msg)
      [(str label ": no frame decoded")]
      (concat
       (when (not= has-config? with-config?) [(str label ": decoded :has-config? " has-config?)])
       (when (not= (long timestamp) (bit-and (long ts) 0xFFFFFFFF))
         [(str label ": timestamp " timestamp " for " ts)])
       (when (not= duration-us duration) [(str label ": duration " duration-us " for " duration)])
       (if (= (count samples) (count frame))
         (sample-problems label frame samples config)
         [(str label ": " (count samples) " samples for a frame of " (count frame))])))))

(defn- fragmented-problems
  [{:keys [frames durations ts mtu] :as test-case} config]
  (let [datagrams (encode-fragmented test-case config)
        msgs (wire/decode-all datagrams)
        firsts (filterv #(#{0x02 0x03} (:chunk-type %)) msgs)
        [with without] (map (fn [first-msg frame-msg]
                              (merge (select-keys first-msg [:has-config? :tags])
                                     (select-keys frame-msg [:samples :timestamp :duration-us])))
                            firsts (filterv :frame? msgs))
        octets (sample-octets (:tags (first firsts)))
        limit (min (long mtu) (+ 0xFF00 4))]
    (concat
     (map #(str "check: " (pr-str %)) (wire/check datagrams :commands #{0x40 0x44}))
     (for [[{:keys [^bytes bytes]} {:keys [chunk-type last-fragment?] sq :seq}] (map vector datagrams msgs)
           :let [size (alength bytes)]
           problem [(when (> size limit) (str "datagram " sq ": " size " octets, over " limit))
                    (when (and (= 0xC0 chunk-type) (not last-fragment?) (<= (+ size octets) limit))
                      (str "sequel " sq ": " size " octets, and one more sample fits in " limit))]
           :when problem]
       problem)
     (fragmented-frame-problems with (frames 0) ts (durations 0) config true)
     (fragmented-frame-problems without (frames 1) (+ (long ts) frame-us) (durations 1) config false))))

(defn- fragmented-walk
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (loop [i 0]
      (when (< i fragmented-cases-per-seed)
        (let [c (random-fragmented-case rng)]
          (or (some (fn [config]
                      (when-let [ps (seq (fragmented-problems c config))]
                        {:case i :config (output-config/config-name config) :problems ps :input (summary c)}))
                    configs)
              (recur (inc i))))))))

(deftest idn-fragmented-round-trip-test
  (doseq [seed seeds]
    (let [failure (fragmented-walk seed)]
      (when failure
        (println (str "IDN FUZZ FAILURE (fragmented), seed " seed " (IDN_FUZZ_SEED=" seed "), case "
                      (:case failure) ", " (:config failure) ":\n"
                      (str/join "\n" (take 10 (:problems failure)))
                      "\nInput: " (pr-str (:input failure)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))
