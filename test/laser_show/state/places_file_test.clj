(ns laser-show.state.places-file-test
  "places.edn: the folders pinned in the cue browser (plans/2026-12-13-cue-browser/00-plan.md P3)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [laser-show.state.places-file :as places-file]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(deftest pin-unpin-round-trip-test
  (test-files/with-temp-dir "places-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "places.edn"))
            folders (-> []
                        (places-file/pin "/shows/Club")
                        (places-file/pin "/shows/Arena")
                        (places-file/pin "/shows/../shows/Club"))]
        (is (= ["/shows/Club" "/shows/Arena"] folders) "in pin order, each once, normalized")
        (is (= [] (places-file/read-file path)) "none yet")
        (is (contains? (places-file/write! path folders) :at))
        (is (= folders (places-file/read-file path)))
        (is (= {:folders folders} (edn/read-string (slurp path))) "plain EDN")
        (is (= ["/shows/Arena"] (places-file/unpin folders "/shows/Club")))))))

(deftest read-garbage-test
  (test-files/with-temp-dir "places-file-test"
    (fn [^File dir]
      (let [path (str (io/file dir "places.edn"))]
        (doseq [text ["{:folders" "[1 2]" "{:folders \"/a\"}" "{:folders [1]}" ""]]
          (spit path text)
          (is (= [] (places-file/read-file path)) (pr-str text)))))))
