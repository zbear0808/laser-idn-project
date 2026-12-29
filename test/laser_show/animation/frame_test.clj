(ns laser-show.animation.frame-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private frame-seeds (walk/seeds "FRAME_FUZZ" [20261219]))

(defn- bits [v]
  (if (double? v) (Double/doubleToLongBits v) v))

(deftest builder-builds-what-the-makers-made-test
  (let [b (frame/builder 2)
        _ (.add b 0.1 0.2 1.0 0.5 0.0)
        _ (.add b -0.0 0.3 0.0 0.0 0.0)
        out (.build b)]
    (is (frame/frame? out))
    (is (= 2 (frame/n out) (count out)))
    (is (= [[0.1 0.2 1.0 0.5 0.0] [-0.0 0.3 0.0 0.0 0.0]] (frame/->vectors out)))
    (is (= (mapv #(mapv bits %) [[0.1 0.2 1.0 0.5 0.0] [-0.0 0.3 0.0 0.0 0.0]])
           (mapv #(mapv bits %) (frame/->vectors out)))
        "bit for bit as given")
    (is (== (Double/doubleToRawLongBits -0.0) (Double/doubleToRawLongBits (frame/x out 1))) "-0.0 kept"))
  (testing "add stores what it is given: the caller clamps"
    (let [b (frame/builder 1)]
      (.add b 1.5 ##NaN 1.4 -0.2 ##Inf)
      (let [f (.build b)]
        (is (= [1.5 1.4 -0.2 ##Inf] [(frame/x f 0) (frame/r f 0) (frame/g f 0) (frame/b f 0)]))
        (is (Double/isNaN (frame/y f 0))))))
  (testing "it grows past the n it was made for"
    (let [b (frame/builder 1)]
      (dotimes [i 7] (.add b (* 0.1 i) 0.0 1.0 1.0 1.0))
      (let [f (.build b)]
        (is (= (mapv #(* 0.1 %) (range 7)) (mapv #(frame/x f %) (range 7))))
        (is (= [] (.build b)) "built once"))))
  (is (= [] (.build (frame/builder 0))) "no points: the vector []")
  (is (vector? (.build (frame/builder 0))))
  (is (= [] (.build (frame/builder 5))) "none added: []"))

(deftest builder-adds-points-of-a-frame-test
  (let [f (frame/from-vectors [[0.1 0.2 1.0 0.0 0.0] [0.3 0.4 0.0 1.0 0.0] [0.5 0.6 0.0 0.0 1.0]])
        b (frame/builder 2)]
    (.addPoints b f 1 3)
    (.add b 0.9 0.9 0.0 0.0 0.0)
    (.addPoints b f 0 1)
    (.addPoints b f 2 2)
    (is (= [[0.3 0.4 0.0 1.0 0.0] [0.5 0.6 0.0 0.0 1.0] [0.9 0.9 0.0 0.0 0.0] [0.1 0.2 1.0 0.0 0.0]]
           (frame/->vectors (.build b))))
    (is (= [[0.1 0.2 1.0 0.0 0.0] [0.3 0.4 0.0 1.0 0.0] [0.5 0.6 0.0 0.0 1.0]] (frame/->vectors f)) "its source as it was")
    (is (thrown? IndexOutOfBoundsException (.addPoints (frame/builder 1) f 2 4)))
    (is (thrown? Exception (.addPoints (frame/builder 1) [[0.0 0.0 1.0 1.0 1.0]] 0 1)) "a vector is no frame")))

(defn- contract-seeded-points
  [^SplittableRandom rng]
  (vec (for [_ (range (inc (.nextInt rng 12)))]
         (vec (repeatedly 5 #(case (.nextInt rng 8)
                               0 -0.0 1 0.0 2 ##NaN 3 ##Inf 4 ##-Inf 5 1.0
                               (- (* 2.0 (.nextDouble rng)) 1.0)))))))

(deftest frame-equals-and-hashes-by-its-bits-test
  (doseq [seed frame-seeds]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 500]
        (let [pts (contract-seeded-points rng)
              f (frame/from-vectors pts)
              same (frame/from-vectors pts)]
          (is (= f same) (str "seed " seed ": " (pr-str pts)))
          (is (= (hash f) (hash same) (.hashCode ^Object f)))
          (is (not= f pts) "never = to a vector")
          (is (not= pts f))
          (is (= (mapv #(mapv bits %) pts) (mapv #(mapv bits %) (frame/->vectors f))) "->vectors gives its bits back")
          (let [i (.nextInt rng (count pts))
                c (.nextInt rng 5)
                v (get-in pts [i c])
                other (if (== 0 (Double/doubleToRawLongBits v)) -0.0 0.0)
                changed (frame/from-vectors (assoc-in pts [i c] other))]
            (is (not= f changed) (str "seed " seed ": one double moved, " (pr-str [i c v other]))))))))
  (testing "E10, by bits: -0.0 isn't 0.0, and NaN is NaN"
    (is (not= (frame/from-vectors [[0.0 0.1 1.0 1.0 1.0]]) (frame/from-vectors [[-0.0 0.1 1.0 1.0 1.0]])))
    (is (= (frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]]) (frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])))
    (is (= #{(frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])}
           (conj #{(frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])} (frame/from-vectors [[##NaN 0.0 0.0 0.0 0.0]])))))
  (testing "points only: no more and no fewer"
    (is (not= (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0]]) (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0] [0.1 0.1 1.0 1.0 1.0]])))
    (is (= (frame/take (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0] [0.2 0.2 0.0 0.0 0.0]]) 1)
           (frame/from-vectors [[0.1 0.1 1.0 1.0 1.0]]))
        "a Frame sharing a longer array"))
  (testing "metadata as a vector's: kept by with-meta, not part of ="
    (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0]])
          m (with-meta f {:tick 3})]
      (is (= {:tick 3} (meta m)))
      (is (nil? (meta f)))
      (is (= f m))
      (is (identical? (.-a ^laser_show.animation.frame.Frame f) (.-a ^laser_show.animation.frame.Frame m)) "the same array")
      (is (= {:tick 3 :fit 1} (meta (vary-meta m assoc :fit 1)))))))

