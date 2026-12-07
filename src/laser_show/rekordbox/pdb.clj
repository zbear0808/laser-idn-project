(ns laser-show.rekordbox.pdb
  "Reads a rekordbox USB stick's Device Library (PIONEER/rekordbox/export.pdb)
   with crate-digger, and a track's analysis files (PIONEER/USBANLZ/…) with
   crate-digger and beat-link's data classes. Both return plain data: the
   library shape of laser-show.rekordbox.library, and the per-track
   analysis map.

   Nothing here starts a beat-link finder or touches the network: the
   signature is computed offline with SignatureFinder.computeTrackSignature,
   as Beat Link Trigger does when it imports a track from a mounted stick.

   Blocking file I/O: call it off the JavaFX and event threads (the
   :rekordbox/read effect runs it on a future, plan R2). A track that
   can't be read is left out (read-pdb) or gets nil fields
   (track-analysis); only a missing or unreadable export.pdb throws."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.tools.logging :as log]
            [laser-show.rekordbox.library :as library])
  (:import [io.kaitai.struct ByteBufferKaitaiStream]
           [java.io File]
           [java.nio.charset StandardCharsets]
           [java.nio.file Files]
           [org.deepsymmetry.beatlink CdjStatus$TrackSourceSlot]
           [org.deepsymmetry.beatlink.data BeatGrid DataReference SearchableItem
            SignatureFinder WaveformDetail WaveformFinder$WaveformStyle]
           [org.deepsymmetry.cratedigger Database Database$PlaylistFolderEntry]
           [org.deepsymmetry.cratedigger.pdb RekordboxAnlz RekordboxPdb$AlbumRow
            RekordboxPdb$ArtistRow RekordboxPdb$DeviceSqlString RekordboxPdb$GenreRow
            RekordboxPdb$KeyRow RekordboxPdb$TrackRow]))

(set! *warn-on-reflection* true)


(defn pdb-file
  "The export.pdb of the stick mounted at usb-root."
  ^File [usb-root]
  (io/file usb-root "PIONEER" "rekordbox" "export.pdb"))

(defn- text
  "A DeviceSQL string as a Clojure string, nil when absent or empty."
  [^RekordboxPdb$DeviceSqlString s]
  (when s
    (let [t (Database/getText s)]
      (when-not (str/blank? t) t))))


