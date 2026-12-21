(ns laser-show.routing.zone-routing-integration-test
  "Frames routed by target: each item, group and track of a cue sends its
   frame to its own :target, else to the one it inherits (its group's, its
   folder's, then the cue's). Under test:
   laser-show.services.frame-service/generate-frames-by-zone, and a laser
   in two groups receiving both their frames (routing.compose)."
  (:require
   [clojure.test :refer [deftest is testing use-fixtures]]
   [laser-show.animation.frame :as frame]
   [laser-show.animation.types :as t]
   [laser-show.routing.compose :as compose]
   [laser-show.routing.rig :as rig]
   [laser-show.services.frame-service :as frame-service]
   [laser-show.state.core :as state]
   [laser-show.state.domains :as domains]))

(def test-cue-chain-item-target
  "A cue whose one item targets :left."
  {:id "cue-chain-static"
   :name "Item target"
   :items [{:id "preset-1"
            :type :preset
            :name "Circle routed to left"
            :enabled? true
            :preset-id :circle
            :target :left
            :params {:radius 0.5 :num-points 32 :red 1.0 :green 0.0 :blue 0.0}
            :effects []}]})

(def test-cue-chain-cue-target
  "A cue targeting :center, its item with no target of its own."
  {:id "cue-chain-no-effect"
   :name "Cue target"
   :target :center
   :items [{:id "preset-default"
            :type :preset
            :name "Circle using the cue's target"
            :enabled? true
            :preset-id :circle
            :params {:radius 0.4 :num-points 24 :red 0.0 :green 0.0 :blue 1.0}
            :effects []}]})

(def test-cue-chain-multiple-items
  "A cue whose three items each target a group."
  {:id "cue-chain-multi"
   :name "Multiple Items Test"
   :items [{:id "preset-left"
            :type :preset
            :name "Circle for left"
            :enabled? true
            :preset-id :circle
            :target :left
            :params {:radius 0.3 :num-points 20 :red 1.0 :green 0.0 :blue 0.0}
            :effects []}
           {:id "preset-right"
            :type :preset
            :name "Square for right"
            :enabled? true
            :preset-id :square
            :target :right
            :params {:size 0.3 :num-points 12 :red 0.0 :green 1.0 :blue 0.0}
            :effects []}
           {:id "preset-center"
            :type :preset
            :name "Triangle for center"
            :enabled? true
            :preset-id :triangle
            :target :center
            :params {:size 0.3 :num-points 3 :red 0.0 :green 0.0 :blue 1.0}
            :effects []}]})

(def test-cue-chain-group-target
  "A group targeting :center: child 1 overrides it with :right, child 2
   inherits it."
  {:id "cue-chain-group"
   :name "Group target"
   :items [{:id "group-1"
            :type :group
            :name "Combined Shapes"
            :enabled? true
            :target :center
            :effects []
            :items [{:id "child-1"
                     :type :preset
                     :name "Circle going to :right"
                     :enabled? true
                     :preset-id :circle
                     :target :right
                     :params {:radius 0.3 :num-points 24 :red 1.0 :green 1.0 :blue 0.0}
                     :effects []}
                    {:id "child-2"
                     :type :preset
                     :name "Square"
                     :enabled? true
                     :preset-id :square
                     :params {:size 0.3 :num-points 12 :red 0.0 :green 1.0 :blue 1.0}
                     :effects []}]}]})

(defn setup-test-state
  "Set up minimal test state before each test."
  [f]
  (state/init-state! (domains/build-initial-state))
  (state/swap-state! assoc-in [:zone-groups] {:left {:id :left :name "Left"}
                                              :center {:id :center :name "Center"}
                                              :right {:id :right :name "Right"}})
  (f))

(use-fixtures :each setup-test-state)

(defn- render
  [cue-chain timing-ctx]
  (frame-service/generate-frames-by-zone cue-chain timing-ctx))

