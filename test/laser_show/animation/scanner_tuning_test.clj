(ns laser-show.animation.scanner-tuning-test
  "Scanner tuning: settings,
   counts, the frames A-F point by point, and T-1, T-3 to T-8 over generated
   frames, presets and ILDA files. SCANNER_FUZZ_SEED=<n> runs one seed,
   SCANNER_FUZZ_SEEDS=<n> seeds 1 to n; a failure prints its seed and its
   frame, shrunk."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.ilda :as ilda]
            [laser-show.animation.presets :as presets]
            [laser-show.animation.scanner-tuning :as st]
            [laser-show.animation.types :as t]
            [laser-show.test-support.ilda :as ilda-support]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(defn- close-frames? [expected got]
  (and (= (count expected) (count got))
       (every? true? (map (fn [p q] (and (= 5 (count q)) (every? true? (map #(< (Math/abs (- (double %1) (double %2))) 1e-9) p q))))
                          expected got))))

(defn- eased [[ax ay] [bx by] t]
  (let [w (/ (- 1.0 (Math/cos (* Math/PI (double t)))) 2.0)]
    [(+ ax (* w (- bx ax))) (+ ay (* w (- by ay))) 0.0 0.0 0.0]))

(defn- d [[x y]] [x y 0.0 0.0 0.0])

(defn- w [[x y]] [x y 1.0 1.0 1.0])

(deftest settings-are-clamped-test
  (let [zero {:color-shift-us 0 :corner-us 0 :line-end-us 0 :jump-hold-us 0 :jump-us 0}]
    (is (= zero st/defaults))
    (doseq [saved [nil [] "x" {}]]
      (is (= zero (st/settings saved)) (pr-str saved)))
    (is (= (assoc zero :color-shift-us 120) (st/settings {:color-shift-us 120.4})))
    (is (= 121 (:color-shift-us (st/settings {:color-shift-us 120.5}))))
    (is (= 0 (:color-shift-us (st/settings {:color-shift-us -5}))))
    (is (= 2000 (:color-shift-us (st/settings {:color-shift-us 5000}))))
    (is (= 10000 (:jump-us (st/settings {:jump-us 20000}))))
    (is (= zero (st/settings {:corner-us ##NaN :line-end-us "40" :jump-hold-us ##Inf})) "each takes its default")
    (is (= zero (st/settings {:other 1})) "the key is dropped")
    (is (every? int? (vals (st/settings {:corner-us 33.3 :jump-us 1e3}))) "whole µs")))

(def ^:private contract-settings
  (st/settings {:color-shift-us 100 :corner-us 100 :line-end-us 33 :jump-hold-us 66 :jump-us 800}))

(deftest counts-follow-the-scan-rate-test
  (is (= {1000 [0 0 0 0 1]
          20000 [2 2 1 1 16]
          30000 [3 3 1 2 24]
          40000 [4 4 1 3 32]
          100000 [10 10 3 7 80]}
         (into {} (for [rate [1000 20000 30000 40000 100000]]
                    [rate ((juxt :shift :corner :line-end :jump-hold :jump) (st/counts contract-settings rate))])))
      "the counts per scan rate")
  (let [high (st/settings {:color-shift-us 2000 :corner-us 2000 :line-end-us 2000 :jump-hold-us 2000 :jump-us 10000})]
    (is (= {:shift 64 :corner 64 :line-end 64 :jump-hold 64 :jump 1000} (st/counts high 100000))
        "holds and the shift at most 64 points; jump time uncapped")))

(defn- preset-frames []
  (keep #(let [f (frame/->vectors (presets/generate-frame (:id %) {}))] (when (seq f) [(:id %) f])) presets/all-presets))

(defn- ilda-frames [file-name]
  (let [data (ilda-support/fixture-bytes file-name)]
    (mapv #(frame/->vectors (ilda/decode-frame data %)) (:frames (ilda/index data)))))

(def ^:private ilda-names ["TEST_30K.ILD" "TEST_12K.ILD" "GHOST.ild" "laser-dac-test.ild"])

(deftest nothing-set-returns-the-frame-test
  (doseq [s [(st/settings nil) (st/settings {:color-shift-us 1 :corner-us 1 :line-end-us 1 :jump-hold-us 1 :jump-us 1})]]
    (testing (str "settings " s " at 30,000 pts/s: every count is 0")
      (doseq [[id f] (preset-frames)]
        (is (identical? f (st/tune f s 30000)) (str id))
        (is (zero? (st/added f s 30000))))
      (doseq [file ilda-names
              f (ilda-frames file)]
        (is (identical? f (st/tune f s 30000)) file))))
  (is (every? zero? (vals (st/counts (st/settings {:jump-us 400}) 1000))) "0.4 points rounds to 0"))

(deftest dark-frame-returns-the-frame-test
  (let [dark [[0 0 0 0 0] [0.5 0 0 0 0]]]
    (is (identical? dark (st/tune dark contract-settings 30000)) "nothing is lit")
    (is (zero? (st/added dark contract-settings 30000))))
  (is (identical? [] (st/tune [] contract-settings 30000)))
  (testing "a point that isn't five finite numbers: left as it is, for the zone and the sanitizer"
    (doseq [f [[[0 0 0 0 0] [0.5 0 ##NaN 1 1] [0.6 0 1 1 1]]
               [[0 0 0 0 0] [0.5 0 1 1]]
               [[0 0 0 0 0] [0.5 0 1 1 "x"]]
               [[0 0 0 0 0] nil]]]
      (is (identical? f (st/tune f contract-settings 30000)) (pr-str f))
      (is (zero? (st/added f contract-settings 30000))))))

(deftest holds-and-jump-points-test
  (let [A [-0.5 0] B [0 0] C [0.5 0.5] D [1 0.5]
        in [(d A) (w A) (w B) (d B) (d C) (w C) (w D)]
        s (st/settings {:line-end-us 50 :jump-hold-us 50 :jump-us 500})
        expected (concat [(d A) (d A) (w A) (w B) (w B) (d B)]
                         (map #(eased B C (/ % 4.0)) [1 2 3])
                         [(d C) (d C) (w C) (w D) (w D) (d D)]
                         (map #(eased D A (/ % 8.0)) (range 1 8)))
        out (st/tune in s 20000)]
    (is (= {:shift 0 :corner 0 :line-end 1 :jump-hold 1 :jump 10} (st/counts s 20000)))
    (is (= 22 (count out)))
    (is (close-frames? expected out) (pr-str out))
    (is (= 15 (st/added in s 20000)))))

(deftest colour-shift-lands-on-the-hold-test
  (let [in [[0 0 0 0 0] [0 0 1 0 0] [0.1 0 0 1 0] [0.2 0 0 0 1]]
        s (st/settings {:color-shift-us 100})
        out (st/tune in s 20000)]
    (is (close-frames? [[0 0 0 0 0] [0 0 0 0 0] [0.1 0 0 0 0] [0.2 0 1 0 0] [0.2 0 0 1 0] [0.2 0 0 0 1]] out)
        (pr-str out))
    (is (= 2 (st/added in s 20000)))))

(deftest corner-hold-scales-with-the-turn-test
  (let [P0 [-0.5 -0.5] P1 [0.5 -0.5] P2 [0.5 0.5] P3 [-0.5 0.5]
        square [(d P0) (w P0) (w P1) (w P1) (w P2) (w P2) (w P3) (w P3) (w P0)]]
    (testing "90°: round(4 × 0.5) = 2; the corner's own second sample counts, so +1 at each"
      (is (= [(d P0) (w P0) (w P1) (w P1) (w P1) (w P2) (w P2) (w P2) (w P3) (w P3) (w P3) (w P0)]
             (st/tune square (st/settings {:corner-us 200}) 20000))))
    (is (identical? square (st/tune square (st/settings {:corner-us 100}) 20000)) "corner 2: target 1, already there")
    (let [octagon (let [vs (mapv #(vector (Math/cos (* % (/ Math/PI 4))) (Math/sin (* % (/ Math/PI 4)))) (range 9))]
                    (into [(d (vs 0))] (mapcat (fn [i] [(w (vs i)) (w (vs (inc i)))]) (range 8))))]
      (is (identical? octagon (st/tune octagon (st/settings {:corner-us 2000}) 20000)) "a 45° turn is no corner"))
    (testing "a 180° turn gets the whole corner hold, a 120° one two thirds of it"
      (let [A [0 0] B [0.5 0] C [0.25 0.4330127018922193]]
        (is (= [(d A) (w A) (w B) (w B) (w B) (w B) (w B) (w A)]
               (st/tune [(d A) (w A) (w B) (w A)] (st/settings {:corner-us 200}) 20000)))
        (is (= [(d A) (w A) (w B) (w B) (w B) (w B) (w C) (w C) (w C) (w C) (w A)]
               (st/tune [(d A) (w A) (w B) (w C) (w A)] (st/settings {:corner-us 200}) 20000))
            "a triangle's B and C: round(4 × 120/180) = 3 each; A ends the run and starts it, so it isn't one")))))

(deftest a-dot-is-drawn-at-the-end-test
  (let [P [0.3 0.3]
        s (st/settings {:color-shift-us 100 :jump-hold-us 50})]
    (is (= [(d P) (d P) (d P) (w P)] (st/tune [(d P) (w P)] s 20000))
        "the wrap never moves, so it isn't a jump; the last run's dark stay is at least the shift")))

(deftest frame-starting-lit-gets-a-dark-start-test
  (let [A [-0.5 0] B [0.5 0]
        s (st/settings {:jump-hold-us 50 :jump-us 500})
        out (st/tune [(w A) (w B)] s 20000)]
    (is (close-frames? (concat [(d A) (d A) (w A) (w B) (d B)] (map #(eased B A (/ % 5.0)) (range 1 5))) out)
        (pr-str out))
    (is (= 7 (st/added [(w A) (w B)] s 20000)))))

(def ^:private eps 1e-9)

(defn- lit? [p] (not (t/blanked? p)))

(defn- pos [p] [(double (nth p 0)) (double (nth p 1))])

(defn- seg-dist
  ^double [p a b]
  (let [[px py] (pos p) [ax ay] (pos a) [bx by] (pos b)
        dx (- bx ax) dy (- by ay)
        len2 (+ (* dx dx) (* dy dy))
        u (if (zero? len2) 0.0 (max 0.0 (min 1.0 (/ (+ (* (- px ax) dx) (* (- py ay) dy)) len2))))]
    (Math/hypot (- px (+ ax (* u dx))) (- py (+ ay (* u dy))))))

(defn- moves-of
  [f]
  (let [n (count f)]
    (map (fn [k] [(nth f (mod (dec k) n)) (nth f k)]) (range n))))

(defn- lit-path
  [f]
  {:points (mapv pos (filter lit? f))
   :segments (vec (keep (fn [[a b]] (when (lit? b) [a b])) (moves-of f)))})

(defn- on-lit-path?
  [{:keys [points segments]} p]
  (let [[x y] (pos p)]
    (or (some (fn [[qx qy]] (< (Math/hypot (- x qx) (- y qy)) eps)) points)
        (some (fn [[a b]] (< (seg-dist p a b) eps)) segments))))

(defn- same-place? [p q]
  (let [[ax ay] (pos p) [bx by] (pos q)]
    (and (< (Math/abs (- ax bx)) 1e-6) (< (Math/abs (- ay by)) 1e-6))))

(defn- stray-light
  [in out]
  (let [path (lit-path in)]
    (or (some (fn [[i p]] (when (and (lit? p) (not (on-lit-path? path p))) {:lit-off-the-path i :point p}))
              (map-indexed vector out))
        (some (fn [[i [a b]]]
                (when (and (lit? b)
                           (not (if (same-place? a b)
                                  (on-lit-path? path b)
                                  (some (fn [[c e]] (and (< (seg-dist a c e) eps) (< (seg-dist b c e) eps))) (:segments path)))))
                  {:new-lit-move i :from a :to b}))
              (map-indexed vector (moves-of out))))))

(defn- subsequence-of-positions?
  [in out]
  (loop [want (map pos in) have (map pos out)]
    (cond
      (empty? want) true
      (empty? have) false
      (= (first want) (first have)) (recur (rest want) (rest have))
      :else (recur want (rest have)))))

(defn- runs-and-jumps
  [f]
  (let [f (if (lit? (first f)) (into [(d (pos (first f)))] f) (vec f))
        n (count f)
        lit (mapv lit? f)
        starts (filterv #(and (lit %) (not (lit (dec %)))) (range 1 n))
        ends (filterv #(and (lit %) (or (= % (dec n)) (not (lit (inc %))))) (range n))
        stretch (fn [q]
                  (let [e (ends q)]
                    (if (= q (dec (count ends)))
                      (concat (range e n) (range 0 (starts 0)))
                      (range e (starts (inc q))))))]
    {:runs (count starts)
     :jumps (count (filter (fn [q] (some (fn [[i j]] (> (Math/hypot (- (first (pos (f i))) (first (pos (f j))))
                                                                     (- (second (pos (f i))) (second (pos (f j)))))
                                                          1e-6))
                                         (partition 2 1 (stretch q))))
                           (range (count ends))))}))

(defn- invariant-problem
  [invariant {:keys [settings rate]} frame]
  (let [out (st/tune frame settings rate)
        added (st/added frame settings rate)]
    (case invariant
      :t1 (stray-light frame out)
      :t3 (when-not (= (count out) (+ (count frame) added)) {:count (count out) :in (count frame) :added added})
      :t4 (when-not (subsequence-of-positions? frame out) {:out out})
      :t5 (let [xs (map #(double (nth % 0)) frame) ys (map #(double (nth % 1)) frame)
                [x0 x1 y0 y1] [(apply min xs) (apply max xs) (apply min ys) (apply max ys)]
                segs (moves-of frame)]
            (some (fn [[i p]]
                    (cond
                      (not (every? #(Double/isFinite (double %)) p)) {:not-finite i :point p}
                      (not (and (<= (- x0 eps) (nth p 0) (+ x1 eps)) (<= (- y0 eps) (nth p 1) (+ y1 eps)))) {:outside i :point p}
                      (not (some (fn [[a b]] (< (seg-dist p a b) eps)) segs)) {:not-between-neighbours i :point p}))
                  (map-indexed vector out)))
      :t6 (let [{:keys [runs jumps]} (runs-and-jumps frame)
                bound (+ 1 (* 64 (count (filter lit? frame))) (* 256 (long runs)) (* 128 (long jumps)))]
            (when (> added bound) {:added added :bound bound}))
      :t7 (let [s (assoc settings :color-shift-us 0)
                once (st/tune frame s rate)
                twice (st/tune once s rate)]
            (when-not (= once twice) {:once (count once) :twice (count twice)}))
      :t8 (let [lit-count #(count (filter lit? %))
                unshifted (st/tune frame (assoc settings :color-shift-us 0) rate)]
            (when-not (= (lit-count unshifted) (lit-count out))
              {:lit (lit-count out) :lit-unshifted (lit-count unshifted)})))))

(def ^:private rates [1000 12000 20000 30000 40000 100000])

(defn- random-settings
  [^SplittableRandom rng]
  (let [us (fn [hi] (if (< (.nextInt rng 10) 3) 0 (.nextInt rng (int hi))))]
    (st/settings {:color-shift-us (us 400) :corner-us (us 600) :line-end-us (us 300)
                  :jump-hold-us (us 300) :jump-us (us 3000)})))

(defn- random-frame
  [^SplittableRandom rng]
  (let [grid? (.nextBoolean rng)
        coord (fn [] (let [v (- (* 2.0 (.nextDouble rng)) 1.0)] (if grid? (/ (Math/round (* v 5.0)) 5.0) v)))
        colour (fn [] (case (.nextInt rng 3) 0 [1.0 1.0 1.0] 1 [(.nextDouble rng) 0.0 0.5] [0.0 1.0 0.0]))
        n (inc (.nextInt rng 40))]
    (loop [i 0 out [] lit (boolean (.nextBoolean rng)) [x y] [(coord) (coord)]]
      (if (= i n)
        out
        (let [lit (boolean (if (< (.nextInt rng 10) 3) (not lit) lit))
              [x y] (if (< (.nextInt rng 4) 1) [x y] [(coord) (coord)])]
          (recur (inc i) (conj out (into [x y] (if lit (colour) [0.0 0.0 0.0]))) lit [x y]))))))

(defn- real-frames []
  (concat (map second (preset-frames))
          (ilda-frames "TEST_30K.ILD")
          (take-nth 61 (ilda-frames "GHOST.ild"))
          (take-nth 5 (ilda-frames "laser-dac-test.ild"))))

(defn- cases
  [seed]
  (let [rng (SplittableRandom. (long seed))]
    (concat (repeatedly 150 (fn [] {:frame (random-frame rng) :settings (random-settings rng) :rate (nth rates (.nextInt rng (count rates)))}))
            (map (fn [f] {:frame f :settings (random-settings rng) :rate (nth rates (.nextInt rng (count rates)))})
                 (take 4 (drop (* 4 (mod (long seed) 10)) (real-frames)))))))

(defn- holds!
  [invariant]
  (doseq [seed (walk/seeds "SCANNER_FUZZ" (range 1 4))
          [i c] (map-indexed vector (cases seed))]
    (let [failure (invariant-problem invariant c (:frame c))]
      (is (nil? failure)
          (when failure
            (let [{:keys [steps]} (walk/shrink (:frame c) #(when (seq %) (invariant-problem invariant c %)))]
              (str "SCANNER_FUZZ_SEED=" seed " case " i ": " invariant " " (pr-str failure)
                   " settings " (pr-str (:settings c)) " at " (:rate c) " pts/s, frame shrunk to " (pr-str steps))))))))

(deftest added-is-what-tune-adds-test
  (holds! :t3))

(deftest tuned-frames-stay-on-the-lit-path-property-test
  (holds! :t1))

(deftest input-points-stay-in-order-test
  (holds! :t4))

(deftest points-stay-between-their-neighbours-test
  (holds! :t5))

(deftest added-is-bounded-test
  (holds! :t6))

(deftest tuning-twice-adds-nothing-test
  (holds! :t7))

(deftest colour-shift-loses-no-light-test
  (holds! :t8))

(deftest a-frame-tunes-as-its-vectors-test
  (let [s (st/settings {:color-shift-us 30 :corner-us 60 :line-end-us 50 :jump-hold-us 50 :jump-us 500})]
    (doseq [[id v] (preset-frames)
            :let [f (frame/from-vectors v)
                  out (st/tune f s 30000)]]
      (is (frame/frame? out) (str id))
      (is (= (frame/->vectors (frame/from-vectors (st/tune v s 30000))) (frame/->vectors out)) (str id))
      (is (= (st/added v s 30000) (st/added f s 30000)) (str id)))
    (let [dark (frame/from-vectors [[0.0 0.0 0.0 0.0 0.0] [0.5 0.0 0.0 0.0 0.0]])]
      (is (identical? dark (st/tune dark s 30000)) "nothing lit: the Frame itself"))))
