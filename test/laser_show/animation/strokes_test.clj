(ns laser-show.animation.strokes-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.strokes :as strokes]
            [laser-show.animation.types :as t]))

(defn- strokes-of [& polylines]
  (mapv #(double-array (mapcat identity %)) polylines))

(deftest point-count-matches-draw-test
  (let [rnd (java.util.Random. 7)]
    (doseq [_ (range 200)]
      (let [polylines (vec (repeatedly (inc (.nextInt rnd 4))
                                       (fn [] (vec (repeatedly (inc (.nextInt rnd 6))
                                                               #(vector (- (* 2.0 (.nextDouble rnd)) 1.0)
                                                                        (- (* 2.0 (.nextDouble rnd)) 1.0)))))))
            ss (apply strokes-of polylines)
            spacing (+ 0.005 (* 0.2 (.nextDouble rnd)))]
        (is (= (count (strokes/draw ss 1.0 0.0 Double/NEGATIVE_INFINITY Double/POSITIVE_INFINITY spacing [1.0 1.0 1.0]))
               (strokes/point-count ss spacing))
            (pr-str polylines spacing))))))

(deftest a-run-opens-blanked-test
  (let [frame (strokes/draw (strokes-of [[0 0] [1 0]] [[0 1] [0.5 1]]) 1.0 0.0
                            Double/NEGATIVE_INFINITY Double/POSITIVE_INFINITY 0.25 [1.0 0.0 0.0])]
    (testing "two runs, each a blanked point, then a lit one where it is, then 4 and 2 steps"
      (is (true? (frame/frame? frame)))
      (is (= [true false false false false false true false false false] (mapv t/blanked? (frame/->vectors frame))))
      (is (= 10 (strokes/point-count (strokes-of [[0 0] [1 0]] [[0 1] [0.5 1]]) 0.25))))))

(deftest colours-clamp-once-a-frame-test
  (let [frame (frame/->vectors (strokes/draw (strokes-of [[0 0] [1.5 0]]) 1.0 0.0 Double/NEGATIVE_INFINITY Double/POSITIVE_INFINITY
                                             0.5 [1.5 -0.2 0.3]))]
    (is (= [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 0.0 0.3] [0.5 0.0 1.0 0.0 0.3] [1.0 0.0 1.0 0.0 0.3] [1.0 0.0 1.0 0.0 0.3]]
           frame)
        "x clamped to -1..1 and colours to 0..1 as make-point did")))

(deftest nothing-to-draw-is-empty-test
  (is (= [] (strokes/draw [] 1.0 0.0 -1.0 1.0 0.1 [1.0 1.0 1.0])))
  (is (= [] (strokes/draw (strokes-of [[2 0] [3 0]]) 1.0 0.0 -1.0 1.0 0.1 [1.0 1.0 1.0]))))
