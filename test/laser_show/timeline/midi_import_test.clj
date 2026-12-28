(ns laser-show.timeline.midi-import-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.midi-sequence :as midi-sequence]
            [laser-show.timeline.midi-import :as midi-import]
            [laser-show.timeline.takes :as takes])
  (:import [javax.sound.midi Sequence]))

(defn- spans [track]
  (mapv (juxt :name :timeline/start :timeline/duration) (:notes track)))

(defn- read-one [& events]
  (midi-import/read-sequence (midi-sequence/midi-sequence [events])))

(deftest note-name-test
  (is (= ["C-1" "C2" "C#4" "C4" "G9"] (mapv midi-import/note-name [0 36 61 60 127]))))

(deftest notes-are-in-beats-whatever-the-tempo-test
  (let [notes [[:name "Kick"] [:on 0 9 36 110] [:on 240 9 36 0] [:on 960 9 38 90] [:off 1440 9 38]]
        at (fn [tempo] (midi-import/read-sequence (midi-sequence/midi-sequence [[[:tempo tempo]] notes])))]
    (is (= {:tracks [{:name "Kick"
                      :notes [{:name "C2" :timeline/start 0.0 :timeline/duration 0.5 :midi {:note 36 :channel 9 :velocity 110}}
                              {:name "D2" :timeline/start 2.0 :timeline/duration 1.0 :midi {:note 38 :channel 9 :velocity 90}}]}]
            :unclosed 0}
           (at 500000))
        "a note on at velocity 0 ends a note, and a track without notes is left out")
    (is (= (at 500000) (at 300000)) "the file's tempo changes nothing")))

(deftest overlapping-notes-of-one-pitch-end-in-order-test
  (is (= [["C4" 0.0 1.0] ["C4" 0.5 1.0]]
         (spans (first (:tracks (read-one [:on 0 0 60 100] [:on 240 0 60 100] [:off 480 0 60] [:off 720 0 60]))))))
  (testing "one pitch on two channels is two notes"
    (is (= [["C4" 0.0 2.0] ["C4" 0.0 1.0]]
           (spans (first (:tracks (read-one [:on 0 0 60 100] [:on 0 1 60 100] [:off 480 1 60] [:off 960 0 60]))))))))

(deftest short-and-unclosed-notes-test
  (is (= [["C4" 1.0 takes/min-clip-length]]
         (spans (first (:tracks (read-one [:on 480 0 60 100] [:off 485 0 60]))))))
  (let [{:keys [tracks unclosed]} (read-one [:on 480 0 64 100] [:on 960 0 60 100] [:off 1920 0 60] [:off 1920 0 72])]
    (is (= [["E4" 1.0 3.0] ["C4" 2.0 2.0]] (spans (first tracks))) "to the end of the file")
    (is (= 1 unclosed))))

(deftest tracks-without-a-name-are-numbered-as-in-the-file-test
  (is (= ["Track 2" "Lead"]
         (mapv :name (:tracks (midi-import/read-sequence
                               (midi-sequence/midi-sequence [[[:name "Empty"]]
                                                             [[:on 0 0 60 100] [:off 480 0 60]]
                                                             [[:name " Lead "] [:on 0 0 60 100] [:off 480 0 60]]])))))))

(deftest smpte-timing-is-refused-test
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"SMPTE"
                        (midi-import/read-sequence (midi-sequence/midi-sequence Sequence/SMPTE_30 [])))))
