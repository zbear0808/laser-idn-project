(ns laser-show.animation.cue-chains-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-chains :as cue-chains]
            [laser-show.animation.presets :as presets]))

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
