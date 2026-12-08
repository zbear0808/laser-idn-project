(ns laser-show.rekordbox.onelibrary-test
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.rekordbox.onelibrary :as onelibrary]
            [laser-show.rekordbox.onelibrary-fixture :as fixture]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]
           [java.nio.file Files]
           [java.util Arrays]))

(def ^:dynamic ^File *stick* nil)

(use-fixtures :once
  (fn [run]
    (let [stick (fixture/temp-stick!)]
      (try
        (binding [*stick* stick] (run))
        (finally (test-files/delete-tree! stick))))))

(def ^:private strobe "t:/Contents/deadmau5/For Lack of a Better Name/Strobe.mp3")
(def ^:private lights "t:/Contents/Lane 8/Brightest Lights/Brightest Lights.mp3")
(def ^:private innerbloom "t:/Contents/RÜFÜS DU SOL/Bloom + Remixes/Innerbloom (What So Not Remix).mp3")
(def ^:private intro "t:/Contents/UnknownArtist/UnknownAlbum/Intro Tool.wav")
(def ^:private glue "t:/Contents/Bicep/Bicep/Glue.mp3")
(def ^:private track07 "t:/Contents/UnknownArtist/UnknownAlbum/track07.mp3")

(defn- rekordbox-files
  [^File stick]
  (into {}
        (map (fn [^File f] [(.getName f) [(.lastModified f) (Files/readAllBytes (.toPath f))]]))
        (.listFiles (io/file stick "PIONEER/rekordbox"))))

(defn- same-files? [a b]
  (and (= (keys a) (keys b))
       (every? (fn [[n [mtime bytes]]]
                 (let [[mtime' bytes'] (b n)]
                   (and (= mtime mtime') (Arrays/equals ^bytes bytes ^bytes bytes'))))
               a)))

