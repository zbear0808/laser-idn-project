(ns laser-show.rekordbox.damaged-property-test
  "Damaged rekordbox files, read as the import dialog reads them: a library, or an
   ex-info with a :reason, never another throw. Values damaged in the XML and in
   OneLibrary's rows, bytes in export.pdb. REKORDBOX_FUZZ_SEED=<n> runs one seed,
   REKORDBOX_FUZZ_SEEDS=<n> seeds 1 to n."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.onelibrary-fixture :as fixture]
            [laser-show.rekordbox.pdb :as pdb]
            [laser-show.rekordbox.read :as rekordbox-read]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.walk :as walk])
  (:import [java.io File]
           [java.nio.file Files OpenOption]
           [java.util Random]))

(def ^:private seeds (walk/seeds "REKORDBOX_FUZZ" [1 2 20261223]))

(defn- pick [^Random rnd coll]
  (nth coll (.nextInt rnd (count coll))))

(defn- outcome
  [source]
  (try
    (let [{:keys [tracks playlists histories]} (rekordbox-read/read-source source)]
      (when-not (and (map? tracks) (vector? playlists) (vector? histories))
        {:why :not-a-library}))
    (catch clojure.lang.ExceptionInfo e
      (when-not (:reason (ex-data e)) {:why :no-reason :message (ex-message e)}))
    (catch Throwable t
      {:why (class t) :message (ex-message t)})))

(defn- check!
  [seed what edits replay]
  (when (replay edits)
    (let [{:keys [steps failure]} (walk/shrink edits replay {:budget 300})]
      (is false (str "REKORDBOX_FUZZ_SEED=" seed " " what ": " (pr-str failure) " " (pr-str steps))))))

(def ^:private bad-values
  ["" "-1" "0" "1e30" "-1e30" "1e300" "NaN" "Infinity" "9223372036854775807" "9223372036854775807/4" "-9223372036854775808"
   "3/0" "/" "x" "%zz" "file://localhost/%" "101" "1.5"])

(def ^:private xml-text (delay (slurp "test-resources/rekordbox/collection.xml")))

