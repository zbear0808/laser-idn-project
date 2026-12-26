(ns laser-show.idn.frame-rules-as-before-test
  "frame-rules/sanitize-frame as it was at 309ba9f1, kept here with the
   t/blanked? it read, against today's on seeded frames. Today's runs on a
   Frame of the frame's points that a Frame holds (five numbers each), the
   old on that Frame's points as vectors: the same count and the same bits,
   the input itself exactly where the old gave its input back. Frames are
   vectors mostly, and now and then a subvec, a list, a seq, an ArrayList,
   an array or nil; their points have bad values (nil, NaN, the
   infinities, a string), other kinds of numbers and other shapes. Frames
   longer than 40 points, and half the shorter ones, are made of points a
   Frame holds, a NaN put in after. One case in 50 leads with a double array
   (the old copy throws) and one in 10 has a non-finite point put in, so
   :throws and :some-dropped don't ride on chance. The test counts the cases the old body
   reached on each of its paths over the points compared, against a floor;
   :throws, which only a point a Frame can't hold reaches, is counted over
   the frames as made. sanitize-frame is on AGENTS.md's safety list. A
   failure prints the seed and the frame. One seed: SANITIZE_FUZZ_SEED=<n>;
   seeds 1 to n: SANITIZE_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.walk :as walk])
  (:import [java.util ArrayList IdentityHashMap SplittableRandom]))

(def ^:private p4-seeds (walk/seeds "SANITIZE_FUZZ" [20261204]))

(defn- p4-blanked-as-before?
  [point]
  (let [epsilon 1e-6]
    (not (or (>= (double (point t/R)) epsilon)
             (>= (double (point t/G)) epsilon)
             (>= (double (point t/B)) epsilon)))))

(defn- p4-good-value-as-before? [v]
  (and (number? v) (Double/isFinite (double v))))

(defn- p4-good-point-as-before? [pt]
  (and (p4-good-value-as-before? (get pt t/X))
       (p4-good-value-as-before? (get pt t/Y))
       (p4-good-value-as-before? (get pt t/R))
       (p4-good-value-as-before? (get pt t/G))
       (p4-good-value-as-before? (get pt t/B))))

(defn- p4-sanitize-as-before
  [frame]
  (let [points (if (every? p4-good-point-as-before? frame) (vec frame) (filterv p4-good-point-as-before? frame))
        first-pt (first points)
        points (if (and first-pt (not (p4-blanked-as-before? first-pt)))
                 (into [[(get first-pt t/X) (get first-pt t/Y) 0.0 0.0 0.0]] points)
                 points)]
    (if (= 1 (count points))
      (conj points (first points))
      points)))

(defn- p4-pick [^SplittableRandom rng coll]
  (nth coll (.nextInt rng (count coll))))

