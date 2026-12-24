(ns laser-show.animation.warp-test
  "The projection maths: Lens's fitted radial map, a quad's homography
   (bilinear when it isn't convex), Grid Warp's mesh, and subdivide-moving
   adding points along long lit lines."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.warp :as warp]
            [laser-show.test-support.points :as points]))

(deftest lens-fits-the-field-test
  (doseq [[k cases] [[0.15 [[[1 0] [0.8846 0]] [[1 1] [1 1]] [[0.5 0] [0.399 0]] [[0.5 0.5] [0.4135 0.4135]] [[0 0] [0 0]]]]
                     [-0.15 [[[1 0] [1 0]] [[1 1] [0.8235 0.8235]] [[0.5 0] [0.5662 0]] [[0.5 0.5] [0.5441 0.5441]] [[0 0] [0 0]]]]
                     [0.1 [[[1 0] [0.9167 0]] [[1 1] [1 1]] [[0.5 0] [0.4271 0]] [[0.5 0.5] [0.4375 0.4375]] [[0 0] [0 0]]]]]
          [[x y] expected] cases]
    (testing (str "k " k " at " [x y])
      (is (points/numbers-within? 1e-4 expected (warp/lens-xy k x y))))))

(deftest lens-stays-in-the-field-and-in-order-test
  (doseq [k [0.15 -0.15]]
    (testing (str "k " k ": along the axis and the diagonal, no point past 1 and no fold")
      (let [axis (map #(first (warp/lens-xy k (/ % 100.0) 0.0)) (range 101))
            diagonal (map #(first (warp/lens-xy k (/ % 100.0) (/ % 100.0))) (range 101))]
        (is (every? #(<= % (+ 1.0 1e-12)) (concat axis diagonal)))
        (is (apply < axis))
        (is (apply < diagonal))))))

(defn- subdivided
  [step points]
  (frame/->vectors (warp/subdivide-moving (frame/from-vectors points) step (fn [io ^long _] io) false)))

(deftest subdivide-fills-long-lit-lines-only-test
  (testing "a lit point 0.25 from the one before gets two points between, in its colour"
    (let [out (subdivided 0.1 [[0.0 0.0 0.0 0.0 0.0] [0.25 0.0 1.0 1.0 1.0]])]
      (is (= 4 (count out)))
      (is (every? true? (map (partial points/numbers-within? 1e-4)
                             [[0 0 0 0 0] [0.0833 0 1 1 1] [0.1667 0 1 1 1] [0.25 0 1 1 1]]
                             out)))))
  (testing "a blanked point gets nothing before it"
    (is (= [[0.0 0.0 1.0 1.0 1.0] [0.9 0.0 0.0 0.0 0.0]]
           (subdivided 0.1 [[0.0 0.0 1.0 1.0 1.0] [0.9 0.0 0.0 0.0 0.0]]))))
  (testing "a lit point within step of the one before, and the first point, get nothing"
    (is (= [[0.5 0.5 1.0 0.0 0.0] [0.55 0.5 1.0 0.0 0.0]]
           (subdivided 0.1 [[0.5 0.5 1.0 0.0 0.0] [0.55 0.5 1.0 0.0 0.0]]))))
  (testing "a point that isn't finite gets nothing, and the one after it nothing from it"
    (is (= [[0.0 0.0 1.0 1.0 1.0] [##Inf 0.0 1.0 1.0 1.0] [0.9 0.0 1.0 1.0 1.0]]
           (subdivided 0.1 [[0.0 0.0 1.0 1.0 1.0] [##Inf 0.0 1.0 1.0 1.0] [0.9 0.0 1.0 1.0 1.0]]))))
  (testing "the field's diagonal at 0.1: evenly spaced, every gap at most 0.1"
    (let [out (subdivided 0.1 [[-1.0 -1.0 0.0 0.0 0.0] [1.0 1.0 0.0 1.0 0.0]])
          gaps (map (fn [[ax ay] [bx by]] (Math/hypot (- bx ax) (- by ay))) out (rest out))]
      (is (= 30 (count out)))
      (is (every? #(<= % 0.1) gaps))
      (is (= [1.0 1.0 0.0 1.0 0.0] (peek out))))))

(def ^:private pg-square
  {:tl-x -1.0 :tl-y 1.0 :tr-x 1.0 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0})

(def ^:private pg-keystone
  {:tl-x -0.5 :tl-y 1.0 :tr-x 0.5 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0})

(defn- pg-bilinear
  [{:keys [tl-x tl-y tr-x tr-y bl-x bl-y br-x br-y]} x y]
  (let [u (/ (+ x 1.0) 2.0) v (/ (+ y 1.0) 2.0)]
    [(+ (* (- 1 u) (- 1 v) bl-x) (* u (- 1 v) br-x) (* (- 1 u) v tl-x) (* u v tr-x))
     (+ (* (- 1 u) (- 1 v) bl-y) (* u (- 1 v) br-y) (* (- 1 u) v tl-y) (* u v tr-y))]))

(def ^:private pg-grid
  (for [i (range -4 5) j (range -4 5)] [(/ i 4.0) (/ j 4.0)]))

(deftest quad-map-of-the-square-is-the-identity-test
  (let [m (warp/quad-map pg-square)]
    (is (= :homography (:kind m)))
    (doseq [[x y] pg-grid]
      (is (points/numbers-within? 1e-12 [x y] (warp/quad-xy m x y)) (pr-str [x y])))))

(deftest homography-keeps-lines-straight-test
  (let [m (warp/quad-map pg-keystone)]
    (is (= :homography (:kind m)))
    (testing "the keystoned wall: the corners and the points between map by its homography"
      (doseq [[in out] [[[0 0] [0 0.3333]] [[1 0] [0.6667 0.3333]] [[0.5 0.5] [0.2857 0.7143]]
                        [[-0.5 -0.5] [-0.4 -0.2]] [[-1 -1] [-1 -1]] [[1 1] [0.5 1]] [[-1 1] [-0.5 1]] [[1 -1] [1 -1]]]]
        (is (points/numbers-within? 1e-4 out (apply warp/quad-xy m in)) (pr-str in))))
    (testing "along x = y the slope from BL is 4/3 at every point"
      (doseq [t [-0.75 -0.25 0.0 0.5 0.9 1.0]]
        (let [[x y] (warp/quad-xy m t t)]
          (is (points/numbers-within? 1e-9 [(/ 4.0 3.0)] [(/ (+ y 1.0) (+ x 1.0))]) (str t)))))
    (testing "three points on any straight line stay on one"
      (doseq [[[ax ay] [bx by]] [[[-1 -0.3] [1 0.8]] [[-0.9 0.9] [0.7 -1]] [[0.2 -1] [0.2 1]]]
              :let [p (fn [f] (warp/quad-xy m (+ ax (* f (- bx ax))) (+ ay (* f (- by ay)))))
                    [[x0 y0] [x1 y1] [x2 y2]] (map p [0.0 0.37 1.0])]]
        (is (< (Math/abs (- (* (- x1 x0) (- y2 y0)) (* (- y1 y0) (- x2 x0)))) 1e-12))))))

(deftest parallelogram-maps-as-bilinear-test
  (doseq [corners [(update-vals pg-square #(+ % 0.2))
                   {:tl-x -0.6 :tl-y 1.0 :tr-x 1.0 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 0.6 :br-y -1.0}
                   {:tl-x -0.5 :tl-y 0.5 :tr-x 0.5 :tr-y 0.9 :bl-x -0.5 :bl-y -0.5 :br-x 0.5 :br-y -0.1}]]
    (let [m (warp/quad-map corners)]
      (is (points/numbers-within? 1e-15 [0.0 0.0] (subvec (:h m) 6)) "g = h = 0")
      (doseq [[x y] pg-grid]
        (is (points/numbers-within? 1e-12 (pg-bilinear corners x y) (warp/quad-xy m x y))))))
  (is (points/numbers-within? 1e-12 [0.7 0.25] (warp/quad-xy (warp/quad-map (reduce #(update %1 %2 + 0.2) pg-square [:tl-x :tr-x :bl-x :br-x])) 0.5 0.25))
      "every corner moved 0.2 in x"))

(deftest non-convex-quad-maps-bilinearly-test
  (doseq [[what corners] [["a dart" (assoc pg-square :tr-x -0.2 :tr-y -0.5)]
                          ["a bow-tie" (assoc pg-square :tr-x -1.0 :tl-x 1.0)]
                          ["three corners in a line" (assoc pg-square :tr-x 0.0 :tr-y 0.0 :tl-x -1.0 :tl-y -1.0)]
                          ["a NaN corner" (assoc pg-square :tl-x ##NaN)]]]
    (testing what
      (is (not (warp/convex? corners)))
      (let [m (warp/quad-map corners)]
        (is (= :bilinear (:kind m)))
        (doseq [[x y] pg-grid
                :let [expected (pg-bilinear corners x y)]
                :when (every? #(Double/isFinite %) expected)]
          (is (points/numbers-within? 1e-12 expected (warp/quad-xy m x y)))))))
  (testing "convex quads, either way round"
    (is (warp/convex? pg-square))
    (is (warp/convex? pg-keystone))
    (is (warp/convex? (assoc pg-square :tl-x 1.0 :tr-x -1.0 :bl-x 1.0 :br-x -1.0)) "mirrored")))

(def ^:private pg-moved-centre
  {:cols 3 :rows 3
   :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0]
            [-1.0 0.0] [0.2 0.0] [1.0 0.0]
            [-1.0 1.0] [0.0 1.0] [1.0 1.0]]})

(deftest mesh-xy-test
  (testing "the centre node moved to (0.2, 0)"
    (doseq [[in out] [[[0 0] [0.2 0]] [[0.5 0] [0.6 0]] [[0.5 0.5] [0.55 0.5]] [[-0.5 0] [-0.4 0]] [[-1 -1] [-1 -1]] [[1 1] [1 1]]]]
      (is (points/numbers-within? 1e-12 out (apply warp/mesh-xy pg-moved-centre in)) (pr-str in))))
  (testing "the identity mesh of any size moves nothing"
    (doseq [[cols rows] [[2 2] [3 3] [4 7] [9 9]]
            [x y] pg-grid]
      (is (points/numbers-within? 1e-12 [x y] (warp/mesh-xy (warp/identity-mesh cols rows) x y)))))
  (testing "a point outside -1..1 uses the nearest edge cell"
    (is (points/numbers-within? 1e-12 [1.4 0.0] (warp/mesh-xy pg-moved-centre 1.5 0.0)) "the right cell goes 0.8 a cell")
    (is (points/numbers-within? 1e-12 [-1.6 0.0] (warp/mesh-xy pg-moved-centre -1.5 0.0)) "the left cell goes 1.2 a cell")))

(deftest identity-mesh-test
  (is (= {:cols 3 :rows 2 :points [[-1.0 -1.0] [0.0 -1.0] [1.0 -1.0] [-1.0 1.0] [0.0 1.0] [1.0 1.0]]}
         (warp/identity-mesh 3 2)))
  (is (warp/identity-mesh? (warp/identity-mesh 5 4)))
  (is (not (warp/identity-mesh? pg-moved-centre))))

(deftest read-mesh-refuses-bad-shapes-test
  (is (= pg-moved-centre (warp/read-mesh pg-moved-centre)))
  (is (= (warp/identity-mesh 2 9) (warp/read-mesh (warp/identity-mesh 2 9))))
  (doseq [bad [nil "mesh" {} {:cols 3 :rows 3 :points [[0 0]]} (assoc (warp/identity-mesh 3 3) :cols 12)
               {:cols 12 :rows 3 :points (:points (warp/identity-mesh 12 3))}
               {:cols 1 :rows 3 :points (:points (warp/identity-mesh 1 3))}
               (assoc-in pg-moved-centre [:points 4] [##NaN 0.0])
               (assoc-in pg-moved-centre [:points 4] [0.2])
               (assoc-in pg-moved-centre [:points 4] [0.2 "0"])
               (assoc pg-moved-centre :cols 3.0)]]
    (is (= (warp/identity-mesh 3 3) (warp/read-mesh bad)) (pr-str bad))))

(deftest resample-mesh-keeps-the-warp-test
  (let [big (warp/resample-mesh pg-moved-centre 5 5)]
    (is (= [5 5 25] [(:cols big) (:rows big) (count (:points big))]))
    (is (points/numbers-within? 1e-12 [0.6 0.0] (nth (:points big) (+ (* 2 5) 3))) "the node at (0.5, 0) is at (0.6, 0)")
    (doseq [[x y] pg-grid]
      (is (points/numbers-within? 1e-12 (warp/mesh-xy pg-moved-centre x y) (warp/mesh-xy big x y)) "3 × 3 to 5 × 5 keeps every point")))
  (let [m (warp/resample-mesh (warp/identity-mesh 3 3) 4 6)]
    (is (= [4 6] [(:cols m) (:rows m)]))
    (is (every? true? (map #(points/numbers-within? 1e-12 %1 %2) (:points (warp/identity-mesh 4 6)) (:points m))))))

(deftest mesh-plan-is-kept-per-mesh-test
  (let [m (assoc-in (warp/identity-mesh 4 4) [:points 5] [-0.2 -0.3])
        plan (warp/mesh-plan m)]
    (is (some? plan))
    (is (identical? plan (warp/mesh-plan m)) "asked again: the same plan, not built again")
    (is (identical? plan (warp/mesh-plan (assoc-in (warp/identity-mesh 4 4) [:points 5] [-0.2 -0.3]))) "an equal mesh: the same plan")
    (testing "an identity or bad mesh has none: Grid Warp is at rest"
      (is (nil? (warp/mesh-plan (warp/identity-mesh 5 2))))
      (is (nil? (warp/mesh-plan {:cols 3 :rows 3 :points [[0 0]]}))))
    (testing "the plan warps as mesh-xy does"
      (doseq [[x y] pg-grid
              :let [io (double-array [x y])]]
        (warp/mesh! plan io)
        (is (= (warp/mesh-xy m x y) (vec io)))))
    (doseq [i (range 20)] (warp/mesh-plan (assoc-in (warp/identity-mesh 3 3) [:points 4] [(/ i 100.0) 0.0])))
    (is (not (identical? plan (warp/mesh-plan m))) "16 others asked for since: built again")))

(def ^:private pg-narrow-top
  {:tl-x -0.2 :tl-y 1.0 :tr-x 0.2 :tr-y 1.0 :bl-x -1.0 :bl-y -1.0 :br-x 1.0 :br-y -1.0})

(deftest homography-without-a-finite-image-blends-test
  (doseq [[what corners [x y]] [["TL on BL, at TR: w is 0" {:tl-x 2.0 :tl-y 2.0 :tr-x -0.85 :tr-y 1.13 :bl-x 2.0 :bl-y 2.0 :br-x 0.35 :br-y -0.11} [1.0 1.0]]
                                ["every corner on one point" (zipmap (keys pg-square) (repeat 0.5)) [0.3 -0.4]]
                                ["a keystone, on its horizon (w = 1 + 4v is 0)" pg-narrow-top [0.0 -1.5]]
                                ["a keystone, past its horizon" pg-narrow-top [0.3 -40.0]]]]
    (testing what
      (let [c (warp/corner-array corners)
            io (double-array [x y])]
        (warp/apply-homography! c (warp/solve-homography! c (double-array 8)) io)
        (is (points/numbers-within? 1e-12 (pg-bilinear corners x y) (vec io)))))))

(defn- mesh-as-before
  [{:keys [cols rows points]} x y]
  (let [fx (* (/ (+ x 1.0) 2.0) (double (dec cols)))
        fy (* (/ (+ y 1.0) 2.0) (double (dec rows)))
        i (max 0 (min (long (Math/floor fx)) (- cols 2)))
        j (max 0 (min (long (Math/floor fy)) (- rows 2)))
        s (- fx i) t (- fy j)
        at (fn [axis di dj] (double (nth (nth points (+ i di (* cols (+ j dj)))) axis)))]
    (mapv (fn [axis] (+ (* (- 1.0 s) (- 1.0 t) (at axis 0 0)) (* s (- 1.0 t) (at axis 1 0))
                        (* (- 1.0 s) t (at axis 0 1)) (* s t (at axis 1 1))))
          [0 1])))

(deftest a-finite-point-goes-through-a-mesh-as-it-did-test
  (let [rng (java.util.SplittableRandom. 20261223)
        near (fn [r] (* r (- (* 2.0 (.nextDouble rng)) 1.0)))
        edges [-1.0 1.0 0.0 -0.0 (Math/nextUp 1.0) (Math/nextDown -1.0) 1e6 -1e6 1e15]]
    (dotimes [_ 40]
      (let [cols (+ 2 (.nextInt rng 8)) rows (+ 2 (.nextInt rng 8))
            mesh (update (warp/identity-mesh cols rows) :points (partial mapv (fn [[x y]] [(+ x (near 0.2)) (+ y (near 0.2))])))]
        (doseq [[x y] (concat (repeatedly 50 #(vector (near 1.5) (near 1.5))) (for [x edges y edges] [x y]))]
          (is (= (points/frame-bits [(into (mesh-as-before mesh x y) [0.0 0.0 0.0])])
                 (points/frame-bits [(into (warp/mesh-xy mesh x y) [0.0 0.0 0.0])]))
              (pr-str cols rows x y)))))))

(deftest a-point-past-every-cell-moves-without-a-throw-test
  (doseq [v [##Inf ##-Inf ##NaN]]
    (is (not-every? #(Double/isFinite %) (warp/mesh-xy pg-moved-centre v 0.0)) (str v ": still no number"))
    (is (not-every? #(Double/isFinite %) (warp/mesh-xy pg-moved-centre 0.0 v))))
  (is (= 2 (count (warp/mesh-xy pg-moved-centre 1e300 0.0))))
  (testing "a line to a point too far to count gets the most points a line can"
    (is (= 65 (count (subdivided 0.1 [[0.0 0.0 1.0 1.0 1.0] [1e300 0.0 1.0 1.0 1.0]]))))
    (is (= 65 (count (subdivided 0.1 [[0.0 0.0 1.0 1.0 1.0] [1000.0 0.0 1.0 1.0 1.0]]))))))

(def ^:private wh-rest warp/handle-identity)

(defn- wh-bent
  [amount squareness]
  (into {}
        (for [j (range 4) i (range 4)
              :let [x (wh-rest (warp/handle-key :x i j))
                    y (wh-rest (warp/handle-key :y i j))
                    off (- 1.0 (* x x))]
              entry [[(warp/handle-key :x i j) (+ x (* 0.5 squareness x off))]
                     [(warp/handle-key :y i j) (+ y (* amount off))]]]
          entry)))

(deftest handles-at-rest-move-nothing-test
  (is (= 32 (count warp/handle-keys) (count (set warp/handle-keys))))
  (is (= [-1.0 1.0] [(wh-rest :x-0-3) (wh-rest :y-0-3)]) "column 0, row 3: the top left")
  (let [h (warp/handle-array {})]
    (doseq [x [-2.5 -1.0 -0.4 0.0 0.7 1.0 1.8] y [-1.5 -1.0 0.2 1.0 3.0]]
      (is (points/numbers-within? 1e-12 [x y] (warp/handles-xy h x y)) (pr-str [x y])))))

(deftest handles-are-on-the-surface-test
  (let [moved (assoc wh-rest :x-1-2 -0.6 :y-1-2 0.8 :x-3-3 0.5 :y-3-3 1.4)
        h (warp/handle-array moved)]
    (doseq [j (range 4) i (range 4)
            :let [at (fn [m] [(m (warp/handle-key :x i j)) (m (warp/handle-key :y i j))])]]
      (is (points/numbers-within? 1e-12 (at moved) (apply warp/handles-xy h (at wh-rest))) (pr-str [i j])))))

(deftest handles-draw-an-arch-exactly-test
  (doseq [[a s] [[0.75 0.625] [-0.75 0.25] [0.0 1.0] [1.0 -1.0]]
          :let [h (warp/handle-array (wh-bent a s))]
          x [-1.0 -0.8 -0.25 0.0 0.5 1.0] y [-1.0 0.0 0.3 1.0]
          :let [off (- 1.0 (* x x))]]
    (is (points/numbers-within? 1e-12 [(+ x (* 0.5 s x off)) (+ y (* a off))] (warp/handles-xy h x y)) (pr-str [a s x y]))))

(deftest handles-move-outside-points-as-the-edge-test
  (let [h (warp/handle-array (assoc wh-rest :x-3-3 0.5 :y-3-3 0.6))]
    (is (points/numbers-within? 1e-12 [1.5 1.6] (warp/handles-xy h 2.0 2.0)) "past the top right corner, moved by its -0.5, -0.4")
    (is (Double/isNaN (first (warp/handles-xy h ##NaN 0.0))) "not finite stays so")))

(deftest handle-array-reads-a-bad-value-at-rest-test
  (is (= (vec (warp/handle-array {})) (vec (warp/handle-array {:x-0-0 ##NaN :y-2-1 "up" :x-3-3 ##Inf :y-3-3 nil})))))
