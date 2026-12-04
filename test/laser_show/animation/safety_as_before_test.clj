(ns laser-show.animation.safety-as-before-test
  "The pin of the safety stage's clip on primitive locals
   (plans/2026-12-04-frame-copying §4.3 phase 3 and §8.5, the owner's yes in
   §11 Q1): apply-safety, intervals and inside? against their copies as they
   were (laser-show.animation.safety-as-before), compared strictly. The same
   class, count and metadata; every number the same bits (.equals: -0.0 is
   not 0.0, NaN is NaN); the same input points kept, by identity; the frame
   itself back where it was; the same exception class where one throws.

   clips-as-before-test runs 20,000 seeded zones and frames a seed, and in
   each zone five moves for intervals and five points for inside?:
   SAFETY_PIN_SEED=<seed> runs one seed, SAFETY_PIN_SEEDS=<n> seeds 1 to n
   (walk/seeds); 200 run by hand before a merge (§8.5). Coordinates sit on a
   zone's edges, a float step from them, or a step from them either side of
   eps, min-blocked and min-allowed; there are NaN, infinite and odd points,
   nil and false points that end a frame, zones normalize can't read, and
   zones as a file stores them. A first failure prints its seed and its case,
   shrunk (walk/shrink). The 21 paths the old code takes are counted, each
   against a floor: a generator that stops reaching one tests less than it
   says. boundary-cases-as-before-test is a table of edges by hand.

   intervals and inside? are compared on zones whose rectangles are four
   numbers each: given anything else they throw, where the old ones could
   answer when they didn't reach the bad value (§7, invariant 7). Only these
   tests and safety-test call them directly.

   This is a safety test (AGENTS.md, Safety Stage): when it fails, fix the
   code or stop and report. Its seed, its 20,000 cases and its floors change
   only with the owner's yes."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.safety-as-before :as old]
            [laser-show.animation.types :as t]
            [laser-show.test-support.walk :as walk])
  (:import [java.util IdentityHashMap Random]))

(def ^:private pin-seeds (walk/seeds "SAFETY_PIN" [20261205]))

(def ^:private ^:const pin-cases 20000)

