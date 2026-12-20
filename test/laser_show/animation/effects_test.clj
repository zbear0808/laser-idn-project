(ns laser-show.animation.effects-test
  "Tests for effect chain groups functionality."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest testing is]]
            [laser-show.test-support.timeline-close :refer [close?]]
            [clojure.tools.logging.test :as log-test]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.kernel :as k]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.registries :as registries]
            [laser-show.animation.types :as t]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.routing.reroute :as reroute]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.test-support.points :as points])
  (:import [laser_show.animation.kernel PointKernel]))

(defn make-test-frame
  "Create a test frame with points at specified x positions.
   All points start white (r=g=b=1.0)."
  [x-positions]
  (t/make-frame
   (mapv (fn [x] (t/make-point x 0.0 1.0 1.0 1.0)) x-positions)))

(defn point-r [point] (point t/R))
(defn point-g [point] (point t/G))
(defn point-b [point] (point t/B))
(defn point-x [point] (point t/X))
(defn point-y [point] (point t/Y))

(deftest set-color-with-position-modulator-test
  (testing "set-color with pos-x modulator produces different colors"
    (let [frame (make-test-frame [-1.0 0.0 1.0])
          
          effect-chain {:effects [{:effect-id :set-color
                                   :enabled? true
                                   :params {:red {:type :pos-x :min 0.0 :max 1.0}
                                            :green 0.0
                                            :blue 0.0}}]}
          
          result-frame (effects/apply-effect-chain frame effect-chain {:time-ms 0 :bpm 120.0})
          p0 (first result-frame)
          p1 (second result-frame)
          p2 (nth result-frame 2)]
      
      (is (< (point-r p0) 0.1)
          (str "Point at x=-1.0 should have low red, got " (point-r p0)))
      (is (< 0.4 (point-r p1) 0.6)
          (str "Point at x=0.0 should have mid red, got " (point-r p1)))
      (is (> (point-r p2) 0.9)
          (str "Point at x=1.0 should have high red, got " (point-r p2)))
      
      (is (< (point-g p0) 0.01))
      (is (< (point-b p0) 0.01)))))

(deftest set-hue-with-position-modulator-test
  (testing "set-hue with pos-x modulator produces different hues"
    (let [frame (t/make-frame [(t/make-point -1.0 0.0 1.0 0.0 0.0)
                               (t/make-point 0.0 0.0 1.0 0.0 0.0)
                               (t/make-point 1.0 0.0 1.0 0.0 0.0)])
          
          effect-chain {:effects [{:effect-id :set-hue
                                   :enabled? true
                                   :params {:hue {:type :pos-x :min 0 :max 240}}}]}
          
          result-frame (effects/apply-effect-chain frame effect-chain {:time-ms 0 :bpm 120.0})
          p0 (first result-frame)
          p1 (second result-frame)
          p2 (nth result-frame 2)]
      
      (is (> (point-r p0) 0.5) "Left point should have high red")
      (is (> (point-g p1) 0.5) "Center point should have high green")
      (is (> (point-b p2) 0.5) "Right point should have high blue")
      
      (is (not (and (= (point-r p0) (point-r p1) (point-r p2))
                    (= (point-g p0) (point-g p1) (point-g p2))
                    (= (point-b p0) (point-b p1) (point-b p2))))
          "Points at different x positions should have different colors"))))

(deftest hue-shift-with-position-modulator-test
  (testing "hue-shift with pos-x modulator shifts hues differently"
    (let [frame (t/make-frame [(t/make-point -1.0 0.0 1.0 0.0 0.0)
                               (t/make-point 0.0 0.0 1.0 0.0 0.0)
                               (t/make-point 1.0 0.0 1.0 0.0 0.0)])
          
          effect-chain {:effects [{:effect-id :hue-shift
                                   :enabled? true
                                   :params {:degrees {:type :pos-x :min 0 :max 180}}}]}
          
          result-frame (effects/apply-effect-chain frame effect-chain {:time-ms 0 :bpm 120.0})
          p0 (first result-frame)
          p2 (nth result-frame 2)]
      
      (is (> (point-r p0) 0.9)
          (str "Point at x=-1.0 should still be red, got r=" (point-r p0)))
      
      (is (< (point-r p2) 0.1)
          (str "Point at x=1.0 should have low red (cyan), got r=" (point-r p2))))))

(deftest simple-position-modulator-trace-test
  (testing "pos-x modulator on the red channel"
    (let [point-left (t/make-point -1.0 0.0 1.0 1.0 1.0)
          point-right (t/make-point 1.0 0.0 1.0 1.0 1.0)
          frame (t/make-frame [point-left point-right])
          effect-chain {:effects [{:effect-id :set-color
                                   :enabled? true
                                   :params {:red {:type :pos-x :min 0.0 :max 1.0}
                                            :green 0.0
                                            :blue 0.0}}]}
          result-frame (effects/apply-effect-chain frame effect-chain {:time-ms 0 :bpm 120.0})
          result-left (first result-frame)
          result-right (second result-frame)]
      (is (< (point-r result-left) 0.1)
          (str "Left point (x=-1) should have red ~0, got " (point-r result-left)))
      (is (> (point-r result-right) 0.9)
          (str "Right point (x=+1) should have red ~1.0, got " (point-r result-right)))
      (is (not= (point-r result-left) (point-r result-right))
          "Left and right points should have different red values"))))

(deftest trace-modulator-evaluation-test
  (testing "raw modulator evaluation with x values"
    (let [modulator {:type :pos-x :min 0.0 :max 1.0}
          left (mod/evaluate-modulator modulator (mod/make-context {:time-ms 0 :bpm 120 :x -1.0 :y 0.0 :point-index 0 :point-count 2}))
          right (mod/evaluate-modulator modulator (mod/make-context {:time-ms 0 :bpm 120 :x 1.0 :y 0.0 :point-index 1 :point-count 2}))]
      (is (< left 0.01) (str "At x=-1, modulator should return ~0.0, got " left))
      (is (> right 0.99) (str "At x=+1, modulator should return ~1.0, got " right)))))

(deftest pos-y-modulator-test
  (testing ":pos-y modulator varies with y coordinate"
    (let [modulator {:type :pos-y :min 0 :max 100}]
      (let [ctx (mod/make-context {:time-ms 0 :bpm 120 :x 0.0 :y -1.0})]
        (is (< (mod/evaluate-modulator modulator ctx) 1)
            "pos-y at y=-1 should return ~0"))
      (let [ctx (mod/make-context {:time-ms 0 :bpm 120 :x 0.0 :y 0.0})]
        (is (< 45 (mod/evaluate-modulator modulator ctx) 55)
            "pos-y at y=0 should return ~50"))
      (let [ctx (mod/make-context {:time-ms 0 :bpm 120 :x 0.0 :y 1.0})]
        (is (> (mod/evaluate-modulator modulator ctx) 99)
            "pos-y at y=+1 should return ~100")))))

(deftest radial-modulator-test
  (testing ":radial modulator varies with distance from center"
    (let [modulator {:type :radial :min 0 :max 100 :normalize? true}]
      (let [ctx (mod/make-context {:time-ms 0 :bpm 120 :x 0.0 :y 0.0})]
        (is (< (mod/evaluate-modulator modulator ctx) 1)
            "radial at center should return ~0"))
      (let [ctx (mod/make-context {:time-ms 0 :bpm 120 :x 1.0 :y 1.0})]
        (is (> (mod/evaluate-modulator modulator ctx) 99)
            "radial at corner (1,1) should return ~100"))
      (let [ctx (mod/make-context {:time-ms 0 :bpm 120 :x 1.0 :y 0.0})
            result (mod/evaluate-modulator modulator ctx)]
        (is (< 65 result 80)
            (str "radial at (1,0) should return ~71, got " result))))))

