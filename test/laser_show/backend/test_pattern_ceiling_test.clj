(ns laser-show.backend.test-pattern-ceiling-test
  "What calibration may do to a laser's light: a test pattern through random chains is at or under
   max-brightness and else as the chain drew it, a show as its chain drew it, either dark when one
   of the chain's effects fails. CEILING_FUZZ_SEED=<seed> for one seed, CEILING_FUZZ_SEEDS=<n> for
   1 to n. A safety test: when it fails, fix the code or stop and report."
  (:require [clojure.string :as str]
            [clojure.test :as test :refer [deftest is testing use-fixtures]]
            [clojure.walk :refer [postwalk]]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.calibration]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.safety :as safety]
            [laser-show.animation.test-pattern :as test-pattern]
            [laser-show.backend.multi-engine :as me]
            [laser-show.backend.output-errors :as output-errors]
            [laser-show.idn.frame-rules :as frame-rules]
            [laser-show.test-support.points :as points]
            [laser-show.test-support.walk :as walk])
  (:import [java.util IdentityHashMap SplittableRandom UUID]
           [laser_show.animation.kernel PointKernel]))

(def ^:private ceiling-seeds (walk/seeds "CEILING_FUZZ" [20261223 7 4242]))

(def ^:private ^:const ceiling-trials 100)

(def ^:private ^:const tried-per-seed 8)

(def ^:private ^:const failing-per-seed 3)

