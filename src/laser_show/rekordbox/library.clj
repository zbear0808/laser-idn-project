(ns laser-show.rekordbox.library
  "The one library shape every rekordbox reader returns (export.pdb,
   exportLibrary.db, rekordbox XML), plus pure helpers on it. Plain data
   only: no reader keeps a file, a connection or a Java object in it.

   The shape (plans/2026-11-25-rekordbox-cdj-sync/02-phases.md@639000ae R1):

     {:source {:kind :usb :path \"/Volumes/DJ\" :formats #{:pdb :onelibrary}}
      :tracks {\"t:/Contents/deadmau5/Strobe.mp3\"
               {:title \"Strobe (Original Mix)\" :artist \"deadmau5\"
                :album \"For Lack of a Better Name\" :genre \"Progressive House\"
                :key \"Fm\" :bpm 128.0 :duration-ms 637000
                :isrc \"CAU120900112\" :master-id \"123:4567\"
                :usb-path \"/Contents/deadmau5/Strobe.mp3\" :file-size 15300112
                :anlz {:dat \"/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.DAT\"
                       :ext \"/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.EXT\"}}}
      :playlists [{:id 12 :name \"Friday\" :folder? false :tracks [\"t:/Contents/…\" …]}
                  {:id 3 :name \"Gigs\" :folder? true :children […]}]
      :histories [{:id 1 :name \"HISTORY 001\" :tracks […]}]}

   - :source :kind is :usb or :xml; :path the stick's root (or the XML
     file); :formats the libraries read from it (:pdb, :onelibrary, :xml).
   - A track's key is \"t:\" + its USB path (track-key), or + the XML
     Location for XML. The key is only valid inside one library: it is
     never stored in a show.
   - Track fields a reader doesn't have are nil (:master-id from
     export.pdb, :isrc from XML, :anlz from XML). :bpm is nil for a track
     with no tempo, never 0. :anlz paths are from the stick's root.
   - Playlist :tracks are track keys in playlist order; a track can be in
     it twice. Folders have :children (playlists and folders, in tree
     order) instead of :tracks. Histories are flat, oldest first.
   - The rekordbox track ID is not in the shape: it changes per stick
     (00-overview RK-4).

   Track analysis (beat grid, first downbeat, signature) is not in the
   library: it is read per playlist (laser-show.rekordbox.pdb/track-analysis),
   as {:first-beat-ms :beats [{:beat-in-bar :ms :bpm}] :signature}.")


(defn track-key
  "Library key of the track at usb-path (\"/Contents/…\")."
  [usb-path]
  (str "t:" usb-path))

(defn first-downbeat-ms
  "Track time (ms) of the first beat that starts a bar: the first entry of
   beats ({:beat-in-bar n :ms ms}, in track order) with :beat-in-bar 1.
   nil when there is none (no beat grid, or a grid with no downbeat)."
  [beats]
  (some (fn [{:keys [beat-in-bar ms]}] (when (= 1 beat-in-bar) ms)) beats))


(def ^:private onelibrary-fields
  "Track fields OneLibrary has right where export.pdb doesn't: export.pdb
   has no master ID, and crate-digger doesn't decode its ISRC reliably."
  [:isrc :master-id])

(defn- merge-track
  [pdb-track onelib-track]
  (cond
    (nil? pdb-track) onelib-track
    (nil? onelib-track) pdb-track
    :else
    (let [filled (merge-with (fn [p o] (if (some? p) p o)) pdb-track onelib-track)]
      (reduce (fn [t k]
                (if-some [v (get onelib-track k)] (assoc t k v) t))
              filled
              onelibrary-fields))))

(defn merge-libraries
  "One library from the export.pdb and OneLibrary readings of one stick.
   Tracks are merged by key (both readers key by USB path): OneLibrary's
   :isrc and :master-id win when it has them; otherwise the export.pdb
   value is kept and only its missing (nil) fields are filled from
   OneLibrary. A track in only one library is kept as it is.
   :playlists and :histories are OneLibrary's when it has any, else
   export.pdb's. :source :formats is the union. Either library may be nil."
  [pdb onelib]
  (cond
    (nil? pdb) onelib
    (nil? onelib) pdb
    :else
    (let [pdb-tracks (:tracks pdb)
          onelib-tracks (:tracks onelib)
          ks (distinct (concat (keys pdb-tracks) (keys onelib-tracks)))]
      {:source (assoc (merge (:source pdb) (:source onelib))
                      :formats (into (set (get-in pdb [:source :formats]))
                                     (get-in onelib [:source :formats])))
       :tracks (into {}
                     (map (fn [k] [k (merge-track (get pdb-tracks k) (get onelib-tracks k))]))
                     ks)
       :playlists (if (seq (:playlists onelib)) (:playlists onelib) (vec (:playlists pdb)))
       :histories (if (seq (:histories onelib)) (:histories onelib) (vec (:histories pdb)))})))
