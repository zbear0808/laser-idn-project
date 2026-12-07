(ns laser-show.rekordbox.onelibrary-fixture
  "Builds a OneLibrary stick for tests: <dir>/PIONEER/rekordbox/exportLibrary.db,
   SQLCipher 4 with the published key, holding the tracks of
   test-resources/rekordbox/collection.xml as they would be exported to a
   stick (USB paths under /Contents).

   There is no public exportLibrary.db written by rekordbox: pyrekordbox's
   test data has none, and onelibrary-connect's fixture is a mock (see
   test-resources/rekordbox/README.md). So the db is built here with the
   documented schema: the CREATE TABLE statements are fourfour's PIONEER.md §9
   (whose writer makes sticks that load on CDJ-3000s), cut to the tables the
   reader uses plus property. content.length is in seconds, as fourfour and
   onelibrary-connect write it.

   The key and cipher settings are written out here, not taken from the
   reader, so a mistake in the reader's constant fails the tests."
  (:import [java.io File]
           [java.nio.file CopyOption Files Path StandardCopyOption]
           [java.nio.file.attribute FileAttribute]
           [java.sql Connection PreparedStatement]
           [java.util Comparator]
           [org.sqlite.mc SQLiteMCSqlCipherConfig]))

(set! *warn-on-reflection* true)

(def rekordbox-key "r8gddnr4k847830ar6cqzbkk0el6qytmb3trbbx805jm74vez64i5o8fnrqryqls")

(def ^:private schema
  ["CREATE TABLE content(
      content_id integer primary key, title varchar, titleForSearch varchar, subtitle varchar,
      bpmx100 integer, length integer, trackNo integer, discNo integer,
      artist_id_artist integer, artist_id_remixer integer, artist_id_originalArtist integer,
      artist_id_composer integer, artist_id_lyricist integer, album_id integer, genre_id integer,
      label_id integer, key_id integer, color_id integer, image_id integer, djComment varchar,
      rating integer, releaseYear integer, releaseDate varchar, dateCreated varchar,
      dateAdded varchar, path varchar, fileName varchar, fileSize integer, fileType integer,
      bitrate integer, bitDepth integer, samplingRate integer, isrc varchar, djPlayCount integer,
      isHotCueAutoLoadOn integer, isKuvoDeliverStatusOn integer, kuvoDeliveryComment varchar,
      masterDbId integer, masterContentId integer, analysisDataFilePath varchar,
      analysedBits integer, contentLink integer, hasModified integer, cueUpdateCount integer,
      analysisDataUpdateCount integer, informationUpdateCount integer)"
   "CREATE TABLE artist(artist_id integer primary key, name varchar, nameForSearch varchar)"
   "CREATE TABLE album(album_id integer primary key, name varchar, artist_id integer, image_id integer, isComplation integer, nameForSearch varchar)"
   "CREATE TABLE genre(genre_id integer primary key, name varchar)"
   "CREATE TABLE key(key_id integer primary key, name varchar)"
   "CREATE TABLE playlist(playlist_id integer primary key, sequenceNo integer, name varchar, image_id integer, attribute integer, playlist_id_parent integer)"
   "CREATE TABLE playlist_content(playlist_id integer, content_id integer, sequenceNo integer)"
   "CREATE TABLE history(history_id integer primary key, sequenceNo integer, name varchar, attribute integer, history_id_parent integer)"
   "CREATE TABLE history_content(history_id integer, content_id integer, sequenceNo integer)"
   "CREATE TABLE property(deviceName varchar, dbVersion varchar, numberOfContents integer, createdDate varchar, backGroundColorType integer, myTagMasterDBID integer)"])

(def master-db-id 1234567890)