(deftest reads-fixture-content-test
  (let [lib (onelibrary/read-onelibrary *stick*)]
    (testing "source"
      (is (= {:kind :usb :path (str *stick*) :formats #{:onelibrary}} (:source lib))))
    (testing "every row with a path; the one without is skipped"
      (is (= #{strobe lights innerbloom intro glue track07} (set (keys (:tracks lib))))))
    (testing "a fully tagged track, with lookups joined"
      (is (= {:title "Strobe (Original Mix)" :artist "deadmau5" :album "For Lack of a Better Name"
              :genre "Progressive House" :key "Fm" :bpm 128.0 :duration-ms 637000
              :isrc "CAU120900112" :master-id "1234567890:101"
              :usb-path "/Contents/deadmau5/For Lack of a Better Name/Strobe.mp3"
              :file-size 25492345 :first-beat-ms nil
              :anlz {:dat "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.DAT"
                     :ext "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.EXT"}}
             (get-in lib [:tracks strobe]))))
    (testing "unicode paths and names"
      (is (= "RÜFÜS DU SOL" (get-in lib [:tracks innerbloom :artist]))))
    (testing "not analysed: BPM 0 is nil, no analysis files"
      (is (nil? (get-in lib [:tracks intro :bpm])))
      (is (nil? (get-in lib [:tracks intro :anlz])))
      (is (nil? (get-in lib [:tracks intro :artist])))
      (is (= 95000 (get-in lib [:tracks intro :duration-ms])) "a WAV at 1411 kbps"))
    (testing "a row of bad values reads as nils"
      (is (= {:title nil :artist nil :bpm nil :duration-ms nil :file-size nil :master-id nil}
             (select-keys (get-in lib [:tracks track07])
                          [:title :artist :bpm :duration-ms :file-size :master-id]))))
    (testing "content.length's unit is picked by the file size and bitrate"
      (let [length->ms #'onelibrary/length->ms]
        (is (= 637000 (length->ms 637 25492345 320)) "seconds")
        (is (= 637000 (length->ms 637000 25492345 320)) "milliseconds")
        (is (= 95000 (length->ms 95 nil nil)) "seconds without size or bitrate")
        (is (= 637000 (length->ms 637000 nil nil)) "over a day of seconds is ms")
        (is (nil? (length->ms 0 25492345 320)))))))

(deftest playlists-and-history-test
  (let [lib (onelibrary/read-onelibrary *stick*)]
    (is (= [{:id 3 :name "Gigs" :folder? true
             :children [{:id 12 :name "Friday" :folder? false :tracks [strobe innerbloom lights]}
                        {:id 13 :name "Saturday" :folder? false :tracks [innerbloom glue]}]}
            {:id 14 :name "Warm up" :folder? false :tracks [intro track07]}]
           (:playlists lib))
        "attribute 1 is a folder; parent 0 is the root; sequenceNo orders; unread tracks are dropped")
    (is (= [{:id 1 :name "HISTORY 001" :tracks [lights strobe]}
            {:id 2 :name "HISTORY 002" :tracks [glue]}]
           (:histories lib)))))

(deftest opens-a-copy-not-the-stick-test
  (testing "a stick whose rows are still in the -wal"
    (let [stick (fixture/temp-stick! :leave-wal? true)]
      (try
        (let [before (rekordbox-files stick)]
          (is (contains? before "exportLibrary.db-wal"))
          (Thread/sleep 20)
          (let [lib (onelibrary/read-onelibrary stick)]
            (is (= 6 (count (:tracks lib))) "the copy includes the -wal")
            (is (= 5 (count (mapcat :tracks (mapcat :children (:playlists lib)))))))
          (is (same-files? before (rekordbox-files stick))
              "no file on the stick is added, removed, touched or changed"))
        (testing "the main file alone has none of the rows"
          (let [bare (fixture/temp-stick!)]
            (try
              (io/copy (io/file stick onelibrary/db-path) (io/file bare onelibrary/db-path))
              (is (empty? (:tracks (onelibrary/read-onelibrary bare))))
              (finally (test-files/delete-tree! bare)))))
        (finally (test-files/delete-tree! stick)))))
  (testing "the temp copy is deleted"
    (let [tmp (io/file (System/getProperty "java.io.tmpdir"))
          copies #(set (filter (fn [^File f] (.startsWith (.getName f) "rekordbox-onelibrary"))
                               (.listFiles tmp)))
          before (copies)]
      (onelibrary/read-onelibrary *stick*)
      (is (= before (copies))))))

(deftest wrong-key-gives-clear-error-test
  (let [stick (fixture/temp-stick! :key "not-the-rekordbox-key")]
    (try
      (let [e (try (onelibrary/read-onelibrary stick) nil (catch clojure.lang.ExceptionInfo e e))]
        (is (some? e))
        (is (= :not-decryptable (:reason (ex-data e))))
        (is (re-find #"isn't encrypted with the rekordbox key" (ex-message e))))
      (finally (test-files/delete-tree! stick))))
  (testing "a stick with no OneLibrary"
    (let [e (try (onelibrary/read-onelibrary (System/getProperty "java.io.tmpdir")) nil
                 (catch clojure.lang.ExceptionInfo e e))]
      (is (= :not-found (:reason (ex-data e)))))))

(deftest reads-a-db-written-by-another-tool-test
  (testing "onelibrary-connect's fixture (better-sqlite3-multiple-ciphers, SQLCipher 4): the cipher settings agree"
    (let [lib (onelibrary/read-onelibrary "test-resources/rekordbox/onelibrary-connect")]
      (is (= 5 (count (:tracks lib))))
      (is (= {:title "Test Track" :artist "Test Artist" :bpm 128.0 :duration-ms 300000
              :usb-path "/Music/test.mp3"
              :anlz {:dat "/PIONEER/USBANLZ/P001/0001/ANLZ0000.DAT"
                     :ext "/PIONEER/USBANLZ/P001/0001/ANLZ0000.EXT"}}
             (select-keys (get-in lib [:tracks "t:/Music/test.mp3"])
                          [:title :artist :bpm :duration-ms :usb-path :anlz])))
      (is (= ["My Favorites" "DJ Sets" "Empty Playlist"] (map :name (:playlists lib))))
      (is (= ["Club Night" "Festival"] (map :name (:children (second (:playlists lib))))))
      (is (= 3 (count (:histories lib)))))))
