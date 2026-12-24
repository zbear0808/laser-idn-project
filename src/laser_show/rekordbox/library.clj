(ns laser-show.rekordbox.library
  "The one library shape every rekordbox reader returns, and pure helpers on
   it: {:source {:kind :usb|:xml :path :formats} :tracks {key track}
   :playlists [...] :histories [...]}, plain data only. A track's key is
   \"t:\" + its USB path (\"x:\" + the Location for XML), valid only inside one
   library. Fields a reader lacks are nil; :bpm is never 0.")

(defn track-key
  "Library key of the track at usb-path (\"/Contents/…\")."
  [usb-path]
  (str "t:" usb-path))

(defn ->long
  "x, a number read from a file, as a long without its fraction; nil past a
   long's range or for NaN."
  [x]
  (when (<= (double Long/MIN_VALUE) (double x) (double Long/MAX_VALUE))
    (long x)))

(defn first-downbeat-ms
  "Track time (ms) of the first beat that starts a bar: the first entry of
   beats ({:beat-in-bar n :ms ms}, in track order) with :beat-in-bar 1.
   nil when there is none (no beat grid, or a grid with no downbeat)."
  [beats]
  (some (fn [{:keys [beat-in-bar ms]}] (when (= 1 beat-in-bar) ms)) beats))

(def ^:private onelibrary-fields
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
  "One library from a stick's export.pdb and OneLibrary readings: tracks
   merged by key, OneLibrary's :isrc and :master-id winning, nils filled;
   OneLibrary's playlists and histories when it has any. Either may be nil."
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