(def ^:private attribute #"[A-Za-z]+=\"[^\"]*\"")

(defn- damaged-xml
  [^String text edits]
  (reduce (fn [^String s [op n v]]
            (case op
              :value (let [i (volatile! -1)]
                       (str/replace s attribute
                                    (fn [^String a]
                                      (if (= n (vswap! i inc)) (str (subs a 0 (inc (.indexOf a "=")))  "\"" v "\"") a))))
              :cut (subs s 0 (min (count s) n))
              :char (if (< n (count s)) (str (subs s 0 n) v (subs s (inc n))) s)))
          text
          edits))

(defn- xml-edit
  [^Random rnd ^String text attributes]
  (case (.nextInt rnd 12)
    0 [:cut (.nextInt rnd (count text)) nil]
    1 [:char (.nextInt rnd (count text)) (pick rnd ["<" ">" "&" "\"" "\u0000" "é"])]
    [:value (.nextInt rnd attributes) (pick rnd bad-values)]))

(deftest damaged-xml-test
  (test-files/with-temp-dir "rekordbox-damaged-xml"
    (fn [dir]
      (let [f (io/file dir "collection.xml")
            text @xml-text
            attributes (count (re-seq attribute text))
            replay (fn [edits]
                     (spit f (damaged-xml text edits))
                     (outcome {:kind :xml :path f}))]
        (doseq [seed seeds
                :let [rnd (Random. seed)]
                _ (range 150)]
          (check! seed "XML" (vec (repeatedly (inc (.nextInt rnd 4)) #(xml-edit rnd text attributes))) replay))))))

(def ^:private cells
  {"content" [["content_id" "title" "artist_id_artist" "album_id" "genre_id" "key_id" "bpmx100" "length" "isrc" "masterDbId"
               "masterContentId" "path" "fileSize" "bitrate" "analysisDataFilePath"] [1 2 3 4 5 6 7]]
   "artist" [["artist_id" "name"] [1 2 3 4]]
   "key" [["key_id" "name"] [1 2 3 4]]
   "playlist" [["playlist_id" "sequenceNo" "name" "attribute" "playlist_id_parent"] [1 2 3 4]]
   "playlist_content" [["playlist_id" "content_id" "sequenceNo"] [1 2 3 4 5 6 7 8]]
   "history" [["history_id" "sequenceNo" "name" "attribute"] [1 2]]
   "history_content" [["history_id" "content_id" "sequenceNo"] [1 2 3]]})

(def ^:private bad-cells
  ["NULL" "''" "'x'" "x'00ff'" "0" "-1" "3" "12" "1.5" "1e30" "-1e30" "9e999" "9223372036854775807" "-9223372036854775808"
   "'9223372036854775808'"])

(defn- cell-edit
  [^Random rnd]
  (let [table (pick rnd (vec (sort (keys cells))))
        [columns rows] (cells table)
        column (pick rnd columns)
        key-column? (and (= column (first columns)) (not (str/ends-with? table "_content")))]
    (str "UPDATE OR IGNORE \"" table "\" SET \"" column "\" = "
         (pick rnd (if key-column? ["0" "-1" "3" "9223372036854775807"] bad-cells))
         " WHERE rowid = (SELECT rowid FROM \"" table "\" LIMIT 1 OFFSET " (dec (long (pick rnd rows))) ")")))

(deftest damaged-onelibrary-test
  (doseq [seed seeds
          :let [rnd (Random. seed)]
          _ (range 2)]
    (check! seed "OneLibrary" (vec (repeatedly 12 #(cell-edit rnd)))
            (fn [edits]
              (let [stick (fixture/temp-stick! :edits edits)]
                (try
                  (outcome {:kind :usb :path stick})
                  (finally (test-files/delete-tree! stick))))))))

(deftest onelibrary-numbers-past-the-long-range-read-as-missing-test
  (let [stick (fixture/temp-stick! :edits ["UPDATE playlist SET sequenceNo = 1e30 WHERE playlist_id = 12"
                                           "UPDATE history_content SET content_id = 9e999 WHERE history_id = 2"
                                           "UPDATE content SET bpmx100 = -1e30 WHERE content_id = 1"
                                           "UPDATE content SET length = 9223372036854775807 WHERE content_id = 1"])]
    (try
      (let [lib (rekordbox-read/read-source {:kind :usb :path stick})]
        (is (= ["Friday" "Saturday"] (mapv :name (:children (first (:playlists lib))))))
        (is (= [2 0] (mapv #(count (:tracks %)) (:histories lib))) "a history's bad row is dropped, not the history")
        (is (= {:bpm nil :duration-ms nil :title "Strobe (Original Mix)"}
               (select-keys (get-in lib [:tracks "t:/Contents/deadmau5/For Lack of a Better Name/Strobe.mp3"]) [:bpm :duration-ms :title]))
            "the track stays, without its BPM and its length"))
      (finally (test-files/delete-tree! stick)))))

(deftest damaged-pdb-test
  (test-files/with-temp-dir "rekordbox-damaged-pdb"
    (fn [dir]
      (let [^File f (pdb/pdb-file dir)
            good (Files/readAllBytes (.toPath (pdb/pdb-file "test-resources/rekordbox/usb-pdb")))
            used (into [] (keep-indexed (fn [i b] (when-not (zero? (long b)) i))) good)
            replay (fn [edits]
                     (let [bytes (aclone good)]
                       (doseq [[i b] edits] (aset-byte bytes i b))
                       (Files/write (.toPath f) bytes (make-array OpenOption 0))
                       (outcome {:kind :usb :path dir})))]
        (io/make-parents f)
        (doseq [seed seeds
                :let [rnd (Random. seed)]
                _ (range 60)]
          (check! seed "export.pdb" (vec (repeatedly 4 (fn [] [(pick rnd used) (- (.nextInt rnd 256) 128)]))) replay))))))

(defn- damaged-tree
  [^Random rnd]
  (into {}
        (map (fn [parent] [parent (vec (repeatedly (.nextInt rnd 5)
                                                   #(when (pos? (.nextInt rnd 6))
                                                      {:id (.nextInt rnd 30) :name "x" :folder? (pos? (.nextInt rnd 3))})))]))
        (range 30)))

(defn- entries [playlists]
  (mapcat #(cons % (entries (:children %))) playlists))

(defn- folders-once? [tree]
  (let [folders (try
                  (mapv :id (filter :folder? (entries (:playlists (pdb/rows->library "/Volumes/DJ" {:tree tree})))))
                  (catch StackOverflowError _ [:overflow :overflow]))]
    (or (empty? folders) (apply distinct? folders))))

(deftest pdb-playlist-tree-is-finite-test
  (testing "a folder in itself: listed once, with what else it holds"
    (is (= [{:id 5 :name "Set" :folder? true :children [{:id 7 :name "Friday" :folder? false :tracks []}]}]
           (:playlists (pdb/rows->library "/Volumes/DJ" {:tree {0 [{:id 5 :name "Set" :folder? true}]
                                                                5 [{:id 5 :name "Set" :folder? true}
                                                                   {:id 7 :name "Friday" :folder? false}]}})))))
  (testing "any tree: each folder once"
    (doseq [seed seeds]
      (let [rnd (Random. seed)]
        (is (nil? (first (remove folders-once? (repeatedly 100 #(damaged-tree rnd))))) (str "REKORDBOX_FUZZ_SEED=" seed))))))
