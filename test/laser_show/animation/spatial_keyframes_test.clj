(ns laser-show.animation.spatial-keyframes-test
  "A spatial keyframe animation reads the same compiled for a frame, evaluated
   a point at a time, and through keyframes/eval-keyframe, on both edges.
   SPATIAL_KEYFRAMES_FUZZ_SEED=<seed> one seed, SPATIAL_KEYFRAMES_FUZZ_SEEDS=<n> 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.keyframes :as kf]
            [laser-show.animation.modulation :as mod]
            [laser-show.animation.modulator-evaluators :as mod-eval]
            [laser-show.test-support.walk :as walk])
  (:import [java.util Random]))

(def ^:private spatial-point-count 9)

(def ^:private spatial-points
  (vec (for [[idx x] (map-indexed vector [-1.0 -0.75 -0.5 -0.2 0.0 0.3 0.5 0.8 1.0])
             y [-1.0 0.0 0.6]]
         {:x x :y y :point-index idx :point-count spatial-point-count})))

(defn- same-reading?
  [^double a ^double b]
  (or (== a b) (and (Double/isNaN a) (Double/isNaN b))))

(defn- spatial-readings
  [km beats k]
  (let [config {:param-key k :keyframe-mod km}
        ctx (mod/make-context {:accumulated-beats beats :accumulated-ms (* 500.0 (double beats))})
        compiled (mod-eval/compile-unified-keyframe-param config spatial-point-count ctx)
        interpreted (:unified-keyframe-param mod-eval/modulator-evaluators)]
    (for [{:keys [x y point-index] :as point} spatial-points]
      {:point point
       :compiled (compiled x y point-index)
       :interpreted (interpreted config (merge ctx point))
       :eval-keyframe (k (kf/eval-keyframe km (merge ctx point)))})))

(defn- random-spatial-keyframes
  [^Random rng]
  (let [pick #(nth % (.nextInt rng (count %)))]
    {:driver (pick [:point-index :pos-x :pos-y :radial])
     :edge-behavior (pick [:wrap :wrap :clamp])
     :normalize? (.nextBoolean rng)
     :repeats (pick [1.0 1.0 2.0 0.5 2.7])
     :scroll (pick [0.0 0.0 0.25 -0.4])
     :moves (pick [nil nil :forward :back])
     :period (pick [1.0 4.0])
     :time-unit (pick [:beats :seconds])
     :loop-mode (pick [:loop :once])
     :keyframes (vec (repeatedly (inc (.nextInt rng 5))
                                 #(hash-map :position (pick [0.0 0.25 0.5 0.75 1.0 (.nextDouble rng)])
                                            :params {:a (- (* 4.0 (.nextDouble rng)) 2.0)
                                                     :red (pick [0.0 1.0 (.nextDouble rng)])
                                                     :green (pick [0.0 1.0 (.nextDouble rng)])
                                                     :blue (pick [0.0 1.0 (.nextDouble rng)])}
                                            :interpolation (pick [nil :linear :exp-decay :exp-grow :ease-in-out :sine :step]))))}))

(defn- first-disagreement
  [seed]
  (let [rng (Random. (long seed))]
    (first (for [_ (range 300)
                 :let [km (random-spatial-keyframes rng)
                       beats (* 0.25 (.nextInt rng 40))]
                 k [:a :red :green :blue]
                 {:keys [compiled interpreted eval-keyframe] :as reading} (spatial-readings km beats k)
                 :when (not (and (same-reading? compiled interpreted) (same-reading? compiled eval-keyframe)))]
             (assoc reading :km km :beats beats :param k)))))

(deftest compiled-and-interpreted-spatial-keyframes-agree-test
  (doseq [seed (walk/seeds "SPATIAL_KEYFRAMES_FUZZ" [1 2 3])]
    (is (nil? (first-disagreement seed)) (str "SPATIAL_KEYFRAMES_FUZZ_SEED=" seed))))

(deftest wrap-at-its-edges-test
  (let [k (fn [position a] {:position position :params {:a a} :interpolation :linear})
        km (fn [keyframes more] (merge kf/default-config {:driver :pos-x :edge-behavior :wrap :keyframes keyframes} more))
        read-at (fn [km beats x]
                  (let [ctx (mod/make-context {:accumulated-beats beats :accumulated-ms 0.0})]
                    ((mod-eval/compile-unified-keyframe-param {:param-key :a :keyframe-mod km} 9 ctx) x 0.0 0)))
        apart [(k 0.25 0.0) (k 0.75 8.0)]]
    (testing "one keyframe holds everywhere"
      (is (= [3.0 3.0 3.0] (mapv #(read-at (km [(k 0.5 3.0)] {}) 0.0 %) [-1.0 0.0 1.0]))))
    (testing "every keyframe at one position: the last one holds, with nothing to blend across"
      (is (= [5.0 5.0 5.0] (mapv #(read-at (km [(k 0.5 3.0) (k 0.5 5.0)] {}) 0.0 %) [-1.0 0.0 1.0]))))
    (testing "keyframes at 0 and 1 leave no gap: at 0 it is the first keyframe's"
      (is (= [0.0 2.0 4.0 6.0 8.0] (mapv #(read-at (km [(k 0.0 0.0) (k 1.0 8.0)] {}) 0.0 %) [-1.0 -0.5 0.0 0.5 1.0]))))
    (testing "Repeats: each copy blends into the next"
      (is (= [4.0 0.0 8.0 4.0 0.0 8.0 4.0]
             (mapv #(read-at (km apart {:repeats 2.0}) 0.0 %) [-1.0 -0.75 -0.25 0.0 0.25 0.75 1.0]))))
    (testing "Scroll and Moves carry the seam across the frame"
      (is (= 4.0 (read-at (km apart {:scroll 0.25}) 2.0 0.0)))
      (is (= 4.0 (read-at (km apart {:moves :back :period 4.0}) 2.0 0.0)))
      (is (= 4.0 (read-at (km apart {:moves :forward :period 4.0}) 2.0 0.0))))))
