(ns laser-show.routing.compose-test
  "What one laser draws from a tick: the spec's worked examples on real refs, the rules behind them, and
   seeded properties."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.pprint :as pprint]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.fit-guard :as fit-guard]
            [laser-show.animation.frame :as frame]
            [laser-show.test-support.points :as points]
            [laser-show.animation.frames :as frames]
            [laser-show.routing.compose :as compose]
            [laser-show.routing.rig :as rig]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.services.frame-service :as frame-service]
            [laser-show.test-support.rigs :as rigs]
            [laser-show.test-support.walk :as walk]))

(defn- pid [k] (keyword (str "p" k)))

(defn- circle
  [n]
  (frame/from-vectors (map (fn [i] (let [a (/ (* 2.0 Math/PI i) n)] [(* 0.5 (Math/cos a)) (* 0.5 (Math/sin a)) 0.0 0.0 1.0]))
                           (range n))))

(def ^:private A (circle 33))

(def ^:private B (frame/from-vectors (map (fn [i] [(- (/ i 32.0) 1.0) (* 0.5 (Math/sin (* i 0.3))) 1.0 0.0 0.0]) (range 64))))

(defn- rig-state
  [n & {:keys [middle groups limits excluded]}]
  {:projectors (into {} (for [k (range 1 (inc n))]
                          [(pid k) (cond-> {:name (str "Laser " k) :host (str "10.0.0." k) :service-id 1
                                            :enabled? true :zone-groups (get groups k [])}
                                     (get limits k) (assoc :safety {:limit (get limits k)})
                                     (contains? excluded k) (assoc :exclude-from-all? true))]))
   :rig (cond-> {:order []} middle (assoc :middle middle))
   :zone-groups {:graphics {:name "Graphics"} :crowd {:name "Crowd"}}})

(defn- routing [state] (rig/routing (rig/routing-inputs state)))

(defn- cue
  ([zone-frames] (cue [0 0] zone-frames))
  ([cell zone-frames] {:cell cell :zone-frames zone-frames}))

(defn- draws
  [cues r p]
  (when-let [{:keys [frame regions]} (compose/projector-frame cues r p)]
    [frame regions]))

(def ^:private L1 [-0.25 0.0 0.75])
(def ^:private R1 [0.25 0.0 0.75])

(defn- fit [frame region] (compose/fit-region frame region))

(defn- join [& fs] (frames/concatenate-frames (vec fs)))

(deftest example-a-a-picture-moves-between-halves-test
  (let [r (routing (rig-state 1))]
    (is (= [(fit A L1) 1] (draws [(cue {:auto/left A})] r :p1)) "A under Left: fitted in the left half")
    (is (= [(fit A R1) 1] (draws [(cue {:auto/right A})] r :p1)) "the next tick under Right: in the right half")
    (is (= 33 (count (fit A L1))))))

(deftest example-b-one-laser-draws-two-fitted-halves-test
  (let [r (routing (rig-state 1))
        [frame regions] (draws [(cue {:auto/left A :auto/right B})] r :p1)]
    (is (= (join (fit A L1) (fit B R1)) frame) "the circle in L, a jump, the wave in R")
    (is (= 99 (count frame)))
    (is (= 2 regions))))

(deftest example-c-both-halves-draw-in-each-test
  (testing "a target that names both halves of one laser is drawn twice, once in each"
    (let [r (routing (rig-state 1))
          both [(join (fit A L1) (fit A R1)) 2]]
      (is (= both (draws [(cue {[:auto/left :auto/right] A})] r :p1)) "one key on both halves: in :L and in :R")
      (is (= 68 (count (first (draws [(cue {[:auto/left :auto/right] A})] r :p1)))) "2P + 2 points")
      (is (= both (draws [(cue {[:auto/even :auto/odd] A})] r :p1)) "Odd and Even, the same halves")
      (is (= {:L [A] :whole [] :R [A]} (compose/cue-plan {[:auto/left :auto/right] A} r :p1 false))
          "the plan holds the picture in each half"))))

(deftest example-d-two-keys-two-pictures-overlay-test
  (let [r (routing (rig-state 1 :groups {1 [:graphics]}))
        [frame regions] (draws [(cue {:graphics B :all A})] r :p1)]
    (is (= (join A B) frame) "both, whole, All before Graphics")
    (is (= [99 0] [(count frame) regions]))))

(deftest example-e-one-key-through-two-groups-is-drawn-once-test
  (let [r (routing (rig-state 1 :groups {1 [:graphics]}))]
    (is (= [A 0] (draws [(cue {[:all :graphics] A})] r :p1)) "33 points, where two keys holding it sent 68")))

(deftest example-f-split-middle-laser-test
  (let [r (routing (rig-state 3))
        cues [(cue {:auto/left A :auto/right B})]
        L2 (get-in r [:outputs :p2 :regions :L])
        R2 (get-in r [:outputs :p2 :regions :R])]
    (is (= [A 0] (draws cues r :p1)))
    (is (= [(join (fit A L2) (fit B R2)) 2] (draws cues r :p2)) "the middle laser: A in its left half, B in its right")
    (is (= 99 (count (first (draws cues r :p2)))))
    (is (= [B 0] (draws cues r :p3)))))

(deftest example-g-both-middle-splits-when-both-sides-differ-test
  (let [r (routing (rig-state 3 :middle :both))
        cues [(cue {:auto/left A :auto/right B})]
        {:keys [L R]} (get-in r [:outputs :p2 :regions])]
    (is (= [A 0] (draws cues r :p1)))
    (is (= [(join (fit A L) (fit B R)) 2] (draws cues r :p2)) "two different pictures, one each side: it splits")
    (is (= [B 0] (draws cues r :p3)))))

(deftest example-h-both-middle-with-one-side-stays-whole-test
  (let [r (routing (rig-state 3 :middle :both))
        cues [(cue {:auto/left A})]]
    (is (= [A 0] (draws cues r :p1)))
    (is (= [A 0] (draws cues r :p2)) "only Left is lit: whole")
    (is (nil? (draws cues r :p3)))))

(deftest both-middle-splits-across-two-cues-test
  (testing "one cue on Left, another on Right: the middle laser splits"
    (let [r (routing (rig-state 3 :middle :both))
          {:keys [L R]} (get-in r [:outputs :p2 :regions])
          cues [(cue [0 0] {:auto/left A}) (cue [1 0] {:auto/right B})]]
      (is (true? (compose/split-sides? cues r :p2)))
      (is (= [(join (fit A L) (fit B R)) 2] (draws cues r :p2)))
      (is (false? (compose/split-sides? [(first cues)] r :p2)) "one side alone doesn't"))))

