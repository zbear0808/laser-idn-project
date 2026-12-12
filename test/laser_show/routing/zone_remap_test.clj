(ns laser-show.routing.zone-remap-test
  "The zone stage (zones plan Z5, 07 §4.1, §8.2-§8.4, §8.9): steps, lanes,
   the styles' tables, moving, copying (one union key), hiding, gating,
   trading, the join's order, and the invariants on generated frames; and a
   step grid's steps (zones plan Z6, 08 §4, §8)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.frames :as frames]
            [laser-show.animation.pulses :as pulses]
            [laser-show.routing.zone-remap :as zone-remap]
            [laser-show.test-support.walk :as walk]))

(defn- pic
  [n x]
  (mapv (fn [i] [(double x) (/ (double i) 100.0) 1.0 0.5 0.0]) (range n)))

(def ^:private P (pic 33 0.1))
(def ^:private X (pic 33 0.2))
(def ^:private Y (pic 10 0.3))
(def ^:private Z (pic 21 0.4))

(def ^:private abcd [:auto/left :auto/right :group/c :group/d])

(defn- ctx
  ([t] (ctx t nil))
  ([t pulse-view]
   {:beats {:cue t :global t} :pulses pulse-view :known? (constantly true) :lasers [:p1 :p2 :p3]}))

(defn- run [frames params t]
  (:frames (zone-remap/run-pattern frames params (ctx t))))

