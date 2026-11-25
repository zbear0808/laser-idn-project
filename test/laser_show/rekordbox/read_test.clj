(ns laser-show.rekordbox.read-test
  "laser-show.rekordbox.read over the fixtures: the public export.pdb stick
   (test-resources/rekordbox/usb-pdb), a built OneLibrary stick
   (onelibrary-fixture) and the XML export."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.onelibrary-fixture :as fixture]
            [laser-show.rekordbox.read :as read])
  (:import [java.io File]
           [java.nio.file Files StandardCopyOption]
           [java.nio.file.attribute FileAttribute]))

(def ^:private pdb-stick "test-resources/rekordbox/usb-pdb")
(def ^:private demo-1 "t:/Contents/Loopmasters/UnknownAlbum/Demo Track 1.mp3")

(defn- temp-dir ^File []
  (.toFile (Files/createTempDirectory "rekordbox-read-test" (make-array FileAttribute 0))))

(defn- copy-tree! [^File from ^File to]
  (doseq [^File f (file-seq from)
          :when (.isFile f)
          :let [target (io/file to (str (.relativize (.toPath from) (.toPath f))))]]
    (io/make-parents target)
    (Files/copy (.toPath f) (.toPath target)
                ^"[Ljava.nio.file.CopyOption;" (into-array [StandardCopyOption/REPLACE_EXISTING]))))


(deftest usb-formats-test
  (is (= #{:pdb} (read/usb-formats pdb-stick)))
  (let [stick (fixture/temp-stick!)]
    (try
      (is (= #{:onelibrary} (read/usb-formats stick)))
      (finally (fixture/delete-tree! stick))))
  (let [empty-dir (temp-dir)]
    (try
      (is (= #{} (read/usb-formats empty-dir)))
      (finally (fixture/delete-tree! empty-dir)))))

(deftest reads-each-source-kind-test
  (testing "export.pdb only"
    (let [lib (read/read-source {:kind :usb :path pdb-stick})]
      (is (= #{:pdb} (get-in lib [:source :formats])))
      (is (contains? (:tracks lib) demo-1))
      (is (nil? (:warnings lib)))))
  (testing "OneLibrary only"
    (let [stick (fixture/temp-stick!)]
      (try
        (let [lib (read/read-source {:kind :usb :path stick})]
          (is (= #{:onelibrary} (get-in lib [:source :formats])))
          (is (seq (:tracks lib))))
        (finally (fixture/delete-tree! stick)))))
  (testing "XML"
    (let [lib (read/read-source {:kind :xml :path "test-resources/rekordbox/collection.xml"})]
      (is (= #{:xml} (get-in lib [:source :formats])))
      (is (seq (:tracks lib))))))

(deftest stick-with-both-libraries-merges-test
  (let [stick (fixture/temp-stick!)]
    (try
      (copy-tree! (io/file pdb-stick) stick)
      (let [lib (read/read-source {:kind :usb :path stick})
            pdb-only (read/read-source {:kind :usb :path pdb-stick})]
        (is (= #{:pdb :onelibrary} (get-in lib [:source :formats])))
        (testing "tracks from both libraries"
          (is (contains? (:tracks lib) demo-1))
          (is (< (count (:tracks pdb-only)) (count (:tracks lib)))))
        (testing "OneLibrary's playlists win"
          (is (not= (:playlists pdb-only) (:playlists lib)))))
      (finally (fixture/delete-tree! stick)))))

(deftest one-unreadable-library-gives-warning-test
  (let [stick (fixture/temp-stick! :key "not-the-rekordbox-key")]
    (try
      (copy-tree! (io/file pdb-stick) stick)
      (let [lib (read/read-source {:kind :usb :path stick})]
        (is (= #{:pdb} (get-in lib [:source :formats])))
        (is (= 1 (count (:warnings lib))))
        (is (re-find #"OneLibrary" (first (:warnings lib)))))
      (finally (fixture/delete-tree! stick)))))

(deftest no-library-gives-sentence-test
  (let [dir (temp-dir)]
    (try
      (let [e (try (read/read-source {:kind :usb :path dir}) nil
                   (catch clojure.lang.ExceptionInfo e e))]
        (is (= :not-found (:reason (ex-data e))))
        (is (re-find #"top folder" (ex-message e))))
      (finally (fixture/delete-tree! dir)))))

(deftest with-analysis-fills-playlist-tracks-test
  (let [lib (read/read-source {:kind :usb :path pdb-stick})
        playlist-id (:id (first (:playlists lib)))
        analysed (read/with-analysis lib playlist-id)
        horn "t:/Contents/UnknownArtist/UnknownAlbum/HORN.wav"]
    (testing "the playlist's tracks get a first downbeat and signature"
      (is (= 25 (get-in analysed [:tracks demo-1 :first-beat-ms])))
      (is (re-matches #"[0-9a-f]{40}" (get-in analysed [:tracks demo-1 :signature]))))
    (testing "tracks outside the playlist are untouched"
      (is (= (get-in lib [:tracks horn]) (get-in analysed [:tracks horn]))))
    (testing "XML libraries come back unchanged"
      (let [x (read/read-source {:kind :xml :path "test-resources/rekordbox/collection.xml"})]
        (is (= x (read/with-analysis x (:id (first (:playlists x))))))))))

(deftest readers-agree-on-fixture-test
  ;; The OneLibrary fixture holds collection.xml's tracks (onelibrary-fixture),
  ;; (its one untitled row is a deliberately bad one), so both readers must
  ;; give the same titles, artists, BPM and length (±1 s)
  (let [stick (fixture/temp-stick!)]
    (try
      (let [by-title (fn [lib] (into {} (comp (filter :title) (map (juxt :title identity))) (vals (:tracks lib))))
            o (by-title (read/read-source {:kind :usb :path stick}))
            x (by-title (read/read-source {:kind :xml :path "test-resources/rekordbox/collection.xml"}))]
        (is (seq o))
        (doseq [[title ot] o
                :let [xt (get x title)]]
          (testing title
            (is (some? xt))
            (is (= (:artist xt) (:artist ot)))
            (is (= (:bpm xt) (:bpm ot)))
            (is (<= (abs (- (:duration-ms xt 0) (:duration-ms ot 0))) 1000)))))
      (finally (fixture/delete-tree! stick)))))
