(ns laser-show.animation.effects.shape-test
  "Scale: around the field's centre, Y by X under Uniform, and with Smart Scale around
   the centre of the frame's lit content. Bend: an arch across the field, its ends
   kept. Warp: a surface through 4 × 4
   handles, long lit lines filled in. Corner Pin: a convex quad by its homography, at rest untouched. Reveal: a
   window along the drawn path, its hidden part dark. Clip: a rectangle kept inside
   or outside, cut at its edges."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.types :as t]
            [laser-show.animation.warp :as warp]))

(defn- lit [x y] [x y 1.0 1.0 1.0])

(defn- dark [x y] [x y 0.0 0.0 0.0])

(defn- xy-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [[ex ey] [ax ay]] (and (close? ex ax) (close? ey ay)))
                          expected actual))))

(defn- itself?
  [points effect-id params]
  (let [f (frame/from-vectors points)]
    (identical? f (effects/apply-effect-chain f {:effects [{:effect-id effect-id :enabled? true :params params}]}))))

(defn- unchanged?
  [points effect-id params]
  (let [f (frame/from-vectors points)]
    (= (points/frame-bits f)
       (points/frame-bits (effects/apply-effect-chain f {:effects [{:effect-id effect-id :enabled? true :params params}]})))))

(defn- scale [frame params]
  (points/run-chain frame {:effects [{:effect-id :scale :enabled? true :params params}]}))

(defn- smart-scale [frame params]
  (scale frame (assoc params :smart? true)))

(def ^:private off-centre-square
  [(dark 0.0 0.0)
   (lit 0.3 0.3) (lit 0.7 0.3) (lit 0.7 0.7) (lit 0.3 0.7)])

(deftest content-center-test
  (testing "the bounding box centre of the lit points, ignoring blanked travel"
    (let [[cx cy] (shape/content-center (frame/from-vectors off-centre-square))]
      (is (close? 0.5 cx))
      (is (close? 0.5 cy))))
  (testing "all points when none is lit"
    (is (= [0.0 0.5] (shape/content-center (frame/from-vectors [(dark -1.0 0.0) (dark 1.0 1.0)])))))
  (testing "an empty frame"
    (is (= [0.0 0.0] (shape/content-center [])))))

(deftest scale-around-the-field-or-the-content-test
  (doseq [[pt params out] [[(lit 0.5 0.2) {:x-scale 2.0 :y-scale 0.5} [1.0 0.1]]
                           [(lit 0.5 0.2) {:x-scale 2.0 :y-scale 0.5 :uniform? true} [1.0 0.4]]
                           [(lit 0.5 0.2) {:x-scale 2.0 :y-scale 0.5 :uniform? "yes"} [1.0 0.1]]]]
    (is (xy-close? [out] (scale [pt] params)) (pr-str params)))
  (is (xy-close? [[0.25 0.25] [0.4 0.4]] (take 2 (smart-scale off-centre-square {:x-scale 0.5 :y-scale 2.0 :uniform? true})))
      "Smart Scale and Uniform together: the content's corner halfway to its centre on both axes")
  (is (xy-close? (scale off-centre-square {:x-scale 0.5 :y-scale 0.5})
                 (scale off-centre-square {:x-scale 0.5 :y-scale 0.5 :smart? "true"}))
      "a flag holds only true: any other value is off"))

(deftest smart-scale-scales-around-content-test
  (testing "halving shrinks the square towards its own centre, not the frame's"
    (is (xy-close? [[0.25 0.25] [0.4 0.4] [0.6 0.4] [0.6 0.6] [0.4 0.6]]
                   (smart-scale off-centre-square {:x-scale 0.5 :y-scale 0.5}))))
  (testing "colours are kept"
    (is (= [0.0 0.0 0.0] (subvec (first (smart-scale off-centre-square {:x-scale 0.5 :y-scale 0.5})) 2))))
  (testing "a centred frame scales as it does without Smart Scale"
    (let [frame [(lit -0.5 -0.5) (lit 0.5 -0.5) (lit 0.5 0.5) (lit -0.5 0.5)]]
      (is (xy-close? (scale frame {:x-scale 0.5 :y-scale 2.0}) (smart-scale frame {:x-scale 0.5 :y-scale 2.0})))))
  (testing "defaults leave the frame as it is"
    (is (xy-close? off-centre-square (smart-scale off-centre-square {})))))

(deftest smart-scale-in-a-chain-test
  (testing "effects after it get the scaled points"
    (let [out (points/run-chain
               off-centre-square
               {:effects [{:effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 0.5 :smart? true}}
                          {:effect-id :translate :enabled? true :params {:x -0.5 :y -0.5}}]})]
      (is (xy-close? [[-0.25 -0.25] [-0.1 -0.1] [0.1 -0.1] [0.1 0.1] [-0.1 0.1]] out)))))

