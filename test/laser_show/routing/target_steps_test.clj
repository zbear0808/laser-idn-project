(ns laser-show.routing.target-steps-test
  "A cue's target steps (target steps plan § 4, § 7): the step clock, the
   cue's own target at a step and its rests, the reach, Fill with…, and the
   words."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [laser-show.animation.pulses :as pulses]
            [laser-show.routing.target-steps :as target-steps]
            [laser-show.routing.targets :as targets]
            [laser-show.test-support.rigs :as rigs]))

(def ^:private A :group/a)
(def ^:private B :group/b)
(def ^:private C :group/c)
(def ^:private D :group/d)

(def ^:private abcd [:auto/left :auto/right :group/c :group/d])

(def ^:private names
  (targets/names [{:id :all :name "All" :kind :all}
                  {:id :auto/left :name "Left" :kind :auto} {:id :auto/right :name "Right" :kind :auto}
                  {:id :auto.laser/p1 :name "Laser 1" :kind :laser} {:id :auto.laser/p2 :name "Laser 2" :kind :laser}
                  {:id :graphics :name "Graphics" :kind :custom}]))

(defn- press
  [n beats]
  {:count n :beats beats :ms (* 500.0 beats) :held? false :since-release beats :recent [beats]})

(defn- letters
  [steps]
  (str/join " · " (map #(str/join " " (map (comp str/upper-case name) %)) steps)))

(def ^:private plan-steps
  {:rows [:auto/left :auto/right]
   :steps [[:auto/left] [:auto/right] [] [:auto/left :auto/right]]
   :rate 2.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})

(defn- at-beats [ts beat]
  (target-steps/step ts {:beats {:cue beat :global 99.0} :pulses nil}))

(deftest step-test
  (is (= [0 1 2 3 4] (mapv #(at-beats plan-steps %) [0.0 0.5 1.0 1.5 2.0])) "§ 7: 2 a beat from the cue's start")
  (is (= [0 1 1] (mapv #(at-beats (assoc plan-steps :rate 1.0) %) [0.0 1.0 1.5])) "rate 1")
  (is (= 4 (at-beats (assoc plan-steps :offset 4.0) 0.0)) "the offset is steps at the start")
  (is (= -1 (at-beats (assoc plan-steps :rate -2.0) 0.5)) "backwards: negative, target-at wraps it")
  (is (= 198 (target-steps/step (assoc plan-steps :clock :global) {:beats {:cue 0.0 :global 99.0}})) "counted from the show's beats")
  (is (= 3 (target-steps/step (assoc plan-steps :step-on :hit :rate 1.0) {:beats {:cue 50.0} :pulses {:hit (press 3 0.5)}}))
      "Step on HIT, the show clock's running HIT count 3, rate 1: step 3, whatever the cue's beats")
  (is (= 1 (target-steps/step plan-steps {:beats {:cue 0.5 :global nil} :pulses nil}))
      "no show beats (a render with no global clock) reads 0, and the cue's still count")
  (is (= 0 (target-steps/step (assoc plan-steps :clock :global) {})) "no beats at all: 0"))

(deftest a-rate-or-offset-that-isnt-a-finite-number-is-the-default-test
  (doseq [bad [##NaN ##Inf ##-Inf "x" nil {:type :sine}]]
    (is (= 1.0 (target-steps/rate {:rate bad})) (str "rate " (pr-str bad)))
    (is (= 0.0 (target-steps/offset {:offset bad})) (str "offset " (pr-str bad)))
    (doseq [t [0.0 2.5 7.0]]
      (is (= (at-beats (assoc plan-steps :rate 1.0 :offset 0.0) t) (at-beats (assoc plan-steps :rate bad :offset bad) t))
          (str (pr-str bad) " at beat " t ": steps as the defaults"))))
  (is (= 2.5 (target-steps/rate {:rate 2.5})) "a finite rate is itself")
  (is (= -3.0 (target-steps/offset {:offset -3})) "a whole offset, as a double"))

(deftest a-huge-rate-or-offset-is-clamped-to-its-setting-test
  (is (= 8.0 (target-steps/rate {:rate 1e300})) "Rate's most")
  (is (= -8.0 (target-steps/rate {:rate -1e300})) "Rate's least")
  (is (= 64.0 (target-steps/offset {:offset 1e19})) "Offset's most")
  (is (= -64.0 (target-steps/offset {:offset -1e300})) "Offset's least")
  (doseq [ts [{:rate 1e300} {:rate -1e300} {:offset 1e19} {:offset -1e300} {:rate 1e300 :offset 1e19}]]
    (is (integer? (target-steps/step (merge plan-steps ts) {:beats {:cue 1e3 :global 1e3} :pulses nil}))
        (str (pr-str ts) ": a step, no throw"))))

(deftest a-step-on-that-isnt-a-keyword-reads-as-the-beat-test
  (doseq [bad ["hit" 5 ##NaN {:type :sine}]]
    (is (= :clock (target-steps/step-on {:step-on bad})) (pr-str bad))
    (is (= 3.5 (target-steps/step-t {:step-on bad} {:beats {:cue 3.5 :global 18.25} :pulses {"hit" (press 4 0.5)}}))
        (pr-str bad)))
  (is (= :clock (target-steps/step-on {})))
  (is (= :hit (target-steps/step-on {:step-on :hit}))))

(deftest target-at-test
  (is (= [:auto/left :auto/right targets/rest-step [:auto/left :auto/right] :auto/left]
         (mapv #(target-steps/target-at plan-steps (at-beats plan-steps %)) [0.0 0.5 1.0 1.5 2.0]))
      "§ 7 at cue beats 0, 0.5, 1, 1.5, 2: Left, Right, a rest, Left + Right, Left")
  (is (= [:auto/left :auto/right] (target-steps/target-at {:rows [:auto/right :auto/left] :steps [[:auto/right :auto/left]]} 0))
      "a step's refs in normal form, whatever the row order")
  (is (= [targets/rest-step [:auto/left :auto/right]] (mapv #(target-steps/target-at plan-steps %) [-2 -1]))
      "backwards: k mod length, never negative")
  (is (= :auto/left (target-steps/target-at plan-steps 400)) "far on, the same")
  (testing "a step lights only rows"
    (is (= :auto/left (target-steps/target-at {:rows [:auto/left] :steps [[:auto/left :group/gone]]} 0)))
    (is (= targets/rest-step (target-steps/target-at {:rows [:auto/left] :steps [[:group/gone]]} 0)) "none: a rest"))
  (testing "a hand-edited file"
    (is (= targets/rest-step (target-steps/target-at {:rows [:auto/left] :steps "x"} 0)) "steps that aren't steps: a rest")
    (is (= targets/rest-step (target-steps/target-at {:rows [:auto/left] :steps [:auto/left]} 0)) "a step that isn't a list: a rest")
    (is (= targets/rest-step (target-steps/target-at {} 3)) "nothing at all: a rest")))

(deftest target-at-is-worked-out-once-per-steps-test
  (let [ts {:rows [:auto/left :auto/right] :steps (mapv vec [[:auto/right :auto/left] [:auto/left]])}
        calls (atom 0)
        normalize targets/normalize-target]
    (with-redefs [targets/normalize-target (fn [t] (swap! calls inc) (normalize t))]
      (dotimes [k 50] (target-steps/target-at ts k))
      (is (= 2 @calls) "a step's target once, while its steps are identical?")
      (is (identical? (target-steps/target-at ts 0) (target-steps/target-at ts 2)) "the same target, not a new one each tick")
      (target-steps/target-at (assoc ts :steps (mapv vec [[:auto/left] [:auto/right]])) 0)
      (is (= 4 @calls) "new steps: worked out again"))))

(deftest rest-is-rest-test
  (is (= targets/rest-step (target-steps/target-at plan-steps 2)) "§ 7 step 2 is []: a rest, not nil")
  (is (= {:target nil :from :steps :rest? true} (targets/cue-fallback :all :auto/left :auto/right 0 targets/rest-step))
      "a rest doesn't fall through to the cue's, the column's or the show's target (invariant 4)")
  (is (= {:target :auto/right :from :steps} (targets/cue-fallback :all :auto/left nil 0 :auto/right))
      "a lit step is the cue's own target")
  (is (= {:target :all :from :cue} (targets/cue-fallback :all :auto/left nil 0 nil)) "no steps: as before"))

(deftest reach-is-every-lit-row-test
  (is (= [:auto/left :auto/right] (targets/steps-reach plan-steps)) "every row some step lights, in row order")
  (is (= [:auto/right] (targets/steps-reach {:rows [:auto/left :auto/right :crowd] :steps [[:auto/right] []]}))
      "a row no step lights is no reach")
  (is (= [:crowd] (targets/steps-reach {:rows [:auto/left :crowd] :steps [[] [] [] [:crowd]]}))
      "one step on the crowd is reach, as on every step (invariant 6)")
  (is (= [] (targets/steps-reach {:rows [:auto/left] :steps "x"})) "no steps: none")
  (is (= [] (targets/steps-reach {:rows [] :steps [[:crowd]]})) "a ref that isn't a row never lights"))

(deftest fill-test
  (let [ts {:rows abcd :steps []}
        fill #(letters (:steps (target-steps/fill ts % 8)))]
    (is (= "LEFT C · RIGHT D · LEFT C · RIGHT D · LEFT C · RIGHT D · LEFT C · RIGHT D" (fill :alternate)))
    (is (= "LEFT · RIGHT · C · D · LEFT · RIGHT · C · D" (fill :chase)))
    (is (= "LEFT · RIGHT · C · D · C · RIGHT · LEFT · RIGHT" (fill :ping-pong)))
    (is (= "C · LEFT · C · RIGHT · D · C · LEFT · D" (fill :random)) "seed 0")
    (is (= "RIGHT C · LEFT D · RIGHT C · LEFT D · RIGHT C · LEFT D · RIGHT C · LEFT D" (fill :center-out)))
    (is (= (letters (repeat 8 abcd)) (fill :all-on)))
    (is (= (vec (repeat 2 [])) (:steps (target-steps/fill ts :shift 2))) "a style that lights nothing: rests")
    (is (= 64 (count (:steps (target-steps/fill ts :chase 99)))) "at most 64 steps")
    (is (= 1 (count (:steps (target-steps/fill ts :chase 0)))) "at least one")
    (is (= (:rows ts) (:rows (target-steps/fill ts :chase 4))) "the rows stay")
    (is (= [[] []] (:steps (target-steps/fill {:rows []} :chase 2))) "no rows: rests")))

(deftest lit-set-test
  (let [lit (fn [style k] (set (target-steps/lit-set style abcd k)))]
    (is (= #{:auto/left :group/c} (lit :alternate 0)))
    (is (= [#{:auto/left} #{:auto/right} #{:group/c} #{:group/d} #{:auto/left}] (mapv #(lit :chase %) (range 5)))
        "Chase: one place a step, round the loop")
    (is (= [#{:group/d} #{:group/c} #{:auto/right}] (mapv #(lit :ping-pong %) [3 4 5])) "Ping-pong: back at the end")
    (is (= #{:group/c} (lit :random 0)) "Random: seed 0")
    (is (= #{} (lit :shift 0)) "another style: nothing")
    (is (= #{} (set (target-steps/lit-set :chase [] 2))) "no places")))

(deftest sources-test
  (is (= #{} (target-steps/sources plan-steps)) "the beat, from its own clock")
  (is (= #{:hit} (target-steps/sources (assoc plan-steps :step-on :hit))) "a press it steps on")
  (is (= #{:flash} (target-steps/sources (assoc plan-steps :restart-on :flash))) "Restart on, while it steps on the beat")
  (is (= #{:hit} (target-steps/sources (assoc plan-steps :step-on :hit :restart-on :flash)))
      "one that steps on a press never restarts"))

(deftest describe-test
  (is (= "Steps · 4 · Left Right · 2 a beat" (target-steps/describe plan-steps names)))
  (is (= "Steps · 2 · Left Right · 1 a beat" (target-steps/describe target-steps/defaults names)) "the defaults")
  (is (= "Steps · 3 · Graphics Laser 1 · on each HIT"
         (target-steps/describe {:rows [:graphics :auto.laser/p1] :steps [[] [] []] :step-on :hit :rate 1.0} names)))
  (is (= "Steps · 1 · Front (missing) · 1 every 2 beats" (target-steps/describe {:rows [:front] :steps [[]] :rate 0.5} names))
      "a group that's gone says so")
  (is (= "Steps · 0 · no rows · still" (target-steps/describe {:rows [] :rate 0.0} names)))
  (is (= "Steps · 2 · Left Right · 1 a beat" (target-steps/describe (assoc target-steps/defaults :rate ##NaN) names))
      "a rate that isn't a finite number reads as the default"))

(deftest warnings-test
  (let [state {:projectors (rigs/lasers 2)
               :zone-groups {:graphics {:name "Graphics"}}
               :config {:input {:trigger-map {}}}}
        texts (fn [s ts] (mapv (juxt :level :text) (target-steps/warnings s ts names)))]
    (is (= [] (texts state plan-steps)) "nothing to say")
    (is (= [] (texts state {:rows [:auto/left] :steps [[:auto/left] []]})) "one row is a rhythm in one place")
    (is (= [[:error "These steps need a row (they have none)"]] (texts state {:rows [] :steps []})))
    (is (= [[:error "These steps need a row (they have none)"] [:warn "These steps list Front, which no longer exists"]]
           (texts state {:rows [:front] :steps [[:front]]}))
        "a row whose group is gone isn't a row")
    (is (= [[:warn "These steps: Graphics has no laser, so the picture vanishes on that step"]]
           (texts state {:rows [:auto/left :graphics] :steps [[:graphics]]}))
        "a group no laser is in")
    (is (= [] (texts (assoc state :projectors {}) plan-steps)) "no laser on: the rig says it, not each row")
    (is (= [[:info "These steps step on the Zone step key, which has no key yet"]]
           (texts state (assoc plan-steps :step-on :zone-step))))
    (is (= [] (texts (assoc-in state [:config :input :trigger-map {:source :midi :channel 0 :note 41}] {:type :zone-step})
                     (assoc plan-steps :restart-on :zone-step)))
        "learned: nothing to say")))

(deftest fold-text-test
  (let [state {:projectors (rigs/lasers 3) :zone-groups {:graphics {:name "Graphics"}}}]
    (is (= "This rig (3 lasers): Left is Laser 1 and the left half of Laser 2; Right the right half of Laser 2 and Laser 3."
           (target-steps/fold-text state plan-steps names)))
    (is (= "This rig (3 lasers): Graphics is nothing; Left Laser 1 and the left half of Laser 2."
           (target-steps/fold-text state {:rows [:graphics :auto/left]} names))
        "a group no laser is in reaches nothing")
    (is (= "This rig (1 laser): Left is its left half, Right its right half."
           (target-steps/fold-text (assoc state :projectors (rigs/lasers 1)) plan-steps names)))
    (is (= "No laser is on, so these steps have nowhere to send anything."
           (target-steps/fold-text (assoc state :projectors {}) plan-steps names)))))

(deftest step-index-test
  (is (= [0 0 1 1 2] (mapv #(target-steps/step-index 0.0 1.0 %) [0.0 0.99 1.0 1.5 2.0])) "the floor")
  (is (= 3 (target-steps/step-index 0.0 1.0 2.9999999999)) "a Step's 2.9999999999 is on 3")
  (is (= 2 (target-steps/step-index 0.0 1.0 2.999)) "but 2.999 isn't")
  (is (= [0 -1 -2 -3] (mapv #(target-steps/step-index 0.0 -1.0 %) [0.0 0.5 1.5 2.5])) "a backwards rate: negative steps")
  (is (= [0 0 1 1] (mapv #(target-steps/step-index 0.0 0.5 %) [0.0 1.0 2.0 3.0])) "rate 0.5: a step every 2 beats")
  (is (= [0 1 2 3] (mapv #(target-steps/step-index 0.0 2.0 %) [0.0 0.5 1.0 1.5])) "rate 2: every half beat")
  (is (= 4 (target-steps/step-index 3.5 1.0 0.5)) "the offset is steps at t = 0")
  (is (= 7 (target-steps/step-index 0.0 1.0 7)) "presses: a count steps one a press"))


(deftest ring-index-loop-and-bounce-test
  (is (= [0 1 2 0 1 2] (mapv #(target-steps/ring-index % 3 :loop) (range 6))))
  (is (= [0 1 2 1 0 1] (mapv #(target-steps/ring-index % 3 :bounce) (range 6))))
  (is (= [2 1 0 2] (mapv #(target-steps/ring-index % 3 :loop) [-1 -2 -3 -4])) "backwards")
  (is (= [1 2 1 0] (mapv #(target-steps/ring-index % 3 :bounce) [-1 -2 -3 -4])) "backwards, there and back")
  (is (= [0 1 0 1] (mapv #(target-steps/ring-index % 2 :bounce) (range 4))) "two places bounce as they loop")
  (is (= [0 0 0] (mapv #(target-steps/ring-index % 1 :loop) [0 5 -3])) "one place: always it")
  (is (= 0 (target-steps/ring-index 4 0 :loop)) "none: 0"))


(deftest scatter-sequence-test
  (is (= [:group/c :auto/left :group/c :auto/right :group/d :group/c]
         (mapv #(nth abcd (target-steps/scatter-index % 4 0)) (range 6)))
      "07 §8.2: C A C B D C for four zones")
  (testing "Phase 4a's Step :scatter, at step + seed"
    (doseq [n [3 4 5 9 16] seed [0 3 7] k (range 50)]
      (is (= (pulses/step-index :scatter n (+ k seed)) (target-steps/scatter-index k n seed)))))
  (is (= [1 0 1 0] (mapv #(target-steps/scatter-index % 2 1) (range 4))) "two: (step + seed) mod 2")
  (is (= [0 0] [(target-steps/scatter-index 5 1 3) (target-steps/scatter-index -5 0 0)]) "one place, or none"))


(deftest scatter-never-repeats-test
  (doseq [n (range 2 17) seed (range 10)]
    (let [forwards (mapv #(target-steps/scatter-index % n seed) (range 10001))
          backwards (mapv #(target-steps/scatter-index (- %) n seed) (range 10001))]
      (is (not-any? (fn [[a b]] (= a b)) (partition 2 1 forwards)) (str n " places, seed " seed))
      (is (not-any? (fn [[a b]] (= a b)) (partition 2 1 backwards)) (str n " places, seed " seed ", backwards")))))


(deftest scatter-runs-backwards-test
  (doseq [n (range 2 17) k (range -500 0)]
    (is (< -1 (target-steps/scatter-index k n 0) n) (str n " places, step " k)))
  (is (= [1 0 1 0] (mapv #(target-steps/scatter-index % 2 0) [-1 -2 -3 -4])) "two places backwards: never negative"))


(deftest step-t-test
  (let [ctx {:beats {:cue 3.5 :global 18.25} :pulses nil}]
    (is (= 3.5 (target-steps/step-t {:step-on :clock :clock :cue} ctx)) "the cue's beats from its start")
    (is (= 18.25 (target-steps/step-t {:step-on :clock :clock :global} ctx)) "the show's beats")
    (is (= 3.5 (target-steps/step-t {} ctx)) "the cue's beats when it doesn't say (defaults' :clock)")
    (is (= 3.5 (target-steps/step-t {:clock "global"} ctx)) "or says it badly"))
  (testing "a pulse source: its press count in the tick's view"
    (let [view {:hit (press 31 0.4) :accent (press 2 1.0) :flash (press 1 3.0) :zone-step (press 7 0.1)}
          ctx {:beats {:cue 3.5 :global 18.25} :pulses (assoc view :any (assoc (press 34 0.4) :count 34))}]
      (is (= 31.0 (target-steps/step-t {:step-on :hit} ctx)))
      (is (= 7.0 (target-steps/step-t {:step-on :zone-step} ctx)) "the Zone step key")
      (is (= 34.0 (target-steps/step-t {:step-on :any} ctx)) ":any, the three summed (pulses/view)")
      (is (= 0.0 (target-steps/step-t {:step-on :vibe} ctx)) "0 before its first press")
      (is (= 0.0 (target-steps/step-t {:step-on :cue} {:beats {:cue 1.0}})) "no presses at all"))))


(deftest restart-on-rebases-test
  (let [beats {:cue 3.5 :global 18.25}]
    (is (= 0.75 (target-steps/step-t {:step-on :clock :clock :global :restart-on :flash} {:beats beats :pulses {:flash (press 2 0.75)}}))
        "the beats since the newest FLASH (pulses/rebase)")
    (is (= 18.25 (target-steps/step-t {:step-on :clock :clock :global :restart-on :flash} {:beats beats :pulses {:hit (press 1 0.5)}}))
        "its own clock before the first press, as a looping modulator")
    (is (= 3.5 (target-steps/step-t {:step-on :clock :clock :cue :restart-on :own} {:beats beats :pulses {:flash (press 2 0.75)}}))
        ":own: no restart")
    (is (= 2.0 (target-steps/step-t {:step-on :hit :restart-on :flash} {:beats beats :pulses {:hit (press 2 0.5) :flash (press 1 0.25)}}))
        "Restart on is for the beat; a press source counts its presses")
    (testing "the step lands at the first tick after the press: step 0 then"
      (is (= 0 (target-steps/step {:step-on :clock :restart-on :flash :rate 1.0} {:beats beats :pulses {:flash (press 1 0.0)}}))))))

(deftest center-out-test
  (is (= "B · A C · B · A C · B · A C" (letters (target-steps/center-out [A B C] 6))) "3 rows: the middle, then one further out")
  (is (= "B C · A D · B C · A D" (letters (target-steps/center-out [A B C D] 4))) "4 rows: the middle two")
  (is (= "C · B D · A E · C · B D · A E" (letters (target-steps/center-out [A B C D :group/e] 6))) "5 rows")
  (is (= "A · A" (letters (target-steps/center-out [A] 2))) "1 row")
  (is (= "A B · A B" (letters (target-steps/center-out [A B] 2))) "2 rows: both are the middle")
  (is (= [[] []] (target-steps/center-out [] 2)) "no rows"))
