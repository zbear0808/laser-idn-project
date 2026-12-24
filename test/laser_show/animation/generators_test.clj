(ns laser-show.animation.generators-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.generators :as gen]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t]
            [laser-show.test-support.points :as points]))

(deftest wave-frame-starts-dark-test
  (let [frame (frame/->vectors (presets/generate-frame :wave {}))
        [first-pt second-pt] frame]
    (is (t/blanked? first-pt))
    (is (= (subvec first-pt 0 2) (subvec second-pt 0 2)) "the dark point sits where the wave starts")
    (is (not (t/blanked? second-pt)))
    (is (= 65 (count frame)) "64 wave points after the dark one")))

(deftest one-point-wave-is-finite-test
  (doseq [n [0 1 2]]
    (testing (str n " points")
      (let [frame (frame/->vectors (presets/generate-frame-with-params :wave {:num-points n} {}))]
        (is (every? points/finite-point? frame))
        (is (<= 3 (count frame)) "a dark point and at least 2 wave points")
        (is (t/blanked? (first frame)))))))

(deftest a-shape-draws-what-its-presets-params-say-test
  (doseq [id [:circle :square :triangle :spiral :star :wave :beam-fan :horizontal-line]]
    (testing (name id)
      (is (= (presets/generate-frame id {})
             ((:generator (presets/presets-by-id id)) (presets/get-default-params id)))))))

(deftest a-shape-builds-a-frame-test
  (doseq [id [:circle :square :triangle :spiral :star :wave :beam-fan :horizontal-line :abstract]
          params [{} {:red 1.5 :green -0.2 :blue 0.3} {:num-points 1}]]
    (testing (str (name id) " " params)
      (let [f (presets/generate-frame-with-params id params {:effective-beats 0.0})]
        (is (true? (frame/frame? f)))
        (is (every? (fn [[_ _ r g b]] (every? #(<= 0.0 (double %) 1.0) [r g b])) (frame/->vectors f))
            "colours clamped to 0..1")))))

(deftest a-frames-colours-are-as-given-test
  (doseq [id [:circle :square :triangle :spiral :star :wave :horizontal-line :abstract]]
    (testing (name id)
      (let [lit (remove t/blanked? (frame/->vectors (presets/generate-frame-with-params id {:red 0.5 :green 0.25 :blue 0.75} {:effective-beats 0.0})))]
        (is (< 1 (count lit)))
        (is (every? #(= [0.5 0.25 0.75] (subvec % 2 5)) lit))))))

(defn- number-specs [preset]
  (filter (comp #{:int :float} :type) (:parameters preset)))

(def ^:private still {:effective-beats 0.0 :time-ms 0.0})

(deftest a-huge-number-draws-a-bounded-frame-test
  (doseq [{:keys [id] :as preset} presets/all-presets
          {k :key} (number-specs preset)
          huge [100000 10000000 1000000000 1e19]]
    (testing (str (name id) " " k " " huge)
      (is (<= (count (presets/generate-frame-with-params id {k huge} still)) (inc gen/max-points)))))
  (doseq [id [:circle :square :triangle :spiral :star :wave :beam-fan :horizontal-line]]
    (testing (str (name id) ", every count huge")
      (is (<= (count (presets/generate-frame-with-params id {:num-points 1000000000 :spikes 1000000000 :repeats-per-beam 1000000000} still))
              (inc gen/max-points))))))

(deftest a-shape-draws-every-point-its-controls-allow-test
  (doseq [[id points] {:circle 129 :square 257 :triangle 193 :spiral 257 :star 769 :wave 257 :beam-fan 1364 :horizontal-line 257}]
    (testing (name id)
      (is (= points (count (presets/generate-frame-with-params id (into {} (map (juxt :key :max)) (number-specs (presets/presets-by-id id))) still)))))))
