(ns laser-show.animation.ilda-export-test
  "The ILDA writer (ilda/encode) against IDTF rev 011:
   published files no code here wrote
   (test-resources/ilda-files/SOURCES.md), decoded and written again, keep
   their point records; and each SHALL the writer is subject to has a test
   named after its clause."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.types :as t]
            [laser-show.idn.output-config :as output-config]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.walk :as walk])
  (:import [java.nio ByteBuffer]
           [java.util Arrays SplittableRandom]))

(defn- u8 ^long [^bytes data ^long at]
  (bit-and (long (aget data at)) 0xFF))

(defn- records-of
  ^bytes [^bytes data {:keys [offset records format]}]
  (let [size (long ({0 8 1 6 4 10 5 8} format))
        offset (long offset)]
    (Arrays/copyOfRange data offset (+ offset (* (long records) size)))))

(defn- decoded [^bytes data]
  (mapv #(frame/->vectors (ilda/decode-frame data %)) (:frames (ilda/index data))))

(defn- format-0-as-format-1
  ^bytes [^bytes records]
  (let [n (quot (alength records) 8)
        out (byte-array (* n 6))]
    (dotimes [k n]
      (System/arraycopy records (* k 8) out (* k 6) 4)
      (System/arraycopy records (+ (* k 8) 6) out (+ (* k 6) 4) 2))
    out))

(defn- with-spec-status
  ^bytes [^bytes records]
  (let [out (aclone records)
        n (quot (alength records) 8)]
    (dotimes [k n]
      (let [p (* k 8)
            dark? (every? zero? (map #(u8 records (+ p (long %))) [5 6 7]))]
        (aset out (+ p 4) (unchecked-byte (bit-or (if (= k (dec n)) 0x80 0) (if dark? 0x40 0))))))
    out))

(deftest oracle-reencode-test
  (testing "GHOST.ild (format 0, ILDA's own) as format 1: x, y, status and colour index byte for byte, z dropped"
    (let [data (ilda-support/fixture-bytes "GHOST.ild")
          ours (ilda/encode (decoded data) {:format 1 :name "GHOST"})
          theirs (:frames (ilda/index data))
          mine (:frames (ilda/index ours))]
      (is (= (count theirs) (count mine)))
      (is (every? true? (map (fn [t m] (Arrays/equals (format-0-as-format-1 (records-of data t)) (records-of ours m)))
                             theirs mine)))))
  (testing "laser-dac-test.ild (format 5): x, y and colours byte for byte; status as IDTF §5.2.4 says, which the file doesn't set"
    (let [data (ilda-support/fixture-bytes "laser-dac-test.ild")
          ours (ilda/encode (decoded data) {:format 5 :name "Volst"})
          theirs (:frames (ilda/index data))
          mine (:frames (ilda/index ours))]
      (is (= (count theirs) (count mine)))
      (is (every? true? (map (fn [t m] (Arrays/equals (with-spec-status (records-of data t)) (records-of ours m)))
                             theirs mine))))))

(defn- header [^bytes data ^long at]
  (let [buf (ByteBuffer/wrap data)]
    {:magic (String. data (int at) 4 "US-ASCII")
     :reserved [(u8 data (+ at 4)) (u8 data (+ at 5)) (u8 data (+ at 6)) (u8 data (+ at 31))]
     :format (u8 data (+ at 7))
     :name (Arrays/copyOfRange data (int (+ at 8)) (int (+ at 16)))
     :company (String. data (int (+ at 16)) 8 "US-ASCII")
     :records (bit-and (long (.getShort buf (int (+ at 24)))) 0xFFFF)
     :number (bit-and (long (.getShort buf (int (+ at 26)))) 0xFFFF)
     :total (bit-and (long (.getShort buf (int (+ at 28)))) 0xFFFF)
     :projector (u8 data (+ at 30))}))

(defn- headers [^bytes data]
  (loop [at 0
         acc []]
    (let [{:keys [format records] :as h} (header data at)]
      (if (zero? (long records))
        (conj acc (assoc h :at at))
        (recur (+ at 32 (* (long records) (long ({1 6 2 3 5 8} format)))) (conj acc (assoc h :at at)))))))

(defn- ubytes [^bytes data from to]
  (mapv #(u8 data %) (range from to)))

(defn- refusal [frames opts]
  (try
    (ilda/encode frames opts)
    nil
    (catch clojure.lang.ExceptionInfo e
      (assoc (ex-data e) :message (ex-message e)))))

(deftest format-5-bytes-test
  (let [data (ilda/encode [[[0 0 0 0 0] [0.5 -0.5 1 0 0]]] {:format 5 :name "Chase"})]
    (is (= (+ 32 16 32) (alength data)) "one section, two records, then the end-of-file header")
    (is (= [0x49 0x4C 0x44 0x41 0 0 0 5] (ubytes data 0 8)))
    (is (= (mapv int "Chase\u0000\u0000\u0000") (ubytes data 8 16)))
    (is (= (mapv int "LaserSho") (ubytes data 16 24)))
    (is (= [0 2 0 0 0 1 0 0] (ubytes data 24 32)) "2 records, frame 0 of 1, projector 0")
    (is (= [0x00 0x00 0x00 0x00 0x40 0x00 0x00 0x00] (ubytes data 32 40)) "blanked")
    (is (= [0x40 0x00 0xC0 0x00 0x80 0x00 0x00 0xFF] (ubytes data 40 48)) "red, the last point")))

(deftest format-5-colours-are-the-wires-test
  (let [byte-of (fn [c] (u8 (ilda/encode [[[0 0 c 0 0]]] {:format 5 :name "x"}) (+ 32 7)))]
    (is (= 254 (byte-of 0.999)) "rounded down, as IDN sends it: never brighter")
    (is (= 0 (byte-of 0.003)) "under one step is dark")
    (doseq [seed (walk/seeds "ILDA_EXPORT_FUZZ" [1 2 3 4])]
      (let [rng (SplittableRandom. (long seed))
            cs (vec (repeatedly 200 #(.nextDouble rng)))
            data (ilda/encode [(mapv (fn [c] [0 0 c c c]) cs)] {:format 5 :name "x"})]
        (is (= (mapv output-config/color->8 cs)
               (mapv #(u8 data (+ 32 (* 8 (long %)) 7)) (range (count cs))))
            (str "seed " seed ": each red byte is the one an 8-bit IDN laser is sent"))))))

(deftest idtf-2-3-big-endian-test
  (let [data (ilda/encode [[[(/ 258.0 32768) (/ -2.0 32768) 1 1 1]]] {:format 5 :name "x"})]
    (is (= [0x01 0x02 0xFF 0xFE] (ubytes data 32 36)) "most significant byte first")
    (is (= [0 1] (ubytes data 24 26)))))

(deftest idtf-3-1-end-of-file-header-test
  (doseq [fmt [1 5]]
    (let [data (ilda/encode [[[0 0 1 1 1]] [[0 0 0 1 0]]] {:format fmt :name "x"})
          hs (headers data)
          end (peek hs)]
      (is (= (alength data) (+ 32 (long (:at end)))) "the file ends with it")
      (is (= {:magic "ILDA" :format fmt :records 0} (select-keys end [:magic :format :records]))
          "a frame format code and no records")
      (is (= 2 (count (:frames (ilda/index data))))))))

(deftest idtf-4-2-2-reserved-bytes-are-zero-test
  (doseq [fmt [1 5]
          h (headers (ilda/encode [[[0 0 1 1 1]] [[0.1 0.1 0 0 0]]] {:format fmt :name "x"}))]
    (is (= [0 0 0 0] (:reserved h)))))

(deftest idtf-4-2-4-name-is-eight-ascii-characters-test
  (let [name-of #(:name (first (headers (ilda/encode [[[0 0 1 1 1]]] {:format 5 :name %}))))]
    (is (= (mapv int "Intro ch") (vec (name-of "Intro chase"))) "cut to eight")
    (is (= (mapv int "Ab\u0000\u0000\u0000\u0000\u0000\u0000") (vec (name-of "Ab"))) "zero-padded")
    (is (= (mapv int "Caf Chas") (vec (name-of "Café Chase"))) "printable ASCII only")
    (is (every? zero? (name-of "")))))

(deftest idtf-4-2-5-company-name-test
  (is (every? #(= "LaserSho" (:company %)) (headers (ilda/encode [[[0 0 1 1 1]]] {:format 1 :name "x"})))))

(deftest idtf-4-2-6-palette-records-2-to-256-test
  (let [palette (first (headers (ilda/encode [[[0 0 1 1 1]]] {:format 1 :name "x"})))]
    (is (= 2 (:format palette)))
    (is (<= 2 (long (:records palette)) 256))))

(deftest idtf-4-2-7-and-4-2-8-numbers-and-totals-test
  (let [frames (vec (repeat 3 [[0 0 1 1 1]]))]
    (testing "format 5: frames numbered from 0, each with the total"
      (is (= [[0 3] [1 3] [2 3]] (mapv (juxt :number :total) (butlast (headers (ilda/encode frames {:format 5 :name "x"})))))))
    (testing "format 1: the palette's total frames SHALL be 0"
      (let [[palette & more] (headers (ilda/encode frames {:format 1 :name "x"}))]
        (is (= [2 0 0] ((juxt :format :number :total) palette)))
        (is (= [[0 3] [1 3] [2 3]] (mapv (juxt :number :total) (butlast more))))))))

(deftest idtf-4-2-9-projector-0-test
  (is (every? #(zero? (long (:projector %))) (headers (ilda/encode [[[0 0 1 1 1]]] {:format 1 :name "x"})))))

(defn- statuses [^bytes data fmt]
  (let [{:keys [frames]} (ilda/index data)
        size (long ({1 6 5 8} fmt))]
    (mapv (fn [{:keys [offset records]}]
            (mapv #(u8 data (+ (long offset) (* size (long %)) 4)) (range records)))
          frames)))

(deftest idtf-5-2-4-status-code-test
  (doseq [fmt [1 5]]
    (testing (str "format " fmt)
      (let [data (ilda/encode [[[0 0 0 0 0] [0.5 0.5 1 1 1] [0.2 0.2 0.001 0 0] [0 0 0.5 0 0]]
                               [[0 0 0 1 0]]]
                              {:format fmt :name "x"})
            [first-frame second-frame] (statuses data fmt)]
        (is (= [0x40 0x00 0x40 0x80] first-frame)
            "last-point bit on the last point only; the blanking bit on each point whose colours write as 0")
        (is (= [0x80] second-frame) "a one-point frame's point is its last")
        (is (every? #(zero? (bit-and (long %) 0x3F)) (concat first-frame second-frame)) "bits 0-5 SHALL be 0")))))

(defn- appendix-a-table []
  (->> (slurp "docs/ILDA_IDTF14_rev011.md")
       (re-seq #"(?m)^\| (\d+) \| (\d+) \| (\d+) \| (\d+) \|")
       (mapv (fn [[_ k r g b]] [(parse-long k) [(parse-long r) (parse-long g) (parse-long b)]]))))

(def ^:private palette-levels [1.0 0.75 0.5 0.25])

(defn- written-palette
  []
  (vec (for [level palette-levels
             [_ rgb] (appendix-a-table)]
         (mapv #(long (Math/floor (* (double level) (double %)))) rgb))))

(deftest appendix-a-palette-test
  (let [table (appendix-a-table)
        data (ilda/encode [[[0 0 1 1 1]]] {:format 1 :name "x"})
        palette (first (headers data))]
    (is (= (range 64) (map first table)) "Table 1, read from the spec's transcription")
    (is (= 256 (:records palette)) "IDTF §4.2.6: at most 256")
    (is (= (mapcat second table) (ubytes data 32 (+ 32 (* 3 64)))) "the first 64 entries are Table 1, red, green, blue")
    (is (= (apply concat (written-palette)) (ubytes data 32 (+ 32 (* 3 256))))
        "then Table 1 at 3/4, 1/2 and 1/4, rounded down: entry i's hue is Table 1's i mod 64")))

(deftest palette-section-round-trips-test
  (let [data (ilda/encode [[[0 0 1 1 1]]] {:format 1 :name "x"})
        {[frame] :frames} (ilda/index data)]
    (is (= (mapv (fn [rgb] (mapv #(/ (double %) 255.0) rgb)) (written-palette)) (:palette frame))
        "the reader takes the written palette for the frame after it")))

(def ^:private palette-at (+ 32 (* 3 256) 32))

(defn- written-entry [pt]
  (let [data (ilda/encode [[pt]] {:format 1 :name "x"})
        {[frame] :frames} (ilda/index data)]
    {:index (u8 data (+ palette-at 5))
     :point (frame/point (ilda/decode-frame data frame) 0)}))

(deftest format-1-palette-test
  (let [table (appendix-a-table)
        colour (fn [[r g b]] [0 0 (/ r 255.0) (/ g 255.0) (/ b 255.0)])
        data (ilda/encode [(mapv (comp colour second) table)] {:format 1 :name "x"})
        {[frame] :frames} (ilda/index data)]
    (is (= 1 (:format frame)))
    (is (= (range 64) (mapv #(u8 data (+ palette-at (* 6 (long %)) 5)) (range 64))) "each Table 1 colour is its own index")
    (testing "a colour off the palette is its nearest entry no channel of which is brighter"
      (is (= 64 (:index (written-entry [0 0 0.98 0.01 0.0]))) "nearly red: red at 3/4")
      (is (= 120 (:index (written-entry [0 0 0.99 0.99 0.98]))) "nearly white: white at 3/4")
      (is (= 104 (:index (written-entry [0 0 0.0 0.02 0.9]))) "nearly blue: blue at 3/4"))
    (testing "50 % red is written no brighter than 50 %"
      (let [[_ _ r g b :as p] (:point (written-entry [0 0 0.5 0.0 0.0]))]
        (is (not (t/blanked? p)))
        (is (<= (double r) 0.5))
        (is (= [0.0 0.0] [g b]))))
    (testing "a colour no entry is as dark as on every channel is blanked"
      (is (t/blanked? (:point (written-entry [0 0 0.02 0.02 0.02])))))))

(deftest format-1-never-brighter-test
  (doseq [seed (walk/seeds "ILDA_EXPORT_FUZZ" [1 2 3 4 5 6 7 8])]
    (let [rng (SplittableRandom. (long seed))
          points (vec (repeatedly 500 (fn [] [0.0 0.0 (.nextDouble rng) (.nextDouble rng) (.nextDouble rng)])))
          data (ilda/encode [points] {:format 1 :name "x"})
          back (first (decoded data))
          brighter (first (keep (fn [[[_ _ r g b :as p] [_ _ r' g' b']]]
                                  (when-not (and (<= r' r) (<= g' g) (<= b' b)) {:source p :written [r' g' b']}))
                                (map vector points back)))]
      (is (nil? brighter) (str "seed " seed ": a written colour brighter than its source on a channel: " (pr-str brighter))))))

(defn- random-frame [^SplittableRandom rng]
  (vec (repeatedly (inc (.nextInt rng 50))
                   (fn []
                     (let [c #(if (zero? (.nextInt rng 4)) 0.0 (+ (/ 1.0 255) (* (- 1.0 (/ 1.0 255)) (.nextDouble rng))))]
                       [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0) (c) (c) (c)])))))

(deftest round-trip-test
  (doseq [seed (walk/seeds "ILDA_EXPORT_FUZZ" [1 2 3 4])]
    (let [rng (SplittableRandom. (long seed))
          frames (vec (repeatedly (inc (.nextInt rng 20)) #(random-frame rng)))]
      (testing (str "seed " seed)
        (testing "format 5: x and y within 1/32768, colours within 1/255, dark stays dark"
          (let [data (ilda/encode frames {:format 5 :name "x"})
                back (decoded data)]
            (is (= (count frames) (count back)))
            (is (every? true?
                        (map (fn [f b]
                               (and (= (count f) (count b))
                                    (every? true?
                                            (map (fn [[x y r g bl :as p] [x' y' r' g' b' :as q]]
                                                   (and (<= (Math/abs (- (double x) (double x'))) (/ 1.0 32768))
                                                        (<= (Math/abs (- (double y) (double y'))) (/ 1.0 32768))
                                                        (every? #(<= (Math/abs (double %)) (/ 1.0 255))
                                                                [(- r r') (- g g') (- bl b')])
                                                        (= (t/blanked? p) (t/blanked? q))))
                                                 f b))))
                             frames back)))))
        (testing "format 1: the same points, each a written palette colour, dark stays dark"
          (let [data (ilda/encode frames {:format 1 :name "x"})
                back (decoded data)
                palette (set (map (fn [rgb] (mapv #(/ (double %) 255.0) rgb)) (written-palette)))]
            (is (= (map count frames) (map count back)))
            (is (every? (fn [[_ _ r g b :as q]] (or (t/blanked? q) (contains? palette [r g b]))) (apply concat back)))
            (is (every? true? (mapcat (fn [f b] (map (fn [p q] (or (not (t/blanked? p)) (t/blanked? q))) f b)) frames back)))))))))

(deftest limits-test
  (let [lit [0 0 1 1 1]]
    (is (= {:reason :format :message "ILDA format 4 isn't one export writes (5 and 1)."}
           (select-keys (refusal [[lit]] {:format 4 :name "x"}) [:reason :message])) "format 4 and 0 aren't written")
    (is (= :format (:reason (refusal [[lit]] {:format 2 :name "x"}))))
    (is (= :no-frames (:reason (refusal [] {:format 5 :name "x"}))) "IDTF §4.2.8: at least one frame")
    (is (= {:reason :empty-frame :frame 1} (select-keys (refusal [[lit] []] {:format 5 :name "x"}) [:reason :frame]))
        "IDTF §4.2.6: a section with no records ends the file")
    (is (= {:reason :not-finite :frame 0} (select-keys (refusal [[[##NaN 0 1 1 1] lit]] {:format 5 :name "x"}) [:reason :frame])))
    (is (= :not-finite (:reason (refusal [[[0 0 ##Inf 1 1]]] {:format 1 :name "x"}))))
    (is (= :not-finite (:reason (refusal [[[0 0 1 1]]] {:format 5 :name "x"}))) "four numbers aren't a point")
    (testing "IDTF §4.2.6: at most 65535 points a frame"
      (is (= 65535 (:records (first (headers (ilda/encode [(vec (repeat 65535 lit))] {:format 5 :name "x"}))))))
      (is (= {:reason :too-many-points :frame 0 :points 65536}
             (select-keys (refusal [(vec (repeat 65536 lit))] {:format 5 :name "x"}) [:reason :frame :points]))))
    (testing "IDTF §4.2.8: at most 65535 frames, refused with a sentence, never cut"
      (let [r (refusal (vec (repeat 65536 [lit])) {:format 5 :name "x"})]
        (is (= :too-many-frames (:reason r)))
        (is (= "65536 frames are more than an ILDA file holds (65535)." (:message r)))))
    (testing "coordinates and colours past their range are clamped"
      (let [data (ilda/encode [[[1.0 -1.5 2.0 -0.5 0.5]]] {:format 5 :name "x"})]
        (is (= [0x7F 0xFF 0x80 0x00 0x80 0x7F 0x00 0xFF] (ubytes data 32 40)) "0.5 blue is 127, rounded down")))))
