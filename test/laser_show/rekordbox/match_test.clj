(ns laser-show.rekordbox.match-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.rekordbox.match :as match]))

(def strobe
  {:title "Strobe (Original Mix)" :artist "deadmau5" :album "For Lack of a Better Name"
   :genre "Progressive House" :key "Fm" :bpm 128.0 :duration-ms 637000
   :isrc "CAU120900112" :signature "a3f9c0" :usb-path "/Contents/deadmau5/Strobe.mp3"
   :file-size 15300112 :first-beat-ms 120.0})

(defn- show [& {:as kv}] (merge {:editor-type :timeline :items [] :tracks []} kv))

(deftest normalise-name-test
  (testing "lower case, \"(Original Mix)\" dropped"
    (is (= "strobe" (match/normalise-name "Strobe (Original Mix)")))
    (is (= "strobe" (match/normalise-name "Strobe")))
    (is (= "deadmau5" (match/normalise-name "Deadmau5")))
    (is (= "strobe radio edit" (match/normalise-name "Strobe (Radio Edit)"))
        "only the original mix is dropped"))
  (testing "accents"
    (is (= "cafe del mar" (match/normalise-name "Café del Mar")))
    (is (= "beyonce" (match/normalise-name "BEYONCÉ"))))
  (testing "feat. parts"
    (is (= "one more time" (match/normalise-name "One More Time (feat. Romanthony)")))
    (is (= "one more time" (match/normalise-name "One More Time [ft. Romanthony]")))
    (is (= "daft punk" (match/normalise-name "Daft Punk feat. Romanthony")))
    (is (= "daft punk" (match/normalise-name "Daft Punk featuring Romanthony")))
    (is (= "ghosts n stuff" (match/normalise-name "Ghosts 'n' Stuff feat. Rob Swire (Original Mix)")))
    (is (= "soft cell" (match/normalise-name "Soft Cell")) "\"ft\" inside a word stays"))
  (testing "punctuation and whitespace"
    (is (= "a b" (match/normalise-name "  A &  B ")))
    (is (= "strobe" (match/normalise-name "Strobe - Original Mix")))
    (is (= "" (match/normalise-name nil))))
  (testing "base-title drops the version"
    (is (= "strobe" (match/base-title "Strobe (Radio Edit)")))
    (is (= "strobe" (match/base-title "Strobe - Club Mix")))
    (is (= "strobe" (match/base-title "Strobe [Extended Mix]")))))

(deftest match-order-test
  (testing "ISRC, then signature, then name and duration"
    (is (= {:status :matched :show-id :s1 :by :isrc}
           (match/match-track {:s1 (show :show/track {:isrc "CAU120900112"})} strobe)))
    (is (= {:status :matched :show-id :s1 :by :signature}
           (match/match-track {:s1 (show :show/track {:signature "a3f9c0"})
                               :s2 (show :show/track {:isrc "CAU120900112"})}
                              strobe))
        "signature first")
    (is (= {:status :matched :show-id :s1 :by :name+duration}
           (match/match-track {:s1 (show :show/track {:title "Strobe" :artist "Deadmau5" :duration-ms 636400})}
                              strobe)))
    (is (= {:status :suggested :show-id :s1 :by :name}
           (match/match-track {:s1 (show :show/track {:title "Strobe (Radio Edit)" :artist "deadmau5" :duration-ms 214000})}
                              strobe)))
    (is (= {:status :ambiguous :by :name+duration :candidates [:s1 :s2]}
           (match/match-track {:s2 (show :show/track {:title "Strobe" :artist "deadmau5" :duration-ms 637000})
                               :s1 (show :show/track {:title "Strobe" :artist "deadmau5" :duration-ms 637000})}
                              strobe)))
    (is (= {:status :suggested :show-id :s3 :by :show-name}
           (match/match-track {:s3 (show :name "strobe" :show/info {:artist "deadmau5"})} strobe))))
  (testing "master id, between ISRC and names"
    (is (= {:status :matched :show-id :s2 :by :master-id}
           (match/match-track {:s1 (show :show/track {:title "Strobe" :artist "deadmau5" :duration-ms 637000})
                               :s2 (show :show/track {:master-id "123:4567"})}
                              (assoc strobe :master-id "123:4567")))))
  (testing "ISRC ignores case and hyphens"
    (is (= :isrc (:by (match/match-track {:s1 (show :show/track {:isrc "ca-u12-09-00112"})} strobe)))))
  (testing "2 s is the edge for name + duration"
    (let [at (fn [ms] (match/match-track {:s1 (show :show/track {:title "Strobe" :artist "deadmau5" :duration-ms ms})} strobe))]
      (is (= :matched (:status (at 639000))))
      (is (= :suggested (:status (at 639001))))))
  (testing "a renamed show still matches by its identity, not its :name"
    (is (= {:status :matched :show-id :s1 :by :isrc}
           (match/match-track {:s1 (show :name "Opener — strobes" :show/track {:isrc "CAU120900112"})} strobe))))
  (testing "a show with an identity isn't matched by its :name"
    (is (= {:status :none}
           (match/match-track {:s1 (show :name "Strobe" :show/track {:isrc "OTHER" :title "Ghosts"})} strobe))))
  (testing "show name with a different artist"
    (is (= {:status :none}
           (match/match-track {:s3 (show :name "Strobe" :show/info {:artist "Someone Else"})} strobe)))
    (is (= {:status :suggested :show-id :s3 :by :show-name}
           (match/match-track {:s3 (show :name "Strobe")} strobe))
        "no artist on the show: title alone suggests"))
  (testing "nothing"
    (is (= {:status :none} (match/match-track {} strobe)))
    (is (= {:status :none} (match/match-track {:s1 (show :name "Ghosts")} strobe))))
  (testing "a track with no title never matches by name"
    (is (= {:status :none} (match/match-track {:s1 (show :name "")} {:artist "x"})))))