(deftest example-j-groups-with-no-laser-are-dark-test
  (testing "four places lit, Left, Right, and Crowd and Graphics, which no laser is in"
    (let [C (circle 12) D (circle 9)
          zone-frames {:auto/left A :auto/right B :crowd C :graphics D}]
      (testing "two lasers: A alone on Left, B alone on Right"
        (let [r (routing (rig-state 2))]
          (is (= [A 0] (draws [(cue zone-frames)] r :p1)))
          (is (= [B 0] (draws [(cue zone-frames)] r :p2)))))
      (testing "one laser: A in its left half, B in its right"
        (let [r (routing (rig-state 1))]
          (is (= [(join (fit A L1) (fit B R1)) 2] (draws [(cue zone-frames)] r :p1)))))
      (testing "three lasers, the middle split: p1 A, p2 A left and B right, p3 B"
        (let [r (routing (rig-state 3))
              {L2 :L R2 :R} (get-in r [:outputs :p2 :regions])]
          (is (= [A 0] (draws [(cue zone-frames)] r :p1)))
          (is (= [(join (fit A L2) (fit B R2)) 2] (draws [(cue zone-frames)] r :p2)))
          (is (= [B 0] (draws [(cue zone-frames)] r :p3))))))))

(deftest same-picture-is-drawn-once-per-half-test
  (let [r (routing (rig-state 1))]
    (is (= [(join (fit A L1) (fit A R1)) 2] (draws [(cue {:auto/left A :auto/right A})] r :p1))
        "the same object in both halves: once in each")
    (is (= [{:keys [:auto/left :auto/right] :frame A :region :both :side nil}]
           (compose/merge-pictures (compose/contributions {:auto/right A :auto/left A} r :p1))))
    (testing "the same object under a half's key and a both-halves key: still once in each half"
      (is (= [(join (fit A L1) (fit A R1)) 2] (draws [(cue {:auto/left A [:auto/left :auto/right] A})] r :p1))))
    (testing "an equal frame that isn't the same object is another picture"
      (let [copy (frame/from-vectors (frame/->vectors A))]
        (is (= [(join (fit A L1) (fit copy R1)) 2] (draws [(cue {:auto/left A :auto/right copy})] r :p1)))))
    (testing "the same picture on both sides of a :both middle doesn't split it"
      (let [r3 (routing (rig-state 3 :middle :both))]
        (is (= [A 0] (draws [(cue {:auto/left A :auto/right A})] r3 :p2)))))))

(deftest side-is-kept-only-when-every-entry-agrees-test
  (let [r (routing (rig-state 3 :middle :both))]
    (is (= [{:keys [:auto/left] :frame A :region nil :side :left}] (compose/contributions {:auto/left A} r :p2)))
    (is (= [{:keys [[:all :auto/left]] :frame A :region nil :side nil}]
           (compose/contributions {[:all :auto/left] A} r :p2))
        "All reaches it with no side: the key has none")
    (is (= [{:keys [[:auto/left :auto/right]] :frame A :region nil :side nil}]
           (compose/contributions {[:auto/left :auto/right] A} r :p2)))
    (testing "so it takes no part in the split"
      (is (= [(join B A) 0] (draws [(cue {[:all :auto/left] A :auto/right B})] r :p2))
          "Right's B alone is tagged: both whole, the single key first"))))

(deftest split-middle-draws-both-halves-test
  (testing "three lasers, the middle split; Left and Right at once"
    (let [r (routing (rig-state 3))
          {:keys [L R]} (get-in r [:outputs :p2 :regions])
          cues [(cue {[:auto/left :auto/right] A})]]
      (is (= [A 0] (draws cues r :p1)) "p1 is in Left only: whole")
      (is (= [(join (fit A L) (fit A R)) 2] (draws cues r :p2)) "the middle laser, in both: once in each half")
      (is (= [A 0] (draws cues r :p3)) "p3 is in Right only: whole")))
  (testing "five lasers: the middle one is p3"
    (let [r (routing (rig-state 5))
          {:keys [L R]} (get-in r [:outputs :p3 :regions])]
      (is (= [(join (fit A L) (fit A R)) 2] (draws [(cue {[:auto/left :auto/right] A})] r :p3)))
      (is (= [A 0] (draws [(cue {[:auto/left :auto/right] A})] r :p2))))))

(deftest whole-entry-wins-test
  (testing "a whole entry among a key's halves: the picture once, whole"
    (let [r (routing (rig-state 1))]
      (is (= [A 0] (draws [(cue {[:all :auto/left] A})] r :p1)) "All and Left")
      (is (= [A 0] (draws [(cue {[:all :auto/left :auto/right] A})] r :p1)) "All and both halves")
      (is (= [A 0] (draws [(cue {[:auto/center :auto/left :auto/right] A})] r :p1)) "Center is the whole laser")
      (is (= [A 0] (draws [(cue {:all A [:auto/left :auto/right] A})] r :p1))
          "the same object under All and under both halves: once, whole")
      (is (= [{:keys [:all [:auto/left :auto/right]] :frame A :region nil :side nil}]
             (compose/merge-pictures (compose/contributions {:all A [:auto/left :auto/right] A} r :p1))))))
  (testing "another picture whole doesn't stop one on both halves drawing in each"
    (let [r (routing (rig-state 1))]
      (is (= [(join (fit A L1) B (fit A R1)) 2] (draws [(cue {:all B [:auto/left :auto/right] A})] r :p1))))))

(deftest both-middle-stays-whole-test
  (testing "a :both middle is in Left and in Right whole: a key on both draws once, whole"
    (let [r (routing (rig-state 3 :middle :both))]
      (is (= [A 0] (draws [(cue {[:auto/left :auto/right] A})] r :p2)))
      (is (= [{:keys [[:auto/left :auto/right]] :frame A :region nil :side nil}]
             (compose/contributions {[:auto/left :auto/right] A} r :p2))))))

(deftest no-room-draws-both-halves-whole-test
  (testing "one laser whose safe area is 0.04 wide has no halves: a picture on both is drawn whole, once, and it says why"
    (let [r (routing (rig-state 1 :limits {1 [0.0 -1.0 0.04 1.0]}))]
      (is (nil? (get-in r [:outputs :p1 :regions])))
      (is (= {:frame A :regions 0 :no-room? true} (compose/projector-frame [(cue {[:auto/left :auto/right] A})] r :p1)))
      (is (= 33 (compose/cue-points {[:auto/left :auto/right] A} r :p1)) "counted once"))))

(def ^:private two-halves-table
  [[500 1002 false 1002 false]
   [625 1252 true 1250 false]
   [800 1602 true 1250 false]
   [1041 2084 true 1251 true]
   [1200 2402 true 1442 true]
   [2000 4002 true 2402 true]])

(defn- warnings-of
  [cues routing]
  (compose/cue-warnings cues (compose/cue-pictures cues routing) routing))

(deftest two-halves-fit-guard-table-test
  (let [r (routing (rig-state 1))
        {:keys [scan-rate fit]} (get-in r [:outputs :p1])]
    (is (= [25000 20] [scan-rate (:min-fps fit)]) "the defaults: a budget of 1,250")
    (doseq [[n twice warned? after low?] two-halves-table]
      (testing (str "a picture of " n " points on Left and Right, one laser")
        (let [zone-frames {[:auto/left :auto/right] (circle n)}
              composed (compose/projector-frame [(cue zone-frames)] r :p1)
              {guarded :frame record :fit} (fit-guard/guard (:frame composed) scan-rate fit)]
          (is (= [twice 2] [(count (:frame composed)) (:regions composed)]) "drawn in each half: 2P + 2 points")
          (is (= twice (compose/cue-points zone-frames r :p1)) "as the cue warnings count it")
          (is (= warned? (contains? (warnings-of [(cue zone-frames)] r) [0 0])) "the cue's ⚠, before the guard")
          (is (= after (count guarded) (:points record)) "after the guard")
          (is (= low? (< (double (:guard-fps record)) 20.0)) "LOW FPS"))))
    (testing "once, whole, as before: 2,000 points are thinned to the budget"
      (is (= 1250 (count (:frame (fit-guard/guard (circle 2000) scan-rate fit))))))))

