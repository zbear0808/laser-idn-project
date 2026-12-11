(ns laser-show.views.tabs.perform-test
  "The Perform tab's ● REC label: its texts for each recording state, and
   the count-in text while the show clock's tick counts the session in.
   And what the tab shows for a state, as descriptions (test-support.desc):
   the ZONE MAP and ZONE PATTERN rows when the show uses zones or patterns,
   in their place under the faders' meters, and the audience marks of the
   vibe that plays. Pressing the pads, their meters and the show lock are
   laser-show.ui-test.perform-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.tabs.perform :as perform]))

(deftest rec-texts-test
  (is (= {:text "● REC · Intro" :count-in-text "● COUNT-IN · Intro"}
         (perform/rec-texts {:state :recording :name "Intro"})))
  (is (= {:text "● FINISHING · Intro" :count-in-text nil}
         (perform/rec-texts {:state :stopping :name "Intro"})))
  (is (= {:text "" :count-in-text nil} (perform/rec-texts nil)) "no recording"))

(def ^:private recording
  {:session-id :s1 :count-in-at 68.0 :text "● REC · Intro" :count-in-text "● COUNT-IN · Intro"})

(deftest rec-text-test
  (testing "the tick names the session"
    (is (= "● COUNT-IN · Intro" (perform/rec-text {:recording {:session :s1 :state :count-in}} recording)))
    (is (= "● REC · Intro" (perform/rec-text {:recording {:session :s1 :state :recording}} recording))
        "its pass records, though the session keeps its count-in's beat"))
  (testing "before a tick names it: counting in while the session waits for its beat"
    (is (= "● COUNT-IN · Intro" (perform/rec-text {} recording)))
    (is (= "● COUNT-IN · Intro" (perform/rec-text {:recording {:session :s0 :state :recording}} recording)))
    (is (= "● REC · Intro" (perform/rec-text {} (assoc recording :count-in-at nil))) "no count-in"))
  (testing "finishing has no count-in text"
    (is (= "● FINISHING · Intro"
           (perform/rec-text {} (assoc recording :text "● FINISHING · Intro" :count-in-text nil))))))

(defn- perform-tab
  [state]
  (desc/main-window state :perform))

(defn- rows-in-order
  [tree]
  (filterv #{"vibe-meter-row" "zone-map-row" "pattern-row" "vibe-status"} (keep :id (desc/showing tree))))

(deftest map-row-shows-when-zones-are-used-test
  (let [s0 (desc/starter-state)]
    (testing "no zone anywhere: no ZONE MAP row"
      (is (not (desc/visible? (perform-tab s0) "zone-map-row"))))
    (testing "a cue draws into a zone: the row, one pad per map, under the meters and over the status line"
      (let [tree (perform-tab (assoc-in s0 [:chains :cue-chains [0 0] :items 0 :target] :zone/a))]
        (is (desc/visible? tree "zone-map-row"))
        (is (= 5 (count (desc/with-class (desc/by-id tree "zone-map-row") "zone-map-pad"))))
        (is (= ["vibe-meter-row" "zone-map-row" "vibe-status"] (rows-in-order tree)))))
    (testing "a column's default counts too"
      (is (desc/visible? (perform-tab (assoc-in s0 [:grid :column-targets] {3 :zone/b})) "zone-map-row")))))

(deftest pattern-row-shows-when-patterns-are-used-test
  (let [s0 (desc/starter-state)]
    (testing "no zone pattern anywhere: no ZONE PATTERN row"
      (is (not (desc/visible? (perform-tab s0) "pattern-row"))))
    (testing "a cue's pattern: the row and the map pads, under ZONE MAP, over the status line"
      (let [tree (perform-tab (assoc-in s0 [:chains :cue-chains [0 0] :zone-patterns]
                                    [(zone-patterns/preset-instance :alternate :cue)]))]
        (is (= 9 (count (desc/with-class (desc/by-id tree "pattern-row") "pattern-pad"))))
        (is (desc/visible? tree "zone-map-row") "a pattern moves pictures between zones: the map pads show too")
        (is (= ["vibe-meter-row" "zone-map-row" "pattern-row" "vibe-status"] (rows-in-order tree)))))
    (testing "a cell's, off, counts too"
      (is (desc/visible? (perform-tab (assoc-in s0 [:chains :effect-chains [1 1]]
                                            {:active? false :items [(zone-patterns/preset-instance :chase :cell)]}))
                         "pattern-row")))))

(deftest audience-badge-and-pad-mark-test
  (let [s0 (-> (desc/starter-state)
               (assoc-in [:chains :cue-chains [0 1]] {:items [{:type :preset :preset-id :circle}] :target :crowd})
               (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [[0 0] [0 1]]))
        allowed (desc/run s0 {:event/type :vibe/set-option :vibe :vibe-1 :key :allow-audience? :value true})]
    (testing "Shapes doesn't allow audience cells: its HIT pool's crowd cue never plays (V6)"
      (let [tree (perform-tab s0)]
        (is (not (desc/visible? tree "vibe-header-audience")))
        (is (not (desc/visible? tree "vibe-pad-hit-audience")))))
    (testing "allowed: the badge, and the mark on HIT, whose pool reaches the crowd, not ACCENT"
      (let [tree (perform-tab allowed)]
        (is (desc/visible? tree "vibe-header-audience"))
        (is (= "AUDIENCE ALLOWED" (:text (desc/by-id tree "vibe-header-audience"))))
        (is (desc/visible? tree "vibe-pad-hit-audience"))
        (is (not (desc/visible? tree "vibe-pad-accent-audience")))))
    (testing "another vibe: its own rule"
      (let [tree (perform-tab (desc/run allowed {:event/type :vibe/select :vibe :vibe-2}))]
        (is (not (desc/visible? tree "vibe-header-audience")))
        (is (not (desc/visible? tree "vibe-pad-hit-audience")))))))
