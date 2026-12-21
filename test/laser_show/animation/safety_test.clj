(ns laser-show.animation.safety-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.types :as t]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.test-support.walk :as walk]))

(defn- d [x y] [x y 0.0 0.0 0.0])
(defn- w [x y] [x y 1.0 1.0 1.0])

(def ^:private zone
  {:limit [-0.9 -0.8 0.9 0.95] :blocked [[-0.2 -1.0 0.2 -0.4]]})

(defn- safe [s points] (frame/->vectors (safety/apply-safety s (frame/from-vectors points))))

(deftest normalize-test
  (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (safety/normalize nil)))
  (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked []} (safety/normalize {})))
  (testing "corners are ordered, numbers become doubles, rectangles are clamped to -1..1"
    (is (= {:limit [-0.5 -0.25 0.5 1.0] :blocked [[-1.0 0.0 0.0 0.5]]}
           (safety/normalize {:limit [0.5 1.5 -0.5 -0.25] :blocked [[0 1/2 -2 0]]})))))

(deftest default-zone-is-not-rebuilt-in-apply-safety-test
  (testing "the default zone normalizes to itself"
    (is (identical? safety/default-safety (safety/normalize safety/default-safety)))
    (is (identical? safety/default-safety (safety/normalize nil))))
  (testing "a frame through the zone guard-safety normalized from nil reads no rectangle"
    (let [rects (atom 0)
          rect @#'safety/rect
          frame (frame/from-vectors [(d 0.0 0.0) (w 0.5 0.5)])]
      (with-redefs-fn {#'safety/rect (fn [r what] (swap! rects inc) (rect r what))}
        (fn []
          (is (identical? frame (safety/apply-safety (safety/normalize nil) frame)))
          (is (zero? @rects))
          (is (= safety/default-safety (safety/normalize {:limit [-1 -1 1 1]})) "a map equal to the default is still read")
          (is (= 1 @rects))))))
  (testing "an unreadable zone still throws"
    (is (thrown? clojure.lang.ExceptionInfo (safety/normalize {:limit [0.0 0.0]})))
    (is (thrown? clojure.lang.ExceptionInfo (safety/normalize (assoc safety/default-safety :foo 1))))))

(deftest normalize-never-widens-test
  (let [s {:limit [-0.01 -0.01 0.01 0.01]
           :blocked (vec (for [i (range 9)] [(* i 0.001) 0.0 (+ (* i 0.001) 0.0001) 0.0001]))}]
    (is (= [-0.01 -0.01 0.01 0.01] (:limit (safety/normalize s))) "a tiny limit is kept")
    (is (= 9 (count (:blocked (safety/normalize s)))) "a ninth and a tiny blocked area are kept")))

(deftest malformed-zone-throws-test
  (doseq [bad [{:limit [-1 -1 1]}
               {:limit [-1 -1 1 "1"]}
               {:limit [-1 -1 1 ##NaN]}
               {:limit [0.5 -1 0.5 1]}
               {:limit [-1 0.2 1 0.2]}
               {:blocked [[0 0 1]]}
               {:blocked {:a 1}}
               {:blocked [[0 0 ##Inf 1]]}
               [:not-a-map]]]
    (is (thrown? clojure.lang.ExceptionInfo (safety/normalize bad)) (pr-str bad))))

(deftest unknown-zone-key-throws-test
  (testing "a zone with only :limit and :blocked reads as before"
    (is (= {:limit [-0.5 -0.5 0.5 0.5] :blocked []} (safety/normalize {:limit [-0.5 -0.5 0.5 0.5]})))
    (is (= {:limit [-1.0 -1.0 1.0 1.0] :blocked [[0.0 0.0 1.0 1.0]]} (safety/normalize {:blocked [[0 0 1 1]]}))))
  (testing "a key this version doesn't know: unreadable, named, so the laser goes dark"
    (doseq [[zone message] [[{:blocked-areas [[0 0 1 1]]}
                             "A safety zone has keys this version doesn't know: :blocked-areas"]
                            [{:limit [-1 -1 1 1] :blocked [] :mask :audience}
                             "A safety zone has keys this version doesn't know: :mask"]
                            [{:limit [-1 -1 1 1] :zz 1 :aa 2}
                             "A safety zone has keys this version doesn't know: :aa, :zz"]
                            [{"limit" [-1 -1 1 1]}
                             "A safety zone has keys this version doesn't know: \"limit\""]]]
      (let [e (try (safety/normalize zone) nil (catch clojure.lang.ExceptionInfo e e))]
        (is (= message (ex-message e)) (pr-str zone))
        (is (true? (::safety/unreadable (ex-data e))) "unreadable, as a malformed zone is")))))

(deftest intervals-test
  (let [limit-only {:limit [-0.5 -0.5 0.5 0.5] :blocked []}
        near (fn [expected actual]
               (and (= (count expected) (count actual))
                    (every? true? (map (fn [[a b] [c e]] (and (< (Math/abs (- a c)) 1e-9) (< (Math/abs (- b e)) 1e-9)))
                                       expected actual))))]
    (testing "inside the limit: all of it"
      (is (= [[0.0 1.0]] (safety/intervals limit-only (w -0.2 0.0) (w 0.2 0.0)))))
    (testing "through the limit: the middle"
      (is (near [[0.25 0.75]] (safety/intervals limit-only (w -1.0 0.0) (w 1.0 0.0)))))
    (testing "outside the limit: nothing"
      (is (= [] (safety/intervals limit-only (w 0.6 0.6) (w 0.9 0.9)))))
    (testing "one blocked area cuts a gap"
      (is (near [[0.0 0.3] [0.7 1.0]] (safety/intervals zone (w -0.5 -0.7) (w 0.5 -0.7)))))
    (testing "two blocked areas cut two gaps"
      (is (near [[0.0 0.2] [0.4 0.6] [0.8 1.0]]
                (safety/intervals {:limit [-1 -1 1 1] :blocked [[-0.6 -0.1 -0.2 0.1] [0.2 -0.1 0.6 0.1]]}
                                  (w -1.0 0.0) (w 1.0 0.0)))))
    (testing "along a blocked area's edge: blocked (edges count as blocked)"
      (is (= [] (safety/intervals zone (w -0.1 -0.4) (w 0.1 -0.4)))))
    (testing "along the limit's edge: allowed (edges count as inside)"
      (is (= [[0.0 1.0]] (safety/intervals limit-only (w -0.5 0.5) (w 0.5 0.5)))))
    (testing "a touch at a blocked corner doesn't cut the line"
      (is (near [[0.0 1.0]] (safety/intervals {:limit [-1 -1 1 1] :blocked [[0.0 0.0 0.5 0.5]]}
                                              (w -0.5 0.5) (w 0.5 -0.5)))))
    (testing "a zero-length segment: all of it where it's allowed, nothing where it isn't"
      (is (= [[0.0 1.0]] (safety/intervals zone (w 0.5 0.5) (w 0.5 0.5))))
      (is (= [] (safety/intervals zone (w 0.0 -0.6) (w 0.0 -0.6))))
      (is (= [] (safety/intervals zone (w 0.95 0.0) (w 0.95 0.0)))))))

(deftest apply-safety-example-test
  (is (= [(d -0.5 -0.7) (d -0.5 -0.7)
          (w -0.2 -0.7) (d -0.2 -0.7)
          (d 0.2 -0.7) (d 0.2 -0.7)
          (w 0.5 -0.7) (d 0.5 -0.7)]
         (mapv (fn [pt] (mapv #(/ (Math/round (* % 1e9)) 1e9) pt))
               (safe zone [(d -0.5 -0.7) (w 0.5 -0.7)])))))

(deftest identity-returns-the-same-frame-test
  (let [frame (frame/from-vectors [(d 0.0 0.0) (w 0.95 0.95) (w -0.95 -0.95) [2.0 0.0 1.0 1.0 1.0]])]
    (is (identical? frame (safety/apply-safety nil frame)))
    (is (identical? frame (safety/apply-safety {:limit [-1 -1 1 1] :blocked []} frame))))
  (testing "a frame wholly inside a zone with only a limit comes back as it is"
    (let [frame (frame/from-vectors [(d -0.4 -0.4) (w 0.4 -0.4) (w 0.4 0.4) (w -0.4 0.4)])]
      (is (identical? frame (safety/apply-safety {:limit [-0.5 -0.5 0.5 0.5]} frame))))))

(deftest non-finite-points-are-dropped-before-clipping-test
  (let [out (safe {:limit [-0.5 -0.5 0.5 0.5]}
                  [(d 0.0 0.0) [##NaN 0.0 1.0 1.0 1.0] (w 0.2 0.0) [0.3 ##Inf 1.0 1.0 1.0] (w 0.3 0.0)])]
    (is (= [(d 0.0 0.0) (w 0.2 0.0) (w 0.3 0.0)] out))))

(defn- random-rect [^java.util.Random rng]
  (let [v #(- (* 2.0 (.nextDouble rng)) 1.0)
        x0 (v) x1 (v) y0 (v) y1 (v)]
    [(min x0 x1) (min y0 y1) (max x0 x1) (max y0 y1)]))

(defn- random-zone [^java.util.Random rng]
  (let [limit (loop [r (random-rect rng)]
                (let [[x0 y0 x1 y1] r]
                  (if (and (> (- x1 x0) 0.1) (> (- y1 y0) 0.1)) r (recur (random-rect rng)))))]
    {:limit limit
     :blocked (vec (repeatedly (.nextInt rng 4) #(random-rect rng)))}))

(defn- random-frame [^java.util.Random rng]
  (vec (for [_ (range (inc (.nextInt rng 12)))]
         (let [x (- (* 2.4 (.nextDouble rng)) 1.2)
               y (- (* 2.4 (.nextDouble rng)) 1.2)]
           (if (< (.nextDouble rng) 0.35)
             (d x y)
             [x y (.nextDouble rng) 1.0 (.nextDouble rng)])))))

(def ^:private tol 1e-9)

(defn- in-limit? [{[x0 y0 x1 y1] :limit} [x y]]
  (and (<= (- x0 tol) x (+ x1 tol)) (<= (- y0 tol) y (+ y1 tol))))

(defn- in-interior? [[x0 y0 x1 y1] [x y]]
  (and (< (+ x0 tol) x (- x1 tol)) (< (+ y0 tol) y (- y1 tol))))

(defn- samples
  [[ax ay] [bx by]]
  (for [i (range 33)]
    (let [f (/ i 32.0)]
      [(+ ax (* f (- bx ax))) (+ ay (* f (- by ay)))])))

(defn- lit-moves
  [out colour-of]
  (for [k (range 1 (count out))
        :let [c (colour-of k)]
        :when (and c (not (t/blanked? (into [0.0 0.0] c))))]
    [(out (dec k)) (out k)]))

(defn- colour [out k]
  (when (< -1 k (count out)) (subvec (out k) 2 5)))

(def ^:private d-safety-seeds
  (walk/seeds "SAFETY_FUZZ" [20261119]))

(defn- d-fails?
  [f]
  (let [failed? (volatile! false)
        report clojure.test/report]
    (binding [clojure.test/report (fn [m]
                                    (when (#{:fail :error} (:type m)) (vreset! failed? true))
                                    (report m))]
      (f))
    @failed?))

(defn- d-first-failure
  [check zone frame]
  (let [failure (volatile! nil)]
    (binding [clojure.test/report (fn [m]
                                    (when (and (#{:fail :error} (:type m)) (nil? @failure))
                                      (vreset! failure m)))]
      (try
        (check zone frame (safe zone frame))
        (catch Throwable e
          (vreset! failure {:type :error :expected nil :actual e}))))
    @failure))

(defn- d-case-steps
  [zone frame]
  (into (mapv #(vector :blocked %) (:blocked zone)) (map #(vector :point %)) frame))

(defn- d-case
  [limit steps]
  [(safety/normalize {:limit limit :blocked (into [] (keep (fn [[kind v]] (when (= :blocked kind) v))) steps)})
   (into [] (keep (fn [[kind v]] (when (= :point kind) v))) steps)])

(defn- d-print-shrunk!
  [check seed i zone frame]
  (let [first-failure (d-first-failure check zone frame)
        replay (fn [steps] (let [[z f] (d-case (:limit zone) steps)] (d-first-failure check z f)))
        {:keys [steps failure]} (walk/shrink (d-case-steps zone frame) replay
                                             {:same? #(= (:expected %1) (:expected %2))})
        [z f] (d-case (:limit zone) steps)]
    (println (str "SAFETY FUZZ FAILURE, seed " seed " (SAFETY_FUZZ_SEED=" seed "), case " i " of 2000: "
                  (pr-str (:expected first-failure))
                  "\nShrunk to " (count (:blocked z)) " blocked areas and " (count f) " points"
                  (if failure
                    (str ", failing with: " (pr-str (:expected failure)))
                    ", which didn't fail again when replayed")
                  ":\n" (pr-str {:zone z :frame f})))))

(defn- check-zones!
  [check]
  (doseq [seed d-safety-seeds]
    (let [rng (java.util.Random. (long seed))
          shrunk? (volatile! false)]
      (dotimes [i 2000]
        (let [s (safety/normalize (random-zone rng))
              frame (random-frame rng)]
          (when (and (d-fails? #(check s frame (safe s frame)))
                     (not @shrunk?))
            (vreset! shrunk? true)
            (d-print-shrunk! check seed i s frame)))))))

(deftest nothing-lit-outside-test
  (check-zones!
   (fn [s frame out]
     (doseq [[a b] (lit-moves out #(colour out %))
             p (samples a b)]
       (is (in-limit? s p) (pr-str {:zone s :frame frame :move [a b]}))
       (is (not-any? #(in-interior? % p) (:blocked s)) (pr-str {:zone s :frame frame :move [a b]}))))))

(deftest nothing-aimed-outside-test
  (check-zones!
   (fn [s frame out]
     (is (every? #(in-limit? s %) out) (pr-str {:zone s :frame frame :out out})))))

(defn- on-segment? [[px py] [qx qy] [x y]]
  (let [dx (- qx px) dy (- qy py)
        len2 (+ (* dx dx) (* dy dy))]
    (if (< len2 1e-18)
      (and (< (Math/abs (- x qx)) 1e-6) (< (Math/abs (- y qy)) 1e-6))
      (let [t (/ (+ (* (- x px) dx) (* (- y py) dy)) len2)
            cx (+ px (* t dx)) cy (+ py (* t dy))]
        (and (<= -1e-6 t (+ 1 1e-6))
             (< (Math/abs (- x cx)) 1e-6) (< (Math/abs (- y cy)) 1e-6))))))

(deftest nothing-new-lit-test
  (check-zones!
   (fn [s frame out]
     (doseq [pt out :when (not (t/blanked? pt))]
       (is (some (fn [i]
                   (let [q (frame i)
                         p (if (pos? i) (frame (dec i)) q)]
                     (and (= (subvec q 2 5) (subvec pt 2 5))
                          (on-segment? p q pt))))
                 (range (count frame)))
           (pr-str {:zone s :frame frame :point pt}))))))

(deftest colour-shift-stays-out-test
  (check-zones!
   (fn [s frame out]
     (when (seq (:blocked s))
       (doseq [shift (range (- safety/edge-dwell) (inc safety/edge-dwell))
               [a b] (lit-moves out #(colour out (+ % shift)))
               p (samples a b)]
         (is (not-any? #(in-interior? % p) (:blocked s))
             (pr-str {:shift shift :zone s :frame frame :move [a b]})))))))

(deftest jump-across-a-blocked-area-is-held-at-both-ends-test
  (let [s {:limit [-1 -1 1 1] :blocked [[-0.1 -1.0 0.1 1.0]]}
        out (safe s [(d -0.6 0.0) (w -0.4 0.0) (d 0.4 0.0) (w 0.6 0.0)])]
    (is (= [(d -0.6 0.0) (d -0.6 0.0)
            (w -0.4 0.0) (d -0.4 0.0)
            (d 0.4 0.0) (d 0.4 0.0)
            (w 0.6 0.0) (d 0.6 0.0)]
           out)
        "the beam turns off where it stands, crosses dark, and stops before it turns on")))

(deftest frame-starts-and-ends-dark-with-blocked-areas-test
  (let [s {:limit [-1 -1 1 1] :blocked [[0.8 0.8 0.9 0.9]]}
        out (safe s [(w -0.5 0.0) (w 0.0 0.0) (w 0.5 0.0)])]
    (is (= [(d -0.5 0.0) (d -0.5 0.0) (w -0.5 0.0) (w 0.0 0.0) (w 0.5 0.0) (d 0.5 0.0)] out)))
  (testing "with only a limit nothing is added"
    (is (= [(w -0.5 0.0) (w 0.5 0.0)]
           (safe {:limit [-0.9 -0.9 0.9 0.9]} [(w -0.5 0.0) (w 0.5 0.0)])))))

(deftest sanitize-changes-nothing-but-a-dark-start-test
  (check-zones!
   (fn [s frame out]
     (let [sanitized (frame/->vectors (frame-rules/sanitize-frame (frame/from-vectors out)))]
       (is (or (= out sanitized)
               (and (seq out) (= (into [(d ((first out) 0) ((first out) 1))] out) sanitized))
               (and (= 1 (count out)) (= [(first out) (first out)] sanitized)))
           (pr-str {:zone s :frame frame :out out}))))))

(deftest widens-test
  (doseq [[old new expected]
          [[{:limit [-0.9 -0.9 0.9 0.9]} {:limit [-1 -0.9 0.9 0.9]} true]
           [{:limit [-0.9 -0.9 0.9 0.9]} {:limit [-0.8 -0.9 0.9 0.9]} false]
           [{:limit [-0.9 -0.9 0.9 0.9] :blocked [[-1.0 -1.0 -0.5 -0.5]]}
            {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.9 -0.9 -0.5 -0.5]]} false]
           [{:blocked [[0 0 0.5 0.5]]} {:blocked []} true]
           [{:blocked []} {:blocked [[0 0 0.5 0.5]]} false]
           [{:blocked [[0 0 0.5 0.5]]} {:blocked [[0 0 0.4 0.5]]} true]
           [{:blocked [[0 0 0.5 0.5]]} {:blocked [[-0.1 -0.1 0.6 0.6]]} false]
           [{:blocked [[0 0 0.5 0.5]]} {:blocked [[0 0 0.25 0.5] [0.25 0 0.5 0.5]]} true]
           [{:limit [-1 -1 1 1] :blocked [[0.5 -1 1 1]]} {:limit [-1 -1 0.4 1]} false]
           [{:limit [0.5 0.5 0.6 0.6]} {:limit "unreadable"} false]
           [{:limit "unreadable"} {:limit [0.5 0.5 0.6 0.6]} true]]]
    (is (= expected (safety/widens? old new)) (pr-str [old new]))))

(deftest widens-is-sound-test
  (let [rng (java.util.Random. 1119)
        allowed? (fn [s [x y]] (safety/inside? s x y))]
    (dotimes [_ 1500]
      (let [old (random-zone rng)
            new (if (.nextBoolean rng)
                  (random-zone rng)
                  (update old :limit (fn [[x0 y0 x1 y1]] [(+ x0 0.05) y0 x1 (- y1 0.05)])))]
        (when-not (safety/widens? old new)
          (dotimes [_ 40]
            (let [p [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0)]]
              (is (or (not (allowed? new p)) (allowed? old p))
                  (pr-str {:old old :new new :point p})))))))))

(deftest mirror-x-test
  (is (= {:limit [-0.8 -0.9 0.7 0.95] :blocked [[0.5 -1.0 0.9 -0.4]]}
         (safety/mirror-x {:limit [-0.7 -0.9 0.8 0.95] :blocked [[-0.9 -1.0 -0.5 -0.4]]}))))

(defn- safety-lane-outcome [f]
  (try (f) (catch Exception e (class e))))

(deftest a-zones-limit-reads-the-same-for-bad-values-test
  (let [move (fn [s] (safety-lane-outcome #(safety/intervals s (w -0.5 0.5) (w 0.5 0.5))))
        point (fn [s] (safety-lane-outcome #(safety/inside? s -0.5 0.5)))
        whole? (fn [s] (safety-lane-outcome #(safety/identity? s)))]
    (testing "no limit, or a nil one, is the whole range"
      (doseq [s [{} {:limit nil} {:blocked []} {:limit nil :blocked [[-0.2 -0.2 0.2 0.2]]}]]
        (is (= [[0.0 1.0]] (move s)) (pr-str s))
        (is (true? (point s)) (pr-str s))
        (is (= [[0.0 1.0]] (safety-lane-outcome #(safety/intervals s (w -1.0 0.99) (w 1.0 0.99)))) (pr-str s))
        (is (true? (safety-lane-outcome #(safety/inside? s 1.0 -1.0))) (pr-str s))))
    (testing "a limit with a NaN allows nothing"
      (is (= [] (move {:limit [##NaN -1.0 1.0 1.0]})))
      (is (false? (point {:limit [##NaN -1.0 1.0 1.0]}))))
    (testing "an infinite edge is read as it is"
      (is (= [[0.0 1.0]] (move {:limit [##-Inf -1.0 1.0 ##Inf]})))
      (is (true? (point {:limit [##-Inf -1.0 1.0 ##Inf]})))
      (is (= [] (move {:limit [##Inf -1.0 1.0 1.0]})))
      (is (false? (point {:limit [##Inf -1.0 1.0 1.0]}))))
    (testing "text or a nil corner throws"
      (doseq [s [{:limit ["-1" -1.0 1.0 1.0]} {:limit [nil -1.0 1.0 1.0]}]]
        (is (class? (move s)) (pr-str s))
        (is (class? (point s)) (pr-str s))))
    (testing "identity? is the whole range and nothing blocked"
      (is (true? (whole? nil)))
      (is (true? (whole? {})))
      (is (true? (whole? {:limit [-1 -1 1 1]})))
      (is (true? (whole? {:limit [1 1 -1 -1] :blocked []})))
      (is (false? (whole? {:limit [-1 -1 1 0.99]})))
      (is (false? (whole? {:blocked [[-0.2 -0.2 0.2 0.2]]})))
      (doseq [s [{:limit nil} {:limit [##NaN -1 1 1]} {:limit [##-Inf -1 1 1]} {:limit [-1 -1 ##Inf 1]} {:limit ["-1" -1 1 1]}]]
        (is (= clojure.lang.ExceptionInfo (whole? s)) (pr-str s))))))

(deftest anything-but-a-frame-comes-back-empty-test
  (doseq [s [nil safety/default-safety {:limit [-0.5 -0.5 0.5 0.5]} zone]
          x [nil () {} [] [[0.5 0.5 1.0 1.0 1.0] [0.9 0.9 1.0 1.0 1.0]] (list (w 0.0 0.0)) {:x 1} "frame" 42]
          :let [out (safety/apply-safety s x)]]
    (is (and (vector? out) (empty? out)) (pr-str [s x]))))
