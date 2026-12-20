(ns laser-show.idn.frame-rules-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.test-support.walk :as walk])
  (:import [clojure.lang ArrayChunk MapEntry]
           [java.util ArrayList SplittableRandom]))

(defn- d [x y] [x y 0.0 0.0 0.0])

(deftest sanitize-examples-test
  (doseq [[input output]
          [[[] []]
           [[[0.5 0.5 1.0 1.0 1.0]] [[0.5 0.5 0.0 0.0 0.0] [0.5 0.5 1.0 1.0 1.0]]]
           [[[0.0 0.0 0.0 0.0 0.0]] [[0.0 0.0 0.0 0.0 0.0] [0.0 0.0 0.0 0.0 0.0]]]
           [[(d 0.0 0.0) [##NaN ##NaN 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]] [(d 0.0 0.0) [0.5 0.0 1.0 1.0 1.0]]]
           [[(d 0.0 0.0) [0.2 nil 1.0 1.0 1.0]] [(d 0.0 0.0) (d 0.0 0.0)]]
           [[(d 0.0 0.0) [0.2 0.2 ##NaN 1.0 1.0]] [(d 0.0 0.0) (d 0.0 0.0)]]
           [[[##NaN ##NaN 1.0 1.0 1.0]] []]
           [[[##Inf 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]] [[0.5 0.0 0.0 0.0 0.0] [0.5 0.0 1.0 1.0 1.0]]]
           [[(d -0.5 0.0) [2.0 0.0 1.0 1.0 1.0]] [(d -0.5 0.0) [2.0 0.0 1.0 1.0 1.0]]]]]
    (is (= output (frame-rules/sanitize-frame input)) (pr-str input))))

(def ^:private bad-values [##NaN ##Inf ##-Inf nil])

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
            output (frame-rules/sanitize-frame input)
            good (filterv finite-point? input)]
        (testing (pr-str input)
          (is (every? finite-point? output) "no nil, NaN or ±Inf value")
          (when (seq output)
            (is (t/blanked? (first output)) "starts dark")
            (is (<= 2 (count output)) "at least 2 samples"))
          (is (= (empty? good) (empty? output)) "empty only when no good point is left")
          (is (= output (frame-rules/sanitize-frame output)) "idempotent")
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
      (is (= cut (frame-rules/cut-frame frame n)) (str n " of " (pr-str frame)))))
  (testing "a frame of n points or fewer comes back as it is"
    (doseq [frame [[] [(d 0.0 0.0) cut-a] [(d 0.0 0.0) cut-a cut-b cut-c]]]
      (is (identical? frame (frame-rules/cut-frame frame 4)))))
  (testing "sanitize-frame cuts after its dark point goes in front, and only with a limit"
    (let [frame [cut-a cut-b cut-c cut-e]]
      (is (= [(d 0.1 0.1) cut-a cut-b (d 0.2 0.2)] (frame-rules/sanitize-frame frame 4)))
      (is (= (frame-rules/sanitize-frame frame) (frame-rules/sanitize-frame frame nil)))
      (is (= 5 (count (frame-rules/sanitize-frame frame)))))))

(def ^:private cut-seeds (walk/seeds "CUT_FUZZ" [20261208]))

(defn- cut-frame-of
  [^SplittableRandom rng]
  (vec (for [_ (range (.nextInt rng 40))]
         (let [lit? (.nextBoolean rng)
               c #(if lit? (.nextDouble rng) 0.0)]
           [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0) (c) (c) (c)]))))

(defn- cut-problem
  [frame n]
  (let [out (frame-rules/cut-frame frame n)
        lit (fn [f] (count (remove t/blanked? f)))
        k (count out)
        tail (subvec out (min k (count (take-while true? (map = out frame)))))]
    (cond
      (> k (max n 2)) "more than n points"
      (and (<= (count frame) n) (not (identical? frame out))) "a frame that fits isn't the same vector"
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

(defrecord FastPathPoint [x y r g b])

(defn- fp-general-good-point? [pt]
  (boolean
   (and (cue-timing/finite (get pt t/X))
        (cue-timing/finite (get pt t/Y))
        (cue-timing/finite (get pt t/R))
        (cue-timing/finite (get pt t/G))
        (cue-timing/finite (get pt t/B)))))

(def ^:private fp-values
  [0.5 -0.0 0.0 1.0 -1.0 Double/MAX_VALUE Double/MIN_VALUE 1.5
   ##NaN ##Inf ##-Inf Float/NaN Float/POSITIVE_INFINITY (float 0.25)
   1 -1 1/2 1e400M 0.5M 1N (byte 1) (short 1) (int 1)
   nil "1" \a true false :x])

(defn- fp-shapes
  [vs]
  (let [[a b c d e] vs]
    {:vector [a b c d e]
     :vector-with-meta (with-meta [a b c d e] {:m 1})
     :vector-short [a b c d]
     :vector-6 [a b c d e 1.0]
     :vector-long (into [a b c d e] (repeat 40 0.5))
     :vector-from-array (vec (object-array vs))
     :vector-of (try (apply vector-of :double vs) (catch Exception _ nil))
     :subvec (subvec [0.5 a b c d e] 1)
     :list (apply list vs)
     :seq (seq vs)
     :lazy-seq (map identity vs)
     :array-chunk (ArrayChunk. (object-array vs))
     :record (->FastPathPoint a b c d e)
     :object-array (object-array vs)
     :int-keyed-map {0 a 1 b 2 c 3 d 4 e}
     :array-list (ArrayList. ^java.util.Collection vs)
     :map-entry (MapEntry. a b)}))

(deftest fast-path-accepts-what-the-general-path-accepts-test
  (let [good-point? @#'frame-rules/good-point?]
    (doseq [v fp-values
            slot (range 5)
            :let [vs (assoc [0.5 0.5 0.5 0.5 0.5] slot v)]
            [shape pt] (fp-shapes vs)
            :when (some? pt)]
      (is (= (fp-general-good-point? pt) (boolean (good-point? pt)))
          (str shape " with " (pr-str v) " at " slot)))
    (doseq [pt [nil "12345" 1 (Long/valueOf 5) [] {}]]
      (is (= (fp-general-good-point? pt) (boolean (good-point? pt))) (pr-str pt)))
    (testing "today's answers for the shapes the fast path must not change"
      (let [shapes (fp-shapes [0.5 0.5 0.5 0.5 0.5])]
        (doseq [[shape lit?] {:vector true :object-array true :int-keyed-map true
                              :array-chunk false :list false :seq false :record false
                              :vector-short false :map-entry false :array-list false}]
          (is (= lit? (fp-general-good-point? (shape shapes))) (str shape)))))))

(deftest a-vector-of-doubles-skips-the-general-finite-read-test
  (let [good-point? @#'frame-rules/good-point?
        calls (atom 0)
        finite cue-timing/finite]
    (with-redefs [cue-timing/finite (fn [v] (swap! calls inc) (finite v))]
      (is (good-point? [0.1 -0.2 1.0 0.0 0.5]))
      (is (not (good-point? [0.1 ##NaN 1.0 0.0 0.5])))
      (is (zero? @calls) "a PersistentVector of Doubles is read with .nth")
      (is (good-point? [0 0 1 1 1]))
      (is (pos? @calls) "a Long still goes through cue-timing/finite"))))
