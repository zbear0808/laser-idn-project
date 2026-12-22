(ns laser-show.services.reproduction-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.animation.frame :as frame]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.animation.types :as t]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]))

(use-fixtures :each (fn [f] (state/init-state! (domains/build-initial-state)) (f)))

(defn validate-point [idx pt]
  (let [x (nth pt t/X)
        y (nth pt t/Y)
        r (nth pt t/R)
        g (nth pt t/G)
        b (nth pt t/B)]
    (when (or (Double/isNaN x) (Double/isInfinite x)
              (Double/isNaN y) (Double/isInfinite y)
              (Double/isNaN r) (Double/isInfinite r)
              (Double/isNaN g) (Double/isInfinite g)
              (Double/isNaN b) (Double/isInfinite b))
      (str "Point " idx " has invalid values: " pt))))

(deftest reproduction-test
  (testing "Reproduce user scenario"
    (let [track-id #uuid "00000000-0000-0000-0000-000000000001"
          cue-chain
          {:type :cue-chain-items,
           :tracks [{:id track-id, :name "Track 1"}]
           :items
           [{:type :group,
             :id #uuid "e99e1510-227b-43b0-b311-83f723561f50",
             :name "New Group",
             :track-id track-id
             :items
             [{:type :preset,
               :id #uuid "2471b1ef-70e0-4534-b475-9b19056d9da8",
               :preset-id :spiral,
               :params
               {:red 1.0, :green 1.0, :blue 1.0, :turns 3, :start-radius 0.1, :end-radius 0.5, :num-points 128},
               :effects []
               :enabled? true}
              {:type :preset,
               :id #uuid "efadfc75-bb9b-42dc-8b16-f25eb21613aa",
               :preset-id :triangle,
               :params
               {:red 1.0, :green 1.0, :blue 1.0, :size 0.5, :num-points 21},
               :effects [],
               :enabled? true}
              {:type :preset,
               :id #uuid "234a18e5-5e35-4dec-8026-ac3982c5db1c",
               :preset-id :star,
               :params
               {:red 1.0, :green 1.0, :blue 1.0, :spikes 5, :outer-radius 0.5, :inner-radius 0.25, :num-points 8},
               :effects [],
               :enabled? true}],
             :enabled? true,
             :collapsed? false,
             :effects []}]}

          bpm 120.0
          timing-ctx {:accumulated-beats 2.0 :accumulated-ms 1000.0 :phase-offset 0.0 :effective-beats 2.0
                      :time-ms 1000 :bpm bpm :trigger-time 0}

          full-cue-chain {:items (:items cue-chain) :tracks (:tracks cue-chain)}

          frames-by-zone (frame-service/generate-frames-by-zone full-cue-chain timing-ctx)
          drawn (get frames-by-zone :all)
          generated-frame (frame/->vectors drawn)]

      (is (frame/frame? drawn))
      (is (seq generated-frame))

      (println "Generated frame count:" (count generated-frame))

      (doseq [[idx pt] (map-indexed vector generated-frame)]
        (is (nil? (validate-point idx pt)) (str "Invalid point found: " (validate-point idx pt))))

      (let [star-start-idx 195
            star-points (if (> (count generated-frame) star-start-idx)
                          (subvec generated-frame star-start-idx)
                          [])]
        (println "Star segment count:" (count star-points))

        (doseq [[i pt] (map-indexed vector (take 10 star-points))]
          (println (str "Star Pt " i ": " pt)))

        (let [visible-star-points (filter #(not (t/blanked? %)) star-points)]
          (println "Visible star points count:" (count visible-star-points)))))))