(deftest all-position-modulators-integration-test
  (testing "all position modulators work with set-color effect"
    (let [points [(t/make-point -1.0 -1.0 1.0 1.0 1.0)
                  (t/make-point 0.0 0.0 1.0 1.0 1.0)
                  (t/make-point 1.0 1.0 1.0 1.0 1.0)]
          frame (t/make-frame points)]
      
      (let [effect-chain {:effects [{:effect-id :set-color
                                     :enabled? true
                                     :params {:red 0.0 :green {:type :pos-y :min 0.0 :max 1.0} :blue 0.0}}]}
            result (effects/apply-effect-chain frame effect-chain {:time-ms 0 :bpm 120.0})]
        (is (< (point-g (first result)) 0.1) "Bottom point should have low green")
        (is (> (point-g (nth result 2)) 0.9) "Top point should have high green"))
      
      (let [effect-chain {:effects [{:effect-id :set-color
                                     :enabled? true
                                     :params {:red 0.0 :green 0.0 :blue {:type :radial :min 0.0 :max 1.0}}}]}
            result (effects/apply-effect-chain frame effect-chain {:time-ms 0 :bpm 120.0})]
        (is (< (point-b (second result)) 0.1) "Center point should have low blue (near origin)")
        (is (> (point-b (nth result 2)) 0.9) "Corner point should have high blue (far from origin)")))))

