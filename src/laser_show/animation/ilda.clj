(ns laser-show.animation.ilda
  "ILDA files (.ild, IDTF rev 011), played as the :ilda preset: index checks
   a file once, decode-frame decodes a frame, frame-index picks the frame the
   clock shows (no player state), ilda-frame keeps decoded frames
   (ilda-store). encode, or file-start, frame-section and file-end, write one."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda-store :as store]
            [laser-show.animation.types :as t])
  (:import [java.io ByteArrayOutputStream]
           [java.nio ByteBuffer]))

(set! *warn-on-reflection* true)
(set! *unchecked-math* :warn-on-boxed)

;; IDTF §4: a section header
(def ^:private header-bytes 32)
(def ^:private format-at 7)
(def ^:private records-at 24)
(def ^:private projector-at 30)

;; IDTF §5.1: the size of a data record, by format code (format 3 was never approved, §3.2)
(def ^:private record-bytes {0 8 1 6 2 3 4 10 5 8})

(def ^:private appendix-a
  [[255 0 0] [255 16 0] [255 32 0] [255 48 0] [255 64 0] [255 80 0] [255 96 0] [255 112 0]
   [255 128 0] [255 144 0] [255 160 0] [255 176 0] [255 192 0] [255 208 0] [255 224 0] [255 240 0]
   [255 255 0] [224 255 0] [192 255 0] [160 255 0] [128 255 0] [96 255 0] [64 255 0] [32 255 0]
   [0 255 0] [0 255 36] [0 255 73] [0 255 109] [0 255 146] [0 255 182] [0 255 219] [0 255 255]
   [0 227 255] [0 198 255] [0 170 255] [0 142 255] [0 113 255] [0 85 255] [0 56 255] [0 28 255]
   [0 0 255] [32 0 255] [64 0 255] [96 0 255] [128 0 255] [160 0 255] [192 0 255] [224 0 255]
   [255 0 255] [255 32 255] [255 64 255] [255 96 255] [255 128 255] [255 160 255] [255 192 255] [255 224 255]
   [255 255 255] [255 224 224] [255 192 192] [255 160 160] [255 128 128] [255 96 96] [255 64 64] [255 32 32]])

(defn- unit ^double [^long byte-value]
  (/ (double byte-value) 255.0))

(def standard-palette
  "IDTF Appendix A's suggested palette, 64 colours, each [r g b] in 0..1:
   the palette of an indexed frame no format 2 section has set one for."
  (mapv (fn [[r g b]] [(unit r) (unit g) (unit b)]) appendix-a))

(def test-patterns
  "The ILDA test patterns the app ships (resources/ilda/): each {:id (its
   button's node id) :resource :name :label}."
  [{:id "ilda-test-12k" :resource "ilda/TEST_12K.ILD" :name "TEST_12K.ILD" :label "Test pattern 12K"}
   {:id "ilda-test-30k" :resource "ilda/TEST_30K.ILD" :name "TEST_30K.ILD" :label "Test pattern 30K"}])

