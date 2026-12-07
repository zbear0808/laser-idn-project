(ns laser-show.rekordbox.pdb-test
  "laser-show.rekordbox.pdb against the public test export in
   test-resources/rekordbox/usb-pdb (see its README.md). expected-pdb.edn
   holds what the export contains."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.pdb :as pdb])
  (:import [java.nio.charset StandardCharsets]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private usb-root "test-resources/rekordbox/usb-pdb")

(def ^:private expected
  (delay (edn/read-string (slurp (io/file "test-resources/rekordbox/expected-pdb.edn")))))

(def ^:private demo-1 "t:/Contents/Loopmasters/UnknownAlbum/Demo Track 1.mp3")
(def ^:private demo-2 "t:/Contents/Loopmasters/UnknownAlbum/Demo Track 2.mp3")
(def ^:private horn "t:/Contents/UnknownArtist/UnknownAlbum/HORN.wav")

(defn- temp-dir []
  (.toFile (Files/createTempDirectory "rekordbox-pdb-test" (make-array FileAttribute 0))))


(deftest reads-fixture-playlist-test
  (let [lib (pdb/read-pdb usb-root)]
    (testing "source"
      (is (= {:kind :usb :path usb-root :formats #{:pdb}} (:source lib))))
    (testing "every track, with the fields export.pdb has"
      (is (= (:tracks @expected) (:tracks lib))))
    (testing "the playlist tree, in tree order, with track keys in playlist order"
      (is (= (:playlists @expected) (:playlists lib)))
      (is (= [demo-1 demo-2] (:tracks (first (:playlists lib))))))
    (testing "no history on this export"
      (is (= [] (:histories lib))))
    (testing "tempo is BPM x 100; a track with no tempo has no BPM, not 0"
      (is (= 128.0 (get-in lib [:tracks demo-1 :bpm])))
      (is (nil? (get-in lib [:tracks horn :bpm]))))))

(deftest histories-and-tree-gaps-test
  (testing "crate-digger's 1-based entry lists (0 in slot 0) and unknown ids are dropped"
    (let [rows {:tracks {1 {:usb-path "/Contents/a.mp3"} 2 {:usb-path "/Contents/b.mp3"}}
                :tree {0 [{:id 5 :name "Set" :folder? false} nil {:id 6 :name "Empty" :folder? true}]}
                :playlists {5 [0 2 1 2 99]}
                :histories {2 [0 1] 1 [0 2 1]}
                :history-names {"HISTORY 001" 1 "HISTORY 002" 2}}
          lib (pdb/rows->library "/Volumes/DJ" rows)]
      (is (= [{:id 5 :name "Set" :folder? false
               :tracks ["t:/Contents/b.mp3" "t:/Contents/a.mp3" "t:/Contents/b.mp3"]}
              {:id 6 :name "Empty" :folder? true :children []}]
             (:playlists lib)))
      (is (= [{:id 1 :name "HISTORY 001" :tracks ["t:/Contents/b.mp3" "t:/Contents/a.mp3"]}
              {:id 2 :name "HISTORY 002" :tracks ["t:/Contents/a.mp3"]}]
             (:histories lib))))))

(deftest decode-isrc-test
  (testing "the ISRC as rekordbox stores it: 0x03, ASCII, NUL, read as UTF-16LE"
    (let [raw (byte-array (concat [3] (.getBytes "GBAYE0601498" StandardCharsets/US_ASCII) [0]))
          garbled (String. raw StandardCharsets/UTF_16LE)]
      (is (not= "GBAYE0601498" garbled))
      (is (= "GBAYE0601498" (pdb/decode-isrc garbled)))))
  (testing "plain and hyphenated ISRCs"
    (is (= "CAU120900112" (pdb/decode-isrc "CAU120900112")))
    (is (= "USRC17607839" (pdb/decode-isrc "US-RC1-76-07839"))))
  (testing "anything else is nil"
    (is (nil? (pdb/decode-isrc nil)))
    (is (nil? (pdb/decode-isrc "")))
    (is (nil? (pdb/decode-isrc "not an isrc")))))


(deftest first-downbeat-from-pqtz-test
  (let [lib (pdb/read-pdb usb-root)]
    (doseq [k [demo-1 demo-2]]
      (testing k
        (let [a (pdb/track-analysis usb-root (get-in lib [:tracks k]))
              want (get-in @expected [:analysis k])]
          (is (= (:first-beat-ms want) (:first-beat-ms a)))
          (is (= (:beat-count want) (count (:beats a))))
          (is (= (:first-beats want) (take 5 (:beats a))))
          (is (apply < (map :ms (:beats a))) "beats in track order"))))
    (testing "a PQTZ with no beats gives no downbeat"
      (let [a (pdb/track-analysis usb-root (get-in lib [:tracks horn]))]
        (is (= [] (:beats a)))
        (is (nil? (:first-beat-ms a)))))))

(deftest offline-signature-is-stable-test
  ;; Only stable and as recorded: whether it equals a CDJ's
  ;; SignatureFinder value is R0 k4, which needs hardware.
  (let [lib (pdb/read-pdb usb-root)
        sigs (into {}
                   (map (fn [[k t]] [k (:signature (pdb/track-analysis usb-root t))]))
                   (:tracks lib))]
    (is (every? #(re-matches #"[0-9a-f]{40}" %) (vals sigs)) "40 hex digits each")
    (is (= sigs (into {}
                      (map (fn [[k t]] [k (:signature (pdb/track-analysis usb-root t))]))
                      (:tracks (pdb/read-pdb usb-root))))
        "the same values on a second read")
    (is (= (count sigs) (count (set (vals sigs)))) "different tracks, different signatures")
    (is (= (into {} (map (fn [[k a]] [k (:signature a)])) (:analysis @expected)) sigs))
    (testing "title, artist and duration are part of it"
      (let [t (get-in lib [:tracks demo-1])
            sig #(:signature (pdb/track-analysis usb-root %))]
        (is (not= (sig t) (sig (assoc t :title "Demo Track 1 (Edit)"))))
        (is (not= (sig t) (sig (assoc t :artist nil))))
        (is (not= (sig t) (sig (assoc t :duration-ms 171000))))))))

(deftest bad-track-does-not-throw-test
  (let [lib (pdb/read-pdb usb-root)
        good (get-in lib [:tracks demo-1])
        dir (temp-dir)
        anlz-dir (io/file dir "PIONEER" "USBANLZ" "P000" "00000000")
        none {:first-beat-ms nil :beats nil :signature nil}]
    (try
      (.mkdirs anlz-dir)
      (spit (io/file anlz-dir "ANLZ0000.DAT") "this is not an ANLZ file")
      (spit (io/file anlz-dir "ANLZ0000.EXT") "")
      (testing "no analysis paths"
        (is (= none (pdb/track-analysis usb-root (dissoc good :anlz)))))
      (testing "files missing from the stick"
        (is (= none (pdb/track-analysis dir good))))
      (testing "corrupt and empty files"
        (is (= none (pdb/track-analysis dir (assoc good :anlz {:dat "/PIONEER/USBANLZ/P000/00000000/ANLZ0000.DAT"
                                                               :ext "/PIONEER/USBANLZ/P000/00000000/ANLZ0000.EXT"})))))
      (testing "a good grid without the .EXT file: beats, no signature"
        (let [a (pdb/track-analysis usb-root (assoc-in good [:anlz :ext] "/PIONEER/USBANLZ/nope.EXT"))]
          (is (= 25 (:first-beat-ms a)))
          (is (nil? (:signature a)))))
      (testing "a track with no duration: no signature"
        (is (nil? (:signature (pdb/track-analysis usb-root (dissoc good :duration-ms))))))
      (testing "a stick with no export.pdb is the one thing that throws"
        (is (thrown-with-msg? clojure.lang.ExceptionInfo #"No rekordbox library"
                              (pdb/read-pdb dir))))
      (finally
        (doseq [f (reverse (file-seq dir))] (.delete ^java.io.File f))))))
