(ns laser-show.animation.effects-kernel-test
  "The point-kernel contract: one factory key a registration, a run of
   kernels fused into one point a point, what a run reads, the one-by-one
   rerun, and the stages at a value that moves nothing."
  (:require [clojure.test :refer [deftest testing is]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.kernel-run :as kr]
            [laser-show.backend.output-errors :as output-errors])
  (:import [laser_show.animation.frame Frame]
           [laser_show.animation.kernel PointKernel]))

(defn- kernel-fx [effect-id params]
  {:id (keyword (str (name effect-id) "-k")) :effect-id effect-id :enabled? true :params params})

(deftest register-effect-takes-one-of-kernel-or-op-test
  (let [base {:id :test-registers :name "Test: registers" :category :shape :parameters []}
        kernel (fn [_ _ _ _] nil)]
    (try
      (is (some? (effects/register-effect! (assoc base :point-kernel kernel :touches :xy))))
      (is (some? (effects/register-effect! (assoc base :frame-op kernel))))
      (is (some? (effects/register-effect! (assoc base :frame-op kernel :touches :rgb))) "a frame-op may say what its kernels touch")
      (doseq [[why bad] [["neither" base]
                         ["both" (assoc base :point-kernel kernel :frame-op kernel :touches :xy)]
                         ["a kernel without :touches" (assoc base :point-kernel kernel)]
                         ["an unknown :touches" (assoc base :point-kernel kernel :touches :x)]]]
        (is (thrown? AssertionError (effects/register-effect! bad)) why))
      (finally (swap! effects/!effect-registry dissoc :test-registers)))))

