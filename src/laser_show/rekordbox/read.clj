(ns laser-show.rekordbox.read
  "One entry point for every rekordbox source (plans/2026-11-25-rekordbox-cdj-sync@639000ae
   02-phases.md R1): a mounted stick, read from whichever libraries it has
   (export.pdb, exportLibrary.db, or both, merged), or a rekordbox XML
   export. Returns the library shape (laser-show.rekordbox.library).

   Reading blocks on the disk, so callers run it off the event and FX
   threads (the import's :rekordbox/read effect, R2).

   Track analysis (first downbeat, signature) isn't read with the library:
   a stick has one pair of ANLZ files per track, so with-analysis reads it
   for one playlist's tracks, the ones being imported."
  (:require [clojure.tools.logging :as log]
            [laser-show.rekordbox.library :as library]
            [laser-show.rekordbox.match :as match]
            [laser-show.rekordbox.onelibrary :as onelibrary]
            [laser-show.rekordbox.pdb :as pdb]
            [laser-show.rekordbox.xml :as xml])
  (:import [java.io File]))


(defn usb-formats
  "The libraries on the stick mounted at usb-root: a subset of
   #{:pdb :onelibrary}, empty when it has none."
  [usb-root]
  (cond-> #{}
    (.isFile ^File (pdb/pdb-file usb-root)) (conj :pdb)
    (.isFile (File. (str usb-root) ^String onelibrary/db-path)) (conj :onelibrary)))

(defn- read-one
  "[library nil] or [nil sentence] for one of a stick's libraries."
  [what f]
  (try
    [(f) nil]
    (catch Exception e
      (log/warn e "Couldn't read the stick's" what)
      [nil (ex-message e)])))

(defn- read-usb [usb-root]
  (let [formats (usb-formats usb-root)]
    (when (empty? formats)
      (throw (ex-info (str "There is no rekordbox library on " usb-root
                           ". Choose the stick's top folder (the one holding PIONEER).")
                      {:reason :not-found :path (str usb-root)})))
    (let [[p p-err] (when (:pdb formats) (read-one "export.pdb" #(pdb/read-pdb usb-root)))
          [o o-err] (when (:onelibrary formats) (read-one "OneLibrary" #(onelibrary/read-onelibrary usb-root)))
          warnings (filterv some? [p-err o-err])]
      (when (and (nil? p) (nil? o))
        (throw (ex-info (first warnings) {:reason :unreadable :path (str usb-root)})))
      (cond-> (library/merge-libraries p o)
        (seq warnings) (assoc :warnings warnings)))))

(defn read-source
  "The library at source {:kind :usb|:xml :path p}. A stick with both
   libraries is read twice and merged (library/merge-libraries); when only
   one of the two can be read, that one is returned with :warnings
   [sentence …]. Throws ex-info with a sentence for the user (and a
   :reason) when nothing can be read."
  [{:keys [kind path]}]
  (case kind
    :usb (read-usb path)
    :xml (xml/read-xml path)))


(defn- playlist-keys [library playlist-id]
  (distinct (:tracks (match/find-playlist library playlist-id))))

(defn with-analysis
  "library with :first-beat-ms and :signature filled in, from the stick's
   ANLZ files (pdb/track-analysis), for the tracks of playlist-id that
   have :anlz paths. A value the reader already has (XML's first downbeat)
   is kept. XML libraries and tracks without analysis are returned as they
   are. The per-beat grid isn't kept: the import needs only these two."
  [library playlist-id]
  (let [root (get-in library [:source :path])]
    (if (not= :usb (get-in library [:source :kind]))
      library
      (reduce (fn [lib k]
                (let [track (get-in lib [:tracks k])]
                  (if-not (:anlz track)
                    lib
                    (let [{:keys [first-beat-ms signature]} (pdb/track-analysis root track)]
                      (update-in lib [:tracks k]
                                 (fn [t] (cond-> t
                                           (nil? (:first-beat-ms t)) (assoc :first-beat-ms first-beat-ms)
                                           (nil? (:signature t)) (assoc :signature signature))))))))
              library
              (playlist-keys library playlist-id)))))