(defn test-pattern
  "The test-patterns entry of resource, or nil when it isn't one."
  [resource]
  (some #(when (= resource (:resource %)) %) test-patterns))

(def default-fps
  "A clip's frame rate when none is set: the format has none of its own
   (IDTF §1.1)."
  30.0)

(def default-beats
  "Beats per loop when a clip's Timing is beats and none is set."
  4.0)

(def fps-range
  "The frame rates a clip can have, [lo hi]."
  [1.0 120.0])

(def beats-range
  "The beats per loop a clip can have, [lo hi]."
  [0.25 256.0])

(defn- u8 ^long [^ByteBuffer buf ^long at]
  (bit-and (long (.get buf (int at))) 0xFF))

(defn- u16 ^long [^ByteBuffer buf ^long at]
  (bit-and (long (.getShort buf (int at))) 0xFFFF))

(defn- ilda-magic? [^ByteBuffer buf ^long at]
  (and (== 0x49 (u8 buf at)) (== 0x4C (u8 buf (+ at 1)))
       (== 0x44 (u8 buf (+ at 2))) (== 0x41 (u8 buf (+ at 3)))))

(defn- refuse [reason section more]
  (throw (ex-info (str "not a whole ILDA file: " (name reason) " at section " section)
                  (merge {:reason reason :frame section} more))))

(defn- palette-section [^ByteBuffer buf ^long body ^long records]
  (let [colours (mapv (fn [^long k]
                        (let [p (+ body (* 3 k))]
                          [(unit (u8 buf p)) (unit (u8 buf (+ p 1))) (unit (u8 buf (+ p 2)))]))
                      (range records))]
    (into colours (drop (count colours)) standard-palette)))

(defn- indexed-frames [sections]
  (if (empty? sections)
    (refuse :no-frames 0 {})
    (let [projectors (set (map :projector sections))
          lowest (apply min projectors)
          kept (filterv #(= lowest (:projector %)) sections)]
      {:frames kept
       :points (transduce (map :records) + 0 kept)
       :skipped-projectors (disj projectors lowest)})))

(defn index
  "{:frames [{:offset :records :format :projector :palette} …] :points
   :skipped-projectors} of an .ild file's bytes, the lowest projector's frames;
   throws ex-info {:reason :frame} unless data is a whole ILDA file."
  [^bytes data]
  (let [buf (ByteBuffer/wrap data)
        n (alength data)]
    (loop [pos 0
           section 0
           palettes {}
           sections []]
      (cond
        (== pos n) (indexed-frames sections)
        (< (- n pos) (long header-bytes)) (refuse :truncated section {})
        (not (ilda-magic? buf pos)) (refuse :not-ilda section {})
        :else
        (let [fmt (u8 buf (+ pos (long format-at)))
              records (u16 buf (+ pos (long records-at)))
              projector (u8 buf (+ pos (long projector-at)))
              size (get record-bytes fmt)]
          (cond
            (nil? size) (refuse :format section {:format fmt})
            (zero? records) (indexed-frames sections)
            :else
            (let [body (+ pos (long header-bytes))
                  end (+ body (* records (long size)))]
              (cond
                (> end n) (refuse :truncated section {})
                (== fmt 2) (recur end (inc section) (assoc palettes projector (palette-section buf body records)) sections)
                :else (recur end (inc section) palettes
                             (conj sections {:offset body :records records :format fmt :projector projector
                                             :palette (get palettes projector standard-palette)}))))))))))

(defn- palette-point [palette ^double x ^double y ^long colour-index]
  (if-let [[r g b] (get palette colour-index)]
    (t/make-point x y (double r) (double g) (double b))
    (t/blanked-point x y)))

(defn decode-frame
  "The LaserFrame of an entry of (index data)'s :frames: x and y v / 32768,
   colours c / 255, a blanking bit or an index past the palette dark."
  [^bytes data {:keys [offset records format palette]}]
  (let [buf (ByteBuffer/wrap data)
        fmt (long format)
        offset (long offset)
        records (long records)
        step (long (get record-bytes fmt))
        status-at (if (or (== fmt 0) (== fmt 4)) 6 4)
        indexed? (< fmt 2)]
    (loop [k 0
           acc (transient [])]
      (if (== k records)
        (persistent! acc)
        (let [p (+ offset (* k step))
              x (/ (double (.getShort buf (int p))) 32768.0)
              y (/ (double (.getShort buf (int (+ p 2)))) 32768.0)
              status-byte (+ p status-at)]
          (recur (inc k)
                 (conj! acc
                        (cond
                          (bit-test (u8 buf status-byte) 6) (t/blanked-point x y)
                          indexed? (palette-point palette x y (u8 buf (+ status-byte 1)))
                          :else (t/make-point x y
                                              (unit (u8 buf (+ status-byte 3)))
                                              (unit (u8 buf (+ status-byte 2)))
                                              (unit (u8 buf (+ status-byte 1))))))))))))

;; IDTF §4.2.5: the company name, eight ASCII characters
(def ^:private company "LaserSho")

;; IDTF §4.2.4-4.2.5: a name field is eight bytes
(def ^:private name-bytes 8)

(def max-points
  "The most points an .ild frame holds: IDTF §4.2.6 and Figure 1, a
   section's records are 1 to 65535, and 0 ends the file."
  65535)

(def max-export-frames
  "The most frames encode writes: IDTF §4.2.8, total frames 1 to 65535."
  65535)

;; IDTF §5.2.4: the status code's bits
(def ^:private ^:const last-point-bit 0x80)
(def ^:private ^:const blanking-bit 0x40)

(def export-formats
  "The formats encode writes, the default first: 5, 2D true colour, and 1,
   2D indexed."
  [5 1])

(defn- too-many-frames
  [n]
  (when (> (long n) (long max-export-frames))
    (ex-info (str n " frames are more than an ILDA file holds (" max-export-frames ").")
             {:reason :too-many-frames :frames n})))

(defn- check-file [fmt n]
  (when-not (some #{fmt} export-formats)
    (throw (ex-info (str "ILDA format " fmt " isn't one export writes (5 and 1).") {:reason :format :format fmt})))
  (when (zero? (long n))
    (throw (ex-info "There are no frames to write." {:reason :no-frames})))
  (when-let [e (too-many-frames n)]
    (throw e)))

(defn- five-finite? [frame ^long k]
  (let [pt (frame/point frame k)]
    (and (vector? pt) (= 5 (count pt)) (every? #(some? (cue-timing/finite %)) pt))))

(defn- check-frame [i frame]
  (let [points (frame/n frame)]
    (cond
      (zero? points)
      (throw (ex-info (str "Frame " i " has no points: an ILDA frame has at least one.") {:reason :empty-frame :frame i}))

      (> points (long max-points))
      (throw (ex-info (str "Frame " i " has " points " points, more than an ILDA frame holds (" max-points ").")
                      {:reason :too-many-points :frame i :points points}))

      (not-every? #(five-finite? frame %) (range points))
      (throw (ex-info (str "Frame " i " has a point that isn't five finite numbers.") {:reason :not-finite :frame i})))))

(defn- name-field
  ^bytes [^String text]
  (let [ascii (filter #(<= 0x20 (int %) 0x7E) text)
        out (byte-array name-bytes)]
    (doseq [[i c] (map-indexed vector (take name-bytes ascii))]
      (aset out (int i) (unchecked-byte (int c))))
    out))

(defn- put-header!
  [^ByteBuffer buf fmt ^bytes title records number total]
  (doto buf
    (.put (.getBytes "ILDA" "US-ASCII"))
    (.put (byte-array 3))
    (.put (unchecked-byte (long fmt)))
    (.put title)
    (.put (.getBytes ^String company "US-ASCII"))
    (.putShort (unchecked-short (long records)))
    (.putShort (unchecked-short (long number)))
    (.putShort (unchecked-short (long total)))
    (.put (byte 0))
    (.put (byte 0))))

(defn- coord ^long [^double v]
  (Math/max -32768 (Math/min 32767 (Math/round (* v 32768.0)))))

(defn- colour-byte ^long [^double v]
  (long (* (t/clamp-unit v) 255.0)))

(def ^:private palette-levels [1.0 0.75 0.5 0.25])

(def ^:private export-palette
  (vec (for [level palette-levels
             [r g b] appendix-a]
         (mapv #(long (Math/floor (* (double level) (double %)))) [r g b]))))

(defn- no-brighter-index
  ^long [frame ^long i]
  (let [pr (t/clamp-unit (frame/r frame i))
        pg (t/clamp-unit (frame/g frame i))
        pb (t/clamp-unit (frame/b frame i))
        r (colour-byte pr)
        g (colour-byte pg)
        b (colour-byte pb)]
    (loop [k 0
           best -1
           best-d Long/MAX_VALUE]
      (if (== k (count export-palette))
        best
        (let [[er eg eb] (nth export-palette k)
              er (long er) eg (long eg) eb (long eb)]
          (if (and (<= (unit er) pr) (<= (unit eg) pg) (<= (unit eb) pb))
            (let [dr (- r er) dg (- g eg) db (- b eb)
                  d (+ (* dr dr) (* dg dg) (* db db))]
              (if (< d best-d)
                (recur (inc k) k d)
                (recur (inc k) best best-d)))
            (recur (inc k) best best-d)))))))

(defn- put-point!
  [^ByteBuffer buf ^long fmt frame ^long i]
  (let [r (colour-byte (frame/r frame i))
        g (colour-byte (frame/g frame i))
        b (colour-byte (frame/b frame i))
        last? (== i (dec (frame/n frame)))
        lit? (not (and (zero? r) (zero? g) (zero? b)))
        index (if (and lit? (== fmt 1)) (no-brighter-index frame i) -1)
        dark? (or (not lit?) (and (== fmt 1) (neg? index)))
        status (bit-or (if last? last-point-bit 0) (if dark? blanking-bit 0))]
    (.putShort buf (unchecked-short (coord (frame/x frame i))))
    (.putShort buf (unchecked-short (coord (frame/y frame i))))
    (.put buf (unchecked-byte status))
    (if (== fmt 1)
      (.put buf (unchecked-byte (if dark? 0 index)))
      (doto buf
        (.put (unchecked-byte b))
        (.put (unchecked-byte g))
        (.put (unchecked-byte r))))))

(defn file-start
  "The bytes an .ild file of n frames under opts (encode's) starts with:
   format 1's palette section, or none for format 5. Throws encode's
   :format, :no-frames and :too-many-frames refusals."
  ^bytes [{fmt :format cue-name :name} n]
  (check-file fmt n)
  (if (== 1 (long fmt))
    (let [buf (ByteBuffer/allocate (+ (long header-bytes) (* 3 (count export-palette))))]
      (put-header! buf 2 (name-field cue-name) (count export-palette) 0 0)
      (doseq [[r g b] export-palette]
        (doto buf
          (.put (unchecked-byte (long r)))
          (.put (unchecked-byte (long g)))
          (.put (unchecked-byte (long b)))))
      (.array buf))
    (byte-array 0)))

(defn frame-section
  "The section of frame, frame i (from 0) of an .ild file of n under opts
   (encode's): its header and its points. Throws encode's :empty-frame,
   :too-many-points and :not-finite refusals."
  ^bytes [{fmt :format cue-name :name} n i frame]
  (check-frame i frame)
  (let [fmt (long fmt)
        points (frame/n frame)
        buf (ByteBuffer/allocate (+ (long header-bytes) (* points (long (get record-bytes fmt)))))]
    (put-header! buf fmt (name-field cue-name) points i n)
    (dotimes [k points]
      (put-point! buf fmt frame k))
    (.array buf)))

(defn file-end
  "The end-of-file header of an .ild file of n frames under opts (encode's)."
  ^bytes [{fmt :format cue-name :name} n]
  (let [buf (ByteBuffer/allocate header-bytes)]
    (put-header! buf fmt (name-field cue-name) 0 0 n)
    (.array buf)))

(defn encode
  "frames as an .ild file's bytes, opts :format 5 (true colour) or 1 (indexed,
   never brighter than the frame); throws ex-info {:reason} before writing
   anything when frames can't be written as given. Pure."
  ^bytes [frames opts]
  (let [n (count frames)]
    (check-file (:format opts) n)
    (doseq [[i frame] (map-indexed vector frames)]
      (check-frame i frame))
    (let [out (ByteArrayOutputStream.)]
      (.writeBytes out (file-start opts n))
      (doseq [[i frame] (map-indexed vector frames)]
        (.writeBytes out (frame-section opts n i frame)))
      (.writeBytes out (file-end opts n))
      (.toByteArray out))))

(defn- fps-of ^double [params]
  (let [[lo hi] fps-range]
    (cue-timing/finite-in (:fps params) lo hi default-fps)))

(defn- beats-of ^double [params]
  (let [[lo hi] beats-range]
    (cue-timing/finite-in (:beats params) lo hi default-beats)))

(defn- step-at ^long [^long n params timing-ctx]
  (if (= :beats (:timing params))
    (long (Math/floor (* (/ (double (:effective-beats timing-ctx)) (beats-of params)) (double n))))
    (long (Math/floor (/ (* (double (:time-ms timing-ctx)) (fps-of params)) 1000.0)))))

(defn frame-index
  "The frame of n-frames timing-ctx shows under params' :timing and :playback
   (:loop, :once, :hold, :bounce): nil before a :once or :hold clip starts or
   after :once ends, the last after :hold ends. Bad :fps or :beats: the default."
  [n-frames params timing-ctx]
  (let [n (long n-frames)
        step (step-at n params timing-ctx)]
    (if (<= n 1)
      (case (:playback params)
        :once (when (zero? step) 0)
        :hold (when-not (neg? step) 0)
        0)
      (case (:playback params)
        :once (when (< -1 step n) step)
        :hold (when-not (neg? step) (min step (dec n)))
        :bounce (let [cycle (* 2 (dec n))
                      s (Math/floorMod step cycle)]
                  (if (< s n) s (- cycle s)))
        (Math/floorMod step n)))))

(defn play-beats
  "The beats one play of an animation of frames frames takes at bpm under
   params: frames / fps seconds under :timing :fps, and :beats under
   :timing :beats (frame-index reads both the same way)."
  ^double [frames params ^double bpm]
  (if (= :beats (:timing params))
    (beats-of params)
    (* (/ (double frames) (fps-of params)) (/ bpm 60.0))))

(defn frame
  "Frame i of the file with sha, decoded the first time and then the same
   vector each time (laser-show.animation.ilda-store), or [] when the store
   hasn't read the file."
  [sha i]
  (or (store/cached sha i)
      (if-let [{:keys [bytes index]} (store/entry sha)]
        (store/remember! sha i (decode-frame bytes (nth (:frames index) i)))
        [])))

(defn- as-file
  [x]
  (when (and (map? x) (string? (:sha x)))
    x))

(defn clip-file
  "The ILDA file item plays (as-file): an :ilda preset's :file param; nil
   for any other item, or one whose file isn't one."
  [item]
  (when (and (= :preset (:type item)) (= :ilda (:preset-id item)))
    (as-file (get-in item [:params :file]))))

(defn clip-params
  "The params a new clip of file starts with, over the preset's defaults."
  [file]
  {:file file})

(def max-frames
  "More frames than an ILDA file the app reads can hold (64 MiB, at 38
   bytes the smallest frame)."
  2000000.0)

(defn- file-frames
  [file]
  (when (some? (cue-timing/finite (:frames file)))
    (cue-timing/finite-in (:frames file) 1.0 max-frames 1.0)))

(defn ilda-frame
  "The :ilda preset's timed generator: the frame of the params' :file
   (as-file) that timing-ctx shows (frame-index), or [] when there's no
   file, the store hasn't read it, or a :once clip has ended."
  [params timing-ctx]
  (if-let [sha (:sha (as-file (:file params)))]
    (if-let [{:keys [index]} (store/entry sha)]
      (if-let [i (frame-index (count (:frames index)) params timing-ctx)]
        (frame sha i)
        [])
      [])
    []))

(defn clip-beats
  "The :ilda preset's clip length: the beats one play of params' file
   takes at bpm (play-beats), or nil when the file doesn't say how many
   frames it has."
  [params bpm]
  (when-let [n (file-frames (as-file (:file params)))]
    (play-beats n params bpm)))

(defn refusal-text
  "What the import says about a file index refused, from file-name and the
   ex-data index threw."
  [file-name {:keys [reason frame format]}]
  (case reason
    :not-ilda (if (zero? (long frame))
                (str file-name " isn't an ILDA file.")
                (str file-name " isn't a whole ILDA file: section " frame " doesn't start as ILDA sections do."))
    :format (str file-name " uses ILDA format " format ", which isn't one this app reads (0, 1, 2, 4 and 5).")
    :truncated (str file-name " isn't a whole ILDA file: it ends inside section " frame ".")
    :no-frames (str file-name " holds no frames.")
    (str file-name " couldn't be read as an ILDA file.")))

(defn file-text
  "An imported file as its clip's File control says it: \"GHOST.ild · 916
   frames\", its name alone when it doesn't say how many (file-frames), or
   \"No file\" when file isn't one (as-file)."
  [file]
  (if-let [f (as-file file)]
    (let [n (file-frames f)]
      (cond-> (str (:name f))
        (some? n) (str " · " (Math/round (double n)) (if (== 1.0 (double n)) " frame" " frames"))))
    "No file"))

(defn files-in
  "{sha file} of every ILDA file data names: the clip-file of each item
   anywhere in it (a state, a show, a project-files map, a chain)."
  [data]
  (into {}
        (keep (fn [x] (when-let [file (when (map? x) (clip-file x))] [(:sha file) file])))
        (tree-seq coll? seq data)))