(deftest never-stores-rekordbox-id-test
  (let [track (assoc strobe :id 875 :rekordbox-id 875 :anlz {:dat "/PIONEER/USBANLZ/x.DAT"})
        id (match/track-identity track)]
    (is (= {:title "Strobe (Original Mix)" :artist "deadmau5" :duration-ms 637000
            :isrc "CAU120900112" :signature "a3f9c0" :usb-path "/Contents/deadmau5/Strobe.mp3"
            :file-size 15300112}
           id))
    (is (not-any? #{875} (vals id)))
    (is (= {:title "x"} (match/track-identity {:title "x" :isrc "" :artist nil})) "blank fields are left out")))

(deftest ambiguous-is-not-auto-picked-test
  (let [shows {[0 0] (show :show/track {:isrc "CAU120900112"})
               [1 0] (show :show/track {:isrc "CAU120900112"})}
        library {:tracks {"t1" strobe} :playlists [{:id 1 :name "Friday" :tracks ["t1"]}]}
        [row] (match/match-playlist shows library 1)]
    (is (= {:status :ambiguous :by :isrc :candidates [[0 0] [1 0]]} (:match row)))
    (is (nil? (:choice row)))
    (testing "two suggestions are ambiguous too"
      (is (= :ambiguous (:status (match/match-track {:a (show :name "Strobe") :b (show :name "strobe")} strobe)))))))

(deftest one-show-per-import-test
  (let [radio (assoc strobe :title "Strobe (Radio Edit)" :duration-ms 214000 :isrc "CAU120900199"
                     :signature "b00" :usb-path "/Contents/Strobe radio.mp3")
        ghosts {:title "Ghosts 'n' Stuff" :artist "deadmau5" :duration-ms 300000 :bpm 128.0}
        shows {:s1 (show :show/track {:title "Strobe" :artist "deadmau5" :duration-ms 637000})}
        library {:tracks {"strobe" strobe "strobe-copy" (assoc strobe :usb-path "/Contents/copy.mp3")
                          "radio" radio "ghosts" ghosts}
                 :playlists [{:id 1 :name "Set" :tracks ["strobe" "strobe-copy" "radio" "ghosts" "ghosts" "gone"]}]}
        rows (match/match-playlist shows library 1)]
    (is (= [0 1 2 3 4] (mapv :index rows)) "a key missing from the library is left out")
    (is (= [{:show-id :s1} nil nil :new :skip] (mapv :choice rows)))
    (testing "the first claim wins; a later match to the same show becomes a suggestion"
      (is (= {:status :matched :show-id :s1 :by :name+duration} (:match (rows 0))))
      (is (= {:status :suggested :show-id :s1 :by :name+duration :claimed-by 0} (:match (rows 1)))))
    (testing "a name-only suggestion isn't chosen"
      (is (= {:status :suggested :show-id :s1 :by :name} (:match (rows 2)))))
    (testing "a track listed twice gets one new show"
      (is (= 3 (:duplicate-of (rows 4)))))
    (is (= 0 (match/claimed-by rows :s1)))
    (is (nil? (match/claimed-by rows :s2)))
    (is (= 1 (count (filter #(= {:show-id :s1} (:choice %)) rows))))))

(deftest match-playlist-searches-folders-test
  (let [library {:tracks {"t1" strobe}
                 :playlists [{:id 3 :name "Gigs" :folder? true
                              :children [{:id 4 :name "2026" :folder? true
                                          :children [{:id 12 :name "Friday" :tracks ["t1"]}]}]}]
                 :histories [{:id 1 :name "HISTORY 001" :tracks ["t1" "t1"]}]}]
    (is (= ["t1"] (mapv :track-key (match/match-playlist {} library 12))) "nested two folders deep")
    (is (= [:new] (mapv :choice (match/match-playlist {} library 12))))
    (is (= 2 (count (match/match-playlist {} library 1))) "histories are found by id too")
    (is (= 2 (count (match/match-playlist {} library [:history 1]))))
    (is (empty? (match/match-playlist {} library [:history 12])) "[:history id] looks at histories only")
    (is (empty? (match/match-playlist {} library 3)) "a folder has no tracks of its own")
    (is (empty? (match/match-playlist {} library 99)))
    (is (= {:id 12 :name "Friday" :tracks ["t1"]} (match/find-playlist library 12)))))