(defn- p4-value
  [^SplittableRandom rng lo]
  (case (.nextInt rng 30)
    0 (p4-pick rng [##NaN ##Inf ##-Inf nil "1" :x])
    1 (p4-pick rng [0 1 -1 1/2 -1/3 (float 0.25) 1N 0.5M])
    2 (p4-pick rng [5e-7 9.99e-7 1e-6 -0.0 0.0 1.0 -1.0 Double/MAX_VALUE Double/MIN_VALUE])
    (+ (double lo) (* (- 1.2 (double lo)) (.nextDouble rng)))))

(defn- p4-point
  [^SplittableRandom rng]
  (let [dark? (.nextBoolean rng)
        x (p4-value rng -1.2) y (p4-value rng -1.2)
        [r g b] (if dark? [0.0 0.0 0.0] [(p4-value rng 0.0) (p4-value rng 0.0) (p4-value rng 0.0)])
        finite #(if (and (number? %) (Double/isFinite (double %))) (double %) 0.5)]
    (case (.nextInt rng 60)
      0 nil
      1 {:x x}
      2 (list x y r g b)
      3 [x y r g]
      4 [x y r g b :extra]
      5 (with-meta [x y r g b] {:m 1})
      6 (vector-of :double (finite x) (finite y) (finite r) (finite g) (finite b))
      7 (double-array [(finite x) (finite y) (finite r) (finite g) (finite b)])
      [x y r g b])))

(defn- p4-holdable-point
  [^SplittableRandom rng]
  (or (first (points/holdable-points [(p4-point rng)])) (recur rng)))

(defn- p4-points
  [^SplittableRandom rng n point]
  (let [points (loop [acc (transient []) i 0]
                 (if (< i n)
                   (let [p (point)]
                     (if (and (< (inc i) n) (zero? (.nextInt rng 20)))
                       (recur (conj! (conj! acc p) p) (+ i 2))
                       (recur (conj! acc p) (inc i))))
                   (persistent! acc)))]
    (if (and (> n 40) (.nextBoolean rng))
      (assoc points (min (dec n) (long (p4-pick rng [0 31 32 33 1023 1055 1056 1057 (dec n)]))) [0.0 ##NaN 1.0 1.0 1.0])
      points)))

(defn- p4-frame-of
  [^SplittableRandom rng point-of]
  (let [n (case (.nextInt rng 50)
            0 (+ 30 (.nextInt rng 41))
            1 (+ 1000 (.nextInt rng 101))
            (.nextInt rng 13))
        clean? (zero? (.nextInt rng 3))
        points (if clean?
                 (vec (repeatedly n #(let [lit? (.nextBoolean rng)
                                           c (fn [] (if lit? (.nextDouble rng) 0.0))]
                                       [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0) (c) (c) (c)])))
                 (p4-points rng n (point-of n)))]
    (case (.nextInt rng 40)
      0 nil
      1 (with-meta points {:frame 1})
      2 (subvec (into [[0.0 0.0 0.0 0.0 0.0]] points) 1)
      3 (apply list points)
      4 (seq points)
      5 (map identity points)
      6 (ArrayList. ^java.util.Collection points)
      7 (object-array points)
      points)))

(defn p4-frame
  "A seeded frame of the generator's odd points, for frame-rules-frame-test
   and its golden."
  [^SplittableRandom rng]
  (p4-frame-of rng (fn [_] #(p4-point rng))))

(defn- p4-compared-frame
  [^SplittableRandom rng]
  (p4-frame-of rng (fn [n] (if (or (> (long n) 40) (.nextBoolean rng)) #(p4-holdable-point rng) #(p4-point rng)))))

(defn- p4-throwing-frame
  [^SplittableRandom rng]
  (cons (double-array (repeatedly 5 #(.nextDouble rng))) (seq (p4-compared-frame rng))))

(defn- p4-dropping-frame
  [^SplittableRandom rng]
  (let [points (vec (seq (p4-compared-frame rng)))
        bad [(.nextDouble rng) (p4-pick rng [##NaN ##Inf ##-Inf]) 1.0 1.0 1.0]
        at (.nextInt rng (inc (count points)))]
    (into (conj (subvec points 0 at) bad) (subvec points at))))

(defn- p4-case-frame
  [^SplittableRandom rng ^long i]
  (case (int (mod i 10))
    0 (if (zero? (mod i 50)) (p4-throwing-frame rng) (p4-compared-frame rng))
    1 (p4-dropping-frame rng)
    (p4-compared-frame rng)))

(defn- p4-sanitized
  [sanitize frame]
  (try {:frame (sanitize frame)} (catch Throwable e {:throws (class e)})))

(defn- p4-own-points
  [frame]
  (let [m (IdentityHashMap.)]
    (doseq [p (seq frame)] (.put m p true))
    m))

(defn- p4-packed
  [frame]
  (frame/from-vectors (points/holdable-points frame)))

(defn- p4-bits
  [points]
  (mapv (fn [p] (mapv #(Double/doubleToLongBits (double %)) p)) points))

(defn- p4-differences
  [f v]
  (let [{old :frame old-throws :throws} (p4-sanitized p4-sanitize-as-before v)
        {new :frame new-throws :throws} (p4-sanitized frame-rules/sanitize-frame f)]
    (if (or old-throws new-throws)
      (when (not= old-throws new-throws) [[:throws old-throws new-throws]])
      (cond-> []
        (not= (count old) (frame/n new)) (conj [:count (count old) (frame/n new)])
        (not= (p4-bits old) (p4-bits (frame/->vectors new))) (conj [:frame old (frame/->vectors new)])
        (not= (identical? old v) (identical? new f)) (conj [:the-input-itself (identical? old v)])))))

(defn- p4-paths
  [frame {old :frame old-throws :throws}]
  (if old-throws
    #{:throws}
    (let [^IdentityHashMap own (p4-own-points frame)
          good? (every? p4-good-point-as-before? frame)
          kept (if good? (count (seq frame)) (count (filter p4-good-point-as-before? frame)))]
      (cond-> #{(if good? :all-good :some-dropped)}
        (and (seq old) (not (.containsKey own (first old)))) (conj :dark-in-front)
        (and (= 1 kept) (= 2 (count old)) (identical? (first old) (second old))) (conj :lone-doubled)
        (empty? old) (conj :empty)
        (identical? old frame) (conj :the-input-itself)
        (and good? (> kept 1056)) (conj :long-all-good)
        (and (not good?) (> (count (seq frame)) 1056)) (conj :long-some-dropped)))))

(deftest sanitizes-as-before-test
  (doseq [seed p4-seeds]
    (let [rng (SplittableRandom. (long seed))
          seen (volatile! {})
          problems (volatile! [])]
      (dotimes [i 20000]
        (let [frame (p4-case-frame rng i)
              f (p4-packed frame)
              v (frame/->vectors f)
              diffs (p4-differences f v)]
          (doseq [path (p4-paths v (p4-sanitized p4-sanitize-as-before v))] (vswap! seen update path (fnil inc 0)))
          (when (:throws (p4-sanitized p4-sanitize-as-before frame)) (vswap! seen update :throws (fnil inc 0)))
          (when (seq diffs)
            (vswap! problems conj (pr-str {:frame (if (> (count (seq frame)) 20) (str (count (seq frame)) " points") frame)
                                           :differences diffs})))))
      (when (seq @problems)
        (println (str "SANITIZE PIN FAILURE, seed " seed " (SANITIZE_FUZZ_SEED=" seed "):\n"
                      (str/join "\n" (take 10 @problems)))))
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (let [floors {:all-good 6000 :some-dropped 3500 :dark-in-front 4000 :lone-doubled 350 :empty 1000
                    :the-input-itself 2400 :throws 90 :long-all-good 20 :long-some-dropped 40}
            short (for [[path floor] floors :when (< (get @seen path 0) floor)] [path (get @seen path 0) floor])]
        (is (empty? short) (str "seed " seed ": the cases reached " (pr-str @seen)))))))
