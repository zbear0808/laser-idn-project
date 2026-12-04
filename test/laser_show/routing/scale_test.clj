(ns laser-show.routing.scale-test
  "From 1 to over 100 lasers (zones revisions ZV4,
   plans/2026-12-03-zones-revisions.md §7.4, Q1, Q-ZV7): the fold,
   composition and the cue warnings hold at 1, 2, 3, 8, 24 and 100 lasers;
   on a 100-laser rig whose lasers share a few groups, each zone reaches its
   group's lasers, whole; the Each laser map sends zone i to the (i+1)-th
   laser. composition-holds-from-1-to-100-lasers-test is seeded:
   ZONES_FUZZ_SEED=<n> runs one seed, ZONES_FUZZ_SEEDS=<n> seeds 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frames :as frames]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-maps :as zone-maps]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.test-support.walk :as walk]))

(def sizes
  "The rigs every property holds on, from one laser to over 100."
  [1 2 3 8 24 100])

(defn- routing-on [state map-id] (rig/routing (rig/routing-inputs state map-id)))

(defn- whole [ks] (mapv (fn [k] [(rigs/pid k) nil nil]) ks))

(defn- circle [n color]
  (mapv (fn [i] (let [a (/ (* 2.0 Math/PI i) n)] (into [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a))] color)))
        (range n)))

(def ^:private A "Circle A: 33 points." (circle 33 [0.0 0.0 1.0]))
(def ^:private B "Circle B: 20 points." (circle 20 [1.0 0.0 0.0]))

(defn- join [& fs] (frames/concatenate-frames (vec fs)))


;; The fold (spec 01 §3)

