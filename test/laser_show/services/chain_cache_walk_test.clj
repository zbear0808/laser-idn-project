(ns laser-show.services.chain-cache-walk-test
  "A seeded walk of a cue in two cells through every point effect, edits, NaNs,
   toggles, windows, keyframes, automation and a deferred clamp: each tick with
   the preset and chain memos and without, by bits, with the same failure
   counts and no frame in two places memo off keeps apart.
   One seed: CHAIN_CACHE_FUZZ_SEED=<n>; 1 to n: CHAIN_CACHE_FUZZ_SEEDS=<n>."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.frame :as frame]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.test-support.walk :as walk])
  (:import [java.util SplittableRandom UUID]))

(def ^:private steps 400)

(def ^:private seeds (walk/seeds "CHAIN_CACHE_FUZZ" [20261220 7 4242]))

(def ^:private cells [[0 0] [1 0]])

(def ^:private chain-paths
  [[:items 0 :effects]
   [:items 1 :effects]
   [:items 2 :effects]
   [:items 2 :items 0 :effects]
   [:items 3 :effects]
   [:items 3 :items 0 :effects]
   [:items 3 :items 1 :effects]
   [:items 4 :effects]])

(def ^:private item-paths
  [[:items 0] [:items 1] [:items 2] [:items 2 :items 0] [:items 3] [:items 3 :items 0] [:items 3 :items 1] [:items 4]])

(defn- preset [n preset-id params]
  {:id (UUID. 51 n) :type :preset :preset-id preset-id :enabled? true :params params :effects []})

(def ^:private start-cue
  {:items [(assoc (preset 1 :circle {:num-points 24 :radius 0.6}) :target :auto/left)
           (assoc (preset 2 :square {:num-points 12}) :target :auto/right)
           {:id (UUID. 51 3) :type :group :enabled? true :target :all :effects []
            :items [(preset 4 :triangle {})]}
           {:id (UUID. 51 5) :type :group :enabled? true :target :all :effects []
            :items [(preset 6 :circle {:num-points 16 :radius 0.3}) (preset 7 :star {})]}
           (assoc (preset 1 :circle {:num-points 24 :radius 0.6}) :target :auto/left)]})

(def ^:private openers
  [{:kind :add :chain 1 :at 0 :effect-id :scale}
   {:kind :edit :chain 1 :at 0 :pick 0 :u 1.0 :nan? false}
   {:kind :edit :chain 1 :at 0 :pick 1 :u 1.0 :nan? false}
   {:kind :clamp :chain 1 :at 0}
   {:kind :add :chain 2 :at 0 :effect-id :scale}
   {:kind :edit :chain 2 :at 0 :pick 0 :u 0.5 :nan? true}
   {:kind :remove :chain 0 :at 0}
   {:kind :add :chain 0 :at 0 :effect-id :oklab-hue-shift}
   {:kind :edit :chain 0 :at 0 :pick 0 :u 0.5 :nan? true}
   {:kind :add :chain 3 :at 0 :effect-id :scale}
   {:kind :modulate :chain 3 :at 1 :pick 0 :period 1.0}
   {:kind :add :chain 7 :at 0 :effect-id :scale}
   {:kind :keyframes :chain 7 :at 1 :pick 0 :on? true}
   {:kind :add :chain 6 :at 0 :effect-id :rotation}
   {:kind :envelope :chain 6 :at 1 :pick 0 :on? true}
   {:kind :clip}])

(defn- point-effects []
  (vec (sort (keep (fn [d] (when-not (effects/zone-stage-effect? d) (:id d))) (effects/list-effects)))))

