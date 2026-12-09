(ns laser-show.views.perform-desc-test
  "What the Perform tab shows for a state, as descriptions (test-support.desc):
   the ZONE MAP and ZONE PATTERN rows when the show uses zones or patterns,
   in their place under the faders' meters, and the audience marks of the
   vibe that plays. Pressing the pads, their meters and the show lock are
   laser-show.ui-test.perform-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.root :as root]))

(defn- perform
  [state]
  (desc/render (desc/context (assoc-in state [:ui :active-tab] :perform)) {:fx/type root/main-layout}))

(defn- rows-in-order
  [tree]
  (filterv #{"vibe-meter-row" "zone-map-row" "pattern-row" "vibe-status"} (keep :id (desc/showing tree))))

(deftest map-row-shows-when-zones-are-used-test
  (let [s0 (desc/starter-state)]
    (testing "no zone anywhere: no ZONE MAP row"
      (is (not (desc/visible? (perform s0) "zone-map-row"))))
    (testing "a cue draws into a zone: the row, one pad per map, under the meters and over the status line"
      (let [tree (perform (assoc-in s0 [:chains :cue-chains [0 0] :items 0 :target] :zone/a))]
        (is (desc/visible? tree "zone-map-row"))
        (is (= 5 (count (desc/with-class (desc/by-id tree "zone-map-row") "zone-map-pad"))))
        (is (= ["vibe-meter-row" "zone-map-row" "vibe-status"] (rows-in-order tree)))))
    (testing "a column's default counts too"
      (is (desc/visible? (perform (assoc-in s0 [:grid :column-targets] {3 :zone/b})) "zone-map-row")))))

(deftest pattern-row-shows-when-patterns-are-used-test
  (let [s0 (desc/starter-state)]
    (testing "no zone pattern anywhere: no ZONE PATTERN row"
      (is (not (desc/visible? (perform s0) "pattern-row"))))
    (testing "a cue's pattern: the row and the map pads, under ZONE MAP, over the status line"
      (let [tree (perform (assoc-in s0 [:chains :cue-chains [0 0] :zone-patterns]
                                    [(zone-patterns/preset-instance :alternate :cue)]))]
        (is (= 9 (count (desc/with-class (desc/by-id tree "pattern-row") "pattern-pad"))))
        (is (desc/visible? tree "zone-map-row") "a pattern moves pictures between zones: the map pads show too")
        (is (= ["vibe-meter-row" "zone-map-row" "pattern-row" "vibe-status"] (rows-in-order tree)))))
    (testing "a cell's, off, counts too"
      (is (desc/visible? (perform (assoc-in s0 [:chains :effect-chains [1 1]]
                                            {:active? false :items [(zone-patterns/preset-instance :chase :cell)]}))
                         "pattern-row")))))

(deftest audience-badge-and-pad-mark-test
  (let [s0 (-> (desc/starter-state)
               (assoc-in [:chains :cue-chains [0 1]] {:items [{:type :preset :preset-id :circle}] :target :crowd})
               (assoc-in [:config :vibes :library :vibe-1 :hit :cells] [[0 0] [0 1]]))
        allowed (desc/run s0 {:event/type :vibe/set-option :vibe :vibe-1 :key :allow-audience? :value true})]
    (testing "Shapes doesn't allow audience cells: its HIT pool's crowd cue never plays (V6)"
      (let [tree (perform s0)]
        (is (not (desc/visible? tree "vibe-header-audience")))
        (is (not (desc/visible? tree "vibe-pad-hit-audience")))))
    (testing "allowed: the badge, and the mark on HIT, whose pool reaches the crowd, not ACCENT"
      (let [tree (perform allowed)]
        (is (desc/visible? tree "vibe-header-audience"))
        (is (= "AUDIENCE ALLOWED" (:text (desc/by-id tree "vibe-header-audience"))))
        (is (desc/visible? tree "vibe-pad-hit-audience"))
        (is (not (desc/visible? tree "vibe-pad-accent-audience")))))
    (testing "another vibe: its own rule"
      (let [tree (perform (desc/run allowed {:event/type :vibe/select :vibe :vibe-2}))]
        (is (not (desc/visible? tree "vibe-header-audience")))
        (is (not (desc/visible? tree "vibe-pad-hit-audience")))))))
