(ns laser-show.animation.place-test
  "A point's place (animation.place/place-fn), the one definition every
   per-point modulator, Spread's Across and the spatial keyframe drivers
   read: an input → output table, and each reader agrees with it."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.place :as place]))

(defn- place-close? [a b] (< (Math/abs (- (double a) (double b))) 1e-12))

(def ^:private place-table
  [[:points nil 5 [0.0 0.0 0] 0.0]
   [:points nil 5 [0.0 0.0 2] 0.5]
   [:points nil 5 [0.0 0.0 4] 1.0]
   [:points nil 1 [0.0 0.0 0] 0.0]
   [:points nil 0 [0.0 0.0 0] 0.0]
   [:x nil 5 [-1.0 0.3 0] 0.0]
   [:x nil 5 [0.5 0.3 0] 0.75]
   [:y nil 5 [0.3 -0.5 0] 0.25]
   [:radius true 5 [1.0 1.0 0] 1.0]
   [:radius true 5 [1.0 0.0 0] (/ 1.0 (Math/sqrt 2.0))]
   [:radius false 5 [0.6 0.0 0] 0.6]
   [:radius false 5 [1.0 1.0 0] 1.0]
   [:radius nil 5 [0.0 0.0 0] 0.0]
   [:angle nil 5 [1.0 0.0 0] 0.0]
   [:angle nil 5 [0.0 1.0 0] 0.25]
   [:angle nil 5 [-1.0 0.0 0] 0.5]
   [:angle nil 5 [0.0 -1.0 0] 0.75]
   [:nonesuch nil 5 [0.0 0.0 4] 1.0]])

(deftest place-by-kind-test
  (doseq [[kind normalize? n [x y idx] expected] place-table]
    (is (place-close? expected ((place/place-fn kind normalize? n) x y idx)) (pr-str kind normalize? n x y idx))))

(deftest every-reader-reads-the-one-place-test
  (let [pts [[0.3 -0.8 1] [-0.5 0.5 2] [0.9 0.1 3] [-0.2 -0.7 0] [1.0 1.0 4]]]
    (testing "each per-point modulator from 0 to 1, Radial with and without Normalize"
      (doseq [[type kind normalize?] [[:point-index :points nil] [:pos-x :x nil] [:pos-y :y nil]
                                      [:radial :radius true] [:radial :radius false] [:angle :angle nil]]
              [x y idx] pts]
        (is (= ((place/place-fn kind normalize? 5) x y idx)
               ((mod/compile-per-point-modulator {:type type :min 0.0 :max 1.0 :normalize? normalize?} 5 nil) x y idx))
            (pr-str type normalize? x y))))
    (testing "each spatial keyframe driver, from its context"
      (doseq [[driver normalize?] [[:point-index true] [:pos-x true] [:pos-y true] [:radial true] [:radial false]]
              [x y idx] pts]
        (is (= ((place/place-fn (get kf/driver-places driver) normalize? 5) x y idx)
               (kf/calculate-spatial-position driver {:x x :y y :point-index idx :point-count 5} {:normalize? normalize?}))
            (pr-str driver normalize? x y))))))
