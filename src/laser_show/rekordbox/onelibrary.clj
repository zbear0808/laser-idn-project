(ns laser-show.rekordbox.onelibrary
  "Reads a USB stick's OneLibrary database (PIONEER/rekordbox/exportLibrary.db,
   formerly Device Library Plus) into the library shape every rekordbox
   reader returns (see laser-show.rekordbox.library):

     {:source {:kind :usb :path \"/Volumes/DJ\" :formats #{:onelibrary}}
      :tracks {\"t:/Contents/deadmau5/Strobe.mp3\" {:title … :master-id \"123:101\" …}}
      :playlists [{:id 3 :name \"Gigs\" :folder? true :children […]} …]
      :histories [{:id 1 :name \"HISTORY 001\" :tracks […]}]}

   The database is SQLCipher 4 with default parameters and one published
   key, the same on every device (plans/2026-11-25-rekordbox-cdj-sync/01@639000ae §4).
   It is opened through the SQLCipher support in io.github.willena/sqlite-jdbc,
   which beat-link already brings.

   **The stick is never opened.** The db and its -wal and -shm are copied to
   a temp folder, which is opened read-only and deleted afterwards. Opening
   a WAL database writes its -shm (and a checkpoint would rewrite the db),
   so opening the stick in place could change it.

   Tables read (names from pyrekordbox's OneLibrary docs and models,
   onelibrary-connect's schema.ts and fourfour's PIONEER.md §9): content,
   artist, album, genre, key, playlist, playlist_content, history,
   history_content. A missing table or column reads as nil, so an older or
   newer schema still gives what it has.

   - A track's key is \"t:\" plus content.path, the path on the stick
     (\"/Contents/…\"). A row without a path is skipped: no player can load it.
   - :master-id is \"masterDbId:masterContentId\", the track in the DJ's
     desktop library.
   - :first-beat-ms is nil: the beat grid is in the ANLZ files under :anlz,
     read elsewhere.
   - BPM 0 (not analysed) reads as nil. A value that doesn't parse is nil:
     one bad row never fails the read."
  (:require [clojure.string :as str]
            [clojure.tools.logging :as log])
  (:import [java.io File]
           [java.nio.file CopyOption Files Path StandardCopyOption]
           [java.nio.file.attribute FileAttribute]
           [java.sql Connection ResultSet ResultSetMetaData SQLException]
           [java.util Comparator]
           [org.sqlite.mc SQLiteMCSqlCipherConfig]))

(set! *warn-on-reflection* true)


(def published-key
  "The SQLCipher key of every exportLibrary.db (pyrekordbox deobfuscates it
   from rekordbox; fourfour's PIONEER.md §9 lists it)."
  "r8gddnr4k847830ar6cqzbkk0el6qytmb3trbbx805jm74vez64i5o8fnrqryqls")

(def db-path
  "Where the database is, relative to the stick's root."
  "PIONEER/rekordbox/exportLibrary.db")


;; ---------------------------------------------------------------------------
;; Values

(defn- ->str [x]
  (cond
    (string? x) (when-not (str/blank? x) x)
    (number? x) (str x)
    :else nil))

(defn- ->long [x]
  (cond
    (integer? x) (long x)
    (number? x) (long x)
    (string? x) (some-> (str/trim x) parse-long)
    :else nil))

(defn- positive [x]
  (when (and x (pos? x)) x))

(defn- length->ms
  "content.length in ms. **Its unit is uncertain:** fourfour's writer (whose
   sticks load on CDJ-3000s) and onelibrary-connect store whole seconds, as
   export.pdb and master.db do; pyrekordbox's model says milliseconds. No
   real stick has been checked yet (R0 k2).

   So the unit is picked per row: with fileSize and bitrate (kbps), the one
   that lands nearer size × 8 / bitrate seconds wins (the two readings are
   1000× apart, so even a VBR or lossless estimate decides). Without them
   it is seconds, unless that would be over a day."
  [length file-size bitrate]
  (when-let [length (positive length)]
    (let [as-seconds (* 1000 length)
          estimate-s (when (and (positive file-size) (positive bitrate))
                       (/ (* 8.0 file-size) (* 1000.0 bitrate)))
          distance (fn [seconds] (Math/abs (Math/log (/ (double seconds) (double estimate-s)))))]
      (cond
        estimate-s (if (<= (distance length) (distance (/ length 1000.0))) as-seconds length)
        (> length 86400) length
        :else as-seconds))))

(defn- anlz-paths
  "{:dat :ext} from content.analysisDataFilePath, with or without extension."
  [p]
  (when-let [p (->str p)]
    (let [base (str/replace p #"(?i)\.(DAT|EXT|2EX)$" "")]
      {:dat (str base ".DAT") :ext (str base ".EXT")})))


;; ---------------------------------------------------------------------------
;; JDBC

(defn- open-connection ^Connection [^File file]
  (let [config (.build (.withKey (SQLiteMCSqlCipherConfig/getV4Defaults) ^String published-key))]
    (.setReadOnly config true)
    (.createConnection config (str "jdbc:sqlite:" (.getAbsolutePath file)))))

(defn- rows
  "Every row of sql as a map from column label to value."
  [^Connection conn sql]
  (with-open [st (.createStatement conn)
              ^ResultSet rs (.executeQuery st sql)]
    (let [^ResultSetMetaData md (.getMetaData rs)
          labels (mapv #(.getColumnLabel md (int %)) (range 1 (inc (.getColumnCount md))))]
      (loop [acc (transient [])]
        (if (.next rs)
          (recur (conj! acc (into {} (map-indexed (fn [i l] [l (.getObject rs (int (inc i)))])) labels)))
          (persistent! acc))))))

(defn- table-columns
  "The columns a table has, or #{} if it doesn't exist."
  [conn table]
  (into #{} (map #(get % "name")) (rows conn (str "PRAGMA table_info(\"" table "\")"))))

(defn- select-existing
  "Rows of table with the wanted columns it has; [] when it doesn't exist."
  [conn table wanted]
  (let [present (table-columns conn table)
        cols (filter present wanted)]
    (if (seq cols)
      (rows conn (str "SELECT " (str/join ", " (map #(str "\"" % "\"") cols))
                      " FROM \"" table "\""))
      [])))

(defn- names-by-id [conn table id-col]
  (into {}
        (keep (fn [row] (when-let [id (->long (row id-col))] [id (->str (row "name"))])))
        (select-existing conn table [id-col "name"])))

(defn- not-decryptable? [^SQLException e]
  (or (= 26 (.getErrorCode e))
      (some-> (ex-message e) str/lower-case (str/includes? "not a database"))))


;; ---------------------------------------------------------------------------
;; Tracks, playlists, histories

(def ^:private content-columns
  ["content_id" "title" "artist_id_artist" "album_id" "genre_id" "key_id" "bpmx100"
   "length" "isrc" "masterDbId" "masterContentId" "path" "fileSize" "bitrate"
   "analysisDataFilePath"])

(defn- content->track
  "[content-id key track], or nil for a row without a path."
  [row {:keys [artists albums genres musical-keys]}]
  (when-let [path (->str (row "path"))]
    (let [file-size (->long (row "fileSize"))
          db-id (->long (row "masterDbId"))
          content-id (->long (row "masterContentId"))]
      [(->long (row "content_id"))
       (str "t:" path)
       {:title (->str (row "title"))
        :artist (artists (->long (row "artist_id_artist")))
        :album (albums (->long (row "album_id")))
        :genre (genres (->long (row "genre_id")))
        :key (musical-keys (->long (row "key_id")))
        :bpm (some-> (->long (row "bpmx100")) positive (/ 100.0))
        :duration-ms (length->ms (->long (row "length")) file-size (->long (row "bitrate")))
        :isrc (->str (row "isrc"))
        :master-id (when (and db-id (positive content-id)) (str db-id ":" content-id))
        :usb-path path
        :file-size file-size
        :first-beat-ms nil
        :anlz (anlz-paths (row "analysisDataFilePath"))}])))

(defn- read-tracks
  "{:tracks {key track} :key-of {content-id key}}."
  [conn]
  (let [lookups {:artists (names-by-id conn "artist" "artist_id")
                 :albums (names-by-id conn "album" "album_id")
                 :genres (names-by-id conn "genre" "genre_id")
                 :musical-keys (names-by-id conn "key" "key_id")}
        entries (keep (fn [row]
                        (try
                          (content->track row lookups)
                          (catch Exception e
                            (log/warn e "Skipping OneLibrary content row" (get row "content_id"))
                            nil)))
                      (select-existing conn "content" content-columns))]
    {:tracks (into {} (map (fn [[_ k t]] [k t])) entries)
     :key-of (into {} (keep (fn [[id k _]] (when id [id k]))) entries)}))

(defn- track-lists
  "{list-id [track-key …]} from a *_content table, in sequenceNo order.
   Entries whose track wasn't read are dropped."
  [conn table id-col key-of]
  (->> (select-existing conn table [id-col "content_id" "sequenceNo"])
       (group-by #(->long (% id-col)))
       (into {} (map (fn [[id entries]]
                       [id (into [] (comp (map #(key-of (->long (% "content_id")))) (remove nil?))
                                 (sort-by #(or (->long (% "sequenceNo")) 0) entries))])))))

(defn- folder? [row]
  (= 1 (->long (row "attribute"))))

(defn- read-playlists
  "The playlist tree. Roots are rows whose parent is 0, NULL or not a
   playlist; attribute 1 is a folder."
  [conn key-of]
  (let [playlist-rows (select-existing conn "playlist"
                                       ["playlist_id" "sequenceNo" "name" "attribute" "playlist_id_parent"])
        ids (into #{} (keep #(->long (% "playlist_id"))) playlist-rows)
        by-parent (group-by (fn [row]
                              (let [p (->long (row "playlist_id_parent"))]
                                (if (contains? ids p) p ::root)))
                            playlist-rows)
        tracks-of (track-lists conn "playlist_content" "playlist_id" key-of)
        children (fn children [parent seen]
                   (into []
                         (keep (fn [row]
                                 (let [id (->long (row "playlist_id"))]
                                   (when (and id (not (seen id)))
                                     (if (folder? row)
                                       {:id id :name (->str (row "name")) :folder? true
                                        :children (children id (conj seen id))}
                                       {:id id :name (->str (row "name")) :folder? false
                                        :tracks (tracks-of id [])})))))
                         (sort-by #(or (->long (% "sequenceNo")) 0) (get by-parent parent))))]
    (children ::root #{})))

(defn- read-histories
  "History playlists, flat, in sequenceNo order. Folders are left out."
  [conn key-of]
  (let [tracks-of (track-lists conn "history_content" "history_id" key-of)]
    (into []
          (keep (fn [row]
                  (when-let [id (->long (row "history_id"))]
                    (when-not (folder? row)
                      {:id id :name (->str (row "name")) :tracks (tracks-of id [])}))))
          (sort-by #(or (->long (% "sequenceNo")) 0)
                   (select-existing conn "history" ["history_id" "sequenceNo" "name" "attribute"])))))

(defn- read-library [conn]
  (let [{:keys [tracks key-of]} (read-tracks conn)]
    {:tracks tracks
     :playlists (read-playlists conn key-of)
     :histories (read-histories conn key-of)}))


;; ---------------------------------------------------------------------------
;; The copy

(defn- copy-library!
  "Copies the db and its -wal and -shm (when present) into dir. Returns the
   copied db."
  ^File [^File db ^Path dir]
  (doseq [suffix ["" "-wal" "-shm"]
          :let [src (File. (str (.getPath db) suffix))]
          :when (.isFile src)]
    (Files/copy (.toPath src) (.resolve dir (str (.getName db) suffix))
                ^"[Ljava.nio.file.CopyOption;" (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING])))
  (.toFile (.resolve dir (.getName db))))

(defn- delete-tree! [^Path dir]
  (try
    (with-open [paths (Files/walk dir (make-array java.nio.file.FileVisitOption 0))]
      (doseq [^Path p (-> paths (.sorted (Comparator/reverseOrder)) .iterator iterator-seq)]
        (Files/deleteIfExists p)))
    (catch Exception e
      (log/warn e "Couldn't delete the OneLibrary temp copy" (str dir)))))

(defn read-onelibrary
  "Reads the OneLibrary database of the stick mounted at usb-root into the
   library shape (see the ns doc). Throws ex-info with a sentence for the
   user and a :reason (:not-found, :not-decryptable or :sql) when it can't."
  [usb-root]
  (let [root (File. (str usb-root))
        db (File. root ^String db-path)]
    (when-not (.isFile db)
      (throw (ex-info (str "There is no OneLibrary database (" db-path ") on " (.getPath root) ".")
                      {:reason :not-found :path (.getPath db)})))
    (let [dir (Files/createTempDirectory "rekordbox-onelibrary" (make-array FileAttribute 0))]
      (try
        (with-open [conn (open-connection (copy-library! db dir))]
          (rows conn "SELECT count(*) FROM sqlite_master")
          (assoc (read-library conn)
                 :source {:kind :usb :path (.getPath root) :formats #{:onelibrary}}))
        (catch SQLException e
          (throw (if (not-decryptable? e)
                   (ex-info (str "Couldn't open the OneLibrary database on " (.getPath root)
                                 ": it isn't encrypted with the rekordbox key, or it is damaged.")
                            {:reason :not-decryptable :path (.getPath db)} e)
                   (ex-info (str "Couldn't read the OneLibrary database on " (.getPath root)
                                 ": " (ex-message e))
                            {:reason :sql :path (.getPath db)} e))))
        (finally
          (delete-tree! dir))))))
