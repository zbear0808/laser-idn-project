(ns laser-show.animation.frame-test
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.idn.frame-rules-as-before-test :as as-before]
            [laser-show.test-support.walk :as walk])
  (:import [clojure.lang IFn Indexed]
           [java.util SplittableRandom]))

(def ^:private frame-seeds (walk/seeds "FRAME_FUZZ" [20261219]))

(defn- api-read-as-before
  [fr ^long i ^long c]
  (double (nth (nth fr i) c)))

(defn- stream-read-as-before
  [fr ^long i ^long c]
  (let [point (nth fr i)
        ^Indexed p (if (instance? Indexed point)
                     point
                     (let [^IFn f point]
                       [(f t/X) (f t/Y) (f t/R) (f t/G) (f t/B)]))]
    (double (.nth p (int c)))))

(defn- sf-read-as-before
  [fr ^long i ^long c]
  (let [point (nth fr i)]
    (double (nth point c))))

(defn- sf-dark-as-before
  [fr ^long i]
  (t/blanked? (nth fr i)))

(defn- outcome [f]
  (try {:value (f)} (catch Throwable e {:throws (class e)})))

(defn- bits [v]
  (if (double? v) (Double/doubleToLongBits v) v))

(def ^:private readers
  [[:x frame/x] [:y frame/y] [:r frame/r] [:g frame/g] [:b frame/b]])