(def tracks
  "content rows, as column → value. Rows 6 and 7 are the bad ones: no path,
   and unparseable values with a dangling artist."
  [{"content_id" 1 "title" "Strobe (Original Mix)" "artist_id_artist" 1 "album_id" 1
    "genre_id" 1 "key_id" 1 "bpmx100" 12800 "length" 637
    "path" "/Contents/deadmau5/For Lack of a Better Name/Strobe.mp3" "fileName" "Strobe.mp3"
    "fileSize" 25492345 "fileType" 1 "bitrate" 320 "isrc" "CAU120900112"
    "masterDbId" master-db-id "masterContentId" 101
    "analysisDataFilePath" "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.DAT"}
   {"content_id" 2 "title" "Brightest Lights (feat. POLIÇA)" "artist_id_artist" 2 "album_id" 2
    "genre_id" 2 "key_id" 2 "bpmx100" 12200 "length" 381
    "path" "/Contents/Lane 8/Brightest Lights/Brightest Lights.mp3" "fileName" "Brightest Lights.mp3"
    "fileSize" 15250112 "fileType" 1 "bitrate" 320
    "masterDbId" master-db-id "masterContentId" 102
    "analysisDataFilePath" "/PIONEER/USBANLZ/P02A/00011C3F/ANLZ0000.DAT"}
   {"content_id" 3 "title" "Innerbloom (What So Not Remix)" "artist_id_artist" 3 "album_id" 3
    "genre_id" 3 "key_id" 3 "bpmx100" 12000 "length" 574
    "path" "/Contents/RÜFÜS DU SOL/Bloom + Remixes/Innerbloom (What So Not Remix).mp3"
    "fileName" "Innerbloom (What So Not Remix).mp3"
    "fileSize" 22972000 "fileType" 1 "bitrate" 320 "isrc" "AUUM71500123"
    "masterDbId" master-db-id "masterContentId" 103
    "analysisDataFilePath" "/PIONEER/USBANLZ/P05B/0002A1D0/ANLZ0000.DAT"}
   {"content_id" 4 "title" "Intro Tool" "bpmx100" 0 "length" 95
    "path" "/Contents/UnknownArtist/UnknownAlbum/Intro Tool.wav" "fileName" "Intro Tool.wav"
    "fileSize" 16758000 "fileType" 11 "bitrate" 1411
    "masterDbId" master-db-id "masterContentId" 104}
   {"content_id" 5 "title" "Glue" "artist_id_artist" 4 "album_id" 4 "genre_id" 4 "key_id" 4
    "bpmx100" 13000 "length" 269
    "path" "/Contents/Bicep/Bicep/Glue.mp3" "fileName" "Glue.mp3"
    "fileSize" 10760000 "fileType" 1 "bitrate" 320
    "masterDbId" master-db-id "masterContentId" 105
    "analysisDataFilePath" "/PIONEER/USBANLZ/P011/00003F2A/ANLZ0000.DAT"}
   {"content_id" 6 "title" "Missing file" "bpmx100" 12000 "length" 200}
   {"content_id" 7 "artist_id_artist" 99 "bpmx100" "n/a" "length" "abc"
    "path" "/Contents/UnknownArtist/UnknownAlbum/track07.mp3"}])

(def ^:private lookups
  {"artist" [[1 "deadmau5"] [2 "Lane 8"] [3 "RÜFÜS DU SOL"] [4 "Bicep"]]
   "album" [[1 "For Lack of a Better Name"] [2 "Brightest Lights"] [3 "Bloom + Remixes"] [4 "Bicep"]]
   "genre" [[1 "Progressive House"] [2 "Melodic House"] [3 "Indie Dance"] [4 "Breaks & Electronica"]]
   "key" [[1 "Fm"] [2 "Am"] [3 "C#m"] [4 "Gm"]]})

(def ^:private playlists
  ;; id seq name attribute parent
  [[3 1 "Gigs" 1 0]
   [12 1 "Friday" 0 3]
   [13 2 "Saturday" 0 3]
   [14 2 "Warm up" 0 0]])

(def ^:private playlist-content
  ;; playlist content seq; Friday's rows are out of order on purpose
  [[12 2 3] [12 1 1] [12 3 2]
   [13 3 1] [13 5 2]
   [14 4 1] [14 6 2] [14 7 3]])

(def ^:private histories [[1 1 "HISTORY 001" 0 0] [2 2 "HISTORY 002" 0 0]])
(def ^:private history-content [[1 2 1] [1 1 2] [2 5 1]])


