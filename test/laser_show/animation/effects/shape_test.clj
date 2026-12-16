(ns laser-show.animation.effects.shape-test
  "Smart Size: Scale around the centre of the frame's lit content rather
   than the origin. Bend: an arch across the field, its ends kept. Corner
   Pin: a convex quad by its homography, at rest untouched."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.warp :as warp]))

(defn- lit [x y] [x y 1.0 1.0 1.0])

(defn- dark [x y] [x y 0.0 0.0 0.0])

(defn- xy-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [[ex ey] [ax ay]] (and (close? ex ax) (close? ey ay)))
                          expected actual))))

(defn- smart-size [frame params]
  (effects/apply-effect-chain frame {:effects [{:effect-id :smart-size :enabled? true :params params}]}))

(def ^:private off-centre-square
  [(dark 0.0 0.0)
   (lit 0.3 0.3) (lit 0.7 0.3) (lit 0.7 0.7) (lit 0.3 0.7)])

(deftest content-center-test
  (testing "the bounding box centre of the lit points, ignoring blanked travel"
    (let [[cx cy] (shape/content-center off-centre-square)]
      (is (close? 0.5 cx))
      (is (close? 0.5 cy))))
  (testing "all points when none is lit"
    (is (= [0.0 0.5] (shape/content-center [(dark -1.0 0.0) (dark 1.0 1.0)]))))
  (testing "an empty frame"
    (is (= [0.0 0.0] (shape/content-center [])))))

(deftest smart-size-scales-around-content-test
  (testing "halving shrinks the square towards its own centre, not the frame's"
    (is (xy-close? [[0.25 0.25] [0.4 0.4] [0.6 0.4] [0.6 0.6] [0.4 0.6]]
                   (smart-size off-centre-square {:x-scale 0.5 :y-scale 0.5}))))
  (testing "colours are kept"
    (is (= [0.0 0.0 0.0] (subvec (first (smart-size off-centre-square {:x-scale 0.5 :y-scale 0.5})) 2))))
  (testing "a centred frame scales as Scale does"
    (let [frame [(lit -0.5 -0.5) (lit 0.5 -0.5) (lit 0.5 0.5) (lit -0.5 0.5)]
          scale (effects/apply-effect-chain frame {:effects [{:effect-id :scale :enabled? true
                                                              :params {:x-scale 0.5 :y-scale 2.0}}]})]
      (is (xy-close? scale (smart-size frame {:x-scale 0.5 :y-scale 2.0})))))
  (testing "defaults leave the frame as it is"
    (is (xy-close? off-centre-square (smart-size off-centre-square {})))))

(deftest smart-size-in-a-chain-test
  (testing "effects after it get the scaled points"
    (let [out (effects/apply-effect-chain
               off-centre-square
               {:effects [{:effect-id :smart-size :enabled? true :params {:x-scale 0.5 :y-scale 0.5}}
                          {:effect-id :translate :enabled? true :params {:x -0.5 :y -0.5}}]})]
      (is (xy-close? [[-0.25 -0.25] [-0.1 -0.1] [0.1 -0.1] [0.1 0.1] [-0.1 0.1]] out)))))

(defn- bend [frame params]
  (effects/apply-effect-chain frame {:effects [{:effect-id :bend :enabled? true :params params}]}))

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
    (is (every? true? (map identical? frame (bend frame {}))) "the same points, none made")
    (is (every? true? (map identical? frame (bend frame {:amount 0.0 :squareness 0.0}))))))

(defn- pg-corner-pin [frame params]
  (effects/apply-effect-chain frame {:effects [{:id (random-uuid) :effect-id :corner-pin :enabled? true :params params}]}))

(def ^:private pg-keystone
  {:tl-x -0.5 :tl-y 1.0 :tr-x 0.5 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0})

(deftest corner-pin-keystone-test
  (testing "§ 7.2: a keystoned wall maps by its homography, so the diagonals cross at (0, 1/3)"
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
    (warp/apply-homography! h io)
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
