(ns laser-show.rekordbox.library-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.library :as library]))

(deftest first-downbeat-test
  (testing "the first beat with beat-in-bar 1"
    (is (= 25 (library/first-downbeat-ms [{:beat-in-bar 1 :ms 25} {:beat-in-bar 2 :ms 494}])))
    (is (= 1432 (library/first-downbeat-ms [{:beat-in-bar 2 :ms 494} {:beat-in-bar 3 :ms 963}
                                            {:beat-in-bar 4 :ms 1200} {:beat-in-bar 1 :ms 1432}
                                            {:beat-in-bar 2 :ms 1900}]))
        "a grid that starts mid-bar")
    (is (= 0 (library/first-downbeat-ms [{:beat-in-bar 1 :ms 0}]))
        "a downbeat at 0 ms is a downbeat, not a missing one"))
  (testing "nil when there is none"
    (is (nil? (library/first-downbeat-ms nil)))
    (is (nil? (library/first-downbeat-ms [])))
    (is (nil? (library/first-downbeat-ms [{:beat-in-bar 2 :ms 10} {:beat-in-bar 3 :ms 20}])))))

(deftest track-key-test
  (is (= "t:/Contents/a/b.mp3" (library/track-key "/Contents/a/b.mp3"))))

(def ^:private strobe-key "t:/Contents/deadmau5/Strobe.mp3")
(def ^:private only-pdb-key "t:/Contents/x/OnlyPdb.mp3")
(def ^:private only-onelib-key "t:/Contents/x/OnlyOnelib.mp3")

(def ^:private pdb
  {:source {:kind :usb :path "/Volumes/DJ" :formats #{:pdb}}
   :tracks {strobe-key {:title "Strobe (Original Mix)" :artist "deadmau5" :album nil
                        :genre "Progressive House" :key "Fm" :bpm 128.0 :duration-ms 637000
                        :isrc "CAU120900999" :master-id nil
                        :usb-path "/Contents/deadmau5/Strobe.mp3" :file-size 15300112
                        :anlz {:dat "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.DAT"
                               :ext "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.EXT"}}
            only-pdb-key {:title "Only pdb" :usb-path "/Contents/x/OnlyPdb.mp3"}}
   :playlists [{:id 12 :name "Friday (pdb)" :folder? false :tracks [strobe-key]}]
   :histories [{:id 1 :name "HISTORY 001" :tracks [strobe-key]}]})

(def ^:private onelib
  {:source {:kind :usb :path "/Volumes/DJ" :formats #{:onelibrary}}
   :tracks {strobe-key {:title "Strobe (Original Mix)" :artist "deadmau5"
                        :album "For Lack of a Better Name" :genre "Progressive House"
                        :key "Fm" :bpm 128.0 :duration-ms 637000
                        :isrc "CAU120900112" :master-id "123:4567"
                        :usb-path "/Contents/deadmau5/Strobe.mp3" :file-size 15300112
                        :anlz nil}
            only-onelib-key {:title "Only onelib" :usb-path "/Contents/x/OnlyOnelib.mp3"
                             :master-id "9:9"}}
   :playlists [{:id 7 :name "Friday" :folder? false :tracks [strobe-key only-onelib-key]}]
   :histories []})

(deftest merge-prefers-onelibrary-fields-test
  (let [merged (library/merge-libraries pdb onelib)
        strobe (get-in merged [:tracks strobe-key])]
    (testing "OneLibrary's ISRC and master ID win"
      (is (= "CAU120900112" (:isrc strobe)))
      (is (= "123:4567" (:master-id strobe))))
    (testing "export.pdb values are kept; only its nil fields are filled"
      (is (= "For Lack of a Better Name" (:album strobe)) "nil in export.pdb, filled")
      (is (= {:dat "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.DAT"
              :ext "/PIONEER/USBANLZ/P016/0000875E/ANLZ0000.EXT"}
             (:anlz strobe))
          "nil in OneLibrary doesn't erase export.pdb's"))
    (testing "an ISRC only export.pdb has is kept"
      (let [m (library/merge-libraries pdb (assoc-in onelib [:tracks strobe-key :isrc] nil))]
        (is (= "CAU120900999" (get-in m [:tracks strobe-key :isrc])))))
    (testing "tracks in one library only are kept as they are"
      (is (= (get-in pdb [:tracks only-pdb-key]) (get-in merged [:tracks only-pdb-key])))
      (is (= (get-in onelib [:tracks only-onelib-key]) (get-in merged [:tracks only-onelib-key])))
      (is (= 3 (count (:tracks merged)))))
    (testing "playlists: OneLibrary's when it has any; histories: export.pdb's when OneLibrary has none"
      (is (= (:playlists onelib) (:playlists merged)))
      (is (= (:histories pdb) (:histories merged)))
      (is (= (:playlists pdb) (:playlists (library/merge-libraries pdb (assoc onelib :playlists []))))))
    (testing ":formats is the union"
      (is (= {:kind :usb :path "/Volumes/DJ" :formats #{:pdb :onelibrary}} (:source merged))))
    (testing "either library may be nil"
      (is (= pdb (library/merge-libraries pdb nil)))
      (is (= onelib (library/merge-libraries nil onelib)))
      (is (nil? (library/merge-libraries nil nil))))))

(deftest whole-numbers-outside-a-long-are-nil-test
  (is (= [Long/MAX_VALUE Long/MIN_VALUE 2 -2] (map library/->long [Long/MAX_VALUE Long/MIN_VALUE 2.9 -2.9])))
  (doseq [x [(inc (bigint Long/MAX_VALUE)) (dec (bigint Long/MIN_VALUE)) 1e30 -1e30 ##NaN ##Inf ##-Inf]]
    (is (nil? (library/->long x)) (pr-str x))))