(defn- numeric-params [effect-id]
  (filterv #(contains? #{:float :int} (:type %)) (:parameters (effects/get-effect effect-id))))

(defn- pick [xs ^long i] (when (seq xs) (nth xs (mod i (count xs)))))

(def ^:private favoured
  [:scale :scale :rotation :translate :set-color :intensity :trace-fade])

(def ^:private longest-chain 3)

(defn- random-effect [^SplittableRandom rng fx]
  (if (< (.nextInt rng 10) 4) (pick favoured (.nextInt rng (count favoured))) (pick fx (.nextInt rng (count fx)))))

(defn- random-step
  [^SplittableRandom rng fx]
  (let [r (.nextInt rng 100)
        c (.nextInt rng (count chain-paths))
        at (.nextInt rng 4)
        p (.nextInt rng 8)
        u (.nextDouble rng)]
    (cond
      (< r 50) {:kind :tick :beats (case (.nextInt rng 8) 0 0.0 1 1.5 0.125)}
      (< r 56) {:kind :add :chain c :at at :effect-id (random-effect rng fx)}
      (< r 59) {:kind :remove :chain c :at at}
      (< r 66) {:kind :edit :chain c :at at :pick p :u (* 2.0 u) :nan? (zero? (.nextInt rng 3))}
      (< r 70) {:kind :modulate :chain c :at at :pick p :period (+ 0.5 (* 3.0 u))}
      (< r 74) {:kind :toggle :chain c :at at}
      (< r 76) {:kind :toggle-item :item (.nextInt rng (count item-paths))}
      (< r 80) {:kind :window :chain c :at at :start (when (pos? (.nextInt rng 3)) (* 8.0 u)) :duration (+ 0.5 (* 2.0 (.nextDouble rng)))}
      (< r 84) {:kind :keyframes :chain c :at at :pick p :on? (.nextBoolean rng)}
      (< r 87) {:kind :envelope :chain c :at at :pick p :on? (.nextBoolean rng)}
      (< r 89) {:kind :clip}
      (< r 92) {:kind :param-automation :chain c :at at :pick p :u u :on? (.nextBoolean rng)}
      (< r 97) {:kind :clamp :chain c :at at}
      :else {:kind :registry :effect-id (random-effect rng fx)})))

(defn- new-world []
  {:cue start-cue :beat 0.0 :next-id 0 :clip? false :automation {} :kept-runs 0
   :on {:kept nil :errors {}} :off {:errors {}}})

(defn- effect-at [world c at]
  (let [chain (get-in (:cue world) (nth chain-paths c))]
    (when (seq chain) [(mod (long at) (count chain)) (nth chain (mod (long at) (count chain)))])))

(defn- update-effect [world c at f]
  (if-let [[i _] (effect-at world c at)]
    (update-in world (into [:cue] (conj (nth chain-paths c) i)) f)
    world))

(defn- param-of [effect p]
  (pick (numeric-params (:effect-id effect)) p))

(defn- value-in [{:keys [min max]} u]
  (let [lo (if (number? min) (double min) 0.0)
        hi (if (number? max) (double max) (+ lo 1.0))]
    (+ lo (* (double u) (- hi lo)))))

(defn- change [world {:keys [kind chain at pick u nan? period on? item start duration effect-id]}]
  (case kind
    :add (let [path (into [:cue] (nth chain-paths chain))
               effect {:id (UUID. 52 (:next-id world)) :effect-id effect-id :enabled? true
                       :params (effects/get-default-params effect-id)}
               fx (get-in world path)]
           (-> world
               (assoc-in path (if (< (count fx) longest-chain) (conj fx effect) (assoc fx (mod (long at) (count fx)) effect)))
               (update :next-id inc)))
    :remove (if-let [[i _] (effect-at world chain at)]
              (update-in world (into [:cue] (nth chain-paths chain))
                         (fn [fx] (into (subvec fx 0 i) (subvec fx (inc i)))))
              world)
    :edit (update-effect world chain at
                         (fn [e] (if-let [spec (param-of e pick)]
                                   (assoc-in e [:params (:key spec)] (if nan? ##NaN (value-in spec u)))
                                   e)))
    :modulate (update-effect world chain at
                             (fn [e] (if-let [spec (param-of e pick)]
                                       (assoc-in e [:params (:key spec)]
                                                 {:type :sine :min (value-in spec 0.2) :max (value-in spec 0.8) :period period})
                                       e)))
    :toggle (update-effect world chain at #(update % :enabled? not))
    :toggle-item (update-in world (into [:cue] (nth item-paths item)) update :enabled? not)
    :window (update-effect world chain at
                           (fn [e] (if start
                                     (assoc e :timeline/start start :timeline/duration duration)
                                     (dissoc e :timeline/start :timeline/duration))))
    :keyframes (update-effect world chain at
                              (fn [e] (if-let [spec (param-of e pick)]
                                        (assoc e :keyframe-modulator
                                               {:enabled? on? :period 2.0 :time-unit :beats
                                                :keyframes [{:position 0.0 :params {(:key spec) (value-in spec 0.1)}}
                                                            {:position 1.0 :params {(:key spec) (value-in spec 0.9)}}]})
                                        e)))
    :envelope (update-effect world chain at
                             (fn [e] (if-let [spec (when on? (param-of e pick))]
                                       (assoc e :automation {(:key spec) [[0.0 0.1] [4.0 0.9]]})
                                       (dissoc e :automation))))
    :clip (update world :clip? not)
    :param-automation (if-let [[_ e] (effect-at world chain at)]
                        (if-let [spec (when on? (param-of e pick))]
                          (assoc-in world [:automation (:id e)] {(:key spec) u})
                          (update world :automation dissoc (:id e)))
                        world)
    :clamp (update-effect world chain at #(if (false? (:clamp-after? %)) (dissoc % :clamp-after?) (assoc % :clamp-after? false)))
    :registry (do (effects/register-effect! (effects/get-effect effect-id)) world)))

(defn- timing-ctx [{:keys [beat clip? automation]}]
  (let [b (double beat)]
    (cond-> {:accumulated-beats b :effective-beats b :phase-offset 0.0 :accumulated-ms (* b 500.0)
             :time-ms (* b 500.0) :bpm 120.0 :trigger-time 0}
      clip? (assoc :clip-own-beats b)
      (seq automation) (assoc :param-automation automation))))

(def ^:private errors-atom @#'output-errors/errors)

(defn- render [cue ctx memos errors]
  (reset! errors-atom errors)
  (let [{:keys [presets chains]} memos
        frames (into {} (map (fn [cell]
                               [cell (frame-service/generate-frames-by-zone
                                      cue ctx (cond-> {:cell cell} presets (assoc :preset-memo presets :chain-memo chains)))]))
                     cells)]
    [frames @errors-atom]))

(defn- bits [v]
  (if (instance? Double v) (Double/doubleToLongBits v) [(class v) v]))

(defn- digest [frames]
  (update-vals frames (fn [by-zone] (update-vals by-zone (fn [f] [(frame/frame? f) (mapv #(mapv bits %) (frame/->vectors f))])))))

(defn- places [frames]
  (for [[cell by-zone] frames [zone f] by-zone] [[cell zone] f]))

(defn- shared [frames]
  (let [ps (vec (places frames))]
    (set (for [i (range (count ps)) j (range (inc i) (count ps))
               :when (identical? (second (nth ps i)) (second (nth ps j)))]
           [(first (nth ps i)) (first (nth ps j))]))))

(defn- tick [world beats]
  (let [world (update world :beat + beats)
        ctx (timing-ctx world)
        kept (get-in world [:on :kept])
        memos {:presets (frame-service/preset-memo (:presets kept)) :chains (frame-service/chain-memo (:chains kept))}
        [on on-errors] (render (:cue world) ctx memos (get-in world [:on :errors]))
        [off off-errors] (render (:cue world) ctx nil (get-in world [:off :errors]))
        problems (concat
                  (when (not= (digest off) (digest on)) ["memo on drew other frames than memo off"])
                  (when (not= (update-vals off-errors :count) (update-vals on-errors :count))
                    [(str "failures, by key and count: memo off " (update-vals off-errors :count) ", memo on " (update-vals on-errors :count))])
                  (let [on-shared (shared on) off-shared (shared off)]
                    (when (not= off-shared on-shared)
                      [(str "frame objects in two places: memo off " (vec off-shared) ", memo on " (vec on-shared))])))]
    [(-> world
         (assoc-in [:on :kept] {:presets (frame-service/preset-frames (:presets memos))
                                :chains (frame-service/chain-frames (:chains memos))})
         (update :kept-runs + (count (remove #(= :join (first %)) (keys (frame-service/chain-frames (:chains memos))))))
         (assoc-in [:on :errors] on-errors)
         (assoc-in [:off :errors] off-errors))
     problems]))

(defn- take-step [world step]
  (if (= :tick (:kind step))
    (tick world (:beats step))
    [(change world step) nil]))

(defn- walk [recorded]
  (let [registry @effects/!effect-registry]
    (try
      (loop [world (new-world) i 0 recorded (seq recorded)]
        (if recorded
          (let [[world' problems] (take-step world (first recorded))]
            (if (seq problems)
              {:step i :problems problems}
              (recur world' (inc i) (next recorded))))
          {:kept-runs (:kept-runs world)}))
      (finally
        (reset! effects/!effect-registry registry)
        (output-errors/clear!)))))

(defn- replay [recorded]
  (let [result (walk recorded)]
    (when (:problems result) result)))

(defn- walk-seed [seed]
  (let [rng (SplittableRandom. (long seed))
        fx (point-effects)
        recorded (-> (mapv (fn [c] {:kind :add :chain c :at 0 :effect-id (random-effect rng fx)}) (range (count chain-paths)))
                     (into openers)
                     (into (repeatedly steps #(random-step rng fx))))]
    (assoc (walk recorded) :seed seed :steps recorded)))

(deftest memo-on-draws-as-memo-off-test
  (doseq [seed seeds]
    (let [result (walk-seed seed)
          failure (when (:problems result) result)]
      (is (or failure (pos? (:kept-runs result))) (str "seed " seed ": the walk kept no static chain"))
      (when failure
        (let [{shrunk :steps again :failure} (walk/shrink (:steps failure) replay)]
          (println (str "CHAIN CACHE FUZZ FAILURE, seed " seed " (CHAIN_CACHE_FUZZ_SEED=" seed "), step " (:step failure) ":\n"
                        (first (:problems failure))
                        "\nShrunk to " (count shrunk) " steps"
                        (if again (str ", failing with: " (first (:problems again))) ", which didn't fail again when replayed")
                        ":\n" (pr-str shrunk)))))
      (is (nil? failure) (str "seed " seed ": " (first (:problems failure)))))))
