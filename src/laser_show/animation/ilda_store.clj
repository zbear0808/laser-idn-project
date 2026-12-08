(ns laser-show.animation.ilda-store
  "The ILDA files this session has read, imported or opened in a show, by
   the SHA-256 of their bytes (hex): each file's name, bytes, index
   (laser-show.animation.ilda/index) and the frames decoded so far. A
   document names a file by its hash only, and nothing but decoded frames
   ever leaves the store, so undo, redo and paste always find the bytes they
   name. Effects put files in (the import's read, a show's open, I/O on
   their side); the render reads them, on the show clock's thread.

   Decoded frames are kept per file, each frame in its slot, so a playing
   clip decodes a frame once and then reads the same vector every tick.
   Together they stay under decoded-point-budget points: a decode that would
   pass it first clears every other file's frames."
  (:import [java.security MessageDigest]
           [java.util HexFormat]
           [java.util.concurrent.atomic AtomicLong AtomicReferenceArray]))

(set! *warn-on-reflection* true)

(def decoded-point-budget
  "The most decoded points the store keeps, over every file: about 160 MB
   at the 160 B a point a decoded frame of ILDA's sample GHOST.ild took
   (Apple M1, JDK 25, 2026-12-08)."
  1000000)

(defonce ^:private files (atom {}))

(defn sha-256
  "The SHA-256 of data as lowercase hex: the name a file has in the store,
   in a show's :file param and in its zip."
  [^bytes data]
  (.formatHex (HexFormat/of) (.digest (MessageDigest/getInstance "SHA-256") data)))

(defn put!
  "Keep a file's bytes and its index under sha. A sha the store already has
   keeps what it has: the same hash is the same bytes."
  [sha file-name ^bytes data index]
  (swap! files (fn [m]
                 (if (contains? m sha)
                   m
                   (assoc m sha {:name file-name
                                 :bytes data
                                 :index index
                                 :decoded (AtomicReferenceArray. (count (:frames index)))
                                 :decoded-points (AtomicLong. 0)}))))
  nil)

(defn entry
  "{:name :bytes :index} of the file with sha, or nil when the store hasn't
   read it."
  [sha]
  (some-> (get @files sha) (select-keys [:name :bytes :index])))

(defn bytes-of
  "{sha bytes} for each of shas the store has."
  [shas]
  (let [m @files]
    (into {} (keep (fn [sha] (when-let [f (get m sha)] [sha (:bytes f)]))) shas)))

(defn cached
  "Frame i of the file with sha as decoded before, or nil."
  [sha i]
  (when-let [^AtomicReferenceArray decoded (:decoded (get @files sha))]
    (.get decoded (int i))))

(defn- decoded-total ^long [m]
  (reduce (fn [^long acc f] (+ acc (.get ^AtomicLong (:decoded-points f)))) 0 (vals m)))

(defn- clear-others! [m sha]
  (doseq [[k f] m
          :when (not= k sha)
          :let [^AtomicReferenceArray decoded (:decoded f)]]
    (dotimes [i (.length decoded)]
      (.set decoded i nil))
    (.set ^AtomicLong (:decoded-points f) 0)))

(defn remember!
  "Keep frame (frame i of the file with sha, as decoded) and return the
   frame the store keeps: frame, or the one a decode that raced it kept
   first. When keeping it would pass decoded-point-budget, every other
   file's frames are cleared first. A sha the store hasn't read keeps
   nothing and returns frame."
  [sha i frame]
  (let [m @files]
    (if-let [{:keys [^AtomicReferenceArray decoded ^AtomicLong decoded-points]} (get m sha)]
      (let [n (count frame)]
        (when (> (+ (decoded-total m) n) (long decoded-point-budget))
          (clear-others! m sha))
        (if (.compareAndSet decoded (int i) nil frame)
          (do (.addAndGet decoded-points n)
              frame)
          (or (.get decoded (int i)) frame)))
      frame)))