(deftest step-index-test
  (is (= [0 0 1 1 2] (mapv #(zone-remap/step-index 0.0 1.0 %) [0.0 0.99 1.0 1.5 2.0])) "the floor")
  (is (= 3 (zone-remap/step-index 0.0 1.0 2.9999999999)) "a Step's 2.9999999999 is on 3")
  (is (= 2 (zone-remap/step-index 0.0 1.0 2.999)) "but 2.999 isn't")
  (is (= [0 -1 -2 -3] (mapv #(zone-remap/step-index 0.0 -1.0 %) [0.0 0.5 1.5 2.5])) "a backwards rate: negative steps")
  (is (= [0 0 1 1] (mapv #(zone-remap/step-index 0.0 0.5 %) [0.0 1.0 2.0 3.0])) "rate 0.5: a step every 2 beats")
  (is (= [0 1 2 3] (mapv #(zone-remap/step-index 0.0 2.0 %) [0.0 0.5 1.0 1.5])) "rate 2: every half beat")
  (is (= 4 (zone-remap/step-index 3.5 1.0 0.5)) "the offset is steps at t = 0")
  (is (= 7 (zone-remap/step-index 0.0 1.0 7)) "presses: a count steps one a press"))

(deftest ring-index-loop-and-bounce-test
  (is (= [0 1 2 0 1 2] (mapv #(zone-remap/ring-index % 3 :loop) (range 6))))
  (is (= [0 1 2 1 0 1] (mapv #(zone-remap/ring-index % 3 :bounce) (range 6))))
  (is (= [2 1 0 2] (mapv #(zone-remap/ring-index % 3 :loop) [-1 -2 -3 -4])) "backwards")
  (is (= [1 2 1 0] (mapv #(zone-remap/ring-index % 3 :bounce) [-1 -2 -3 -4])) "backwards, there and back")
  (is (= [0 1 0 1] (mapv #(zone-remap/ring-index % 2 :bounce) (range 4))) "two places bounce as they loop")
  (is (= [0 0 0] (mapv #(zone-remap/ring-index % 1 :loop) [0 5 -3])) "one place: always it")
  (is (= 0 (zone-remap/ring-index 4 0 :loop)) "none: 0"))

(deftest scatter-sequence-test
  (is (= [:group/c :auto/left :group/c :auto/right :group/d :group/c]
         (mapv #(nth abcd (zone-remap/scatter-index % 4 0)) (range 6)))
      "07 §8.2: C A C B D C for four zones")
  (testing "Phase 4a's Step :scatter, at step + seed"
    (doseq [n [3 4 5 9 16] seed [0 3 7] k (range 50)]
      (is (= (pulses/step-index :scatter n (+ k seed)) (zone-remap/scatter-index k n seed)))))
  (is (= [1 0 1 0] (mapv #(zone-remap/scatter-index % 2 1) (range 4))) "two: (step + seed) mod 2")
  (is (= [0 0] [(zone-remap/scatter-index 5 1 3) (zone-remap/scatter-index -5 0 0)]) "one place, or none"))

(deftest scatter-never-repeats-test
  (doseq [n (range 2 17) seed (range 10)]
    (let [forwards (mapv #(zone-remap/scatter-index % n seed) (range 10001))
          backwards (mapv #(zone-remap/scatter-index (- %) n seed) (range 10001))]
      (is (not-any? (fn [[a b]] (= a b)) (partition 2 1 forwards)) (str n " places, seed " seed))
      (is (not-any? (fn [[a b]] (= a b)) (partition 2 1 backwards)) (str n " places, seed " seed ", backwards")))))

(deftest scatter-runs-backwards-test
  (doseq [n (range 2 17) k (range -500 0)]
    (is (< -1 (zone-remap/scatter-index k n 0) n) (str n " places, step " k)))
  (is (= [1 0 1 0] (mapv #(zone-remap/scatter-index % 2 0) [-1 -2 -3 -4])) "two places backwards: never negative"))

(deftest lane-expands-every-laser-and-drops-unknown-test
  (let [known? #{:auto/left :auto/right :graphics :auto.laser/p1 :auto.laser/p2 :auto.laser/p3}]
    (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3] (zone-remap/lane [:lane/lasers] known? [:p1 :p2 :p3]))
        "Every laser, left to right")
    (is (= [:auto/left :auto/right] (zone-remap/lane [:lane/lasers] known? [:p1])) "one laser: its halves")
    (is (= [] (zone-remap/lane [:lane/lasers] known? [])) "no laser: no place")
    (is (= [:auto/left :graphics :auto/right] (zone-remap/lane [:auto/left :front :graphics :auto/left :auto/right :graphics] known? [:p1 :p2]))
        "unknown refs (Front) and repeats go, the order stays")
    (is (= [:auto.laser/p1 :auto.laser/p2 :graphics] (zone-remap/lane [:lane/lasers :graphics :auto.laser/p2] known? [:p1 :p2])))
    (is (= [:auto/left :auto/right] (zone-remap/lane [:auto/left nil "x" :auto/right] nil [])) "with no known?, every ref; nothing that isn't one")))

(deftest styles-table-test
  (let [lit (fn [style params k] (set (zone-remap/lit-set style params abcd k)))
        z #(set (map (fn [c] (abcd (- (int c) (int \a)))) %))]
    (is (= (mapv z ["ac" "bd" "ac" "bd" "ac" "bd"]) (mapv #(lit :alternate {} %) (range 6))) "Alternate")
    (is (= (mapv z ["a" "b" "c" "d" "a" "b"]) (mapv #(lit :chase {} %) (range 6))) "Chase")
    (is (= (mapv z ["ab" "bc" "cd" "da" "ab" "bc"]) (mapv #(lit :chase {:width 2} %) (range 6))) "Chase, width 2")
    (is (= (mapv z ["a" "b" "c" "d" "c" "b"]) (mapv #(lit :ping-pong {} %) (range 6))) "Ping-pong")
    (is (= (mapv z ["a" "b" "c" "d" "c" "b"]) (mapv #(lit :chase {:path :bounce} %) (range 6))) "Chase with :bounce")
    (is (= (mapv z ["c" "a" "c" "b" "d" "c"]) (mapv #(lit :random {} %) (range 6))) "Random, seed 0")
    (is (= (mapv #(lit :random {} (+ % 3)) (range 6)) (mapv #(lit :random {:seed 3} %) (range 6))) "a seed starts it that many steps on")
    (is (= [:auto/left :auto/right :group/c :group/d :auto/left :auto/right]
           (mapv #(get (zone-remap/permutation :shift abcd %) :auto/left :auto/left) (range 6)))
        "Shift: where A's content is")
    (is (= [{} {:auto/left :auto/right :auto/right :auto/left} {} {:auto/left :auto/right :auto/right :auto/left} {} {:auto/left :auto/right :auto/right :auto/left}]
           (mapv #(zone-remap/permutation :swap abcd %) (range 6)))
        "Swap: A ⇄ B on odd steps, as drawn on even ones")
    (testing "a bouncing window stays inside the lane"
      (is (= (mapv z ["ab" "bc" "cd" "bc" "ab" "bc"]) (mapv #(lit :chase {:width 2 :path :bounce} %) (range 6)))))
    (testing "widths past the lane light all of it; Alternate on one place lights it on even steps only; none, nothing"
      (is (= (z "abcd") (lit :chase {:width 8} 3)))
      (is (= [#{:auto/left} #{}] (mapv #(set (zone-remap/lit-set :alternate {} [:auto/left] %)) [0 1])))
      (is (= [#{:auto/left} #{:auto/left}] (mapv #(set (zone-remap/lit-set :random {} [:auto/left] %)) [0 1])))
      (is (= #{} (set (zone-remap/lit-set :chase {} [] 2)))))))

(deftest move-takes-the-picture-from-all-test
  (testing "spec §6.2 a's frames: Alternate over A, B moves the All picture"
    (is (= {:auto/left P} (run {:all P} {:style :alternate :zones [:auto/left :auto/right]} 0.0)))
    (is (= {:auto/right P} (run {:all P} {:style :alternate :zones [:auto/left :auto/right]} 1.0)))
    (is (identical? P (:auto/right (run {:all P} {:style :alternate :zones [:auto/left :auto/right]} 1.0))) "the same picture, moved"))
  (testing "a Chase over three zones: one at a time, All left empty"
    (is (= [{:auto/left P} {:auto/right P} {:group/c P} {:auto/left P}]
           (mapv #(run {:all P} {:style :chase :zones [:auto/left :auto/right :group/c]} %) [0.0 1.0 2.0 3.0]))))
  (testing "a key that holds All with another place keeps that place"
    (is (= {[:graphics :auto/left] P} (run {[:all :graphics] P} {:style :chase :zones [:auto/left :auto/right] :source :picture} 0.0)))))

(deftest copy-is-one-union-key-test
  (testing "07 §8.4: Alternate over A-D lights A and C on even steps: one frame under [A C]"
    (let [out (run {:auto/left X :all P} {:style :alternate :zones abcd :source :picture} 0.0)]
      (is (= {:auto/left X [:auto/left :group/c] P} out))
      (is (identical? P (get out [:auto/left :group/c])) "one object, never several keys")
      (is (= 1 (count (filter #(identical? P %) (vals out))))))
    (is (= {:auto/left X [:auto/right :group/d] P} (run {:auto/left X :all P} {:style :alternate :zones abcd :source :picture} 1.0))))
  (testing "a two-wide Chase: one union key, in normal form"
    (is (= {[:auto/left :group/d] P} (run {:all P} {:style :chase :zones abcd :width 2} 3.0)))))

(deftest move-into-an-occupied-zone-joins-test
  (let [out (run {:auto/left X :all P} {:style :chase :zones abcd} 0.0)]
    (is (= {:auto/left (frames/concatenate-frames [P X])} out) "the picture joins Left's, All's first (key order: a ref with no namespace first)")
    (is (= (+ 33 2 33) (count (:auto/left out))) "a join adds its blanking jump only")))

(deftest empty-step-hides-the-picture-test
  (let [one {:style :alternate :zones [:auto/left] :source :picture}]
    (is (= {:auto/left P} (run {:all P} one 0.0)) "Alternate on one place: lit on even steps")
    (is (= {} (run {:all P} one 1.0)) "on odd steps nothing is: the moved picture is hidden")
    (is (= {:graphics Y} (run {:all P :graphics Y} one 1.0)) "what the pattern doesn't move stays")
    (is (= {} (run {:auto/left X} (assoc one :source :zones) 1.0)) "a gate hides the zone's own content the same way"))
  (testing "a one-place Chase sends the picture there on every step"
    (is (= [{:auto/left P} {:auto/left P}] (mapv #(run {:all P} {:style :chase :zones [:auto/left]} %) [0.0 1.0]))))
  (testing "an empty lane is the identity"
    (let [frames {:all P :graphics Y}]
      (is (identical? frames (run frames {:style :chase :zones []} 1.0)))
      (is (identical? frames (:frames (zone-remap/run-pattern frames {:style :chase :zones [:front]} (assoc (ctx 1.0) :known? #{:graphics}))))
          "unknown places go first"))))

(deftest gate-keeps-lit-content-test
  (let [frames {:auto/left X :auto/right Y :group/c Z}
        params {:style :chase :zones [:auto/left :auto/right :group/c] :source :zones}]
    (is (= [{:auto/left X} {:auto/right Y} {:group/c Z}] (mapv #(run frames params %) [0.0 1.0 2.0]))
        "the zones' own content takes turns")
    (is (= {:auto/left X :group/c Z} (run frames (assoc params :style :alternate) 0.0)))
    (is (identical? Y (:auto/right (run frames params 1.0))) "what stays is the same picture")))

(deftest gate-narrows-a-union-key-test
  (is (= {:auto/left X} (run {[:auto/left :auto/right] X} {:style :alternate :zones [:auto/left :auto/right] :source :zones} 0.0)))
  (is (= {:auto/right X} (run {[:auto/left :auto/right] X} {:style :alternate :zones [:auto/left :auto/right] :source :zones} 1.0)))
  (is (= {[:graphics :auto/right] X} (run {[:graphics :auto/left :auto/right] X} {:style :alternate :zones [:auto/left :auto/right] :source :zones} 1.0))
      "a place outside the lane stays in the key"))

(deftest auto-source-test
  (testing "Automatic: the All picture when the cue draws into All"
    (is (= {:auto/right P :auto/left X} (run {:all P :auto/left X} {:style :alternate :zones [:auto/left :auto/right]} 1.0))))
  (testing "else what's in the zones"
    (is (= {:auto/right Y} (run {:auto/left X :auto/right Y} {:style :alternate :zones [:auto/left :auto/right]} 1.0))))
  (testing ":from names the picture: a zone's moves along"
    (is (= {:group/c X :auto/right Y} (run {:auto/left X :auto/right Y} {:style :chase :zones [:auto/right :group/c] :from :auto/left} 1.0)))))

(deftest from-any-moves-everything-test
  (let [out (run {:auto/left X :graphics Y :all P} {:style :chase :zones [:group/c :group/d] :from :any} 1.0)]
    (is (= [:group/d] (keys out)) "every key becomes the lit places")
    (is (= (frames/concatenate-frames [P Y X]) (:group/d out)) "joined in key order: All, then Graphics, then Left")))

(deftest shift-and-swap-test
  (let [frames {:auto/left Z :auto/right Y :group/c X}
        shift {:style :shift :zones [:auto/left :auto/right :group/c]}]
    (is (= [{:auto/left Z :auto/right Y :group/c X}
            {:auto/right Z :group/c Y :auto/left X}
            {:group/c Z :auto/left Y :auto/right X}]
           (mapv #(run frames shift %) [0.0 1.0 2.0]))
        "probe v21: 21/10/49 points turn")
    (is (identical? frames (run frames shift 3.0)) "a whole turn is the same map")
    (is (= (run frames shift 1.0) (run frames shift 4.0)) "a shift by k and by k + n are equal")
    (is (identical? frames (run frames shift 0.0)) "a shift by 0 is the same map"))
  (let [frames {:auto/left X :auto/right Y :group/c Z}
        swap {:style :swap :zones [:auto/left :auto/right]}]
    (is (= {:auto/left Y :auto/right X :group/c Z} (run frames swap 1.0)))
    (is (identical? frames (run frames swap 2.0)) "even steps: the same map")
    (is (= frames (run (run frames swap 1.0) swap 1.0)) "a swap is its own inverse")
    (is (= {:auto/right X} (run {:auto/left X} swap 1.0)) "with one side empty it moves the other across")))

(deftest keys-outside-the-lane-stay-test
  (let [frames {:graphics Y :auto/center Z :all P}
        out (run frames {:style :alternate :zones [:auto/left :auto/right]} 1.0)]
    (is (identical? Y (:graphics out)))
    (is (identical? Z (:auto/center out)))
    (is (= {:graphics Y :auto/center Z :auto/right P} out)))
  (is (identical? Y (:graphics (run {:graphics Y :auto/left X :auto/right Z} {:style :shift :zones [:auto/left :auto/right]} 1.0)))))

(deftest join-order-is-key-order-test
  (testing "frames that land on one key join in the order of their old keys, whatever the map's order"
    (let [params {:style :alternate :zones [:auto/left :auto/right] :source :zones}
          a (run (array-map [:auto/left :auto/right] Y :auto/left X) params 0.0)
          b (run (array-map :auto/left X [:auto/left :auto/right] Y) params 0.0)]
      (is (= {:auto/left (frames/concatenate-frames [X Y])} a) "A before [A B]")
      (is (= a b))))
  (testing "single refs by namespace (none first) and name, then unions"
    (is (= (frames/concatenate-frames [Y X Z P])
           (:group/c (run {:graphics Y :auto/right Z :auto/left X [:graphics :auto/left] P} {:style :chase :zones [:group/c] :from :any} 0.0))))))

(deftest join-never-holds-a-frame-twice-test
  (let [out (run {:auto/left X :auto/right X :group/c Y} {:style :chase :zones [:group/d] :from :any} 0.0)]
    (is (= {:group/d (frames/concatenate-frames [X Y])} out) "one object under two keys joins once")
    (is (= (+ 33 2 10) (count (:group/d out)))))
  (is (identical? X (:group/c (run {:auto/left X :auto/right X} {:style :chase :zones [:group/c] :from :any} 0.0)))
      "two keys of one object land as that object"))

(deftest no-pattern-is-the-same-map-test
  (let [frames {:all P :auto/left X}]
    (is (identical? frames (:frames (zone-remap/run-pattern frames {:style :shift :zones [:group/q :group/r]} (ctx 1.0))))
        "a pattern that touches no key")
    (let [none {}]
      (is (identical? none (:frames (zone-remap/run-pattern none {:style :chase :zones abcd} (ctx 1.0)))) "nothing drawn"))))

(deftest off-and-pads-only-change-followers-test
  (let [frames {:all P}
        follower {:style :alternate :zones [:auto/left :auto/right]}
        own {:style :alternate :zones [:auto/left :auto/right] :follow-pads? false}
        at (fn [params live t] (:frames (zone-remap/run-pattern frames params (assoc (ctx t) :live-style live))))]
    (is (identical? frames (at follower :off 1.0)) "Off: a follower doesn't move")
    (is (= {:auto/right P} (at own :off 1.0)) "one that doesn't follow plays its own")
    (is (= {:auto/right P} (at follower nil 1.0)) "As set (nil): its own style")
    (is (= {:auto/right P} (at follower :chase 1.0)) "Chase over its own zones")
    (is (identical? frames (at follower :swap 1.0)) "Swap trades what's in A and B: nothing, so All stays")
    (is (= :off (zone-remap/effective-style follower :off)))
    (is (= :alternate (zone-remap/effective-style own :chase)))
    (is (= :chase (zone-remap/effective-style follower :chase)))))

(deftest item-points-follow-the-keys-test
  (let [{:keys [frames step f]} (zone-remap/run-pattern {:all P :auto/left X} {:style :chase :zones [:auto/left :auto/right] :source :picture} (ctx 1.0))
        item-points [[:i1 {:all 33}] [:i2 {:auto/left 33}] [:i3 {:graphics 9}]]]
    (is (= {:auto/left X :auto/right P} frames))
    (is (= 1 step) "the pattern's step")
    (is (= [[:i1 {:auto/right 33}] [:i2 {:auto/left 33}] [:i3 {:graphics 9}]]
           (zone-remap/rekey-item-points item-points f)))
    (is (nil? (zone-remap/rekey-item-points nil f)))))

(def ^:private abc [:auto/left :auto/right :group/c])

(defn- grid
  [steps & {:as more}]
  (merge {:style :steps :zones abc :steps steps :rate 1.0 :clock :global} more))

(defn- press
  [n beats]
  {:count n :beats beats :ms (* 500.0 beats) :held? false :since-release beats :recent [beats]})

(deftest steps-light-their-zones-test
  (let [g (grid [[:auto/left] [:auto/right] [:auto/left :group/c] [:group/c]])]
    (is (= [{:auto/left P} {:auto/right P} {[:auto/left :group/c] P} {:group/c P}]
           (mapv #(run {:all P} g %) [0.0 1.0 2.0 3.0]))
        "each step moves the All picture to that step's own zones")
    (is (identical? P (:auto/right (run {:all P} g 1.0))) "the same picture, moved")
    (is (= [#{:auto/left} #{:auto/right} #{:auto/left :group/c} #{:group/c}] (mapv #(set (zone-remap/lit-set :steps g abc %)) (range 4)))
        "lit-set: step k's refs")
    (is (= {:graphics Y :auto/right P} (run {:all P :graphics Y} g 1.0)) "what the grid doesn't move stays"))
  (testing "a step lights only rows: a ref that isn't one, or that the rig no longer knows, stays dark"
    (is (= {:auto/left P} (run {:all P} (grid [[:auto/left :group/d]]) 0.0)) "D isn't a row")
    (is (= {:auto/left P} (:frames (zone-remap/run-pattern {:all P} (grid [[:auto/left :graphics]] :zones [:auto/left :graphics])
                                                 (assoc (ctx 0.0) :known? #{:auto/left}))))
        "Graphics is gone"))
  (testing "a row can be any ref: a group, a laser"
    (is (= {[:graphics :auto.laser/p2] P}
           (run {:all P} (grid [[:auto.laser/p2 :graphics]] :zones [:auto.laser/p2 :graphics]) 0.0)))))

(deftest steps-wrap-at-their-length-test
  (let [g (grid [[:auto/left] [:auto/right] [:group/c]])
        lit #(set (zone-remap/lit-set :steps g abc %))]
    (is (= (mapv lit (range 3)) (mapv lit (range 3 6)) (mapv lit (range 30 33))) "step k lights steps[k mod 3]")
    (is (= [#{:group/c} #{:auto/right} #{:auto/left}] (mapv lit [-1 -2 -3])) "backwards: k mod L, never negative")
    (is (= {:auto/left P} (run {:all P} g 3.0)) "the beat after the last step: the first again")
    (is (= {:group/c P} (run {:all P} (assoc g :rate -1.0) 1.0)) "a backwards rate: step −1 is the last step")
    (testing "one step lights on every step; 64 go round at 64"
      (is (= [{:auto/right P} {:auto/right P}] (mapv #(run {:all P} (grid [[:auto/right]]) %) [0.0 5.0])))
      (let [sixty-four (grid (vec (for [i (range 64)] (if (= 63 i) [:group/c] [:auto/left]))))]
        (is (= [{:group/c P} {:auto/left P}] (mapv #(run {:all P} sixty-four %) [63.0 64.0])))))
    (testing "at 2 steps a beat (Z6-Q1 A) 8 steps are a bar of eighths"
      (let [eighths (grid (vec (take 8 (cycle [[:auto/left] [:auto/right]]))) :rate 2.0)]
        (is (= [{:auto/left P} {:auto/right P} {:auto/left P} {:auto/left P}] (mapv #(run {:all P} eighths %) [0.0 0.5 1.0 4.0])))))))

(deftest rest-step-hides-test
  (let [g (grid [[:auto/left] []])]
    (is (= {} (run {:all P} g 1.0)) "a rest: the moved picture is hidden")
    (is (= {:graphics Y} (run {:all P :graphics Y} g 1.0)) "and nothing else is")
    (testing "gate mode: a rest hides the rows' own content, and nothing else"
      (let [frames {:auto/left X :auto/right Z :graphics Y}]
        (is (= {:auto/left X :graphics Y} (run frames (assoc g :source :zones) 0.0)))
        (is (= {:graphics Y} (run frames (assoc g :source :zones) 1.0)))))
    (is (= [{} {}] (mapv #(run {:all P} (grid [[] []]) %) [0.0 1.0])) "a grid of rests: dark")))

(deftest two-zone-step-is-one-union-key-test
  (testing "08 §8: a step that lights A and B puts the picture under [A B]: one frame, never two keys"
    (let [out (run {:all P} (grid [[:auto/left :auto/right]]) 0.0)]
      (is (= {[:auto/left :auto/right] P} out))
      (is (identical? P (get out [:auto/left :auto/right])))))
  (is (= {[:auto/left :group/c] P} (run {:all P} (grid [[:group/c :auto/left]]) 0.0)) "in normal form, whatever the step's order")
  (is (= {[:auto/left :auto/right :group/c] P} (run {:all P} (grid [abc]) 0.0)) "every row: one key")
  (testing "what the cue drew into A stays A's, and the copy's key is its own (07 §8.4)"
    (let [out (run {:auto/left X :all P} (grid [[:auto/left :auto/right]]) 0.0)]
      (is (= {:auto/left X [:auto/left :auto/right] P} out))
      (is (= 1 (count (filter #(identical? P %) (vals out))))))))

(deftest steps-gate-in-zones-mode-test
  (let [frames {:auto/left X :auto/right Y :group/c Z}
        g (grid [[:auto/left] [:auto/right :group/c] [] abc] :source :zones)]
    (is (= [{:auto/left X} {:auto/right Y :group/c Z} {} frames] (mapv #(run frames g %) [0.0 1.0 2.0 3.0]))
        "each zone keeps its own content, shown on its steps")
    (is (identical? frames (run frames g 3.0)) "every row lit: the same map")
    (is (identical? Y (:auto/right (run frames g 1.0))) "what stays is the same picture")
    (is (= {:auto/right Y :group/c Z} (run frames (dissoc g :source) 1.0)) "Automatic gates when the cue draws nothing into All")
    (is (= {:auto/right X} (run {[:auto/left :auto/right] X} g 1.0)) "a union key narrows to the step's places")))

(deftest no-steps-is-the-identity-test
  (let [frames {:all P :auto/left X}]
    (doseq [g [(grid []) (dissoc (grid []) :steps) (grid nil) (grid {:type :sine :min 0.0 :max 1.0})]]
      (is (identical? frames (run frames g 2.0)) (str "steps " (pr-str (:steps g)))))
    (let [result (zone-remap/run-pattern frames (grid []) (ctx 2.0))]
      (is (identical? frames (:frames result)))
      (is (= 2 (:step result)) "it still has a step")
      (is (nil? (:f result)) "and no key function"))
    (is (= #{} (set (zone-remap/lit-set :steps (grid []) abc 0))))))

(deftest steps-on-a-press-test
  (let [g (grid [[:auto/left] [:auto/right] [:group/c] []] :step-on :hit)
        at (fn [params n] (:frames (zone-remap/run-pattern {:all P} params (ctx 99.0 (when (pos? n) {:hit (press n 0.25)})))))]
    (is (= [{:auto/left P} {:auto/right P} {:group/c P} {} {:auto/left P}] (mapv #(at g %) [0 1 2 3 4]))
        "each HIT is one step: HIT's count in the tick's pulse view, whatever the beats")
    (is (= {:group/c P} (at (assoc g :rate 2.0) 3)) "the rate is steps a press: 3 HITs at 2 is step 6, so 6 mod 4")
    (is (= {:auto/right P} (:frames (zone-remap/run-pattern {:all P} (assoc g :step-on :zone-step) (ctx 7.0 {:zone-step (press 1 0.0)}))))
        "the Zone step key")
    (is (= {:auto/left P} (:frames (zone-remap/run-pattern {:all P} (assoc g :step-on :accent) (ctx 7.0 {:hit (press 5 0.0)}))))
        "ACCENT's count, not HIT's: none yet, step 0")))

(deftest steps-restart-on-a-press-test
  (let [g (grid [[:auto/left] [:auto/right] [:group/c] [:auto/left :auto/right]] :restart-on :flash)
        at (fn [t pulses] (:frames (zone-remap/run-pattern {:all P} g (ctx t pulses))))]
    (is (= {:auto/left P} (at 7.25 {:flash (press 1 0.0)})) "a FLASH this tick: the first step again")
    (is (= {:group/c P} (at 7.25 {:flash (press 2 2.5)})) "2.5 beats after the newest FLASH: step 2")
    (is (= {:auto/right P} (at 5.0 {:hit (press 1 0.5)})) "before the first FLASH, its own clock: beat 5 is step 5 mod 4")))

(deftest offset-moves-the-playhead-test
  (let [steps [[:auto/left] [:auto/right] [:group/c] [] [:auto/left :auto/right] [:auto/right :group/c] [:auto/left :group/c] abc]
        at (fn [more t] (run {:all P} (merge (grid steps) more) t))]
    (is (= {[:auto/left :auto/right] P} (at {:offset 4.0} 0.0)) "offset 4: step 4 at the start")
    (is (= {[:auto/right :group/c] P} (at {:offset 4.0} 1.0)) "then a step a beat")
    (is (= 12 (zone-remap/pattern-step (assoc (grid steps) :offset 4.0) (ctx 8.0))) "the step itself goes on: the playhead is step mod 8")
    (testing "a Step modulator on Offset with the palette [0 4] (resolved before the stage): each value jumps the grid half way round"
      (is (= [{:auto/right P} {[:auto/right :group/c] P}] (mapv #(at {:offset %} 1.0) [0.0 4.0]))))
    (testing "rate 0 and a Fader on Offset from 0 to 7.9: the fader scrubs the grid by hand"
      (is (= [{:auto/left P} {} {[:auto/left :group/c] P} {[:auto/left :auto/right :group/c] P}]
             (mapv #(at {:rate 0.0 :offset %} 12.34) [0.0 3.5 6.2 7.9]))))))

(def ^:private pool
  [:auto/left :auto/right :group/c :group/d :group/e :all :graphics :auto/left :auto.laser/p2
   [:auto/left :auto/right] [:all :group/c] [:graphics :auto/left :group/d]])

(defn- generated
  [^java.util.Random rnd i]
  (let [pick (fn [xs] (nth xs (.nextInt rnd (count xs))))
        ks (distinct (repeatedly (inc (.nextInt rnd 5)) #(pick pool)))
        frames (into {} (map-indexed (fn [j k] [k (pic (inc (.nextInt rnd 40)) (+ i (/ (inc j) 10.0)))])) ks)
        style (pick [:alternate :chase :ping-pong :random :shift :swap :steps])
        zones (vec (distinct (repeatedly (.nextInt rnd 6) #(pick [:auto/left :auto/right :group/c :group/d :group/e :graphics :lane/lasers :auto/left]))))
        grid-rnd (java.util.Random. (+ 7 i))
        grid-pick (fn [xs] (nth xs (.nextInt grid-rnd (count xs))))
        steps (vec (repeatedly (.nextInt grid-rnd 9)
                               #(vec (distinct (repeatedly (.nextInt grid-rnd 4) (fn [] (grid-pick [:auto/left :auto/right :group/c :group/d :graphics :auto/left])))))))]
    {:frames frames
     :params {:style style :zones zones :source (pick [:auto :picture :zones]) :from (pick [:all :auto/left :graphics :any])
              :width (inc (.nextInt rnd 3)) :seed (.nextInt rnd 10) :path (pick [:loop :bounce])
              :rate (pick [1.0 0.5 2.0 -1.0 0.0]) :offset (pick [0.0 1.0 2.5 -3.0])
              :steps steps}
     :t (* 0.25 (.nextInt rnd 64))}))

(defn- pictures-in
  [frame]
  (->> frame
       (remove (fn [[_ _ r g b]] (and (zero? (double r)) (zero? (double g)) (zero? (double b)))))
       (partition-by first)
       (mapv (fn [run] [(ffirst run) (count run)]))))

(deftest remap-invariants-test
  (let [rnd (java.util.Random. 20261120)]
    (dotimes [i 600]
      (let [{:keys [frames params t]} (generated rnd i)
            input (into {} (map (fn [[_ f]] [(ffirst f) (count f)])) frames)
            out (run frames params t)
            out-pictures (mapcat (comp pictures-in val) out)]
        (testing (pr-str [i (keys frames) params t])
          (testing "1: no point and no colour change; dark points are a join's jumps only"
            (is (every? (fn [[x n]] (= n (get input x))) out-pictures) "each picture whole, as it came in")
            (doseq [[_ f] out]
              (is (= (count f) (+ (reduce + (map second (pictures-in f))) (* 2 (dec (count (pictures-in f))))))
                  "every other point is a jump")))
          (testing "3: each picture once, never under two keys, never twice in a join"
            (is (apply distinct? (cons ::none (map first out-pictures)))))
          (testing "permutations hide nothing"
            (when (#{:shift :swap} (:style params))
              (is (= (set (keys input)) (set (map first out-pictures))))))
          (testing "5: the order of the keys in the map doesn't matter"
            (is (= out (run (into (array-map) (reverse (vec frames))) params t)))))))))

(deftest a-width-that-isnt-a-finite-number-is-one-place-test
  (let [lit (fn [style params k] (set (zone-remap/lit-set style params abcd k)))]
    (doseq [style [:chase :ping-pong :random]
            width [##NaN ##Inf ##-Inf "2" nil]]
      (is (= (lit style {} 1) (lit style {:width width} 1)) (str style " " (pr-str width) ": as no width, one place")))
    (doseq [style [:chase :ping-pong :random]]
      (is (= (lit style {:width 4} 1) (lit style {:width 1e30} 1)) (str style ": a width past a long is the whole lane"))
      (is (= (lit style {} 1) (lit style {:width -1e30} 1)) (str style ": one below a long, one place"))
      (is (= (lit style {:width 2} 1) (lit style {:width 2.7} 1)) (str style ": a fraction, its whole part")))))

(deftest a-rate-or-offset-that-isnt-a-finite-number-is-the-default-test
  (doseq [bad [##NaN ##Inf ##-Inf "2" nil {:type :sine}]]
    (is (= 1.0 (zone-remap/pattern-rate {:rate bad})) (str "pattern rate " (pr-str bad)))
    (is (= 0.0 (zone-remap/offset {:offset bad})) (str "offset " (pr-str bad)))
    (doseq [t [0.0 2.5 7.0]]
      (is (= (zone-remap/pattern-step {:rate 1.0 :offset 0.0} (ctx t))
             (zone-remap/pattern-step {:rate bad :offset bad} (ctx t)))
          (str (pr-str bad) " at beat " t ": steps as the defaults"))
      (is (= (run {:all P} {:style :chase :zones abcd} t)
             (run {:all P} {:style :chase :zones abcd :rate bad :offset bad} t))
          (str (pr-str bad) " at beat " t ": lights as the defaults"))))
  (is (= 2.5 (zone-remap/pattern-rate {:rate 2.5})) "a finite rate is itself")
  (is (= -3.0 (zone-remap/offset {:offset -3})) "a whole offset, as a double"))

(deftest a-seed-that-isnt-a-finite-number-is-the-default-test
  (let [lit (fn [params k] (set (zone-remap/lit-set :random params abcd k)))]
    (doseq [seed [##NaN ##Inf ##-Inf "7" nil]
            k (range 6)]
      (is (= (lit {} k) (lit {:seed seed} k)) (str (pr-str seed) " at step " k ": as no seed")))
    (is (= (lit {:seed 2} 1) (lit {:seed 2.7} 1)) "a fraction, its whole part")))

(defn- reroute
  ([frames table] (reroute frames table (constantly true)))
  ([frames table known?]
   (:frames (zone-remap/run-reroute frames {:table table} {:known? known? :lasers [:p1 :p2 :p3]}))))

(deftest reroute-table-test
  (let [Q X R Y
        left-right->odd-even {:auto/left :auto/odd :auto/right :auto/even}]
    (is (= {:auto/odd P :auto/even Q} (reroute {:auto/left P :auto/right Q} left-right->odd-even))
        "Left and Right to Odd and Even")
    (is (= {:all P :auto/odd Q} (reroute {:all P :auto/left Q} left-right->odd-even))
        "All isn't named, so it stays (literal keys)")
    (is (= {:all (frames/concatenate-frames [R P Q])}
           (reroute {:auto/left P :auto/right Q :all R} {:auto/left :all :auto/right :all}))
        "frames that land on All join in key order, All, Left, Right")
    (is (= {[:auto/right :group/beams] P}
           (reroute {[:auto/left :group/beams] P} {:auto/left :auto/right :auto/right :auto/left}))
        "a union key maps ref by ref")
    (let [frames {:group/gone P}]
      (is (identical? frames (reroute frames {:group/gone :auto/left} #(not= :group/gone %)))
          "an entry naming a ref the rig doesn't know is dropped: the identity"))))

(deftest reroute-is-a-stage-with-no-step-test
  (let [frames {:auto/left P}
        {:keys [step f] out :frames} (zone-remap/run-reroute frames {:table {:auto/left :auto/right}} (ctx 0.0))]
    (is (nil? step))
    (is (= {:auto/right P} out))
    (is (= :auto/right (f :auto/left)) "its key fn re-keys the editor's points too"))
  (let [frames {:auto/left P}]
    (doseq [table [{} nil "text" {:auto/right :auto/left} {:auto/left :auto/left} {"a" :auto/left} {:auto/left [:all]}]]
      (let [{f :f out :frames} (zone-remap/run-reroute frames {:table table} (ctx 0.0))]
        (is (identical? frames out) (pr-str table))
        (is (nil? f) (pr-str table))))))

(def ^:private reroute-pool
  [:all :auto/left :auto/right :auto/odd :auto/even :group/c :group/gone :auto.laser/p2])

(defn- reroute-case
  [^java.util.Random rnd]
  (let [pick (fn [xs] (nth xs (.nextInt rnd (count xs))))
        k (fn [] (if (zero? (.nextInt rnd 4)) (vec (sort (distinct [(pick reroute-pool) (pick reroute-pool)]))) (pick reroute-pool)))
        ks (distinct (repeatedly (inc (.nextInt rnd 5)) k))]
    {:frames (into {} (map-indexed (fn [j key] [key (pic (inc (.nextInt rnd 30)) (/ (inc j) 10.0))])) ks)
     :entries (vec (repeatedly (.nextInt rnd 6) (fn [] [(pick reroute-pool) (pick (conj reroute-pool [:all :auto/left] "text"))])))}))

(defn- reroute-failure
  [frames entries]
  (let [known? #(not= :group/gone %)
        table (into {} entries)
        out (reroute frames table known?)
        in-pictures (into #{} (map (comp ffirst val)) frames)
        out-pictures (mapcat (comp pictures-in val) out)
        moves? (some (fn [[from to]] (and (keyword? to) (known? from) (known? to) (not= from to)
                                          (some #(some #{from} (if (vector? %) % [%])) (keys frames))))
                     table)]
    (cond
      (not= in-pictures (set (map first out-pictures))) {:why "a picture went missing" :out (keys out)}
      (not (apply distinct? (cons ::none (map first out-pictures)))) {:why "a picture came out twice" :out (keys out)}
      (and (not moves?) (not (identical? frames out))) {:why "nothing to move, yet not the same map" :out (keys out)}
      :else nil)))

(deftest reroute-drops-no-picture-test
  (doseq [seed (walk/seeds "REROUTE_FUZZ" [20261211])
          :let [rnd (java.util.Random. seed)]
          trial (range 300)]
    (let [{:keys [frames entries]} (reroute-case rnd)]
      (when-let [failure (reroute-failure frames entries)]
        (let [{shrunk :steps} (walk/shrink entries #(reroute-failure frames %))]
          (is false (str "seed " seed " trial " trial ": " (:why failure) "\nframes " (pr-str (keys frames))
                         "\ntable " (pr-str entries) "\nshrunk " (pr-str shrunk))))))))
