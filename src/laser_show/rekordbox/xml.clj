(ns laser-show.rekordbox.xml
  "Reads a rekordbox XML export (File → Export Collection in xml format)
   into the library shape every rekordbox reader returns (see
   laser-show.rekordbox.library):

     {:source {:kind :xml :path \"…\" :formats #{:xml}}
      :tracks {\"x:/Users/dj/Music/Strobe.mp3\" {:title … :first-beat-ms 120.0 …}}
      :playlists [{:id 1 :name \"Gigs\" :folder? true :children […]} …]
      :histories []}

   Spec: https://cdn.rekordbox.com/files/20200410160904/xml_format_list.pdf
   and https://pyrekordbox.readthedocs.io/en/latest/formats/xml.html.

   - A track's key is \"x:\" plus its decoded Location: the laptop path,
     e.g. \"x:/Users/dj/Music/Strobe.mp3\" or \"x:C:/Music/Strobe.mp3\".
     XML has no USB path, ISRC, signature or analysis files: those are nil.
   - :master-id is \"xml:\" plus the TrackID (the desktop library's ID).
   - :first-beat-ms comes from the TEMPO beat grid (first-downbeat-ms).
   - Playlist ids are numbered in document order; XML has none of its own.
   - A track without a Location is skipped, and a value that doesn't parse
     is nil: one bad track never fails the read.

   Read with StAX, so a 20 000-track collection isn't held as a DOM. A
   DOCTYPE is refused outright: rekordbox never writes one, and refusing it
   rules out external entities and entity expansion."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing])
  (:import [java.io File FileInputStream InputStream]
           [java.net URLDecoder]
           [java.nio.charset StandardCharsets]
           [javax.xml.stream XMLInputFactory XMLStreamConstants
            XMLStreamException XMLStreamReader]))

(set! *warn-on-reflection* true)


(defn- blank->nil [s]
  (when-not (str/blank? s) s))

(defn- parse-num
  "A number attribute as a finite double, or nil (\"NaN\" and \"Infinity\"
   parse, so they are refused here). Accepts a decimal comma."
  [s]
  (some-> (blank->nil s) str/trim (str/replace "," ".") parse-double cue-timing/finite))

(defn- ->long
  "d (a double) as a long, its fraction dropped, or nil past the long
   range, where (long d) throws."
  [d]
  (when (<= (double Long/MIN_VALUE) (double d) (double Long/MAX_VALUE))
    (long d)))

(defn- parse-int [s]
  (some-> (parse-num s) ->long))

(defn- seconds->ms [s]
  (Math/round (* 1000.0 (double s))))


;; ---------------------------------------------------------------------------
;; Location

(defn location->path
  "The file path of a TRACK Location URL, percent-decoded as UTF-8:
   \"file://localhost/Users/dj/A%20b.mp3\" → \"/Users/dj/A b.mp3\",
   \"file://localhost/C:/Music/x.mp3\" → \"C:/Music/x.mp3\". A literal \"+\"
   stays a plus. nil for a blank Location."
  [location]
  (when-let [loc (blank->nil location)]
    (let [raw (str/replace-first loc #"^file://(localhost)?" "")
          decoded (try
                    (URLDecoder/decode (str/replace raw "+" "%2B") StandardCharsets/UTF_8)
                    (catch IllegalArgumentException _ raw))]
      (if (re-find #"^/[A-Za-z]:/" decoded)
        (subs decoded 1)
        decoded))))

(defn- track-key [path]
  (str "x:" path))


;; ---------------------------------------------------------------------------
;; Beat grid

(defn- beats-per-bar
  "The numerator of a Metro like \"4/4\"; 4 when missing or odd."
  [metro]
  (let [n (some-> metro (str/split #"/") first parse-int)]
    (if (and n (pos? n)) n 4)))

(defn first-downbeat-ms
  "Track time in ms of the first beat with beat-in-bar 1, from a track's
   TEMPO sections [{:inizio s :bpm :metro \"4/4\" :battito 1..n}].

   A section starts on a beat: Inizio is its time and Battito its place in
   the bar. With Battito b in an n-beat bar, the next downbeat is
   (mod (- (inc n) b) n) beats later at the section's Bpm (4/4: b 2 → 3
   beats, 3 → 2, 4 → 1). If the next section starts first, that section
   decides. nil when there are no sections."
  [tempos]
  (let [sections (->> tempos (filter :inizio) (sort-by :inizio) vec)]
    (some (fn [[{:keys [inizio bpm metro battito]} next-section]]
            (let [n (beats-per-bar metro)
                  b (if (and battito (<= 1 battito n)) battito 1)
                  ahead (mod (- (inc n) b) n)
                  ms (+ (* 1000.0 inizio)
                        (if (cue-timing/positive bpm) (* ahead (/ 60000.0 bpm)) 0.0))]
              (when (or (nil? next-section) (< ms (* 1000.0 (:inizio next-section))))
                (/ (Math/round (* ms 1000.0)) 1000.0))))
          (map vector sections (concat (rest sections) [nil])))))

(defn- tempo [attrs]
  {:inizio (parse-num (attrs "Inizio"))
   :bpm (parse-num (attrs "Bpm"))
   :metro (attrs "Metro")
   :battito (parse-int (attrs "Battito"))})


;; ---------------------------------------------------------------------------
;; Parsing

(defn- input-factory ^XMLInputFactory []
  (doto (XMLInputFactory/newInstance)
    (.setProperty XMLInputFactory/SUPPORT_DTD false)
    (.setProperty XMLInputFactory/IS_SUPPORTING_EXTERNAL_ENTITIES false)))

(defn- attributes [^XMLStreamReader r]
  (into {}
        (map (fn [i] [(.getAttributeLocalName r (int i)) (.getAttributeValue r (int i))]))
        (range (.getAttributeCount r))))

(defn- push-to-top
  "Conj x onto key k of the innermost open NODE."
  [nodes k x]
  (update-in nodes [(dec (count nodes)) k] conj x))

(defn- parse-events
  "Walks the document once. Returns {:tracks [{:attrs :tempos}] :roots [node]},
   a node being {:attrs :keys [Key …] :children [node …]}."
  [^XMLStreamReader r]
  (loop [stack [] acc {:tracks [] :roots []} track nil nodes []]
    (if-not (.hasNext r)
      acc
      (let [ev (.next r)]
        (cond
          (= ev XMLStreamConstants/DTD)
          (throw (ex-info "This file has a DOCTYPE, which rekordbox XML never has. It wasn't read."
                          {:reason :doctype}))

          (= ev XMLStreamConstants/START_ELEMENT)
          (let [el (.getLocalName r)
                parent (peek stack)
                stack' (conj stack el)]
            (cond
              (and (empty? stack) (not= el "DJ_PLAYLISTS"))
              (throw (ex-info "Not a rekordbox XML file (it doesn't start with DJ_PLAYLISTS)."
                              {:reason :not-rekordbox :root el}))

              (and (= el "TRACK") (= parent "COLLECTION"))
              (recur stack' acc {:attrs (attributes r) :tempos []} nodes)

              (and (= el "TEMPO") track (= parent "TRACK"))
              (recur stack' acc (update track :tempos conj (tempo (attributes r))) nodes)

              (and (= el "NODE") (#{"PLAYLISTS" "NODE"} parent))
              (recur stack' acc track (conj nodes {:attrs (attributes r) :keys [] :children []}))

              (and (= el "TRACK") (= parent "NODE") (seq nodes))
              (recur stack' acc track (push-to-top nodes :keys (get (attributes r) "Key")))

              :else (recur stack' acc track nodes)))

          (= ev XMLStreamConstants/END_ELEMENT)
          (let [el (.getLocalName r)
                stack' (pop stack)
                parent (peek stack')]
            (cond
              (and (= el "TRACK") (= parent "COLLECTION") track)
              (recur stack' (update acc :tracks conj track) nil nodes)

              (and (= el "NODE") (seq nodes))
              (let [node (peek nodes)
                    nodes' (pop nodes)]
                (if (seq nodes')
                  (recur stack' acc track (push-to-top nodes' :children node))
                  (recur stack' (update acc :roots conj node) track nodes')))

              :else (recur stack' acc track nodes)))

          :else (recur stack acc track nodes))))))

(defn- library-track
  "[key track] for a COLLECTION TRACK, or nil when it has no Location."
  [{:keys [attrs tempos]}]
  (when-let [path (location->path (attrs "Location"))]
    [(track-key path)
     {:title (blank->nil (attrs "Name"))
      :artist (blank->nil (attrs "Artist"))
      :album (blank->nil (attrs "Album"))
      :genre (blank->nil (attrs "Genre"))
      :key (blank->nil (attrs "Tonality"))
      :bpm (cue-timing/positive (parse-num (attrs "AverageBpm")))
      :duration-ms (some-> (parse-num (attrs "TotalTime")) cue-timing/positive seconds->ms)
      :isrc nil
      :master-id (some->> (blank->nil (attrs "TrackID")) (str "xml:"))
      :usb-path nil
      :location path
      :file-size (some-> (parse-num (attrs "Size")) cue-timing/positive ->long)
      :first-beat-ms (first-downbeat-ms tempos)
      :anlz nil}]))

(defn- playlist-tree
  "The PLAYLISTS NODE tree below ROOT, with ids in document order and each
   TRACK Key resolved to a track key. Keys that match no track are dropped."
  [roots tracks id->key]
  (let [next-id (volatile! 0)
        resolve-key (fn [key-type k]
                      (if (= key-type "1")
                        (let [tk (some-> (location->path k) track-key)]
                          (when (contains? tracks tk) tk))
                        (id->key k)))
        node->entry (fn node->entry [{:keys [attrs keys children]}]
                      (let [id (vswap! next-id inc)
                            entry {:id id :name (attrs "Name")}]
                        (if (= (attrs "Type") "0")
                          (assoc entry :folder? true :children (mapv node->entry children))
                          (assoc entry :folder? false
                                 :tracks (into [] (keep #(resolve-key (attrs "KeyType") %)) keys)))))]
    (into [] (comp (mapcat :children) (map node->entry)) roots)))

(defn- read-stream [^InputStream in]
  (let [r (.createXMLStreamReader (input-factory) in)]
    (try
      (let [{:keys [tracks roots]} (parse-events r)
            entries (keep library-track tracks)
            lib-tracks (into {} entries)
            id->key (into {}
                          (keep (fn [{:keys [attrs]}]
                                  (when-let [path (location->path (attrs "Location"))]
                                    [(attrs "TrackID") (track-key path)])))
                          tracks)]
        {:tracks lib-tracks
         :playlists (playlist-tree roots lib-tracks id->key)
         :histories []})
      (finally (.close r)))))

(defn read-xml
  "Reads a rekordbox XML file into the library shape (see the ns doc).
   Throws ex-info with a sentence for the user when the file can't be read
   or isn't rekordbox XML."
  [file]
  (let [f (File. (str file))]
    (try
      (with-open [in (FileInputStream. f)]
        (assoc (read-stream in)
               :source {:kind :xml :path (.getPath f) :formats #{:xml}}))
      (catch clojure.lang.ExceptionInfo e
        (throw (ex-info (ex-message e) (assoc (ex-data e) :path (.getPath f)) e)))
      (catch XMLStreamException e
        (throw (ex-info (str "Couldn't read the rekordbox XML: " (ex-message e))
                        {:reason :parse :path (.getPath f)} e)))
      (catch java.io.FileNotFoundException e
        (throw (ex-info (str "Couldn't open " (.getPath f) ".")
                        {:reason :not-found :path (.getPath f)} e))))))
