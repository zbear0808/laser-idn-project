(ns laser-show.services.frame-concatenation-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.types :as t]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def p1 [0.1 0.1 1.0 0.0 0.0])
(def p2 [0.2 0.2 0.0 1.0 0.0])
(def p3 [0.3 0.3 0.0 0.0 1.0])
(def p4 [0.4 0.4 1.0 1.0 1.0])

(deftest concatenate-frames-test
  (testing "returns nil for empty input"
    (is (nil? (frames/concatenate-frames [])))
    (is (nil? (frames/concatenate-frames nil))))

  (testing "returns single frame unchanged"
    (let [frame [p1 p2]
          result (frames/concatenate-frames [frame])]
      (is (= frame result))))

  (testing "concatenates two frames with blanking"
    (let [frame1 [p1 p2]
          frame2 [p3 p4]
          result (frames/concatenate-frames [frame1 frame2])]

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
          result (frames/concatenate-frames [frame1 frame2 frame3])]
      (is (= 4 (count result)))
      (is (= p1 (first result)))
      (is (= p4 (last result))))))

(defn- joins-bits [f]
  (mapv (fn [p] (mapv #(Double/doubleToLongBits (double %)) p)) (frame/->vectors f)))

(def ^:private joins-odd-values [0.0 -0.0 1.0 0.5 -1.0 ##NaN ##Inf ##-Inf 1.7 -0.2])

(defn- joins-points [^SplittableRandom rng n]
  (mapv (fn [_] (vec (repeatedly 5 #(if (< (.nextInt rng 4) 1)
                                      (nth joins-odd-values (.nextInt rng (count joins-odd-values)))
                                      (.nextDouble rng -1.0 1.0)))))
        (range n)))

(defn- joins-packed [^SplittableRandom rng points]
  (if (empty? points)
    (nth [[] nil ()] (.nextInt rng 3))
    (case (.nextInt rng 3)
      0 (frame/from-vectors points)
      1 (frame/take (frame/from-vectors (conj points [0.9 0.9 1.0 1.0 1.0])) (count points))
      2 (with-meta (frame/from-vectors points) {:tick 1}))))

(deftest frames-join-into-one-frame-as-their-vectors-do-test
  (doseq [seed (walk/seeds "JOINS_FUZZ" [20261221])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 300]
        (let [vs (vec (repeatedly (.nextInt rng 0 5) #(joins-points rng (nth [0 1 2 7] (.nextInt rng 4)))))
              packed (mapv #(joins-packed rng %) vs)
              lit (filterv #(pos? (frame/n %)) packed)
              want (frames/concatenate-frames vs)
              out (frames/concatenate-frames packed)
              why (pr-str {:seed seed :frames vs})]
          (cond
            (empty? lit) (is (nil? out) why)
            (== 1 (count lit)) (do (is (= (joins-bits (first lit)) (joins-bits out)) why)
                                   (is (nil? (meta out)) why)
                                   (when-not (meta (first lit)) (is (identical? (first lit) out) why)))
            :else (do (is (frame/frame? out) why)
                      (is (= (joins-bits want) (joins-bits out)) why))))))))

(deftest a-vector-among-frames-joins-as-vectors-test
  (let [out (frames/concatenate-frames [(frame/from-vectors [p1 p2]) [p3] [] (frame/from-vectors [p4])])]
    (is (= [p1 p2 [0.2 0.2 0.0 0.0 0.0] [0.3 0.3 0.0 0.0 0.0] p3 [0.3 0.3 0.0 0.0 0.0] [0.4 0.4 0.0 0.0 0.0] p4]
           (frame/->vectors out)))))