(defn- bend [frame params]
  (points/run-chain frame {:effects [{:effect-id :bend :enabled? true :params params}]}))

(deftest bend-moves-points-along-an-arch-test
  (doseq [[pt params out] [[(lit 0.0 0.0) {:amount 0.5} [0.0 0.5]]
                           [(lit 0.5 0.2) {:amount 0.5} [0.5 0.575]]
                           [(lit -0.5 0.2) {:amount 0.5} [-0.5 0.575]]
                           [(lit 1.0 0.0) {:amount 2.0} [1.0 0.0]]
                           [(lit 0.5 0.0) {:amount -1.0} [0.5 -0.75]]
                           [(lit 0.5 0.0) {:squareness 1.0} [0.6875 0.0]]
                           [(lit -0.5 0.0) {:squareness -1.0} [-0.3125 0.0]]]]
    (is (xy-close? [out] (bend [pt] params)) (pr-str pt params))))

(deftest bend-reads-a-per-point-amount-where-the-point-was-test
  (is (xy-close? [[0.0 0.5] [0.5 0.5625]]
                 (bend [(lit 0.0 0.0) (lit 0.5 0.0)] {:amount {:type :pos-x :min 0.0 :max 1.0 :active? true}}))
      "Amount from the point's own x: 0.5 at the middle, 0.75 at x = 0.5"))