(deftest blackout-effect-test
  (let [frame (make-test-frame [-0.5 0.0 0.5])]
    (testing "blackout with :enabled true zeroes all RGB and keeps positions"
      (let [result (effects/apply-effect-chain
                    frame {:effects [{:effect-id :blackout :enabled? true
                                      :params {:enabled true}}]})]
        (is (every? #(= [0.0 0.0 0.0] [(point-r %) (point-g %) (point-b %)]) result))
        (is (= (mapv point-x frame) (mapv point-x result)))))
    (testing "blackout with default params (:enabled false) passes points through"
      (let [result (effects/apply-effect-chain
                    frame {:effects [{:effect-id :blackout :enabled? true :params {}}]})]
        (is (= frame result))))))

(def ^:private test-effects
  [{:id :test-shift-x :name "Test: shift x" :category :shape :parameters [] :touches :xy
    :point-kernel (fn [_ _ _ _] (reify PointKernel
                                  (run [_ a base _]
                                    (k/set-xy! a base (+ (aget a base) 0.25) (aget a (inc base)) true))))}
   {:id :test-halve-red :name "Test: halve red" :category :color :parameters [] :touches :rgb
    :point-kernel (fn [_ _ _ _] (reify PointKernel
                                  (run [_ a base _] (aset a (+ base 2) (* 0.5 (aget a (+ base 2)))))))}
   {:id :test-fails-per-point :name "Test: fails per point" :category :shape :parameters [] :touches :xy
    :point-kernel (fn [_ _ _ _] (reify PointKernel
                                  (run [_ _a _base _idx] (throw (AssertionError. "test: per point")))))}
   {:id :test-fails-to-build :name "Test: fails to build" :category :shape :parameters [] :touches :xy
    :point-kernel (fn [_ _ _ _] (throw (ex-info "test: bad params" {})))}])

(defn- call-with-test-effects
  [f]
  (run! effects/register-effect! test-effects)
  (output-errors/clear!)
  (try
    (f)
    (finally
      (output-errors/clear!)
      (swap! effects/!effect-registry #(apply dissoc % (map :id test-effects))))))

(defmacro ^:private with-test-effects [& body]
  `(call-with-test-effects (fn [] ~@body)))

(defn- instance [effect-id]
  {:id (keyword (str (name effect-id) "-1")) :effect-id effect-id :enabled? true :params {}})

(def ^:private error-frame
  [[-0.5 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0] [0.5 0.5 0.8 0.2 0.4]])

(def ^:private a-then-c
  [[-0.25 0.0 0.0 0.0 0.0] [0.25 0.0 0.5 1.0 1.0] [0.75 0.5 0.4 0.2 0.4]])

(defn- error-log-entries []
  (filterv #(#{:warn :error} (:level %)) (log-test/the-log)))

(deftest coordinate-clamp-is-per-transform-test
  (let [frame [[0.75 0.25 1.0 0.25 0.0] [-0.75 -0.25 0.0 0.0 0.0]]
        scale {:effect-id :scale :params {:x-scale 2.0}}
        half {:effect-id :scale :params {:x-scale 0.5}}
        run (fn [& stages] (effects/apply-effect-chain frame {:effects (vec stages)}))
        delayed (assoc scale :clamp-after? false)]
    (is (= [0.5 -0.5] (mapv point-x (run scale half))) "existing shows clamp at each transform")
    (is (= frame (run delayed {:effect-id :intensity :params {:amount 1.0}} half))
        "an unchecked transform preserves overshoot through a non-XY stage, including dark points")
    (is (= [0.5 -0.5] (mapv point-x (run delayed {:effect-id :translate} half)))
        "the next checked transform clamps even when its offset is zero")
    (is (= [1.0 -1.0] (mapv point-x (run delayed))) "the finished chain always bounds XY")
    (is (= frame (run {:type :group :enabled? true :items [delayed]} half)))
    (let [animated (assoc delayed :keyframe-modulator (assoc kf/default-config :enabled? true
                                                                  :keyframes [{:position 0.0 :params {:x-scale 2.0}}]))]
      (is (= frame (run animated half)) "the option belongs to the transform, not to one keyframe"))
    (with-test-effects
      (log-test/with-log
        (let [bad (instance :test-fails-per-point)]
          (is (= frame (run delayed bad half)) "the error fallback preserves intermediate coordinates")
          (is (= [1.0 -1.0] (mapv point-x (run delayed bad))) "and still bounds the result"))))))

(deftest nonfinite-xy-is-never-turned-into-a-lit-edge-test
  (let [frame [[0.75 0.25 1.0 0.0 0.0]]]
    (doseq [value [##Inf ##-Inf ##NaN] clamp? [true false]]
      (let [stage {:effect-id :scale :clamp-after? clamp? :params {:x-scale value}}]
        (is (empty? (frame-rules/sanitize-frame (effects/apply-effect-chain frame {:effects [stage]})))
            (str "invalid coordinate " value ", clamp after transform: " clamp?))))))

(deftest intermediate-clamp-on-other-xy-transforms-test
  (let [scale (fn [x] {:effect-id :scale :params {:x-scale x}})
        offset (fn [x] {:effect-id :translate :params {:x x}})
        run (fn [x y stages]
              (let [pt (first (effects/apply-effect-chain [[x y 1.0 0.0 0.0]] {:effects stages}))]
                (subvec pt 0 2)))]
    (doseq [[stage next-stage] [[(offset 0.75) (offset -0.75)]
                                [{:effect-id :corner-pin :params {:tl-x -2.0 :tr-x 2.0 :bl-x -2.0 :br-x 2.0}}
                                 (scale 0.5)]]]
      (let [[x] (run 0.75 0.0 [(assoc stage :clamp-after? false) next-stage])]
        (is (> x (first (run 0.75 0.0 [stage next-stage]))) (str (:effect-id stage)))))
    (let [bend {:effect-id :bend :params {:amount 1.0}}
          halve-y {:effect-id :scale :params {:y-scale 0.5}}]
      (is (= [0.75 0.5] [(second (run 0.0 0.5 [(assoc bend :clamp-after? false) halve-y]))
                         (second (run 0.0 0.5 [bend halve-y]))])
          "a Bend past the top clamps at once unless asked not to")
      (let [stretch {:effect-id :scale :clamp-after? false :params {:y-scale 4.0}}
            at-rest {:effect-id :bend :params {}}]
        (is (= [1.0 0.5] [(second (run 0.0 0.5 [stretch (assoc at-rest :clamp-after? false) halve-y]))
                          (second (run 0.0 0.5 [stretch at-rest halve-y]))])
            "and so does one at rest, which moves no point")))
    (let [rotate {:effect-id :rotation :params {:angle 45.0}}
          back (assoc-in rotate [:params :angle] -45.0)
          xy (run 0.9 0.9 [(assoc rotate :clamp-after? false) back])]
      (is (every? #(< (Math/abs (- (double %) 0.9)) 1e-9) xy))
      (is (< (first (run 0.9 0.9 [rotate back])) 0.8)))
    (let [scale-up (assoc (scale 2.0) :clamp-after? false)
          mirror {:effect-id :axis-transform :params {:mirror-x? true}}]
      (is (= [-0.5 0.0] (run 0.75 0.0 [scale-up mirror (scale 0.5)])))
      (is (= [-0.75 0.0] (run 0.75 0.0 [scale-up (assoc mirror :clamp-after? false) (scale 0.5)]))))))

(deftest failing-effect-skips-only-itself-test
  (with-test-effects
    (log-test/with-log
      (let [chain {:effects [(instance :test-shift-x) (instance :test-fails-per-point) (instance :test-halve-red)]}]
        (dotimes [_ 5]
          (is (= a-then-c (effects/apply-effect-chain error-frame chain))
              "a and c are applied, b is skipped"))
        (testing "inside a group"
          (is (= a-then-c (effects/apply-effect-chain
                           error-frame
                           {:effects [(instance :test-shift-x)
                                      {:type :group :id "g" :enabled? true
                                       :items [(instance :test-fails-per-point) (instance :test-halve-red)]}]}))))
        (is (= 6 (get-in (output-errors/snapshot) [[:effect :test-fails-per-point-1] :count])))
        (is (= 1 (count (error-log-entries))) "logged once")))))

(deftest effect-that-fails-to-build-is-skipped-test
  (with-test-effects
    (log-test/with-log
      (let [chain {:effects [(instance :test-shift-x) (instance :test-fails-to-build) (instance :test-halve-red)]}]
        (dotimes [_ 5]
          (is (= a-then-c (effects/apply-effect-chain error-frame chain))))
        (is (= 5 (get-in (output-errors/snapshot) [[:effect :test-fails-to-build-1] :count])))
        (is (= 1 (count (error-log-entries))) "logged once, not every frame")))))

(def ^:private unknown-mask
  {:id :mask-1 :effect-id :acme/mask :enabled? true :params {}})

(deftest unknown-effect-darkens-its-chain-test
  (with-test-effects
    (log-test/with-log
      (let [frame (make-test-frame [-0.5 0.0 0.5])
            scale {:id :s :effect-id :scale :enabled? true :params {:x-scale 0.5 :y-scale 0.5}}
            scaled (effects/apply-effect-chain frame {:effects [scale]})]
        (is (= [-0.25 0.0 0.25] (mapv point-x scaled)) "a chain of known effects: unchanged")
        (is (= [] (effects/apply-effect-chain frame {:effects [scale unknown-mask]})) "with an unknown one: dark")
        (is (= [] (effects/apply-effect-chain frame {:effects [unknown-mask scale]})) "wherever it is")
        (is (= [] (effects/apply-effect-chain frame {:effects [{:type :group :id "g" :enabled? true
                                                               :items [scale unknown-mask]}]}))
            "inside a group")
        (is (= scaled (effects/apply-effect-chain frame {:effects [scale (assoc unknown-mask :enabled? false)]}))
            "a disabled one: as if it weren't there")
        (is (= scaled (effects/apply-effect-chain frame {:effects [scale {:type :group :id "g" :enabled? false
                                                                        :items [unknown-mask]}]}))
            "in a disabled group: as if it weren't there")
        (let [deferred (atom 0)]
          (is (= [] (effects/apply-effect-chain frame {:effects [(assoc scale :clamp-after? false) unknown-mask]}
                                                {:defer-final-xy! #(swap! deferred inc)})))
          (is (zero? @deferred) "a dark chain leaves nothing for the cue to clamp"))))))

(deftest unknown-effect-is-reported-once-test
  (with-test-effects
    (log-test/with-log
      (dotimes [_ 5]
        (effects/apply-effect-chain error-frame {:effects [(instance :test-shift-x) unknown-mask]}))
      (is (= {:message "Unknown effect :acme/mask" :count 5}
             (select-keys (get (output-errors/snapshot) [:effect :mask-1]) [:message :count]))
          "under its instance's key, every frame")
      (is (= [[:warn "Unknown effect :acme/mask"]]
             (mapv (juxt :level #(re-find #"Unknown effect :acme/mask" (str (:message %)))) (error-log-entries)))
          "logged once, not every frame")
      (is (not (contains? (output-errors/snapshot) [:effect :test-shift-x-1])) "the known one isn't reported"))))

(deftest unknown-effect-ids-test
  (is (= #{} (effects/unknown-effect-ids nil)))
  (is (= #{} (effects/unknown-effect-ids {:cue-chains {[0 0] {:items [{:type :preset :effects [{:effect-id :scale}]}]}}})))
  (is (= #{:acme/mask :strobe-x}
         (effects/unknown-effect-ids
          {:cue-chains {[0 0] {:items [{:type :group :items [{:type :preset :effects [{:effect-id :scale} unknown-mask]}]}]}}
           :effect-chains {[1 0] {:items [{:effect-id :strobe-x :enabled? false}]}}
           :projector-effects {:p1 {:items [{:effect-id :rgb-curves}]}}
           :shows {:s {:items [{:effects [{:effect-id :acme/mask}]}]}}}))
      "at any depth, enabled or not, each id once")
  (is (= #{} (effects/unknown-effect-ids {:automation-edit {:effect-id #uuid "00000000-0000-4000-8000-000000000001"}}))
      "only a keyword names an effect"))

(deftest a-nan-parameter-is-reported-once-per-effect-test
  (output-errors/clear!)
  (try
    (log-test/with-log
      (let [frame [[0.0 0.0 1.0 1.0 1.0]]
            dim (fn [id amount] {:id id :effect-id :intensity :enabled? true :params {:amount amount}})
            chain! (fn [& fx] (effects/apply-effect-chain frame {:effects (vec fx)}))]
        (testing "review 03 #16: a NaN amount darkens the point, and [:effect-params id] says why"
          (is (Double/isNaN (double (nth (first (chain! (dim :a ##NaN))) 2))))
          (is (= #{[:effect-params :a]} (set (keys (output-errors/snapshot)))))
          (is (re-find #"Intensity" (:message (get (output-errors/snapshot) [:effect-params :a])))))
        (testing "every frame it stays NaN counts again, under the one key, logged once"
          (chain! (dim :a ##NaN))
          (chain! (dim :a ##NaN))
          (is (= 3 (get-in (output-errors/snapshot) [[:effect-params :a] :count])))
          (is (= 1 (count (error-log-entries)))))
        (testing "a NaN among a modulator's numbers, or a keyframe's, each under its own key"
          (chain! (dim :b {:type :sine :min ##NaN :max 1.0 :period 1.0})
                  (assoc (dim :c 1.0) :keyframe-modulator {:enabled? true :driver :time :period 4.0
                                                           :keyframes [{:position 0.0 :params {:amount 1.0}}
                                                                       {:position 1.0 :params {:amount ##NaN}}]}))
          (is (= #{[:effect-params :a] [:effect-params :b] [:effect-params :c]} (set (keys (output-errors/snapshot))))))
        (testing "a number again: cleared, and the point is the number's"
          (is (= [[0.0 0.0 0.5 0.5 0.5]] (chain! (dim :a 0.5))))
          (is (= #{[:effect-params :b] [:effect-params :c]} (set (keys (output-errors/snapshot))))))
        (testing "a switched-off effect is never read, nor reported"
          (output-errors/clear!)
          (chain! (assoc (dim :d ##NaN) :enabled? false))
          (is (= {} (output-errors/snapshot))))))
    (finally (output-errors/clear!))))

(deftest nan-inside-a-knob-is-reported-test
  (output-errors/clear!)
  (try
    (log-test/with-log
      (effects/apply-effect-chain [[0.0 0.0 1.0 1.0 1.0]]
                                  {:effects [{:id :k :effect-id :intensity :enabled? true
                                              :params {:amount {:type :sine :min 0.0 :period 1.0
                                                                :max {:type :midi :channel 1 :cc 21 :min ##NaN :max 1.0}}}}]})
      (is (= #{[:effect-params :k]} (set (keys (output-errors/snapshot))))
          "a NaN in the knob on a modulator's Max is the parameter's, reported as one"))
    (finally (output-errors/clear!))))

(deftest chain-without-errors-is-unchanged-test
  (with-test-effects
    (let [frame (make-test-frame [-0.8 -0.3 0.0 0.4 0.9])
          chain {:effects [{:id :e1 :effect-id :set-hue :enabled? true
                            :params {:hue {:type :pos-x :min 0.0 :max 360.0}}}
                           {:type :group :id "g" :enabled? true
                            :items [{:id :e2 :effect-id :hue-shift :enabled? true :params {:degrees 90.0}}
                                    {:id :e3 :effect-id :test-fails-per-point :enabled? false :params {}}]}
                           {:id :e4 :effect-id :test-shift-x :enabled? true :params {}}
                           {:id :e5 :effect-id :test-halve-red :enabled? true :params {}}]}
          timing-ctx {:time-ms 250 :bpm 120.0}
          composed (with-redefs-fn {#'effects/apply-pairs-one-by-one
                                    (fn [& _] (throw (ex-info "the single pass fell back" {})))}
                     #(effects/apply-effect-chain frame chain timing-ctx))
          one-by-one (with-redefs-fn {#'effects/chain-stages
                                      (fn [& _] (throw (ex-info "the composed pass fails" {})))}
                       #(effects/apply-effect-chain frame chain timing-ctx))]
      (is (= composed one-by-one)
          "applying the effects one at a time gives the same frame"))))

(defn- sine [lo hi period] {:type :sine :min lo :max hi :period period})

(def ^:private half-a-beat-in
  {:accumulated-beats 0.5 :accumulated-ms 250.0 :phase-offset 0.0 :effective-beats 0.5
   :time-ms 250.0 :bpm 120.0})

(def ^:private three-modulated-params
  {:effects [{:id :hue :effect-id :hue-shift :enabled? true :params {:degrees (sine 0.0 180.0 2.0)}}
             {:id :filter :effect-id :color-filter :enabled? true
              :params {:r-mult (sine 0.2 1.0 1.0) :g-mult (sine 0.5 1.0 4.0) :b-mult 1.0}}]})

(defn- contexts-built
  [f]
  (let [calls (atom {:make-context 0 :make-base-context 0})
        make-context mod/make-context
        make-base-context mod/make-base-context]
    (with-redefs [mod/make-context (fn [m] (swap! calls update :make-context inc) (make-context m))
                  mod/make-base-context (fn [m] (swap! calls update :make-base-context inc) (make-base-context m))]
      (f))
    @calls))

(deftest one-context-per-chain-test
  (let [frame (make-test-frame [-0.5 0.0 0.5])]
    (testing "three modulated parameters share the chain's one context"
      (is (= {:make-context 1 :make-base-context 0}
             (contexts-built #(effects/apply-effect-chain frame three-modulated-params (into {} half-a-beat-in))))))
    (testing "per-point parameters without a compiled form share one base context"
      (with-redefs [mod/compile-per-point-modulator (constantly nil)]
        (is (= {:make-context 0 :make-base-context 1}
               (contexts-built
                #(effects/apply-effect-chain
                  frame
                  {:effects [{:id :hue :effect-id :set-hue :enabled? true
                              :params {:hue {:type :pos-x :min 0.0 :max 360.0}}}
                             {:id :filter :effect-id :color-filter :enabled? true
                              :params {:r-mult {:type :pos-y :min 0.0 :max 1.0} :g-mult 1.0 :b-mult 1.0}}]}
                  half-a-beat-in))))))
    (testing "a chain whose parameters are all static builds none, also through resolve-params-global (blackout)"
      (is (= {:make-context 0 :make-base-context 0}
             (contexts-built
              #(effects/apply-effect-chain
                frame
                {:effects [{:id :hue :effect-id :hue-shift :enabled? true :params {:degrees 90.0}}
                           {:id :off :effect-id :blackout :enabled? true :params {:enabled false}}]}
                half-a-beat-in)))))))

(defn- each-param-its-own-context
  [frame chain timing-ctx]
  (reduce (fn [frame {:keys [effect-id params]}]
            (points/run-effect effect-id params frame timing-ctx))
          frame
          (:effects chain)))

(deftest mod-context-is-built-once-per-timing-context-test
  (let [frame (make-test-frame [-0.5 0.0 0.5])
        timing-ctx (into {} half-a-beat-in)
        later (assoc timing-ctx :accumulated-beats 0.75 :effective-beats 0.75)
        items (fn [ctx] (mapv (fn [_] (effects/apply-effect-chain frame three-modulated-params ctx)) (range 3)))]
    (testing "three items' chains at one timing context share its one context"
      (is (= {:make-context 1 :make-base-context 0} (contexts-built #(items timing-ctx)))))
    (testing "what they draw is what a context per parameter draws"
      (is (= (repeat 3 (each-param-its-own-context frame three-modulated-params timing-ctx)) (items timing-ctx))))
    (testing "a changed timing context, though equal, gets a context of its own, never the last one"
      (is (= {:make-context 1 :make-base-context 0} (contexts-built #(items (into {} timing-ctx))))))
    (testing "a later timing context reads its own time"
      (let [expected (repeat 3 (each-param-its-own-context frame three-modulated-params later))
            drawn (atom nil)]
        (is (= {:make-context 1 :make-base-context 0} (contexts-built #(reset! drawn (items later)))))
        (is (= expected @drawn)))
      (is (not= (items timing-ctx) (items later))))))

(deftest chain-takes-a-timing-context-test
  (let [frame [[-0.5 0.0 1.0 0.2 0.0] [0.0 0.0 0.0 1.0 0.3] [0.5 0.0 0.4 0.1 0.9]]
        at (fn [timing-ctx] (effects/apply-effect-chain frame three-modulated-params timing-ctx))]
    (testing "the chain's one context gives the frame a context per parameter gives"
      (is (= (each-param-its-own-context frame three-modulated-params half-a-beat-in)
             (at half-a-beat-in)))
      (is (not= (at half-a-beat-in) (at (assoc half-a-beat-in :accumulated-beats 0.75 :effective-beats 0.75)))
          "a quarter beat later, another frame: the modulators read the context's time"))
    (testing "the effects get the context's time: trace fade half a beat in"
      (let [fade {:effects [{:id :fade :effect-id :trace-fade :enabled? true
                             :params {:period 1.0 :tail-length 0.5}}]}]
        (is (= (each-param-its-own-context frame fade half-a-beat-in)
               (effects/apply-effect-chain frame fade half-a-beat-in)))))
    (testing "without a timing context, a static chain still applies"
      (let [shift {:effects [{:id :hue :effect-id :hue-shift :enabled? true :params {:degrees 90.0}}]}]
        (is (= (each-param-its-own-context frame shift nil)
               (effects/apply-effect-chain frame shift)))
        (is (not= frame (effects/apply-effect-chain frame shift)))))))

(deftest resolve-effect-params-keyframes-then-params-test
  (let [scale {:effect-id :scale :enabled? true
               :params {:uniform? true :x-scale (sine 0.0 2.0 4.0)}}
        at (fn [instance timing-ctx] (effects/resolve-effect-params instance timing-ctx))]
    (testing "the params, the defaults under them, modulators read at the context's time"
      (let [p (at scale half-a-beat-in)]
        (is (true? (:uniform? p)))
        (is (= 1.0 (:y-scale p)) "a default")
        (is (number? (:x-scale p)) "the sine, resolved")
        (is (= (mod/resolve-param (sine 0.0 2.0 4.0) (mod/make-context half-a-beat-in)) (:x-scale p)))))
    (testing "an enabled keyframe animation wins over the params"
      (let [keyed (assoc scale :keyframe-modulator
                         {:enabled? true :period 4.0 :time-unit :beats
                          :keyframes [{:position 0.0 :params {:uniform? false :x-scale 0.0} :interpolation :linear}
                                      {:position 1.0 :params {:uniform? true :x-scale 4.0} :interpolation :linear}]})
            p (at keyed {:accumulated-beats 2.0 :accumulated-ms 1000.0 :phase-offset 0.0 :effective-beats 2.0 :time-ms 1000.0 :bpm 120.0})]
        (is (false? (:uniform? p)) "a switch holds the earlier keyframe's")
        (is (< 1.9 (double (:x-scale p)) 2.1) "numbers between keyframes interpolate: half way")
        (is (= 1.0 (:y-scale p)) "what no keyframe sets is the default")
        (is (= (:x-scale (at scale half-a-beat-in))
               (:x-scale (at (assoc-in keyed [:keyframe-modulator :enabled?] false) half-a-beat-in)))
            "a disabled one is ignored")))
    (testing "an unknown effect: its params as they are"
      (is (= {:x 1} (at {:effect-id :nope :params {:x 1}} half-a-beat-in))))))

(deftest reroute-table-resolves-as-itself-test
  (let [table {:auto/left :auto/odd :auto/right :auto/even}
        rr {:effect-id :reroute :enabled? true :params {:table table}}
        mid {:accumulated-beats 2.0 :accumulated-ms 1000.0 :phase-offset 0.0 :effective-beats 2.0 :time-ms 1000.0 :bpm 120.0}]
    (is (identical? table (:table (effects/resolve-effect-params rr half-a-beat-in))) "the table itself")
    (is (= {} (:table (effects/resolve-effect-params (assoc rr :params {}) half-a-beat-in))) "none: the default, empty")
    (let [looks-like-a-modulator {:type :sine :active? true :min 0.0 :max 1.0}]
      (is (identical? looks-like-a-modulator
                      (:table (effects/resolve-effect-params (assoc-in rr [:params :table] looks-like-a-modulator) half-a-beat-in)))
          "a table a modulator never reads, whatever its keys"))
    (testing "a keyframe animation never changes it: it isn't keyframable"
      (let [keyed (assoc rr :keyframe-modulator
                         {:enabled? true :period 4.0 :time-unit :beats
                          :keyframes [{:position 0.0 :params {:table {:auto/left :all}} :interpolation :linear}
                                      {:position 1.0 :params {:table {:auto/right :all}} :interpolation :linear}]})]
        (is (identical? table (:table (effects/resolve-effect-params keyed mid))))
        (is (= {} (:table (effects/resolve-effect-params (update keyed :params dissoc :table) mid))) "no table of its own: the default")))))

(def ^:private cc-7-up
  {:time-ms 0.0 :bpm 120.0 :input-values {[:midi 0 7] 1.0}})

(defn- cc-7 [lo hi] {:type :midi :channel 1 :cc 7 :min lo :max hi})

(defn- scaled-x
  [x-scale & {:keys [keyframes]}]
  (ffirst (effects/apply-effect-chain [[0.1 0.0 1.0 1.0 1.0]]
                                      {:effects [(cond-> {:id :s :effect-id :scale :enabled? true
                                                          :params {:x-scale x-scale :y-scale 1.0}}
                                                   keyframes (assoc :keyframe-modulator keyframes))]}
                                      cc-7-up)))

(defn- close-to? [expected actual] (< (Math/abs (- (double expected) (double actual))) 1e-9))

(deftest a-modulated-parameter-stays-in-its-declared-range-test
  (testing "a modulator past the max gives the max: CC 7 up on 0 to 10 is 10, so 5"
    (is (close-to? 0.5 (scaled-x (cc-7 0.0 10.0)))))
  (testing "past the min, the min"
    (is (close-to? -0.5 (scaled-x (cc-7 0.0 -10.0)))))
  (testing "inside the range, as it is"
    (is (close-to? 0.3 (scaled-x (cc-7 0.0 3.0)))))
  (testing "per point, compiled and interpreted: pos-x from 0 to 10 is 5.5 at x 0.1, so 5"
    (is (close-to? 0.5 (scaled-x {:type :pos-x :min 0.0 :max 10.0})))
    (with-redefs [mod/compile-per-point-modulator (constantly nil)]
      (is (close-to? 0.5 (scaled-x {:type :pos-x :min 0.0 :max 10.0})))))
  (testing "a switched-off modulator holding 8: 5"
    (is (close-to? 0.5 (scaled-x {:type :sine :active? false :min 0.0 :max 10.0 :value 8.0}))))
  (testing "a keyframe animation's 8, by time and per point: 5"
    (let [keyframes (fn [driver] {:enabled? true :driver driver :period 4.0 :time-unit :beats
                                  :keyframes [{:position 0.0 :params {:x-scale 8.0 :y-scale 1.0}}
                                              {:position 1.0 :params {:x-scale 8.0 :y-scale 1.0}}]})]
      (is (close-to? 0.5 (scaled-x 1.0 :keyframes (keyframes :time))))
      (is (close-to? 0.5 (scaled-x 1.0 :keyframes (keyframes :pos-x))))))
  (testing "a static 8 is the user's: as it is"
    (is (close-to? 0.8 (scaled-x 8.0))))
  (testing "resolved once too: a Scale's X Scale runs -5 to 5"
    (is (= 5.0 (:x-scale (effects/resolve-effect-params {:effect-id :scale :params {:x-scale (cc-7 0.0 20.0)}} cc-7-up))))))

(deftest a-step-gliding-round-stays-inside-its-parameter-test
  (let [at (fn [effect-id k step pulse]
             (k (effects/resolve-effect-params {:effect-id effect-id :params {k step}} (assoc cc-7-up :pulses {:hit pulse}))))]
    (is (close-to? 135.0 (at :hue-shift :degrees
                             {:type :step :active? true :source :hit :min -180.0 :max 180.0 :steps 4 :order :down :wrap? true :glide 1.0}
                             {:count 4 :beats 0.5}))
        "Hue Shift half way from -180 down to 90: 135, not held at -180")
    (is (close-to? 30.9375 (at :rotation :angle
                               {:type :step :active? true :source :hit :values [315.0 45.0] :order :up :wrap? true :glide 1.0}
                               {:count 3 :beats 0.75}))
        "Rotation from 315 up to 45: past 360 it goes on from 0, not held at 360")))

(def ^:private d-trace-params
  {:time-unit :seconds :direction :reverse :wave-shape :smooth :period 2.0 :tail-length 0.3 :min-brightness 0.0})

(defn- d-trace-frames
  [params keyframes times]
  (let [frame (mapv (fn [i] [(- (* i 0.2) 0.9) 0.0 1.0 1.0 1.0]) (range 10))]
    (output-errors/clear!)
    (vec (for [ms times]
           (effects/apply-effect-chain frame
                                       {:effects [(cond-> {:id :tf :effect-id :trace-fade :enabled? true :params params}
                                                    keyframes (assoc :keyframe-modulator {:enabled? true :driver :point-index
                                                                                          :keyframes keyframes}))]}
                                       {:time-ms ms :bpm 120.0 :accumulated-ms ms
                                        :accumulated-beats (/ ms 500.0) :effective-beats (/ ms 500.0)})))))

(defn- d-same-frames? [a b]
  (and (= (count a) (count b))
       (every? true? (map (fn [fa fb] (and (= (count fa) (count fb))
                                           (every? true? (map (fn [p q] (every? true? (map #(< (Math/abs (- (double %1) (double %2))) 1e-9) p q)))
                                                              fa fb))))
                          a b))))

(deftest spatial-keyframes-keep-choice-params-test
  (let [times [0.0 250.0 700.0 1300.0]
        plain (d-trace-frames d-trace-params nil times)
        keyed (d-trace-frames d-trace-params [{:position 0.0 :params d-trace-params}
                                              {:position 1.0 :params d-trace-params}]
                              times)
        errors (output-errors/snapshot)]
    (is (= {} errors))
    (is (d-same-frames? plain keyed) "review 03 #7: under identical keyframes, the frames of no keyframes, its Seconds and Reverse kept")
    (is (not= (d-trace-frames (assoc d-trace-params :time-unit :beats :direction :forward) nil times) plain)
        "the choices change the frames, so the test can see them")))

(deftest spatial-keyframe-with-a-non-number-skips-only-that-key-test
  (let [times [0.0 250.0 700.0 1300.0]
        kf (fn [position params] {:position position :params (merge d-trace-params params)})
        lacking (fn [keyframe k] (update keyframe :params dissoc k))
        keyed (fn [& keyframes]
                (let [frames (d-trace-frames d-trace-params (vec keyframes) times)]
                  [frames (output-errors/snapshot)]))
        [good] (keyed (kf 0.0 {:tail-length 0.3}) (kf 1.0 {:tail-length 0.6}))]
    (is (not (d-same-frames? (d-trace-frames d-trace-params nil times) good)) "the keyframes animate Tail Length, so the cases can see it")
    (testing "review 03 #7: a number the effect declares reads as the editor shows each keyframe, so text where it goes, or none, is its default there (Period 1.0, Tail Length 0.3), and the key still runs along the points"
      (doseq [[odd shown] [[[(kf 0.0 {}) (kf 1.0 {:period "2"})] [(kf 0.0 {}) (kf 1.0 {:period 1.0})]]
                           [[(kf 0.0 {:period "2"}) (kf 1.0 {})] [(kf 0.0 {:period 1.0}) (kf 1.0 {})]]
                           [[(lacking (kf 0.0 {}) :tail-length) (kf 1.0 {:tail-length 0.6})] [(kf 0.0 {:tail-length 0.3}) (kf 1.0 {:tail-length 0.6})]]
                           [[(kf 0.0 {:tail-length 0.6}) (lacking (kf 1.0 {}) :tail-length)] [(kf 0.0 {:tail-length 0.6}) (kf 1.0 {:tail-length 0.3})]]]]
        (let [[frames errors] (apply keyed odd)
              [expected] (apply keyed shown)]
          (is (= {} errors) "nothing failed")
          (is (d-same-frames? expected frames) (pr-str (mapv :params odd))))))
    (testing "text in every keyframe: the effect's default, never the text, so the effect still runs"
      (let [[frames errors] (keyed (kf 0.0 {:period "2"}) (kf 1.0 {:period "2"}))
            [expected] (keyed (kf 0.0 {:period 1.0}) (kf 1.0 {:period 1.0}))]
        (is (= {} errors))
        (is (d-same-frames? expected frames))))
    (testing "keyframes out of position order: a choice from the first by position, as the evaluators read them"
      (let [[frames errors] (keyed (kf 1.0 {:direction :forward :tail-length 0.6}) (kf 0.0 {:direction :reverse :tail-length 0.3}))]
        (is (= {} errors))
        (is (d-same-frames? good frames) "Reverse, from the keyframe at 0")))
    (testing "a choice the first keyframe lacks: the first that has it"
      (let [[frames] (keyed (lacking (kf 0.0 {:tail-length 0.3}) :direction) (kf 1.0 {:tail-length 0.6}))]
        (is (d-same-frames? good frames) "Reverse, not the effect's default, Forward")))
    (testing "keyframes that can't be read (a position that is text, or :keyframes 5) skip their effect alone, reported, and the chain's next effect still runs"
      (let [frame [[0.0 0.0 1.0 1.0 1.0] [0.5 0.0 1.0 1.0 1.0]]
            half {:id :half :effect-id :intensity :enabled? true :params {:amount 0.5}}]
        (doseq [driver [:point-index :time]
                keyframes [[(kf 0.0 {}) (kf "1" {})] 5]]
          (output-errors/clear!)
          (let [out (effects/apply-effect-chain frame
                                                {:effects [{:id :tf :effect-id :trace-fade :enabled? true :params d-trace-params
                                                            :keyframe-modulator {:enabled? true :driver driver :keyframes keyframes}}
                                                           half]}
                                                {:time-ms 0.0 :bpm 120.0 :accumulated-ms 0.0 :accumulated-beats 0.0 :effective-beats 0.0})]
            (is (= [[0.0 0.0 0.5 0.5 0.5] [0.5 0.0 0.5 0.5 0.5]] out) (pr-str driver keyframes))
            (is (= #{[:effect :tf]} (set (keys (output-errors/snapshot)))) (pr-str driver keyframes))))
        (output-errors/clear!)))))

(deftest zone-stage-effects-register-test
  (let [reroute (effects/get-effect :reroute)
        frame [[0.1 0.2 1.0 0.5 0.0] [0.3 0.4 0.0 1.0 1.0]]]
    (is (= "Reroute" (:name reroute)))
    (is (= :zone (:category reroute)))
    (is (= #{:global} (:scope reroute)) "offered on the effects grid only")
    (is (effects/zone-stage-effect? reroute))
    (is (identical? frame (effects/apply-effect-chain frame {:effects [{:effect-id :reroute :params {}}]}))
        "as a point effect it does nothing: nothing reads it there")
    (is (= reroute/parameters (:parameters reroute)))
    (is (= zone-remap/run-reroute (:run-zones reroute)) "the stage runs it")
    (is (= {:renderer :reroute} (:ui-hints reroute)))
    (is (= [:reroute] (mapv :id (filter effects/zone-stage-effect? (effects/list-effects)))) "the zone stage's one effect")
    (is (not (effects/zone-stage-effect? (effects/get-effect :scale))))
    (is (not (effects/zone-stage-effect? nil)))))

(deftest zone-stage-effects-register-their-reach-test
  (let [state {:projectors {:p1 {:name "P1" :host "10.0.0.1"} :p2 {:name "P2" :host "10.0.0.2"}}
               :zone-groups {:crowd {:name "Crowd"}}}
        table {:table {:auto/left :crowd :crowd :auto/right}}]
    (is (= (reroute/reach table) ((:reach (effects/get-effect :reroute)) state table)))
    (is (every? (comp fn? :reach) (filter effects/zone-stage-effect? (effects/list-effects)))
        "every zone-stage effect says where it can send pictures")
    (is (not-any? :reach (remove effects/zone-stage-effect? (effects/list-effects))) "a point effect sends none anywhere")))

(deftest at-reads-every-resolver-as-it-gives-test
  (let [ctx {:point-count 10}
        resolvers {:number (effects/make-param-resolver :a {:a 3} 0 120 ctx)
                   :global (effects/make-param-resolver :a {:a {:type :midi :channel 0 :cc 1 :min 10.0 :max 50.0}} 0 120
                                                        {:timing-ctx {:input-values {[:midi 0 1] 0.5}}})
                   :compiled (effects/make-param-resolver :a {:a (mod/bounded {:type :pos-x :min 0.0 :max 4.0} 0.0 3.0)} 0 120 ctx)
                   :keyword (fn [_ _ _] 7)
                   :wrapped (let [r (effects/make-param-resolver :a {:a 2.5} 0 120 ctx)] (fn [x y idx] (double (r x y idx))))}]
    (doseq [[k r] resolvers
            idx [0 9 1000]]
      (testing k
        (is (= (double (r 0.25 -0.5 idx)) (effects/at r 0.25 -0.5 idx)))))))

(deftest defaults-are-cached-when-an-effect-registers-test
  (let [scale (effects/get-effect :scale)]
    (try
      (is (= (effects/default-params scale) (effects/get-default-params :scale)))
      (is (= {:x-scale 1.5 :y-scale 1.0 :uniform? false :smart? false} (effects/merge-with-defaults :scale {:x-scale 1.5})))
      (let [bigger (assoc-in scale [:parameters 0 :default] 7.0)]
        (effects/register-effect! bigger)
        (is (= 7.0 (:x-scale (effects/get-default-params :scale))) "registered again: the new defaults")
        (is (= bigger (effects/get-effect :scale)) "the cache isn't part of the definition"))
      (is (nil? (meta (:scale (:effects (registries/descriptors))))) "nor published")
      (is (nil? (effects/get-default-params :no-such-effect)))
      (finally
        (effects/register-effect! scale)))))

(defn- params-got
  [instance timing-ctx]
  (let [got (atom nil)
        id (:effect-id instance)
        registered (effects/get-effect id)]
    (with-redefs [effects/get-effect (fn [effect-id]
                                       (if (= effect-id id)
                                         (-> registered
                                             (dissoc :point-kernel)
                                             (assoc :frame-op (fn [_ _ params _] (reset! got params) nil)))
                                         (get @effects/!effect-registry effect-id)))]
      (effects/make-effect-stage instance {:point-count 1 :timing-ctx timing-ctx}))
    @got))

(def ^:private e1 #uuid "00000000-0000-4000-8000-0000000b00e1")
(def ^:private e7 #uuid "00000000-0000-4000-8000-0000000b00e7")

(defn- scale-fx
  [params & {:as more}]
  (merge {:id e1 :effect-id :scale :enabled? true :params params} more))

(def ^:private clip-ctx {:clip-own-beats 2.0 :effective-beats 2.0 :accumulated-beats 2.0 :time-ms 1000.0 :bpm 120.0})

(defn- envelope [k v] {:automation {k [[0.0 v]]}})

(defn- time-keyframes
  [k v]
  {:keyframe-modulator {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                        :edge-behavior :clamp :normalize? true
                        :keyframes [{:position 0.0 :params {k v}} {:position 1.0 :params {k v}}]}})

(deftest automated-param-table-test
  (testing "what a parameter gets: the curve, over a modulator, or its own value"
    (is (close? 2.0 (:x-scale (params-got (scale-fx {:x-scale 1.0} (envelope :x-scale 0.7)) clip-ctx))))
    (is (close? 0.5 (:x-scale (params-got (scale-fx {:x-scale {:type :sine :min 0.5 :max 2.0 :period 4}} (envelope :x-scale 0.55))
                                          clip-ctx)))
        "the curve wins over a modulator while it covers the beat")
    (is (close? 1.0 (:x-scale (params-got (scale-fx {:x-scale 1.0}) clip-ctx))) "no automation")
    (is (close? 2.0 (:x-scale (params-got (scale-fx {:x-scale 1.0} (time-keyframes :x-scale 2.0)) clip-ctx))) "keyframes alone")
    (is (close? 1.0 (:x-scale (params-got (scale-fx {:x-scale 1.0} (merge (time-keyframes :x-scale 2.0) (envelope :x-scale 0.6)))
                                          clip-ctx)))
        "the curve wins over keyframes for its own key")
    (is (close? 1.0 (:x-scale (params-got (scale-fx {:x-scale 1.0}
                                                    (merge (assoc-in (time-keyframes :x-scale 2.0) [:keyframe-modulator :driver] :pos-x)
                                                           (envelope :x-scale 0.6)))
                                          clip-ctx)))
        "spatial keyframes: a number, the same at every point")
    (let [kpps (:kpps (params-got {:id e1 :effect-id :decimate :enabled? true :params {:kpps 25} :automation {:kpps [[0.0 0.47]]}}
                                  clip-ctx))]
      (is (= 48 kpps) "1 + 0.47 × 99 = 47.53, rounded")
      (is (instance? Long kpps)))
    (is (false? (:uniform? (params-got (scale-fx {:x-scale 1.0 :uniform? false} (envelope :uniform? 1.0)) clip-ctx)))
        "a flag has no number spec: unchanged")
    (is (close? 180.0 (:hue (params-got {:id e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}
                                        {:effective-beats 2.0 :time-ms 1000.0 :bpm 120.0 :param-automation {e7 {:hue 0.5}}})))
        "a track effect's curve")
    (is (close? 1.0 (:x-scale (params-got (scale-fx {:x-scale 1.0} (assoc (envelope :x-scale 0.7) :automation-off #{:x-scale}))
                                          clip-ctx)))
        "a key in :automation-off keeps its own value")))

(deftest no-automation-leaves-the-params-as-they-are-test
  (let [params {:x-scale 1.0}
        as-given (merge (effects/get-default-params :scale) params)]
    (is (= as-given (params-got (scale-fx params) clip-ctx)) "no envelope, no curve")
    (is (= as-given (params-got (scale-fx params (envelope :x-scale 0.7)) (dissoc clip-ctx :clip-own-beats)))
        "an envelope outside a clip's context")
    (is (= as-given (params-got (scale-fx params) (assoc clip-ctx :param-automation {e7 {:x-scale 0.7}})))
        "curves for another effect")))

(deftest resolve-effect-params-ignores-automation-test
  (let [fx {:id e1 :effect-id :reroute :enabled? true :params {:table {:auto/left :auto/right}}}
        driven (assoc fx :automation {:table [[0.0 1.0]]})
        ctx (assoc clip-ctx :param-automation {e1 {:table 1.0}})]
    (is (= (effects/resolve-effect-params fx clip-ctx) (effects/resolve-effect-params driven ctx)))))

(deftest zone-stage-effects-are-never-automated-test
  (is (= {} (effects/number-specs :reroute)) "a Reroute: nothing to drive")
  (let [fx {:id e1 :effect-id :reroute :enabled? true :params {:table {:auto/left :auto/right}}}
        ctx (assoc clip-ctx :param-automation {e1 {:table 1.0}})]
    (is (= (params-got fx clip-ctx) (params-got (assoc fx :automation {:table [[0.0 1.0]]}) ctx)))))

(deftest envelope-outside-a-clip-chain-is-inert-test
  (let [fx (scale-fx {:x-scale 1.0} (envelope :x-scale 0.7))
        grid-ctx {:effective-beats 2.0 :accumulated-beats 2.0 :time-ms 1000.0 :bpm 120.0}]
    (is (close? 1.0 (:x-scale (params-got fx grid-ctx))) "a grid cell's or a track's effect: no :clip-own-beats")
    (is (close? 1.0 (:x-scale (params-got (scale-fx {:x-scale 1.0}) (assoc grid-ctx :param-automation {e7 {:x-scale 0.7}}))))
        "another effect's curve")))

(deftest overridden-key-plays-its-static-value-test
  (testing "an envelope: the key in :automation-off plays :params, the others follow"
    (let [fx (assoc (scale-fx {:x-scale 2.0 :y-scale 1.0} {:automation {:x-scale [[0.0 0.7]] :y-scale [[0.0 0.55]]}})
                    :automation-off #{:x-scale})
          got (params-got fx clip-ctx)]
      (is (close? 2.0 (:x-scale got)))
      (is (close? 0.5 (:y-scale got)))))
  (testing "a track curve: the same"
    (let [fx {:id e7 :effect-id :scale :enabled? true :params {:x-scale 2.0 :y-scale 1.0} :automation-off #{:x-scale}}
          got (params-got fx (assoc clip-ctx :param-automation {e7 {:x-scale 0.7 :y-scale 0.55}}))]
      (is (close? 2.0 (:x-scale got)))
      (is (close? 0.5 (:y-scale got)))))
  (testing "∿ on an overridden key: its modulator plays"
    (let [fx {:id e7 :effect-id :scale :enabled? true :params {:x-scale {:type :sine :min 1.5 :max 1.5 :period 4}}
              :automation-off #{:x-scale}}]
      (is (= :sine (:type (:x-scale (params-got fx (assoc clip-ctx :param-automation {e7 {:x-scale 0.7}})))))))))

(deftest touched-key-plays-its-hand-value-test
  (testing "a touch while recording (C-4.6): the touched key plays :params, as :automation-off does, the others follow"
    (let [fx (scale-fx {:x-scale 2.0 :y-scale 1.0} {:automation {:x-scale [[0.0 0.7]] :y-scale [[0.0 0.55]]}})
          got (params-got fx (assoc clip-ctx :automation-touch {e1 #{:x-scale}}))]
      (is (close? 2.0 (:x-scale got)))
      (is (close? 0.5 (:y-scale got)))))
  (testing "a track curve's key the same"
    (let [fx {:id e7 :effect-id :set-hue :enabled? true :params {:hue 90.0}}
          ctx {:effective-beats 2.0 :time-ms 1000.0 :bpm 120.0 :param-automation {e7 {:hue 0.125}}}]
      (is (close? 45.0 (:hue (params-got fx ctx))) "untouched: a3's value")
      (is (close? 90.0 (:hue (params-got fx (assoc ctx :automation-touch {e7 #{:hue}})))) "touched: the hand's")))
  (testing "another effect's touch changes nothing"
    (is (close? 2.0 (:x-scale (params-got (scale-fx {:x-scale 1.0} (envelope :x-scale 0.7))
                                          (assoc clip-ctx :automation-touch {e7 #{:x-scale}})))))))

(defn- setups-built
  [f]
  (let [calls (atom 0)
        merge-with-defaults effects/merge-with-defaults]
    (with-redefs [effects/merge-with-defaults (fn [id ps] (swap! calls inc) (merge-with-defaults id ps))]
      (f))
    @calls))

(defn- x-of [frame] (mapv #(% t/X) frame))

(deftest instance-setup-cache-misses-on-edit-test
  (let [frame (make-test-frame [-0.5 0.0 0.5])
        fx {:id (random-uuid) :effect-id :scale :enabled? true :params {:x-scale 0.5}}
        play (fn [fx] (effects/apply-effect-chain frame {:effects [fx]} (into {} half-a-beat-in)))]
    (testing "the same instance, tick after tick: set up once"
      (is (= 1 (setups-built #(dotimes [_ 5] (play fx)))))
      (is (= [-0.25 0.0 0.25] (x-of (play fx)))))
    (testing "an edited instance misses, and plays its edit"
      (let [edited (assoc-in fx [:params :x-scale] 2.0)]
        (is (= 1 (setups-built #(dotimes [_ 5] (play edited)))))
        (is (= [-1.0 0.0 1.0] (x-of (play edited))))))
    (testing "an equal instance that isn't the same one misses too"
      (is (= 1 (setups-built #(play (into {} fx))))))
    (testing "an effect registered again misses, and plays its new defaults"
      (let [scale (effects/get-effect :scale)
            defaulted {:id (random-uuid) :effect-id :scale :enabled? true :params {}}]
        (try
          (play defaulted)
          (effects/register-effect! (assoc-in scale [:parameters 0 :default] 0.5))
          (is (= 1 (setups-built #(play defaulted))))
          (is (= [-0.25 0.0 0.25] (x-of (play defaulted))))
          (finally
            (effects/register-effect! scale)))))
    (testing "time keyframes are set up again each tick, at the tick's time"
      (let [keyed (merge fx (time-keyframes :x-scale 2.0))]
        (is (= 3 (setups-built #(dotimes [_ 3] (play keyed)))))
        (is (= [-1.0 0.0 1.0] (x-of (play keyed))))))
    (testing "an instance made each tick is set up each time, and never remembered"
      (let [fresh (effects/made-each-tick fx)
            ^java.util.Map setups @#'effects/setups]
        (.clear setups)
        (is (= 3 (setups-built #(dotimes [_ 3] (play fresh)))))
        (is (zero? (.size setups)))
        (is (= [-0.25 0.0 0.25] (x-of (play fresh))))))
    (testing "spatial keyframes are set up once"
      (let [spatial (merge fx (assoc-in (time-keyframes :x-scale 2.0) [:keyframe-modulator :driver] :pos-x))]
        (is (= 1 (setups-built #(dotimes [_ 3] (play spatial)))))))))

(deftest cached-setup-reports-a-nan-every-tick-test
  (output-errors/clear!)
  (try
    (log-test/with-log
      (let [fx {:id :nan-tick :effect-id :intensity :enabled? true :params {:amount ##NaN}}
            play #(effects/apply-effect-chain [[0.0 0.0 1.0 1.0 1.0]] {:effects [fx]})]
        (is (= 1 (setups-built #(dotimes [_ 4] (play)))))
        (is (= 4 (get-in (output-errors/snapshot) [[:effect-params :nan-tick] :count]))
            "each tick it plays counts again, from the cached answer")
        (output-errors/clear!)
        (play)
        (is (= #{[:effect-params :nan-tick]} (set (keys (output-errors/snapshot))))
            "cleared, the next tick reports it again")))
    (finally (output-errors/clear!))))

(deftest automation-bypasses-the-setup-cache-test
  (let [frame (make-test-frame [-0.5 0.0 0.5])
        fx (scale-fx {:x-scale 1.0} {:automation {:x-scale [[0.0 0.55] [4.0 0.6]]}})
        at-beat (fn [beat] (assoc clip-ctx :clip-own-beats beat))
        play (fn [fx ctx] (effects/apply-effect-chain frame {:effects [fx]} ctx))]
    (testing "an envelope in a clip: set up each tick, at the clip's beat"
      (is (= 3 (setups-built #(doseq [beat [0.0 2.0 4.0]] (play fx (at-beat beat))))))
      (is (close? -0.25 (first (x-of (play fx (at-beat 0.0))))) "0.55 of -5..5: a scale of 0.5")
      (is (close? -0.5 (first (x-of (play fx (at-beat 4.0))))) "0.6: a scale of 1"))
    (testing "the same instance outside a clip plays its own params, cached"
      (is (= 1 (setups-built #(dotimes [_ 3] (play fx (dissoc clip-ctx :clip-own-beats)))))))
    (testing "a track's curve: set up each tick, at the curve's value"
      (let [track (fn [v] (assoc clip-ctx :param-automation {e7 {:x-scale v}}))
            tracked {:id e7 :effect-id :scale :enabled? true :params {:x-scale 1.0}}
            cached (play tracked clip-ctx)]
        (is (= 2 (setups-built #(doseq [v [0.5 0.6]] (play tracked (track v))))))
        (is (not= (play tracked (track 0.5)) (play tracked (track 0.6))))
        (is (= cached (play tracked clip-ctx)) "and without it, its own params again")))))

(deftest every-effect-declares-whether-it-reads-time-test
  (let [built-in (remove #(str/starts-with? (name (:id %)) "test-") (effects/list-effects))]
    (is (seq built-in))
    (doseq [effect-def built-in]
      (is (boolean? (:reads-time? effect-def)) (str (:id effect-def) " declares :reads-time?")))
    (is (= #{:trace-fade} (into #{} (comp (filter effects/reads-time?) (map :id)) built-in))
        "trace fade reads the frame's time itself; the others only through their parameters"))
  (testing "an effect without the key counts as reading time"
    (is (true? (effects/reads-time? {:id :acme/mask})))
    (is (false? (effects/reads-time? {:id :acme/mask :reads-time? false})))))

(deftest constant-zero-resolvers-test
  (let [r #(effects/make-param-resolver :a {:a %} 0.0 120.0 {:point-count 4})]
    (is (every? effects/constant-zero? (map r [0 0.0 -0.0])) "a static 0")
    (is (effects/constant-zero? (r {:type :sine :min 0.0 :max 0.0 :period 1.0})) "a global modulator at 0")
    (is (not-any? effects/constant-zero? (map r [0.5 -1 ##NaN {:type :pos-x :min 0.0 :max 1.0}]))
        "a number that isn't 0, and a per-point modulator")))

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
