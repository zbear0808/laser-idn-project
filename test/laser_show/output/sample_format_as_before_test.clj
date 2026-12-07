(ns laser-show.output.sample-format-as-before-test
  "sample-format's private clamp as it was at 309ba9f1, a cond whose :else
   boxed the double it gave back (frame-copying phase 4: the cond in
   plans/2026-12-04-frame-copying/00-overview.md's follow-up 1), kept here,
   against the clamps sample-format's xy-code and colour-code call today,
   t/clamp-coord for x and y and t/clamp-unit for a colour
   (plans/2026-12-07-helper-reuse/review-02-timeline-vibes-backend.md@df3eb79c
   B1): the same double, bit for bit, on seeded values at the
   encoder's two bounds. It pins those two t/ fns, not which fn the encoder
   calls: an encoder that moved to another clamp would need its own pin. The test counts the cases it
   reached below, above and between the bounds, NaN and the signed zeros
   against a floor. A failure prints the seed and its input. One seed:
   SAMPLE_FORMAT_FUZZ_SEED=<n>; seeds 1 to n: SAMPLE_FORMAT_FUZZ_SEEDS=<n>."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.types :as t]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private p4-seeds (walk/seeds "SAMPLE_FORMAT_FUZZ" [20261204]))

(defn- p4-clamp-as-before
  "sample-format's clamp at 309ba9f1."
  ^double [^double v ^double lo ^double hi]
  (cond (< v lo) lo
        (> v hi) hi
        :else v))

(defn- p4-pick [^SplittableRandom rng coll]
  (nth coll (.nextInt rng (count coll))))

(defn- p4-double
  "Near the bounds or not: a bound or its neighbour, a signed zero, NaN, an
   infinity, the largest and smallest doubles, or anywhere in -2 to 2."
  ^double [^SplittableRandom rng ^double lo ^double hi]
  (case (.nextInt rng 8)
    0 (p4-pick rng [lo hi (Math/nextUp lo) (Math/nextDown lo) (Math/nextUp hi) (Math/nextDown hi)])
    1 (p4-pick rng [0.0 -0.0])
    2 (p4-pick rng [##NaN ##Inf ##-Inf Double/MAX_VALUE (- Double/MAX_VALUE) Double/MIN_VALUE (- Double/MIN_VALUE)])
    (- (* 4.0 (.nextDouble rng)) 2.0)))

(defn- p4-bounds
  "The encoder's two, -1 to 1 and 0 to 1."
  [^SplittableRandom rng]
  (if (.nextBoolean rng) [-1.0 1.0] [0.0 1.0]))

(defn- p4-clamp-now
  "What sample-format clamps v with between lo (-1 or 0) and 1."
  ^double [^double v ^double lo]
  (if (== lo -1.0) (t/clamp-coord v) (t/clamp-unit v)))

(defn- p4-paths [^double v ^double lo ^double hi]
  (cond-> #{}
    (Double/isNaN v) (conj :nan)
    (< v lo) (conj :below)
    (> v hi) (conj :above)
    (<= lo v hi) (conj :between)
    (and (zero? v) (or (zero? lo) (zero? hi))) (conj :signed-zero-at-a-bound)))

(deftest clamp-as-before-test
  (doseq [seed p4-seeds]
    (let [rng (SplittableRandom. (long seed))
          seen (volatile! {})
          problems (volatile! [])]
      (dotimes [_ 50000]
        (let [[lo hi] (p4-bounds rng)
              v (p4-double rng lo hi)
              old (p4-clamp-as-before v lo hi)
              new (p4-clamp-now v lo)]
          (doseq [path (p4-paths v lo hi)] (vswap! seen update path (fnil inc 0)))
          (when-not (== (Double/doubleToRawLongBits old) (Double/doubleToRawLongBits new))
            (vswap! problems conj (pr-str {:v v :lo lo :hi hi :old old :new new})))))
      (when (seq @problems)
        (println (str "SAMPLE FORMAT PIN FAILURE, seed " seed " (SAMPLE_FORMAT_FUZZ_SEED=" seed "):\n"
                      (str/join "\n" (take 10 @problems)))))
      (is (empty? @problems) (str "seed " seed ": " (first @problems)))
      (let [floors {:nan 400 :below 8000 :above 7000 :between 9000 :signed-zero-at-a-bound 1350}
            short (for [[path floor] floors :when (< (get @seen path 0) floor)] [path (get @seen path 0) floor])]
        (is (empty? short) (str "seed " seed ": the cases reached " (pr-str @seen)))))))
