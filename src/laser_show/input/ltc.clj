(ns laser-show.input.ltc
  "SMPTE linear timecode (LTC) read from an audio input (ITU-R BR.780-2
   §6, the free text of SMPTE ST 12-1's LTC; libltc as a second reading).

   The decoder is pure: step-samples takes a chunk of 16-bit PCM and
   returns the decoder, a timecode decoder of the shape
   laser-show.input.timecode-hub reads (:synced? :anchor-seconds :anchor-ns
   :heard-ns :fps :direction), with the signal's :level in the last chunk
   (:none, silence or nothing plugged in; :low; :ok; :clip; :lost, the
   input went away, lost!). It finds the
   transitions (a slow DC removal, an envelope and a hysteresis of 30 %
   of it), reads biphase mark from their spacing (a transition at every
   bit boundary, one more mid-bit for a 1), keeps the last 96 bits, and on
   a sync word decodes the 80-bit codeword: forward when bits 64-79 read
   0011 1111 1111 1101, backwards when they arrive reversed. A codeword
   whose time address isn't valid BCD, or a drop-frame address that
   doesn't exist, is dropped and counted (:dropped). Three codewords in a
   row, each one frame after the last and 80 bits apart, sync it; the
   same frame again (a paused generator) locates it, stopped. The rate is
   the one wrap of the frame count says (24, 25 or 30; 29.97 when the
   drop-frame flag is set), and before a wrap the nearest to the bit rate.

   Timing tolerance (Q-PR-2-g): ITU-R BR.780-2 §6.14.3's 1 % (the time
   between clock transitions) binds the source. The decoder is looser on
   purpose, so a sound card's resampling loses no frames: a span under
   0.75 of the tracked bit period is a half bit, under 1.5 a whole one,
   and the bit rate is tracked within 1728-2640 bit/s (24 fps −10 % to
   30 fps +10 %).

   The audio line (list-inputs, open-line!, read-loop!, close-line!) is
   input.devices': its reader thread steps the runtime atom (on-chunk!),
   which the show clock reads through decoder."
  (:require [clojure.tools.logging :as log]
            [laser-show.timeline.timecode :as tc])
  (:import [javax.sound.sampled AudioFormat AudioSystem DataLine$Info Mixer Mixer$Info TargetDataLine]))

;; ITU-R BR.780-2 §6.6: LTC synchronization word, bits 64-79
(def ^:private sync-forward 0x3FFD) ; ITU-R BR.780-2 §6.6: bits 64-79 0011 1111 1111 1101, read in order
(def ^:private sync-reverse 0xBFFC) ; ITU-R BR.780-2 §6.6: the same word arriving bit 79 first

(def ^:private codeword-bits 80) ; ITU-R BR.780-2 §6.1: each LTC codeword consists of 80 bits

(def ^:private nominal-rates [24 25 30])

(def ^:private ^:const dc-tau-s 0.01)
(def ^:private ^:const envelope-tau-s 0.02)
(def ^:private ^:const hysteresis 0.3)
(def ^:private ^:const floor-level 100.0)
(def ^:private ^:const period-gain 0.1)

(def initial-decoder
  {:pos 0
   :dc 0.0
   :envelope 0.0
   :sign -1
   :prev 0.0
   :level :none
   :last-edge nil
   :half? false
   :bit-rate 2160.0
   :hi 0
   :lo 0
   :valid-bits 0
   :since-sync nil
   :run 0
   :last nil
   :rates (set nominal-rates)
   :dropped 0
   :synced? false
   :heard-ns nil
   :anchor-ns nil
   :anchor-seconds nil
   :fps nil
   :tc nil
   :direction :forward})

(defn- peak-level
  [^long peak]
  (cond
    (< peak 164) :none
    (< peak 1036) :low
    (>= peak 32700) :clip
    :else :ok))

