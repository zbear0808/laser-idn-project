(ns laser-show.routing.zone-routing-integration-test
  "Frames routed by target through generate-frames-by-zone, group effects
   applied across multiple zones, and a projector in multiple zones receiving
   their frames (routing.compose)."
  (:require
   [clojure.test :refer [deftest is testing use-fixtures]]
   [laser-show.animation.frame :as frame]
   [laser-show.animation.types :as t]
   [laser-show.routing.compose :as compose]
   [laser-show.routing.rig :as rig]
   [laser-show.services.frame-service :as frame-service]
   [laser-show.state.core :as state]
   [laser-show.state.domains :as domains]))

(defn setup-test-state
  "Set up minimal test state before each test."
  [f]
  (state/init-state! (domains/build-initial-state))
  (state/swap-state! assoc-in [:zone-groups] {:left {:id :left :name "Left"}
                                              :center {:id :center :name "Center"}
                                              :right {:id :right :name "Right"}})
  (f))

(use-fixtures :each setup-test-state)

(def ^:private timing-ctx
  {:accumulated-beats 0.0
   :accumulated-ms 0.0
   :phase-offset 0.0
   :effective-beats 0.0
   :time-ms 0
   :bpm 120.0
   :trigger-time 0})

(defn- circle [id & {:as more}]
  (merge {:id id :type :preset :enabled? true :preset-id :circle :params {:radius 0.3 :num-points 12} :effects []} more))

(deftest target-routing-table-test
  (doseq [[label cue expected]
          [["item target"
            {:items [(circle "p1" :target :left)]}
            #{:left}]
           ["cue fallback"
            {:target :center :items [(circle "p1")]}
            #{:center}]
           ["group override and inheritance"
            {:items [{:id "g1" :type :group :enabled? true :target :center :effects []
                      :items [(circle "c1" :target :right) (circle "c2")]}]}
            #{:center :right}]
           ["track folder inheritance and item override"
            {:tracks [{:id "f1" :type :group :target :left :items [{:id "t1" :type :track}]}]
             :items [(circle "i1" :track-id "t1") (circle "i2" :track-id "t1" :target :right)]}
            #{:left :right}]
           ["disabled item not drawn"
            {:target :left :items [(circle "on") (circle "off" :enabled? false :target :right)]}
            #{:left}]
           ["empty cue"
            {:items []}
            #{}]]]
    (testing label
      (let [frames-by-zone (frame-service/generate-frames-by-zone cue timing-ctx)]
        (is (= expected (set (keys frames-by-zone))))
        (is (every? #(pos? (count %)) (vals frames-by-zone)))))))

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
          frames-by-zone (frame-service/generate-frames-by-zone cue-chain timing-ctx)
          left-pts (filterv #(not (t/blanked? %)) (frame/->vectors (:left frames-by-zone)))
          right-pts (filterv #(not (t/blanked? %)) (frame/->vectors (:right frames-by-zone)))]
      (is (pos? (count left-pts)) "Left has visible points")
      (is (pos? (count right-pts)) "Right has visible points")
      (is (every? (fn [pt] (and (== 1.0 (nth pt 2)) (== 0.0 (nth pt 3)))) left-pts)
          "Group color effect applied to left partition")
      (is (every? (fn [pt] (and (== 1.0 (nth pt 2)) (== 0.0 (nth pt 3)))) right-pts)
          "Group color effect applied to right partition"))))

(deftest projector-multi-zone-concatenation-test
  (testing "Projector in multiple zones receives concatenated frames"
    (let [frames-by-zone (frame-service/generate-frames-by-zone
                          {:items [(circle "p1" :target :left) (circle "p2" :target :center)]}
                          timing-ctx)
          left-frame (:left frames-by-zone)
          center-frame (:center frames-by-zone)
          routing (rig/routing (rig/routing-inputs {:projectors {:proj {:zone-groups [:left :center]}}}))
          combined-frame (:frame (compose/projector-frame [{:cell [0 0] :zone-frames frames-by-zone}] routing :proj))]
      (is (pos? (count left-frame)))
      (is (pos? (count center-frame)))
      (is (>= (count combined-frame) (+ (count left-frame) (count center-frame)))))))
