(ns laser-show.services.frame-concatenation-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.points :as points]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.types :as t]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def p1 [0.1 0.1 1.0 0.0 0.0])
(def p2 [0.2 0.2 0.0 1.0 0.0])
(def p3 [0.3 0.3 0.0 0.0 1.0])
(def p4 [0.4 0.4 1.0 1.0 1.0])

(defn- joined
  [frames]
  (some-> (frames/concatenate-frames (mapv #(if (vector? %) (frame/from-vectors %) %) frames)) frame/->vectors))

(deftest concatenate-frames-test
  (testing "returns nil for empty input"
    (is (nil? (frames/concatenate-frames [])))
    (is (nil? (frames/concatenate-frames nil))))

  (testing "returns a single frame itself"
    (let [f (frame/from-vectors [p1 p2])]
      (is (identical? f (frames/concatenate-frames [f])))))

  (testing "concatenates two frames with blanking"
    (let [result (joined [[p1 p2] [p3 p4]])]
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
    (let [result (joined [[p1] [] [p4]])]
      (is (= 4 (count result)))
      (is (= p1 (first result)))
      (is (= p4 (last result))))))

(defn- joins-reference
  [frames]
  (let [lit (filterv seq frames)]
    (when (seq lit)
      (reduce (fn [acc f]
                (let [[ax ay] (peek acc) [bx by] (first f)]
                  (into (conj acc [ax ay 0.0 0.0 0.0] [bx by 0.0 0.0 0.0]) f)))
              (first lit)
              (rest lit)))))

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

(deftest frames-join-into-one-frame-test
  (doseq [seed (walk/seeds "JOINS_FUZZ" [20261221])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 300]
        (let [vs (vec (repeatedly (.nextInt rng 0 5) #(joins-points rng (nth [0 1 2 7] (.nextInt rng 4)))))
              packed (mapv #(joins-packed rng %) vs)
              lit (filterv #(pos? (frame/n %)) packed)
              want (joins-reference vs)
              out (frames/concatenate-frames packed)
              why (pr-str {:seed seed :frames vs})]
          (cond
            (empty? lit) (is (nil? out) why)
            (== 1 (count lit)) (do (is (= (points/frame-bits (first lit)) (points/frame-bits out)) why)
                                   (is (nil? (meta out)) why)
                                   (when-not (meta (first lit)) (is (identical? (first lit) out) why)))
            :else (do (is (frame/frame? out) why)
                      (is (= (points/frame-bits want) (points/frame-bits out)) why))))))))

(defn- merged-pairwise
  [frame-maps]
  (reduce (fn [acc by-zone]
            (reduce-kv (fn [m zone f]
                         (assoc m zone (if-let [so-far (get m zone)] (frames/concatenate-frames [so-far f]) f)))
                       acc by-zone))
          {} frame-maps))

(deftest zones-merge-as-joining-pair-by-pair-does-test
  (doseq [seed (walk/seeds "JOINS_FUZZ" [20261226])]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 200]
        (let [maps (vec (repeatedly (.nextInt rng 0 6)
                                    (fn [] (into {} (repeatedly (.nextInt rng 0 12)
                                                                (fn [] [(.nextInt rng 14)
                                                                        (frame/from-vectors (joins-points rng (.nextInt rng 1 6)))]))))))
              want (merged-pairwise maps)
              out (#'frame-service/merge-key-frames maps)]
          (is (= (keys want) (keys out)) (str "seed " seed ": the zones, in the same order"))
          (is (= (update-vals want points/frame-bits) (update-vals out points/frame-bits)) (str "seed " seed))))))
  (testing "a zone's frames are joined once, a lone one not at all"
    (let [joins (atom [])
          join frames/concatenate-frames
          f (frame/from-vectors [p1 p2])]
      (with-redefs [frames/concatenate-frames (fn [fs] (swap! joins conj (count fs)) (join fs))]
        (is (identical? f (:b (#'frame-service/merge-key-frames [{:a f} {:a f :b f} {:a f} {:a f}])))))
      (is (= [4] @joins)))))
