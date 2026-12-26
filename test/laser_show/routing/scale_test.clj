(ns laser-show.routing.scale-test
  "From 1 to 100 lasers: the fold, composition and cue warnings hold at 1, 2,
   3, 8, 24 and 100, and on a 100-laser rig each shared group reaches its
   lasers whole. ZONES_FUZZ_SEED=<n> runs one seed, ZONES_FUZZ_SEEDS=<n> 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.frames :as frames]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.test-support.walk :as walk]))

(def sizes
  "The rigs every property holds on, from one laser to over 100."
  [1 2 3 8 24 100])

(defn- whole [ks] (mapv (fn [k] [(rigs/pid k) nil nil]) ks))

(defn- circle [n color]
  (frame/from-vectors (map (fn [i] (let [a (/ (* 2.0 Math/PI i) n)] (into [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a))] color)))
                           (range n))))

(def ^:private A (circle 33 [0.0 0.0 1.0]))
(def ^:private B (circle 20 [1.0 0.0 0.0]))

(defn- join [& fs] (frames/concatenate-frames (vec fs)))

(defn- expected-fold
  [n middle]
  (let [ks (range 1 (inc n))
        odd (whole (take-nth 2 ks))
        even (whole (take-nth 2 (rest ks)))]
    (cond
      (= 1 n) {:auto/left [[:p1 :L nil]] :auto/right [[:p1 :R nil]] :auto/center (whole [1])
               :auto/odd [[:p1 :L nil]] :auto/even [[:p1 :R nil]]}
      (even? n) (let [h (quot n 2)]
                  {:auto/left (whole (range 1 (inc h))) :auto/right (whole (range (inc h) (inc n)))
                   :auto/center (whole [h (inc h)]) :auto/odd odd :auto/even even})
      :else (let [m (quot (inc n) 2)
                  pm (rigs/pid m)
                  [in-left in-right] (case middle
                                       :split [[[pm :L nil]] [[pm :R nil]]]
                                       :both [[[pm nil :left]] [[pm nil :right]]]
                                       :left [[[pm nil nil]] []]
                                       :right [[] [[pm nil nil]]]
                                       :none [[] []])]
              {:auto/left (into (whole (range 1 m)) in-left)
               :auto/right (into in-right (whole (range (inc m) (inc n))))
               :auto/center (whole [m]) :auto/odd odd :auto/even even}))))

