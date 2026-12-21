(ns laser-show.idn.frame-rules-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(defn- d [x y] [x y 0.0 0.0 0.0])

(defn- sanitized
  ([points] (frame/->vectors (frame-rules/sanitize-frame (frame/from-vectors points))))
  ([points max-points] (frame/->vectors (frame-rules/sanitize-frame (frame/from-vectors points) max-points))))

(defn- cut-of [points n] (frame/->vectors (frame-rules/cut-frame (frame/from-vectors points) n)))

(deftest sanitize-examples-test
  (doseq [[input output]
          [[[] []]
           [[[0.5 0.5 1.0 1.0 1.0]] [[0.5 0.5 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]]]
           [[[0.0 0.0 0.0 0.0 0.0]] [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 0.0 0.0 0.0]]]
           [[(d 0.0 0.0) [##NaN ##NaN 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]] [(d 0.0 0.0) [0.5 0.0 1.0 1.0 1.0]]]
           [[(d 0.0 0.0) [0.2 ##-Inf 1.0 1.0 1.0]] [(d 0.0 0.0) (d 0.0 0.0)]]
           [[(d 0.0 0.0) [0.2 0.2 ##NaN 1.0 1.0]] [(d 0.0 0.0) (d 0.0 0.0)]]
           [[[##NaN ##NaN 1.0 1.0 1.0]] []]
           [[[##Inf 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]] [[0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]]
           [[(d -0.5 0.0) [2.0 0.0 1.0 1.0 1.0]] [(d -0.5 0.0) [2.0 0.0 1.0 1.0 1.0]]]]]
    (is (= output (sanitized input)) (pr-str input))))

(def ^:private bad-values [##NaN ##Inf ##-Inf ##NaN])

(defn- random-frame
  [^java.util.Random rng]
  (vec (for [_ (range (.nextInt rng 9))]
         (let [dark? (.nextBoolean rng)
               value (fn [lo hi]
                       (if (zero? (.nextInt rng 6))
                         (nth bad-values (.nextInt rng (count bad-values)))
                         (+ lo (* (- hi lo) (.nextDouble rng)))))]
           [(value -1.2 1.2) (value -1.2 1.2)
            (if dark? 0.0 (value 0.0 1.0)) (if dark? 0.0 (value 0.0 1.0)) (if dark? 0.0 (value 0.0 1.0))]))))

(defn- finite-point? [pt]
  (every? #(and (number? %) (Double/isFinite (double %))) pt))

(deftest sanitize-invariants-test
  (let [rng (java.util.Random. 20261116)]
    (dotimes [_ 2000]
      (let [input (random-frame rng)
            output (sanitized input)
            good (filterv finite-point? input)]
        (testing (pr-str input)
          (is (every? finite-point? output) "no NaN or ±Inf value")
          (when (seq output)
            (is (t/blanked? (first output)) "starts dark")
            (is (<= 2 (count output)) "at least 2 samples"))
          (is (= (empty? good) (empty? output)) "empty only when no good point is left")
          (is (= output (sanitized output)) "idempotent")
          (is (= (set (map #(subvec % 0 2) good)) (set (map #(subvec % 0 2) output)))
              "never moves a point and adds no new position")
          (is (= (set (remove t/blanked? good)) (set (remove t/blanked? output)))
              "never lights a dark point, never darkens a lit one")
          (is (= good (subvec output (- (count output) (count good))))
              "every good point is kept, in order, at the end")
          (is (<= (- (count output) (count good)) 1) "at most one point added"))))))

(def ^:private cut-a [0.1 0.1 1.0 0.0 0.0])
(def ^:private cut-b [0.2 0.2 0.0 1.0 0.0])
(def ^:private cut-c [0.3 0.3 0.0 0.0 1.0])
(def ^:private cut-e [0.5 0.5 1.0 1.0 1.0])

(deftest cut-ends-on-a-hold-test
  (testing "F-5 (04 MR1): a frame over n points keeps its start and ends on edge-dwell dark copies of its last kept point"
    (is (= 1 safety/edge-dwell) "the table below is for an edge-dwell of 1")
    (doseq [[frame n cut] [[[(d 0.0 0.0) cut-a cut-b cut-c cut-e] 4 [(d 0.0 0.0) cut-a cut-b (d 0.2 0.2)]]
                           [[(d 0.0 0.0) cut-a cut-b (d 0.9 0.9) cut-e] 4 [(d 0.0 0.0) cut-a cut-b (d 0.9 0.9)]]
                           [[(d 0.0 0.0) cut-a cut-b cut-c cut-e] 2 [(d 0.0 0.0) (d 0.0 0.0)]]
                           [[(d 0.0 0.0) cut-a cut-b cut-c cut-e] 5 [(d 0.0 0.0) cut-a cut-b cut-c cut-e]]]]
      (is (= cut (cut-of frame n)) (str n " of " (pr-str frame)))))
  (testing "a frame of n points or fewer comes back as it is"
    (doseq [points [[] [(d 0.0 0.0) cut-a] [(d 0.0 0.0) cut-a cut-b cut-c]]
            :let [f (frame/from-vectors points)]]
      (is (identical? f (frame-rules/cut-frame f 4)))))
  (testing "sanitize-frame cuts after its dark point goes in front, and only with a limit"
    (let [frame [cut-a cut-b cut-c cut-e]]
      (is (= [(d 0.1 0.1) cut-a cut-b (d 0.2 0.2)] (sanitized frame 4)))
      (is (= (sanitized frame) (sanitized frame nil)))
      (is (= 5 (count (sanitized frame)))))))

(def ^:private cut-seeds (walk/seeds "CUT_FUZZ" [20261208]))

(defn- cut-frame-of
  [^SplittableRandom rng]
  (vec (for [_ (range (.nextInt rng 40))]
         (let [lit? (.nextBoolean rng)
               c #(if lit? (.nextDouble rng) 0.0)]
           [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0) (c) (c) (c)]))))

(defn- cut-problem
  [frame n]
  (let [f (frame/from-vectors frame)
        cut-f (frame-rules/cut-frame f n)
        out (frame/->vectors cut-f)
        lit (fn [f] (count (remove t/blanked? f)))
        k (count out)
        tail (subvec out (min k (count (take-while true? (map = out frame)))))]
    (cond
      (> k (max n 2)) "more than n points"
      (and (<= (count frame) n) (not (identical? f cut-f))) "a frame that fits isn't the same frame"
      (and (> (count frame) n) (not= k n)) "a cut frame isn't n points"
      (not-every? t/blanked? tail) "not a prefix of the frame plus dark points"
      (not-every? (fn [pt] (some #(= (subvec pt 0 2) (subvec % 0 2)) frame)) tail) "a dark point where the frame never went"
      (> (lit out) (lit frame)) "more lit points than before"
      (and (seq out) (> (count frame) n) (not (t/blanked? (peek out)))) "a cut frame ends lit")))

(deftest cut-invariants-test
  (doseq [seed cut-seeds]
    (let [rng (SplittableRandom. (long seed))]
      (dotimes [_ 2000]
        (let [frame (cut-frame-of rng)
              n (+ 2 (.nextInt rng 30))]
          (when-let [problem (cut-problem frame n)]
            (let [{small :steps} (walk/shrink frame (fn [pts] (cut-problem (vec pts) n)))]
              (is false (str "seed " seed ", n " n ": " problem " for " (pr-str (vec small)))))))))))

(def ^:private not-frames
  [nil () {} [] (with-meta [] {:tick 1}) [[0.5 0.5 1.0 1.0 1.0] [0.6 0.5 1.0 1.0 1.0]]
   (list [0.0 0.0 1.0 1.0 1.0]) {:x 1} "frame" 42 (object-array [[0.5 0.5 1.0 1.0 1.0]])])

(deftest anything-but-a-frame-sanitizes-to-empty-test
  (doseq [x not-frames
          out [(frame-rules/sanitize-frame x) (frame-rules/sanitize-frame x 4) (frame-rules/cut-frame x 4)]]
    (is (= [] out) (pr-str x))
    (is (vector? out) (pr-str x))
    (is (nil? (meta out)) (pr-str x))))
