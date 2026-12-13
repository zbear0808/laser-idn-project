(ns laser-show.test-support.ltc
  "An SMPTE LTC encoder for the decoder's tests (ITU-R BR.780-2 §6): frames
   to 16-bit PCM, biphase mark with a transition at every bit boundary and
   one mid-bit for a 1, the sync word in bits 64-79, the polarity
   correction bit set for an even number of zeros. Speed, polarity,
   amplitude, DC, noise and the edges' rise time are options, so a test can
   play it fast, slow, inverted or dirty."
  (:require [laser-show.timeline.timecode :as tc])
  (:import [java.util SplittableRandom]))

(defn- bcd-bits
  [bits start n v]
  (reduce (fn [b i] (assoc b (+ start i) (bit-and (bit-shift-right (long v) i) 1))) bits (range n)))

(defn codeword
  "The 80 bits (0 or 1, bit 0 first) of timecode t at fps."
  [{:keys [h m s f]} fps]
  (let [drop? (tc/drop-frame? fps)
        bits (-> (vec (repeat 80 0))
                 (bcd-bits 0 4 (mod f 10)) (bcd-bits 8 2 (quot f 10))
                 (bcd-bits 16 4 (mod s 10)) (bcd-bits 24 3 (quot s 10))
                 (bcd-bits 32 4 (mod m 10)) (bcd-bits 40 3 (quot m 10))
                 (bcd-bits 48 4 (mod h 10)) (bcd-bits 56 2 (quot h 10))
                 (assoc 10 (if drop? 1 0)))
        bits (into (subvec bits 0 64) [0 0 1 1 1 1 1 1 1 1 1 1 1 1 0 1])
        polarity-bit (if (== 25 (double fps)) 59 27)
        zeros (count (filter zero? (subvec (assoc bits polarity-bit 1) 0 64)))]
    (assoc bits polarity-bit (if (odd? zeros) 1 0))))

(defn frames
  "n consecutive timecodes from start at fps."
  [start fps n]
  (let [s0 (tc/tc->seconds start fps)]
    (mapv #(tc/seconds->tc (+ s0 (/ (double %) (double fps))) fps) (range n))))

(defn- transitions
  [bits bit-s]
  (into [] (comp (map-indexed (fn [i b] (let [t (* i bit-s)] (if (= 1 b) [t (+ t (/ bit-s 2.0))] [t]))))
                 cat)
        bits))

(def ^:private pcm-defaults
  {:sample-rate 48000 :speed 1.0 :polarity 1 :amplitude 12000 :dc 0 :noise 0 :seed 1 :rise-us 40 :lead-ms 5 :tail-ms 5})

(defn pcm
  "Mono 16-bit PCM (a short[]) of timecodes (a seq of {:h :m :s :f}, or
   of 80-bit codewords as codeword makes them) at fps, played back to
   back. opts, over pcm-defaults: :sample-rate,
   :speed (the bit rate is 80 × fps × speed), :polarity (1 or -1),
   :amplitude, :dc, :noise (the peak of uniform noise), :seed, :rise-us
   (ITU-R BR.780-2 §6.14.1: 40 µs), :lead-ms and :tail-ms (a steady level
   before the first bit and after the last bit's closing transition)."
  [timecodes fps opts]
  (let [{:keys [sample-rate speed polarity amplitude dc noise seed rise-us lead-ms tail-ms]} (merge pcm-defaults opts)
        sr (double sample-rate)
        bit-s (/ 1.0 (* 80.0 (double fps) (double speed)))
        bits (into [] (mapcat #(if (vector? %) % (codeword % fps))) timecodes)
        lead (/ (double lead-ms) 1000.0)
        edges (double-array (conj (mapv #(+ lead %) (transitions bits bit-s)) (+ lead (* (count bits) bit-s))))
        end (+ (aget edges (dec (alength edges))) (/ (double tail-ms) 1000.0))
        n (long (Math/ceil (* end sr)))
        out (short-array n)
        rng (SplittableRandom. (long seed))
        rise (/ (double rise-us) 1e6)
        level-at (fn [^double t]
                   (let [k (java.util.Arrays/binarySearch edges t)
                         passed (if (neg? k) (- (inc k)) (inc k))]
                     (if (even? passed) -1.0 1.0)))
        steps 8]
    (dotimes [i n]
      (let [t (/ (double i) sr)
            level (/ (double (reduce + (map #(level-at (+ t (* rise (- (/ (double %) steps) 0.5)))) (range steps)))) steps)
            v (+ (* (double polarity) (double amplitude) level)
                 (double dc)
                 (if (pos? (double noise)) (* (double noise) (- (* 2.0 (.nextDouble rng)) 1.0)) 0.0))]
        (aset out i (short (Math/max -32768.0 (Math/min 32767.0 (Math/rint v)))))))
    out))

(defn reversed
  "samples played backwards."
  [^shorts samples]
  (let [n (alength samples)
        out (short-array n)]
    (dotimes [i n] (aset out i (aget samples (- n 1 i))))
    out))

(defn noise
  "n samples of uniform noise of peak amplitude."
  [n amplitude seed]
  (let [rng (SplittableRandom. (long seed))
        out (short-array n)]
    (dotimes [i n] (aset out i (short (Math/rint (* (double amplitude) (- (* 2.0 (.nextDouble rng)) 1.0))))))
    out))

(defn join
  "The short arrays one after another."
  [& arrays]
  (short-array (mapcat seq arrays)))
