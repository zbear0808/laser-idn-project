(ns laser-show.idn.frame-rules-as-before-test
  "frame-rules/sanitize-frame as it was at 309ba9f1, kept here with the
   t/blanked? it read, against today's (plans/2026-12-02-encode-garbage.md
   change 2, frame-copying phase 4) on seeded frames: the same result by =,
   of the same class and metadata, holding the input's own points where the
   old kept them, the input itself where the old gave it back, or the same
   throw. Frames are vectors mostly, and now and then a subvec, a list, a
   seq, an ArrayList, an array or nil; their points have bad values (nil,
   NaN, the infinities, a string), other kinds of numbers and other shapes.
   The test counts the cases it reached on each of sanitize-frame's paths
   against a floor. sanitize-frame is on AGENTS.md's safety list: this is a
   new test, and frame-rules-test is as it was. A failure prints the seed
   and the frame. One seed: SANITIZE_FUZZ_SEED=<n>; seeds 1 to n:
   SANITIZE_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as rules]
            [laser-show.test-support.walk :as walk])
  (:import [java.util ArrayList IdentityHashMap SplittableRandom]))

(def ^:private p4-seeds (walk/seeds "SANITIZE_FUZZ" [20261204]))


;; sanitize-frame at 309ba9f1, as it was

(defn- p4-blanked-as-before?
  "t/blanked? at 309ba9f1."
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
  "frame-rules/sanitize-frame at 309ba9f1."
  [frame]
  (let [points (if (every? p4-good-point-as-before? frame) (vec frame) (filterv p4-good-point-as-before? frame))
        first-pt (first points)
        points (if (and first-pt (not (p4-blanked-as-before? first-pt)))
                 (into [[(get first-pt t/X) (get first-pt t/Y) 0.0 0.0 0.0]] points)
                 points)]
    (if (= 1 (count points))
      (conj points (first points))
      points)))


;; Cases

(defn- p4-pick [^SplittableRandom rng coll]
  (nth coll (.nextInt rng (count coll))))

(defn- p4-value
  "A coordinate (lo -1.2) or a colour (lo 0): mostly a finite double, else
   a bad value, a number of another kind, a near-dark colour or an end."
  [^SplittableRandom rng lo]
  (case (.nextInt rng 30)
    0 (p4-pick rng [##NaN ##Inf ##-Inf nil "1" :x])
    1 (p4-pick rng [0 1 -1 1/2 -1/3 (float 0.25) 1N 0.5M])
    2 (p4-pick rng [5e-7 9.99e-7 1e-6 -0.0 0.0 1.0 -1.0 Double/MAX_VALUE Double/MIN_VALUE])
    (+ (double lo) (* (- 1.2 (double lo)) (.nextDouble rng)))))

(defn- p4-point
  "[x y r g b], dark half the time, or now and then another shape: a nil, a
   map, a list, four values or six, metadata, a vector-of :double, a
   double array."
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

(defn- p4-points
  "n points: p4-point's, the same point twice in a row now and then, and in
   a long frame, one bad point at a place that crosses a vector's array
   boundaries (or none)."
  [^SplittableRandom rng n]
  (let [points (loop [acc (transient []) i 0]
                 (if (< i n)
                   (let [p (p4-point rng)]
                     (if (and (< (inc i) n) (zero? (.nextInt rng 20)))
                       (recur (conj! (conj! acc p) p) (+ i 2))
                       (recur (conj! acc p) (inc i))))
                   (persistent! acc)))]
    (if (and (> n 40) (.nextBoolean rng))
      (assoc points (min (dec n) (long (p4-pick rng [0 31 32 33 1023 1055 1056 1057 (dec n)]))) [0.0 ##NaN 1.0 1.0 1.0])
      points)))

(defn- p4-frame
  "A frame of 0-12 points mostly, else 30-70 (past a vector's 32-point
   tail) or 1,000-1,100 (past its first 1,056), with good points only in
   about a third of the frames. Most are vectors; the rest another
   collection, or nil."
  [^SplittableRandom rng]
  (let [n (case (.nextInt rng 50)
            0 (+ 30 (.nextInt rng 41))
            1 (+ 1000 (.nextInt rng 101))
            (.nextInt rng 13))
        clean? (zero? (.nextInt rng 3))
        points (if clean?
                 (vec (repeatedly n #(let [lit? (.nextBoolean rng)
                                           c (fn [] (if lit? (.nextDouble rng) 0.0))]
                                       [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0) (c) (c) (c)])))
                 (p4-points rng n))]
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


;; What must hold

(defn- p4-sanitized
  "What sanitize (today's or the old) gives for frame, or the class of what
   it throws."
  [sanitize frame]
  (try {:frame (sanitize frame)} (catch Throwable e {:throws (class e)})))

(defn- p4-own-points
  "The input's points by identity."
  [frame]
  (let [m (IdentityHashMap.)]
    (doseq [p (seq frame)] (.put m p true))
    m))

(defn- p4-differences
  "How new differs from old, sanitize-frame's results for frame: [] when it
   doesn't."
  [frame {old :frame old-throws :throws} {new :frame new-throws :throws}]
  (if (or old-throws new-throws)
    (when (not= old-throws new-throws) [[:throws old-throws new-throws]])
    (let [^IdentityHashMap own (p4-own-points frame)]
      (cond-> []
        (not= old new) (conj [:frame old new])
        (not= (class old) (class new)) (conj [:class (class old) (class new)])
        (not= (meta old) (meta new)) (conj [:meta (meta old) (meta new)])
        (not= (identical? old frame) (identical? new frame)) (conj [:the-input-itself (identical? old frame)])
        (and (= (count old) (count new))
             (not-every? true? (map (fn [o n]
                                      (if (.containsKey own o) (identical? o n) (not (.containsKey own n))))
                                    old new)))
        (conj [:own-points (mapv #(.containsKey own %) old) (mapv #(.containsKey own %) new)])))))

(defn- p4-paths
  "sanitize-frame's paths for frame, by the old one: all good (kept as a
   vector), some dropped, a dark point put in front, a lone point doubled,
   empty, the input given back, or a throw."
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
      (dotimes [_ 20000]
        (let [frame (p4-frame rng)
              old (p4-sanitized p4-sanitize-as-before frame)
              new (p4-sanitized rules/sanitize-frame frame)
              diffs (p4-differences frame old new)]
          (doseq [path (p4-paths frame old)] (vswap! seen update path (fnil inc 0)))
          (when (seq diffs)
            (vswap! problems conj (pr-str {:frame (if (> (count (seq frame)) 20) (str (count (seq frame)) " points") frame)
                                           :differences diffs})))))
      (when (seq @problems)
        (println (str "SANITIZE PIN FAILURE, seed " seed " (SANITIZE_FUZZ_SEED=" seed "):\n"
                      (str/join "\n" (take 10 @problems)))))
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (let [floors {:all-good 6000 :some-dropped 3500 :dark-in-front 4000 :lone-doubled 400 :empty 1000
                    :the-input-itself 2500 :throws 100 :long-all-good 20 :long-some-dropped 50}
            short (for [[path floor] floors :when (< (get @seen path 0) floor)] [path (get @seen path 0) floor])]
        (is (empty? short) (str "seed " seed ": the cases reached " (pr-str @seen)))))))