(deftest fold-holds-from-1-to-100-lasers-test
  (doseq [n sizes
          middle [:split :both :left :right :none]]
    (testing (str n " lasers, middle " middle)
      (let [state (rigs/rig-state n :middle middle)
            r (rigs/routing-on state)]
        (is (= (expected-fold n middle) (select-keys (:refs r) rig/auto-refs)) "Left, Right, Center, Odd and Even")
        (is (= (whole (range 1 (inc n))) (rig/resolve-ref r :all)) "All: every laser, whole, in order")
        (is (every? #(= (whole [%]) (rig/resolve-ref r (rig/laser-ref (rigs/pid %)))) (range 1 (inc n))) "each laser's own")
        (is (= (vec (range n)) (mapv #(get-in r [:outputs (rigs/pid %) :index]) (range 1 (inc n)))) "each laser's place in E")))))

(defn- pick [^java.util.Random rng xs] (nth xs (.nextInt rng (count xs))))

(defn- random-frame [^java.util.Random rng]
  (frame/from-vectors (repeatedly (inc (.nextInt rng 12))
                   #(into [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0)]
                          (if (< (.nextDouble rng) 0.8) (pick rng [[1.0 0.0 0.0] [0.0 1.0 0.0] [0.0 0.0 1.0]]) [0.0 0.0 0.0])))))

(defn- scale-world
  [^java.util.Random rng n]
  (let [state (rigs/rig-state n
                              :middle (pick rng [:split :both :left :right :none])
                              :groups (into {} (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.3)]
                                                 [k (pick rng [[:graphics] [:crowd] [:graphics :crowd]])]))
                              :excluded (set (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.1)] k))
                              :limits (into {} (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.1)]
                                                 [k (pick rng [[0.0 -1.0 0.04 1.0] [-0.8 -0.5 0.8 0.5]])])))
        refs (into [:all :graphics :crowd :nobody]
                   (concat rig/auto-refs (repeatedly 4 #(rig/laser-ref (rigs/pid (inc (.nextInt rng n)))))))
        pool (vec (repeatedly 4 #(random-frame rng)))
        key-of #(if (< (.nextDouble rng) 0.3)
                  (targets/normalize-target (repeatedly (+ 2 (.nextInt rng 2)) (fn [] (pick rng refs))))
                  (pick rng refs))]
    {:state state
     :cues (vec (for [c (range (inc (.nextInt rng 3)))]
                  {:cell [c 0] :zone-frames (into {} (repeatedly (inc (.nextInt rng 5)) #(vector (key-of) (pick rng pool))))}))}))

(defn- composition-problem
  [{:keys [state cues]}]
  (let [r (rigs/routing-on state)
        ids (fn [fs] (map #(System/identityHashCode %) fs))]
    (some (fn [p]
            (let [regions (get-in r [:outputs p :regions])
                  result (compose/projector-frame cues r p)
                  split? (compose/split-sides? cues r p)
                  plans (keep #(compose/cue-plan (:zone-frames %) r p split?) cues)
                  drawn (mapcat #(concat (:L %) (:whole %) (:R %)) plans)
                  points (if (seq drawn) (+ (reduce + (map count drawn)) (* 2 (dec (count drawn)))) 0)]
              (cond
                (and result (not (<= 0 (:regions result) 2))) (str p ": " (:regions result) " regions")
                (some (fn [plan] (some #(not (apply distinct? nil (ids (get plan %)))) [:L :whole :R])) plans)
                (str p ": a picture twice in one region")
                (some (fn [plan] (some (set (ids (:whole plan))) (ids (concat (:L plan) (:R plan))))) plans)
                (str p ": a picture whole and in a half")
                (and result (nil? regions) (some #(seq (concat (:L %) (:R %))) plans))
                (str p ": halves with no room for them")
                (and result (not= points (count (:frame result))))
                (str p ": " (count (:frame result)) " points, not " points))))
          (sort (keys (:outputs r))))))

(defn- world-entries
  [{:keys [cues]}]
  (vec (for [{:keys [cell zone-frames]} cues
             [k frame] zone-frames]
         [cell k frame])))

(defn- with-entries
  [world entries]
  (assoc world :cues (vec (for [[cell es] (sort-by key (group-by first entries))]
                            {:cell cell :zone-frames (into {} (map (fn [[_ k frame]] [k frame])) es)}))))

(defn- rig-text
  [state]
  (pr-str {:rig (:rig state)
           :projectors (into (sorted-map) (update-vals (:projectors state) #(select-keys % [:enabled? :exclude-from-all? :zone-groups :safety])))}))

(deftest composition-holds-from-1-to-100-lasers-test
  (doseq [seed (walk/seeds "ZONES_FUZZ" [20261203])
          n sizes]
    (let [rng (java.util.Random. (+ (long seed) (* 1000 (long n))))
          trials (cond (<= n 8) 40 (<= n 24) 12 :else 4)
          failure (some (fn [_] (let [world (scale-world rng n)]
                                  (when-let [problem (composition-problem world)] [problem world])))
                        (range trials))]
      (is (nil? failure)
          (when-let [[problem world] failure]
            (let [replay #(some->> (composition-problem (with-entries world %)) (hash-map :problem))
                  {:keys [steps] {shrunk :problem} :failure} (walk/shrink (world-entries world) replay)]
              (println (str "ZONES FUZZ FAILURE (scale), seed " seed " (ZONES_FUZZ_SEED=" seed "), " n " lasers: " problem
                            "\nRig: " (rig-text (:state world))
                            "\nCues: " (pr-str (:cues world))
                            "\nShrunk: " shrunk "\nShrunk cues: " (pr-str (:cues (with-entries world steps)))))
              (str "seed " seed ", " n " lasers: " problem)))))))

(deftest shared-groups-at-100-lasers-test
  (let [state (rigs/shared-rig)
        r (rigs/routing-on state)
        draws (fn [zone-frames p] (:frame (compose/projector-frame [{:cell [0 0] :zone-frames zone-frames}] r (rigs/pid p))))
        drawing (fn [zone-frames] (count (filter #(draws zone-frames %) (range 1 101))))]
    (testing "each group reaches its lasers, whole, in rig order"
      (is (= (whole (range 1 46)) (rig/resolve-ref r :front)) "Front, p1-p45")
      (is (= (whole (range 41 71)) (rig/resolve-ref r :mid)) "Mid, p41-p70")
      (is (= (whole (range 71 101)) (rig/resolve-ref r :back)) "Back, p71-p100")
      (is (= [] (rig/resolve-ref r :nobody)) "a ref the rig doesn't know: nowhere"))
    (testing "what lasers p1, p43, p60 and p100 draw for each group map"
      (is (= [A A nil nil] (mapv #(draws {:front A} %) [1 43 60 100])))
      (is (= [A (join A B) B nil] (mapv #(draws {:front A :mid B} %) [1 43 60 100])) "p43 is in Front and Mid: both, overlaid")
      (is (= [A A nil A] (mapv #(draws {[:back :front] A} %) [1 43 60 100])))
      (is (= (repeat 4 A) (mapv #(draws {:all A} %) [1 43 60 100]))))
    (testing "how many lasers draw each group"
      (is (= [45 30 30 0 100] (mapv drawing [{:front A} {:mid A} {:back A} {:nobody A} {:all A}]))))
    (testing "one picture under two groups is drawn once on a laser in both"
      (is (= A (draws {:front A :mid A} 43)))
      (is (= 33 (count (draws {:front A :mid A} 43)))))))

(deftest cue-warnings-at-100-lasers-test
  (let [heavy (circle 2000 [1.0 1.0 1.0])
        state (assoc-in (rigs/rig-state 100) [:projectors :p37 :scan-rate] 12000)
        warnings (fn [state zone-frames]
                   (let [cues [{:cell [0 0] :zone-frames zone-frames}]
                         r (rigs/routing-on state)]
                     (get (compose/cue-warnings cues (compose/cue-pictures cues r) r) [0 0])))]
    (is (= {:projector :p37 :points 2000 :fps 6.0 :min-fps 20 :scan-rate 12000}
           (warnings state {:all heavy}))
        "of 100 lasers, the slowest")
    (is (= :p1 (:projector (warnings (rigs/rig-state 100) {:all heavy}))) "a tie: the lowest place")
    (is (= :p51 (:projector (warnings (rigs/rig-state 100) {:auto/right heavy}))) "Right: p51-p100")
    (testing "on the shared rig, the first laser of a group"
      (is (= :p71 (:projector (warnings (rigs/shared-rig) {:back heavy})))))
    (is (nil? (warnings state {:all (circle 500 [1.0 1.0 1.0])})) "a light cue: none")))

(deftest stress-200-lasers-frames-match-three-arity-test
  (let [n 200
        state (rigs/stress-rig n)
        r (rigs/routing-on state)
        cues [{:cell [0 0] :zone-frames (into {} (map (fn [k] [(rigs/stress-group k) (circle (+ 10 (mod k 7)) [1.0 0.0 0.0])])) (range 1 (inc n)))}]
        pictures (compose/cue-pictures cues r)]
    (doseq [k (range 1 (inc n))
            :let [pid (rigs/pid k)]]
      (is (= (compose/projector-frame cues r pid)
             (compose/projector-frame cues pictures r pid))))))