(defn make-timing-ctx
  "Create a timing context for a given beat position."
  [effective-beats]
  {:accumulated-beats effective-beats
   :accumulated-ms (* effective-beats 500.0)
   :phase-offset 0.0
   :effective-beats effective-beats
   :time-ms (long (* effective-beats 500.0))
   :bpm 120.0
   :trigger-time 0})

(deftest an-items-target-routes-its-frame-test
  (let [frames-by-zone (render test-cue-chain-item-target (make-timing-ctx 0.0))]
    (is (pos? (count (:left frames-by-zone))) ":left has the item's points")
    (is (nil? (:right frames-by-zone)))
    (is (nil? (:center frames-by-zone)))))

(deftest an-item-without-a-target-takes-the-cues-test
  (let [frames-by-zone (render test-cue-chain-cue-target (make-timing-ctx 0.0))]
    (is (pos? (count (:center frames-by-zone))) ":center, the cue's target")
    (is (nil? (:left frames-by-zone)))))

(deftest multiple-items-different-zones-test
  (let [frames-by-zone (render test-cue-chain-multiple-items (make-timing-ctx 0.0))]
    (is (pos? (count (:left frames-by-zone))))
    (is (pos? (count (:right frames-by-zone))))
    (is (pos? (count (:center frames-by-zone))))
    (is (not= (count (:left frames-by-zone)) (count (:right frames-by-zone)))
        "Different shapes should have different point counts")))

(deftest group-children-zone-override-and-inheritance-test
  (testing "Child can override the group's target while the other inherits it"
    (let [frames-by-zone (render test-cue-chain-group-target (make-timing-ctx 0.0))]
      (is (pos? (count (:center frames-by-zone))) ":center has child 2, inheriting the group's target")
      (is (pos? (count (:right frames-by-zone))) ":right has child 1's override")
      (is (not= (count (:right frames-by-zone)) (count (:center frames-by-zone)))
          "Different shapes should have different point counts")
      (is (nil? (:all frames-by-zone)) ":all is empty"))))

(deftest group-all-children-inherit-group-zone-test
  (testing "When no children specify a target, all inherit the group's"
    (let [cue-chain {:id "cue-chain-group-inherit"
                     :items [{:id "group-1"
                              :type :group
                              :enabled? true
                              :target :left
                              :effects []
                              :items [{:id "child-1"
                                       :type :preset
                                       :enabled? true
                                       :preset-id :circle
                                       :params {:radius 0.3 :num-points 24}}
                                      {:id "child-2"
                                       :type :preset
                                       :enabled? true
                                       :preset-id :square
                                       :params {:size 0.3 :num-points 12}}]}]}
          frames-by-zone (render cue-chain (make-timing-ctx 0.0))]
      (is (> (count (:left frames-by-zone)) 24) "Combined frame has both children plus blanking")
      (is (nil? (:all frames-by-zone)) ":all is empty")
      (is (nil? (:right frames-by-zone)) ":right is empty"))))

