(ns laser-show.timeline.param-recording-test
  "Recording parameter moves with Automation Arm, as touch (plan
   2026-12-04-param-automation §7.14-7.15, C-4.6): which effects record,
   a touch tick by tick (render-state cues and history maps given by
   hand), what closing a pass keeps, and what a pass writes."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.param-recording :as param-recording]))

(def ^:private t1 #uuid "00000000-0000-4000-8000-0000000004a1")
(def ^:private t2 #uuid "00000000-0000-4000-8000-0000000004a2")
(def ^:private t3 #uuid "00000000-0000-4000-8000-0000000004a4")
(def ^:private f1 #uuid "00000000-0000-4000-8000-0000000004f1")
(def ^:private c1 #uuid "00000000-0000-4000-8000-0000000004c1")
(def ^:private c2 #uuid "00000000-0000-4000-8000-0000000004c2")
(def ^:private a3 #uuid "00000000-0000-4000-8000-0000000004a3")
(def ^:private k1 #uuid "00000000-0000-4000-8000-0000000004b1")
(def ^:private e1 #uuid "00000000-0000-4000-8000-0000000004e1")
(def ^:private e2 #uuid "00000000-0000-4000-8000-0000000004e2")
(def ^:private e7 #uuid "00000000-0000-4000-8000-0000000004e7")
(def ^:private e8 #uuid "00000000-0000-4000-8000-0000000004e8")
(def ^:private ez #uuid "00000000-0000-4000-8000-0000000004ef")
(def ^:private g1 #uuid "00000000-0000-4000-8000-0000000004d1")
(def ^:private g2 #uuid "00000000-0000-4000-8000-0000000004d2")

(def ^:private pr-show
  {:name "S" :editor-type :timeline
   :tracks [{:id t1 :type :track :effects [{:id e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}}]}
            {:id t2 :type :track :curve-of {:effect e7 :key :hue}}
            {:id f1 :type :group :effects [{:id e8 :effect-id :set-hue :enabled? true :params {:hue 180.0}}]
             :items [{:id t3 :type :track :takes [{:id k1 :name "Take 1"}]}]}]
   :items [{:id c1 :type :preset :preset-id :circle :enabled? true :track-id t1
            :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
                       :automation {:x-scale [[0.0 0.55] [4.0 0.7] [8.0 0.55]]}}
                      {:id ez :effect-id :reroute :enabled? true :params {}}]}
           {:id c2 :type :preset :preset-id :circle :enabled? true :track-id t3 :take-id k1
            :timeline/start 0.0 :timeline/duration 8.0
            :effects [{:id e2 :effect-id :scale :enabled? true :params {:x-scale 1.0}}]}
           {:id a3 :type :automation :name "Set Hue · Hue" :param {:effect e7 :key :hue} :track-id t2
            :timeline/start 0.0 :timeline/duration 32.0 :points [[0.0 0.0] [32.0 1.0]]}]})

(defn- pr-hue [cue v]
  (assoc-in cue [:tracks 0 :effects 0 :params :hue] v))

(defn- pr-x-scale [cue v]
  (assoc-in cue [:items 0 :effects 0 :params :x-scale] v))

(defn- pressed [g] {:transaction {:gesture-id g}})

(def ^:private released {})

(defn- pr-close? [expected actual]
  (and (= (count expected) (count actual))
       (every? true? (map (fn [[b v] [b' v']] (and (< (Math/abs (- (double b) (double b'))) 1e-9)
                                                    (< (Math/abs (- (double v) (double v'))) 1e-9)))
                          expected actual))))

(defn- run-points [prec ek] (mapv :points (get-in prec [:runs ek])))

(deftest recorded-effects-test
  (is (= #{e1 e2 e7 e8} (param-recording/recorded-effects pr-show))
      "every clip's top-level effects, main lane and take lane, and every track's and folder's; never a Reroute")
  (is (= #{} (param-recording/recorded-effects {:items [] :tracks []}))))

(deftest records-test
  (let [state {:chains {:shows {:s pr-show}}
               :recording {:settings {:automation-arm? true} :session {:show-id :s}}}]
    (is (true? (param-recording/records? state :s e7)))
    (is (true? (param-recording/records? state :s e1)))
    (is (false? (param-recording/records? state :s ez)) "a zone-stage effect never records")
    (is (false? (param-recording/records? (assoc-in state [:recording :settings :automation-arm?] false) :s e7)) "the arm off")
    (is (false? (param-recording/records? (assoc-in state [:recording :session :stop] {:t 0}) :s e7)) "the session stopping")
    (is (false? (param-recording/records? (assoc-in state [:recording :session] nil) :s e7)) "no session")
    (is (false? (param-recording/records? state :other e7)) "another show")))

(def ^:private hue [e7 :hue])

(defn- pr-ticks
  [steps]
  (:out (reduce (fn [{:keys [prec state out]} {:keys [cue edit history pos start]}]
                  (let [state (if-let [[[e k] g] edit]
                                (param-recording/mark-hand-moves state e [k] (when-not (= :typed g) g))
                                state)
                        prec' (param-recording/touch-step prec cue (get-in state [:recording :session :hand]) history pos start)]
                    {:prec prec' :state state :out (conj out prec')}))
                {:prec nil :state {} :out []}
                steps)))

(deftest touch-samples-test
  (let [hue-cue (fn [v] (pr-hue pr-show v))
        c0 (hue-cue 0.0)
        c90 (hue-cue 90.0)
        c180 (hue-cue 180.0)
        [p0 p1 p2 _ p4 p5] (pr-ticks [{:cue c0 :history released :pos 3.9 :start 0.0}
                                      {:cue c0 :history released :pos 4.0 :start 0.0}
                                      {:cue c90 :edit [hue g1] :history (pressed g1) :pos 4.5 :start 0.0}
                                      {:cue c180 :edit [hue g1] :history (pressed g1) :pos 5.0 :start 0.0}
                                      {:cue c180 :history (pressed g1) :pos 5.5 :start 0.0}
                                      {:cue c180 :history released :pos 6.0 :start 0.0}])]
    (testing "4.0: nothing touched"
      (is (identical? p0 p1) "the same cue, no hand move and no touch: the same runtime")
      (is (empty? (:touches p1)))
      (is (nil? (param-recording/touched p1))))
    (testing "4.5: a press moves Hue to 90: a touch opens, its run starts"
      (is (= [hue] (keys (:touches p2))))
      (is (= g1 (get-in p2 [:touches hue :gesture])))
      (is (= {e7 #{:hue}} (param-recording/touched p2)) "its hand value plays")
      (is (pr-close? [[4.5 0.25]] (first (run-points p2 hue)))))
    (testing "5.0 and 5.5, held: a sample each tick"
      (is (pr-close? [[4.5 0.25] [5.0 0.5] [5.5 0.5]] (first (run-points p4 hue)))))
    (testing "6.0, released: the last sample, the run closed, a3 plays again"
      (is (empty? (:touches p5)))
      (is (nil? (param-recording/touched p5)))
      (is (= 1 (count (get-in p5 [:runs hue]))))
      (is (pr-close? [[4.5 0.25] [5.0 0.5] [5.5 0.5] [6.0 0.5]] (first (run-points p5 hue))))
      (is (false? (:open? (first (get-in p5 [:runs hue])))))
      (is (= 0.0 (:from (first (get-in p5 [:runs hue])))) "the value before the touch"))
    (testing "a visual editor's drag of e1's X scale: each tick of the render state's live edit"
      (let [q (last (pr-ticks (into [{:cue pr-show :history released :pos 9.9 :start 0.0}]
                                    (map (fn [[b v]] {:cue (pr-x-scale pr-show v) :edit [[e1 :x-scale] g2]
                                                      :history (pressed g2) :pos b :start 0.0}))
                                    [[11.0 2.0] [12.0 2.5]])))]
        (is (pr-close? [[11.0 0.7] [12.0 0.75]] (first (run-points q [e1 :x-scale]))))))))

(deftest touch-ends-on-release-test
  (let [[_ _ p2 p3 p4] (pr-ticks [{:cue pr-show :history released :pos 0.0 :start 0.0}
                                  {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 1.0 :start 0.0}
                                  {:cue (pr-hue pr-show 90.0) :history released :pos 2.0 :start 0.0}
                                  {:cue (pr-hue pr-show 90.0) :history (pressed g2) :pos 3.0 :start 0.0}
                                  {:cue (pr-hue pr-show 180.0) :edit [hue g2] :history (pressed g2) :pos 4.0 :start 0.0}])]
    (is (empty? (:touches p2)) "the press that opened it closed")
    (is (empty? (:touches p3)) "a new press with no move opens nothing")
    (is (= g2 (get-in p4 [:touches hue :gesture])) "its first move does")
    (is (= 2 (count (get-in p4 [:runs hue]))) "a second run")
    (is (pr-close? [[4.0 0.5]] (second (run-points p4 hue))))
    (is (= 90.0 (:from (second (get-in p4 [:runs hue])))))))

(deftest undo-and-keyframes-never-read-as-a-touch-test
  (let [kf (assoc-in pr-show [:tracks 0 :effects 0 :keyframe-modulator]
                     {:enabled? true :keyframes [{:position 0.0 :params {:hue 270.0}}]})
        out (pr-ticks [{:cue pr-show :history released :pos 0.0 :start 0.0}
                       {:cue (pr-hue pr-show 90.0) :history released :pos 1.0 :start 0.0}
                       {:cue kf :history released :pos 2.0 :start 0.0}])]
    (is (every? #(empty? (:touches %)) out) "a value an Undo, a Redo or keyframes switched on changed: no hand on it")
    (is (empty? (:runs (last out))) "so nothing is written")))

(deftest a-typed-value-while-another-press-is-open-test
  (let [[_ p1 p2] (pr-ticks [{:cue pr-show :history (pressed g1) :pos 0.0 :start 0.0}
                             {:cue (pr-hue pr-show 270.0) :edit [hue :typed] :history (pressed g1) :pos 1.0 :start 0.0}
                             {:cue (pr-hue pr-show 270.0) :history (pressed g1) :pos 2.0 :start 0.0}])]
    (is (empty? (:touches p1)) "the typed value's touch is one tick, whatever press is open")
    (is (= [{:from 0.0 :points [[1.0 0.75]] :open? false}] (get-in p2 [:runs hue])) "its one point")))

(deftest an-aborted-drag-writes-nothing-test
  (let [[_ _ p2] (pr-ticks [{:cue pr-show :history released :pos 0.0 :start 0.0}
                            {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 1.0 :start 0.0}
                            {:cue pr-show :history {:aborted-gesture g1} :pos 2.0 :start 0.0}])]
    (is (empty? (:touches p2)) "Escape ends the press")
    (is (empty? (get-in p2 [:runs hue])) "and drops what it played, as an aborted gesture leaves no edit")))

(deftest an-undone-move-is-dropped-from-the-pass-test
  (let [[_ _ p2 p3 p4] (pr-ticks [{:cue pr-show :history released :pos 0.0 :start 0.0}
                                  {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 1.0 :start 0.0}
                                  {:cue (pr-hue pr-show 90.0) :history released :pos 2.0 :start 0.0}
                                  {:cue (pr-hue pr-show 90.0) :edit [[e1 :x-scale] :typed] :history released :pos 3.0 :start 0.0}
                                  {:cue pr-show :history {:undone {:moves #{hue} :n 1}} :pos 4.0 :start 0.0}])]
    (is (seq (get-in p2 [:runs hue])))
    (is (seq (get-in p3 [:runs [e1 :x-scale]])))
    (is (nil? (get-in p4 [:runs hue])) "an Undo of the press's step: its move isn't recorded, as Live's")
    (is (seq (get-in p4 [:runs [e1 :x-scale]])) "another key's move stays"))
  (testing "an Undo while the touch is held ends it: the hand value no longer plays"
    (let [[_ p1 p2] (pr-ticks [{:cue pr-show :history released :pos 0.0 :start 0.0}
                               {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 1.0 :start 0.0}
                               {:cue pr-show :history {:undone {:moves #{hue} :n 1}} :pos 2.0 :start 0.0}])]
      (is (= {e7 #{:hue}} (param-recording/touched p1)))
      (is (nil? (param-recording/touched p2)))
      (is (nil? (get-in p2 [:runs hue]))))))

(deftest nothing-records-with-the-arm-off-test
  (let [out (pr-ticks [{:cue nil :edit [hue g1] :history (pressed g1) :pos 1.0 :start 0.0}
                       {:cue nil :history (pressed g1) :pos 2.0 :start 0.0}])]
    (is (every? #(empty? (:touches %)) out) "a nil cue each tick (the arm off): no touch")
    (is (every? #(empty? (:runs %)) out))))

(deftest turning-the-arm-off-ends-a-touch-test
  (let [[_ _ p2 p3] (pr-ticks [{:cue pr-show :history released :pos 0.0 :start 0.0}
                               {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 1.0 :start 0.0}
                               {:cue (pr-hue pr-show 180.0) :edit [hue g1] :history (pressed g1) :pos 2.0 :start 0.0}
                               {:cue nil :history (pressed g1) :pos 3.0 :start 0.0}])]
    (is (seq (:touches p2)))
    (is (empty? (:touches p3)) "the touch ends on that tick")
    (is (nil? (param-recording/touched p3)))
    (is (pr-close? [[1.0 0.25] [2.0 0.5] [3.0 0.5]] (first (run-points p3 hue))) "what it held up to then")
    (is (identical? p3 (param-recording/touch-step p3 nil (:hand p3) (pressed g1) 4.0 0.0)))))

(deftest a-discrete-edit-writes-one-point-test
  (let [[_ p1] (pr-ticks [{:cue pr-show :history released :pos 19.9 :start 0.0}
                          {:cue (pr-hue pr-show 270.0) :edit [hue :typed] :history released :pos 20.0 :start 0.0}])]
    (is (empty? (:touches p1)) "a typed value has no press: one tick")
    (is (= [{:from 0.0 :points [[20.0 0.75]] :open? false}] (get-in p1 [:runs hue])))))

(deftest punch-and-count-in-write-nothing-test
  (let [[_ _ p2 p3] (pr-ticks [{:cue pr-show :history released}
                               {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1)}
                               {:cue (pr-hue pr-show 180.0) :edit [hue g1] :history (pressed g1)}
                               {:cue (pr-hue pr-show 180.0) :history (pressed g1) :pos 8.1 :start 8.0}])]
    (is (= {e7 #{:hue}} (param-recording/touched p2)) "no pass is open: the touch plays its value")
    (is (empty? (:runs p2)) "and records nothing")
    (is (pr-close? [[8.0 0.5] [8.1 0.5]] (first (run-points p3 hue)))
        "a pass opening under the held touch starts its run at the pass's start")))

(deftest closed-runs-test
  (let [[_ _ p2] (pr-ticks [{:cue pr-show :history released :pos 4.0 :start 0.0}
                            {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 4.5 :start 0.0}
                            {:cue (pr-hue pr-show 180.0) :edit [hue g1] :history (pressed g1) :pos 5.0 :start 0.0}])]
    (testing "Stop at 5.5 while touching: the pass closes at 5.5, the run ends there"
      (is (= {hue [{:from 0.0 :points [[4.5 0.25] [5.0 0.5] [5.5 0.5]] :open? false}]}
             (param-recording/closed-runs p2 5.5))))
    (testing "a pass's end before a sample cuts it, the open run ending there"
      (is (= [[4.5 0.25] [4.75 0.25]] (:points (first (get (param-recording/closed-runs p2 4.75) hue)))))))
  (testing "loop [0, 8]: a touch from 6 held past the wrap starts the next pass's run at 0"
    (let [[_ _ q2] (pr-ticks [{:cue pr-show :history released :pos 5.9 :start 0.0}
                              {:cue (pr-hue pr-show 90.0) :edit [hue g1] :history (pressed g1) :pos 6.0 :start 0.0}
                              {:cue (pr-hue pr-show 90.0) :history (pressed g1) :pos 7.9 :start 0.0}])
          pass-1 (param-recording/closed-runs q2 8.0)
          q3 (param-recording/touch-step (assoc q2 :runs {}) (pr-hue pr-show 90.0) (:hand q2) (pressed g1) 0.1 0.0)
          q4 (param-recording/touch-step q3 (pr-hue pr-show 90.0) (:hand q2) released 1.0 0.0)]
      (is (= [[6.0 0.25] [7.9 0.25] [8.0 0.25]] (:points (first (get pass-1 hue)))))
      (is (pr-close? [[0.0 0.25] [0.1 0.25] [1.0 0.25]] (first (run-points q4 hue)))))))

(defn- pr-counting []
  (let [n (atom 0)]
    (fn [] (keyword (str "id" (swap! n inc))))))

(defn- pr-apply [cue ops]
  (reduce model/apply-op (model/normalize-timeline-cue cue) ops))

(defn- pr-points [cue id]
  (:points (some #(when (= id (:id %)) %) (:items cue))))

(defn- pr-envelope [cue]
  (get-in (some #(when (= c1 (:id %)) %) (:items cue)) [:effects 0 :automation :x-scale]))

(deftest pass-writes-table-test
  (testing "(e7 :hue) on a3: thinned, replaced over the run's span"
    (let [ops (param-recording/pass-writes pr-show {[e7 :hue] [{:from 0.0 :points [[4.5 0.25] [5.0 0.5] [5.5 0.5] [6.0 0.5]]}]}
                                           (pr-counting))]
      (is (= [{:op :edit-automation
               :edits [{:op :set-automation-points :clip-id a3 :edit :replace :span [4.5 6.0]
                        :points [[4.5 0.25] [5.0 0.5] [6.0 0.5]]}]}]
             ops))
      (is (pr-close? [[0 0] [4.5 0.140625] [4.5 0.25] [5 0.5] [6 0.5] [6 0.1875] [32 1]]
                     (pr-points (pr-apply pr-show ops) a3)))))
  (testing "no curve for (e7 :hue): one is added at the value before the touch, and holds the value left"
    (let [bare (update pr-show :items #(filterv (fn [i] (not= a3 (:id i))) %))
          ops (param-recording/pass-writes bare {[e7 :hue] [{:from 0.0 :points [[4.5 0.25] [5.0 0.5] [5.5 0.5] [6.0 0.5]]}]}
                                           (pr-counting))
          after (pr-apply bare ops)
          curve (some #(when (= {:effect e7 :key :hue} (:param %)) %) (:items after))]
      (is (= [{:op :add-param-curve :owner-id t1 :effect-instance-id e7 :param-key :hue :value 0.0 :track-id :id2 :clip-id :id1}
              {:op :edit-automation
               :edits [{:op :set-automation-points :clip-id :id1 :edit :draw
                        :points [[4.5 0.0] [4.5 0.25] [5.0 0.5] [6.0 0.5]]}]}]
             ops))
      (is (= :id1 (:id curve)))
      (is (= t2 (:track-id curve)) "on the empty curve track the show had for it")
      (is (= [[0.0 0.0] [4.5 0.0] [4.5 0.25] [5.0 0.5] [6.0 0.5]] (:points curve)))))
  (testing "(e1 :x-scale) on c1, origin 8: own beats; the edge at 4 says what the new point does, so it goes"
    (let [ops (param-recording/pass-writes pr-show {[e1 :x-scale] [{:from 1.0 :points [[10.0 0.6] [12.0 0.7]]}]} (pr-counting))]
      (is (= [{:op :edit-automation
               :edits [{:op :set-envelope :clip-id c1 :effect-instance-id e1 :param-key :x-scale
                        :edit :replace :span [2.0 4.0] :points [[2.0 0.6] [4.0 0.7]]}]}]
             ops))
      (is (pr-close? [[0 0.55] [2 0.625] [2 0.6] [4 0.7] [8 0.55]] (pr-envelope (pr-apply pr-show ops))))))
  (testing "(e1 :x-scale) past c1's end, beats 14-18: only own 6..8 is written"
    (let [ops (param-recording/pass-writes pr-show {[e1 :x-scale] [{:from 1.0 :points [[14.0 0.6] [18.0 0.8]]}]} (pr-counting))]
      (is (= [[6.0 0.6] [8.0 0.7]] (get-in ops [0 :edits 0 :points])))
      (is (= [6.0 8.0] (get-in ops [0 :edits 0 :span])))
      (is (pr-close? [[0 0.55] [4 0.7] [6 0.625] [6 0.6] [8 0.7] [8 0.55]] (pr-envelope (pr-apply pr-show ops))))))
  (testing "one sample [20 .75] for e7: added"
    (let [ops (param-recording/pass-writes pr-show {[e7 :hue] [{:from 0.0 :points [[20.0 0.75]]}]} (pr-counting))]
      (is (= [{:op :edit-automation :edits [{:op :set-automation-points :clip-id a3 :edit :add :point [20.0 0.75]}]}] ops))
      (is (= [[0.0 0.0] [20.0 0.75] [32.0 1.0]] (pr-points (pr-apply pr-show ops) a3)))))
  (testing "a take lane's clip's effect: its envelope, drawn from the value before the touch"
    (let [ops (param-recording/pass-writes pr-show {[e2 :x-scale] [{:from 1.0 :points [[2.0 0.7] [3.0 0.8]]}]} (pr-counting))
          c2' (some #(when (= c2 (:id %)) %) (:items (pr-apply pr-show ops)))]
      (is (= [[2.0 0.6] [2.0 0.7] [3.0 0.8]] (get-in c2' [:effects 0 :automation :x-scale])))))
  (testing "folder F's effect: F's curve"
    (let [ops (param-recording/pass-writes pr-show {[e8 :hue] [{:from 180.0 :points [[1.0 0.75] [2.0 0.25]]}]} (pr-counting))
          after (pr-apply pr-show ops)
          curve (some #(when (= {:effect e8 :key :hue} (:param %)) %) (:items after))]
      (is (= f1 (:owner-id (first ops))))
      (is (= [[0.0 0.5] [1.0 0.5] [1.0 0.75] [2.0 0.25]] (:points curve)))))
  (testing "a touch past its curve's end writes its whole span: the curve that plays there is extended (review P4-01 #1)"
    (let [short (update pr-show :items (fn [items] (mapv #(cond-> % (= a3 (:id %)) (assoc :timeline/duration 16.0 :points [[0.0 0.0] [16.0 1.0]])) items)))
          ops (param-recording/pass-writes short {[e7 :hue] [{:from 0.0 :points [[14.0 0.25] [20.0 0.5]]}]} (pr-counting))
          curve (some #(when (= a3 (:id %)) %) (:items (pr-apply short ops)))]
      (is (= {:op :extend-curve :clip-id a3 :start 14.0 :end 20.0} (first ops)))
      (is (= 20.0 (:timeline/duration curve)))
      (is (pr-close? [[0 0] [14 0.875] [14 0.25] [20 0.5] [20 1.0]] (:points curve))
          "beats 16-20 written, then back to what the curve held there")))
  (testing "a touch before the first curve's start: that curve is extended back, its points kept where they play"
    (let [late (update pr-show :items (fn [items] (mapv #(cond-> % (= a3 (:id %)) (assoc :timeline/start 8.0 :timeline/duration 8.0 :points [[0.0 0.5]])) items)))
          ops (param-recording/pass-writes late {[e7 :hue] [{:from 0.0 :points [[2.0 0.25] [4.0 0.75]]}]} (pr-counting))
          curve (some #(when (= a3 (:id %)) %) (:items (pr-apply late ops)))]
      (is (= [2.0 14.0] [(:timeline/start curve) (:timeline/duration curve)]))
      (is (pr-close? [[0 0.5] [0 0.25] [2 0.75] [2 0.5] [6 0.5]] (:points curve))
          "own beats from 2 now: the old point still at show beat 8")))
  (testing "nothing to write: no op"
    (is (= [] (param-recording/pass-writes pr-show {} (pr-counting))))
    (is (= [] (param-recording/pass-writes pr-show {[ez :reroute] [{:from 0 :points [[1.0 0.5]]}]} (pr-counting))))))