(defn- connect ^Connection [^File file ^String key]
  (.createConnection (.build (.withKey (SQLiteMCSqlCipherConfig/getV4Defaults) key))
                     (str "jdbc:sqlite:" (.getAbsolutePath file))))

(defn- exec! [^Connection conn ^String sql]
  (with-open [st (.createStatement conn)]
    (.execute st sql)))

(defn- insert! [^Connection conn table cols row-vals]
  (with-open [^PreparedStatement ps
              (.prepareStatement conn (str "INSERT INTO \"" table "\" (" (apply str (interpose ", " cols))
                                           ") VALUES (" (apply str (interpose ", " (repeat (count cols) "?"))) ")"))]
    (doseq [[i v] (map-indexed vector row-vals)]
      (.setObject ps (int (inc i)) v))
    (.executeUpdate ps)))

(defn- fill! [conn]
  (run! #(exec! conn %) schema)
  (doseq [t tracks]
    (insert! conn "content" (keys t) (vals t)))
  (doseq [[table rows] lookups
          [id name] rows]
    (insert! conn table [(str table "_id") "name"] [id name]))
  (doseq [r playlists]
    (insert! conn "playlist" ["playlist_id" "sequenceNo" "name" "attribute" "playlist_id_parent"] r))
  (doseq [r playlist-content]
    (insert! conn "playlist_content" ["playlist_id" "content_id" "sequenceNo"] r))
  (doseq [r histories]
    (insert! conn "history" ["history_id" "sequenceNo" "name" "attribute" "history_id_parent"] r))
  (doseq [r history-content]
    (insert! conn "history_content" ["history_id" "content_id" "sequenceNo"] r))
  (insert! conn "property" ["deviceName" "dbVersion" "numberOfContents" "createdDate"]
           ["DJ STICK" "1000" (count tracks) "2026-11-25"]))

(defn- copy-files! [^File from-dir ^File to-dir names]
  (.mkdirs to-dir)
  (doseq [n names
          :let [src (File. from-dir ^String n)]
          :when (.isFile src)]
    (Files/copy (.toPath src) (.toPath (File. to-dir ^String n))
                ^"[Ljava.nio.file.CopyOption;" (into-array CopyOption [StandardCopyOption/REPLACE_EXISTING]))))

(defn delete-tree! [^File dir]
  (when (.exists dir)
    (with-open [paths (Files/walk (.toPath dir) (make-array java.nio.file.FileVisitOption 0))]
      (doseq [^Path p (-> paths (.sorted (Comparator/reverseOrder)) .iterator iterator-seq)]
        (Files/deleteIfExists p)))))

(defn build!
  "Writes <stick>/PIONEER/rekordbox/exportLibrary.db. Returns stick.

   :key        the SQLCipher key (default the published one)
   :leave-wal? journal in WAL mode and copy the db, -wal and -shm while the
               writer is still open, so the rows are only in the -wal, as on
               a stick pulled out before rekordbox checkpointed"
  [^File stick & {:keys [key leave-wal?] :or {key rekordbox-key}}]
  (let [staging (.toFile (Files/createTempDirectory "onelibrary-build" (make-array FileAttribute 0)))
        target (File. stick "PIONEER/rekordbox")
        db (File. staging "exportLibrary.db")
        names ["exportLibrary.db" "exportLibrary.db-wal" "exportLibrary.db-shm"]]
    (try
      (with-open [conn (connect db key)]
        (exec! conn "PRAGMA journal_mode=WAL")
        (when leave-wal? (exec! conn "PRAGMA wal_autocheckpoint=0"))
        (fill! conn)
        (when leave-wal? (copy-files! staging target names)))
      (when-not leave-wal? (copy-files! staging target names))
      stick
      (finally (delete-tree! staging)))))

(defn temp-stick!
  "A new temp folder holding a built stick (see build!)."
  ^File [& opts]
  (apply build! (.toFile (Files/createTempDirectory "onelibrary-stick" (make-array FileAttribute 0))) opts))