(deftest bend-keeps-colours-and-the-order-across-the-field-test
  (let [line (mapv #(lit (- (/ % 50.0) 1.0) 0.0) (range 101))]
    (doseq [s [-1.0 -0.5 0.0 0.625 1.0]]
      (let [xs (map first (bend line {:amount 0.75 :squareness s}))]
        (is (apply <= xs) (str "squareness " s " never folds the line back"))
        (is (= [-1.0 1.0] [(first xs) (last xs)]) "its ends stay where they were")))
    (is (every? #(= [1.0 1.0 1.0] (subvec % 2)) (bend line {:amount 0.5 :squareness 0.5})))))

(deftest bend-at-its-defaults-passes-points-through-test
  (let [frame [(lit 0.3 0.4) (dark -0.9 0.1)]]
    (is (itself? frame :bend {}) "the frame itself, no point made")
    (is (itself? frame :bend {:amount 0.0 :squareness 0.0}))))

(defn- warped [frame params]
  (points/run-chain frame {:effects [{:effect-id :warp :enabled? true :params params}]}))

(deftest warp-at-rest-passes-points-through-test
  (let [frame [(lit 0.3 0.4) (dark -0.9 0.1) (lit 0.9 0.9)]]
    (is (itself? frame :warp {}) "the frame itself, no point made")
    (is (itself? frame :warp warp/handle-identity))
    (is (itself? frame :warp {:x-1-1 ##NaN}))))

(deftest warp-curves-a-long-lit-line-test
  (let [arch (into {} (for [i [1 2] j (range 4)
                            :let [k (warp/handle-key :y i j)]]
                        [k (+ (warp/handle-identity k) (/ 4.0 9.0))]))
        out (warped [(dark -1.0 0.0) (lit 1.0 0.0)] arch)]
    (is (< 20 (count out)) "points added along the line")
    (is (every? (fn [[x y]] (points/numbers-within? 1e-9 [(* 0.5 (- 1.0 (* x x)))] [y])) out) "each on the arch")
    (is (= [0.0 0.0 0.0] (subvec (first out) 2)))
    (is (every? #(= [1.0 1.0 1.0] (subvec % 2)) (rest out)))))

(deftest warp-leaves-a-blanked-move-alone-test
  (is (= 2 (count (warped [(lit -1.0 -1.0) (dark 1.0 1.0)] {:x-0-0 -0.5})))))

(deftest warp-holds-a-loaded-handle-to-its-range-test
  (let [frame [(lit -1.0 -1.0) (lit 0.2 -0.4)]]
    (is (= (warped frame {:x-0-0 -2.0}) (warped frame {:x-0-0 -9})))))

(deftest warp-reads-a-per-point-handle-test
  (let [frame [(lit -1.0 -1.0) (lit 0.9 -1.0)]
        handle {:type :pos-x :min -0.5 :max 0.5 :active? true}
        out (warped frame {:y-0-0 handle})]
    (is (< 10 (count out)))
    (is (points/numbers-within? 1e-9 [-1.0 -0.5] (subvec (first out) 0 2)) "at the left edge the handle is at -0.5")
    (is (= (warped frame {:y-0-0 -1.2})
           (warped frame {:y-0-0 (assoc handle :min -1.2 :max -1.2)})) "one value at every point draws as that number")))

(deftest warp-spreads-an-index-modulator-over-the-added-points-test
  (let [out (warped [(lit 1.0 -1.0) (lit -1.0 -1.0)]
                    {:y-0-0 {:type :point-index :min -1.0 :max -0.5 :active? true}})]
    (is (points/numbers-within? 1e-9 [-1.0 -0.5] (subvec (last out) 0 2)) "the last of the added points is the wave's end")
    (is (points/numbers-within? 1e-9 [1.0 -1.0] (subvec (first out) 0 2)))))

(defn- pg-corner-pin [frame params]
  (points/run-chain frame {:effects [{:id (random-uuid) :effect-id :corner-pin :enabled? true :params params}]}))

(def ^:private pg-keystone
  {:tl-x -0.5 :tl-y 1.0 :tr-x 0.5 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0})

(deftest corner-pin-keystone-test
  (testing "a keystoned wall maps by its homography, so the diagonals cross at (0, 1/3)"
    (let [ins [[0.0 0.0] [1.0 0.0] [0.5 0.5] [-0.5 -0.5] [-1.0 -1.0]]
          outs [[0.0 0.3333] [0.6667 0.3333] [0.2857 0.7143] [-0.4 -0.2] [-1.0 -1.0]]
          out (pg-corner-pin (mapv #(conj % 1.0 0.5 0.0) ins) pg-keystone)]
      (is (= 5 (count out)))
      (doseq [[e a] (map vector outs out)]
        (is (points/numbers-within? 1e-4 e (subvec a 0 2))))
      (is (every? #(= [1.0 0.5 0.0] (subvec % 2)) out) "colours kept")))
  (testing "a dart isn't convex: bilinear, as before"
    (is (points/numbers-within? 1e-12 [-0.3 -0.375]
                  (subvec (first (pg-corner-pin [[0.0 0.0 1.0 1.0 1.0]] (assoc shape/corner-pin-identity :tr-x -0.2 :tr-y -0.5))) 0 2)))))

(deftest corner-pin-at-rest-passes-points-through-test
  (let [frame [[0.3 -0.2 1.0 1.0 1.0] [-1.0 1.0 0.0 0.0 0.0] [0.123456789 0.987654321 0.2 0.3 0.4]]]
    (is (= frame (pg-corner-pin frame {})))
    (is (= frame (pg-corner-pin frame shape/corner-pin-identity)))
    (is (= frame (pg-corner-pin frame (update-vals shape/corner-pin-identity long))) "the corners as whole numbers")))

(deftest corner-pin-per-point-corner-test
  (testing "a per-point corner (Position X) solves each point's quad"
    (let [frame [[0.0 0.0 1.0 1.0 1.0] [1.0 1.0 1.0 1.0 1.0] [0.5 -0.5 1.0 1.0 1.0]]
          out (pg-corner-pin frame (assoc pg-keystone :tr-x {:type :pos-x :min 0.0 :max 1.0}))]
      (doseq [[[x y] o] (map vector frame out)
              :let [constant (pg-corner-pin [[x y 1.0 1.0 1.0]] (assoc pg-keystone :tr-x (/ (+ x 1.0) 2.0)))]]
        (is (points/numbers-within? 1e-12 (subvec (first constant) 0 2) (subvec o 0 2)) (pr-str [x y])))))
  (testing "a per-point corner that is the same everywhere draws as the constant one"
    (let [frame (mapv (fn [i] [(- (/ i 5.0) 1.0) (- 1.0 (/ i 7.0)) 1.0 1.0 1.0]) (range 11))]
      (is (every? true? (map #(points/numbers-within? 1e-12 %1 %2)
                             (pg-corner-pin frame pg-keystone)
                             (pg-corner-pin frame (assoc pg-keystone :tr-x {:type :pos-x :min 0.5 :max 0.5}))))))))
(defn- reveal [frame params]
  (points/run-chain frame {:effects [{:effect-id :reveal :enabled? true :params params}]}))

(def ^:private l5 (mapv #(lit % 0.0) [-1.0 -0.5 0.0 0.5 1.0]))

(defn- reveal-shown [frame]
  (mapv (fn [[x y :as pt]] [x y (not (t/blanked? pt))]) frame))

(defn- shown-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [[ex ey el] [ax ay al]] (and (close? ex ax) (close? ey ay) (= el al)))
                          expected actual))))

(deftest reveal-cuts-a-line-at-start-and-end-test
  (doseq [[params expected] [[{:end 0.5} [[-1.0 0.0 true] [-0.5 0.0 true] [0.0 0.0 true] [0.5 0.0 false] [1.0 0.0 false]]]
                             [{:end 0.6} [[-1.0 0.0 true] [-0.5 0.0 true] [0.0 0.0 true] [0.2 0.0 true] [1.0 0.0 false]]]
                             [{:start 0.3} [[-1.0 0.0 false] [-0.4 0.0 false] [0.0 0.0 true] [0.5 0.0 true] [1.0 0.0 true]]]
                             [{:start 0.55 :end 0.6} [[-1.0 0.0 false] [-0.5 0.0 false] [0.1 0.0 false] [0.2 0.0 true] [1.0 0.0 false]]]
                             [{:start 0.6 :end 0.3} [[-1.0 0.0 false] [-0.5 0.0 false] [0.0 0.0 false] [0.5 0.0 false] [1.0 0.0 false]]]]]
    (is (shown-close? expected (reveal-shown (reveal l5 params))) (pr-str params)))
  (testing "a cut point keeps its own colour"
    (is (= [1.0 1.0 1.0] (subvec (nth (reveal l5 {:end 0.6}) 3) 2)))))

(deftest reveal-offset-wraps-round-the-path-test
  (is (shown-close? [[-1.0 0.0 true] [-0.5 0.0 true] [0.0 0.0 false] [0.5 0.0 false] [1.0 0.0 true]]
                    (reveal-shown (reveal l5 {:start 0.0 :end 0.5 :offset 0.75}))))
  (is (shown-close? (reveal-shown (reveal l5 {:start 0.0 :end 0.5 :offset 0.75}))
                    (reveal-shown (reveal l5 {:start 0.0 :end 0.5 :offset -0.25})))
      "a negative offset wraps the same way")
  (testing "a gap shorter than one segment is drawn whole"
    (is (shown-close? (reveal-shown l5) (reveal-shown (reveal l5 {:start 0.0 :end 0.95 :offset 0.6}))))))

(def ^:private two-lines
  (frame/->vectors (frames/concatenate-frames [(frame/from-vectors l5)
                                               (frame/from-vectors (mapv (fn [[x _ r g b]] [x 0.5 r g b]) l5))])))

(deftest reveal-along-each-stroke-test
  (let [shown (reveal-shown (reveal two-lines {:end 0.5 :along :stroke}))]
    (is (= 12 (count shown)))
    (is (shown-close? [[-1.0 0.0 true] [-0.5 0.0 true] [0.0 0.0 true] [0.5 0.0 false] [1.0 0.0 false]] (subvec shown 0 5)))
    (is (shown-close? [[-1.0 0.5 true] [-0.5 0.5 true] [0.0 0.5 true] [0.5 0.5 false] [1.0 0.5 false]] (subvec shown 7 12))))
  (testing "along the whole frame, half its drawn length is the first line"
    (is (shown-close? (reveal-shown (mapv (fn [p] [(p 0) (p 1) 0.0 0.0 0.0]) (subvec two-lines 5)))
                      (reveal-shown (subvec (reveal two-lines {:end 0.5}) 5))))
    (is (= (subvec two-lines 0 5) (subvec (reveal two-lines {:end 0.5}) 0 5)))))

(deftest reveal-of-dots-counts-points-test
  (let [fan (vec (mapcat (fn [x] [(dark x 0.5) (lit x 0.5) (lit x 0.5)]) [-0.75 -0.25 0.25 0.75]))
        shown (reveal-shown (reveal fan {:end 0.5}))]
    (is (= [true true true true false false false false]
           (into [] (keep-indexed (fn [i [_ _ shown?]] (when (pos? (mod i 3)) shown?))) shown)))
    (is (= (mapv #(subvec % 0 2) fan) (mapv #(subvec % 0 2) shown)) "nothing moves")))

(deftest reveal-at-its-defaults-is-the-frame-test
  (doseq [params [{} {:start 0.0 :end 1.0 :offset 0.4} {:along :stroke}]]
    (let [f (frame/from-vectors two-lines)]
      (is (identical? f (effects/apply-effect-chain f {:effects [{:effect-id :reveal :enabled? true :params params}]}))
          (pr-str params)))))

(deftest reveal-never-lights-a-dark-point-test
  (let [rng (java.util.SplittableRandom. 20261215)
        rand-pt #(let [x (- (* 2.0 (.nextDouble rng)) 1.0) y (- (* 2.0 (.nextDouble rng)) 1.0)]
                   (if (zero? (.nextInt rng 3)) (dark x y) (lit x y)))]
    (dotimes [_ 300]
      (let [frame (vec (repeatedly (.nextInt rng 30) rand-pt))
            params {:start (.nextDouble rng) :end (.nextDouble rng) :offset (- (* 2.0 (.nextDouble rng)) 1.0)
                    :along (if (.nextBoolean rng) :frame :stroke)}
            out (reveal frame params)]
        (is (= (count frame) (count out)) (pr-str frame params))
        (is (every? true? (map (fn [in o] (or (not (t/blanked? in)) (t/blanked? o))) frame out))
            (pr-str frame params))))))

(deftest reveal-reads-bad-numbers-as-defaults-test
  (is (itself? l5 :reveal {:end ##NaN :start "x" :offset ##Inf :along "y"}))
  (is (shown-close? (reveal-shown (reveal l5 {:end 0.5}))
                    (reveal-shown (reveal l5 {:end 0.5 :start ##-Inf}))))
  (is (shown-close? (reveal-shown (reveal l5 {:end 1.0}))
                    (reveal-shown (reveal l5 {:end 7.0}))) "past its range is its end"))


(deftest corner-pin-holds-a-loaded-corner-test
  (let [frame [[0.3 -0.2 1.0 1.0 1.0] [0.9 0.9 1.0 0.0 0.0] [-0.5 0.4 0.0 1.0 0.0]]]
    (testing "a NaN corner from a file is that corner at rest, not a dark frame"
      (is (= frame (pg-corner-pin frame {:tl-x ##NaN})))
      (is (= (pg-corner-pin frame (assoc pg-keystone :tl-x -1.0))
             (pg-corner-pin frame (assoc pg-keystone :tl-x ##NaN)))))
    (testing "a plain number past -2..2 is held to it"
      (is (= (pg-corner-pin frame (assoc pg-keystone :tr-x 2.0))
             (pg-corner-pin frame (assoc pg-keystone :tr-x 5.0))))
      (is (= (pg-corner-pin frame (assoc pg-keystone :bl-y -2.0))
             (pg-corner-pin frame (assoc pg-keystone :bl-y -40)))))))

(defn- pg-homography-at
  [corners x y]
  (let [c (warp/corner-array corners) h (double-array 8) io (double-array [x y])]
    (warp/solve-homography! c h)
    (warp/apply-homography! c h io)
    (vec io)))

(deftest corner-pin-never-mixes-the-maps-in-a-frame-test
  (let [frame (mapv (fn [i] (let [x (- (/ i 5.0) 1.0)] [x (* 0.5 x) 1.0 1.0 1.0])) (range 11))
        tr-x {:type :pos-x :min -1.4 :max 1.0}
        tr-x-at #(+ -1.4 (* 2.4 (/ (+ % 1.0) 2.0)))]
    (testing "the first point's quad convex (TR at 1.0): every point by its own quad's homography, the non-convex ones too"
      (let [frame (vec (rseq frame))
            out (pg-corner-pin frame (assoc pg-keystone :tl-x -1.0 :tr-x tr-x))]
        (is (some #(not (warp/convex? (assoc pg-keystone :tl-x -1.0 :tr-x (tr-x-at (first %))))) frame) "some points' quads aren't convex")
        (doseq [[[x y] o] (map vector frame out)
                :let [[ex ey] (pg-homography-at (assoc pg-keystone :tl-x -1.0 :tr-x (tr-x-at x)) x y)]]
          (is (points/numbers-within? 1e-9 (mapv #(Math/clamp (double %) -1.0 1.0) [ex ey]) (subvec o 0 2)) (pr-str [x y])))))
    (testing "the first point's quad not convex (TR at -1.4, TL at 0): every point blended, the convex ones too"
      (let [corners (assoc pg-keystone :tl-x 0.0)
            out (pg-corner-pin frame (assoc corners :tr-x tr-x))]
        (is (some #(warp/convex? (assoc corners :tr-x (tr-x-at (first %)))) frame) "some points' quads are convex")
        (doseq [[[x y] o] (map vector frame out)
                :let [[ex ey] (warp/quad-xy {:kind :bilinear :corners (assoc corners :tr-x (tr-x-at x))} x y)]]
          (is (points/numbers-within? 1e-9 (mapv #(Math/clamp (double %) -1.0 1.0) [ex ey]) (subvec o 0 2)) (pr-str [x y])))))))

(deftest corner-pin-never-draws-a-non-finite-point-test
  (testing "registry-property-test seed 96, shrunk: at TR the point's quad folds (TL = BL), so its homography divides 0 by 0"
    (let [ctx {:accumulated-beats 1.3436406640667968 :accumulated-ms 503.8652490250488 :phase-offset -0.40121871741805815
               :effective-beats 0.9424219466487387 :time-ms 503.8652490250488 :bpm 160.0 :pulses {} :input-values {}}
          pin {:effect-id :corner-pin :enabled? true :clamp-after? false
               :params {:tl-x 2.0 :tl-y 2.0 :tr-x -0.8499468296220725 :tr-y 1.127362472206893 :bl-x 2.0
                        :bl-y {:min -1.2335949008233769 :max 3.7670036342574402 :type :pos-y :active? true}
                        :br-x 0.3513616506259605 :br-y -0.11418394314426905}}
          out (points/run-chain [[-0.7717303447617292 -0.015432922522071735 1.0 0.4970558580484199 0.0] [1.0 1.0 0.0 0.0 0.0]]
                                          {:effects [pin]} ctx)]
      (is (every? #(Double/isFinite %) (mapcat #(subvec % 0 2) out)) (pr-str out))
      (is (points/numbers-within? 1e-12 [-0.8499468296220725 1.0] (subvec (second out) 0 2))
          "that point blends instead: TR's own corner, clamped at the chain's end")))
  (testing "registry-property-test seed 197, shrunk"
    (let [ctx {:accumulated-beats 53.453237337066554 :accumulated-ms 160359.71201119965 :phase-offset 0.3790595493985487
               :effective-beats 53.8322968864651 :time-ms 160359.71201119965 :bpm 20.0
               :pulses {:zone-step {:count 3 :beats 5.619396655309446 :ms 2809.6983276547235 :held? false :since-release nil
                                    :recent [5.619396655309446 8.83965046272345 10.653875691345316]}}
               :input-values {[:midi 1 63] 0.9028610367637031}}
          pin {:effect-id :corner-pin :enabled? true :clamp-after? false
               :params {:tl-x -2.0
                        :tl-y {:active? true :min 0.0 :restart-on :zone-step :loop-mode :loop :time-unit :seconds
                               :phase 0.9957526637671368 :type :sine :max 7.59553891106766 :once-periods 4.0625 :period 8.03125}
                        :tr-x {:source :hit :min 2.9064234836920377 :max 10.0 :rise 0.525 :fall 0.5900579455038729
                               :type :energy :active? false :value 6.453211741846019}
                        :tr-y {:min 0.0 :max 5.132973008322903 :wrap? false :type :point-index :active? true}
                        :bl-x 1.4106382559106883
                        :bl-y {:min 4.148677288901119 :max 9.992557815878975 :type :pos-x :active? true}
                        :br-x 2.0
                        :br-y {:channel 1 :cc 63 :min 4.5128695154490615 :max -3.5808269153260923 :type :midi :active? true}}}
          out (points/run-chain [[0.5320424733651932 0.4976258949413257 0.28351078473389923 0.76781157920613 1.0]
                                           [-0.9623367913252687 -1.0 0.0 0.0 0.0]]
                                          {:effects [pin]} ctx)]
      (is (every? #(Double/isFinite %) (mapcat #(subvec % 0 2) out)) (pr-str out)))))

(defn- clip [frame params]
  (points/run-chain frame {:effects [{:effect-id :clip :enabled? true :params params}]}))

(def ^:private l2 [(lit -0.5 0.0) (lit 0.5 0.0)])

(deftest clip-keeps-the-inside-and-cuts-at-its-edges-test
  (doseq [[params expected] [[{:x-max 0.0} [[-0.5 0.0 true] [0.0 0.0 true] [0.5 0.0 false]]]
                             [{:x-min -0.25 :x-max 0.25} [[-0.5 0.0 false] [-0.25 0.0 false] [0.25 0.0 true] [0.5 0.0 false]]]
                             [{:x-min 0.0} [[-0.5 0.0 false] [0.0 0.0 false] [0.5 0.0 true]]]
                             [{:y-min 0.5} [[-0.5 0.0 false] [0.5 0.0 false]]]
                             [{:x-min 0.5 :x-max -0.5} [[-0.5 0.0 false] [0.5 0.0 false]]]]]
    (is (shown-close? expected (reveal-shown (clip l2 params))) (pr-str params)))
  (testing "a cut point keeps the colour of the point its segment arrives at"
    (is (= [0.2 0.4 0.6] (subvec (nth (clip [(lit -0.5 0.0) [0.5 0.0 0.2 0.4 0.6]] {:x-max 0.0}) 1) 2))))
  (testing "a segment through the rectangle and out again is cut at both edges"
    (is (shown-close? [[-0.5 -0.5 false] [-0.25 -0.25 false] [0.25 0.25 true] [0.5 0.5 false]]
                      (reveal-shown (clip [(lit -0.5 -0.5) (lit 0.5 0.5)] {:x-min -0.25 :x-max 0.25 :y-min -0.9 :y-max 0.9})))))
  (testing "the rectangle is closed: a point on its edge is kept"
    (is (= [(lit 0.5 0.0)] (clip [(lit 0.5 0.0)] {:x-max 0.5}))))
  (testing "a dot (lit where the beam already is) is kept or dark by where it is"
    (let [fan [(dark -0.5 0.0) (lit -0.5 0.0) (dark 0.5 0.0) (lit 0.5 0.0)]]
      (is (= [(dark -0.5 0.0) (dark -0.5 0.0) (dark 0.5 0.0) (lit 0.5 0.0)] (clip fan {:x-min 0.0}))))))

(deftest clip-outside-keeps-what-inside-hides-test
  (is (shown-close? [[-0.5 0.0 true] [-0.25 0.0 true] [0.25 0.0 false] [0.5 0.0 true]]
                    (reveal-shown (clip l2 {:x-min -0.25 :x-max 0.25 :mode :outside}))))
  (is (shown-close? [[-0.5 0.0 false] [0.0 0.0 false] [0.5 0.0 true]]
                    (reveal-shown (clip l2 {:x-max 0.0 :mode :outside}))))
  (testing "a rectangle with no inside hides nothing"
    (doseq [params [{:x-min 0.5 :x-max -0.5 :mode :outside} {:y-min 0.2 :y-max 0.1 :mode :outside}]]
      (is (itself? l5 :clip params) (pr-str params))))
  (testing "a zero-width rectangle hides only a point on it"
    (is (shown-close? [[-0.5 0.0 true] [0.5 0.0 true]] (reveal-shown (clip l2 {:x-min 0.0 :x-max 0.0 :mode :outside}))))
    (is (= [(dark 0.0 0.0)] (clip [(lit 0.0 0.0)] {:x-min 0.0 :x-max 0.0 :mode :outside})))))

(deftest clip-at-its-defaults-is-the-frame-test
  (doseq [params [{} {:x-min -2.0 :x-max 2.0 :y-min -2.0 :y-max 2.0} {:mode :inside}]]
    (is (unchanged? two-lines :clip params) (pr-str params))))

(defn- clip-kept?
  [{:keys [x-min x-max y-min y-max mode]} x y eps]
  (let [in? (and (<= (- x-min eps) x (+ x-max eps)) (<= (- y-min eps) y (+ y-max eps)))
        interior? (and (< (+ x-min eps) x (- x-max eps)) (< (+ y-min eps) y (- y-max eps)))]
    (if (= :outside mode) (not interior?) in?)))

(defn- clip-in-order?
  [frame out]
  (loop [frame (seq frame) out (seq out)]
    (cond
      (empty? frame) true
      (empty? out) false
      (let [[x y :as pt] (first frame) [ox oy :as o] (first out)]
        (and (== x ox) (== y oy) (or (= pt o) (t/blanked? o))))
      (recur (rest frame) (rest out))
      :else (recur frame (rest out)))))

(deftest clip-never-lights-outside-what-it-keeps-test
  (let [rng (java.util.SplittableRandom. 20261216)
        coord #(- (* 3.0 (.nextDouble rng)) 1.5)
        rand-pt #(let [x (coord) y (coord)] (if (zero? (.nextInt rng 3)) (dark x y) (lit x y)))
        bound #(- (* 4.0 (.nextDouble rng)) 2.0)]
    (dotimes [_ 300]
      (let [frame (vec (repeatedly (.nextInt rng 30) rand-pt))
            params {:x-min (bound) :x-max (bound) :y-min (bound) :y-max (bound)
                    :mode (if (.nextBoolean rng) :inside :outside)}
            out (clip frame params)
            msg (pr-str frame params)]
        (is (<= (count frame) (count out) (* 3 (count frame))) msg)
        (is (clip-in-order? frame out) (str "each point in order, at its place, as it was or dark " msg))
        (doseq [i (range (count out))
                :let [[qx qy :as q] (nth out i)]
                :when (not (t/blanked? q))]
          (if (zero? i)
            (is (clip-kept? params qx qy 1e-9) msg)
            (let [[px py] (nth out (dec i))]
              (doseq [f (range 0.0 1.0001 0.125)]
                (is (clip-kept? params (+ px (* f (- qx px))) (+ py (* f (- qy py))) 1e-9)
                    (str "lit segment " i " leaves what it keeps " msg))))))))))

(deftest clip-reads-bad-numbers-as-defaults-test
  (is (unchanged? l5 :clip {:x-min ##NaN :x-max "x" :y-min ##-Inf :y-max nil :mode "y"}))
  (is (= (clip l2 {:x-max 0.0}) (clip l2 {:x-max 0.0 :x-min ##Inf})))
  (is (= (clip l2 {:x-max 2.0 :x-min -0.25}) (clip l2 {:x-max 7.0 :x-min -0.25})) "past its range is its end"))

(deftest clip-cuts-no-segment-from-a-point-that-is-not-finite-test
  (doseq [bad [##NaN ##Inf ##-Inf]
          [params kept] [[{:x-max 0.0} (dark 0.5 0.0)] [{:x-max 0.0 :mode :outside} (lit 0.5 0.0)]]]
    (let [out (clip [(lit -0.5 0.0) [bad 0.0 1.0 1.0 1.0] (lit 0.5 0.0)] params)]
      (is (= kept (last out)) (str "after x " bad ", the point is a dot, kept or dark by where it is " (pr-str params))))))

(deftest clip-keyframes-move-the-rectangle-test
  (let [at-beat #(cue-timing/get-cue-timing-context {:accumulated-beats % :accumulated-ms (* 500.0 %) :phase-offset 0.0} 120.0)
        keyed (fn [mode]
                {:effect-id :clip :enabled? true :params {}
                 :keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                      :edge-behavior :clamp :normalize? true
                                      :keyframes [{:position 0.0 :params {:x-max 1.0 :mode mode}}
                                                  {:position 1.0 :params {:x-max 0.0 :mode mode}}]}})
        run #(points/run-chain l5 {:effects [(keyed %1)]} (at-beat %2))]
    (is (= (points/frame-bits l5) (points/frame-bits (run :inside 0.0))) "at its first key it keeps the whole line")
    (is (shown-close? [[-1.0 0.0 true] [-0.5 0.0 true] [0.0 0.0 true] [0.5 0.0 true] [0.75 0.0 true] [1.0 0.0 false]]
                      (reveal-shown (run :inside 1.0)))
        "a quarter of the way, x-max is 0.75")
    (is (shown-close? [[-1.0 0.0 false] [-0.5 0.0 false] [0.0 0.0 false] [0.5 0.0 false] [0.75 0.0 false] [1.0 0.0 true]]
                      (reveal-shown (run :outside 1.0)))
        "the keyframes' mode holds")))

(defn- per-point-trig [frame angle clamp?]
  (mapv (fn [pt]
          (let [x (double (pt t/X))
                y (double (pt t/Y))
                radians (Math/toRadians (double angle))
                cos-a (Math/cos radians)
                sin-a (Math/sin radians)]
            [(t/bound-xy (- (* x cos-a) (* y sin-a)) clamp?) (t/bound-xy (+ (* x sin-a) (* y cos-a)) clamp?)
             (pt t/R) (pt t/G) (pt t/B)]))
        frame))

(defn- rotate-directly [frame angle clamp?]
  (points/run-factory (effects/get-effect :rotation) {:angle angle} (frame/from-vectors frame) {:time-ms 0.0 :bpm 120.0}
                      {:point-count (count frame) :clamp-after? clamp?}))

(defn- random-coordinate [^java.util.Random rng]
  (case (.nextInt rng 12)
    0 ##NaN
    1 ##Inf
    2 ##-Inf
    3 -0.0
    4 (* 4.0 (- (.nextDouble rng) 0.5))
    (- (* 2.0 (.nextDouble rng)) 1.0)))

(defn- random-angle [^java.util.Random rng]
  (case (.nextInt rng 10)
    0 ##NaN
    1 ##Inf
    2 -0.0
    3 0.0
    4 90.0
    (* 1440.0 (- (.nextDouble rng) 0.5))))

(deftest rotation-hoist-matches-per-point-trig-test
  (let [rng (java.util.Random. 20261219)]
    (dotimes [_ 200]
      (let [frame (vec (repeatedly (inc (.nextInt rng 40))
                                   #(vector (random-coordinate rng) (random-coordinate rng) 1.0 0.5 0.0)))
            angle (random-angle rng)
            clamp? (.nextBoolean rng)
            expected (points/frame-bits (per-point-trig frame angle clamp?))]
        (is (= (if (zero? angle)
                 (points/frame-bits (if clamp? (mapv (fn [[x y r g b]] [(t/bound-xy x true) (t/bound-xy y true) r g b]) frame) frame))
                 expected)
               (points/frame-bits (rotate-directly frame angle clamp?)))
            (str "a constant angle " angle " (at 0 only the clamp), clamp? " clamp? ", on " (pr-str frame)))
        (is (= expected (points/frame-bits (with-redefs [effects/make-param-resolver (fn [& _] (fn [_ _ _] angle))]
                                         (rotate-directly frame angle clamp?))))
            (str "a per-point angle " angle))))))
