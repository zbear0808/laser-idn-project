(ns laser-show.rekordbox.shows-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.rekordbox.shows :as shows]))

(def ^:private chains
  {[0 0] {:name "Opener" :editor-type :timeline :items []}
   [2 1] {:editor-type :timeline :items []}
   [3 3] {:name "Strobes" :editor-type :cue-chain :items [{:preset-id :circle}]}})

(deftest library-is-the-grid-timelines-test
  (is (= #{[0 0] [2 1]} (set (keys (shows/library {:chains {:cue-chains chains}})))))
  (is (= {} (shows/library {}))))

(deftest show-name-test
  (let [lib (shows/timeline-shows chains)]
    (is (= "Opener" (shows/show-name lib [0 0])))
    (is (= "Grid 3-2" (shows/show-name lib [2 1])) "unnamed: its cell, 1-based")
    (is (nil? (shows/show-name lib [3 3])) "not a timeline")
    (is (nil? (shows/show-name lib [9 9])))))
