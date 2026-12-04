(ns laser-show.idn.encode-as-before-test
  "The IDN encoder as it was at 309ba9f1, kept here, against today's
   (plans/2026-12-02-encode-garbage.md change 1, frame-copying phase 4), on
   seeded values, points and frames in every output config:
   - normalized->output-xy and normalized->output-color give the same
     number (the old gave a Short or an Integer), or throw what the old
     threw on what isn't a number, at 8 and 16 bits and at depths no
     config the app makes has (nil, 12, 16.0, a keyword, a string, …);
   - write-point! writes the same octets at the buffer's position and moves
     it as far, or throws what the old threw, having written nothing, in
     those configs and in ones with a depth missing or odd;
   - frame->packet and frame->packet-with-config give the same packets as
     with write-point! redefined as the old one, a frame past one message
     cut as before.
   Each test also counts the cases it reached on each path (NaN, past an
   end, a rounding tie, a cut frame, …) against a floor. A failure prints
   the seed and its input. One seed: ENCODE_FUZZ_SEED=<n>; seeds 1 to n:
   ENCODE_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.types :as t]
            [laser-show.common.util :as u]
            [laser-show.idn.output-config :as oc]
            [laser-show.idn.stream :as stream]
            [laser-show.test-support.walk :as walk])
  (:import [java.nio ByteBuffer]
           [java.util Arrays SplittableRandom]))

(def ^:private p4-seeds (walk/seeds "ENCODE_FUZZ" [20261204]))


;; The encoder at 309ba9f1, as it was

(defn- p4-clamp-as-before
  "util/clamp's three-argument rule at 309ba9f1, copied, so the pin keeps
   the old conversions if util/clamp ever changes."
  [x low high]
  (cond
    (nil? x) nil
    (and low (< (double x) (double low))) low
    (and high (> (double x) (double high))) high
    :else x))

(defn- p4-xy-as-before
  "output-config/normalized->output-xy at 309ba9f1."
  [value bit-depth]
  (let [clamped (p4-clamp-as-before (double value) -1.0 1.0)]
    (if (= bit-depth oc/BIT_DEPTH_16)
      (short (* clamped 32767))
      (int (Math/rint (* clamped 127.0))))))

(defn- p4-colour-as-before
  "output-config/normalized->output-color at 309ba9f1."
  [value bit-depth]
  (let [clamped (p4-clamp-as-before (double value) 0.0 1.0)]
    (if (= bit-depth oc/BIT_DEPTH_16)
      (int (* clamped 65535))
      (int (* clamped 255)))))

(defn- p4-write-point-as-before!
  "stream/write-point! at 309ba9f1, on the conversions above."
  [^ByteBuffer buf point output-config]
  (let [{:keys [color-bit-depth xy-bit-depth]} output-config
        x-out (p4-xy-as-before (point t/X) xy-bit-depth)
        y-out (p4-xy-as-before (point t/Y) xy-bit-depth)
        r-out (p4-colour-as-before (point t/R) color-bit-depth)
        g-out (p4-colour-as-before (point t/G) color-bit-depth)
        b-out (p4-colour-as-before (point t/B) color-bit-depth)]
    (if (= xy-bit-depth 16)
      (do (.putShort buf (short x-out))
          (.putShort buf (short y-out)))
      (do (.put buf (unchecked-byte x-out))
          (.put buf (unchecked-byte y-out))))
    (if (= color-bit-depth 16)
      (do (.putShort buf (unchecked-short r-out))
          (.putShort buf (unchecked-short g-out))
          (.putShort buf (unchecked-short b-out)))
      (do (.put buf (unchecked-byte r-out))
          (.put buf (unchecked-byte g-out))
          (.put buf (unchecked-byte b-out))))
    (let [raw-bytes (+ (* 2 (oc/bytes-per-xy output-config))
                       (* 3 (oc/bytes-per-color output-config)))
          padded-bytes (oc/bytes-per-sample output-config)
          padding (- padded-bytes raw-bytes)]
      (dotimes [_ padding]
        (.put buf (unchecked-byte 0))))))


;; Cases

(def ^:private p4-configs
  "Every output config: 16/16, 8-bit colour with 16-bit XY, 8/8, and
   16-bit colour with 8-bit XY."
  [oc/default-config oc/standard-config oc/compact-config (oc/make-config 16 8)])

(def ^:private p4-odd-depths
  "Bit depths no config the app makes has, which the encoder took all the
   same: 8-bit unless = 16. 16N and (int 16) are = 16; 16.0 isn't."
  [nil 12 16.0 :x "16" 16N (int 16) (short 8)])

(def ^:private p4-odd-configs
  "Configs no projector gets (output-config/make-config checks both depths
   are 8 or 16), which the encoder took all the same: a depth missing, or
   one of p4-odd-depths."
  [{:color-bit-depth 8 :xy-bit-depth 16} {:xy-bit-depth 16} {:color-bit-depth 16} {}
   (oc/->OutputConfig 16.0 16) (oc/->OutputConfig 16 8.0) {:color-bit-depth :x :xy-bit-depth 16}])