(def ^:private raw-colours
  [1e9 ##Inf ##-Inf ##NaN -0.5 -0.0 0.0 1e-7 0.5 (Math/nextUp 0.5) (Math/nextDown 0.5) 0.999 1.0 3.0])

(def ^:private addon-effects
  [{:id :test-raw-colour :name "Test: raw colour" :category :calibration :touches :rgb
    :parameters [{:key :values :label "Values" :type :number-list :default []}]
    :point-kernel (fn [{:keys [values]} _]
                    (reify PointKernel
                      (run [_ a base idx]
                        (when (zero? (mod idx 3))
                          (dotimes [c 3]
                            (aset ^doubles a (+ base 2 c) (double (nth values (mod (+ idx c) (count values))))))))))}
   {:id :test-no-points :name "Test: no points" :category :calibration :parameters []
    :frame-op (fn [_ _] (fn [_] []))}
   {:id :test-nil-frame :name "Test: a nil frame" :category :calibration :parameters []
    :frame-op (fn [_ _] (fn [_] nil))}
   {:id :test-point-throws :name "Test: a point throws" :category :calibration :parameters [] :touches :xy
    :point-kernel (fn [_ _] (reify PointKernel (run [_ _a _base _idx] (throw (ex-info "test: point" {})))))}])

(defn- ceiling-fixture
  [f]
  (let [before @effects/!effect-registry]
    (run! effects/register-effect! addon-effects)
    (output-errors/clear!)
    (try (f)
         (finally
           (reset! effects/!effect-registry before)
           (output-errors/clear!)))))

(use-fixtures :each ceiling-fixture)

(def ^:private projector-ctx
  (assoc (cue-timing/get-global-timing-context (cue-timing/reset-global-clock {}) 128.0)
         :accumulated-beats 1.3 :effective-beats 1.31 :accumulated-ms 609.0 :time-ms 609.0))

(defn- item
  [n effect-id params]
  {:id (UUID. 23 n) :effect-id effect-id :enabled? true :params params})

(def ^:private lifting-curves
  (let [lift [[0.0 0.0] [0.5 1.0] [1.0 1.0]]]
    (item 1 :rgb-curves {:r-curve-points lift :g-curve-points lift :b-curve-points lift})))

(defn- pattern-snapshot
  [zone items brightness]
  {:tick 4 :at-ns 17 :playing? false :projector-ctx projector-ctx
   :engine-inputs (assoc (me/engine-inputs {:projectors {:p {:safety zone}}
                                            :chains {:projector-effects {:p {:items items}}}
                                            :projector-ui {:calibration-brightness brightness}}
                                           0)
                         :calibrating :p)})

(defn- show-snapshot
  [f zone items]
  (-> (pattern-snapshot zone items 0.3)
      (assoc :playing? true
             :composed {:p (delay {:frame f :fit {:points-in 3 :points 3 :scan-rate 30000}})})
      (update :engine-inputs dissoc :calibrating)))

(defn- sent
  [snapshot]
  (frame-rules/sanitize-frame (me/projector-frame :p snapshot)))

(defn- calibrated
  [f items]
  (let [{:keys [out clean?]} (effects/chain-run f {:effects items} projector-ctx)]
    (when clean? {:content out})))

(defn- pattern-as-the-chain-drew-it
  [zone items brightness]
  (let [b (test-pattern/clamp-brightness brightness)
        drawn (calibrated (test-pattern/content-layer b) items)]
    {:content (:content drawn)
     :fails? (nil? drawn)
     :sent (frame-rules/sanitize-frame
            (if drawn
              (safety/apply-safety zone (frames/concatenate-frames [(:content drawn) (test-pattern/safety-layer zone b)]))
              []))}))

(defn- above-ceiling?
  [f]
  (boolean (some (fn [p] (some #(> (double %) test-pattern/max-brightness) (subvec p 2 5)))
                 (frame/->vectors f))))

(defn- pick [^SplittableRandom rng xs] (nth xs (.nextInt rng (count xs))))

(defn- uniform ^double [^SplittableRandom rng lo hi]
  (+ (double lo) (* (.nextDouble rng) (- (double hi) (double lo)))))

(defn- random-curve
  [^SplittableRandom rng]
  (into [[0.0 (pick rng [0.0 0.0 (uniform rng 0.0 1.0)])]]
        (conj (mapv (fn [x] [x (uniform rng 0.0 1.0)]) (sort (repeatedly (.nextInt rng 3) #(uniform rng 0.05 0.95))))
              [1.0 (uniform rng 0.0 1.0)])))

(defn- random-leaf
  [^SplittableRandom rng n]
  (let [corner #(+ (double %) (uniform rng -0.4 0.4))
        leaf (case (.nextInt rng 12)
               (0 1) (item n :rgb-curves {:r-curve-points (random-curve rng) :g-curve-points (random-curve rng)
                                          :b-curve-points (random-curve rng)})
               2 (item n :intensity {:amount (uniform rng 0.0 2.0)})
               3 (item n :color-filter {:r-mult (uniform rng 0.0 2.0) :g-mult (uniform rng 0.0 2.0) :b-mult (uniform rng 0.0 2.0)})
               4 (item n :hue-shift {:degrees (uniform rng -180.0 180.0)})
               5 (item n :corner-pin {:tl-x (corner -1.0) :tl-y (corner 1.0) :tr-x (corner 1.0) :tr-y (corner 1.0)
                                      :bl-x (corner -1.0) :bl-y (corner -1.0) :br-x (corner 1.0) :br-y (corner -1.0)})
               6 (item n :axis-transform {:mirror-x? (.nextBoolean rng) :swap-axes? (.nextBoolean rng)})
               7 (item n :scale {:x-scale (uniform rng 0.2 2.0) :y-scale (uniform rng 0.2 2.0)})
               8 (item n :decimate {:kpps (+ 1 (.nextInt rng 20)) :fps 60})
               9 (item n :test-point-throws {})
               (item n :test-raw-colour {:values (vec (repeatedly (+ 1 (.nextInt rng 7)) #(pick rng raw-colours)))}))]
    (cond-> leaf
      (zero? (.nextInt rng 8)) (assoc :enabled? false)
      (zero? (.nextInt rng 4)) (assoc :clamp-after? false))))

(defn- random-chain
  [^SplittableRandom rng]
  (vec (for [n (range (.nextInt rng 5))
             :let [leaf #(random-leaf rng (+ 100 (* 10 n) %))]]
         (if (zero? (.nextInt rng 5))
           {:id (UUID. 24 n) :type :group :enabled? true :items [(leaf 0) (leaf 1)]}
           (leaf 0)))))

(def ^:private ceiling-zones
  [nil
   {:limit [-0.7 -0.8 0.6 0.9]}
   {:limit [-0.9 -0.9 0.9 0.9] :blocked [[-0.2 -0.3 0.25 0.1] [0.5 0.5 0.7 0.95]]}])

(defn- random-case
  [^SplittableRandom rng]
  {:zone (pick rng ceiling-zones)
   :brightness (pick rng [0.05 0.2 0.3 0.45 0.5 1.0 (uniform rng 0.05 0.5)])
   :items (random-chain rng)})

(defn- first-failing-case
  [problem seed]
  (let [rng (SplittableRandom. (long seed))]
    (some (fn [trial]
            (let [{:keys [zone brightness items] :as tried} (random-case rng)]
              (when-let [failure (problem zone brightness items)]
                (assoc tried :trial trial :problem (:problem failure)))))
          (range ceiling-trials))))

(defn- replayed
  [problem {:keys [zone brightness items]}]
  (try
    (let [{:keys [steps failure]} (walk/shrink items #(problem zone brightness (postwalk identity %)))]
      (if failure
        (str "shrunk: " (:problem failure) ", chain " (pr-str steps))
        "it didn't fail again when replayed"))
    (catch Throwable t
      (str "its replay threw: " t))))

(defn- check-cases
  [problem]
  (doseq [seed ceiling-seeds]
    (when-let [{:keys [zone brightness items trial] found :problem :as failing} (first-failing-case problem seed)]
      (is false
          (str "CEILING_FUZZ_SEED=" seed ", trial " trial ": " found
               "\nbrightness " brightness ", zone " (pr-str zone) ", chain " (pr-str items)
               "\n" (replayed problem failing))))))

(deftest a-failure-fails-the-walk-whatever-its-replay-does-test
  (let [reported (fn [problem]
                   (let [reports (atom [])]
                     (binding [test/report #(swap! reports conj %)]
                       (check-cases problem))
                     @reports))
        on-first-call (fn [then]
                        (let [calls (atom 0)]
                          (fn [_ _ _]
                            (case (long (swap! calls inc))
                              1 {:problem "the first problem"}
                              2 (then)
                              nil))))
        on-new-instances (fn []
                           (let [seen (IdentityHashMap.)]
                             (fn [_ _ items]
                               (when (seq (remove #(.containsKey seen %) items))
                                 (run! #(.put seen % true) items)
                                 {:problem "the first problem"}))))]
    (doseq [[label problem fails detail]
            [["passes" (on-first-call (constantly nil)) 1 "it didn't fail again when replayed"]
             ["throws" (on-first-call #(throw (ex-info "thrown by the replay" {}))) 1 "thrown by the replay"]
             ["fails, as an effect's params aren't remembered yet" (on-new-instances) (count ceiling-seeds) "shrunk: the first problem"]]
            :let [reports (reported problem)
                  message (str (:message (first reports)))]]
      (testing (str "the replay " label)
        (is (= (repeat fails :fail) (map :type reports)))
        (doseq [part [(str "CEILING_FUZZ_SEED=" (first ceiling-seeds)) "the first problem" ", chain [" detail]]
          (is (str/includes? message part)))))))

(deftest the-failing-effect-of-the-chains-fails-at-a-point-test
  (let [{:keys [id] :as fails} (item 2 :test-point-throws {})]
    (is (= [] (sent (pattern-snapshot nil [fails] 0.3))))
    (is (= "test: point" (get-in (output-errors/snapshot) [[:effect id] :message])))))

(deftest a-pattern-under-the-ceiling-is-sent-as-the-chain-drew-it-test
  (let [held (volatile! 0)
        failed (volatile! 0)]
    (check-cases
     (fn [zone brightness items]
       (let [{:keys [content fails?] drawn :sent} (pattern-as-the-chain-drew-it zone items brightness)]
         (when-not (above-ceiling? content)
           (vswap! (if fails? failed held) inc)
           (when (not= (points/frame-bits drawn) (points/frame-bits (sent (pattern-snapshot zone items brightness))))
             {:problem "other bits than the chain's"})))))
    (is (< (* tried-per-seed (count ceiling-seeds)) @held) "chains that stay under the ceiling were tried")
    (is (< (* failing-per-seed (count ceiling-seeds)) @failed) "and chains with an effect that fails")))

(deftest a-show-is-sent-as-its-chain-drew-it-test
  (let [show (frame/from-vectors [[-0.5 0.0 0.0 0.0 0.0] [0.5 0.1 1.0 0.6 0.3] [0.0 0.5 0.45 1.0 0.9]])
        bright (volatile! 0)]
    (is (above-ceiling? (sent (show-snapshot show nil [lifting-curves]))) "the pattern's ceiling isn't a show's")
    (check-cases
     (fn [zone _ items]
       (let [drawn (:content (calibrated show items))]
         (when (above-ceiling? drawn) (vswap! bright inc))
         (when (not= (points/frame-bits (frame-rules/sanitize-frame (safety/apply-safety zone drawn)))
                     (points/frame-bits (sent (show-snapshot show zone items))))
           {:problem "other bits than the chain's"}))))
    (is (< (* tried-per-seed (count ceiling-seeds)) @bright) "shows above the pattern's ceiling were tried")))

(deftest a-chain-that-gives-no-points-leaves-the-outline-test
  (doseq [effect-id [:test-no-points :test-nil-frame]
          zone ceiling-zones]
    (testing (str effect-id " in " (pr-str zone))
      (is (= (points/frame-bits (frame-rules/sanitize-frame
                                 (safety/apply-safety zone (test-pattern/safety-layer zone 0.3))))
             (points/frame-bits (sent (pattern-snapshot zone [(item 2 effect-id {})] 0.3)))))
      (is (= {} (output-errors/snapshot))))))

(defn- held-point
  [[x y & rgb]]
  (into [x y] (map #(min (double %) test-pattern/max-brightness)) rgb))

(defn- lit?
  [f i]
  (not (frame/blanked-at? f i)))

(deftest a-calibrated-pattern-is-never-above-the-ceiling-test
  (let [lifted (volatile! 0)]
    (check-cases
     (fn [zone brightness items]
       (let [{:keys [content] drawn :sent} (pattern-as-the-chain-drew-it zone items brightness)
             out (sent (pattern-snapshot zone items brightness))
             lit-from-dark (when (= (frame/n drawn) (frame/n out))
                             (some #(and (lit? out %) (not (lit? drawn %))) (range (frame/n out))))]
         (when (above-ceiling? content) (vswap! lifted inc))
         (cond
           (above-ceiling? out) {:problem "a channel above the ceiling"}
           (not= (frame/n drawn) (frame/n out)) {:problem "points added or lost"}
           lit-from-dark {:problem "a dark point lit"}
           (not= (points/frame-bits (mapv held-point (frame/->vectors drawn))) (points/frame-bits out))
           {:problem "not each channel the chain drew, held to the ceiling, where it was"}))))
    (is (< (* tried-per-seed (count ceiling-seeds)) @lifted) "chains that lift the pattern past the ceiling were tried")))

(defn- brightest
  [f]
  (reduce max 0.0 (mapcat #(subvec % 2 5) (frame/->vectors f))))

(deftest a-lifted-pattern-is-held-to-half-power-test
  (doseq [zone ceiling-zones
          brightness [0.3 0.5 1.0]
          :let [calibrating (pattern-snapshot zone [lifting-curves] brightness)
                identified (update calibrating :engine-inputs assoc :calibrating nil :identify {:p 10000} :wall-ms 7000)]]
    (testing (str "brightness " brightness " in " (pr-str zone))
      (is (= 0.5 (brightest (sent calibrating))))
      (is (= 0.5 (brightest (sent identified))) "Identify's flash too")
      (is (= 0.5 (brightest (frame-rules/sanitize-frame
                             (me/projector-frame :p calibrating {:point-budget 2000 :max-points 5000 :present-at-ns 99}))))
          "and each repeat a buffered driver asks for"))))

(deftest a-colour-that-is-no-finite-number-lights-nothing-test
  (doseq [v [##Inf ##-Inf ##NaN]
          :let [items [(item 3 :test-raw-colour {:values [v 0.4 0.4]})]
                drawn (:sent (pattern-as-the-chain-drew-it nil items 0.3))
                out (sent (pattern-snapshot nil items 0.3))]]
    (is (= (points/frame-bits drawn) (points/frame-bits out)) (str v ": its points stay dropped"))))
