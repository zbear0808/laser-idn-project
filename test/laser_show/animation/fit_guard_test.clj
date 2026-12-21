(ns laser-show.animation.fit-guard-test
  "The fit guard: a laser's fit
   settings, clamped; the budget; what thinning keeps and how it spreads the
   cut; dimming; the smoothed record and its low flag; seeded invariants."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.types :as t]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.walk :as walk]))

(deftest settings-are-clamped-test
  (is (= {:min-fps 20 :reduce-points? true :point-floor 0.6 :dim? false :dim-floor 0.5} (fit-guard/settings nil))
      "no :fit: the defaults")
  (is (= fit-guard/defaults (fit-guard/settings {})))
  (is (= (assoc fit-guard/defaults :min-fps 30 :dim? true :dim-floor 0.7)
         (fit-guard/settings {:min-fps 30 :dim? true :dim-floor 0.7 :colour "red"}))
      "a laser's own over the defaults, and nothing else")
  (testing "clamped to 5-60, 0.3-1.0 and 0.2-1.0"
    (is (= [5 60 22.5] (mapv #(:min-fps (fit-guard/settings {:min-fps %})) [1 100 22.5])))
    (is (= [0.3 1.0] (mapv #(:point-floor (fit-guard/settings {:point-floor %})) [0.1 2])))
    (is (= [0.2 1.0] (mapv #(:dim-floor (fit-guard/settings {:dim-floor %})) [0.0 5]))))
  (testing "a value of the wrong type takes its default"
    (is (= fit-guard/defaults (fit-guard/settings {:min-fps "fast" :reduce-points? "yes" :point-floor nil :dim? 1 :dim-floor ##NaN})))
    (is (= fit-guard/defaults (fit-guard/settings {:min-fps ##Inf})))
    (is (= fit-guard/defaults (fit-guard/settings "not a map")))))

(defn- dark [x y] [x y 0.0 0.0 0.0])

(defn- lit [x y] [x y 1.0 1.0 1.0])

(defn- line
  [n x0 dx y]
  (mapv #(lit (+ x0 (* % dx)) y) (range n)))

(defn- guarded [frame scan-rate & {:as fit}]
  (fit-guard/guard frame scan-rate (fit-guard/settings fit)))

(defn- close? [a b] (< (Math/abs (- (double a) (double b))) 1e-6))

(deftest under-budget-is-the-same-frame-test
  (let [frame (points/lit-circle 1000)
        {out :frame fit :fit} (guarded frame 25000)]
    (is (identical? frame out) "under budget: the same object")
    (is (= {:points-in 1000 :points 1000 :budget 1250 :min-fps 20 :scan-rate 25000
            :est-fps 25.0 :guard-fps 25.0 :reduced-pct 0.0 :dim-pct 0.0}
           fit)
        "and a record with no cut")
    (is (identical? frame (:frame (guarded frame 25000 :dim? true))) "dimming allowed or not")
    (is (identical? frame (:frame (guarded frame 20000))) "exactly at the minimum: 1,000 fit 20 fps at 20,000")))

(deftest budget-and-target-points-test
  (is (= 1250 (fit-guard/budget 25000 20)))
  (is (= 1304 (fit-guard/budget 30000 23)) "the floor, not the ceiling")
  (is (= 1250 (fit-guard/target-points 2000 1250 fit-guard/defaults)))
  (is (= 1800 (fit-guard/target-points 3000 1250 fit-guard/defaults)) "never under 60% of the points")
  (is (= 7 (fit-guard/target-points 10 1 (assoc fit-guard/defaults :point-floor 0.7))) "⌈0.7 · 10⌉ is 7, though 0.7 · 10 is 7.000000000000001")
  (testing "1 dark + 1,999 lit (a circle): thinned to the budget, 12.5 → 20 fps, 750 of its 1,997 removable points"
    (let [{:keys [frame fit]} (guarded (into [(dark 0.5 0.0)] (points/lit-circle 1999)) 25000)]
      (is (= 1250 (count frame) (:points fit)))
      (is (= [2000 1250] [(:points-in fit) (:budget fit)]))
      (is (close? 12.5 (:est-fps fit)))
      (is (close? 20.0 (:guard-fps fit)))
      (is (close? 37.5 (:reduced-pct fit)))
      (is (zero? (:dim-pct fit)))
      (is (false? (:low? (fit-guard/smooth nil fit))))))
  (testing "3,000 lit: the floor stops it at 1,800, 8.3 → 13.9 fps, still low"
    (let [{:keys [frame fit]} (guarded (points/lit-circle 3000) 25000)]
      (is (= 1800 (count frame)))
      (is (close? (/ 25000.0 3000) (:est-fps fit)))
      (is (close? (/ 25000.0 1800) (:guard-fps fit)))
      (is (close? 40.0 (:reduced-pct fit)))
      (is (true? (:low? (fit-guard/smooth nil fit))))
      (testing "with dimming on: × max(0.5, 0.69), −31% bright"
        (let [{:keys [frame fit]} (guarded (points/lit-circle 3000) 25000 :dim? true)]
          (is (close? (* 100 (- 1 (/ (/ 25000.0 1800) 20))) (:dim-pct fit)))
          (is (= 31 (Math/round (double (:dim-pct fit)))))
          (is (every? #(close? (/ (/ 25000.0 1800) 20) (% 2)) frame))))))
  (testing "3,000 all dark: every point kept, and it says so"
    (let [frame (vec (repeat 3000 (dark 0.1 0.1)))
          {out :frame fit :fit} (guarded frame 25000)]
      (is (identical? frame out))
      (is (= 3000 (:points fit)))
      (is (true? (:dark? fit)))
      (is (zero? (:reduced-pct fit)))))
  (testing "at 30,000 pts/s and a minimum of 23, 2,000 points thin to 1,304, which isn't low"
    (let [{:keys [frame fit]} (guarded (points/lit-circle 2000) 30000 :min-fps 23)]
      (is (= 1304 (count frame)))
      (is (< 23.0 (:guard-fps fit) 23.01))
      (is (false? (:low? (fit-guard/smooth nil fit))) "with the ceiling's 1,305 it would read 22.99, low"))))

(def ^:private keeper-frame
  [(dark 0.0 0.0)
   (lit 0.0 0.0) (lit 0.1 0.0) (lit 0.2 0.0) (lit 0.2 0.0) (lit 0.3 0.0) (lit 0.4 0.0)
   (lit 0.4 0.1) (lit 0.4 0.2) (lit 0.4 0.3)
   (dark 0.4 0.3) (dark -0.5 0.5)
   (lit -0.5 0.5) (lit -0.4 0.5) (lit -0.3 0.5)])

(deftest thinning-keeps-blanking-ends-dwell-and-corners-test
  (is (= [true true false true true false true false false true true true true false true]
         (vec (fit-guard/keep-mask keeper-frame))))
  (is (= (mapv keeper-frame [0 1 3 4 6 9 10 11 12 14]) (fit-guard/thin keeper-frame 100))
      "asked for more than it can take: every removable point goes, nothing else")
  (is (= (mapv keeper-frame [0 1 2 3 4 6 7 9 10 11 12 13 14]) (fit-guard/thin keeper-frame 2))
      "two of them: both from the first run, which has 4 of the 5, its 2nd and 4th")
  (testing "a turn of more than 45° is a corner, a gentler one isn't"
    (let [turn (fn [deg] (let [r (Math/toRadians deg)]
                           [(lit -0.2 0.0) (lit -0.1 0.0) (lit 0.0 0.0)
                            (lit (* 0.1 (Math/cos r)) (* 0.1 (Math/sin r)))
                            (lit (* 0.2 (Math/cos r)) (* 0.2 (Math/sin r)))]))]
      (is (= [true false false false true] (vec (fit-guard/keep-mask (turn 30)))))
      (is (= [true false false false true] (vec (fit-guard/keep-mask (turn 44)))))
      (is (= [true false true false true] (vec (fit-guard/keep-mask (turn 46)))))
      (is (= [true false true false true] (vec (fit-guard/keep-mask (turn 120)))))))
  (testing "a colour change isn't kept"
    (is (= [true false true] (vec (fit-guard/keep-mask [(lit 0.0 0.0) [0.1 0.0 1.0 0.0 0.0] [0.2 0.0 0.0 1.0 0.0]])))))
  (testing "a lone lit point is its run's start and end"
    (is (= [true true true] (vec (fit-guard/keep-mask [(dark 0.0 0.0) (lit 0.1 0.0) (dark 0.2 0.0)]))))))

(deftest thinning-spreads-evenly-along-a-run-test
  (let [run (line 102 -1.0 0.01 0.0)
        out (fit-guard/thin run 25)
        kept (set out)
        gone (vec (keep-indexed (fn [i p] (when-not (kept p) i)) run))]
    (is (= 77 (count out)))
    (is (= (vec (range 4 101 4)) gone) "every 4th of its 100 removable points: 4, 8 … 100")
    (is (= [(first run) (peek run)] [(first out) (peek out)]) "its ends stay")))

(deftest thinning-shares-the-cut-across-runs-test
  (let [run-a (line 62 -1.0 0.01 0.5)
        run-b (line 22 -1.0 0.01 -0.5)
        frame (vec (concat run-a [(dark 0.0 0.0)] run-b))
        out (set (fit-guard/thin frame 40))
        removed (fn [run] (count (remove out run)))]
    (is (= [30 10] [(removed run-a) (removed run-b)]) "in proportion to their removable points, 60 and 20"))
  (testing "largest remainder, ties in frame order"
    (let [runs (mapv #(line 5 -1.0 0.01 (* 0.3 %)) (range 3))
          frame (vec (interpose (dark 0.0 0.0) runs))
          frame (vec (mapcat #(if (vector? (first %)) % [%]) frame))
          out (set (fit-guard/thin frame 4))]
      (is (= [2 1 1] (mapv #(count (remove out %)) runs)) "3 removable points each, 4 to remove: 1 each, and the first one more"))))

(deftest floor-stops-the-thinning-test
  (let [frame (points/lit-circle 3000)]
    (is (= 1800 (count (:frame (guarded frame 25000)))) "60% of 3,000, though 1,250 would reach 20 fps")
    (is (= 1250 (count (:frame (guarded frame 25000 :point-floor 0.3)))) "with a floor of 30%: the budget")
    (is (identical? frame (:frame (guarded frame 25000 :point-floor 1.0))) "with a floor of 100%: nothing goes"))
  (testing "fewer removable points than the cut: all of them go, and no more"
    (let [frame (vec (concat (line 4 -1.0 0.1 0.0) (mapcat (fn [i] [(dark (* 0.001 i) 0.5) (lit (* 0.001 i) 0.5)]) (range 1000))))
          {out :frame fit :fit} (guarded frame 1000)]
      (is (= 2002 (:points fit) (count out)) "the line's 2 removable points; the lone lit points are each a run's ends")
      (is (= 2004 (:points-in fit))))))

(deftest dim-only-when-allowed-and-still-low-test
  (let [heavy (points/lit-circle 3000)]
    (is (every? #(= [1.0 1.0 1.0] (subvec % 2 5)) (:frame (guarded heavy 25000))) "not allowed: no dimming")
    (is (zero? (:dim-pct (:fit (guarded heavy 25000)))))
    (is (every? #(< (% 2) 1.0) (:frame (guarded heavy 25000 :dim? true))) "allowed, and still low after thinning: dimmed"))
  (testing "allowed, but thinning reached the minimum: not dimmed"
    (let [{:keys [frame fit]} (guarded (into [(dark 0.5 0.0)] (points/lit-circle 1999)) 25000 :dim? true)]
      (is (zero? (:dim-pct fit)))
      (is (every? #(= [1.0 1.0 1.0] (subvec % 2 5)) (remove t/blanked? frame)))))
  (testing "never under the dim floor"
    (let [{:keys [frame fit]} (guarded (points/lit-circle 6000) 25000 :dim? true :point-floor 1.0)]
      (is (close? 50.0 (:dim-pct fit)) "4.2 fps of 20 would be ×0.21; the floor is ×0.5")
      (is (every? #(close? 0.5 (% 2)) frame))))
  (testing "dark points stay dark"
    (let [frame (vec (concat [(dark 0.0 0.0)] (points/lit-circle 2999)))
          {out :frame} (guarded frame 25000 :dim? true :point-floor 1.0)]
      (is (= [0.0 0.0 0.0] (subvec (first out) 2 5))))))

(deftest reduce-off-keeps-every-point-test
  (let [frame (points/lit-circle 3000)
        {out :frame fit :fit} (guarded frame 25000 :reduce-points? false)]
    (is (identical? frame out))
    (is (= [3000 3000 0.0] [(:points-in fit) (:points fit) (:reduced-pct fit)]))
    (is (close? (:est-fps fit) (:guard-fps fit)) "it draws what it would")
    (is (true? (:low? (fit-guard/smooth nil fit))))
    (testing "dimming alone"
      (let [{out :frame fit :fit} (guarded frame 25000 :reduce-points? false :dim? true)]
        (is (= 3000 (count out)))
        (is (close? 50.0 (:dim-pct fit)))))))

(defn- record [guard-fps & {:keys [dark?]}]
  (cond-> {:points-in 1500 :points 1500 :budget 1250 :min-fps 20 :scan-rate 25000
           :est-fps guard-fps :guard-fps guard-fps :reduced-pct 0.0 :dim-pct 0.0}
    dark? (assoc :dark? true)))

(defn- smoothed [records] (reductions fit-guard/smooth nil records))

(deftest smooth-averages-and-low-has-hysteresis-test
  (is (nil? (fit-guard/smooth nil nil)) "no record (nothing playing): none")
  (is (nil? (fit-guard/smooth (fit-guard/smooth nil (record 30.0)) nil)))
  (let [first-one (fit-guard/smooth nil (record 15.0))]
    (is (= [15.0 15.0 true] ((juxt :est-fps :guard-fps :low?) first-one)) "the first record is its own average")
    (is (= 1500 (:points-in first-one)) "and the rest of the record is kept"))
  (let [rs (vec (rest (smoothed (concat (repeat 10 (record 25.0)) (repeat 10 (record 15.0))))))]
    (is (close? 25.0 (:guard-fps (nth rs 9))))
    (is (close? (+ (* 0.9 25.0) (* 0.1 15.0)) (:guard-fps (nth rs 10))) "about 10 frames' worth: an EMA of 0.1")
    (is (not-any? :low? (take 16 rs)) "the average takes 7 frames to fall under 20")
    (is (:low? (nth rs 16)))
    (testing "it stays low until 1 fps above the minimum"
      (let [after (vec (rest (reductions fit-guard/smooth (peek rs) (repeat 40 (record 20.5)))))]
        (is (< 20.0 (:guard-fps (peek after)) 21.0))
        (is (every? :low? after) "20.5 fps on average is above 20, but not 21"))
      (let [after (vec (rest (reductions fit-guard/smooth (peek rs) (repeat 40 (record 25.0)))))]
        (is (not (:low? (peek after))))
        (is (every? #(or (:low? %) (<= 21.0 (:guard-fps %))) after) "cleared only at 21")))))

(deftest dark-frames-leave-low-as-it-was-test
  (testing "lit frames at the minimum, every other one dark (a Strobe): never low"
    (let [rs (rest (smoothed (take 200 (cycle [(record 20.0) (record 8.3 :dark? true)]))))]
      (is (not-any? :low? rs))
      (is (every? #(close? 20.0 (:guard-fps %)) rs) "the dark ones leave the average alone")
      (is (every? :dark? (take-nth 2 (rest rs))) "each still says what it is")))
  (testing "low, then the Master pulled down: still low, not cleared"
    (let [low (reduce fit-guard/smooth nil (repeat 20 (record 10.0)))]
      (is (:low? low))
      (is (every? :low? (rest (reductions fit-guard/smooth low (repeat 50 (record 8.3 :dark? true))))))))
  (testing "dark before anything lit: not low, and the next lit frame starts the average"
    (let [d (fit-guard/smooth nil (record 8.3 :dark? true))]
      (is (false? (:low? d)))
      (is (close? 30.0 (:guard-fps (fit-guard/smooth d (record 30.0)))))))
  (testing "the guard says a frame with no lit point is dark, under budget too"
    (is (:dark? (:fit (guarded (vec (repeat 100 (dark 0.0 0.0))) 25000))))
    (is (not (:dark? (:fit (guarded (points/lit-circle 100) 25000)))))))

(deftest recount-counts-what-is-drawn-test
  (let [{fit :fit} (guarded (points/lit-circle 3000) 25000)
        after (fit-guard/recount fit 833)]
    (is (identical? fit (fit-guard/recount fit 1800)) "the count the guard left: its own record")
    (is (not (contains? fit :effect-points)) "so the load meter counts what the laser is asked for")
    (testing "what an effect after the guard left (Decimate), counted against what it was asked for"
      (is (= [3000 833] ((juxt :points-in :points) after)))
      (is (close? (/ 25000.0 833) (:guard-fps after)))
      (is (close? (* 100.0 (/ 2167 3000.0)) (:reduced-pct after)))
      (is (= 833 (:effect-points after)) "the load meter counts it too: what the laser draws")
      (is (= (dissoc fit :points :guard-fps :reduced-pct) (dissoc after :points :guard-fps :reduced-pct :effect-points))
          "the budget, the minimum, the dimming and the fps before the guard stay the guard's")
      (is (false? (:low? (fit-guard/smooth nil after))) "30 fps: not low"))
    (testing "none left: dark, so it leaves the low flag as it was"
      (let [none (fit-guard/recount fit 0)]
        (is (= [0 nil true] ((juxt :points :guard-fps :dark?) none)))
        (is (true? (:low? (fit-guard/smooth (fit-guard/smooth nil fit) none))))
        (is (not (contains? (fit-guard/smooth (fit-guard/smooth nil fit) none) :effect-points)) "and the meter as it was")))))

(deftest dark-frames-leave-the-meter-as-it-was-test
  (testing "lit frames Decimate thinned, every other one dark (a Strobe), which it can't thin: the meter keeps what it left"
    (let [thinned (assoc (record 30.0) :points 833 :effect-points 833)
          rs (rest (smoothed (take 20 (cycle [thinned (record 8.3 :dark? true)]))))]
      (is (every? #(= 833 (:effect-points %)) rs))
      (is (every? :dark? (take-nth 2 (rest rs))) "each still says what it is")))
  (testing "without Decimate a dark frame gets none either"
    (is (not-any? #(contains? % :effect-points) (rest (smoothed (take 20 (cycle [(record 30.0) (record 8.3 :dark? true)])))))))
  (testing "a lit frame the effects left as it was: what the laser is asked for again"
    (let [thinned (assoc (record 30.0) :points 833 :effect-points 833)]
      (is (not (contains? (fit-guard/smooth (fit-guard/smooth nil thinned) (record 30.0)) :effect-points))))))

(deftest drawn-meters-what-the-laser-draws-test
  (testing "a laser whose chain has Decimate meters its points, whether or not Decimate cut any"
    (let [{fit :fit} (guarded (points/lit-circle 2700) 25000)]
      (is (= [2700 1620 1620] ((juxt :points-in :points :effect-points) (fit-guard/drawn fit))) "the guard's 1,620, not the 2,700")
      (is (= (dissoc (fit-guard/drawn fit) :effect-points) fit) "and nothing else changes")
      (is (= (fit-guard/recount fit 1500) (fit-guard/drawn (fit-guard/recount fit 1500))) "a frame the effects recounted: as it was")))
  (testing "a dark one, which Decimate can't thin, still leaves the meter as it was"
    (let [lit (fit-guard/drawn (assoc (record 30.0) :points 833))
          dark (fit-guard/drawn (record 8.3 :dark? true))]
      (is (= 833 (:effect-points (fit-guard/smooth (fit-guard/smooth nil lit) dark)))))))

(defn- random-frame
  [^java.util.Random rng]
  (let [gap (fn [] (vec (repeatedly (.nextInt rng (if (zero? (.nextInt rng 5)) 12 3))
                                    #(dark (- (.nextDouble rng) 0.5) (- (.nextDouble rng) 0.5)))))
        odd (fn [[x y :as pt]]
              (case (.nextInt rng 60)
                0 [x y 5e-7 5e-7 5e-7]
                1 (assoc pt 3 ##NaN)
                2 [x y ##NaN ##NaN ##NaN]
                pt))
        runs (vec (for [_ (range (inc (.nextInt rng 6)))]
                    (let [g (gap)
                          n (.nextInt rng 400)
                          kind (.nextInt rng 4)
                          x0 (- (.nextDouble rng) 0.5) y0 (- (.nextDouble rng) 0.5)
                          c [(.nextDouble rng) (.nextDouble rng) (+ 0.1 (.nextDouble rng))]]
                      (into g (map (fn [i]
                                     (odd (let [[x y] (case kind
                                                        0 [(+ x0 (* i 0.001)) y0]
                                                        1 [(+ x0 (* 0.3 (Math/cos (* i 0.05)))) (+ y0 (* 0.3 (Math/sin (* i 0.05))))]
                                                        2 [(+ x0 (* 0.002 i)) (+ y0 (* 0.01 (mod i 2)))]
                                                        [(+ x0 (* 0.001 (quot i 2))) y0])]
                                            (into [x y] c)))))
                            (range n)))))]
    (into (into [] cat runs) (gap))))

(defn- subsequence?
  [xs ys k]
  (loop [i 0 j 0]
    (cond
      (= j (count ys)) true
      (= i (count xs)) false
      (= (k (xs i)) (k (ys j))) (recur (inc i) (inc j))
      :else (recur (inc i) j))))

(defn- position [pt] (subvec pt 0 2))

(deftest guard-invariants-test
  (let [rng (java.util.Random. 20261120)]
    (dotimes [_ 2000]
      (let [frame (random-frame rng)
            settings (fit-guard/settings {:min-fps (+ 5 (.nextInt rng 56))
                                          :reduce-points? (< (.nextDouble rng) 0.85)
                                          :point-floor (+ 0.3 (* 0.7 (.nextDouble rng)))
                                          :dim? (.nextBoolean rng)
                                          :dim-floor (+ 0.2 (* 0.8 (.nextDouble rng)))})
            scan-rate (+ 1000 (.nextInt rng 99001))
            {out :frame fit :fit} (fit-guard/guard frame scan-rate settings)
            n (count frame)
            budget (fit-guard/budget scan-rate (:min-fps settings))
            mask (fit-guard/keep-mask frame)
            kept (filterv #(aget ^booleans mask %) (range n))
            dimmed? (pos? (:dim-pct fit))]
        (is (= (count out) (:points fit)))
        (is (= n (:points-in fit)))
        (if (<= n budget)
          (is (identical? frame out) "under budget: the same object")
          (do
            (is (subsequence? frame out position) "a subsequence of its input")
            (is (subsequence? out (mapv frame kept) position)
                "every blanked point, run end, dwell point and corner stays")
            (when (and (:reduce-points? settings) (not (:dark? fit)))
              (let [target (fit-guard/target-points n budget settings)]
                (is (<= target (count out)) "never fewer than the floor's points")
                (is (= (max target (count kept)) (count out))
                    "as few as the floor allows, or every removable point gone")))
            (if dimmed?
              (do (is (:dim? settings) "dims only when allowed")
                  (is (< (:guard-fps fit) (:min-fps settings)) "and only while still low"))
              (is (subsequence? frame out identity) "no colour changes without dimming"))))
        (when (not-any? #(not (t/blanked? %)) frame)
          (is (:dark? fit))
          (doseq [low? [true false]]
            (let [prev (assoc (record (if low? 10.0 30.0)) :low? low? :samples 5)]
              (is (= low? (:low? (fit-guard/smooth prev fit))) "a frame with no lit point never sets or clears low"))))))))

(defn- lit-as-before?
  [p]
  (or (>= (p 2) 1e-6) (>= (p 3) 1e-6) (>= (p 4) 1e-6)))

(defn- mask-as-before
  [frame]
  (let [frame (vec frame)
        n (count frame)
        mask (boolean-array n)
        same-place? (fn [p q]
                      (and (< (Math/abs (- (double (nth p 0)) (double (nth q 0)))) 1e-6)
                           (< (Math/abs (- (double (nth p 1)) (double (nth q 1)))) 1e-6)))
        corner? (fn [prev p next]
                  (let [ax (- (double (nth p 0)) (double (nth prev 0)))
                        ay (- (double (nth p 1)) (double (nth prev 1)))
                        bx (- (double (nth next 0)) (double (nth p 0)))
                        by (- (double (nth next 1)) (double (nth p 1)))]
                    (< (+ (* ax bx) (* ay by))
                       (* 0.7071 (Math/sqrt (+ (* ax ax) (* ay ay))) (Math/sqrt (+ (* bx bx) (* by by)))))))]
    (dotimes [i n]
      (let [p (nth frame i)]
        (aset mask i
              (boolean
               (or (not (lit-as-before? p))
                   (zero? i)
                   (= i (dec n))
                   (let [prev (nth frame (dec i))
                         next (nth frame (inc i))]
                     (or (not (lit-as-before? prev))
                         (not (lit-as-before? next))
                         (same-place? p prev)
                         (same-place? p next)
                         (corner? prev p next))))))))
    mask))

(defn- thinned-as-before
  [frame k]
  (let [frame (vec frame)
        mask (mask-as-before frame)
        lit? lit-as-before?
        runs (let [n (count frame)]
               (loop [i 0 run (transient []) runs (transient [])]
                 (if (= i n)
                   (persistent! (cond-> runs (pos? (count run)) (conj! (persistent! run))))
                   (if (lit? (nth frame i))
                     (recur (inc i) (if (aget ^booleans mask i) run (conj! run i)) runs)
                     (recur (inc i) (transient [])
                            (cond-> runs (pos? (count run)) (conj! (persistent! run))))))))
        shares (fn [k counts]
                 (let [total (reduce + counts)
                       base (mapv #(quot (* k %) total) counts)
                       rems (mapv #(rem (* k %) total) counts)
                       extra (set (take (- k (reduce + base))
                                        (sort-by (fn [i] [(- (long (rems i))) i]) (range (count counts)))))]
                   (into [] (map-indexed (fn [i b] (if (extra i) (inc b) b))) base)))
        total (reduce + (map count runs))
        k (min (long k) total)]
    (if (<= k 0)
      frame
      (let [gone (boolean-array (count frame))]
        (doseq [[run q] (map vector runs (shares k (mapv count runs)))
                :let [c (count run)]]
          (dotimes [j c]
            (when (> (quot (* (inc j) q) c) (quot (* j q) c))
              (aset gone (long (nth run j)) true))))
        (into [] (keep-indexed (fn [i p] (when-not (aget gone i) p))) frame)))))

(deftest thin-takes-out-the-points-it-did-test
  (let [rng (java.util.Random. 20261204)]
    (dotimes [_ 2000]
      (let [frame (random-frame rng)
            n (count frame)]
        (is (= (vec (mask-as-before frame)) (vec (fit-guard/keep-mask frame))) (str "the mask of " n " points"))
        (doseq [k [0 1 2 (quot n 7) (quot n 3) (quot n 2) n (* 2 n) (.nextInt rng (inc (* 2 n)))]]
          (is (= (thinned-as-before frame k) (fit-guard/thin frame k)) (str k " of " n " points")))))
    (is (= (thinned-as-before keeper-frame 2) (fit-guard/thin keeper-frame 2)) "the keeper frame")
    (is (= [] (fit-guard/thin [] 5)) "no points")
    (is (= (vec (repeat 4 (dark 0.0 0.0))) (fit-guard/thin (repeat 4 (dark 0.0 0.0)) 3)) "dark only: nothing to take")))

(deftest whole-and-tens-read-only-finite-numbers-test
  (is (= 30 (fit-guard/whole 29.6)))
  (is (= 30 (fit-guard/whole 30)))
  (is (= 1240 (fit-guard/tens 1236)))
  (is (= 1230 (fit-guard/tens 1234.9)))
  (doseq [bad [nil ##NaN ##Inf ##-Inf "30"]]
    (is (nil? (fit-guard/whole bad)) (pr-str bad))
    (is (nil? (fit-guard/tens bad)) (pr-str bad))))

(deftest guard-at-30000-pts-before-tuning-test
  (let [record (fn [n & fit] (:fit (apply guarded (points/lit-circle n) 30000 fit)))
        counts-of (fn [r] (mapv #(get r %) [:points-in :points :reduced-pct :dim-pct]))]
    (testing "scanner tuning's rows as the guard leaves them with no reserve: a budget of 1,500"
      (is (= [1400 1400 0.0 0.0] (counts-of (record 1400))))
      (is (close? (/ 30000.0 1400) (:guard-fps (record 1400))) "21.43 fps")
      (is (= [1500 1500 0.0 0.0] (counts-of (record 1500))))
      (is (close? 20.0 (:guard-fps (record 1500))))
      (is (= [3000 1800 40.0 0.0] (counts-of (record 3000))) "the floor, 60%")
      (is (close? (/ 30000.0 1800) (:guard-fps (record 3000))) "16.67 fps")
      (is (close? (* 100.0 (- 1.0 (/ 30000.0 1800 20.0))) (:dim-pct (record 3000 :dim? true))) "dims to 83.3%")
      (is (= [1600 1500 6.25 0.0] (counts-of (record 1600)))))
    (testing "recount of the 1,500 record to 1,502 sent: what was sent over what came in"
      (let [r (fit-guard/recount (record 1500) 1502)]
        (is (= [1500 1502 1502] [(:points-in r) (:points r) (:effect-points r)]))
        (is (close? (/ 30000.0 1502) (:guard-fps r)) "19.97 fps")
        (is (close? (/ -200.0 1500) (:reduced-pct r)))))))

(defn- guard-packed [^java.util.Random rng frame]
  (if (.nextBoolean rng)
    (frame/from-vectors frame)
    (frame/take (frame/from-vectors (conj frame [0.9 0.9 1.0 1.0 1.0])) (count frame))))

(defn- fg-cases
  [seed]
  (let [rng (java.util.Random. (long seed))]
    (vec (repeatedly 600
                     #(let [frame (random-frame rng)
                            packed (guard-packed rng frame)
                            n (count frame)
                            settings (fit-guard/settings {:min-fps (+ 5 (.nextInt rng 56))
                                                          :reduce-points? (< (.nextDouble rng) 0.85)
                                                          :point-floor (+ 0.3 (* 0.7 (.nextDouble rng)))
                                                          :dim? (.nextBoolean rng)
                                                          :dim-floor (+ 0.2 (* 0.8 (.nextDouble rng)))})
                            scan-rate (+ 1000 (.nextInt rng 99001))
                            ks [0 1 (quot n 3) n (.nextInt rng (inc (* 2 n)))]]
                        {:frame frame :packed packed :settings settings :scan-rate scan-rate :ks ks})))))

(defn- fg-digest
  [f {:keys [settings scan-rate ks]}]
  (let [{guarded :frame fit :fit} (fit-guard/guard f scan-rate settings)]
    [fit (points/frame-bits guarded) (identical? f guarded) (vec (fit-guard/keep-mask f))
     (mapv #(points/frame-bits (fit-guard/thin f %)) ks)]))

(defn- fg-summary
  [seed input]
  (let [digests (mapv #(fg-digest (input %) %) (fg-cases seed))]
    [(count digests) (hash digests)]))

(def ^:private fg-golden-file "test/laser_show/animation/fit_guard_golden.edn")

(defn record-fit-guard-golden!
  "Write fit_guard_golden.edn: the default seed's guard, keep-mask and thin
   of each case, hashed."
  []
  (with-open [w (io/writer fg-golden-file)]
    (binding [*out* w]
      (println ";; {:arch :seeds {seed [cases hash]}} of the fit guard's cases (laser-show.animation.fit-guard-test).")
      (pprint/pprint {:arch (System/getProperty "os.arch") :seeds {20261221 (fg-summary 20261221 :frame)}}))))

(deftest guard-as-recorded-test
  (let [{:keys [arch seeds]} (edn/read-string (slurp (io/resource "laser_show/animation/fit_guard_golden.edn")))]
    (if (= arch (System/getProperty "os.arch"))
      (doseq [[seed recorded] seeds]
        (is (= recorded (fg-summary seed :frame)) (str "seed " seed " guards otherwise than recorded"))
        (is (= recorded (fg-summary seed :packed)) (str "seed " seed ": a Frame guards otherwise than recorded")))
      (println (str "fit-guard: recorded on " arch ", not checked on " (System/getProperty "os.arch")
                    ": Math's sin and cos may differ in the last bit between CPUs")))))

(deftest packed-frames-guard-as-their-vectors-test
  (doseq [seed (walk/seeds "FIT_GUARD_FUZZ" [20261221])]
    (let [rng (java.util.Random. (long seed))]
      (dotimes [_ 600]
        (let [frame (random-frame rng)
              packed (guard-packed rng frame)
              before (points/frame-bits packed)
              n (count frame)
              settings (fit-guard/settings {:min-fps (+ 5 (.nextInt rng 56))
                                            :reduce-points? (< (.nextDouble rng) 0.85)
                                            :point-floor (+ 0.3 (* 0.7 (.nextDouble rng)))
                                            :dim? (.nextBoolean rng)
                                            :dim-floor (+ 0.2 (* 0.8 (.nextDouble rng)))})
              scan-rate (+ 1000 (.nextInt rng 99001))
              want (fit-guard/guard frame scan-rate settings)
              out (fit-guard/guard packed scan-rate settings)
              why (pr-str {:seed seed :n n :scan-rate scan-rate :settings settings})]
          (is (= (:fit want) (:fit out)) why)
          (is (= (points/frame-bits (:frame want)) (points/frame-bits (:frame out))) why)
          (is (= (pos? n) (frame/frame? (:frame out))) why)
          (when (identical? frame (:frame want))
            (is (identical? packed (:frame out)) why))
          (is (= (vec (fit-guard/keep-mask frame)) (vec (fit-guard/keep-mask packed))) why)
          (doseq [k [0 1 (quot n 3) n (.nextInt rng (inc (* 2 n)))]]
            (let [thinned (fit-guard/thin packed k)]
              (is (= (points/frame-bits (fit-guard/thin frame k)) (points/frame-bits thinned)) (str k " of " why))
              (is (= (pos? n) (frame/frame? thinned)) (str k " of " why))))
          (is (= before (points/frame-bits packed)) (str "the input as it was: " why)))))))