(def ^:private isrc-pattern #"[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

(defn decode-isrc
  "The ISRC in an export.pdb track row's isrc string, or nil.
   rekordbox stores it as a UTF-16 DeviceSQL string that really holds a
   0x03 byte, the ASCII code and a NUL, so crate-digger 0.2.1 decodes it
   as garbage. Re-encoding that garbage as UTF-16LE gives the original
   bytes back. Anything that isn't a valid ISRC afterwards is nil."
  [s]
  (when-not (str/blank? s)
    (let [clean (fn [^String x] (-> x
                                    (str/replace #"[\x00-\x1f\s-]" "")
                                    str/upper-case))
          plain (clean s)]
      (if (re-matches isrc-pattern plain)
        plain
        (let [raw (String. (.getBytes ^String s StandardCharsets/UTF_16LE)
                           StandardCharsets/ISO_8859_1)
              decoded (clean raw)]
          (when (re-matches isrc-pattern decoded) decoded))))))

(defn- anlz-paths
  [analyze-path]
  (when analyze-path
    {:dat analyze-path
     :ext (str/replace analyze-path #"(?i)\.DAT$" ".EXT")}))

(defn- row-name
  "The name of the row with id in a crate-digger index, or nil."
  [^java.util.Map index id name-fn]
  (when-let [row (.get index id)]
    (text (name-fn row))))

(defn- track-map
  "A library track from a crate-digger track row, or nil for a row with
   no file path (it has no key)."
  [^Database db ^RekordboxPdb$TrackRow row]
  (when-let [usb-path (text (.filePath row))]
    (let [tempo (.tempo row)]
      {:title (text (.title row))
       :artist (row-name (.artistIndex db) (.artistId row) #(.name ^RekordboxPdb$ArtistRow %))
       :album (row-name (.albumIndex db) (.albumId row) #(.name ^RekordboxPdb$AlbumRow %))
       :genre (row-name (.genreIndex db) (.genreId row) #(.name ^RekordboxPdb$GenreRow %))
       :key (row-name (.musicalKeyIndex db) (.keyId row) #(.name ^RekordboxPdb$KeyRow %))
       :bpm (when (pos? tempo) (/ tempo 100.0))
       :duration-ms (* 1000 (long (.duration row)))
       :isrc (some-> (.isrc row) Database/getText decode-isrc)
       :master-id nil
       :usb-path usb-path
       :file-size (.fileSize row)
       :anlz (anlz-paths (text (.analyzePath row)))})))

(defn- read-rows
  "Everything read-pdb needs from an open Database, as plain data:
   {:tracks {track-id track} :tree {parent-id [{:id :name :folder?}]}
    :playlists {playlist-id [track-id …]} :histories {id [track-id …]}
    :history-names {name id}}. Lists keep crate-digger's gaps (0 ids, nil
   tree entries); rows->library drops them."
  [^Database db]
  {:tracks (into {}
                 (keep (fn [[id row]]
                         (try
                           (when-let [t (track-map db row)] [id t])
                           (catch Exception e
                             (log/warn "Skipping unreadable export.pdb track" id ":" (.getMessage e))
                             nil))))
                 (.trackIndex db))
   :tree (into {}
               (map (fn [[parent entries]]
                      [parent (mapv (fn [^Database$PlaylistFolderEntry e]
                                      (when e {:id (.id e) :name (.name e) :folder? (.isFolder e)}))
                                    entries)]))
               (.playlistFolderIndex db))
   :playlists (into {} (map (fn [[id ids]] [id (vec ids)])) (.playlistIndex db))
   :histories (into {} (map (fn [[id ids]] [id (vec ids)])) (.historyPlaylistIndex db))
   :history-names (into {} (.historyPlaylistNameIndex db))})


(defn- entry-keys
  "Track keys for a crate-digger entry list. Its list is indexed by the
   rekordbox entry index, which starts at 1, so slot 0 (and any gap) is a
   0 id; ids with no readable track are dropped too."
  [track-keys ids]
  (into [] (keep track-keys) ids))

(defn- playlist-tree
  [tree playlists track-keys parent-id]
  (into []
        (comp (remove nil?)
              (map (fn [{:keys [id name folder?]}]
                     (if folder?
                       {:id id :name name :folder? true
                        :children (playlist-tree tree playlists track-keys id)}
                       {:id id :name name :folder? false
                        :tracks (entry-keys track-keys (get playlists id))}))))
        (get tree parent-id)))

(defn rows->library
  "The library shape from read-rows' plain data. Pure: tested without a
   stick. The playlist tree's root is parent 0. Histories are sorted by id
   (rekordbox numbers them in the order they were played)."
  [usb-root {:keys [tracks tree playlists histories history-names]}]
  (let [track-keys (into {} (map (fn [[id t]] [id (library/track-key (:usb-path t))])) tracks)
        id->name (into {} (map (fn [[n id]] [id n])) history-names)]
    {:source {:kind :usb :path (str usb-root) :formats #{:pdb}}
     :tracks (into {} (map (fn [[id t]] [(track-keys id) t])) tracks)
     :playlists (playlist-tree tree playlists track-keys 0)
     :histories (->> (keys histories)
                     sort
                     (mapv (fn [id]
                             {:id id
                              :name (get id->name id (str "HISTORY " id))
                              :tracks (entry-keys track-keys (get histories id))})))}))

(defn read-pdb
  "The library on the stick mounted at usb-root (a path or File), read
   from its PIONEER/rekordbox/export.pdb. Throws when that file is missing
   or isn't a rekordbox database. The Database is closed before this
   returns, so the stick can be ejected."
  [usb-root]
  (let [f (pdb-file usb-root)]
    (when-not (.canRead f)
      (throw (ex-info (str "No rekordbox library at " (.getPath f)) {:path (.getPath f)})))
    (with-open [db (Database. f)]
      (rows->library usb-root (read-rows db)))))


(defn- anlz-file
  ^File [usb-root path]
  (when path
    (let [f (io/file usb-root (str/replace path #"^/+" ""))]
      (when (.canRead f) f))))

(defn- read-anlz
  "A parsed ANLZ file, or nil. Read into memory first, so no file handle
   stays open on the stick (RekordboxAnlz/fromFile maps the file and
   leaves closing it to the caller)."
  ^RekordboxAnlz [^File f]
  (when f
    (try
      (RekordboxAnlz. (ByteBufferKaitaiStream. (Files/readAllBytes (.toPath f))))
      (catch Exception e
        (log/warn "Can't read rekordbox analysis file" (.getPath f) ":" (.getMessage e))
        nil))))

(defn- grid-beats
  [^BeatGrid grid]
  (mapv (fn [i]
          {:beat-in-bar (.getBeatWithinBar grid (int i))
           :ms (.getTimeWithinTrack grid (int i))
           :bpm (/ (.getBpm grid (int i)) 100.0)})
        (range 1 (inc (.beatCount grid)))))

(defn- try-or-nil
  [what f]
  (try
    (f)
    (catch Exception e
      (log/warn "rekordbox" what ":" (.getMessage e))
      nil)))

(defn track-analysis
  "A track's beat grid and signature from its ANLZ files on the stick at
   usb-root. track is a library track (needs :anlz, :title, :artist and
   :duration-ms). Returns
     {:first-beat-ms  track ms of the first downbeat (beat-in-bar 1), or nil
      :beats          [{:beat-in-bar 1 :ms 25 :bpm 128.0} …] from PQTZ, or nil
      :signature      beat-link's 40-hex-digit track signature, or nil}
   The signature is what SignatureFinder reports when the track plays on a
   CDJ: SHA-1 of title, artist, whole seconds, the colour waveform detail
   (PWV5 in the .EXT file) and the beat grid. It needs both files. Never
   throws: a missing or broken file gives nil fields."
  [usb-root track]
  (let [{:keys [dat ext]} (:anlz track)
        ;; The rekordbox id in a DataReference only names the track for
        ;; beat-link's caches; none of the values below depend on it.
        ref (DataReference. 0 CdjStatus$TrackSourceSlot/USB_SLOT 0)
        dat-anlz (read-anlz (anlz-file usb-root dat))
        ext-anlz (read-anlz (anlz-file usb-root ext))
        grid (when dat-anlz (try-or-nil "beat grid" #(BeatGrid. ref dat-anlz)))
        detail (when ext-anlz
                 (try-or-nil "colour waveform"
                             #(WaveformDetail. ref ext-anlz WaveformFinder$WaveformStyle/RGB)))
        beats (when grid (grid-beats grid))
        duration-s (some-> (:duration-ms track) (quot 1000) int)
        signature (when (and grid detail duration-s)
                    (try-or-nil "signature"
                                #(.computeTrackSignature
                                  (SignatureFinder/getInstance)
                                  ^String (:title track)
                                  (some->> (:artist track) (SearchableItem. 0))
                                  (int duration-s)
                                  ^WaveformDetail detail
                                  ^BeatGrid grid)))]
    {:first-beat-ms (library/first-downbeat-ms beats)
     :beats beats
     :signature signature}))