(deftest buckets-go-left-whole-right-in-key-order-test
  (let [r (routing (rig-state 1))
        [a b c d e f] (map (fn [k] (frame/from-vectors (mapv (fn [[x y]] [x y 0.1 (* 0.1 k) 1.0]) (frame/->vectors (circle 5)))))
                           (range 6))
        entries [[:auto/right a] [:auto/even b] [:all c] [:auto/center d] [:auto/left e] [:auto/odd f]]
        expected (join (fit (join e f) L1) (join c d) (fit (join b a) R1))]
    (is (= [expected 2] (draws [(cue (into {} entries))] r :p1))
        "Left's then Odd's in the left half, All's then Center's whole, Even's then Right's in the right half")
    (is (= [expected 2] (draws [(cue (apply array-map (mapcat identity (reverse entries))))] r :p1))
        "whatever the order of the keys in the cue's map")))

(deftest key-order-test
  (let [ks [[:beams :auto/left] :graphics [:all :graphics :auto/center] :auto/odd :auto/left :auto/right
            [:all :graphics] :all :auto.laser/p1 [:auto/left :auto/right]]]
    (is (= [:all :graphics :auto/left :auto/odd :auto/right :auto.laser/p1
            [:all :graphics] [:all :graphics :auto/center] [:beams :auto/left] [:auto/left :auto/right]]
           (sort-by compose/key-order ks))
        "single refs by namespace (none first) and name, then vector keys ref by ref (a key that starts another first)")
    (is (= (sort-by compose/key-order ks) (sort-by compose/key-order (reverse ks))))))

(deftest compare-keys-is-key-order-test
  (let [rng (java.util.Random. 5)
        refs [:all :graphics :beams :auto/left :auto/right :auto/center :auto/odd
              :auto.laser/p1 :auto.laser/p10 :zone :other/A1 :other/a "str" 7]
        pick #(nth refs (.nextInt rng (count refs)))
        k (fn [] (case (.nextInt rng 3)
                   0 (pick)
                   1 (vec (repeatedly (.nextInt rng 4) pick))
                   (vec (repeatedly (inc (.nextInt rng 2)) pick))))
        ks (vec (repeatedly 400 k))]
    (doseq [a (take 200 ks) b ks]
      (is (= (Integer/signum (int (compare (compose/key-order a) (compose/key-order b))))
             (Integer/signum (int (compose/compare-keys a b))))
          (pr-str a b)))
    (is (= (sort-by compose/key-order ks) (compose/in-key-order identity ks)))
    (is (= [:all] (compose/in-key-order identity [:all])))
    (is (nil? (compose/in-key-order identity nil)))))

(deftest fit-region-test
  (is (= [[0.5 0.75 0.1 0.2 0.3] [-1.0 0.0 0.0 0.0 0.0] [-0.25 0.0 1.0 1.0 1.0]]
         (frame/->vectors (compose/fit-region (frame/from-vectors [[1.0 1.0 0.1 0.2 0.3] [-1.0 0.0 0.0 0.0 0.0] [0.0 0.0 1.0 1.0 1.0]])
                                              [-0.25 0.0 0.75])))
      "(x, y) to (cx + s·x, cy + s·y); colours unchanged")
  (is (= [] (compose/fit-region [] [0.0 0.0 1.0]))))

(deftest degenerate-safe-area-draws-no-halves-test
  (testing "one laser with a safe area 0.04 wide: no halves, its whole content still drawn"
    (let [r (routing (rig-state 1 :limits {1 [0.0 -1.0 0.04 1.0]}))]
      (is (nil? (get-in r [:outputs :p1 :regions])))
      (is (= {:frame A :regions 0 :no-room? true}
             (compose/projector-frame [(cue {:auto/left B :all A :auto/right (circle 7)})] r :p1)))
      (is (= {:frame [] :regions 0 :no-room? true} (compose/projector-frame [(cue {:auto/left A})] r :p1))
          "only halves to draw: nothing, and it says why")
      (is (= {:frame A :regions 0} (compose/projector-frame [(cue {:all A})] r :p1)) "whole content says nothing")))
  (testing "a :both middle with no halves never splits: both pictures whole"
    (let [r (routing (rig-state 3 :middle :both :limits {2 [0.0 -1.0 0.04 1.0]}))]
      (is (false? (compose/split-sides? [(cue {:auto/left A :auto/right B})] r :p2)))
      (is (= [(join A B) 0] (draws [(cue {:auto/left A :auto/right B})] r :p2))))))

(deftest cues-join-in-their-order-test
  (let [r (routing (rig-state 1))]
    (is (= [(join A B) 0] (draws [(cue [0 0] {:all A}) (cue [1 0] {:all B})] r :p1)))
    (is (= [(join B A) 0] (draws [(cue [1 0] {:all B}) (cue [0 0] {:all A})] r :p1)))
    (is (= [(join (fit A L1) B) 1] (draws [(cue [0 0] {:auto/left A}) (cue [1 0] {:all B})] r :p1))
        "each cue built, then joined")))

(deftest lone-whole-picture-is-not-copied-test
  (let [pieces #'compose/pieces
        whole [A B]]
    (doseq [[label fits] [["a laser with halves" (get-in (routing (rig-state 1)) [:outputs :p1 :regions])]
                          ["a laser without" nil]]]
      (testing label
        (is (identical? whole (pieces {:L [] :whole whole :R []} fits)) "no halves in the plan: its :whole itself")
        (is (= [(fit A L1) A B] (pieces {:L [A] :whole whole :R []} (get-in (routing (rig-state 1)) [:outputs :p1 :regions])))
            "a half in the plan: the fitted half, then the whole")))
    (let [r (routing (rig-state 1))]
      (is (identical? A (:frame (compose/projector-frame [(cue {:all A})] r :p1)))
          "one cue, one whole picture: the laser's frame is that frame"))))

(deftest nothing-reaches-the-laser-is-nil-test
  (let [state (rig-state 2 :groups {1 [:graphics]})
        r (routing state)]
    (is (nil? (compose/projector-frame [(cue {:auto/left A})] r :p2)) "Left is the other laser")
    (is (nil? (compose/projector-frame [(cue {:graphics A})] r :p2)))
    (is (nil? (compose/projector-frame [(cue {:nowhere A})] r :p1)) "a ref the rig doesn't know")
    (is (nil? (compose/projector-frame [] r :p1)) "no cue")
    (is (nil? (compose/projector-frame [(cue {})] r :p1)) "a cue that rendered nothing")
    (is (nil? (compose/projector-frame [(cue {:all A})] r :p9)) "a laser the routing doesn't have")
    (is (nil? (compose/projector-frame [(cue {:all A})] (routing (assoc-in state [:projectors :p1 :enabled?] false)) :p1))
        "one that is off")
    (is (nil? (compose/projector-frame [(cue {:all A})] nil :p1)) "no routing")
    (is (zero? (compose/cue-points {:auto/left A} r :p2)))))

