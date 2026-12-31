(ns laser-show.animation.effects-bits-test
  "Every point effect, chain, laser frame and calibrated laser frame, run on a
   Frame, and every shape preset's frame, comes out as effects_bits_frames.edn recorded it, bit for bit (each
   Double by Double/doubleToLongBits), with the failures each run reported."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.effects-pin-test :as pin]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.curves :as curves]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape :as shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.presets :as presets]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.routing.rig :as rig]
            [laser-show.services.frame-service :as frame-service]))

(def ^:private bits-contexts @#'pin/p2-contexts)

(def ^:private bits-edge-frame
  (let [xy [0.3 -0.0 0.0 1.7 -1.7 2.5 -2.5 ##NaN ##Inf ##-Inf 1.0 -1.0 0.6]
        c [1.0 0.0 -0.0 1.4 -0.2 ##NaN ##Inf 0.5 1e-7 ##-Inf]]
    (vec (for [i (range 65)]
           [(xy (mod i 13)) (xy (mod (* 5 i) 13)) (c (mod i 10)) (c (mod (* 3 i) 10)) (c (mod (+ i 4) 10))]))))

(def ^:private bits-finite-edge-frame
  (let [xy [0.3 -0.0 0.0 1.7 -1.7 2.5 -2.5 1.0 -1.0 0.6 -0.45]
        c [1.0 0.0 -0.0 1.4 -0.2 0.5 1e-7 0.25]]
    (vec (for [i (range 44)]
           [(xy (mod i 11)) (xy (mod (* 3 i) 11)) (c (mod i 8)) (c (mod (* 3 i) 8)) (c (mod (+ i 5) 8))]))))

(def ^:private bits-frames
  (conj @#'pin/p2-frames bits-edge-frame bits-finite-edge-frame))

(def ^:private bits-inf-colour-frame
  [[0.1 0.2 ##Inf ##Inf 0.5] [0.3 -0.4 0.5 0.4 0.3] [-0.0 0.9 1.0 0.0 0.0]])

(def ^:private bits-chain-frames
  (conj bits-frames bits-inf-colour-frame))

(defn- bits-class-name [v]
  (some-> (class v) .getName))

(defn- bits-value [v]
  (if (instance? Double v) (Double/doubleToLongBits v) [(bits-class-name v) v]))

(defn- bits-point [pt]
  (if (sequential? pt) (mapv bits-value pt) [:point (bits-class-name pt)]))

(defn- bits-frame [frame]
  (let [points (if (frame/frame? frame) (frame/->vectors frame) frame)]
    [(count points) (mapv bits-point points)]))

(defn- bits-run-input
  [input run]
  (if (nil? input)
    (run input)
    (let [packed (frame/from-vectors input)
          before (bits-frame packed)
          out (run packed)]
      (if (= before (bits-frame packed)) out [:input-written]))))

(defn- bits-out-check [out]
  (if (or (frame/frame? out) (= [] out))
    out
    [:not-a-frame (bits-class-name out)]))

(defn- bits-reporting
  [f]
  (let [reports (volatile! [])
        out (with-redefs [output-errors/report! (fn [k _] (vswap! reports conj k))]
              (try (f) (catch Throwable e [[:threw (bits-class-name e)]])))]
    [out @reports]))

(defn- bits-chain-run
  [frame effects ctx]
  (bits-run-input frame
                  (fn [input]
                    (let [[out reports] (bits-reporting #(bits-out-check (effects/apply-effect-chain input {:effects effects} ctx)))]
                      (conj (bits-frame out) reports)))))

(defn- bits-instance
  ([effect-id params] (bits-instance effect-id params 1))
  ([effect-id params n]
   {:id (java.util.UUID. 11 n) :effect-id effect-id :enabled? true :params params}))

(defn- bits-effect-cases
  []
  (concat
   (for [effect-def (sort-by :id (effects/list-effects))
         :when (not (effects/zone-stage-effect? effect-def))
         [k params] (#'pin/p2-variants effect-def)
         [fi frame] (map-indexed vector bits-frames)
         [ci ctx] (map-indexed vector bits-contexts)
         clamp-after [nil false]
         :when (or (nil? clamp-after) (:transforms-xy? effect-def))]
     [[:effect (:id effect-def) k] [params fi ci clamp-after]
      (bits-chain-run frame [(cond-> (bits-instance (:id effect-def) params)
                               (some? clamp-after) (assoc :clamp-after? clamp-after))]
                      ctx)])
   (for [effect-def (sort-by :id (effects/list-effects))
         :when (not (effects/zone-stage-effect? effect-def))
         km (#'pin/p2-spatial-keyframes effect-def)
         [fi frame] (map-indexed vector [(first bits-frames) bits-edge-frame])]
     [[:effect (:id effect-def) :keyframes] [(:driver km) fi]
      (bits-chain-run frame [(assoc (bits-instance (:id effect-def) {} 2) :keyframe-modulator km)]
                      (first bits-contexts))])))

(def ^:private bits-choice-bases
  {:reveal {:start 0.2 :end 0.7 :offset 0.1}
   :clip {:x-min -0.5 :x-max 0.6 :y-min -0.7 :y-max 0.4}
   :scale {:x-scale 0.6 :y-scale 1.4}
   :trace-fade {:tail-length 0.4 :min-brightness 0.1}})

(defn- bits-choice-params
  [effect-def]
  (let [base (get bits-choice-bases (:id effect-def) {})]
    (for [{:keys [key type choices]} (:parameters effect-def)
          v (case type
              :choice choices
              :boolean [true false]
              nil)]
      [key v (assoc base key v)])))

(defn- bits-choice-cases
  []
  (for [effect-def (sort-by :id (effects/list-effects))
        :when (not (effects/zone-stage-effect? effect-def))
        [k v params] (bits-choice-params effect-def)
        [fi frame] (map-indexed vector [(first bits-frames) bits-edge-frame bits-finite-edge-frame])
        [ci ctx] (map-indexed vector bits-contexts)]
    [[:choice (:id effect-def) k] [v fi ci]
     (bits-chain-run frame [(bits-instance (:id effect-def) params 3)] ctx)]))

(def ^:private bits-default-projector-effects
  [(bits-instance :rgb-curves {:r-curve-points curves/identity-points
                               :g-curve-points curves/identity-points
                               :b-curve-points curves/identity-points} 20)
   (bits-instance :corner-pin shape/corner-pin-identity 21)])

(def ^:private bits-warm-curves
  {:r-curve-points [[0.0 0.0] [0.5 0.6] [1.0 1.0]]
   :g-curve-points curves/identity-points
   :b-curve-points [[0.0 0.1] [1.0 0.8]]})

(def ^:private bits-chains
  {:rotate-then-dim [(bits-instance :rotation {:angle 90.0} 1) (bits-instance :intensity {:amount 0.5} 2)]
   :xy-then-rgb [(bits-instance :scale {:x-scale 0.8 :y-scale 1.2} 1) (bits-instance :translate {:x 0.1 :y -0.2} 2)
                 (bits-instance :hue-shift {:degrees 30.0} 3) (bits-instance :intensity {:amount 0.7} 4)]
   :rgb-only [(bits-instance :intensity {:amount 0.5} 1) (bits-instance :saturation {:amount 1.5} 2)
              (bits-instance :color-filter {:r-mult 0.5 :g-mult 1.2 :b-mult 1.0} 3)
              (bits-instance :threshold {:threshold 0.1} 4)]
   :rgb-per-point [(bits-instance :hue-shift {:degrees {:type :pos-x :min -90.0 :max 90.0}} 1)
                   (bits-instance :set-hue {:hue {:type :point-index :min 0.0 :max 360.0}} 2)
                   (bits-instance :oklab-hue-shift {:degrees 30.0} 3)]
   :throw-in-the-middle [(bits-instance :rotation {:angle 30.0} 1) (bits-instance :hue-shift {:degrees ##NaN} 2)
                         (bits-instance :intensity {:amount 0.5} 3)]
   :deferred [(assoc (bits-instance :scale {:x-scale 2.0} 1) :clamp-after? false)
              (bits-instance :intensity {:amount 0.8} 2) (bits-instance :scale {:x-scale 0.5} 3)]
   :deferred-to-the-end [(assoc (bits-instance :scale {:x-scale 2.0 :y-scale 1.5} 1) :clamp-after? false)
                         (bits-instance :hue-shift {:degrees 10.0} 2)]
   :deferred-rotation [(assoc (bits-instance :rotation {:angle 0.0} 1) :clamp-after? false)
                       (bits-instance :set-color {:red 0.2 :green 0.4 :blue 0.6} 2)]
   :decimate-then-move [(bits-instance :decimate {:kpps 1 :fps 120} 1) (bits-instance :rotation {:angle 45.0} 2)
                        (bits-instance :intensity {:amount {:type :point-index :min 0.0 :max 1.0}} 3)]
   :reveal-then-filter [(bits-instance :reveal {:start 0.2 :end 0.7 :offset 0.1} 1)
                        (bits-instance :color-filter {:r-mult 0.5 :g-mult 1.0 :b-mult 1.5} 2)]
   :clip-then-scale [(bits-instance :clip {:x-min -0.5 :x-max 0.6 :y-min -0.7 :y-max 0.4} 1)
                     (bits-instance :scale {:x-scale 0.7 :y-scale 0.7} 2)]
   :smart-scale-then-hue [(bits-instance :scale {:x-scale 0.6 :y-scale 1.3 :smart? true} 1)
                          (bits-instance :hue-shift {:degrees -40.0} 2)]
   :pin-then-warp [(bits-instance :corner-pin {:tl-x -0.8 :tl-y 0.9 :tr-x 0.7 :tr-y 1.0
                                               :bl-x -1.0 :bl-y -0.6 :br-x 0.9 :br-y -0.9} 1)
                   (bits-instance :set-color {:red 0.9 :green 0.1 :blue 0.3} 2)
                   (bits-instance :warp {:x-1-1 -0.2 :y-1-2 0.6 :x-3-3 0.8} 3)]
   :calibration-style [(bits-instance :lens {:amount 0.1} 1)
                       (bits-instance :scanner-geometry {:pincushion-x 0.05 :bow-y -0.1 :shear-x 0.02} 2)
                       (bits-instance :axis-transform {:mirror-x? true :swap-axes? true} 3)
                       (bits-instance :rgb-curves bits-warm-curves 4)]
   :default-projector bits-default-projector-effects
   :no-op-items [(bits-instance :rotation {:angle 0.0} 1) (bits-instance :translate {:x 0.0 :y 0.0} 2)
                 (bits-instance :scale {:x-scale 1.0 :y-scale 1.0} 3) (bits-instance :intensity {:amount 1.0} 4)
                 (bits-instance :color-filter {:r-mult 1.0 :g-mult 1.0 :b-mult 1.0} 5)
                 (bits-instance :blackout {:enabled false} 6)]
   :no-op-colour [(bits-instance :hue-shift {:degrees 0.0} 1) (bits-instance :saturation {:amount 1.0} 2)
                  (bits-instance :oklab-hue-shift {:degrees 0.0} 3)]
   :unknown [(bits-instance :scale {:x-scale 0.5} 1) (bits-instance :acme/mask {} 2)]
   :group-and-disabled [{:type :group :id "g" :enabled? true
                         :items [(bits-instance :rotation {:angle -20.0} 1)
                                 (assoc (bits-instance :intensity {:amount 0.1} 2) :enabled? false)]}
                        (bits-instance :blackout {:enabled true} 3)]})

(defn- bits-staged-run
  [frame effects ctx]
  (bits-run-input frame
                  (fn [input]
                    (let [deferred (volatile! 0)
                          [out reports] (bits-reporting #(bits-out-check
                                                          (effects/apply-effect-chain input {:effects effects}
                                                                                      (assoc ctx :defer-final-xy! (fn [] (vswap! deferred inc))))))]
                      (conj (bits-frame out) reports @deferred)))))

(defn- bits-chain-cases
  []
  (concat
   (for [[label chain] (sort-by key bits-chains)
         [fi frame] (map-indexed vector bits-chain-frames)
         [ci ctx] (map-indexed vector (conj bits-contexts nil))]
     [[:chain label] [fi ci] (bits-chain-run frame chain ctx)])
   (for [label [:deferred :deferred-to-the-end :deferred-rotation :no-op-items]
         [fi frame] (map-indexed vector bits-chain-frames)]
     [[:chain-staged label] fi (bits-staged-run frame (get bits-chains label) (first bits-contexts))])))

(def ^:private bits-heavy-frame
  (vec (for [i (range 3000)]
         (case (long (mod i 700))
           13 [##Inf 0.2 1.0 1.0 1.0]
           14 [-0.0 ##-Inf 1.0 1.0 1.0]
           15 [##NaN 0.1 1.0 1.0 1.0]
           16 [-0.0 -0.5 1.0 1.0 1.0]
           [(* 0.5 (Math/cos (* i 0.002))) (* 0.5 (Math/sin (* i 0.002))) 1.0 1.0 1.0]))))

(def ^:private bits-routing
  (rig/routing (rig/routing-inputs {:projectors {:p1 {:name "Laser A" :host "10.0.0.1" :zone-groups []}}})))

(defn- bits-laser-frame
  [effects]
  (let [frame (effects/apply-effect-chain (frame/from-vectors bits-heavy-frame) {:effects effects} (first bits-contexts))
        cues [{:cell [0 0] :zone-frames {:auto/left frame :auto/right frame}}]
        {:keys [frame] :as fit} (frame-service/laser-frame cues bits-routing :p1)]
    [(bits-frame frame) (pr-str (dissoc fit :frame))]))

(defn- bits-laser-frame-cases
  []
  (for [[label effects] [[:none []]
                         [:rotation-0 [(bits-instance :rotation {:angle 0.0} 1)]]
                         [:translate-0 [(bits-instance :translate {:x 0.0 :y 0.0} 1)]]
                         [:rotation-30 [(bits-instance :rotation {:angle 30.0} 1)]]]]
    [[:laser-frame label] 0 (bits-laser-frame effects)]))

(defn- bits-group-hashes
  [cases]
  (into (sorted-map-by #(compare (pr-str %1) (pr-str %2)))
        (map (fn [[group cs]] [group [(count cs) (hash (mapv #(nth % 2) cs))]]))
        (group-by first cases)))

(defn bits-case-digests
  "Every case effects-bit-for-bit-test hashes, [group case digest]: compare
   two runs at the REPL to find the case whose bits moved."
  []
  (vec (concat (bits-effect-cases) (bits-choice-cases)
               (bits-chain-cases) (bits-laser-frame-cases))))

(defn- bits-snapshot
  [{:keys [items zone calibrating frame]}]
  {:tick 1 :at-ns 0 :playing? true
   :projector-ctx (first bits-contexts)
   :engine-inputs {:projectors {:p {:safety zone}}
                   :projector-effects {:p {:items items}}
                   :calibrating calibrating
                   :brightness 0.3
                   :wall-ms 0}
   :composed {:p (delay {:frame frame :fit {:points-in (count frame) :points (count frame) :scan-rate 30000}})}})

(def ^:private bits-calibration-chains
  {:none []
   :default bits-default-projector-effects
   :axis-at-rest [(bits-instance :axis-transform {} 30)]
   :mirror-x [(bits-instance :axis-transform {:mirror-x? true} 31)]
   :mirror-y [(bits-instance :axis-transform {:mirror-y? true} 32)]
   :swap-axes [(bits-instance :axis-transform {:swap-axes? true} 33)]
   :every-flag [(bits-instance :axis-transform {:mirror-x? true :mirror-y? true :swap-axes? true} 34)]
   :axis-deferred [(assoc (bits-instance :axis-transform {:mirror-x? true} 35) :clamp-after? false)]
   :warps [(bits-instance :lens {:amount -0.1} 36)
           (bits-instance :scanner-geometry {:pincushion-y 0.1 :linearity-x 0.05} 37)
           (bits-instance :grid-warp {:mesh {:cols 2 :rows 2 :points [[-0.9 -1.0] [1.0 -0.8] [-1.0 1.0] [0.8 0.9]]}} 38)]
   :warps-at-rest [(bits-instance :lens {} 39) (bits-instance :scanner-geometry {} 40) (bits-instance :grid-warp {} 41)]
   :curves-and-pin [(bits-instance :rgb-curves bits-warm-curves 42)
                    (bits-instance :corner-pin {:tl-x -0.9 :tl-y 0.8 :tr-x 0.95 :tr-y 1.0 :bl-x -1.0 :bl-y -0.9 :br-x 0.8 :br-y -1.0} 43)]
   :decimate [(bits-instance :decimate {:kpps 2 :fps 60} 44) (bits-instance :corner-pin shape/corner-pin-identity 45)]
   :unknown [(bits-instance :axis-transform {:mirror-x? true} 46) (bits-instance :acme/keystone {} 47)]
   :disabled-unknown [(bits-instance :axis-transform {:mirror-y? true} 48)
                      (assoc (bits-instance :acme/keystone {} 49) :enabled? false)]})

(def ^:private bits-zones
  [nil {:limit [-0.8 -0.9 0.8 0.7] :blocked [[-0.2 -0.2 0.1 0.3]]}])

(defn- bits-projector-run
  [{:keys [frame] :as setup}]
  (bits-run-input frame
                  (fn [input]
                    (let [[out reports] (bits-reporting #(bits-out-check
                                                          (me/projector-frame :p (bits-snapshot (assoc setup :frame input)))))]
                      (conj (bits-frame out) reports)))))

(defn- bits-calibration-cases
  []
  (for [[label items] (sort-by key bits-calibration-chains)
        [zi zone] (map-indexed vector bits-zones)
        [mode calibrating frame] [[:show-circle nil (first bits-frames)] [:pattern :p nil]]]
    [[:calibration label] [zi mode]
     (bits-projector-run {:items items :zone zone :calibrating calibrating :frame frame})]))

(defn- bits-preset-params
  [{:keys [parameters]}]
  (concat [{} {:red 1.5 :green -0.2 :blue 0.3} {:num-points 1} {:num-points 2} {:num-points 7}]
          (for [{:keys [key type min max]} parameters
                :when (#{:float :int} type)
                :let [lo (double min) hi (double max) mid (+ lo (* 0.37 (- hi lo)))]
                v (if (= :int type) [(long lo) (Math/round mid) (long hi)] [lo mid hi])]
            {key v})))

(defn- bits-preset-cases
  []
  (for [{:keys [id] :as preset} presets/all-presets
        :when (not (#{:ilda :text} id))
        params (bits-preset-params preset)
        ctx [{:time-ms 0.0 :effective-beats 0.0} {:time-ms 609.0 :effective-beats 1.31}]]
    [[:preset id] [params ctx]
     (bits-frame (presets/generate-frame-with-params id params ctx))]))

(def ^:private bits-frames-golden-file "test/laser_show/animation/effects_bits_frames.edn")

(defn- bits-cases
  []
  {:effects (doall (bits-case-digests))
   :calibration (doall (bits-calibration-cases))
   :presets (doall (bits-preset-cases))})

(defn record-frames-golden!
  "Write effects_bits_frames.edn from today's effects, chains, calibration
   and presets: only when an effect is added or meant to draw otherwise,
   and then only its lines may change."
  []
  (output-errors/clear!)
  (let [{:keys [effects calibration presets]} (bits-cases)]
    (with-open [w (io/writer bits-frames-golden-file)]
      (binding [*out* w
                *print-namespace-maps* false]
        (println ";; {group [cases hash]} of effect, chain and calibration cases run on a Frame, and of presets (laser-show.animation.effects-bits-test).")
        (pprint/pprint {:arch (System/getProperty "os.arch")
                        :effects (bits-group-hashes effects)
                        :calibration (bits-group-hashes calibration)
                        :presets (bits-group-hashes presets)})))))

(defn- bits-golden [file]
  (edn/read-string (slurp (io/resource (str "laser_show/animation/" file)))))

(deftest effects-bit-for-bit-test
  (output-errors/clear!)
  (let [frames-golden (bits-golden "effects_bits_frames.edn")]
    (if (= (:arch frames-golden) (System/getProperty "os.arch"))
      (let [cases (bits-cases)]
        (doseq [k [:effects :calibration :presets]
                :let [now (bits-group-hashes (get cases k))]]
          (is (= (set (keys (get frames-golden k))) (set (keys now))) "the same groups")
          (doseq [[group v] (get frames-golden k)]
            (is (= v (get now group)) (str (pr-str group) " comes out otherwise than recorded")))))
      (println (str "effects-bits: recorded on " (:arch frames-golden) ", not checked on " (System/getProperty "os.arch")
                    ": Math's sin, cos and pow may differ in the last bit between CPUs")))))