(def ^:private old-clip @#'old/clip)
(def ^:private old-subtract @#'old/subtract)


(defn- chance? [^Random rng p] (< (.nextDouble rng) (double p)))

(defn- pick [^Random rng coll] (nth coll (.nextInt rng (count coll))))

(defn- uniform [^Random rng lo hi]
  (+ (double lo) (* (- (double hi) (double lo)) (.nextDouble rng))))

(def ^:private offsets
  "What snapped adds to one of a zone's values: nothing, or a step to one
   side of eps (1e-12), min-blocked (1e-9) or min-allowed (1e-6)."
  [0.0 0.0 0.0 1e-12 -1e-12 5e-13 -5e-13 2e-12 -2e-12 1e-9 -1e-9 1e-6 -1e-6 2e-6 -2e-6])

(defn- snapped
  "A coordinate at one of vs: exactly, the float either side of it, or off
   by one of offsets."
  [^Random rng vs]
  (let [v (double (pick rng vs))]
    (case (.nextInt rng 8)
      0 (Math/nextUp v)
      1 (Math/nextDown v)
      (+ v (double (pick rng offsets))))))

(defn- coordinate [rng vs]
  (cond (chance? rng 0.35) (snapped rng vs)
        (chance? rng 0.04) (pick rng [0.0 -0.0 1.0 -1.0])
        :else (uniform rng -1.3 1.3)))

(defn- rect [rng vs]
  (let [c #(if (chance? rng 0.3) (snapped rng vs) (uniform rng -1.2 1.2))
        x0 (c) y0 (c)
        x1 (if (chance? rng 0.06) x0 (c))
        y1 (if (chance? rng 0.06) y0 (c))]
    [x0 y0 x1 y1]))

(defn- limit
  "A limit normalize reads: a tiny square, a band across or down, a half or
   a quarter, or any rectangle snapped to -1, 0 and 1."
  [^Random rng]
  (loop []
    (let [r (case (.nextInt rng 10)
              0 (let [x (uniform rng -0.9 0.9) y (uniform rng -0.9 0.9) s (uniform rng 1e-3 0.05)]
                  [x y (+ x s) (+ y s)])
              1 [-1.0 (uniform rng -1 0) 1.0 (uniform rng 0 1)]
              2 [(uniform rng -1 0) -1.0 (uniform rng 0 1) 1.0]
              3 (pick rng [[0.0 -1.0 1.0 1.0] [-1.0 0.0 1.0 1.0] [-1.0 -1.0 0.0 1.0] [-0.5 -0.5 0.0 0.0]])
              (let [[a b c d] (rect rng [-1.0 1.0 0.0])] [(min a c) (min b d) (max a c) (max b d)]))
          [x0 y0 x1 y1] (mapv #(Math/max -1.0 (Math/min 1.0 (double %))) r)]
      (if (and (> x1 x0) (> y1 y0)) r (recur)))))

(defn- blocked-count [^Random rng]
  (let [u (.nextDouble rng)]
    (cond (< u 0.35) 0 (< u 0.65) 1 (< u 0.80) 2 (< u 0.88) 3 :else (+ 4 (.nextInt rng 6)))))

(defn- as-stored
  "r as a file might store it: its corners swapped, or its round numbers as
   longs and ratios."
  [rng r]
  (let [r (if (chance? rng 0.2) (let [[a b c d] r] [c d a b]) r)]
    (if (chance? rng 0.1)
      (mapv (fn [v] (let [d (double v)] (cond (== d 1.0) 1 (== d -1.0) -1 (== d 0.5) 1/2 (== d 0.0) 0 :else v))) r)
      r)))

(defn- zone
  "A zone: nil or the default in one of its forms; one normalize can't read;
   or a limit and up to nine blocked areas, each the limit itself, half of
   the limit or of another, a band beside the limit, or any rectangle
   snapped to the zone's values so far."
  [^Random rng]
  (cond
    (chance? rng 0.05) (pick rng [nil {} {:limit [-1 -1 1 1]} {:limit [-1.0 -1.0 1.0 1.0] :blocked []} {:blocked []}])
    (chance? rng 0.01) (pick rng [{:limit [0 0]} {:limit [0.5 -1 0.5 1]} {:blocked [[0 0 1]]} {:limit [-1 -1 1 ##NaN]}
                                  "x" {:blocked {:a 1}}])
    :else
    (let [l (limit rng)
          vs (into [-1.0 1.0 0.0] l)
          bs (loop [bs [] k (blocked-count rng)]
               (if (zero? k)
                 bs
                 (let [vs (into vs (apply concat bs))
                       b (case (.nextInt rng 12)
                           0 l
                           1 (let [[x0 y0 x1 y1] (pick rng (conj bs l))] [x0 y0 (+ x0 (* 0.5 (- x1 x0))) y1])
                           2 (let [[_ y0 x1 y1] l] [x1 y0 (+ x1 0.2) y1])
                           (rect rng vs))]
                   (recur (conj bs b) (dec k)))))]
      (cond-> {:limit (as-stored rng l)}
        (or (seq bs) (chance? rng 0.5)) (assoc :blocked (mapv #(as-stored rng %) bs))))))

(defn- zone-values
  "The numbers s's edges sit at, with -1, 0 and 1: what snapped aims at."
  [s]
  (try (let [{:keys [limit blocked]} (safety/normalize s)]
         (into (into [-1.0 1.0 0.0] limit) (apply concat blocked)))
       (catch Exception _ [-1.0 0.0 1.0])))

(defn- colour [^Random rng]
  (case (.nextInt rng 10)
    0 [1.0 1.0 1.0]
    1 [0.0 0.0 (uniform rng 0.1 1)]
    2 [5e-7 0.0 0.0]
    [(.nextDouble rng) (.nextDouble rng) (.nextDouble rng)]))

(defn- odd-point
  "A point at (x, y) that isn't five finite doubles in a vector: one the
   stage drops (not finite, not numbers, too short, not a vector), nil or
   false, which end the frame, or one it keeps as it is (a vector of
   primitives, a sixth value, metadata, longs and ratios)."
  [^Random rng x y]
  (case (.nextInt rng 16)
    0 [##NaN y 1.0 1.0 1.0]
    1 [x ##Inf 1.0 1.0 1.0]
    2 [x y ##NaN 1.0 1.0]
    3 [x y 1.0 ##-Inf 0.0]
    4 [x nil 1.0 1.0 1.0]
    5 [x y "1" 1.0 1.0]
    6 [x y 1.0 1.0]
    7 (list x y 1.0 1.0 1.0)
    8 nil
    9 (vector-of :double x y 1.0 0.5 0.0)
    10 [x y 1.0 0.5 0.0 :extra]
    11 (with-meta [x y 1.0 1.0 1.0] {:m 1})
    12 [(pick rng [0 1 -1 1/2 -1/2]) (pick rng [0 1 -1 1/2]) 1 1 1]
    13 {:x x}
    14 false
    15 [(pick rng [0 1 -1 1/2]) (pick rng [0 -1 1/2]) 0 0 0]))

(defn- frame-point
  "The point after prev: often on a line with it (the same x or y, the same
   place, a step under or over eps), else at or near the zone's values (vs)
   or anywhere; 5 % odd, 32 % dark."
  [^Random rng vs prev]
  (let [[px py] (if (vector? prev) prev [0.0 0.0])
        px (if (number? px) (double px) 0.0)
        py (if (number? py) (double py) 0.0)
        u (.nextDouble rng)
        [x y] (cond (< u 0.02) [(pick rng [0.0 1e-12 -1e-12 2e-12]) py]
                    (< u 0.04) [px py]
                    (< u 0.06) [(+ px 4e-13) (- py 3e-13)]
                    (< u 0.07) [(+ px 1.5e-12) py]
                    (< u 0.11) [px (coordinate rng vs)]
                    (< u 0.15) [(coordinate rng vs) py]
                    :else [(coordinate rng vs) (coordinate rng vs)])]
    (cond
      (chance? rng 0.05) (odd-point rng x y)
      (chance? rng 0.32) [x y 0.0 0.0 0.0]
      :else (into [x y] (colour rng)))))

(defn- frame
  "A frame for zone s: empty, one point, 2-40 or 100-399. For a zone with
   no blocked areas 15 % lie wholly inside its limit, some on its edges, and
   come back as they are; the rest walk by frame-point. 1 in 50 is nil, a
   seq or a list instead of a vector."
  [^Random rng s]
  (let [vs (zone-values s)
        n (let [u (.nextDouble rng)]
            (cond (< u 0.03) 0 (< u 0.08) 1 (< u 0.95) (+ 2 (.nextInt rng 39)) :else (+ 100 (.nextInt rng 300))))
        inside? (and (map? s) (empty? (:blocked s)) (chance? rng 0.15)
                     (try (safety/normalize s) true (catch Exception _ false)))
        pts (if inside?
              (let [[x0 y0 x1 y1] (:limit (safety/normalize s))
                    c (fn [a b] (if (chance? rng 0.2) (pick rng [a b]) (uniform rng a b)))]
                (vec (repeatedly n #(into [(c x0 x1) (c y0 y1)] (if (chance? rng 0.3) [0.0 0.0 0.0] (colour rng))))))
              (loop [pts [] prev nil k n]
                (if (zero? k)
                  pts
                  (let [pt (frame-point rng vs prev)]
                    (recur (conj pts pt) (if (vector? pt) pt prev) (dec k))))))]
    (case (.nextInt rng 50)
      0 nil
      1 (seq pts)
      2 (apply list pts)
      pts)))

(defn- four-numbers? [r]
  (and (sequential? r) (<= 4 (count r)) (every? number? (take 4 r))))

(defn- direct-zone?
  "May intervals and inside? be given s straight: a map whose limit (if any)
   and blocked areas are four numbers each?"
  [s]
  (and (map? s)
       (or (nil? (:limit s)) (four-numbers? (:limit s)))
       (or (nil? (:blocked s)) (and (sequential? (:blocked s)) (every? four-numbers? (:blocked s))))))


(defn- same-number? [a b]
  (if (number? a) (and (number? b) (.equals ^Object a b)) (= a b)))

(defn- same-point?
  "a and b of one class, and a point's numbers the same bits; a frame the
   default zone passes as it is can hold anything (nil, false, a map)."
  [a b]
  (and (= (class a) (class b))
       (if (sequential? a)
         (and (= (count a) (count b)) (= (meta a) (meta b))
              (every? true? (map same-number? a b)))
         (= a b))))

(defn- sources
  "For each point of out, the index in frame of the point it is
   (identical?), or -1 for a new one."
  [frame out]
  (let [m (IdentityHashMap.)]
    (doseq [[i p] (map-indexed vector frame)]
      (when (and p (not (.containsKey m p))) (.put m p i)))
    (mapv #(if (.containsKey m %) (.get m %) -1) out)))

(defn- outcome
  "(f)'s value, or what it threw: its class, and whether normalize said the
   zone can't be read."
  [f]
  (try {:value (f)}
       (catch Throwable e {:thrown (class e) :unreadable (some-> (ex-data e) ::safety/unreadable)})))

(defn- same-frame? [frame o n]
  (if (or (:thrown o) (:thrown n))
    (= (dissoc o :value) (dissoc n :value))
    (let [a (:value o) b (:value n)]
      (or (and (identical? a frame) (identical? b frame))
          (and (= (identical? a frame) (identical? b frame))
               (= (nil? a) (nil? b)) (= (class a) (class b)) (= (meta a) (meta b))
               (= (count a) (count b))
               (every? true? (map same-point? a b))
               (= (sources frame a) (sources frame b)))))))

(defn- same-parts? [o n]
  (if (or (:thrown o) (:thrown n))
    (= o n)
    (let [a (:value o) b (:value n)]
      (and (= (class a) (class b)) (= (count a) (count b))
           (every? true? (map (fn [x y] (and (= (class x) (class y)) (= (count x) (count y))
                                             (every? true? (map same-number? x y))))
                              a b))))))

(defn- apply-safety-differs
  "nil when old and new apply-safety give the same for s and frame, else
   what each gave; o is the old one's outcome, when it is known."
  ([s frame] (apply-safety-differs s frame (outcome #(old/apply-safety s frame))))
  ([s frame o]
   (let [n (outcome #(safety/apply-safety s frame))]
     (when-not (same-frame? frame o n)
       {:kind :apply-safety :zone s :frame frame :old o :new n}))))

(defn- intervals-differ [s p q]
  (let [o (outcome #(old/intervals s p q))
        n (outcome #(safety/intervals s p q))]
    (when-not (same-parts? o n)
      {:kind :intervals :zone s :p p :q q :old o :new n})))

(defn- inside-differs [s x y]
  (let [o (outcome #(old/inside? s x y))
        n (outcome #(safety/inside? s x y))]
    (when-not (= o n)
      {:kind :inside? :zone s :x x :y y :old o :new n})))


(defn- finite-point? [pt]
  (and (vector? pt) (<= 5 (count pt))
       (every? #(and (number? %) (Double/isFinite (double %))) (take 5 pt))))

(defn- count-move!
  "Count the paths old/intervals takes for the lit move p→q in zone s
   (normalized): a dwell, allowed or not; an edge it runs along within eps;
   the limit missed, touched at a point, crossed or not; blocked parts
   ignored (under min-blocked), cut out or splitting a part; allowed parts
   dropped (under min-allowed), several left, one ending at q."
  [hit! {:keys [limit blocked]} p q]
  (let [px (double (p t/X)) py (double (p t/Y))
        dx (- (double (q t/X)) px) dy (- (double (q t/Y)) py)]
    (if (and (< (Math/abs dx) 1e-12) (< (Math/abs dy) 1e-12))
      (hit! (if (old/inside? {:limit limit :blocked blocked} (q t/X) (q t/Y)) :dwell-allowed :dwell-not))
      (let [within-eps? (fn [[x0 y0 x1 y1]]
                          (some (fn [[e d]] (and (zero? (double e)) (< (double d) 0.0) (>= (double d) -1e-12)))
                                [[(- dx) (- px x0)] [dx (- x1 px)] [(- dy) (- py y0)] [dy (- y1 py)]]))]
        (when (some within-eps? (cons limit blocked)) (hit! :parallel-within-eps))
        (if-let [[t0 t1] (old-clip limit px py dx dy)]
          (do (when (== (double t0) (double t1)) (hit! :limit-touch))
              (hit! (if (and (== 0.0 (double t0)) (== 1.0 (double t1))) :limit-whole :limit-cut))
              (let [parts (reduce (fn [parts b]
                                    (if-let [[b0 b1] (old-clip b px py dx dy)]
                                      (if (< (- (double b1) (double b0)) 1e-9)
                                        (do (hit! :blocked-ignored) parts)
                                        (do (when (some (fn [[a b]] (and (< (double a) (double b0)) (< (double b1) (double b))))
                                                        parts)
                                              (hit! :blocked-splits))
                                            (hit! :blocked-cuts)
                                            (old-subtract parts b0 b1)))
                                      parts))
                                  [[t0 t1]] blocked)
                    kept (filterv (fn [[a b]] (>= (- (double b) (double a)) 1e-6)) parts)]
                (when (< (count kept) (count parts)) (hit! :part-dropped))
                (when (> (count kept) 1) (hit! :several-parts))
                (when (some (fn [[a b]] (and (> (double a) 0.0) (== 1.0 (double b)))) kept) (hit! :part-ends-at-1))))
          (hit! :limit-misses))))))

(defn- count-frame!
  "Count the paths old/apply-safety took to out for frame in zone s: the
   frame back as it is (the default zone, or wholly inside), clipped to a
   limit only or with blocked areas; a nil or false point; a point dropped
   or kept that isn't five finite numbers; a held dark move that isn't
   allowed; and each lit move's (count-move!)."
  [hit! s frame out]
  (let [s (safety/normalize s)]
    (cond
      (identical? out frame) (hit! (if (safety/identity? s) :identity-default :identity-inside))
      (seq (:blocked s)) (hit! :with-blocked)
      :else (hit! :limit-only-clipped))
    (when (some #(or (nil? %) (false? %)) frame) (hit! :ends-at-nil))
    (when (some #(and (some? %) (not (false? %)) (not (finite-point? %))) frame) (hit! :odd-point))
    (when (seq (:blocked s))
      (doseq [[a b] (partition 2 1 out)
              :when (and (t/blanked? a) (t/blanked? b))]
        (when-not (= [[0.0 1.0]] (old/intervals s a b)) (hit! :dark-move-not-allowed))))
    (when-not (identical? out frame)
      (loop [pts (seq frame) p nil]
        (when-let [q (first pts)]
          (if (finite-point? q)
            (do (when-not (t/blanked? q) (count-move! hit! s (or p q) q))
                (recur (next pts) q))
            (recur (next pts) p)))))))

(def ^:private path-floors
  "The least each path is reached in 20,000 cases of a seed: about a
   quarter of what the default seed reaches."
  {:identity-default 200 :identity-inside 250 :limit-only-clipped 1200 :with-blocked 3000
   :unreadable 40 :ends-at-nil 400 :odd-point 2000 :dark-move-not-allowed 40000
   :dwell-allowed 500 :dwell-not 4000 :parallel-within-eps 150
   :limit-misses 30000 :limit-touch 600 :limit-whole 3000 :limit-cut 20000
   :blocked-ignored 1800 :blocked-cuts 20000 :blocked-splits 1200
   :part-dropped 1800 :several-parts 700 :part-ends-at-1 4500})


(defn- run-pin
  "Old against new on cases zones and frames from seed, each zone with five
   moves for intervals and five points for inside?: {:failures [what
   differed, with its :case] :reached {path count}}."
  [seed cases]
  (let [rng (Random. (long seed))
        failures (volatile! [])
        reached (volatile! {})
        hit! (fn [path] (vswap! reached update path (fnil inc 0)))
        fail! (fn [i f] (when f (vswap! failures conj (assoc f :case i))))]
    (dotimes [i cases]
      (let [s (zone rng)
            f (frame rng s)
            o (outcome #(old/apply-safety s f))]
        (fail! i (apply-safety-differs s f o))
        (if (contains? o :value) (count-frame! hit! s f (:value o)) (hit! :unreadable))
        (when (direct-zone? s)
          (let [z (if (chance? rng 0.5) s (try (safety/normalize s) (catch Exception _ s)))
                vs (zone-values s)]
            (dotimes [_ 5]
              (let [p (frame-point rng vs nil)
                    q (frame-point rng vs (when (chance? rng 0.3) p))
                    pick-v #(if (chance? rng 0.05) (pick rng [##NaN ##Inf ##-Inf -0.0]) (coordinate rng vs))]
                (fail! i (intervals-differ z p q))
                (fail! i (inside-differs z (pick-v) (pick-v)))))))))
    {:failures @failures :reached @reached}))


(defn- steps
  "A failure's input as the steps walk/shrink cuts: the zone's blocked
   areas, then the frame's points."
  [{:keys [zone frame]}]
  (cond-> []
    (and (map? zone) (sequential? (:blocked zone))) (into (map #(vector :blocked %)) (:blocked zone))
    (sequential? frame) (into (map #(vector :point %)) frame)))

(defn- with-steps
  "failure's input with only the steps left: its zone's blocked areas and
   its frame's points, the frame of the kind it was."
  [{:keys [zone frame] :as failure} steps]
  (let [of (fn [kind] (into [] (comp (filter #(= kind (first %))) (map second)) steps))
        points (of :point)]
    (cond-> failure
      (and (map? zone) (sequential? (:blocked zone))) (assoc-in [:zone :blocked] (of :blocked))
      (vector? frame) (assoc :frame points)
      (seq? frame) (assoc :frame (if (list? frame) (apply list points) (seq points))))))

(defn- again
  "The failure of the same kind on failure's input, or nil if old and new
   agree on it."
  [{:keys [kind zone frame p q x y]}]
  (case kind
    :apply-safety (apply-safety-differs zone frame)
    :intervals (intervals-differ zone p q)
    :inside? (inside-differs zone x y)))

(defn- print-shrunk!
  "Print the first failure of each kind, shrunk to the fewest blocked areas
   and points on which old and new still differ, with the seed that runs it
   again."
  [seed failures]
  (doseq [first-failure (vals (into {} (map (juxt :kind identity)) (reverse failures)))]
    (let [{shrunk :failure} (walk/shrink (steps first-failure)
                                         (fn [ss] (again (with-steps first-failure ss)))
                                         {:same? #(= (:kind %1) (:kind %2))})
          shown (or shrunk first-failure)]
      (println (str "SAFETY PIN FAILURE, seed " seed " (SAFETY_PIN_SEED=" seed "), case " (:case first-failure)
                    " of " pin-cases ": " (name (:kind first-failure)) " differs"
                    (when-not shrunk " (it didn't fail again when replayed, so it isn't shrunk)")
                    "\n" (pr-str (dissoc shown :kind :case)))))))

(deftest clips-as-before-test
  (doseq [seed pin-seeds]
    (let [{:keys [failures reached]} (run-pin seed pin-cases)]
      (when (seq failures) (print-shrunk! seed failures))
      (is (empty? failures)
          (str (count failures) " cases of seed " seed " differ: "
               (pr-str (frequencies (map :kind failures))) "; the first of each is printed above, shrunk"))
      (testing (str "seed " seed " reaches every path of the old code")
        (is (= (set (keys path-floors)) (set (keys reached))) "and only those")
        (doseq [[path floor] path-floors]
          (is (<= floor (get reached path 0)) (str path " reached " (get reached path 0) " times, under " floor)))))))


(defn- around
  "v and the floats either side of it."
  [v]
  (let [v (double v)] [v (Math/nextUp v) (Math/nextDown v)]))

(def ^:private boundary-zones
  "Zones whose edges the table's cases sit on: the default in its forms, a
   limit alone, blocked areas inside it, one of no width, all of it blocked,
   blocked areas on its edges from outside, overlapping ones, its corners
   swapped, longs and ratios, -0.0 edges, a limit 1e-7 wide, and zones
   normalize can't read."
  [nil {} {:limit [-1 -1 1 1] :blocked []}
   {:limit [-0.5 -0.5 0.5 0.5]}
   {:limit [-0.5 -0.25 0.5 0.75] :blocked [[-0.1 -0.1 0.1 0.1]]}
   {:limit [-0.5 -0.5 0.5 0.5] :blocked [[0.0 -1.0 0.0 1.0]]}
   {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.5 -0.5 0.5 0.5]]}
   {:limit [-0.5 -0.5 0.5 0.5] :blocked [[0.5 -0.5 0.7 0.5] [-0.7 0.5 -0.5 0.7]]}
   {:limit [-0.5 -0.5 0.5 0.5] :blocked [[-0.3 -1.0 -0.1 1.0] [-0.2 -1.0 0.2 1.0] [0.3 0.3 0.4 0.4]]}
   {:limit [0.5 0.5 -0.5 -0.5]}
   {:limit [-1 -1 0 1] :blocked [[0 0 1/2 1/2]]}
   {:limit [-0.0 -1.0 1.0 -0.0] :blocked [[-0.0 -0.5 0.5 -0.0]]}
   {:limit [-1.0 -1.0 1.0 1.0] :blocked [[-0.5 -0.5 0.5 0.5]]}
   {:limit [0.1 0.1 0.1000001 0.1000001]}
   {:limit [0 0]} {:limit [0.5 -1 0.5 1]} {:blocked [[0 0 1]]} {:limit [-1 -1 1 ##NaN]} "x" {:blocked {:a 1}}])

(defn- rects
  "s's rectangles, limit first: normalized, or as given when normalize can't
   read them but they are four numbers each; none for any other zone."
  [s]
  (try (let [{:keys [limit blocked]} (safety/normalize s)] (cons limit blocked))
       (catch Exception _
         (if (direct-zone? s)
           (map #(mapv double (take 4 %)) (cons (or (:limit s) (:limit safety/default-safety)) (:blocked s)))
           []))))

(defn- grid
  "The points of a zone's edges: every x and y its rectangles have, with -1,
   0 and 1."
  [s]
  (let [rs (rects s)
        xs (distinct (concat [-1.0 0.0 1.0] (mapcat (fn [[x0 _ x1 _]] [x0 x1]) rs)))
        ys (distinct (concat [-1.0 0.0 1.0] (mapcat (fn [[_ y0 _ y1]] [y0 y1]) rs)))]
    (for [x xs y ys] [x y])))

(defn- lit [[x y]] [x y 1.0 1.0 1.0])
(defn- dark [[x y]] [x y 0.0 0.0 0.0])

(defn- edge-moves
  "Moves along each edge line of s's rectangles and a step either side of
   it: under eps, at it, over it and at min-blocked."
  [s]
  (for [[x0 y0 x1 y1] (rects s)
        d [0.0 5e-13 -5e-13 1e-12 -1e-12 2e-12 -2e-12 1e-9 -1e-9]
        move [[[(+ x0 d) (- y0 0.1)] [(+ x0 d) (+ y1 0.1)]]
              [[(+ x1 d) (+ y1 0.1)] [(+ x1 d) (- y0 0.1)]]
              [[(- x0 0.1) (+ y0 d)] [(+ x1 0.1) (+ y0 d)]]
              [[(+ x1 0.1) (+ y1 d)] [(- x0 0.1) (+ y1 d)]]
              [[x0 (+ y0 d)] [x1 (+ y0 d)]]]]
    move))

(defn- steps-from
  "Moves from (x, y) by a step under eps, at it, over it, and at min-blocked
   and min-allowed, across, up and diagonally."
  [[x y]]
  (for [d [5e-13 1e-12 2e-12 1e-9 1e-6 2e-6] [ux uy] [[1 0] [0 1] [1 1] [-1 -1]]]
    [[x y] [(+ x (* ux d)) (+ y (* uy d))]]))

(defn- boundary-frames
  "Frames on s's edges: its grid walked lit, dark and in turn; each edge
   move and each step as a lit line and from dark; with a nil, a false or an
   odd point in it; as a list, a seq, an eduction and a bare IReduceInit
   (no seq: the inside check throws); nil, empty and one point."
  [s]
  (let [g (vec (grid s))
        moves (concat (edge-moves s) (mapcat steps-from g))
        walk (mapv lit g)]
    (concat
     [nil [] [(lit (first g))] [(dark (first g))]
      walk (mapv dark g) (vec (map-indexed (fn [i p] (if (even? i) (lit p) (dark p))) g))
      (apply list walk) (seq walk)
      (assoc walk 3 nil) (assoc walk 3 false) (assoc walk 0 nil)
      (assoc walk 2 [##NaN 0.0 1.0 1.0 1.0]) (assoc walk 2 [0.0 0.0 ##Inf 1.0 1.0])
      (assoc walk 2 (vector-of :double 0.3 0.3 1.0 1.0 1.0)) (assoc walk 2 [1 0 1 1 1])
      (assoc walk 2 (with-meta (lit [0.25 0.25]) {:m 1})) (assoc walk 2 [0.25 0.25 1.0 1.0 1.0 :extra])
      (reify clojure.lang.IReduceInit (reduce [_ f init] (reduce f init walk)))
      (let [inside [(lit [0.0 0.0]) (lit [0.01 0.01])]]
        (reify clojure.lang.IReduceInit (reduce [_ f init] (reduce f init inside))))
      (eduction (map identity) walk)]
     (for [[a b] moves] [(lit a) (lit b)])
     (for [[a b] moves] [(dark a) (lit b)])
     (for [[a b] (partition 2 (map second moves))] [(lit a) (dark b) (lit a)]))))

(defn- first-few
  "What (f case) gives for the first three cases it isn't nil for, and how
   many there were in all."
  [f cases]
  (let [found (keep f cases)]
    (when (seq found) {:cases (count found) :first (take 3 found)})))

(deftest boundary-cases-as-before-test
  (doseq [s boundary-zones]
    (testing (pr-str s)
      (is (nil? (first-few #(apply-safety-differs s %) (boundary-frames s))) "apply-safety")
      (when (direct-zone? s)
        (doseq [z (distinct [s (try (safety/normalize s) (catch Exception _ s))])
                :let [g (grid z)]]
          (is (nil? (first-few (fn [[a b]] (intervals-differ z (lit a) (lit b)))
                               (concat (for [a g b g] [a b]) (edge-moves z) (mapcat steps-from g))))
              (str "intervals in " (pr-str z)))
          (is (nil? (first-few (fn [[x y]] (inside-differs z x y))
                               (concat (for [[x y] g x' (around x) y' (around y)] [x' y'])
                                       (for [v [##NaN ##Inf ##-Inf -0.0 0.0 1 1/2]] [v v])
                                       [[##NaN 0.0] [0.0 ##NaN] [##Inf 0.0] [0.0 ##-Inf]])))
              (str "inside? in " (pr-str z))))))))
