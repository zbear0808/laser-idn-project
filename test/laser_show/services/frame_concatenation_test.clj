(ns laser-show.services.frame-concatenation-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.animation.types :as t]))

(def p1 [0.1 0.1 1.0 0.0 0.0])
(def p2 [0.2 0.2 0.0 1.0 0.0])
(def p3 [0.3 0.3 0.0 0.0 1.0])
(def p4 [0.4 0.4 1.0 1.0 1.0])

(deftest concatenate-frames-test
  (testing "returns nil for empty input"
    (is (nil? (frame-service/concatenate-frames [])))
    (is (nil? (frame-service/concatenate-frames nil))))

  (testing "returns single frame unchanged"
    (let [frame [p1 p2]
          result (frame-service/concatenate-frames [frame])]
      (is (= frame result))))

  (testing "concatenates two frames with blanking"
    (let [frame1 [p1 p2]
          frame2 [p3 p4]
          result (frame-service/concatenate-frames [frame1 frame2])]

      (is (= 6 (count result)))

      (is (= p1 (nth result 0)))
      (is (= p2 (nth result 1)))

      (let [b1 (nth result 2)]
        (is (= (p2 t/X) (b1 t/X)))
        (is (= (p2 t/Y) (b1 t/Y)))
        (is (t/blanked? b1)))

      (let [b2 (nth result 3)]
        (is (= (p3 t/X) (b2 t/X)))
        (is (= (p3 t/Y) (b2 t/Y)))
        (is (t/blanked? b2)))

      (is (= p3 (nth result 4)))
      (is (= p4 (nth result 5)))))

  (testing "handles empty intermediate frames"
    (let [frame1 [p1]
          frame2 []
          frame3 [p4]
          result (frame-service/concatenate-frames [frame1 frame2 frame3])]
      (is (= 4 (count result)))
      (is (= p1 (first result)))
      (is (= p4 (last result))))))