(deftest a-frame-is-no-collection-of-points-test
  (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0]])]
    (is (thrown? IllegalArgumentException (seq f)))
    (is (thrown? Exception (nth f 0)))
    (is (not (vector? f)))
    (is (not (sequential? f)))
    (is (= 2 (count f)) "count, as frame/n")
    (is (= "#frame [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0]]" (pr-str f)))))

(deftest frame-accessors-read-the-array-test
  (let [pts [[0.1 0.2 0.3 0.4 0.5] [-0.0 ##NaN ##Inf 0.0 1e-7] [0.5 -0.5 0.0 0.0 0.0]]
        f (frame/from-vectors pts)
        a (double-array 5)]
    (is (= 3 (frame/n f)))
    (doseq [i (range 3)]
      (is (= (mapv bits (pts i)) (mapv bits [(frame/x f i) (frame/y f i) (frame/r f i) (frame/g f i) (frame/b f i)])))
      (is (= (mapv bits (pts i)) (mapv #(bits (frame/channel f i %)) (range 5))))
      (is (= (mapv bits (pts i)) (mapv bits (frame/point f i))))
      (is (vector? (frame/point f i)))
      (frame/read-point! f i a)
      (is (= (mapv bits (pts i)) (mapv bits a)))
      (is (= (t/blanked? (pts i)) (frame/blanked-at? f i)) (pr-str (pts i)))
      (is (= ([true false false] i) (frame/drawn-at? f i)) (pr-str (pts i))))
    (doseq [read [#(frame/x f %) #(frame/b f %) #(frame/channel f % 0) #(frame/point f %) #(frame/read-point! f % a)]
            i [-1 3 4]]
      (is (thrown? IndexOutOfBoundsException (read i)) (str "point " i)))
    (testing "past n on a shared, longer array"
      (is (thrown? IndexOutOfBoundsException (frame/x (frame/take f 2) 2))))))

(deftest take-keeps-the-first-points-test
  (let [pts [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0] [0.5 0.6 1.0 0.0 0.0]]
        f (frame/from-vectors pts)]
    (is (identical? f (frame/take f 3)))
    (is (identical? f (frame/take f 10)))
    (is (= [] (frame/take f 0)))
    (is (= [] (frame/take f -2)))
    (is (= (subvec pts 0 2) (frame/->vectors (frame/take f 2))))
    (is (frame/frame? (frame/take f 2)))
    (is (identical? [] (frame/take [] 3)) "[] has no point to take")))

(deftest twin-is-another-frame-over-the-same-points-test
  (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0] [0.3 0.4 0.0 0.0 0.0]])
        t (frame/twin f)]
    (is (= f t))
    (is (not (identical? f t)))
    (is (identical? [] (frame/twin [])) "[] has no points to tell apart")))

(deftest of-doubles-and-from-vectors-test
  (is (= [] (frame/of-doubles (double-array 10) 0)))
  (is (= [[1.0 2.0 3.0 4.0 5.0]] (frame/->vectors (frame/of-doubles (double-array [1 2 3 4 5 6 7 8 9 10]) 1))))
  (is (= [] (frame/from-vectors [])))
  (is (= [] (frame/from-vectors nil)))
  (let [f (frame/from-vectors [[0.1 0.2 1.0 1.0 1.0]])]
    (is (identical? f (frame/from-vectors f))))
  (is (thrown? Exception (frame/from-vectors [[0.1 nil 1.0 1.0 1.0]])))
  (is (= [[1.0 0.5 0.0 0.0 1.0] [0.5 -0.5 1.0 0.0 0.0] [0.25 0.75 0.0 0.0 0.0]]
         (frame/->vectors (frame/from-vectors [[1 1/2 0 0 1 :extra] (double-array [0.5 -0.5 1.0 0.0 0.0])
                                               (vector-of :double 0.25 0.75 0.0 0.0 0.0)])))
      "the first five values of each point, read with nth and double"))

(deftest a-vector-with-points-is-no-frame-test
  (let [v [[0.1 0.2 0.3 0.4 0.5]]]
    (doseq [[label read] [["n" #(frame/n v)] ["x" #(frame/x v 0)] ["channel" #(frame/channel v 0 2)]
                          ["blanked-at?" #(frame/blanked-at? v 0)] ["point" #(frame/point v 0)]
                          ["->vectors" #(frame/->vectors v)] ["take" #(frame/take v 0)]]]
      (is (thrown-with-msg? IllegalArgumentException #"frame/from-vectors" (read)) label)))
  (testing "[] and nil have no point"
    (is (zero? (frame/n [])))
    (is (zero? (frame/n nil)))
    (is (= [] (frame/->vectors [])))
    (is (thrown? IndexOutOfBoundsException (frame/x [] 0)))))