(defn- find-edges
  [{:keys [pos dc envelope sign prev]} ^shorts samples offset length channels channel sample-rate]
  (let [offset (long offset)
        length (long length)
        channels (long channels)
        channel (long channel)
        sr (double sample-rate)
        dc-k (/ 1.0 (* sr dc-tau-s))
        decay (- 1.0 (/ 1.0 (* sr envelope-tau-s)))
        edges (double-array (inc length))
        pos (long pos)]
    (loop [i 0 n 0 dc (double dc) env (double envelope) sign (long sign) prev (double prev) peak 0]
      (if (= i length)
        {:edges edges :count n :dc dc :envelope env :sign sign :prev prev :peak peak :pos (+ pos length)}
        (let [x (double (aget samples (+ offset (* i channels) channel)))
              ax (long (Math/abs x))
              dc (+ dc (* (- x dc) dc-k))
              y (- x dc)
              env (Math/max (Math/abs y) (* env decay))
              h (Math/max (* env hysteresis) floor-level)
              rising? (and (neg? sign) (> y h))
              falling? (and (pos? sign) (< y (- h)))]
          (if (or rising? falling?)
            (let [thr (if rising? h (- h))
                  frac (Math/min 1.0 (Math/max 0.0 (/ (- thr prev) (- y prev))))]
              (aset edges n (+ (double (+ pos i -1)) frac))
              (recur (inc i) (inc n) dc env (- sign) y (Math/max peak ax)))
            (recur (inc i) n dc env sign y (Math/max peak ax))))))))

(defn- bit-at
  ^long [hi lo ^long p]
  (if (< p 64)
    (bit-and (unsigned-bit-shift-right (long lo) p) 1)
    (bit-and (unsigned-bit-shift-right (long hi) (- p 64)) 1)))

(defn- field
  [bit start n]
  (reduce (fn [v i] (bit-or v (bit-shift-left (long (bit (+ start i))) i))) 0 (range n)))

(defn- time-address
  [bit]
  (let [fu (field bit 0 4) ft (field bit 8 2)
        su (field bit 16 4) st (field bit 24 3)
        mu (field bit 32 4) mt (field bit 40 3)
        hu (field bit 48 4) ht (field bit 56 2)
        f (+ fu (* 10 ft)) s (+ su (* 10 st)) m (+ mu (* 10 mt)) h (+ hu (* 10 ht))]
    (when (and (<= fu 9) (<= su 9) (<= mu 9) (<= hu 9)
               (<= f 29) (<= s 59) (<= m 59) (<= h 23))
      {:h h :m m :s s :f f :drop? (= 1 (long (bit 10)))})))