(defn- point-differences
  [fr ^long i]
  (let [pt (nth fr i)]
    (into []
          cat
          [(for [[c [k read]] (map-indexed vector readers)
                 :let [new (outcome #(read fr i))
                       checked (outcome #(double (cue-timing/finite (get pt c))))]
                 [old-name old] [[:api (outcome #(api-read-as-before fr i c))]
                                 [:stream (outcome #(stream-read-as-before fr i c))]
                                 [:sf (outcome #(sf-read-as-before fr i c))]
                                 [:sanitize-checked checked]]
                 :when (and (contains? old :value)
                            (not= (bits (:value old)) (bits (:value new))))]
             [k old-name old new])
           (for [c (range 5)
                 :let [old (outcome #(t/channel pt c))
                       new (outcome #(frame/channel fr i c))]
                 :when (and (contains? old :value) (not= (bits (:value old)) (bits (:value new))))]
             [:channel c old new])
           (for [[k old new] [[:blanked (outcome #(sf-dark-as-before fr i)) (outcome #(frame/blanked-at? fr i))]
                              [:drawn (outcome #(t/drawn? pt)) (outcome #(frame/drawn-at? fr i))]]
                 :when (and (contains? old :value) (not= old new))]
             [k old new])])))

(deftest accessors-read-as-each-old-reader-test
  (doseq [seed frame-seeds]
    (let [rng (SplittableRandom. (long seed))
          problems (volatile! [])
          points (volatile! 0)]
      (dotimes [_ 4000]
        (let [in (#'as-before/p4-frame rng)
              fr (try (frame-rules/sanitize-frame in) (catch Throwable _ nil))]
          (when fr
            (is (== (count fr) (frame/n fr)))
            (dotimes [i (count fr)]
              (vswap! points inc)
              (when-let [diffs (not-empty (point-differences fr i))]
                (vswap! problems conj (pr-str {:point (nth fr i) :differences diffs})))))))
      (when (seq @problems)
        (println (str "FRAME ACCESSOR FAILURE, seed " seed " (FRAME_FUZZ_SEED=" seed "):\n"
                      (str/join "\n" (take 10 @problems)))))
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (is (< 20000 (long @points)) "the sanitized frames held enough points"))))

(deftest accessors-read-odd-points-test
  (let [fr [[0.1 0.2 0.3 0.4 0.5]
            (double-array [0.5 -0.5 1.0 0.0 0.0])
            (vector-of :double 0.25 0.75 0.0 0.0 0.0)
            [1 1/2 0 0 1 :extra]
            [0.0 nil "1" 0.0 0.0]]]
    (is (= 5 (frame/n fr)))
    (is (= [0.1 0.2 0.3 0.4 0.5] (mapv #(% fr 0) [frame/x frame/y frame/r frame/g frame/b])))
    (is (= [0.5 -0.5 1.0 0.0 0.0] (mapv #(% fr 1) [frame/x frame/y frame/r frame/g frame/b])) "an array point")
    (is (= [0.25 0.75] [(frame/x fr 2) (frame/y fr 2)]))
    (is (= [1.0 0.5 0.0 0.0 1.0] (mapv #(% fr 3) [frame/x frame/y frame/r frame/g frame/b])))
    (is (true? (frame/blanked-at? fr 2)))
    (is (false? (frame/blanked-at? fr 3)))
    (is (true? (frame/drawn-at? fr 0)))
    (is (false? (frame/drawn-at? fr 4)) "no number at y")
    (is (Double/isNaN (frame/channel fr 4 t/Y)))
    (is (Double/isNaN (frame/channel fr 4 t/R)) "text is no number")
    (is (== 0.5 (frame/channel fr 3 t/Y)))
    (is (thrown? IndexOutOfBoundsException (frame/x fr 5)))
    (testing "point i as a vector"
      (is (identical? (nth fr 0) (frame/point fr 0)))
      (is (= [0.5 -0.5 1.0 0.0 0.0] (frame/point fr 1)))
      (is (vector? (frame/point fr 1))))
    (testing "the frame as vectors"
      (is (= [[0.1 0.2 0.3 0.4 0.5] [0.5 -0.5 1.0 0.0 0.0]] (subvec (frame/->vectors fr) 0 2)))
      (is (every? vector? (frame/->vectors fr)))
      (is (identical? (nth fr 3) (nth (frame/->vectors fr) 3)))
      (is (= [] (frame/->vectors [])))
      (is (vector? (frame/->vectors nil))))))

(deftest builder-builds-what-the-makers-made-test
  (let [b (frame/builder 2)
        _ (.add b 0.1 0.2 1.0 0.5 0.0)
        _ (.add b -0.0 0.3 0.0 0.0 0.0)
        out (.build b)]
    (is (= [[0.1 0.2 1.0 0.5 0.0] [-0.0 0.3 0.0 0.0 0.0]] out))
    (is (vector? out))
    (is (every? vector? out))
    (is (= (mapv #(mapv bits %) [(t/make-point 0.1 0.2 1.0 0.5 0.0) (t/make-point -0.0 0.3 0.0 0.0 0.0)])
           (mapv #(mapv bits %) out))
        "bit for bit what make-point makes")
    (is (identical? (t/unit-box 1.0) (nth (nth out 0) t/R)) "make-point's shared 1.0")
    (is (identical? (t/unit-box 0.0) (nth (nth out 0) t/B)) "and its shared 0.0")
    (is (identical? (t/unit-box 0.0) (nth (nth out 1) t/G)))
    (is (== (Double/doubleToRawLongBits -0.0) (Double/doubleToRawLongBits (nth (nth out 1) t/X))) "-0.0 kept")
    (is (not (identical? (t/unit-box 0.0) (nth (nth out 1) t/X)))))
  (testing "add stores what it is given: the caller clamps"
    (let [b (frame/builder 1)]
      (.add b 1.5 ##NaN 1.4 -0.2 ##Inf)
      (is (= [1.5 1.4 -0.2 ##Inf] (let [[x _ r g bl] (first (.build b))] [x r g bl])))))
  (is (= [] (.build (frame/builder 0))) "no points: the vector []")
  (is (vector? (.build (frame/builder 0)))))

(deftest every-point-read-reads-a-channel-the-same-way-test
  (let [points {:vector [0.5 -0.5 1.0 0.0 0.0]
                :map {0 0.5 1 -0.5 2 1.0 3 0.0 4 0.0}
                :double-array (double-array [0.5 -0.5 1.0 0.0 0.0])
                :list (list 0.5 -0.5 1.0 0.0 0.0)}]
    (doseq [[shape p] points
            :let [f [p]]]
      (is (= [0.5 -0.5 1.0 0.0 0.0] (mapv #(frame/channel f 0 %) (range 5))) (str shape ": channel reads as x … b"))
      (is (= [(frame/x f 0) (frame/r f 0)] [0.5 1.0]) (str shape))
      (is (false? (frame/blanked-at? f 0)) (str shape ": lit"))
      (is (true? (frame/drawn-at? f 0)) (str shape ": drawn")))
    (testing "no number is NaN, never a throw"
      (is (Double/isNaN (frame/channel [[nil 0.0 1.0 1.0 1.0]] 0 t/X)))
      (is (Double/isNaN (frame/channel [[0.0 0.0 "x" nil nil]] 0 t/R)))
      (is (Double/isNaN (frame/channel [[0.0 0.0]] 0 t/B)))
      (is (Double/isNaN (frame/channel [{0 0.0}] 0 t/Y)))
      (doseq [p [[nil 0.0 1.0 1.0 1.0] [0.0 0.0 "x" nil nil] [0.0 0.0] {0 0.0}]]
        (is (not (frame/drawn-at? [p] 0)) (pr-str p)))
      (is (not (frame/blanked-at? [[nil 0.0 1.0 1.0 1.0]] 0)) "a bad x with lit colours isn't dark")
      (is (frame/blanked-at? [[0.0 0.0 "x" nil nil]] 0) "no colour number is dark"))))

(deftest read-point-reads-as-x-to-b-test
  (let [a (double-array 5)]
    (doseq [p [[0.5 -0.5 1.0 0.0 0.25] [1 -1 1 0 0] (with-meta [0.1 0.2 0.3 0.4 0.5] {:m 1}) [0.1 0.2 0.3 0.4 0.5 0.6]
               (double-array [0.5 -0.5 1.0 0.0 0.25]) {0 0.5 1 -0.5 2 1.0 3 0.0 4 0.25} (vector-of :double 0.1 0.2 0.3 0.4 0.5)]
            :let [f [[0.0 0.0 0.0 0.0 0.0] p]]]
      (frame/read-point! f 1 a)
      (is (= (mapv #(Double/doubleToLongBits %) [(frame/x f 1) (frame/y f 1) (frame/r f 1) (frame/g f 1) (frame/b f 1)])
             (mapv #(Double/doubleToLongBits %) a))
          (pr-str p)))))