(deftest group-effects-applied-across-multiple-zones-test
  (testing "Group effects are applied to child frames even when partitioned across different zones"
    (let [cue-chain {:id "cue-chain-group-fx"
                     :items [{:id "group-1"
                              :type :group
                              :enabled? true
                              :effects [{:effect-id :set-color
                                         :enabled? true
                                         :params {:red 1.0 :green 0.0 :blue 0.0}}]
                              :items [{:id "child-1"
                                       :type :preset
                                       :enabled? true
                                       :preset-id :circle
                                       :target :left
                                       :params {:radius 0.3 :num-points 4 :red 0.0 :green 1.0 :blue 0.0}}
                                      {:id "child-2"
                                       :type :preset
                                       :enabled? true
                                       :preset-id :square
                                       :target :right
                                       :params {:size 0.3 :num-points 4 :red 0.0 :green 1.0 :blue 0.0}}]}]}
          frames-by-zone (render cue-chain (make-timing-ctx 0.0))
          left-pts (filterv #(not (t/blanked? %)) (frame/->vectors (:left frames-by-zone)))
          right-pts (filterv #(not (t/blanked? %)) (frame/->vectors (:right frames-by-zone)))]
      (is (pos? (count left-pts)) "Left has visible points")
      (is (pos? (count right-pts)) "Right has visible points")
      (is (every? (fn [pt] (and (== 1.0 (nth pt 2)) (== 0.0 (nth pt 3)))) left-pts)
          "Group color effect applied to left partition")
      (is (every? (fn [pt] (and (== 1.0 (nth pt 2)) (== 0.0 (nth pt 3)))) right-pts)
          "Group color effect applied to right partition"))))

(deftest track-folder-zone-inheritance-test
  (testing "A track in a folder inherits the folder's target"
    (let [cue-chain {:id "cue-chain-tracks"
                     :tracks [{:id "folder-1"
                               :name "Folder 1"
                               :type :group
                               :target :left
                               :items [{:id "track-1"
                                        :name "Track in Folder"
                                        :type :track}]}]
                     :items [{:id "item-1"
                              :type :preset
                              :enabled? true
                              :track-id "track-1"
                              :preset-id :circle
                              :params {:radius 0.3 :num-points 10}}]}
          frames-by-zone (render cue-chain (make-timing-ctx 0.0))]
      (is (pos? (count (:left frames-by-zone))) "Item on track inside folder-1 inherits :left")
      (is (nil? (:all frames-by-zone))))))

(deftest item-zone-overrides-track-zone-test
  (testing "An item's target beats its track's"
    (let [cue-chain {:id "cue-chain-override"
                     :tracks [{:id "track-1"
                               :name "Track 1"
                               :type :track
                               :target :left}]
                     :items [{:id "item-1"
                              :type :preset
                              :enabled? true
                              :track-id "track-1"
                              :target :right
                              :preset-id :circle
                              :params {:radius 0.3 :num-points 10}}]}
          frames-by-zone (render cue-chain (make-timing-ctx 0.0))]
      (is (contains? frames-by-zone :right) "Item's :right beats the track's :left")
      (is (nil? (:left frames-by-zone))))))

(deftest projector-multi-zone-concatenation-test
  (testing "Projector in multiple zones receives concatenated frames"
    (let [frames-by-zone (render test-cue-chain-multiple-items (make-timing-ctx 0.0))
          left-frame (:left frames-by-zone)
          center-frame (:center frames-by-zone)
          routing (rig/routing (rig/routing-inputs {:projectors {:proj {:zone-groups [:left :center]}}}))
          combined-frame (:frame (compose/projector-frame [{:cell [0 0] :zone-frames frames-by-zone}] routing :proj))]
      (is (pos? (count left-frame)))
      (is (pos? (count center-frame)))
      (is (>= (count combined-frame) (+ (count left-frame) (count center-frame)))))))

(deftest disabled-preset-excluded-test
  (testing "Disabled presets are excluded from frame generation"
    (let [cue-chain {:id "cue-chain-disabled-preset"
                     :target :left
                     :items [{:id "preset-enabled"
                              :type :preset
                              :enabled? true
                              :preset-id :circle
                              :params {:radius 0.5 :num-points 20 :red 1.0 :green 0.0 :blue 0.0}
                              :effects []}
                             {:id "preset-disabled"
                              :type :preset
                              :enabled? false
                              :preset-id :square
                              :target :right
                              :params {:size 0.5 :num-points 16}
                              :effects []}]}
          frames-by-zone (render cue-chain (make-timing-ctx 0.0))]
      (is (pos? (count (:left frames-by-zone))))
      (is (nil? (:right frames-by-zone)) ":right should be empty - disabled preset excluded"))))

(deftest empty-items-produces-no-frames-test
  (let [frames-by-zone (render {:id "empty-cue-chain" :items []} (make-timing-ctx 0.0))]
    (is (every? empty? (vals frames-by-zone)) "Empty cue chain should produce no frames")))