(defn- rate-of
  [rates bit-rate]
  (let [estimate (/ (double bit-rate) (double codeword-bits))]
    (apply min-key #(Math/abs (- (double %) estimate)) (sort rates))))

(defn- follows?
  [a b fps]
  (= (dissoc (tc/next-frame a fps) :drop?) (dissoc b :drop?)))

(defn- accept
  [{:keys [since-sync last run rates direction bit-rate] :as d} t dir stamp-ns]
  (let [candidates (if (:drop? t) #{29.97} (into #{} (filter #(> (long %) (long (:f t)))) nominal-rates))
        possible (into #{} (filter candidates) rates)
        possible (if (seq possible) possible candidates)
        spaced? (and last (= codeword-bits since-sync) (= dir direction))
        repeat? (and spaced? (= (dissoc last :drop?) (dissoc t :drop?)))
        [a b] (if (= :reverse dir) [t last] [last t])
        moved (when (and spaced? (not repeat?)) (into #{} (filter #(follows? a b %)) possible))
        consecutive? (boolean (seq moved))
        rates (if consecutive? moved candidates)
        run (if consecutive? (inc (long run)) 1)
        fps (if (= 1 (count rates)) (first rates) (rate-of rates bit-rate))
        seconds (tc/tc->seconds t fps)
        d (assoc d :last t :run run :rates rates :direction dir)]
    (cond
      (>= run 3)
      (let [anchor (if (= :reverse dir)
                     (- seconds (/ 16.0 (* (double codeword-bits) (double fps))))
                     (+ seconds (/ 1.0 (double fps))))]
        (assoc d :synced? true :fps fps :heard-ns stamp-ns :anchor-ns stamp-ns :anchor-seconds anchor
               :tc (tc/seconds->tc anchor fps)))

      repeat?
      (assoc d :synced? false :fps fps :heard-ns stamp-ns :anchor-ns stamp-ns :anchor-seconds seconds :tc t)

      :else d)))

(defn- codeword
  [{:keys [hi lo valid-bits] :as d} stamp-ns]
  (let [window (bit-and (long lo) 0xFFFF)
        forward? (and (= window sync-forward) (>= (long valid-bits) codeword-bits))
        reverse? (and (= window sync-reverse) (>= (long valid-bits) (+ codeword-bits 16))
                      (= sync-reverse (bit-and (unsigned-bit-shift-right (long hi) 16) 0xFFFF)))]
    (if-not (or forward? reverse?)
      d
      (let [bit (if forward?
                  #(bit-at hi lo (- (dec codeword-bits) (long %)))
                  #(bit-at hi lo (+ 16 (long %))))
            t (time-address bit)
            d' (cond
                 (or (nil? t) (tc/missing-drop-frame? t)) (assoc (update d :dropped inc) :last nil :run 0)
                 :else (accept d t (if forward? :forward :reverse) stamp-ns))]
        (assoc d' :since-sync 0)))))

(defn- push-bit
  [{:keys [hi lo valid-bits since-sync] :as d} b stamp-ns]
  (let [hi (bit-or (bit-shift-left (long hi) 1) (unsigned-bit-shift-right (long lo) 63))
        lo (bit-or (bit-shift-left (long lo) 1) (long b))]
    (codeword (assoc d :hi hi :lo lo
                     :valid-bits (inc (long valid-bits))
                     :since-sync (when since-sync (inc (long since-sync))))
              stamp-ns)))

(def ^:private ^:const min-bit-rate 1728.0)
(def ^:private ^:const max-bit-rate 2640.0)

(defn- on-edge
  [{:keys [last-edge half? bit-rate] :as d} edge stamp-ns sample-rate]
  (let [period (/ (double sample-rate) (double bit-rate))
        d (assoc d :last-edge edge)]
    (if (nil? last-edge)
      d
      (let [span (- (double edge) (double last-edge))
            adapt (fn [d bit-span]
                    (let [period (+ period (* period-gain (- (double bit-span) period)))]
                      (assoc d :bit-rate (Math/clamp (/ (double sample-rate) period) min-bit-rate max-bit-rate))))]
        (cond
          (< span (* 0.75 period))
          (if half?
            (-> d (assoc :half? false) (adapt (* 2.0 span)) (push-bit 1 stamp-ns))
            (assoc d :half? true))

          (< span (* 1.5 period))
          (-> d (assoc :half? false) (adapt span) (push-bit 0 stamp-ns))

          :else
          (assoc d :half? false :valid-bits 0 :since-sync nil))))))

(defn step-samples
  "decoder after a chunk of PCM: length sample frames of samples (16-bit
   signed, channels interleaved) from offset, channel channel (0-based),
   at sample-rate, the chunk's last sample read at end-ns
   (System/nanoTime). A frame decoded at sample i of the chunk is stamped
   end-ns − (length − i) / sample-rate."
  [decoder ^shorts samples offset length channels channel sample-rate end-ns]
  (let [{:keys [^doubles edges peak] n-edges :count :as front} (find-edges decoder samples offset length channels channel sample-rate)
        end-pos (double (:pos front))
        ns-per-sample (/ 1e9 (double sample-rate))
        stamp #(- (long end-ns) (long (* (- end-pos (double %)) ns-per-sample)))
        d (merge decoder (select-keys front [:pos :dc :envelope :sign :prev]))
        d (reduce (fn [d i] (let [e (aget edges (long i))] (on-edge d e (stamp e) sample-rate)))
                  d
                  (range n-edges))]
    (assoc d :level (peak-level peak))))

(def ^:private sample-rates [48000 44100])

(def ^:private buffer-frames 2048)

(def ^:private chunk-frames 256)

(defn- pcm-format
  ^AudioFormat [sample-rate channels]
  (AudioFormat. (float sample-rate) 16 (int channels) true false))

(defn- line-info
  ^DataLine$Info [sample-rate channels]
  (DataLine$Info. TargetDataLine (pcm-format sample-rate channels)))

(defn- capture-format
  [^Mixer mixer]
  (first (for [channels [2 1] rate sample-rates
               :when (.isLineSupported mixer (line-info rate channels))]
           {:sample-rate rate :channels channels})))

(defn- mixers
  []
  (for [^Mixer$Info info (AudioSystem/getMixerInfo)
        :let [mixer (AudioSystem/getMixer info)
              fmt (capture-format mixer)]
        :when fmt]
    (assoc fmt :name (.getName info) :mixer mixer)))

(defn list-inputs
  "The audio inputs LTC can be read from: [{:name :channels}], each mixer
   whose TargetDataLine takes 16-bit signed PCM at 48 or 44.1 kHz. Empty
   when there is none, or listing them fails (logged)."
  []
  (try
    (mapv #(select-keys % [:name :channels]) (mixers))
    (catch Exception e
      (log/warn "Could not list the audio inputs:" (ex-message e))
      [])))

(defn open-line!
  "Open and start the audio input named device-name for capture, with a
   2048-frame buffer: {:line :sample-rate :channels}. Throws when there is
   no such input or it won't open, having closed what it opened."
  [device-name]
  (let [{:keys [^Mixer mixer sample-rate channels]} (or (first (filter #(= device-name (:name %)) (mixers)))
                                                       (throw (ex-info (str "No audio input named " device-name) {:device device-name})))
        ^TargetDataLine line (.getLine mixer (line-info sample-rate channels))]
    (try
      (.open line (pcm-format sample-rate channels) (int (* 2 (long channels) (long buffer-frames))))
      (.start line)
      {:line line :sample-rate sample-rate :channels channels}
      (catch Exception e
        (.close line)
        (throw e)))))

(defn close-line!
  "Stop and close an open-line! line, which unblocks a read on it."
  [{:keys [^TargetDataLine line]}]
  (try (.stop line) (.close line)
       (catch Exception e (log/warn "Error closing the LTC audio input:" (ex-message e)))))

(defn read-loop!
  "Read line (open-line!'s) in 256-frame chunks until running? is false or
   the read fails or ends (an unplugged input), calling (on-chunk samples
   frames end-ns) with each chunk as 16-bit samples, channels interleaved,
   end-ns the System/nanoTime the read returned at. Blocks on the line's
   read: close-line! ends it."
  [{:keys [^TargetDataLine line channels]} on-chunk running?]
  (let [frame-bytes (* 2 (long channels))
        buf (byte-array (* frame-bytes (long chunk-frames)))
        samples (short-array (* (long channels) (long chunk-frames)))]
    (try
      (loop []
        (when @running?
          (let [n (.read line buf 0 (alength buf))
                end-ns (System/nanoTime)
                frames (quot n frame-bytes)]
            (when (pos? frames)
              (dotimes [i (* frames (long channels))]
                (aset samples i (unchecked-short (bit-or (bit-and (aget buf (* 2 i)) 0xFF)
                                                        (bit-shift-left (aget buf (inc (* 2 i))) 8)))))
              (on-chunk samples frames end-ns)
              (recur)))))
      (catch Exception e
        (when @running?
          (log/warn "LTC audio input stopped:" (ex-message e)))))))

(defonce ^:private !state (atom initial-decoder))

(defn on-chunk!
  "Called on the LTC reader thread with each chunk (see step-samples)."
  [^shorts samples frames channels channel sample-rate end-ns]
  (swap! !state step-samples samples 0 frames channels channel sample-rate end-ns))

(defn silent!
  "The input stopped (closed, or its read failed): the level reads :none,
   and the position freewheels from what was heard."
  []
  (swap! !state assoc :level :none))

(defn lost!
  "The input went away by itself (its read failed or ended while it was
   wanted): the level reads :lost, and the position freewheels from what
   was heard."
  []
  (swap! !state assoc :level :lost))

(defn decoder
  "The decoder as the reader thread last left it, for
   laser-show.input.timecode-hub."
  []
  @!state)

(defn reset-decoder!
  "Forget everything received: a newly opened line, and tests."
  []
  (reset! !state initial-decoder))
