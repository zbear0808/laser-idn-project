(ns laser-show.rekordbox.pdb
  "Reads a stick's export.pdb with crate-digger into the library shape, and
   a track's ANLZ files into its analysis map; no beat-link finder or
   network. Blocking file I/O: call it off the FX and event threads. Only a
   missing or unreadable export.pdb throws."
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
  [^RekordboxPdb$DeviceSqlString s]
  (when s
    (let [t (Database/getText s)]
      (when-not (str/blank? t) t))))

(def ^:private isrc-pattern #"[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

(defn decode-isrc
  "The ISRC in an export.pdb track row's isrc string, or nil: crate-digger
   decodes rekordbox's UTF-16 string wrong, and re-encoding it as UTF-16LE
   gives the bytes back. Anything not a valid ISRC then is nil."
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
  [^java.util.Map index id name-fn]
  (when-let [row (.get index id)]
    (text (name-fn row))))

(defn- track-map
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
  [track-keys ids]
  (into [] (keep track-keys) ids))

(defn- playlist-tree
  [tree playlists track-keys root-id]
  (let [listed (volatile! #{root-id})
        unlisted? (fn [{:keys [id folder?]}]
                    (or (not folder?)
                        (when-not (contains? @listed id)
                          (vswap! listed conj id))))
        entries (fn entries [parent-id]
                  (into []
                        (comp (remove nil?)
                              (filter unlisted?)
                              (map (fn [{:keys [id name folder?]}]
                                     (if folder?
                                       {:id id :name name :folder? true :children (entries id)}
                                       {:id id :name name :folder? false
                                        :tracks (entry-keys track-keys (get playlists id))}))))
                        (get tree parent-id)))]
    (entries root-id)))

(defn rows->library
  "The library shape from read-rows' plain data. Pure: tested without a
   stick. The playlist tree's root is parent 0; a damaged one lists each folder
   once. Histories are sorted by id (rekordbox numbers them as they were played)."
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
  "The library on the stick at usb-root, from its export.pdb. Throws when
   that is missing or not a rekordbox database. The Database is closed
   before it returns, so the stick can be ejected."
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
  "{:first-beat-ms :beats :signature} from track's ANLZ files at usb-root,
   the signature as SignatureFinder reports it on a CDJ (needs both files).
   Never throws: a missing or broken file gives nil fields."
  [usb-root track]
  (let [{:keys [dat ext]} (:anlz track)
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
