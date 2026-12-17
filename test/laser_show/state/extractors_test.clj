(ns laser-show.state.extractors-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]))

(deftest bpm-is-a-finite-positive-tempo-or-the-default-test
  (is (= 128.0 (ex/bpm {:timing {:bpm 128.0}})))
  (is (= 90.0 (ex/bpm {:timing {:bpm 90}})) "a long, as a double")
  (doseq [bad [nil ##NaN ##Inf ##-Inf "128" 0.0 -40.0]]
    (is (= domains/default-bpm (ex/bpm {:timing {:bpm bad}})) (pr-str bad)))
  (is (= domains/default-bpm (ex/bpm {})) "no timing at all"))

(defn- cue-rows [cells]
  (second (ex/grid-size {:grid {:cues (zipmap cells (repeatedly random-uuid))}})))

(deftest grid-rows-grow-with-content-test
  (is (= [8 4] (ex/grid-size {})) "no cues: 8 × 4")
  (is (= 4 (cue-rows (for [c (range 8)] [c 0]))) "row A full: still 4")
  (is (= 4 (cue-rows [[0 2]])) "a cue on row C: row D is the empty one")
  (is (= 5 (cue-rows [[3 3]])) "a cue on row D: an empty row E")
  (is (= 11 (cue-rows [[0 9]])))
  (is (= 26 (cue-rows [[0 24]])) "rows stop at Z")
  (is (= 26 (cue-rows [[0 25]])) "a cue on row Z: no row after it")
  (is (= 4 (cue-rows [[:not "a cell"]])) "a key that isn't [col row] counts for nothing")
  (is (= [8 5] (ex/cue-grid-size {[3 3] (random-uuid)})) "the layout alone sizes it"))

(deftest effects-grid-stays-eight-by-four-test
  (is (= [8 4] ex/effects-grid-size))
  (is (= [8 4] (ex/grid-size {:grid {:cues {} :effects {[0 3] (random-uuid)}}}))
      "effect cells don't grow the cue grid"))

(deftest project-folder-is-the-show-files-folder-test
  (is (nil? (ex/project-folder {})) "no file yet")
  (is (= (str (.getAbsoluteFile (java.io.File. "/shows/Club")))
         (ex/project-folder {:project {:current-file "/shows/Club/Club.zip"}}))))
