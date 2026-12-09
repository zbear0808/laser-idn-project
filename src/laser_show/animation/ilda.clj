(ns laser-show.animation.ilda
  "ILDA Image Data Transfer Format files (.ild, IDTF revision 011,
   docs/ILDA_IDTF14_rev011.md), played as the :ilda preset. One file holds
   a whole animation: its frames, in order.

   - index checks a file's bytes once and finds its frames;
   - decode-frame makes one frame's LaserFrame;
   - frame-index picks the frame a timing context shows, from the clock
     alone, so a restart, a seek or a replay needs no player state;
   - ilda-frame, the preset's timed generator, returns that frame, decoded
     once and then kept (laser-show.animation.ilda-store).

   Pure, but for that store."
  (:require [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.ilda-store :as store]
            [laser-show.animation.types :as t])
  (:import [java.nio ByteBuffer]))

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
  "The ILDA test patterns the app ships (resources/ilda/, ILDA's own, made
   for scanners at 12,000 and 30,000 points a second): each {:id (its
   button's node id) :resource (its classpath name) :name (its file's
   name) :label (its button's text)}."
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
  [0.25 64.0])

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
  "data, an .ild file's bytes, checked and indexed once, so any frame can be
   decoded later on its own: {:frames [{:offset :records :format :projector
   :palette} …] :points n :skipped-projectors #{…}}.

   - The frames are the point sections read, in order, whatever a header's
     total-frames field says.
   - Only the frames of the file's lowest projector number are kept; the
     other numbers are :skipped-projectors.
   - Each frame has the palette in force for its projector when its
     section starts (IDTF §3.4): standard-palette, until a format 2 section
     replaces it. A palette section shorter than 64 colours keeps the
     standard palette's colours past its end.
   - A header with no records ends the file (§3.1); data that ends right
     after a section keeps the sections read.

   Throws ex-info {:reason :frame} (:frame the section's number from 0) when
   data isn't a whole ILDA file: :not-ilda (a section not starting
   \"ILDA\"), :format (a format code other than 0, 1, 2, 4 or 5, and
   :format), :truncated (a section that runs past the end) or :no-frames.
   So a file is taken whole or not at all."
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
  "The LaserFrame of frame, an entry of (index data)'s :frames. x and y are
   the records' v / 32768 (+x right, +y up, IDTF §5.2.1-5.2.2), z is
   dropped, and colours are c / 255, true colour in the file's blue, green,
   red order (§5.1.4-5.1.5). A record whose status has its blanking bit set
   is a blanked point whatever its colour (§5.2.4), and an indexed colour
   past its palette's end is dark."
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
  "The frame of an animation of n-frames frames that timing-ctx shows, under
   the clip's params:
   - :timing :fps (and anything but :beats) steps at :fps frames a second
     of the context's :time-ms; :timing :beats steps through every frame
     once each :beats beats of its :effective-beats;
   - :playback :once plays the frames once and then gives nil (nothing is
     drawn), :bounce plays them forwards and back, and :loop (and anything
     else) from the first again.
   :fps and :beats are read as a file may have them: a bad one is
   default-fps or default-beats, and they're clamped to fps-range and
   beats-range."
  [n-frames params timing-ctx]
  (let [n (long n-frames)
        step (step-at n params timing-ctx)]
    (if (<= n 1)
      (when (or (not= :once (:playback params)) (zero? step)) 0)
      (case (:playback params)
        :once (when (< -1 step n) step)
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

(defn as-file
  "x when it names an ILDA file, a map {:sha :name :frames} with a string
   :sha (the file's SHA-256, its name in the store); else nil. A clip's
   :file param is read only through it."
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

(defn file-frames
  "How many frames file says it has, clamped to 1..max-frames, or nil when
   that isn't a finite number (a file's :frames is only what its import
   counted: playing reads the store's index)."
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