(deftest plan-points-equal-the-drawn-frame-test
  (let [r1 (routing (rig-state 1))
        r3 (routing (rig-state 3 :middle :both))]
    (doseq [[r p zone-frames split?] [[r1 :p1 {:auto/left A :auto/right B :all A} false]
                                      [r1 :p1 {:auto/left A :auto/right A} false]
                                      [r3 :p2 {:auto/left A :auto/right B} true]
                                      [r3 :p2 {:auto/left A :auto/right B} false]
                                      [r3 :p1 {:auto/odd B :all A :auto/left B} false]]]
      (let [plan (compose/cue-plan zone-frames r p split?)
            drawn (:frame (compose/projector-frame [(cue zone-frames)] r p))]
        (is (= (count drawn) (compose/plan-points plan)) "split or not")
        (is (= (count drawn) (compose/cue-points zone-frames r p)))))
    (is (= 99 (compose/plan-points {:L [A] :whole [] :R [B]})) "every frame's points and 2 per join")
    (is (zero? (compose/plan-points nil)))))

(defn- old-frame
  [state cues p]
  (frames/concatenate-frames
   (into [] (keep (fn [{:keys [zone-frames]}]
                    (frames/concatenate-frames (into [] (keep #(get zone-frames %)) (rig/refs-for state p)))))
         cues)))

(deftest old-show-draws-the-same-points-test
  (let [state (rig-state 3 :groups {1 [:graphics] 2 [:graphics :crowd] 3 [:crowd :graphics]} :excluded #{3})
        r (routing state)]
    (testing "each cue reaching a laser through one key: the very same frame"
      (let [cues [(cue [0 0] {:all A}) (cue [1 0] {:graphics B}) (cue [2 0] {:crowd A})]]
        (doseq [p [:p1 :p2 :p3]]
          (is (= (old-frame state cues p) (:frame (compose/projector-frame cues r p))) (name p)))))
    (testing "a cue reaching one through two keys: the same points, in the spec's order"
      (let [cues [(cue {:graphics A :crowd B})]
            old (old-frame state cues :p2)
            new (:frame (compose/projector-frame cues r :p2))]
        (is (= (join A B) old) "its list put Graphics first")
        (is (= (join B A) new) "Crowd before Graphics, by name")
        (is (= (frequencies (remove #(= [0.0 0.0 0.0] (subvec % 2 5)) (frame/->vectors old)))
               (frequencies (remove #(= [0.0 0.0 0.0] (subvec % 2 5)) (frame/->vectors new)))))
        (is (= (count old) (count new)))))))

(defn- pick [^java.util.Random rng xs] (nth xs (.nextInt rng (count xs))))

(defn- random-frame
  [^java.util.Random rng]
  (vec (repeatedly (inc (.nextInt rng 20))
                   #(let [lit? (< (.nextDouble rng) 0.8)
                          c (if lit? (pick rng [[1.0 0.0 0.0] [0.0 1.0 0.0] [0.0 0.0 1.0] [1.0 1.0 1.0]]) [0.0 0.0 0.0])]
                      (into [(- (* 2.0 (.nextDouble rng)) 1.0) (- (* 2.0 (.nextDouble rng)) 1.0)] c)))))

(defn- random-state [^java.util.Random rng]
  (let [n (inc (.nextInt rng 6))]
    (rig-state n
               :middle (pick rng [:split :both :left :right :none])
               :groups (into {} (for [k (range 1 (inc n))]
                                  [k (vec (distinct (repeatedly (.nextInt rng 3) #(pick rng [:graphics :crowd]))))]))
               :limits (into {} (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.15)]
                                  [k (pick rng [[0.0 -1.0 0.04 1.0] [-0.8 -0.5 0.8 0.5]])]))
               :excluded (set (for [k (range 1 (inc n)) :when (< (.nextDouble rng) 0.15)] k)))))

(defn- random-cue [^java.util.Random rng refs pool cell]
  (let [single #(pick rng refs)
        k (fn [] (if (< (.nextDouble rng) 0.3)
                   (targets/normalize-target (repeatedly (+ 2 (.nextInt rng 2)) single))
                   (single)))]
    (cue cell (into {} (repeatedly (inc (.nextInt rng 5)) #(vector (k) (pick rng pool)))))))

(defn- reordered
  [^java.util.Random rng c]
  (let [entries (java.util.ArrayList. ^java.util.Collection (vec (:zone-frames c)))]
    (java.util.Collections/shuffle entries rng)
    (assoc c :zone-frames (apply array-map (mapcat identity entries)))))

(deftest composition-invariants-test
  (let [rng (java.util.Random. 20261120)]
    (dotimes [_ 2000]
      (let [state (random-state rng)
            r (routing state)
            refs (into [:all :graphics :crowd :nowhere] (concat rig/auto-refs (map rig/laser-ref (keys (:projectors state)))))
            pool (vec (repeatedly 4 #(frame/from-vectors (random-frame rng))))
            cues (mapv #(random-cue rng refs pool [% 0]) (range (inc (.nextInt rng 3))))]
        (doseq [p (keys (:outputs r))]
          (let [result (compose/projector-frame cues r p)
                regions (get-in r [:outputs p :regions])
                pictures (mapv #(compose/merge-pictures (compose/contributions (:zone-frames %) r p)) cues)
                drawn (into [] (comp cat (mapcat (fn [{:keys [region] :as pic}]
                                                   (cond (nil? region) [pic]
                                                         (= :both region) (if regions [pic pic] [pic])
                                                         regions [pic]
                                                         :else []))))
                            pictures)
                reaches? (fn [k] (some #(= p (first %)) (mapcat #(rig/resolve-ref r %) (rig/key-refs k))))
                split? (compose/split-sides? cues r p)
                ids (fn [fs] (map #(System/identityHashCode %) fs))]
            (doseq [[c ps] (map vector cues pictures)]
              (is (= (set (filter reaches? (keys (:zone-frames c)))) (set (mapcat :keys ps))) "every key that reaches it")
              (is (apply distinct? nil (mapcat :keys ps)) "each key once")
              (is (apply distinct? nil (map #(System/identityHashCode (:frame %)) ps)) "each picture once in a cue")
              (when-let [plan (compose/cue-plan (:zone-frames c) r p split?)]
                (doseq [bucket [:L :whole :R]]
                  (is (apply distinct? nil (ids (get plan bucket))) "each picture at most once in each region"))
                (is (empty? (filter (set (ids (:whole plan))) (ids (concat (:L plan) (:R plan)))))
                    "a picture drawn whole isn't in a half too")))
            (if (every? empty? pictures)
              (is (nil? result))
              (let [frame (:frame result)]
                (is (<= 0 (:regions result) 2) "at most two regions")
                (is (= (if (seq drawn) (+ (reduce + (map (comp count :frame) drawn)) (* 2 (dec (count drawn)))) 0)
                       (count frame))
                    "the distinct pictures' points, and 2 per join")
                (is (= (merge-with + (frequencies (map #(subvec % 2 5) (mapcat (comp frame/->vectors :frame) drawn)))
                                   (when (< 1 (count drawn)) {[0.0 0.0 0.0] (* 2 (dec (count drawn)))}))
                       (frequencies (map #(subvec % 2 5) (frame/->vectors frame))))
                    "no colour changed")
                (is (= result (compose/projector-frame (mapv #(reordered rng %) cues) r p))
                    "the same frame whatever the order of each cue's keys")))))))))

(deftest cue-warnings-name-the-worst-laser-test
  (let [heavy (circle 2000)
        r (routing (-> (rig-state 3)
                       (assoc-in [:projectors :p2 :fit] {:min-fps 10})
                       (assoc-in [:projectors :p3 :scan-rate] 30000)))]
    (is (= {[0 0] {:projector :p1 :points 2000 :fps 12.5 :min-fps 20 :scan-rate 25000}}
           (warnings-of [(cue [0 0] {:all heavy}) (cue [1 0] {:all (circle 100)})] r))
        "12.5 fps on p1 and 15 on p3, both under 20, and p2's minimum is 10; the light cue: nothing")
    (is (= {:projector :p3 :points 2000 :fps 15.0 :min-fps 20 :scan-rate 30000}
           (get (warnings-of [(cue [2 0] {:auto/right heavy})] r) [2 0]))
        "Right: p2's half (fine at its 10) and p3 (15 fps)")
    (testing "ties go to the lower index, an excluded laser's last"
      (let [r (routing (rig-state 3 :excluded #{1}))]
        (is (= :p2 (get-in (warnings-of [(cue {:all heavy :auto.laser/p1 heavy})] r) [[0 0] :projector])))
        (is (= :p1 (get-in (warnings-of [(cue {:auto.laser/p1 heavy})] r) [[0 0] :projector])))))
    (testing "a cue nothing reaches, or that rendered nothing, has none"
      (is (= {} (warnings-of [(cue {:nowhere heavy}) (cue [1 0] {})] r)))
      (is (= {} (warnings-of [(cue {:all heavy})] nil))))
    (testing "what the laser draws counts: each picture once in each half it is in"
      (let [r1 (routing (rig-state 1))]
        (let [c (circle 1300)]
          (is (= 2602 (get-in (warnings-of [(cue {:auto/left c :auto/right c})] r1) [[0 0] :points]))
              "one object in both halves: drawn in each, 2P + 2")
          (is (= 1300 (get-in (warnings-of [(cue {[:all :auto/left :auto/right] c})] r1) [[0 0] :points]))
              "with a whole entry: once"))
        (is (= 1502 (get-in (warnings-of [(cue {:auto/left (circle 750) :auto/right (circle 750)})] r1)
                            [[0 0] :points])))))))

(deftest cue-warnings-name-the-heaviest-item-test
  (let [r (routing (rig-state 2))
        frames (with-meta {:all (circle 1500) :auto/left (circle 600) :auto/right (circle 900)}
                 {:item-points [[:ring {:all 1500}] [:left-ring {:auto/left 600}] [:right-ring {:auto/right 900}]]})]
    (is (= {:id :ring :points 1500} (get-in (warnings-of [(cue frames)] r) [[0 0] :item])))
    (testing "only the items that reach that laser count"
      (let [frames (with-meta {:auto/left (circle 1300) :auto/right (circle 1300)}
                     {:item-points [[:a {:auto/left 1300}] [:b {:auto/right 1300}]]})
            warnings (warnings-of [(cue frames)] r)]
        (is (= :p1 (get-in warnings [[0 0] :projector])) "both at 19 fps; p1 has the lower index")
        (is (= {:id :a :points 1300} (get-in warnings [[0 0] :item])) "p1 draws only Left")))
    (testing "an item under two keys counts on both"
      (let [frames (with-meta {:all (circle 700) :auto/left (circle 700)}
                     {:item-points [[:a {:all 700 :auto/left 700}] [:b {:all 100}]]})]
        (is (= {:id :a :points 1400} (get-in (warnings-of [(cue frames)] r) [[0 0] :item])))))
    (testing "a union key: one laser has Left and Right on its halves"
      (let [r1 (routing (rig-state 1))
            item (fn [k] (get-in (warnings-of [(cue (with-meta {k (circle 1300)} {:item-points [[:a {k 1300}]]}))] r1)
                                 [[0 0] :item]))]
        (is (= {:id :a :points 2600} (item [:auto/left :auto/right])) "on both halves: drawn in each")
        (is (= {:id :a :points 1300} (item [:all :auto/left :auto/right])) "with a whole entry: once")))
    (testing "without the counts (the cue's editor is closed), no item"
      (is (not (contains? (get (warnings-of [(cue (with-meta frames nil))] r) [0 0]) :item))))))

(deftest cue-warnings-count-a-decimated-cue-at-its-budget-test
  (testing "a laser whose calibration chain has Decimate counts a cue at no more than Decimate's budget"
    (let [decimate (fn [& {:as params}] {:id (random-uuid) :effect-id :decimate :enabled? true
                                         :params (merge {:kpps 25 :fps 30} params)})
          state (rig-state 2)
          on (fn [chains] (routing (reduce-kv #(assoc-in %1 [:chains :projector-effects %2 :items] %3) state chains)))
          heavy (cue {:all (circle 2000)})]
      (is (= {[0 0] {:projector :p1 :points 2000 :fps 12.5 :min-fps 20 :scan-rate 25000}}
             (warnings-of [heavy] (routing state)))
          "without Decimate: 12.5 fps on both, p1 first")
      (is (= {[0 0] {:projector :p2 :points 2000 :fps 12.5 :min-fps 20 :scan-rate 25000}}
             (warnings-of [heavy] (on {:p1 [(decimate)]})))
          "p1 decimates it to its target, 833 points at 30 fps: only p2 warns")
      (is (= {} (warnings-of [heavy] (on {:p1 [(decimate)] :p2 [(decimate)]}))) "both do: no ⚠")
      (is (= {[0 0] {:projector :p1 :points 1666 :fps (/ 25000.0 1666) :min-fps 20 :scan-rate 25000 :decimate {:fps 20}}}
             (warnings-of [heavy] (on {:p1 [(decimate :fps 15)] :p2 [(decimate)]})))
          "a target under the laser's minimum: counted at its 1,666 points, still too heavy, and Decimate's fps is why")
      (is (= :p1 (get-in (warnings-of [heavy] (on {:p1 [(assoc (decimate) :enabled? false)]})) [[0 0] :projector]))
          "a disabled Decimate counts for nothing")
      (testing "a cue under the budget counts as it is"
        (let [state (assoc-in state [:projectors :p1 :fit] {:min-fps 30})
              light (cue {:auto.laser/p1 (circle 900)})]
          (is (= {:points 900 :fps (/ 25000.0 900)} (select-keys (get (warnings-of [light] (routing state)) [0 0]) [:points :fps]))
              "900 points: 27.8 fps, under its 30")
          (is (= {} (warnings-of [light] (routing (assoc-in state [:chains :projector-effects :p1 :items] [(decimate)]))))
              "Decimate takes it to 833, its 30 fps"))))))

(deftest cue-warnings-say-which-decimate-setting-to-change-test
  (testing "when a laser's Decimate is what keeps the cue's count, :decimate is what to set it to so the laser reaches its minimum"
    (let [decimate (fn [kpps fps] {:id (random-uuid) :effect-id :decimate :enabled? true :params {:kpps kpps :fps fps}})
          warning (fn [scan-rate chain n]
                    (get (warnings-of [(cue {:all (circle n)})]
                                               (routing (-> (rig-state 1)
                                                            (assoc-in [:projectors :p1 :scan-rate] scan-rate)
                                                            (assoc-in [:chains :projector-effects :p1 :items] chain))))
                         [0 0]))]
      (is (= {:projector :p1 :points 833 :fps (/ 12000.0 833) :min-fps 20 :scan-rate 12000 :decimate {:kpps 12}}
             (warning 12000 [(decimate 25 30)] 2000))
          "its 25 kpps on a 12 kpps laser: 833 points, 14 fps; its scan rate set to the laser's would give 30")
      (is (= {:fps 20} (:decimate (warning 25000 [(decimate 25 15)] 2000))) "the laser's scan rate, a target of 15 fps: its target")
      (is (= {:fps 20} (:decimate (warning 30000 [(decimate 25 15)] 2000)))
          "a scan rate under the laser's never makes it slower: only its target")
      (is (= {:kpps 12 :fps 20} (:decimate (warning 12000 [(decimate 25 15)] 2000))) "both")
      (is (= {:fps 20} (:decimate (warning 12000 [(decimate 25 30) (decimate 12 15)] 2000)))
          "of several, the one with the smallest budget, which keeps the count: 800 points at its 12 kpps and 15 fps")
      (testing "as for any cue when Decimate doesn't keep the count"
        (is (= {:projector :p1 :points 700 :fps (/ 12000.0 700) :min-fps 20 :scan-rate 12000}
               (warning 12000 [(decimate 25 30)] 700))
            "700 points, under its 833: Decimate cuts none, so the cue's own points are why")
        (is (not (contains? (warning 12000 [(assoc (decimate 25 30) :enabled? false)] 2000) :decimate)) "a disabled one")
        (is (not (contains? (warning 12000 [] 2000) :decimate)) "none")))))

(defn- decimated-warning
  [laser kpps fps zone-frames]
  (get (warnings-of [(cue zone-frames)]
                             (routing (-> (rig-state 1)
                                          (update-in [:projectors :p1] merge laser)
                                          (assoc-in [:chains :projector-effects :p1 :items]
                                                    [{:id (random-uuid) :effect-id :decimate :enabled? true
                                                      :params {:kpps kpps :fps fps}}]))))
       [0 0]))

(deftest decimate-advice-suggests-settings-that-work-test
  (testing "Decimate takes whole numbers: the scan rate to set is the laser's rounded down, the target its minimum rounded up"
    (let [on (fn [laser kpps fps] (decimated-warning laser kpps fps {:all (circle 2000)}))]
      (is (= {:kpps 27} (:decimate (on {:scan-rate 27500 :fit {:min-fps 30}} 28 30)))
          "a 27.5 kpps laser: 27. At 28, as 27.5 rounds, the laser draws 933 points at 29.5 fps, under its 30")
      (is (nil? (on {:scan-rate 27500 :fit {:min-fps 30}} 27 30)) "at 27: 900 points, 30.6 fps")
      (is (= {:fps 23} (:decimate (on {:fit {:min-fps 22.4}} 25 15)))
          "a minimum of 22.4: 23")
      (is (some? (on {:fit {:min-fps 22.4}} 25 22)) "at 22, as 22.4 rounds: 1,136 points at 22.0 fps, still under it")
      (is (nil? (on {:fit {:min-fps 22.4}} 25 23)) "at 23: 1,086 points, 23.0 fps")
      (is (= {:kpps 27 :fps 23} (:decimate (on {:scan-rate 27500 :fit {:min-fps 22.4}} 28 15))) "both")
      (is (nil? (on {:scan-rate 27500 :fit {:min-fps 22.4}} 27 23)))
      (testing "whole numbers as they are"
        (is (= {:kpps 12} (:decimate (on {:scan-rate 12000} 25 30))))
        (is (= {:fps 20} (:decimate (on {} 25 15)))))))
  (testing "seeded: whenever a laser's Decimate keeps a cue too heavy for it, the warning says what to set, and set so, it isn't too heavy"
    (let [rng (java.util.Random. 20261121)
          frames {:all (circle 3000)}
          cases (for [_ (range 500)]
                  (let [laser {:scan-rate (+ 1000 (.nextInt rng 99001)) :fit {:min-fps (+ 5.0 (* 55.0 (.nextDouble rng)))}}
                        kpps (inc (.nextInt rng 100))
                        fps (+ 5 (.nextInt rng 116))]
                    [laser kpps fps (decimated-warning laser kpps fps frames)]))
          kept (filterv (fn [[_ _ _ w]] (and w (< (:points w) 3000))) cases)
          bad (remove (fn [[laser kpps fps w]]
                        (let [{k :kpps f :fps} (:decimate w)]
                          (and (seq (:decimate w))
                               (every? integer? (vals (:decimate w)))
                               (<= 1 (or k kpps) 100) (<= 5 (or f fps) 120)
                               (nil? (decimated-warning laser (or k kpps) (or f fps) frames)))))
                      kept)]
      (is (< 50 (count kept)) "enough cases where Decimate keeps the count and the laser is too slow")
      (is (empty? bad) (pr-str (take 3 bad))))))

(defn- every-laser
  [r]
  (let [lasers (into [] (comp (filter (comp some? :index val)) (map key)) (sort-by (comp :index val) (:outputs r)))]
    (if (= 1 (count lasers)) [:auto/left :auto/right] (mapv rig/laser-ref lasers))))

(defn- stage
  [zone-frames {:keys [zones style steps] :as params} t r]
  (let [rows (into [] (mapcat #(if (= :every-laser %) (every-laser r) [%])) zones)
        ts (cond-> (assoc (dissoc params :zones :style :source) :rows rows)
             (nil? steps) (target-steps/fill style 8))
        target (target-steps/target-at ts (long t))]
    (cond-> (dissoc zone-frames :all)
      (not= targets/rest-step target) (assoc target (:all zone-frames)))))

(defn- where-drawn
  [zone-frames r n]
  (into {}
        (keep (fn [k]
                (when-let [plan (compose/cue-plan zone-frames r (pid k) false)]
                  (let [in (filterv #(seq (get plan %)) [:L :whole :R])]
                    (is (every? #(= 1 (count (get plan %))) in) (str "laser " k " draws it once in each region"))
                    (is (#{[:L] [:whole] [:R] [:L :R]} in) (str "laser " k ": whole, or its halves"))
                    [(pid k) (if (= [:L :R] in) :both (first in))]))))
        (range 1 (inc n))))

(deftest example-a-alternate-on-one-laser-test
  (testing "the All picture alternating Left ⇄ Right on one laser draws in its left half, then its right"
    (let [r (routing (rig-state 1))
          alternate {:style :alternate :zones [:auto/left :auto/right]}]
      (is (= {:auto/left A} (stage {:all A} alternate 0.0 r)))
      (is (= [(fit A L1) 1] (draws [(cue (stage {:all A} alternate 0.0 r))] r :p1)) "beat 0: :L")
      (is (= [(fit A R1) 1] (draws [(cue (stage {:all A} alternate 1.0 r))] r :p1)) "beat 1: :R")
      (is (= [(fit A L1) 1] (draws [(cue (stage {:all A} alternate 2.0 r))] r :p1)) "beat 2: :L again"))))

(def ^:private fold-alternate
  {1 {:left-right [{:p1 :L} {:p1 :R}] :odd-even [{:p1 :L} {:p1 :R}]}
   2 {:left-right [{:p1 :whole} {:p2 :whole}] :odd-even [{:p1 :whole} {:p2 :whole}]}
   3 {:left-right [{:p1 :whole :p2 :L} {:p2 :R :p3 :whole}] :odd-even [{:p1 :whole :p3 :whole} {:p2 :whole}]}
   4 {:left-right [{:p1 :whole :p2 :whole} {:p3 :whole :p4 :whole}]
      :odd-even [{:p1 :whole :p3 :whole} {:p2 :whole :p4 :whole}]}
   5 {:left-right [{:p1 :whole :p2 :whole :p3 :L} {:p3 :R :p4 :whole :p5 :whole}]
      :odd-even [{:p1 :whole :p3 :whole :p5 :whole} {:p2 :whole :p4 :whole}]}})

(def ^:private fold-lanes
  {:left-right [:auto/left :auto/right :crowd :graphics]
   :odd-even [:auto/odd :auto/even :crowd :graphics]})

(deftest fold-tables-test
  (doseq [[n by-lane] fold-alternate
          [lane [even odd]] by-lane]
    (let [r (routing (rig-state n))
          abcd (fold-lanes lane)]
      (testing (str n " lasers, " lane)
        (testing "Alternate over four places: the 1st and 3rd on even steps, the 2nd and 4th on odd ones; Crowd and Graphics have no laser"
          (is (= even (where-drawn (stage {:all A} {:style :alternate :zones abcd} 0.0 r) r n)))
          (is (= odd (where-drawn (stage {:all A} {:style :alternate :zones abcd} 1.0 r) r n))))
        (testing "Chase over four places: each in turn; Crowd and Graphics reach no laser, so steps 2 and 3 are dark"
          (is (= [even odd {} {}]
                 (mapv #(where-drawn (stage {:all A} {:style :chase :zones abcd} % r) r n) [0.0 1.0 2.0 3.0])))))))
  (testing "Chase across Every laser"
    (doseq [n [1 2 3 4 5]]
      (let [r (routing (rig-state n))
            steps (mapv #(where-drawn (stage {:all A} {:style :chase :zones [:every-laser]} (double %) r) r n) (range n))]
        (is (= (if (= 1 n) [{:p1 :L}] (mapv (fn [k] {(pid (inc k)) :whole}) (range n))) (if (= 1 n) [(first steps)] steps))
            (str n " lasers"))
        (when (= 1 n)
          (is (= {:p1 :R} (where-drawn (stage {:all A} {:style :chase :zones [:every-laser]} 1.0 r) r 1)) "one laser: its halves")))))
  (testing "the middle on :both is in Left and Right whole, so it draws on every step, never split"
    (let [r (routing (rig-state 3 :middle :both))
          abcd (fold-lanes :left-right)]
      (is (= {:p1 :whole :p2 :whole} (where-drawn (stage {:all A} {:style :alternate :zones abcd} 0.0 r) r 3)))
      (is (= {:p2 :whole :p3 :whole} (where-drawn (stage {:all A} {:style :alternate :zones abcd} 1.0 r) r 3)))))
  (testing "two rows a step: Left and Right light both lasers, each draws the picture once; Right and Crowd, only Right"
    (let [r (routing (rig-state 2))
          [a b c :as abcd] (fold-lanes :left-right)
          two-wide {:zones abcd :steps [[a b] [b c]]}]
      (is (= {:p1 :whole :p2 :whole} (where-drawn (stage {:all A} two-wide 0.0 r) r 2)))
      (is (= {:p2 :whole} (where-drawn (stage {:all A} two-wide 1.0 r) r 2)) "Crowd has no laser"))))

(deftest copy-is-drawn-once-per-laser-test
  (testing "three lasers, the middle split; X in Left and the All picture P, Alternate over Left, Right, Crowd, Graphics"
    (let [r (routing (rig-state 3))
          X (circle 33) P (circle 33)
          frames (stage {:auto/left X :all P} {:style :alternate :zones (fold-lanes :left-right)} 0.0 r)]
      (is (= {:auto/left X [:crowd :auto/left] P} frames) "the copy is one frame under Left and Crowd")
      (is (= 68 (compose/plan-points (compose/cue-plan frames r :p1 false))) "p1 draws X and P: 68 points, not 103")
      (is (= [(join X P) 0] (draws [(cue frames)] r :p1)))
      (is (= {:L [X P] :whole [] :R []} (compose/cue-plan frames r :p2 false)) "p2: X and P in its left half")
      (is (nil? (compose/cue-plan frames r :p3 false)) "p3 is Right: neither"))))

(deftest fan-out-is-contributions-for-every-laser-test
  (let [check-all (fn [r zf]
                    (let [fanned (compose/fan-out zf r)]
                      (doseq [p (keys (:outputs r))]
                        (is (= (compose/contributions zf r p) (get fanned p [])) (str p " " (keys zf))))
                      (is (every? #(contains? (:outputs r) %) (keys fanned)))))]
    (testing "E2, E3, shared-rig, empty cue, and 200-laser stress rig"
      (let [e2-r (routing (rigs/rig-state 3 :middle :split :groups {2 [:g1] 3 [:g1 :g2]}))
            e2-zf {:all A :g1 B [:g1 :g2] A :auto/left B :ghost A :g2 []}
            e3-r (routing (rigs/rig-state 3 :middle :split :disabled #{2} :excluded #{3} :groups {3 [:g1 :g2]}))
            shared-r (rigs/routing-on (rigs/shared-rig))
            stress-r (rigs/routing-on (rigs/stress-rig 200))
            stress-zf (into {} (map (fn [k] [(rigs/stress-group k) A])) (range 1 201))]
        (check-all e2-r e2-zf)
        (check-all e3-r e2-zf)
        (check-all e2-r {})
        (check-all e2-r {:g2 [] :all []})
        (check-all shared-r {:front A :mid B [:back :front] A :all B :nobody A})
        (check-all stress-r stress-zf)))
    (testing "hand-built routing with duplicate entries for one laser in one ref"
      (let [hand {:refs {:g1 [[:p1 :L :left] [:p1 :R :right]]}
                  :outputs {:p1 {:regions {:L [-0.5 0.0 0.5] :R [0.5 0.0 0.5]}}}}]
        (check-all hand {:g1 A})))
    (testing "seeded walk of random rigs and zone-frames"
      (doseq [seed (walk/seeds "COMPOSE_FUZZ" [20261218])]
        (let [rng (java.util.Random. (long seed))
              pool [A B []]]
          (dotimes [_ 80]
            (let [state (random-state rng)
                  r (routing state)
                  refs (into [:all :graphics :crowd :nowhere]
                             (concat rig/auto-refs (map rig/laser-ref (keys (:projectors state)))))
                  zf (:zone-frames (random-cue rng refs pool [0 0]))]
              (check-all r zf))))))))


(defn- memo-render
  [cue-chains prev]
  (let [memo (when prev (frame-service/preset-memo (:frames prev)))
        ctx {:effective-beats 0.0 :accumulated-beats 0.0 :time-ms 0.0 :bpm 120.0}]
    {:cues (mapv (fn [[cell chain]]
                   (cue cell (frame-service/generate-frames-by-zone chain ctx (cond-> {:cell cell} memo (assoc :preset-memo memo)))))
                 cue-chains)
     :frames (some-> memo frame-service/preset-frames)}))

(deftest equal-items-left-and-right-split-the-same-with-the-memo-test
  (let [r (routing (rig-state 3 :middle :both))
        item (fn [id side] {:id id :type :preset :preset-id :circle :enabled? true :effects [] :params {:radius 0.4} :target side})
        u1 #uuid "00000000-0000-0000-0000-0000000000c1"
        u2 #uuid "00000000-0000-0000-0000-0000000000c2"]
    (doseq [[what chains] [["two equal items in one cue" [[[0 0] {:items [(item u1 :auto/left) (item u2 :auto/right)]}]]]
                           ["one item id in two cells" [[[0 0] {:items [(item u1 :auto/left)]}]
                                                        [[1 0] {:items [(item u1 :auto/right)]}]]]]]
      (testing what
        (let [off (:cues (memo-render chains nil))
              ticks (reductions (fn [prev _] (memo-render chains prev)) (memo-render chains {:frames nil}) (range 3))]
          (is (true? (compose/split-sides? off r :p2)) "memo off: two pictures, one each side")
          (doseq [{:keys [cues]} ticks]
            (is (= (compose/split-sides? off r :p2) (compose/split-sides? cues r :p2)))
            (is (= (mapv :cell off) (mapv :cell cues)))
            (doseq [p [:p1 :p2 :p3]]
              (is (= (draws off r p) (draws cues r p)) (str p)))
            (is (= (warnings-of off r) (warnings-of cues r)))))))))

(defn- compose-packed-result [r]
  (some-> r (update :frame #(when % (points/frame-bits %)))))

(deftest fit-region-of-a-frame-is-a-frame-test
  (let [v [[1.0 1.0 0.1 0.2 0.3] [-1.0 -0.0 0.0 0.0 0.0] [##NaN 0.0 1.0 1.0 1.0]]
        f (frame/take (frame/from-vectors (conj v [0.9 0.9 1.0 1.0 1.0])) 3)
        out (compose/fit-region f [-0.25 0.0 0.75])]
    (is (frame/frame? out))
    (is (= (points/frame-bits (mapv (fn [[x y r g b]] [(+ -0.25 (* 0.75 x)) (+ 0.0 (* 0.75 y)) r g b]) v))
           (points/frame-bits out)))
    (is (= 3 (frame/n out)))))

(defn- compose-cases
  [seed]
  (let [rng (java.util.Random. (long seed))]
    (vec (repeatedly 600
                     #(let [state (random-state rng)
                            r (routing state)
                            refs (into [:all :graphics :crowd :nowhere] (concat rig/auto-refs (map rig/laser-ref (keys (:projectors state)))))
                            pool (conj (vec (repeatedly 4 (fn [] (frame/from-vectors (random-frame rng))))) [])
                            cues (mapv (fn [i] (random-cue rng refs pool [i 0])) (range (inc (.nextInt rng 3))))]
                        {:r r :cues cues})))))

(defn- compose-digest
  [cues r]
  (vec (for [p (keys (:outputs r))]
         [(compose-packed-result (compose/projector-frame cues r p))
          (compose-packed-result (frame-service/laser-frame cues r p))
          (compose/cue-warnings cues (compose/cue-pictures cues r) r)])))

(defn- compose-summary
  [seed]
  (let [digests (mapv (fn [c] (compose-digest (:cues c) (:r c))) (compose-cases seed))]
    [(count digests) (hash digests)]))

(def ^:private compose-golden-file "test/laser_show/routing/compose_golden.edn")

(defn record-compose-golden!
  "Write compose_golden.edn: the default seed's frame, laser frame and
   warnings of each laser of each case, hashed."
  []
  (with-open [w (io/writer compose-golden-file)]
    (binding [*out* w]
      (println ";; {:arch :seeds {seed [cases hash]}} of composed pictures (laser-show.routing.compose-test).")
      (pprint/pprint {:arch (System/getProperty "os.arch") :seeds {20261221 (compose-summary 20261221)}}))))

(deftest pictures-compose-as-recorded-test
  (let [{:keys [arch seeds]} (edn/read-string (slurp (io/resource "laser_show/routing/compose_golden.edn")))]
    (if (= arch (System/getProperty "os.arch"))
      (doseq [[seed recorded] seeds]
        (is (= recorded (compose-summary seed)) (str "seed " seed " composes otherwise than recorded")))
      (println (str "compose: recorded on " arch ", not checked on " (System/getProperty "os.arch")
                    ": Math's sin and cos may differ in the last bit between CPUs")))))

(defn- fitted-as-expected
  [f [cx cy s]]
  (mapv (fn [[x y r g b]] [(+ (double cx) (* (double s) (double x))) (+ (double cy) (* (double s) (double y))) r g b])
        (frame/->vectors f)))

(defn- expected-pieces
  [{:keys [L whole R]} fits]
  (if (and (empty? L) (empty? R))
    (mapv frame/->vectors whole)
    (let [half (fn [k fs] (when-let [fit (get fits k)] (mapv #(fitted-as-expected % fit) fs)))]
      (into (or (half :L L) []) cat [(mapv frame/->vectors whole) (half :R R)]))))

(defn- expected-join
  [pieces]
  (reduce (fn [out piece]
            (if (empty? out)
              piece
              (let [[px py] (peek out) [nx ny] (first piece)]
                (into (conj out [px py 0.0 0.0 0.0] [nx ny 0.0 0.0 0.0]) piece))))
          []
          (filterv seq pieces)))

(deftest pictures-compose-into-frames-test
  (doseq [seed (walk/seeds "COMPOSE_FUZZ" [20261221])
          {:keys [r cues]} (compose-cases seed)
          p (keys (:outputs r))
          :let [out (compose/projector-frame cues r p)
                fits (get-in r [:outputs p :regions])
                split? (compose/split-sides? cues r p)
                plans (keep #(compose/cue-plan (:zone-frames %) r p split?) cues)
                expected (expected-join (into [] (mapcat #(expected-pieces % fits)) plans))
                points (frame/->vectors (:frame out))
                why (pr-str {:seed seed :laser p})]
          :when out]
    (is (= (pos? (count points)) (frame/frame? (:frame out))) (str "a Frame, or [] for no point: " why))
    (is (= (count expected) (frame/n (:frame out))) (str "every piece's points and 2 per join: " why))
    (is (= (points/frame-bits expected) (points/frame-bits points))
        (str "the cues' pieces in order, each half fitted, a dark lead-in at each join: " why))
    (is (every? (fn [[x y]] (and (<= -1.0 x 1.0) (<= -1.0 y 1.0))) points) (str "every point inside: " why))
    (is (= (count (filter (fn [k] (some #(seq (get % k)) plans)) [:L :R])) (:regions out))
        (str "the halves drawn: " why))))
