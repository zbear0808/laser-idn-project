(ns laser-show.rekordbox.xml-test
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.xml :as xml])
  (:import [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(def ^:private fixture "test-resources/rekordbox/collection.xml")

(def ^:private strobe-key
  "x:/Users/dj/Music/deadmau5/For Lack of a Better Name/Strobe.mp3")

(def ^:private innerbloom-key
  "x:/Users/dj/Music/RÜFÜS DU SOL/Bloom + Remixes/Innerbloom (What So Not Remix).mp3")

(def ^:private lights-key "x:/Users/dj/Music/Lane 8/Brightest Lights/Brightest Lights.mp3")
(def ^:private intro-key "x:/Users/dj/Music/Tools/Intro Tool.wav")
(def ^:private glue-key "x:/Users/dj/Music/Bicep/Bicep/Glue.mp3")

(defn- ≈ [a b] (and a b (< (Math/abs (- (double a) (double b))) 1e-3)))

(deftest reads-tracks-and-tempo-test
  (let [lib (xml/read-xml fixture)]
    (testing "source"
      (is (= {:kind :xml :path fixture :formats #{:xml}} (:source lib))))
    (testing "every track with a Location; the one without is skipped"
      (is (= #{strobe-key lights-key innerbloom-key intro-key glue-key}
             (set (keys (:tracks lib))))))
    (testing "a fully tagged track"
      (is (= {:title "Strobe (Original Mix)" :artist "deadmau5"
              :album "For Lack of a Better Name" :genre "Progressive House" :key "Fm"
              :bpm 128.0 :duration-ms 637000 :isrc nil :master-id "xml:101"
              :usb-path nil :location "/Users/dj/Music/deadmau5/For Lack of a Better Name/Strobe.mp3"
              :file-size 25492345 :first-beat-ms 120.0 :anlz nil}
             (get-in lib [:tracks strobe-key]))))
    (testing "entities in attributes are decoded"
      (is (= "Breaks & Electronica" (get-in lib [:tracks glue-key :genre]))))
    (testing "an unanalysed track: no BPM, no grid, blank tags are nil"
      (let [t (get-in lib [:tracks intro-key])]
        (is (= "Intro Tool" (:title t)))
        (is (nil? (:bpm t)))
        (is (nil? (:first-beat-ms t)))
        (is (nil? (:artist t)))
        (is (nil? (:key t)))
        (is (= 95000 (:duration-ms t)))))
    (testing "histories are empty for XML"
      (is (= [] (:histories lib))))))

(deftest first-downbeat-battito-test
  (testing "Battito says how far into the bar the grid starts (4/4)"
    (doseq [[battito ms] [[1 120.0] [2 (+ 120 (* 3 468.75))] [3 (+ 120 (* 2 468.75))] [4 (+ 120 468.75)]]]
      (is (≈ ms (xml/first-downbeat-ms [{:inizio 0.12 :bpm 128.0 :metro "4/4" :battito battito}]))
          (str "Battito " battito))))
  (testing "3/4: Battito 2 is two beats from the downbeat"
    (is (≈ 1000.0 (xml/first-downbeat-ms [{:inizio 0.0 :bpm 120.0 :metro "3/4" :battito 2}]))))
  (testing "sections are taken in time order"
    (is (≈ 500.0 (xml/first-downbeat-ms [{:inizio 30.0 :bpm 120.0 :battito 1}
                                         {:inizio 0.5 :bpm 120.0 :battito 1}]))))
  (testing "the next section decides when it starts before the computed downbeat"
    (is (≈ 1428.571 (xml/first-downbeat-ms [{:inizio 0.0 :bpm 120.0 :metro "4/4" :battito 2}
                                            {:inizio 1.0 :bpm 140.0 :metro "4/4" :battito 4}]))
        "3 beats at 120 would pass 1.0 s, so 1 beat at 140 from there"))
  (testing "missing Battito or Metro means a 4/4 downbeat; no sections means nil"
    (is (≈ 250.0 (xml/first-downbeat-ms [{:inizio 0.25 :bpm 128.0}])))
    (is (nil? (xml/first-downbeat-ms [])))
    (is (nil? (xml/first-downbeat-ms [{:inizio nil :bpm 128.0}]))))
  (testing "the fixture tracks"
    (let [tracks (:tracks (xml/read-xml fixture))]
      (is (≈ 1033.607 (get-in tracks [lights-key :first-beat-ms])) "Battito 3 at 122 BPM: +2 beats")
      (is (≈ 486.538 (get-in tracks [glue-key :first-beat-ms])) "Battito 4 at 130 BPM: +1 beat")
      (is (≈ 211.0 (get-in tracks [innerbloom-key :first-beat-ms]))))))

(deftest playlist-tree-test
  (is (= [{:id 1 :name "Gigs" :folder? true
           :children [{:id 2 :name "Friday" :folder? false
                       :tracks [strobe-key innerbloom-key lights-key]}
                      {:id 3 :name "Saturday" :folder? false
                       :tracks [innerbloom-key glue-key]}]}
          {:id 4 :name "Warm up" :folder? false :tracks [intro-key]}]
         (:playlists (xml/read-xml fixture)))
      "ROOT isn't listed; KeyType 0 keys are TrackIDs, KeyType 1 keys are Locations; unknown keys are dropped"))

(deftest url-decodes-location-test
  (testing "percent-encoded UTF-8 and spaces; a literal + stays a plus"
    (is (contains? (:tracks (xml/read-xml fixture)) innerbloom-key)))
  (testing "Windows drive paths lose the leading slash"
    (is (= "C:/Users/dj/Music/A b.mp3"
           (xml/location->path "file://localhost/C:/Users/dj/Music/A%20b.mp3"))))
  (testing "file:/// URLs and malformed escapes"
    (is (= "/Music/x.mp3" (xml/location->path "file:///Music/x.mp3")))
    (is (= "/Music/100% Pure.mp3" (xml/location->path "file://localhost/Music/100% Pure.mp3")))
    (is (nil? (xml/location->path "")))))

(deftest rejects-external-entities-test
  (let [dir (Files/createTempDirectory "rekordbox-xxe" (make-array FileAttribute 0))
        secret (io/file (.toFile dir) "secret.txt")
        evil (io/file (.toFile dir) "evil.xml")]
    (try
      (spit secret "TOP-SECRET-CONTENTS")
      (spit evil (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                      "<!DOCTYPE DJ_PLAYLISTS [<!ENTITY xxe SYSTEM \"" (.toURI secret) "\">]>\n"
                      "<DJ_PLAYLISTS Version=\"1.0.0\"><COLLECTION Entries=\"1\">"
                      "<TRACK TrackID=\"1\" Name=\"x\" Location=\"file://localhost/a.mp3\">&xxe;</TRACK>"
                      "</COLLECTION><PLAYLISTS/></DJ_PLAYLISTS>"))
      (let [e (try (xml/read-xml evil) nil (catch clojure.lang.ExceptionInfo e e))]
        (is (some? e) "read-xml refuses the file")
        (is (= :doctype (:reason (ex-data e))))
        (is (= (str evil) (:path (ex-data e))))
        (is (not (str/includes? (str (ex-message e) (ex-data e)) "TOP-SECRET"))))
      (testing "a file that isn't rekordbox XML"
        (spit evil "<?xml version=\"1.0\"?><plist><dict/></plist>")
        (is (= :not-rekordbox
               (:reason (ex-data (try (xml/read-xml evil) nil (catch clojure.lang.ExceptionInfo e e)))))))
      (testing "a broken file gives a parse error, not a crash"
        (spit evil "<DJ_PLAYLISTS><COLLECTION>")
        (is (= :parse
               (:reason (ex-data (try (xml/read-xml evil) nil (catch clojure.lang.ExceptionInfo e e)))))))
      (finally
        (run! #(.delete ^java.io.File %) [secret evil (.toFile dir)])))))

(deftest numbers-past-the-long-range-read-as-missing-test
  (let [dir (Files/createTempDirectory "rekordbox-huge-numbers" (make-array FileAttribute 0))
        f (io/file (.toFile dir) "huge.xml")]
    (try
      (spit f (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                   "<DJ_PLAYLISTS Version=\"1.0.0\"><COLLECTION Entries=\"1\">"
                   "<TRACK TrackID=\"1\" Name=\"x\" Location=\"file://localhost/a.mp3\""
                   " AverageBpm=\"120\" TotalTime=\"200\" Size=\"1e300\">"
                   "<TEMPO Inizio=\"0.1\" Bpm=\"120\" Metro=\"1e300/4\" Battito=\"1e300\"/>"
                   "</TRACK></COLLECTION><PLAYLISTS/></DJ_PLAYLISTS>"))
      (let [track (get-in (xml/read-xml f) [:tracks "x:/a.mp3"])]
        (is (some? track) "read-xml reads the file rather than throw out of (long 1e300)")
        (is (= {:file-size nil :first-beat-ms 100.0}
               (select-keys track [:file-size :first-beat-ms]))
            "no size; a bar of 4 and the section's own beat, as for a missing Metro and Battito"))
      (finally
        (run! #(.delete ^java.io.File %) [f (.toFile dir)])))))

(deftest numbers-that-are-not-finite-read-as-missing-test
  (let [dir (Files/createTempDirectory "rekordbox-bad-numbers" (make-array FileAttribute 0))
        f (io/file (.toFile dir) "bad.xml")]
    (try
      (spit f (str "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                   "<DJ_PLAYLISTS Version=\"1.0.0\"><COLLECTION Entries=\"1\">"
                   "<TRACK TrackID=\"1\" Name=\"x\" Location=\"file://localhost/a.mp3\""
                   " AverageBpm=\"Infinity\" TotalTime=\"Infinity\" Size=\"NaN\">"
                   "<TEMPO Inizio=\"Infinity\" Bpm=\"NaN\" Metro=\"4/4\" Battito=\"1\"/>"
                   "</TRACK></COLLECTION><PLAYLISTS/></DJ_PLAYLISTS>"))
      (let [track (get-in (xml/read-xml f) [:tracks "x:/a.mp3"])]
        (is (some? track))
        (is (= {:bpm nil :duration-ms nil :file-size nil :first-beat-ms nil}
               (select-keys track [:bpm :duration-ms :file-size :first-beat-ms]))))
      (finally
        (run! #(.delete ^java.io.File %) [f (.toFile dir)])))))