(defn- expected-fold
  "Spec 01 §3 for E = p1 … pn and the middle policy."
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
            r (routing-on state nil)]
        (is (= (expected-fold n middle) (select-keys (:refs r) rig/auto-refs)) "Left, Right, Center, Odd and Even")
        (is (= (whole (range 1 (inc n))) (rig/resolve-ref r :all)) "All: every laser, whole, in order")
        (is (every? #(= (whole [%]) (rig/resolve-ref r (rig/laser-ref (rigs/pid %)))) (range 1 (inc n))) "each laser's own")
        (is (= (vec (range n)) (mapv #(get-in r [:outputs (rigs/pid %) :index]) (range 1 (inc n)))) "each laser's place in E")))))


;; Composition (spec 01 §6, zones revisions ZV1)

(defn- pick [^java.util.Random rng xs] (nth xs (.nextInt rng (count xs))))

(defn- random-frame [^java.util.Random rng]
  (vec (repeatedly (inc (.nextInt rng 12))
                   #(into [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0)]
                          (if (< (.nextDouble rng) 0.8) (pick rng [[1.0 0.0 0.0] [0.0 1.0 0.0] [0.0 0.0 1.0]]) [0.0 0.0 0.0])))))

(defn- scale-world
  "A rig of n lasers, a built-in map (Each laser too), and 1-3 cues of
   frames by key, from rng: keys over All, the automatic groups, zones A to
   F, the groups, a few lasers' own refs, and unions of them; pictures from
   a small pool, so some keys share one object."
  [^java.util.Random rng n]
  (let [state (rigs/rig-state n
                              :middle (pick rng [:split :both :left :right :none])
                              :groups (into {} (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.3)]
                                                 [k (pick rng [[:graphics] [:crowd] [:graphics :crowd]])]))
                              :excluded (set (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.1)] k))
                              :limits (into {} (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.1)]
                                                 [k (pick rng [[0.0 -1.0 0.04 1.0] [-0.8 -0.5 0.8 0.5]])])))
        refs (into [:all :graphics :crowd :zone/a :zone/b :zone/c :zone/d :zone/e :zone/f]
                   (concat rig/auto-refs (repeatedly 4 #(rig/laser-ref (rigs/pid (inc (.nextInt rng n)))))))
        pool (vec (repeatedly 4 #(random-frame rng)))
        key-of #(if (< (.nextDouble rng) 0.3)
                  (targets/normalize-target (repeatedly (+ 2 (.nextInt rng 2)) (fn [] (pick rng refs))))
                  (pick rng refs))]
    {:state state
     :map-id (pick rng [:map/left-right :map/odd-even :map/unison :map/each-laser])
     :cues (vec (for [c (range (inc (.nextInt rng 3)))]
                  {:cell [c 0] :zone-frames (into {} (repeatedly (inc (.nextInt rng 5)) #(vector (key-of) (pick rng pool))))}))}))

(defn- composition-problem
  "What is wrong with what a laser of the world draws, or nil: more than
   two halves; a picture twice in one region, or whole and in a half; or
   points other than each picture once in each region it is in, plus 2 per
   join."
  [{:keys [state map-id cues]}]
  (let [r (routing-on state map-id)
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
  "A world's cues as walk/shrink's steps: [cell key picture] each."
  [{:keys [cues]}]
  (vec (for [{:keys [cell zone-frames]} cues
             [k frame] zone-frames]
         [cell k frame])))

(defn- with-entries
  "world with the cues entries (world-entries) make, in cell order."
  [world entries]
  (assoc world :cues (vec (for [[cell es] (sort-by key (group-by first entries))]
                            {:cell cell :zone-frames (into {} (map (fn [[_ k frame]] [k frame])) es)}))))

(defn- rig-text
  "What a failure prints of a world's rig: [:rig], and each laser's
   switches, groups and safety limit."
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
                            "\nMap: " (:map-id world) "\nRig: " (rig-text (:state world))
                            "\nCues: " (pr-str (:cues world))
                            "\nShrunk: " shrunk "\nShrunk cues: " (pr-str (:cues (with-entries world steps)))))
              (str "seed " seed ", " n " lasers: " problem)))))))


;; A big rig shares a few zones (Q-ZV7, §7.4)

(deftest shared-zones-at-100-lasers-test
  (let [state (rigs/shared-rig)
        r (routing-on state rigs/shared-map-id)
        draws (fn [zone-frames p] (:frame (compose/projector-frame [{:cell [0 0] :zone-frames zone-frames}] r (rigs/pid p))))
        drawing (fn [zone-frames] (count (filter #(draws zone-frames %) (range 1 101))))]
    (testing "each zone reaches its lane's group, whole, in rig order"
      (is (= (whole (range 1 46)) (rig/resolve-ref r :zone/a)) "A: Front, p1-p45")
      (is (= (whole (range 41 71)) (rig/resolve-ref r :zone/b)) "B: Mid, p41-p70")
      (is (= (whole (range 71 101)) (rig/resolve-ref r :zone/c)) "C: Back, p71-p100")
      (is (= [] (rig/resolve-ref r :zone/d)) "D: past the three lanes, nowhere"))
    (testing "§7.4's table"
      (is (= [A A nil nil] (mapv #(draws {:zone/a A} %) [1 43 60 100])))
      (is (= [A (join A B) B nil] (mapv #(draws {:zone/a A :zone/b B} %) [1 43 60 100])) "p43 is in Front and Mid: both, overlaid")
      (is (= [A A nil A] (mapv #(draws {[:zone/a :zone/c] A} %) [1 43 60 100])))
      (is (= (repeat 4 A) (mapv #(draws {:all A} %) [1 43 60 100]))))
    (testing "how many lasers draw each zone"
      (is (= [45 30 30 0 100] (mapv drawing [{:zone/a A} {:zone/b A} {:zone/c A} {:zone/d A} {:all A}]))))
    (testing "one picture under two zones is drawn once on a laser in both"
      (is (= A (draws {:zone/a A :zone/b A} 43)))
      (is (= 33 (count (draws {:zone/a A :zone/b A} 43)))))))


;; The cue warnings (spec 01 §8)

(deftest cue-warnings-at-100-lasers-test
  (let [heavy (circle 2000 [1.0 1.0 1.0])
        state (assoc-in (rigs/rig-state 100) [:projectors :p37 :scan-rate] 12000)
        warnings (fn [state map-id zone-frames]
                   (get (compose/cue-warnings [{:cell [0 0] :zone-frames zone-frames}] (routing-on state map-id)) [0 0]))]
    (is (= {:projector :p37 :points 2000 :fps 6.0 :min-fps 20 :scan-rate 12000}
           (warnings state :map/left-right {:all heavy}))
        "of 100 lasers, the slowest")
    (is (= :p1 (:projector (warnings (rigs/rig-state 100) :map/left-right {:all heavy}))) "a tie: the lowest place")
    (is (= :p51 (:projector (warnings (rigs/rig-state 100) :map/left-right {:zone/b heavy}))) "zone B, Right: p51-p100")
    (testing "on the shared rig, the first laser of a zone's group"
      (is (= :p71 (:projector (warnings (rigs/shared-rig) rigs/shared-map-id {:zone/c heavy})))))
    (is (nil? (warnings state :map/left-right {:all (circle 500 [1.0 1.0 1.0])})) "a light cue: none")))


;; The Each laser map (Q-ZV4 A)

(deftest each-laser-map-lanes-test
  (let [each (zone-maps/map-by-id {} :map/each-laser)
        lanes (fn [state] (rig/map-lanes (rig/rig-inputs state) each))]
    (testing "§7.4: one laser, its halves; more, each laser's own, in rig order"
      (is (= [:auto/left :auto/right] (lanes (rigs/rig-state 1))))
      (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3] (lanes (rigs/rig-state 3))))
      (is (= (mapv #(rig/laser-ref (rigs/pid %)) (range 1 101)) (lanes (rigs/rig-state 100))))
      (is (= [] (lanes (rigs/rig-state 0))) "no laser: no lane")
      (is (= [:auto.laser/p1 :auto.laser/p3 :auto.laser/p4] (lanes (rigs/rig-state 4 :excluded #{2})))
          "E: a laser excluded from All has no lane")
      (is (= [:auto.laser/p2 :auto.laser/p3] (lanes (rigs/rig-state 3 :disabled #{1}))) "nor does one that is off")
      (is (= [:auto/left :auto/right] (rig/map-lanes (rig/rig-inputs (rigs/rig-state 1)) {:lanes [:auto/left :auto/right]}))
          "any other map: its own lanes"))
    (testing "zone i goes to the (i+1)-th laser of E, and a zone past E nowhere"
      (let [one (routing-on (rigs/rig-state 1) :map/each-laser)
            three (routing-on (rigs/rig-state 3) :map/each-laser)
            hundred (routing-on (rigs/rig-state 100) :map/each-laser)]
        (is (= [[[:p1 :L nil]] [[:p1 :R nil]] []] (mapv #(rig/resolve-ref one %) [:zone/a :zone/b :zone/c])))
        (is (= [(whole [1]) (whole [3]) []] (mapv #(rig/resolve-ref three %) [:zone/a :zone/c :zone/d])))
        (is (= :zone/cv (targets/zone-ref 99)))
        (is (= [(whole [1]) (whole [3]) (whole [100]) []] (mapv #(rig/resolve-ref hundred %) [:zone/a :zone/c :zone/cv :zone/cw])))))
    (testing "the routing carries the lanes it worked out"
      (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3] (:lanes (routing-on (rigs/rig-state 3) :map/each-laser)))))))
