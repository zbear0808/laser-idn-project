(ns laser-show.rekordbox.xml
  "Reads a rekordbox XML export into the library shape with StAX, refusing
   any DOCTYPE. A track's key is \"x:\" + its decoded Location, :master-id
   \"xml:\" + its TrackID, :first-beat-ms from its TEMPO grid. A track
   without a Location is skipped; a bad value is nil."
  (:require [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.rekordbox.library :as library])
  (:import [java.io File FileInputStream InputStream]
           [java.net URLDecoder]
           [java.nio.charset StandardCharsets]
           [javax.xml.stream XMLInputFactory XMLStreamConstants
            XMLStreamException XMLStreamReader]))

(set! *warn-on-reflection* true)

(defn- blank->nil [s]
  (when-not (str/blank? s) s))

(defn- parse-num
  [s]
  (some-> (blank->nil s) str/trim (str/replace "," ".") parse-double cue-timing/finite))

(defn- parse-int [s]
  (some-> (parse-num s) library/->long))

(defn- seconds->ms [s]
  (Math/round (* 1000.0 (double s))))

(defn location->path
  "The file path of a TRACK Location URL, percent-decoded as UTF-8
   (\"file://localhost/Users/dj/A%20b.mp3\" → \"/Users/dj/A b.mp3\"); \"+\"
   stays. nil for a blank Location."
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

(def ^:private max-beats-per-bar 64)

(defn- beats-per-bar
  [metro]
  (let [n (some-> metro (str/split #"/") first parse-int)]
    (if (and n (<= 1 n max-beats-per-bar)) n 4)))

(defn first-downbeat-ms
  "Track ms of the first beat with beat-in-bar 1 from TEMPO sections
   [{:inizio :bpm :metro :battito}]: the next downbeat after the first
   section's start, unless the next section starts first. nil with none."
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

(defn- input-factory ^XMLInputFactory []
  (doto (XMLInputFactory/newInstance)
    (.setProperty XMLInputFactory/SUPPORT_DTD false)
    (.setProperty XMLInputFactory/IS_SUPPORTING_EXTERNAL_ENTITIES false)))

(defn- attributes [^XMLStreamReader r]
  (into {}
        (map (fn [i] [(.getAttributeLocalName r (int i)) (.getAttributeValue r (int i))]))
        (range (.getAttributeCount r))))

(defn- push-to-top
  [nodes k x]
  (update-in nodes [(dec (count nodes)) k] conj x))

(defn- parse-events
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
      :file-size (some-> (parse-num (attrs "Size")) cue-timing/positive library/->long)
      :first-beat-ms (first-downbeat-ms tempos)
      :anlz nil}]))

(defn- playlist-tree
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
