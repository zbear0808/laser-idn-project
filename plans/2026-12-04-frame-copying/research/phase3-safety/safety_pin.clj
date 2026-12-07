;; A prototype of phase 3's pin (scratch, not test/): today's
;; laser-show.animation.safety (the old) against the scratch rewrite
;; (scratch/safety_new.clj) on seeded zones, frames and moves, compared
;; strictly (classes, bits, which input points are kept), with the paths
;; the cases reach counted, then the same pin run against mutants of the
;; rewrite, each of which should fail. Run from the worktree's root:
;;   clj -M:mac-arm:dev -i scratch/safety_pin.clj
;; -Dpin.seed=<n> for another seed, -Dpin.cases=<n> for more frames.
(load-file "scratch/safety_new.clj")
(ns scratch.safety-pin
  (:require [clojure.string :as str]
            [laser-show.animation.safety :as old]
            [laser-show.animation.types :as t])
  (:import [java.util IdentityHashMap Random]))

(def ^:private old-clip @#'old/clip)
(def ^:private old-subtract @#'old/subtract)


;; The generator

(defn- chance [^Random rng p] (< (.nextDouble rng) (double p)))
(defn- pick [^Random rng coll] (nth coll (.nextInt rng (count coll))))
(defn- uniform [^Random rng lo hi] (+ (double lo) (* (- (double hi) (double lo)) (.nextDouble rng))))

(def ^:private offsets [0.0 0.0 0.0 1e-12 -1e-12 5e-13 -5e-13 2e-12 -2e-12 1e-9 -1e-9 1e-6 -1e-6 2e-6 -2e-6])

(defn- snapped
  "A coordinate near one of vs: exactly, or off by an offset that sits on
   one side of eps, min-blocked or min-allowed."
  [rng vs]
  (let [v (double (pick rng vs))]
    (+ v (double (pick rng offsets)))))

(defn- coordinate [rng vs]
  (cond (chance rng 0.35) (snapped rng vs)
        (chance rng 0.04) (pick rng [0.0 -0.0 1.0 -1.0])
        :else (uniform rng -1.3 1.3)))

(defn- rect [rng vs]
  (let [c #(if (chance rng 0.3) (snapped rng vs) (uniform rng -1.2 1.2))
        x0 (c) y0 (c)
        x1 (if (chance rng 0.06) x0 (c))
        y1 (if (chance rng 0.06) y0 (c))]
    [x0 y0 x1 y1]))

(defn- limit [rng]
  (loop []
    (let [r (case (int (.nextInt rng 10))
              0 (let [x (uniform rng -0.9 0.9) y (uniform rng -0.9 0.9) s (uniform rng 1e-3 0.05)] [x y (+ x s) (+ y s)])
              1 [-1.0 (uniform rng -1 0) 1.0 (uniform rng 0 1)]
              2 [(uniform rng -1 0) -1.0 (uniform rng 0 1) 1.0]
              3 (pick rng [[0.0 -1.0 1.0 1.0] [-1.0 0.0 1.0 1.0] [-1.0 -1.0 0.0 1.0] [-0.5 -0.5 0.0 0.0]])
              (let [[a b c d] (rect rng [-1.0 1.0 0.0])] [(min a c) (min b d) (max a c) (max b d)]))
          [x0 y0 x1 y1] (mapv #(Math/max -1.0 (Math/min 1.0 (double %))) r)]
      (if (and (> x1 x0) (> y1 y0)) r (recur)))))

(defn- blocked-count [rng]
  (let [u (.nextDouble rng)]
    (cond (< u 0.35) 0 (< u 0.65) 1 (< u 0.80) 2 (< u 0.88) 3 :else (+ 4 (.nextInt rng 6)))))

(defn- raw
  "A rectangle as a user might store it: corners swapped, longs or ratios."
  [rng r]
  (let [r (if (chance rng 0.2) (let [[a b c d] r] [c d a b]) r)]
    (if (chance rng 0.1)
      (mapv (fn [v] (let [d (double v)] (cond (== d 1.0) 1 (== d -1.0) -1 (== d 0.5) 1/2 (== d 0.0) 0 :else v))) r)
      r)))

(defn- zone [rng]
  (cond
    (chance rng 0.05) (pick rng [nil {} {:limit [-1 -1 1 1]} {:limit [-1.0 -1.0 1.0 1.0] :blocked []} {:blocked []}])
    (chance rng 0.01) (pick rng [{:limit [0 0]} {:limit [0.5 -1 0.5 1]} {:blocked [[0 0 1]]} {:limit [-1 -1 1 ##NaN]} "x" {:blocked {:a 1}}])
    :else
    (let [l (limit rng)
          vs (into [-1.0 1.0 0.0] l)
          bs (loop [bs [] k (blocked-count rng)]
               (if (zero? k)
                 bs
                 (let [vs (into vs (apply concat bs))
                       b (case (int (.nextInt rng 12))
                           0 l
                           1 (let [[x0 y0 x1 y1] (pick rng (conj bs l))] [x0 y0 (+ x0 (* 0.5 (- x1 x0))) y1])
                           2 (let [[_ y0 x1 y1] l] [x1 y0 (+ x1 0.2) y1])
                           (rect rng vs))]
                   (recur (conj bs b) (dec k)))))]
      (cond-> {:limit (raw rng l)}
        (or (seq bs) (chance rng 0.5)) (assoc :blocked (mapv #(raw rng %) bs))))))

(defn- zone-values [s]
  (try (let [{:keys [limit blocked]} (old/normalize s)] (into (into [-1.0 1.0 0.0] limit) (apply concat blocked)))
       (catch Exception _ [-1.0 0.0 1.0])))

(defn- colour [rng]
  (case (int (.nextInt rng 10))
    0 [1.0 1.0 1.0]
    1 [0.0 0.0 (uniform rng 0.1 1)]
    2 [5e-7 0.0 0.0]
    [(.nextDouble rng) (.nextDouble rng) (.nextDouble rng)]))

(defn- odd-point [rng x y]
  (case (int (.nextInt rng 14))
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
    13 {:x x}))

(defn- frame-point [rng vs prev]
  (let [[px py] (if (vector? prev) prev [0.0 0.0])
        px (if (number? px) (double px) 0.0) py (if (number? py) (double py) 0.0)
        u (.nextDouble rng)
        [x y] (cond (< u 0.02) [(pick rng [0.0 1e-12 -1e-12 2e-12]) py]
                    (< u 0.04) [px py]
                    (< u 0.06) [(+ px 4e-13) (- py 3e-13)]
                    (< u 0.07) [(+ px 1.5e-12) py]
                    (< u 0.11) [px (coordinate rng vs)]
                    (< u 0.15) [(coordinate rng vs) py]
                    :else [(coordinate rng vs) (coordinate rng vs)])]
    (cond
      (chance rng 0.05) (odd-point rng x y)
      (chance rng 0.32) [x y 0.0 0.0 0.0]
      :else (into [x y] (colour rng)))))

(defn- frame [rng s]
  (let [vs (zone-values s)
        n (let [u (.nextDouble rng)]
            (cond (< u 0.03) 0 (< u 0.08) 1 (< u 0.95) (+ 2 (.nextInt rng 39)) :else (+ 100 (.nextInt rng 300))))
        inside? (and (map? s) (empty? (:blocked s)) (chance rng 0.15)
                     (try (old/normalize s) true (catch Exception _ false)))
        pts (if inside?
              (let [[x0 y0 x1 y1] (:limit (old/normalize s))
                    c (fn [a b] (if (chance rng 0.2) (pick rng [a b]) (uniform rng a b)))]
                (vec (repeatedly n #(into [(c x0 x1) (c y0 y1)] (if (chance rng 0.3) [0.0 0.0 0.0] (colour rng))))))
              (loop [pts [] prev nil k n]
                (if (zero? k) pts (let [pt (frame-point rng vs prev)] (recur (conj pts pt) (if (vector? pt) pt prev) (dec k))))))]
    (case (int (.nextInt rng 50))
      0 nil
      1 (seq pts)
      2 (apply list pts)
      pts)))


;; Strict comparison

(defn- same-elem? [a b]
  (if (number? a) (and (number? b) (.equals ^Object a b)) (= a b)))

(defn- same-point? [a b]
  (and (= (class a) (class b)) (= (count a) (count b)) (= (meta a) (meta b))
       (every? true? (map same-elem? a b))))

(defn- sources
  "For each output point, the index of the input point it is (identical?),
   or -1 for a new point."
  [frame out]
  (let [m (IdentityHashMap.)]
    (doseq [[i p] (map-indexed vector frame)] (when (and p (not (.containsKey m p))) (.put m p i)))
    (mapv #(if (.containsKey m %) (.get m %) -1) out)))

(defn- outcome [f]
  (try {:value (f)} (catch Throwable e {:thrown (class e) :unreadable (some-> (ex-data e) ::old/unreadable)})))

(defn- same-frame-outcome? [frame o n]
  (if (or (:thrown o) (:thrown n))
    (= (dissoc o :value) (dissoc n :value))
    (let [a (:value o) b (:value n)]
      (and (= (identical? a frame) (identical? b frame))
           (= (nil? a) (nil? b)) (= (class a) (class b)) (= (meta a) (meta b))
           (= (count a) (count b))
           (every? true? (map same-point? a b))
           (= (sources frame a) (sources frame b))))))

(defn- same-intervals? [o n]
  (if (or (:thrown o) (:thrown n))
    (= (:thrown o) (:thrown n))
    (let [a (:value o) b (:value n)]
      (and (= (class a) (class b)) (= (count a) (count b))
           (every? true? (map (fn [x y] (and (= (class x) (class y)) (every? true? (map same-elem? x y)))) a b))))))


;; Paths reached, counted on the old code

(def ^:private reached (atom {}))
(defn- hit! [k] (swap! reached update k (fnil inc 0)))

(defn- note-move!
  "Count the paths intervals takes for p→q in zone s (normalized)."
  [{:keys [limit blocked]} p q]
  (let [px (double (p t/X)) py (double (p t/Y))
        dx (- (double (q t/X)) px) dy (- (double (q t/Y)) py)]
    (if (and (< (Math/abs dx) 1e-12) (< (Math/abs dy) 1e-12))
      (hit! (if (old/inside? {:limit limit :blocked blocked} (q t/X) (q t/Y)) :dwell-allowed :dwell-not))
      (let [slack? (fn [[x0 y0 x1 y1]]
                     (some (fn [[pp qq]] (and (zero? (double pp)) (< (double qq) 0.0) (>= (double qq) -1e-12)))
                           [[(- dx) (- px x0)] [dx (- x1 px)] [(- dy) (- py y0)] [dy (- y1 py)]]))]
        (when (some slack? (cons limit blocked)) (hit! :parallel-within-eps))
        (if-let [[t0 t1] (old-clip limit px py dx dy)]
          (do (when (== (double t0) (double t1)) (hit! :limit-touch))
              (hit! (if (and (== 0.0 (double t0)) (== 1.0 (double t1))) :limit-whole :limit-cut))
              (let [parts (reduce (fn [parts b]
                                    (if-let [[b0 b1] (old-clip b px py dx dy)]
                                      (if (< (- (double b1) (double b0)) 1e-9)
                                        (do (hit! :blocked-ignored) parts)
                                        (do (when (some (fn [[a b]] (and (< (double a) (double b0)) (< (double b1) (double b)))) parts)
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

(defn- note-frame! [s frame out]
  (cond
    (identical? out frame) (hit! (if (old/identity? s) :identity-default :identity-inside))
    (seq (:blocked (old/normalize s))) (hit! :with-blocked)
    :else (hit! :limit-only-clipped))
  (when (some nil? frame) (hit! :nil-point))
  (when (some #(and (some? %) (not (and (vector? %) (<= 5 (count %)) (every? number? (take 5 %))
                                         (every? (fn [v] (Double/isFinite (double v))) (take 5 %)))))
              frame)
    (hit! :unfinite-or-odd-point))
  (let [s (old/normalize s)]
    (when (seq (:blocked s))
      (doseq [[a b] (partition 2 1 out) :when (and (t/blanked? b) (t/blanked? a))]
        (when-not (= [[0.0 1.0]] (old/intervals s a b)) (hit! :dark-move-not-allowed))))
    (when (not (identical? out frame))
      (loop [pts (seq frame) p nil]
        (when-let [q (first pts)]
          (if (and (vector? q) (<= 5 (count q)) (every? number? (take 5 q)) (every? #(Double/isFinite (double %)) (take 5 q)))
            (do (when-not (t/blanked? q) (note-move! s (or p q) q)) (recur (next pts) q))
            (recur (next pts) p)))))))


;; The pin

(defn run-pin
  "Compare old and impl (a map of :apply-safety :intervals :inside?) on
   cases zones and frames from seed: the failures, the first few kept."
  [impl seed cases count?]
  (let [rng (Random. (long seed))
        failures (atom [])
        fail! (fn [what data] (swap! failures conj [what data]))]
    (dotimes [i cases]
      (let [s (zone rng)
            f (frame rng s)
            o (outcome #(old/apply-safety s f))
            n (outcome #((:apply-safety impl) s f))]
        (when-not (same-frame-outcome? f o n) (fail! :apply-safety {:case i :zone s :frame f :old o :new n}))
        (when (and count? (:value o)) (try (note-frame! s f (:value o)) (catch Exception _ (hit! :unreadable))))
        (when (and count? (:thrown o)) (hit! :unreadable))
        ;; intervals and inside? straight, on the zone as given when it is
        ;; well formed, else normalized
        (let [zs (try (old/normalize s) (catch Exception _ nil))
              z (when zs (if (and (map? s) (chance rng 0.5)) s zs))
              vs (zone-values s)]
          (when z
            (dotimes [_ 5]
              (let [p (frame-point rng vs nil)
                    q (if (chance rng 0.3) (frame-point rng vs p) (frame-point rng vs nil))
                    o (outcome #(old/intervals z p q))
                    n (outcome #((:intervals impl) z p q))]
                (when-not (same-intervals? o n) (fail! :intervals {:case i :zone z :p p :q q :old o :new n}))
                (let [x (if (chance rng 0.05) (pick rng [##NaN ##Inf ##-Inf -0.0]) (coordinate rng vs))
                      y (coordinate rng vs)
                      o (outcome #(old/inside? z x y))
                      n (outcome #((:inside? impl) z x y))]
                  (when-not (= o n) (fail! :inside? {:case i :zone z :x x :y y :old o :new n})))))))))
    @failures))

(def ^:private new-impl {:apply-safety scratch.safety-new/apply-safety
                         :intervals scratch.safety-new/intervals
                         :inside? scratch.safety-new/inside?})

(def ^:private source (slurp "scratch/safety_new.clj"))

(defn- mutant
  "The rewrite with each [from to] of pairs replaced (each must occur),
   loaded as a namespace of its own: its impl map."
  [n pairs]
  (let [ns-name (str "scratch.safety-mutant-" n)
        src (reduce (fn [src [from to]]
                      (when-not (str/includes? src from) (throw (ex-info (str "no " from) {})))
                      (str/replace src from to))
                    (str/replace source "(ns scratch.safety-new" (str "(ns " ns-name))
                    pairs)]
    (load-string src)
    (let [v #(deref (resolve (symbol ns-name %)))]
      {:apply-safety (v "apply-safety") :intervals (v "intervals") :inside? (v "inside?")})))

(def ^:private mutations
  [["t0 by a hand-written max" ["(Math/max t0 (/ q p))" "(let [v (/ q p)] (if (> t0 v) t0 v))"]]
   ["no eps slack on a parallel edge" ["(< q (- eps))" "(< q 0.0)"]]
   ["a part touching a blocked area is cut" ["(or (<= b b0) (>= a b1))" "(or (< b b0) (>= a b1))"]]
   ["no min-blocked" ["(not (< (- (aget w 5) (aget w 4)) min-blocked))" "true"]]
   ["no min-allowed" ["(>= (- b a) min-allowed)" "(> (- b a) 0.0)"]]
   ["the limit's left edge outside" ["(and (<= (aget z r) x)" "(and (< (aget z r) x)"]]
   ["a dark point outside not moved in" ["(if (in-rect? z 0 qx qy) q (dark-at z qx qy))" "q"]]
   ["a new point for q at t = 1" ["(if (== 1.0 b)" "(if false"]]
   ["a nil point skipped, not the frame's end" ["(when (.hasNext it) (.next it))" "(when (.hasNext it) (or (.next it) [##NaN 0.0 0.0 0.0 0.0]))"]]
   ["every dark move allowed" ["(full? w (parts! z w a b))" "true"]]
   ["a dwell checked at p" ["(if (z-inside? z qx qy)" "(if (z-inside? z px py)"]]
   ["the inside check skips finite-point?" ["(and (finite-point? pt) (in-rect? z 0" "(and (vector? pt) (in-rect? z 0"]]
   ["NaN p not narrowing t1" [":else (recur (inc e) t0 (Math/min t1 (/ q p)))" "(pos? p) (recur (inc e) t0 (Math/min t1 (/ q p))) :else (recur (inc e) t0 t1)"]]
   ["t1 by a hand-written min" ["(Math/min t1 (/ q p))" "(let [v (/ q p)] (if (< t1 v) t1 v))"]]
   ["dwell eps <=" ["(and (< (Math/abs dx) eps) (< (Math/abs dy) eps))" "(and (<= (Math/abs dx) eps) (<= (Math/abs dy) eps))"]]
   ["(free) the edges in the other order" ["(loop [e 0 t0 0.0 t1 1.0]" "(loop [e 3 t0 0.0 t1 1.0]"] ["(if (== e 4)" "(if (== e -1)"] ["(recur (inc e)" "(recur (dec e)"]]])

(declare main-one)

(defn- sweep [n cases]
  (let [t0 (System/nanoTime)
        bad (atom 0)]
    (doseq [seed (range 1 (inc n))]
      (let [fs (run-pin new-impl seed cases false)
            fs3 (run-pin (assoc new-impl :apply-safety scratch.safety-new/apply-safety-3) seed cases false)]
        (when (or (seq fs) (seq fs3))
          (swap! bad inc)
          (println "seed" seed (count fs) (count fs3) (pr-str (first (concat fs fs3)))))))
    (println (format "sweep: seeds 1-%d, %d cases each: %d seeds failed, %.0f s" n cases @bad (/ (- (System/nanoTime) t0) 1e9)))))

(defn -main []
  (if-let [n (System/getProperty "pin.seeds")]
    (sweep (Long/parseLong n) (Long/parseLong (System/getProperty "pin.cases" "2000")))
    (main-one)))

(defn main-one []
  (let [seed (Long/parseLong (System/getProperty "pin.seed" "20261205"))
        cases (Long/parseLong (System/getProperty "pin.cases" "20000"))
        t0 (System/nanoTime)
        fs (run-pin new-impl seed cases true)
        fs3 (run-pin (assoc new-impl :apply-safety scratch.safety-new/apply-safety-3) seed cases false)]
    (println (format "seed %d, %d cases (+5 intervals and inside? each): %d failures (steps 1-2), %d (step 3), %.1f s"
                     seed cases (count fs) (count fs3) (/ (- (System/nanoTime) t0) 1e9)))
    (doseq [f (take 3 (concat fs fs3))] (println "  FAIL" (pr-str f)))
    (println "paths reached:" (pr-str (into (sorted-map) @reached)))
    (when (= "true" (System/getProperty "pin.mutants" "true"))
      (doseq [[i [label & pairs]] (map-indexed vector mutations)]
        (let [fs (run-pin (mutant i pairs) seed (quot cases 2) false)
              by (frequencies (map first fs))]
          (println (format "mutant %2d %-42s %s" i label (if (seq fs) (str "caught: " (pr-str by)) "NOT caught"))))))))

(-main)
(flush)
(shutdown-agents)
(System/exit 0)
