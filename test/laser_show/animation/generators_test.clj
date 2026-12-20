(ns laser-show.animation.generators-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.types :as t]
            [laser-show.test-support.points :as points]))

(deftest wave-frame-starts-dark-test
  (let [frame (presets/generate-frame :wave {})
        [first-pt second-pt] frame]
    (is (t/blanked? first-pt))
    (is (= (subvec first-pt 0 2) (subvec second-pt 0 2)) "the dark point sits where the wave starts")
    (is (not (t/blanked? second-pt)))
    (is (= 65 (count frame)) "64 wave points after the dark one")))

(deftest one-point-wave-is-finite-test
  (doseq [n [0 1 2]]
    (testing (str n " points")
      (let [frame (presets/generate-frame-with-params :wave {:num-points n} {})]
        (is (every? points/finite-point? frame))
        (is (<= 3 (count frame)) "a dark point and at least 2 wave points")
        (is (t/blanked? (first frame)))))))

(deftest a-shape-draws-what-its-presets-params-say-test
  (doseq [id [:circle :square :triangle :spiral :star :wave :beam-fan :horizontal-line]]
    (testing (name id)
      (is (= (presets/generate-frame id {})
             ((:generator (presets/presets-by-id id)) (presets/get-default-params id)))))))

(deftest a-frames-colours-are-boxed-once-test
  (doseq [id [:circle :square :triangle :spiral :star :wave :horizontal-line :abstract]]
    (testing (name id)
      (let [lit (remove t/blanked? (presets/generate-frame-with-params id {:red 0.5 :green 0.25 :blue 0.75} {:effective-beats 0.0}))]
        (is (< 1 (count lit)))
        (is (= [0.5 0.25 0.75] (subvec (first lit) 2 5)))
        (doseq [i [2 3 4]]
          (is (every? #(identical? (nth (first lit) i) (nth % i)) lit) "one Double a colour, shared by every point"))))))