(deftest fused-run-makes-one-point-a-point-test
  (let [frame [[0.5 0.0 1.0 1.0 1.0]]
        out (effects/apply-effect-chain frame {:effects [(kernel-fx :rotation {:angle 90.0}) (kernel-fx :intensity {:amount 0.5})]})]
    (is (= [[3.061616997868383E-17 0.5 0.5 0.5 0.5]] out) "one run: rotation, then intensity, as two stages drew it"))
  (let [frame [[0.3 -0.0 1.0 1.0 1.0] [1.7 0.2 1.0 1.0 1.0] [##NaN 0.0 1.0 1.0 1.0]]
        out (effects/apply-effect-chain frame {:effects [(kernel-fx :axis-transform {})]})]
    (is (= [0.3 1.0 0.2] [(get-in out [0 0]) (get-in out [1 0]) (get-in out [1 1])]))
    (is (= (Double/doubleToRawLongBits -0.0) (Double/doubleToRawLongBits (get-in out [0 1]))) "-0.0 kept")
    (is (identical? (nth frame 0) (nth out 0)) "an in-range point is the input's")
    (is (identical? (nth frame 2) (nth out 2)) "and so is one a clamp leaves as it is")
    (is (identical? (get-in frame [1 2]) (get-in out [1 2])) "a moved point keeps its colours' objects"))
  (let [frame [[0.3 0.4 1.0 0.5 0.0] [-0.2 0.9 0.0 0.0 0.0]]]
    (is (identical? frame (effects/apply-effect-chain frame {:effects [(kernel-fx :axis-transform {}) (kernel-fx :hue-shift {:degrees 0.0})]}))
        "no point changed: the frame itself")))

(deftest rgb-run-never-reads-xy-test
  (let [frame [[:x nil 0.5 0.4 0.3]]]
    (output-errors/clear!)
    (is (= [[:x nil 0.25 0.2 0.15]] (effects/apply-effect-chain frame {:effects [(kernel-fx :intensity {:amount 0.5})]})))
    (is (empty? (output-errors/snapshot)) "no failure: x and y are never cast")
    (is (= frame (effects/apply-effect-chain frame {:effects [(kernel-fx :intensity {:amount {:type :pos-x :min 0.0 :max 1.0}})]}))
        "a parameter that reads x does, and the stage is skipped, as before")
    (is (= #{[:effect :intensity-k]} (set (keys (output-errors/snapshot)))))
    (output-errors/clear!)))

(deftest a-throw-reruns-one-by-one-from-the-input-test
  (let [frame [[:x nil 0.5 0.4 0.3] [0.1 0.2 0.5 0.4 0.3]]]
    (output-errors/clear!)
    (log-test/with-log
      (is (= [[:x nil 0.25 0.2 0.15] [0.1 0.2 0.25 0.2 0.15]]
             (effects/apply-effect-chain frame {:effects [(kernel-fx :rotation {:angle 90.0}) (kernel-fx :intensity {:amount 0.5})]}))
          "rotation throws on :x and is skipped; intensity runs on every point"))
    (is (= #{[:effect :rotation-k]} (set (keys (output-errors/snapshot)))))
    (output-errors/clear!)))

(deftest no-op-stages-return-their-input-test
  (let [frame [[-0.0 -0.5 1.0 1.0 1.0] [##Inf 0.2 1.0 1.0 1.0] [0.4 0.3 0.5 0.25 0.0]]]
    (doseq [[id params] [[:rotation {:angle 0.0}]
                         [:translate {:x 0.0 :y 0.0}]
                         [:scale {:x-scale 1.0 :y-scale 1.0}]
                         [:intensity {:amount 1.0}]
                         [:color-filter {:r-mult 1.0 :g-mult 1.0 :b-mult 1.0}]
                         [:blackout {:enabled false}]]
            clamp-after [true false]]
      (testing [id clamp-after]
        (is (identical? frame (effects/apply-effect-chain frame {:effects [(assoc (kernel-fx id params) :clamp-after? clamp-after)]}))
            "at the value that moves nothing: the frame itself, -0.0 and the infinite point's partner kept"))))
  (let [ctx {:point-count 1 :timing-ctx nil}
        stage (fn [id params clamp-after] (effects/make-effect-stage (assoc (kernel-fx id params) :clamp-after? clamp-after) ctx))
        xy-clamp {:kernel kr/clamp-xy-kernel :touches :xy}
        rgb-clamp {:kernel kr/clamp-rgb-kernel :touches :rgb}]
    (doseq [id [:rotation :translate :scale]]
      (testing id
        (let [at-rest ({:rotation {:angle 0.0} :translate {:x 0.0 :y 0.0} :scale {:x-scale 1.0 :y-scale 1.0}} id)]
          (is (= xy-clamp (stage id at-rest true)) "only the clamp it would apply")
          (is (nil? (stage id at-rest false)) "nothing, its clamp left to the chain"))))
    (is (= rgb-clamp (stage :intensity {:amount 1.0} true)))
    (is (= rgb-clamp (stage :color-filter {:r-mult 1.0 :g-mult 1.0 :b-mult 1.0} true)))
    (is (nil? (stage :blackout {:enabled false} true)))
    (is (= :rgb-write (:touches (stage :blackout {:enabled true} true)))))
  (doseq [[id params] [[:hue-shift {:degrees 0.0}] [:saturation {:amount 1.0}] [:oklab-hue-shift {:degrees 0.0}]]]
    (is (some? (effects/make-effect-stage (kernel-fx id params) {:point-count 1 :timing-ctx nil}))
        (str id " at rest still runs: its colour round trip isn't exact"))))

(deftest enabled-blackout-darkens-points-whose-colour-is-no-number-test
  (let [frame [[0.1 0.2 nil nil nil] [0.3 0.4 1.0 1.0 1.0] [0.5 0.6 "red" 0.2 :b]]]
    (output-errors/clear!)
    (doseq [chain [[(kernel-fx :blackout {:enabled true})]
                   [(kernel-fx :rotation {:angle 30.0}) (kernel-fx :blackout {:enabled true})]
                   [(kernel-fx :blackout {:enabled true}) (kernel-fx :hue-shift {:degrees 40.0})]]]
      (is (every? #(= [0.0 0.0 0.0] (subvec % 2 5)) (effects/apply-effect-chain frame {:effects chain}))
          (str "every point dark through " (mapv :effect-id chain))))
    (is (empty? (output-errors/snapshot)) "nothing skipped")
    (output-errors/clear!)))

(deftest a-point-kernel-factory-must-return-a-kernel-test
  (let [moved (fn [frame] (mapv #(assoc % 0 0.9) frame))]
    (effects/register-effect! {:id :test-kernel-returns-op :name "Test: kernel returns an op" :category :shape
                               :parameters [] :touches :xy :point-kernel (fn [_ _ _ _] moved)})
    (effects/register-effect! {:id :test-op-returns-text :name "Test: op returns text" :category :shape
                               :parameters [] :frame-op (fn [_ _ _ _] "no op")})
    (output-errors/clear!)
    (try
      (log-test/with-log
        (let [frame [[0.1 0.2 1.0 1.0 1.0]]]
          (is (= frame (effects/apply-effect-chain frame {:effects [(kernel-fx :test-kernel-returns-op {})]}))
              "a :point-kernel factory's fn is not run as a frame-op")
          (is (= frame (effects/apply-effect-chain frame {:effects [(kernel-fx :test-op-returns-text {})]})))
          (is (= #{[:effect :test-kernel-returns-op-k] [:effect :test-op-returns-text-k]}
                 (set (keys (output-errors/snapshot))))
              "each reported, as a factory that throws is")))
      (finally
        (output-errors/clear!)
        (swap! effects/!effect-registry dissoc :test-kernel-returns-op :test-op-returns-text)))))

(deftest a-resolver-that-ignores-x-reads-no-point-test
  (let [frame [[:x nil 0.5 0.4 0.3] [0.1 0.2 0.5 0.4 0.3]]]
    (output-errors/clear!)
    (with-redefs [effects/make-param-resolver (fn [& _] (fn [_x _y _idx] 0.5))]
      (is (= [[:x nil 0.25 0.2 0.15] [0.1 0.2 0.25 0.2 0.15]]
             (effects/apply-effect-chain frame {:effects [(kernel-fx :intensity {:amount 0.5})]}))
          "a resolver no faster than a fn gets x and y as the point holds them, nil for a channel that isn't a number"))
    (is (empty? (output-errors/snapshot)))
    (output-errors/clear!)))

(deftest enabled-blackout-darkens-a-frame-with-a-map-point-test
  (output-errors/clear!)
  (is (= [[nil nil 0.0 0.0 0.0] [0.1 0.2 0.0 0.0 0.0]]
         (effects/apply-effect-chain [{:x 1} [0.1 0.2 0.5 0.5 0.5]] {:effects [(kernel-fx :blackout {:enabled true})]}))
      "a point that isn't a vector becomes (pt 0) (pt 1) and dark, as Blackout made it; the rest dark")
  (is (empty? (output-errors/snapshot)))
  (output-errors/clear!))

(deftest an-rgb-write-kernel-throws-or-sets-every-colour-test
  (let [ctx {:point-count 1 :timing-ctx nil}
        no-number (Double/longBitsToDouble k/no-number-bits)
        colours [[no-number no-number no-number] [1.0 no-number no-number] [0.0 0.0 no-number]
                 [0.0 0.0 0.0] [0.5 0.2 0.9] [##NaN 0.0 0.0]]]
    (doseq [[id params] [[:blackout {:enabled true}] [:set-color {:red 0.2 :green 0.4 :blue 0.6}]
                         [:reveal {:start 0.6 :end 0.3}] [:clip {:x-min 0.5 :x-max -0.5}]]
            [r g b] colours]
      (let [{:keys [kernel touches]} (effects/make-effect-stage (kernel-fx id params) ctx)
            a (double-array [0.1 0.2 r g b])
            threw? (try (.run ^PointKernel kernel a 0 0) false (catch ClassCastException _ true))]
        (is (= :rgb-write touches) (str id))
        (is (or threw? (not-any? #(== (Double/doubleToRawLongBits (aget a %)) k/no-number-bits) [2 3 4]))
            (str id " over " [r g b] ": threw, or left r g b numbers"))))))

(defn- kernel-frame-bits [f]
  (mapv #(mapv (fn [v] (Double/doubleToLongBits v)) %) (frame/->vectors f)))

(deftest a-frame-runs-in-one-copy-and-comes-out-a-frame-test
  (let [in (frame/from-vectors [[0.5 0.0 1.0 1.0 1.0] [0.1 -0.2 0.4 0.2 0.0]])
        before (kernel-frame-bits in)
        out (effects/apply-effect-chain in {:effects [(kernel-fx :rotation {:angle 90.0}) (kernel-fx :intensity {:amount 0.5})]})]
    (is (frame/frame? out))
    (is (= (kernel-frame-bits (frame/from-vectors (effects/apply-effect-chain (frame/->vectors in)
                                                                       {:effects [(kernel-fx :rotation {:angle 90.0}) (kernel-fx :intensity {:amount 0.5})]})))
           (kernel-frame-bits out))
        "the doubles the vector run draws")
    (is (= before (kernel-frame-bits in)) "its input as it was")
    (is (not (identical? (.-a ^Frame in) (.-a ^Frame out))) "a new array"))
  (let [in (frame/from-vectors [[0.3 0.4 1.0 0.5 0.0] [-0.2 0.9 0.0 0.0 0.0]])]
    (is (identical? in (effects/apply-effect-chain in {:effects [(kernel-fx :axis-transform {}) (kernel-fx :hue-shift {:degrees 0.0})]}))
        "no double changed: the Frame itself")
    (is (identical? in (effects/apply-effect-chain in {:effects []})))
    (is (= [] (effects/apply-effect-chain in {:effects [(kernel-fx :acme/mask {})]})) "unknown: dark, []"))
  (let [pts [[0.3 0.4 1.0 0.5 0.0] [-0.2 0.9 0.0 0.0 0.0] [1.7 -2.5 1.0 1.0 1.0] [0.1 1.2 1.0 1.0 1.0]]
        in (frame/from-vectors pts)
        out (effects/apply-effect-chain in {:effects [(kernel-fx :axis-transform {})]})]
    (is (= [[0.3 0.4 1.0 0.5 0.0] [-0.2 0.9 0.0 0.0 0.0] [1.0 -1.0 1.0 1.0 1.0] [0.1 1.0 1.0 1.0 1.0]] (frame/->vectors out))
        "the first change on the third point: the two before it as they were, the rest clamped")
    (is (= pts (frame/->vectors in)))))

(deftest a-frame-sweeps-each-kernel-over-every-point-test
  (let [order (atom [])
        kernel (fn [tag]
                 (reify PointKernel
                   (run [_ a base idx]
                     (swap! order conj [tag idx base])
                     (aset a base (+ (aget a base) 0.25)))))
        tagged-op (fn [tag] (fn [_ _ _ _] (kernel tag)))]
    (try
      (effects/register-effect! {:id :test-sweep-a :name "A" :category :shape :parameters [] :touches :xy :point-kernel (tagged-op :a)})
      (effects/register-effect! {:id :test-sweep-b :name "B" :category :shape :parameters [] :touches :xy :point-kernel (tagged-op :b)})
      (let [in (frame/from-vectors [[0.0 0.0 1.0 1.0 1.0] [0.1 0.0 1.0 1.0 1.0] [0.2 0.0 1.0 1.0 1.0]])
            out (effects/apply-effect-chain in {:effects [(kernel-fx :test-sweep-a {}) (kernel-fx :test-sweep-b {})]})]
        (is (= [[:a 0 0] [:b 0 0] [:a 1 5] [:a 2 10] [:b 1 5] [:b 2 10]] @order)
            "the first point on scratch, where it changes; the rest kernel by kernel over the copy, base 5i")
        (is (= [0.5 0.6 0.7] (mapv #(frame/x out %) (range 3)))))
      (finally
        (swap! effects/!effect-registry dissoc :test-sweep-a :test-sweep-b)))))

(deftest a-throw-on-a-frame-reruns-one-by-one-from-the-input-test
  (let [in (frame/from-vectors [[0.1 0.2 ##Inf ##Inf 0.5] [0.3 -0.4 0.5 0.4 0.3]])
        before (kernel-frame-bits in)
        chain {:effects [(kernel-fx :hue-shift {:degrees 30.0}) (kernel-fx :intensity {:amount 0.5}) (kernel-fx :translate {:x 0.1 :y 0.0})]}]
    (output-errors/clear!)
    (log-test/with-log
      (let [out (effects/apply-effect-chain in chain)]
        (is (frame/frame? out))
        (is (= (kernel-frame-bits (frame/from-vectors (effects/apply-effect-chain (frame/->vectors in) chain))) (kernel-frame-bits out))
            "hue-shift throws on ##Inf and is skipped; the others run, as on vectors")
        (is (= [0.2 0.25] [(frame/x out 0) (frame/b out 0)]))))
    (is (= #{[:effect :hue-shift-k]} (set (keys (output-errors/snapshot)))))
    (is (= before (kernel-frame-bits in)) "its input as it was, though the fused run wrote a copy first")
    (output-errors/clear!)))

(deftest frame-ops-take-a-frame-and-give-one-test
  (let [in (frame/from-vectors (vec (for [i (range 400)]
                                      [(Math/cos (* i 0.05)) (* 0.5 (Math/sin (* i 0.05))) 1.0 (if (even? i) 1.0 0.0) 0.5])))]
    (doseq [[label effects] [[:smart-scale [(kernel-fx :scale {:x-scale 0.5 :y-scale 0.7 :smart? true})]]
                             [:reveal [(kernel-fx :reveal {:start 0.2 :end 0.7})]]
                             [:clip [(kernel-fx :clip {:x-min -0.5 :x-max 0.5})]]
                             [:decimate [(kernel-fx :decimate {:kpps 1 :fps 120})]]
                             [:lens [(kernel-fx :lens {:amount 0.1})]]
                             [:op-then-kernels [(kernel-fx :clip {:x-min -0.5 :x-max 0.5}) (kernel-fx :rotation {:angle 30.0})
                                                (kernel-fx :intensity {:amount 0.5})]]]]
      (let [out (effects/apply-effect-chain in {:effects effects})
            as-vectors (effects/apply-effect-chain (frame/->vectors in) {:effects effects})]
        (is (frame/frame? out) (str label))
        (is (= (kernel-frame-bits (frame/from-vectors as-vectors)) (kernel-frame-bits out)) (str label ": as on vectors"))))))

(deftest a-kernel-changes-only-what-it-declares-on-both-paths-test
  (let [seen (atom [])
        writes-x (fn [_ _ _ _] (reify PointKernel (run [_ a base _] (aset a base 0.75))))
        writes-r (fn [_ _ _ _] (reify PointKernel
                                 (run [_ a base _]
                                   (swap! seen conj [(aget a (+ base 2)) (aget a (+ base 3)) (aget a (+ base 4))])
                                   (aset a (+ base 2) 0.25)
                                   (aset a base (+ (aget a base) 0.125)))))
        pts [[0.1 0.2 1.0 0.5 0.3] [-0.3 0.4 0.6 0.7 0.8]]]
    (try
      (effects/register-effect! {:id :test-rgb-writes-x :name "R" :category :color :parameters [] :touches :rgb :point-kernel writes-x})
      (effects/register-effect! {:id :test-xy-writes-r :name "X" :category :shape :parameters [] :touches :xy :point-kernel writes-r})
      (doseq [[label in] [["a Frame" (frame/from-vectors pts)] ["a vector" pts]]]
        (testing label
          (is (identical? in (effects/apply-effect-chain in {:effects [(kernel-fx :test-rgb-writes-x {})]}))
              "a kernel declared :rgb that writes x changes nothing")
          (reset! seen [])
          (let [out (effects/apply-effect-chain in {:effects [(kernel-fx :test-xy-writes-r {})]})]
            (is (= [[0.0 0.0 0.0] [0.0 0.0 0.0]] @seen) "a kernel declared :xy reads r g b as 0")
            (is (= [[0.225 0.2 1.0 0.5 0.3] [-0.175 0.4 0.6 0.7 0.8]] (vec (frame/->vectors out)))
                "and its write to r is dropped"))
          (is (identical? in (effects/apply-effect-chain in {:effects [(kernel-fx :test-rgb-writes-x {}) (kernel-fx :intensity {:amount 1.0})]}))
              "in a run of kernels too")))
      (finally (swap! effects/!effect-registry dissoc :test-rgb-writes-x :test-xy-writes-r)))))