(defn- p4-pick [^SplittableRandom rng coll]
  (nth coll (.nextInt rng (count coll))))

(defn- p4-number
  "A value as a frame may hold it: an end, zero or -0.0; an end's
   neighbour; far past the ends; NaN or an infinity; on a step or a half
   step of one of the conversions' scales, or an ulp from one; anywhere in
   -1.5 to 1.5; or another kind of number."
  [^SplittableRandom rng]
  (case (.nextInt rng 16)
    0 (p4-pick rng [-1.0 -0.0 0.0 1.0])
    1 (p4-pick rng [##NaN ##Inf ##-Inf])
    2 (p4-pick rng [Double/MAX_VALUE (- Double/MAX_VALUE) Double/MIN_VALUE (- Double/MIN_VALUE)
                    1e300 -1e300 2.0 -2.0])
    3 (p4-pick rng [(Math/nextUp 1.0) (Math/nextDown 1.0) (Math/nextUp -1.0) (Math/nextDown -1.0)
                    (Math/nextUp 0.0) (Math/nextDown -0.0)])
    4 (p4-pick rng [0 1 -1 2 1/2 -1/3 2/3 (float 0.5) (float -0.25) 1N 0.25M])
    (5 6 7 8 9) (let [scale (long (p4-pick rng [32767 127 65535 255]))
                      steps (- (.nextInt rng (int (inc (* 2 scale)))) scale)
                      v (/ (+ steps (if (.nextBoolean rng) 0.5 0.0)) (double scale))]
                  (case (.nextInt rng 3) 0 v 1 (Math/nextUp v) (Math/nextDown v)))
    (- (* 3.0 (.nextDouble rng)) 1.5)))

(defn- p4-value
  "p4-number, or now and then something that isn't a number."
  [^SplittableRandom rng]
  (if (zero? (.nextInt rng 50))
    (p4-pick rng [nil "0.5" :x])
    (p4-number rng)))

(defn- p4-point
  "[x y r g b] of p4-number, or now and then another shape: a vector-of
   :double, a sixth value, metadata; or one write-point! can't read: a nil
   or a string in it, four values, a map, a list."
  [^SplittableRandom rng]
  (let [x (p4-number rng) y (p4-number rng) r (p4-number rng) g (p4-number rng) b (p4-number rng)]
    (case (.nextInt rng 40)
      0 (vector-of :double x y r g b)
      1 [x y r g b :extra]
      2 (with-meta [x y r g b] {:m 1})
      3 [x nil r g b]
      4 [x y r "1" b]
      5 [x y r g]
      6 {:x x}
      7 (list x y r g b)
      [x y r g b])))

(defn- p4-frame
  "A frame of p4-number points: empty, one to three points, a few dozen, a
   thousand or so, near the most one message holds in one of the configs
   (with its configuration or without), or up to 11,000, past them all."
  [^SplittableRandom rng]
  (let [n (case (.nextInt rng 10)
            0 0
            1 (inc (.nextInt rng 3))
            (2 3 4 5) (+ 2 (.nextInt rng 63))
            6 (+ 500 (.nextInt rng 1000))
            (7 8) (+ (- (long (stream/max-points-per-message (p4-pick rng p4-configs) (.nextBoolean rng))) 16)
                     (.nextInt rng 40))
            (+ 2 (.nextInt rng 11000)))]
    (vec (repeatedly n #(vector (p4-number rng) (p4-number rng) (p4-number rng) (p4-number rng) (p4-number rng))))))


;; What must hold

(defn- p4-outcome
  "(f)'s value as a long, or the class of what it throws."
  [f]
  (try {:value (long (f))} (catch Throwable e {:throws (class e)})))

(defn- p4-paths
  "The paths value takes through a conversion at depth, for the floors."
  [value depth]
  (if-not (number? value)
    #{:not-a-number}
    (let [v (double value)
          xy (u/clamp v -1.0 1.0)
          tie? (and (= 8 depth) (== 0.5 (Math/abs (- (* (double xy) 127.0) (Math/floor (* (double xy) 127.0))))))]
      (cond-> #{}
        (Double/isNaN v) (conj :nan)
        (> v 1.0) (conj :past-1)
        (< v -1.0) (conj :past--1)
        (and (< v 0.0) (>= v -1.0)) (conj :negative-colour)
        (not (instance? Double value)) (conj :other-number)
        tie? (conj :8-bit-tie)))))

(defn- p4-report [what seed problems]
  (when (seq problems)
    (println (str "ENCODE PIN FAILURE (" what "), seed " seed " (ENCODE_FUZZ_SEED=" seed "):\n"
                  (str/join "\n" (take 10 problems))))))

(defn- p4-floors
  "Where seen (path → count) is under its floor: [path count floor]."
  [seen floors]
  (for [[path floor] floors
        :let [n (get seen path 0)]
        :when (< n floor)]
    [path n floor]))

(deftest conversions-as-before-test
  (doseq [seed p4-seeds]
    (let [rng (SplittableRandom. (long seed))
          seen (volatile! {})
          problems (volatile! [])]
      (dotimes [_ 20000]
        (let [value (p4-value rng)]
          (doseq [depth [16 8]
                  path (p4-paths value depth)]
            (vswap! seen update path (fnil inc 0)))
          (doseq [depth (into [16 8] p4-odd-depths)]
            (let [xy [(p4-outcome #(p4-xy-as-before value depth)) (p4-outcome #(oc/normalized->output-xy value depth))]
                  colour [(p4-outcome #(p4-colour-as-before value depth)) (p4-outcome #(oc/normalized->output-color value depth))]]
              (doseq [[kind [old new]] [[:xy xy] [:colour colour]]
                      :when (not= old new)]
                (vswap! problems conj (pr-str {:conversion kind :value value :depth depth :old old :new new})))))))
      (p4-report "conversions" seed @problems)
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (is (empty? (p4-floors @seen {:nan 350 :past-1 2000 :past--1 2000 :negative-colour 6000
                                    :other-number 1100 :8-bit-tie 200 :not-a-number 350}))
          (str "seed " seed ": the cases reached " (pr-str @seen))))))

(defn- p4-written
  "What write (write-point!, today's or the old) does with point in config
   from position 3 of a fresh buffer: the octets it writes and where the
   buffer ends, or what it throws and where the buffer is then."
  [write point config]
  (let [buf (doto (ByteBuffer/allocate 16) (.position 3))]
    (try
      (write buf point config)
      {:octets (vec (Arrays/copyOfRange (.array buf) 3 (.position buf))) :position (.position buf)}
      (catch Throwable e {:throws (class e) :position (.position buf)}))))

(deftest write-point-as-before-test
  (doseq [seed p4-seeds]
    (let [rng (SplittableRandom. (long seed))
          seen (volatile! {})
          problems (volatile! [])]
      (dotimes [_ 5000]
        (let [point (p4-point rng)]
          (doseq [config (into p4-configs p4-odd-configs)
                  :let [old (p4-written p4-write-point-as-before! point config)
                        new (p4-written stream/write-point! point config)]]
            (when (some #(identical? config %) p4-configs)
              (vswap! seen update (if (:throws old) :throws (:position old)) (fnil inc 0)))
            (when (not= old new)
              (vswap! problems conj (pr-str {:point point :config config :old old :new new}))))))
      (p4-report "write-point!" seed @problems)
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (is (empty? (p4-floors @seen {:throws 1000 9 2000 11 4000 13 2000}))
          (str "seed " seed ": where the buffer ended (3 + the sample's octets), or threw: " (pr-str @seen))))))

(defn- p4-packets
  "frame's packets in config, with its configuration and without, as an
   engine would send them on channel 9 at a timestamp near 2^32."
  [frame config]
  (let [buf (stream/create-packet-buffer)]
    [(stream/frame->packet-with-config buf frame 9 0xFFFFFF00 40040 :output-config config :service-id 2)
     (stream/frame->packet buf frame 9 0xFFFFFF00 40040 :output-config config)]))

(defn- p4-first-difference
  "The first octet at which a and b differ, or their shorter length."
  [^bytes a ^bytes b]
  (let [n (min (alength a) (alength b))]
    (loop [i 0]
      (if (and (< i n) (== (aget a i) (aget b i))) (recur (inc i)) i))))

(deftest packets-as-before-test
  (doseq [seed p4-seeds]
    (let [rng (SplittableRandom. (long seed))
          seen (volatile! {})
          problems (volatile! [])]
      (dotimes [_ 60]
        (let [frame (p4-frame rng)
              old (with-redefs [stream/write-point! p4-write-point-as-before!]
                    (mapv #(p4-packets frame %) p4-configs))
              new (mapv #(p4-packets frame %) p4-configs)]
          (doseq [[config olds news] (map vector p4-configs old new)
                  [with-config? ^bytes o ^bytes n] (map vector [true false] olds news)]
            (vswap! seen update (if (> (count frame) (long (stream/max-points-per-message config with-config?)))
                                  :cut
                                  :whole)
                    (fnil inc 0))
            (when-not (Arrays/equals o n)
              (vswap! problems conj (pr-str {:points (count frame) :config (oc/config-name config)
                                             :with-config? with-config? :octets [(alength o) (alength n)]
                                             :first-difference (p4-first-difference o n)}))))))
      (p4-report "packets" seed @problems)
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (is (empty? (p4-floors @seen {:cut 12 :whole 180}))
          (str "seed " seed ": frames cut to one message, and whole: " (pr-str @seen))))))
