(ns laser-show.animation.effects.frame-ops-test
  "Reveal, Clip, Smart Scale, Lens, Scanner Geometry and Grid Warp read a
   Frame's array: on seeded random frames and params each draws, bit for
   bit, what it draws from the same points as vectors, and never writes its
   input. FRAME_OPS_FUZZ_SEED=<n> runs one seed, FRAME_OPS_FUZZ_SEEDS=<n>
   seeds 1 to n."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.warp :as warp]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom]))

(def ^:private frame-ops-seeds
  (walk/seeds "FRAME_OPS_FUZZ" [1 2 3]))

(def ^:private frame-ops-cases 1500)

(defn- frame-ops-pick
  [^SplittableRandom rng xs]
  (nth xs (.nextInt rng (count xs))))

(defn- frame-ops-coord
  [^SplittableRandom rng ^double prev]
  (let [r (.nextDouble rng)]
    (cond
      (< r 0.04) (frame-ops-pick rng [##NaN ##Inf ##-Inf -0.0 0.0 1.0 -1.0 1.5 -1.5])
      (< r 0.15) prev
      (< r 0.3) (+ prev (* 0.01 (- (.nextDouble rng) 0.5)))
      :else (- (* 3.0 (.nextDouble rng)) 1.5))))

(defn- frame-ops-colour
  [^SplittableRandom rng]
  (let [r (.nextDouble rng)]
    (cond
      (< r 0.25) [0.0 0.0 0.0]
      (< r 0.3) [(frame-ops-pick rng [##NaN -0.0 1e-7 0.0]) 0.0 (frame-ops-pick rng [0.0 1e-7 -0.0])]
      (< r 0.33) [##NaN ##Inf 0.5]
      :else [(.nextDouble rng) (* 1.2 (.nextDouble rng)) (.nextDouble rng)])))

(defn- frame-ops-points
  [^SplittableRandom rng]
  (let [n (inc (.nextInt rng 60))]
    (loop [i 0 px 0.0 py 0.0 out []]
      (if (< i n)
        (let [x (double (frame-ops-coord rng px))
              y (double (frame-ops-coord rng py))]
          (recur (inc i) (if (Double/isFinite x) x 0.0) (if (Double/isFinite y) y 0.0)
                 (conj out (into [x y] (frame-ops-colour rng)))))
        out))))

(defn- frame-ops-unit
  [^SplittableRandom rng]
  (frame-ops-pick rng [0.0 1.0 (.nextDouble rng) (.nextDouble rng) (.nextDouble rng)]))

(defn- frame-ops-span
  [^SplittableRandom rng ^double lo ^double hi]
  (+ lo (* (- hi lo) (.nextDouble rng))))

(defn- frame-ops-effect
  [^SplittableRandom rng]
  (case (.nextInt rng 6)
    0 [:reveal {:start (frame-ops-unit rng) :end (frame-ops-unit rng) :offset (frame-ops-span rng -1.0 1.0)
                :along (frame-ops-pick rng [:frame :stroke])}]
    1 [:clip {:x-min (frame-ops-span rng -1.2 0.6) :x-max (frame-ops-span rng -0.6 1.2)
              :y-min (frame-ops-span rng -1.2 0.6) :y-max (frame-ops-span rng -0.6 1.2)
              :mode (frame-ops-pick rng [:inside :outside])}]
    2 [:scale {:smart? true :uniform? (frame-ops-pick rng [true false])
               :x-scale (frame-ops-span rng -2.0 2.0) :y-scale (frame-ops-span rng -2.0 2.0)}]
    3 [:lens {:amount (frame-ops-span rng -0.15 0.15)}]
    4 [:scanner-geometry (into {} (map (fn [k] [k (frame-ops-pick rng [0.0 (frame-ops-span rng -0.3 0.3)])]))
                               warp/scanner-terms)]
    5 [:grid-warp {:mesh {:cols 2 :rows 2
                          :points (mapv (fn [[x y]] [(+ x (frame-ops-span rng -0.2 0.2)) (+ y (frame-ops-span rng -0.2 0.2))])
                                        [[-1.0 -1.0] [1.0 -1.0] [-1.0 1.0] [1.0 1.0]])}}]))

(defn- frame-ops-bits
  [out]
  (mapv (fn [pt] (mapv #(if (number? %) (Double/doubleToLongBits (double %)) [:not-a-number %]) pt))
        (if (frame/frame? out) (frame/->vectors out) out)))

(defn- frame-ops-run
  [frame-in effect-id params clamp-after]
  (effects/apply-effect-chain frame-in
                              {:effects [(cond-> {:id (java.util.UUID. 7 7) :effect-id effect-id :enabled? true :params params}
                                           (some? clamp-after) (assoc :clamp-after? clamp-after))]}
                              nil))

(defn- frame-ops-case
  [^SplittableRandom rng]
  (let [points (frame-ops-points rng)
        [effect-id params] (frame-ops-effect rng)
        clamp-after (frame-ops-pick rng [nil false])]
    [points effect-id params clamp-after]))

(defn- frame-ops-difference
  [^SplittableRandom rng]
  (let [[points effect-id params clamp-after] (frame-ops-case rng)
        packed (frame/from-vectors points)
        before (frame-ops-bits packed)
        from-vectors (frame-ops-run points effect-id params clamp-after)
        from-frame (frame-ops-run packed effect-id params clamp-after)
        problem (cond
                  (not= before (frame-ops-bits packed)) :input-written
                  (not (or (frame/frame? from-frame) (= [] from-frame))) :not-a-frame
                  (not= (frame-ops-bits from-vectors) (frame-ops-bits from-frame)) :draws-otherwise)]
    (when problem
      {:problem problem :effect effect-id :params params :clamp-after clamp-after :points points})))

(deftest frame-ops-draw-on-a-frame-as-on-vectors-test
  (doseq [seed frame-ops-seeds]
    (let [rng (SplittableRandom. (long seed))
          found (loop [k 0]
                  (when (< k frame-ops-cases)
                    (or (frame-ops-difference rng) (recur (inc k)))))]
      (when found
        (println (str "FRAME-OP FAILURE, seed " seed " (FRAME_OPS_FUZZ_SEED=" seed "): " (pr-str found))))
      (is (nil? found) (str "seed " seed ": " (pr-str (dissoc found :points)))))))

(def ^:private frame-ops-golden-file "test/laser_show/animation/effects/frame_ops_golden.edn")

(defn- frame-ops-summary
  [seed]
  (let [rng (SplittableRandom. (long seed))
        digests (vec (repeatedly frame-ops-cases
                                 #(let [[points effect-id params clamp-after] (frame-ops-case rng)]
                                    (frame-ops-bits (frame-ops-run points effect-id params clamp-after)))))]
    [(count digests) (hash digests)]))

(defn record-frame-ops-golden!
  "Write frame_ops_golden.edn: each default seed's cases' output bits, hashed."
  []
  (with-open [w (io/writer frame-ops-golden-file)]
    (binding [*out* w]
      (println ";; {seed [cases hash]} of every frame-op case's output bits (laser-show.animation.effects.frame-ops-test).")
      (pprint/pprint (into (sorted-map) (map (juxt identity frame-ops-summary)) [1 2 3])))))

(deftest frame-ops-draw-as-recorded-test
  (let [golden (edn/read-string (slurp (io/resource "laser_show/animation/effects/frame_ops_golden.edn")))]
    (doseq [seed frame-ops-seeds
            :let [recorded (get golden seed)]
            :when recorded]
      (is (= recorded (frame-ops-summary seed)) (str "seed " seed " draws otherwise than recorded")))))
