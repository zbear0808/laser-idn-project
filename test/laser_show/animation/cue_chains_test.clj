(ns laser-show.animation.cue-chains-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.presets :as presets]
            [laser-show.state.domains :as domains]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.shows :as shows]))

(deftest timeline-cue?-test
  (testing "returns false for nil or non-map"
    (is (false? (cue-chains/timeline-cue? nil)))
    (is (false? (cue-chains/timeline-cue? [])))
    (is (false? (cue-chains/timeline-cue? "string"))))

  (testing "returns false for standard cue chain without timeline features"
    (is (false? (cue-chains/timeline-cue? {})))
    (is (false? (cue-chains/timeline-cue? {:items [{:preset-id :circle}]})))
    (is (false? (cue-chains/timeline-cue? {:editor-type :cue-chain
                                          :items [{:preset-id :circle}]}))))

  (testing "returns true when explicitly marked with :editor-type :timeline"
    (is (true? (cue-chains/timeline-cue? {:editor-type :timeline})))
    (is (true? (cue-chains/timeline-cue? {:editor-type :timeline :items []}))))

  (testing "returns true when :tracks is present"
    (is (true? (cue-chains/timeline-cue? {:tracks [{:id "t1" :type :track}]}))))

  (testing "returns true when items contain timeline keys"
    (is (true? (cue-chains/timeline-cue? {:items [{:preset-id :circle :timeline/start 1.0}]})))
    (is (true? (cue-chains/timeline-cue? {:items [{:preset-id :circle :timeline/duration 2.0}]})))
    (is (true? (cue-chains/timeline-cue? {:items [{:preset-id :circle :track-id "t1"}]}))))

  (testing "respects explicit :editor-type :cue-chain override"
    (is (false? (cue-chains/timeline-cue? {:editor-type :cue-chain
                                          :tracks [{:id "t1" :type :track}]})))))

(deftest grid-content-names-an-ilda-file-test
  (let [clip {:type :preset :preset-id :ilda :params {:file {:sha "abc" :name "GHOST.ild" :frames 916}}}]
    (is (= "GHOST.ild" (:first-label (cue-chains/grid-content {:items [clip {:type :preset :preset-id :circle}]}))))
    (is (not (contains? (cue-chains/grid-content {:items [{:type :preset :preset-id :circle} clip]}) :first-label)))
    (is (not (contains? (cue-chains/grid-content {:items [(assoc-in clip [:params :file] nil)]}) :first-label)))))

(deftest item-name-test
  (is (= "GHOST.ild" (presets/item-name {:type :preset :preset-id :ilda :params {:file {:sha "a" :name "GHOST.ild"}}})))
  (is (= "ILDA file" (presets/item-name {:type :preset :preset-id :ilda :params {:file nil}})))
  (is (= "Circle" (presets/item-name {:preset-id :circle :params {:file {:name "x.ild"}}})))
  (is (nil? (presets/item-name {:preset-id :gone}))))

(deftest grid-content-quotes-a-texts-words-test
  (is (= "“DROP”" (:first-label (cue-chains/grid-content {:items [(cue-chains/create-preset-instance :text {:params {:text "DROP"}})]}))))
  (is (= "“LASER”" (:first-label (cue-chains/grid-content {:items [(cue-chains/create-preset-instance :text)]}))) "a new one says its default")
  (is (= "“LASER”" (:first-label (cue-chains/grid-content {:items [{:type :preset :preset-id :text :params {:text 7}}]})))
      "text it can't read: what it draws, the default")
  (is (= "“café”" (:first-label (cue-chains/grid-content {:items [{:type :preset :preset-id :text :params {:text "café😀"}}]})))
      "a file's text as it draws it: in NewStroke, with no :font")
  (is (= "“cafe”" (:first-label (cue-chains/grid-content {:items [{:type :preset :preset-id :text :params {:text "café😀" :font :simplex}}]})))
      "and in Simplex"))

(defn- walked-items
  [walks]
  (reify clojure.lang.Seqable
    (seq [_] (swap! walks inc) (seq [{:preset-id :circle}]))))

(deftest grid-cue-is-not-a-timeline-cue-without-a-scan-test
  (let [walks (atom 0)
        cue {:items (walked-items walks)}
        id #uuid "00000000-0000-0000-0000-00000000c0e1"
        state (assoc-in (domains/build-initial-state) (conj (grid/chains-path :cues) id) cue)]
    (is (false? (playback/chases? cue)))
    (is (false? (playback/chases-mtc? cue)))
    (is (false? (playback/chases-djlink? cue)))
    (is (= 128.0 (playback/cue-bpm cue 128.0)))
    (is (= {} (shows/playable-shows state)))
    (is (zero? @walks) "no chase and no locked tempo: its items are never looked at")
    (testing "the same answers when the keys are there"
      (let [mtc {:items [{:preset-id :circle :timeline/start 0.0}] :timeline/chase :mtc :timeline/tempo-bpm 90.0}
            grid-mtc (assoc mtc :items [{:preset-id :circle}])]
        (is (true? (playback/chases? mtc)))
        (is (true? (playback/chases-mtc? mtc)))
        (is (false? (playback/chases-djlink? mtc)))
        (is (true? (playback/chases-djlink? (assoc mtc :timeline/chase :djlink))))
        (is (= 90.0 (playback/cue-bpm mtc 128.0)))
        (is (false? (playback/chases? grid-mtc)) "a grid cue's chase key alone isn't a chase")
        (is (= 128.0 (playback/cue-bpm grid-mtc 128.0)) "nor its tempo")
        (is (= 128.0 (playback/cue-bpm (assoc mtc :timeline/tempo-bpm ##Inf) 128.0)))
        (is (= #{(grid/cue-key id)}
               (set (keys (shows/playable-shows (assoc-in state (conj (grid/chains-path :cues) id) mtc))))))))))
