(ns laser-show.timeline.automation-test
  "Parameter automation's points: their value at a beat, normal form, what an
   effect lets them drive, and an envelope's value through every clip op.
   AUTOMATION_FUZZ_SEED=<seed> one seed, AUTOMATION_FUZZ_SEEDS=<n> 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.test-support.timeline-close :refer [close?]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.frame :as frame]
            [laser-show.animation.param-curves :as curves]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback]
            [laser-show.timeline.replay :as replay])
  (:import [java.util SplittableRandom]))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(deftest normal-envelope-test
  (doseq [[in out] [[{:x-scale [[4.0 0.7] [0.0 0.55]]} {:x-scale [[0.0 0.55] [4.0 0.7]]}]
                    [{:x-scale [[0.0 -0.2] [2.0 1.5]]} {:x-scale [[0.0 0.0] [2.0 1.0]]}]
                    [{:x-scale [[0.0 ##NaN] [2.0 0.5]]} {:x-scale [[2.0 0.5]]}]
                    [{:x-scale [["x" 0.5]] :y-scale [[0.0 0.5]]} {:y-scale [[0.0 0.5]]}]
                    [{:x-scale [[2.0 0.3 :ease-in-out]]} {:x-scale [[2.0 0.3 :ease-in-out]]}]
                    [{:x-scale [[2.0 0.3 :bogus]]} {:x-scale [[2.0 0.3]]}]
                    [{:x-scale [[2.0 0.3] [2.0 0.9]]} {:x-scale [[2.0 0.3] [2.0 0.9]]}]
                    [{:x-scale [[2 1]]} {:x-scale [[2.0 1.0]]}]
                    [{:x-scale []} nil]
                    [{:x-scale [["x" 0.5]]} nil]
                    [{"x-scale" [[0.0 0.5]]} nil]
                    [[[0.0 0.5]] nil]]]
    (is (= out (automation/normal-envelope in)) (pr-str in)))
  (testing "in normal form: itself"
    (let [env {:x-scale env-pts}]
      (is (identical? env (automation/normal-envelope env))))))

(defn- random-value
  [^SplittableRandom rng]
  (case (.nextInt rng 8)
    0 ##NaN
    1 ##Inf
    2 "x"
    3 nil
    4 (- (.nextDouble rng) 0.5)
    (* 1.4 (- (.nextDouble rng) 0.2))))

(defn- random-point
  [^SplittableRandom rng]
  (let [b (if (zero? (.nextInt rng 6)) (random-value rng) (double (/ (.nextInt rng 64) 4.0)))
        v (random-value rng)]
    (case (.nextInt rng 10)
      0 [b v :ease-in-out]
      1 [b v :bogus]
      2 (list b v)
      3 [b]
      4 [b v (random-value rng)]
      5 [b v (- (* 3.0 (.nextDouble rng)) 1.5)]
      6 [(.nextInt rng 16) (.nextInt rng 2)]
      7 [b v :step]
      [b v])))

(defn- normal-form-failure
  [pts]
  (let [env (automation/normal-envelope {:x-scale pts})
        out (:x-scale env)]
    (cond
      (and env (empty? out)) {:why "an empty key is kept"}
      (not (every? #(and (vector? %) (curves/finite-point? %)) out)) {:why "a point isn't two finite numbers"}
      (not (every? #(<= 0.0 (double (nth % 1)) 1.0) out)) {:why "a value is outside 0..1"}
      (not (or (empty? out) (apply <= (map #(double (nth % 0)) out)))) {:why "beats aren't ascending"}
      (not (identical? env (automation/normal-envelope env))) {:why "not idempotent"})))

(deftest points-in-normal-form-are-kept-as-they-are-test
  (doseq [seed (walk/seeds "AUTOMATION_FUZZ" [20261228 5 611])
          :let [rng (SplittableRandom. (long seed))]
          _ (range 400)
          :let [made (vec (repeatedly (.nextInt rng 5) #(random-point rng)))
                pts (if (.nextBoolean rng) made (automation/normal-points made))
                rebuilt (automation/normal-points (apply list pts))
                out (automation/normal-points pts)
                why (str "AUTOMATION_FUZZ_SEED=" seed " " (pr-str pts))]]
    (is (= rebuilt out) (str why ": a vector and a list of the same points have one normal form"))
    (is (= (and (= rebuilt pts) (every? vector? pts)) (identical? pts out)) (str why ": itself when nothing changes"))))

(defn- random-edit
  [^SplittableRandom rng]
  (let [beat #(- (/ (.nextInt rng 48) 4.0) 2.0)
        lo (beat)
        span [lo (+ lo (/ (.nextInt rng 24) 4.0))]]
    (case (.nextInt rng 4)
      0 {:edit :replace :span span :points (vec (repeatedly (.nextInt rng 3) (fn [] [(beat) (random-value rng)])))}
      1 {:edit :move-span :span span :by [(- (/ (.nextInt rng 24) 4.0) 3.0) (- (.nextDouble rng) 0.5)] :edges? (.nextBoolean rng)}
      2 {:edit :move :index (.nextInt rng 5) :point [(beat) (.nextDouble rng)]}
      {:edit :add :point [(beat) (.nextDouble rng)]})))

(defn- edits-failure
  [[pts edits]]
  (let [normal (:x-scale (automation/normal-envelope {:x-scale pts}) [])
        out (reduce #(automation/edit-points %1 %2 [0.0 8.0]) normal edits)]
    (when (seq out)
      (normal-form-failure out))))

(deftest envelope-normal-form-property-test
  (doseq [seed (walk/seeds "AUTOMATION_FUZZ" [20261210 11 977])
          :let [rng (SplittableRandom. (long seed))]
          _ (range 200)
          :let [pts (vec (repeatedly (.nextInt rng 7) #(random-point rng)))
                failure (normal-form-failure pts)
                edits (vec (repeatedly (inc (.nextInt rng 3)) #(random-edit rng)))
                edited (edits-failure [pts edits])]]
    (is (nil? failure)
        (str "AUTOMATION_FUZZ_SEED=" seed " " (:why failure) ": " (pr-str pts)
             " shrunk: " (pr-str (:steps (walk/shrink pts normal-form-failure)))))
    (is (nil? edited)
        (str "AUTOMATION_FUZZ_SEED=" seed " after edits " (:why edited) ": " (pr-str pts)
             " shrunk: " (pr-str (:steps (walk/shrink edits #(edits-failure [pts %]))))))))

(deftest automatable-params-test
  (is (= [{:key :x-scale :label "X Scale"} {:key :y-scale :label "Y Scale"}]
         (effects/automatable-params (effects/get-effect :scale)))
      "number params with both bounds; :uniform? (a flag) isn't one")
  (is (= #{:kpps :fps} (set (map :key (effects/automatable-params (effects/get-effect :decimate))))))
  (is (= [] (effects/automatable-params (effects/get-effect :reroute))) "a zone-stage effect: none"))

(def ^:private t1 #uuid "00000000-0000-4000-8000-0000000a0001")
(def ^:private c1 #uuid "00000000-0000-4000-8000-0000000a00c1")
(def ^:private e1 #uuid "00000000-0000-4000-8000-0000000a00e1")

(defn- show
  ([] (show env-pts))
  ([pts]
   (model/normalize-timeline-cue
    {:editor-type :timeline
     :tracks [{:id t1 :type :track :name "Track 1"}]
     :items [{:id c1 :type :preset :preset-id :circle :track-id t1 :enabled? true :params {}
              :timeline/start 8.0 :timeline/duration 8.0
              :effects [{:id e1 :effect-id :scale :enabled? true :params {:x-scale 1.0 :y-scale 1.0}
                         :automation {:x-scale pts}}]}]})))

(defn- x-scale-at
  [cue beat]
  (let [beat (double beat)
        clip (first (filter #(and (= :preset (:type %)) (nil? (:take-id %)) (model/active-at? % beat)) (:items cue)))
        ctx (playback/clip-timing-ctx {:effective-beats beat :accumulated-beats beat :time-ms 0.0 :bpm 120.0} clip 120.0)]
    (/ (frame/x (effects/apply-effect-chain (frame/from-vectors [[0.1 0.0 1.0 1.0 1.0]]) {:effects (:effects clip)} ctx) 0) 0.1)))

(deftest split-and-trim-keep-an-envelope-in-place-test
  (let [cue (show)
        op (fn [c o] (model/apply-op c o))
        clips (fn [c] (filterv #(= :preset (:type %)) (:items c)))]
    (doseq [[beat v] [[8 0.5] [10 1.25] [12 2.0] [15 0.875]]]
      (is (close? v (x-scale-at cue beat)) (str "as drawn, at " beat)))
    (testing "split at 12: both halves, the right one at own 4 with the same points"
      (let [split (op cue {:op :split-clips :clip-ids #{c1} :at 12.0})
            [l r] (sort-by :timeline/start (clips split))]
        (is (= 2 (count (clips split))))
        (is (= 4.0 (:timeline/offset r)))
        (is (not= e1 (get-in r [:effects 0 :id])) "the right half's effect has a fresh id")
        (is (= env-pts (get-in l [:effects 0 :automation :x-scale]) (get-in r [:effects 0 :automation :x-scale])))
        (is (close? 1.25 (x-scale-at split 10)))
        (is (close? 0.875 (x-scale-at split 15)))))
    (testing "trim start to 10: own 2 there"
      (is (close? 1.25 (x-scale-at (op cue {:op :trim-start :clip-ids #{c1} :anchor-id c1 :to 10.0}) 10))))
    (testing "trim end to 12 and back keeps the hidden point"
      (let [back (-> cue (op {:op :trim-end :clip-ids #{c1} :anchor-id c1 :to 12.0}) (op {:op :trim-end :clip-ids #{c1} :anchor-id c1 :to 16.0}))]
        (is (= env-pts (get-in (first (clips back)) [:effects 0 :automation :x-scale])))
        (is (close? 0.875 (x-scale-at back 15)))))
    (testing "trim end to 20: the last value held, never snapping back inside the clip"
      (is (close? 0.5 (x-scale-at (op cue {:op :trim-end :clip-ids #{c1} :anchor-id c1 :to 20.0}) 19))))
    (testing "moved by 4"
      (is (close? 1.25 (x-scale-at (op cue {:op :move-clips :clip-ids #{c1} :delta 4.0}) 14))))
    (testing "a duplicate plays as its source at the same own beat, with fresh effect ids"
      (let [dup (op cue {:op :duplicate-clips :clip-ids #{c1}})
            copy (last (sort-by :timeline/start (clips dup)))]
        (is (= 16.0 (:timeline/start copy)))
        (is (not= e1 (get-in copy [:effects 0 :id])))
        (is (close? 1.25 (x-scale-at dup 18)))))
    (testing "recorded over onto a take, then comped and copied back to the main lane"
      (let [taken (model/apply-op cue {:op :add-take :track-id t1 :take {:id :k1 :span [0.0 32.0] :mode :replace :items [(first (clips cue))]}})
            kept (some #(when (= "Kept 1" (:name %)) (:id %)) (:takes (model/find-track (:tracks taken) t1)))
            lane-copy (first (filter #(and (nil? (:take-id %)) (:take/source %)) (clips taken)))]
        (is (some? lane-copy) "the main lane holds a copy of the take's clip")
        (is (not= e1 (get-in lane-copy [:effects 0 :id])) "with fresh effect ids")
        (is (= env-pts (get-in lane-copy [:effects 0 :automation :x-scale])) "and the same points")
        (doseq [[beat v] [[10 1.25] [12 2.0] [15 0.875]]]
          (is (close? v (x-scale-at taken beat)) (str "the take's copy at " beat)))
        (let [comped (op taken {:op :comp :track-id t1 :take-id kept :start 10.0 :end 14.0})]
          (doseq [[beat v] [[10 1.25] [12 2.0] [15 0.875]]]
            (is (close? v (x-scale-at comped beat)) (str "Kept 1 comped over [10, 14), at " beat))))
        (let [copied (op taken {:op :comp :track-id t1 :take-id kept :start 8.0 :end 16.0})]
          (is (close? 2.0 (x-scale-at copied 12)) "Copy to Main Lane of Kept 1's clip"))))
    (testing "one point: the whole clip"
      (let [one (show [[2.0 0.7]])]
        (is (every? #(close? 2.0 (x-scale-at one %)) [8 10 15.9]))))))

(deftest automation-off-normal-form-test
  (let [fx (fn [off] {:id :e1 :effect-id :scale :automation-off off})
        off-of (fn [item] (get-in item [:effects 0 :automation-off] ::none))]
    (doseq [[in out] [[#{:x-scale} #{:x-scale}] [[:x-scale :x-scale] #{:x-scale}] [#{:x-scale "y" 3} #{:x-scale}]
                      [5 ::none] ["x" ::none] [{:x-scale true} ::none] [#{} ::none] [[7] ::none] [nil ::none]]]
      (is (= out (off-of (automation/normal-item {:id :c1 :effects [(fx in)]}))) (pr-str in)))
    (testing "a track's effects, a folder's tracks', and in effect groups"
      (let [folder {:id :f :type :group :items [{:id :t :type :track :effects [(fx 5)]}]
                    :effects [{:id :g :type :group :items [(fx "x")]}]}
            out (automation/normal-item folder)]
        (is (= ::none (get-in out [:items 0 :effects 0 :automation-off] ::none)))
        (is (= ::none (get-in out [:effects 0 :items 0 :automation-off] ::none)))))
    (testing "in normal form: itself"
      (let [item {:id :c1 :effects [(fx #{:x-scale})]}]
        (is (identical? item (automation/normal-item item)))))))

(deftest static-value-test
  (let [spec {:key :x-scale :type :float :default 1.0 :min -5.0 :max 5.0}
        fx (fn [p & {:as more}] (merge {:id :e1 :effect-id :scale :params {:x-scale p}} more))]
    (is (= 2.0 (automation/static-value (fx 2.0) :x-scale spec)))
    (is (= 1.25 (automation/static-value (fx {:type :sine :min 0.5 :max 2.0}) :x-scale spec)) "a modulator's mid-point")
    (is (= 1.5 (automation/static-value (fx {:type :sine :min 0.5 :max 2.0 :value 1.5}) :x-scale spec)) "or its own value")
    (is (= 3.0 (automation/static-value (fx 2.0 :keyframe-modulator {:enabled? true :keyframes [{:position 0.0 :params {:x-scale 3.0}}]})
                                        :x-scale spec))
        "keyframes on: the first one's")
    (doseq [bad [##NaN ##Inf "7" nil]]
      (is (= 1.0 (automation/static-value (fx bad) :x-scale spec)) (str (pr-str bad) ": the default")))))

(deftest draw-edit-replaces-the-dragged-beats-test
  (let [pts [[0.0 0.1] [2.0 0.2] [3.0 0.3] [6.0 0.6]]
        draw (fn [drawn window] (automation/edit-points pts {:edit :draw :points drawn} window))]
    (is (= [[0.0 0.1] [1.5 0.9] [4.0 0.5] [6.0 0.6]] (draw [[1.5 0.9] [4.0 0.5]] [0.0 8.0]))
        "the points from its first beat to its last go; those outside stay")
    (is (= [[0.0 0.1] [2.0 0.2] [3.0 0.3] [5.0 1.0] [6.0 0.6]] (draw [[5.0 1.4]] [0.0 8.0]))
        "one point drawn: it goes in, its value clamped")
    (is (= [[0.0 0.1] [2.0 0.2] [3.0 0.3] [6.0 0.5] [7.0 0.4]] (draw [[-1.0 0.2] [6.0 0.5] [7.0 0.4] [9.0 0.1]] [5.0 8.0]))
        "what is drawn outside the window is dropped first")
    (doseq [[why drawn] [["nothing drawn" []] ["all outside" [[9.0 0.5]]] ["a NaN" [[1.0 ##NaN]]] ["not points" :x]]]
      (is (identical? pts (draw drawn [0.0 8.0])) why))
    (is (= "Draw Automation" (model/op-label {:op :set-envelope :edit :draw})))))

(defn- rounded [pts] (mapv (fn [p] (mapv #(/ (Math/round (* 1e6 (double %))) 1e6) p)) pts))

(deftest replace-edit-keeps-the-outside-test
  (let [replace (fn [span pts] (automation/edit-points env-pts {:edit :replace :span span :points pts} [0.0 8.0]))]
    (testing "Delete: the points in the span go, and its edges keep the curve's values"
      (is (= [[0.0 0.55] [1.0 0.5875] [3.0 0.6625] [4.0 0.7] [8.0 0.55]] (rounded (replace [1.0 3.0] []))))
      (is (= [[0.0 0.55] [2.0 0.625] [6.0 0.625] [8.0 0.55]] (rounded (replace [2.0 6.0] []))))
      (is (= [[0.0 0.55] [8.0 0.55]] (rounded (replace [-4.0 12.0] []))) "clipped to the window, whose points at its edges stay"))
    (testing "points go in between the edges"
      (is (= [[0.0 0.55] [2.0 0.625] [3.0 0.9] [6.0 0.625] [8.0 0.55]] (rounded (replace [2.0 6.0] [[3.0 0.9]]))))
      (is (= [[0.0 0.55] [2.0 0.625] [4.0 0.1] [6.0 0.625] [8.0 0.55]] (rounded (replace [2.0 6.0] [[2.0 0.625] [4.0 0.1]])))
          "a new point that says what the edge would: no second point there")
      (is (= [[0.0 0.55] [2.0 0.625] [5.0 1.0] [6.0 0.625] [8.0 0.55]] (rounded (replace [2.0 6.0] [[1.0 0.3] [5.0 1.4] [7.0 0.2]])))
          "what is outside the span is dropped, a value above 1 is 1")
      (is (= [[0.0 0.55] [2.0 0.625] [2.0 0.6] [4.0 0.7] [8.0 0.55]] (rounded (replace [2.0 4.0] [[2.0 0.6] [4.0 0.7]])))
          "a new point at an edge the same as the point there goes in once")
      (is (= [[0.0 0.55] [1.0 0.2] [4.0 0.7] [8.0 0.55]]
             (rounded (automation/edit-points env-pts {:edit :replace :span [0.0 4.0] :points [[0.0 0.55] [1.0 0.2]]} [0.0 8.0])))
          "and at the left edge"))
    (testing "nothing outside the span changes"
      (let [after (replace [1.5 5.5] [[3.0 0.0]])]
        (doseq [b [0.0 0.5 1.0 1.5 5.5 6.0 7.0 8.0 9.0]]
          (is (close? (curves/value-at env-pts b) (curves/value-at after b)) (str "beat " b)))))
    (testing "an empty lane gets what goes in"
      (is (= [[3.0 0.5]] (automation/edit-points [] {:edit :replace :span [2.0 6.0] :points [[3.0 0.5]]} [0.0 8.0]))))
    (doseq [[why span pts] [["an empty span" [3.0 3.0] []]
                            ["a span out of the window" [9.0 12.0] []]
                            ["a NaN" [1.0 ##NaN] []]
                            ["a bad point" [1.0 3.0] [[2.0 ##NaN]]]
                            ["not points" [1.0 3.0] :x]]]
      (is (identical? env-pts (replace span pts)) why))
    (is (identical? [] (automation/edit-points [] {:edit :replace :span [2.0 6.0] :points []} [0.0 8.0])))
    (is (= "Delete Automation" (model/op-label {:op :set-envelope :edit :replace :points []})))
    (is (= "Edit Automation" (model/op-label {:op :set-track-envelope :edit :replace :points [[0.0 0.5]]})))
    (is (= "Edit Automation" (model/op-label {:op :set-master-envelope :edit :replace :points [[0.0 0.5]]})))))

(deftest crossed-points-test
  (let [crossed (fn [span db window] (filterv #(#'automation/crossed? [% 0.5] span db window) (range 0.0 8.5 0.5)))]
    (doseq [[span db window expected why]
            [[[2.0 4.0] 3.0 [0.0 8.0] [4.5 5.0 5.5 6.0 6.5] "later: what it passed over and what it landed on, not its ends"]
             [[2.0 4.0] 1.0 [0.0 8.0] [3.5 4.0 4.5] "later by less than its length"]
             [[4.0 6.0] -3.0 [0.0 8.0] [1.5 2.0 2.5 3.0 3.5] "earlier"]
             [[4.0 6.0] -1.0 [0.0 8.0] [3.5 4.0 4.5] "earlier by less than its length"]
             [[2.0 2.0] 3.0 [0.0 8.0] [2.5 3.0 3.5 4.0 4.5] "one point: between where it was and where it is"]
             [[2.0 2.0] 0.0 [0.0 8.0] [] "one point, in value only"]
             [[2.0 4.0] 3.0 [0.0 5.0] [4.5 5.0] "none outside the window"]
             [[4.0 6.0] -3.0 [2.0 8.0] [2.0 2.5 3.0 3.5] "none before it"]]]
      (is (= expected (crossed span db window)) why))))

(deftest move-span-edit-test
  (let [move (fn [o] (automation/edit-points env-pts (assoc o :edit :move-span) [0.0 8.0]))]
    (testing "a segment, a time selection and selected points, moved in value"
      (is (= [[0.0 0.75] [4.0 0.9] [8.0 0.55]] (rounded (move {:span [0.0 4.0] :by [0.0 0.2]}))) "a segment")
      (is (= [[0.0 0.55] [1.0 0.5875] [1.0 0.6875] [3.0 0.7625] [3.0 0.6625] [4.0 0.7] [8.0 0.55]]
             (rounded (move {:span [1.0 3.0] :by [0.0 0.1] :edges? true})))
          "inside a time selection: a jump at each edge, and the block moves")
      (is (= [[0.0 0.55] [4.0 0.8] [8.0 0.65]] (rounded (move {:span [3.0 8.0] :by [0.0 0.1]})))
          "the points of a selection"))
    (testing "in time"
      (is (= [[1.0 0.55] [5.0 0.7] [8.0 0.55]] (rounded (move {:span [0.0 4.0] :by [1.0 0.0]}))))
      (is (= [[5.0 0.55] [8.0 0.7]] (rounded (move {:span [0.0 4.0] :by [5.0 0.0]})))
          "past the window's end: clamped there, and the point it ran over goes")
      (is (= [[0.0 0.55] [1.0 0.5875] [2.0 0.5875] [4.0 0.6625] [4.0 0.7] [8.0 0.55]]
             (rounded (move {:span [1.0 3.0] :by [1.0 0.0] :edges? true})))
          "a block moved later leaves its start edge and runs over its end edge"))
    (is (= [[0.0 1.0] [4.0 1.0] [8.0 0.55]] (rounded (move {:span [0.0 4.0] :by [0.0 0.5]}))) "values stay in 0..1")
    (testing "a hidden point outside the window never moves or goes"
      (let [pts [[-2.0 0.1] [0.0 0.55] [4.0 0.7] [10.0 0.2]]]
        (is (= [[-2.0 0.1] [6.0 0.55] [8.0 0.7] [10.0 0.2]]
               (rounded (automation/edit-points pts {:edit :move-span :span [-4.0 4.0] :by [6.0 0.0]} [0.0 8.0]))))))
    (doseq [[why o] [["no point in the span" {:span [1.0 3.0] :by [0.0 0.1]}]
                     ["no move" {:span [0.0 4.0] :by [0.0 0.0]}]
                     ["a NaN" {:span [0.0 4.0] :by [##NaN 0.1]}]
                     ["no :by" {:span [0.0 4.0]}]]]
      (is (identical? env-pts (move o)) why))
    (is (= "Move Automation" (model/op-label {:op :set-envelope :edit :move-span})))))

(deftest simplify-edit-thins-straight-runs-test
  (let [simplify (fn [pts span & {:as more}]
                   (automation/edit-points pts (merge {:edit :simplify :span span :epsilon 0.02} more) [0.0 100.0]))
        line [[0.0 0.0] [1.0 0.25] [2.0 0.5] [3.0 0.75] [4.0 1.0]]]
    (is (= [[0.0 0.0] [4.0 1.0]] (simplify line [0.0 4.0])))
    (is (= [[0.0 0.0] [1.0 0.25] [3.0 0.75] [4.0 1.0]] (simplify line [1.0 3.0])) "only inside the span")
    (testing "a shaped point, and the one its segment ends on, stay as they are"
      (is (= [[0.0 0.0 0.5] [1.0 0.25] [4.0 1.0]] (simplify (assoc-in line [0 2] 0.5) [0.0 4.0])))
      (is (= [[0.0 0.0] [2.0 0.5 :step] [3.0 0.75] [4.0 1.0]] (simplify (assoc-in line [2 2] :step) [0.0 4.0])))
      (is (= [[0.0 0.0] [4.0 1.0 0.5] [8.0 0.0]]
             (simplify [[0.0 0.0] [2.0 0.5] [4.0 1.0 0.5] [8.0 0.0]] [0.0 8.0]))))
    (testing "a jump stays, and no point is added"
      (is (= [[4.0 0.0] [4.0 0.5] [6.0 0.5]] (simplify [[4.0 0.0] [4.0 0.5] [5.0 0.5] [6.0 0.5]] [4.0 6.0]))))
    (testing "nothing to thin, or nothing to thin by: the points themselves"
      (doseq [[why pts o] [["thin already" [[0.0 0.0] [2.0 1.0] [4.0 0.0]] {}]
                           ["no span" line {:span nil}] ["backwards" line {:span [4.0 0.0]}]
                           ["a NaN epsilon" line {:epsilon ##NaN}] ["no epsilon" line {:epsilon nil}]]]
        (is (identical? pts (automation/edit-points pts (merge {:edit :simplify :span [0.0 4.0] :epsilon 0.02} o) [0.0 100.0])) why)))
    (is (= "Simplify Automation" (model/op-label {:op :set-master-envelope :edit :simplify})))))

(deftest simplify-stays-within-epsilon-test
  (let [rng (SplittableRandom. 20261225)]
    (dotimes [trial 60]
      (let [pts (mapv (fn [i]
                        (let [p [(* 0.25 i) (.nextDouble rng)]]
                          (case (.nextInt rng 8) 0 (conj p :step) 1 (conj p (- (.nextDouble rng) 0.5)) p)))
                      (range 40))
            out (automation/edit-points pts {:edit :simplify :span [1.0 8.0] :epsilon 0.1} [0.0 10.0])]
        (is (every? (set pts) out) (str "trial " trial ": only its own points"))
        (is (= (filter #(= 3 (count %)) pts) (filter #(= 3 (count %)) out)) (str "trial " trial ": every shaped point"))
        (is (every? (fn [i] (let [b (* 0.05 i)] (< (Math/abs (- (curves/value-at pts b) (curves/value-at out b))) (+ 0.1 1e-9))))
                    (range 200))
            (str "trial " trial))))))

(deftest move-across-a-neighbour-removes-it-test
  (let [move (fn [i p] (automation/edit-points env-pts {:edit :move :index i :point p} [0.0 8.0]))]
    (is (= [[0.0 0.55] [8.0 0.7]] (move 1 [9.0 0.7])) "to own 9: the window's end, over point 2, which goes")
    (is (= [[0.0 0.55] [8.0 0.7] [8.0 0.55]] (move 1 [8.0 0.7])) "onto its neighbour's beat: a jump, both kept")
    (is (= [[0.0 0.3] [8.0 0.55]] (move 1 [-1.0 0.3])) "back over point 0, to the window's start")
    (is (= [[0.0 0.55] [2.0 0.9] [8.0 0.55]] (move 1 [2.0 0.9])) "between its neighbours: only it moves")
    (testing "a hidden point outside the window stays"
      (is (= [[-2.0 0.1] [0.0 0.2] [8.0 0.55]]
             (automation/edit-points [[-2.0 0.1] [0.0 0.55] [4.0 0.7] [8.0 0.55]] {:edit :move :index 2 :point [-3.0 0.2]} [0.0 8.0]))))))

(def ^:private e7 #uuid "00000000-0000-4000-8000-0000000a00e7")

(deftest param-value-at-a-show-beat-test
  (let [items [{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
                :effects [{:id e1 :effect-id :scale :params {} :automation {:x-scale env-pts}}]}]
        tracks [{:id t1 :type :track
                 :effects [{:id e7 :effect-id :set-hue :params {:hue 0.0}
                            :automation {:hue [[0.0 0.0] [32.0 1.0] [40.0 0.5]]}}]}]]
    (testing "a clip envelope, read at the clip's own beat while the clip covers the beat"
      (doseq [[beat v] [[8 0.55] [10 0.625] [12 0.7] [15 0.5875]]]
        (is (close? v (automation/param-value-at items tracks e1 :x-scale beat)) (str "beat " beat)))
      (is (nil? (automation/param-value-at items tracks e1 :x-scale 7.9)) "before the clip: nothing plays")
      (is (nil? (automation/param-value-at items tracks e1 :x-scale 16.0)) "after it")
      (is (nil? (automation/param-value-at items tracks e1 :y-scale 10.0)) "a key with no envelope"))
    (testing "an inline track envelope, read at the show beat"
      (doseq [[beat v] [[0 0.0] [8 0.25] [32 1.0] [40 0.5] [100 0.5]]]
        (is (close? v (automation/param-value-at items tracks e7 :hue beat)) (str "beat " beat))))
    (is (nil? (automation/param-value-at items tracks :nope :hue 8.0)) "an effect nothing automates")
    (testing "a muted track's or folder's envelope doesn't play, so it reads as none, as the render has it"
      (let [muted (assoc-in tracks [0 :muted?] true)
            in-folder [{:id :f :type :group :muted? true :items tracks}]]
        (doseq [ts [muted in-folder]]
          (is (nil? (automation/param-value-at items ts e7 :hue 8.0)))
          (is (nil? (replay/param-index {:tracks ts}))))
        (is (close? 0.25 (automation/param-value-at items [{:id :f :type :group :items tracks}] e7 :hue 8.0)))))))

(def ^:private override-cue
  {:editor-type :timeline
   :tracks [{:id t1 :type :track :effects [{:id e7 :effect-id :set-hue :params {:hue 0.0}
                                            :automation {:hue [[0.0 0.0]]}}]}]
   :items [{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id e1 :effect-id :scale :params {:x-scale 1.0 :y-scale 1.0}
                       :automation {:x-scale env-pts}}]}]})

(defn- off-of [cue] (automation/off-keys cue))

(deftest override-on-edit-test
  (testing "an automated key edited by hand is overridden"
    (let [x (automation/override-on-edit override-cue e1 [:x-scale])]
      (is (= #{[e1 :x-scale]} (off-of x)) "X scale's envelope")
      (is (= env-pts (get-in x [:items 0 :effects 0 :automation :x-scale])) "the envelope is kept")
      (is (= #{[e7 :hue]} (off-of (automation/override-on-edit override-cue e7 [:hue]))) "a track curve's")
      (is (identical? override-cue (automation/override-on-edit override-cue e1 [:y-scale])) "Y scale isn't automated")
      (is (identical? x (automation/override-on-edit x e1 [:x-scale])) "off already")))
  (testing "override-edited overrides what the edit changed"
    (let [after (assoc-in override-cue [:items 0 :effects 0 :params :x-scale] 2.0)]
      (is (= #{[e1 :x-scale]} (off-of (automation/override-edited override-cue after e1)))))
    (let [after (assoc-in override-cue [:tracks 0 :effects 0 :params :hue] {:type :sine :min 0.0 :max 360.0})]
      (is (= #{[e7 :hue]} (off-of (automation/override-edited override-cue after e7))) "∿ on"))
    (is (identical? override-cue (automation/override-edited override-cue override-cue e1)) "nothing changed"))
  (testing "Re-Enable"
    (let [both (-> override-cue (automation/override-on-edit e1 [:x-scale]) (automation/override-on-edit e7 [:hue]))]
      (is (= #{[e7 :hue]} (off-of (automation/re-enabled both e1 :x-scale))))
      (is (nil? (get-in (automation/re-enabled both e1 :x-scale) [:items 0 :effects 0 :automation-off])) "an empty set goes")
      (is (= #{} (off-of (automation/all-re-enabled both))))
      (is (identical? override-cue (automation/all-re-enabled override-cue)))))
  (testing "normal form drops an off key nothing automates any more"
    (let [off (automation/override-on-edit override-cue e1 [:x-scale])
          gone (update-in off [:items 0 :effects 0] dissoc :automation)]
      (is (= #{} (off-of (automation/without-stale-off gone))))
      (is (identical? off (automation/without-stale-off off)))
      (doseq [[why item] [["in an effect group" {:effects [{:type :group :items [{:id e1 :automation-off #{:x-scale}}]}]}]
                          ["on a group clip's child" {:type :group :items [{:effects [{:id e1 :automation-off #{:x-scale}}]}]}]]]
        (is (= #{} (off-of (automation/without-stale-off {:items [item]}))) why)
        (is (= #{} (off-of (automation/without-stale-off {:tracks [item]}))) (str why ", in :tracks"))))))

(deftest master-automation-is-in-normal-form-test
  (let [master {:automation {:slider-1 [[0.0 "x"] [##NaN 0.2] [4.0 1.4] [2.0 0.5]]
                             :slider-9 [[0.0 0.5]]}}]
    (is (= {:automation {:slider-1 [[2.0 0.5] [4.0 1.0]]}} (automation/normal-master master))
        "finite, sorted, clamped, valid slots only")
    (let [ok {:automation {:slider-1 [[0.0 1.0] [8.0 0.5]]}}]
      (is (identical? ok (automation/normal-master ok))))))

(deftest a-group-clips-child-envelope-is-overridden-test
  (let [child {:id :child :type :preset :preset-id :square :enabled? true
               :effects [{:id :ce :effect-id :scale :params {:x-scale 1.0} :automation {:x-scale [[0.0 0.6]]}}]}
        cue {:editor-type :timeline :tracks [{:id t1 :type :track}]
             :items [{:id :g :type :group :track-id t1 :timeline/start 0.0 :timeline/duration 8.0 :effects [] :items [child]}]}
        edited (assoc-in cue [:items 0 :items 0 :effects 0 :params :x-scale] 2.0)]
    (is (= #{[:ce :x-scale]} (automation/automated-keys (:items cue) (:tracks cue))) "a child's envelope plays (C-4.2), so it counts")
    (is (= #{[:ce :x-scale]} (off-of (automation/override-edited cue edited :ce))))))

(def ^:private lane-cue
  {:editor-type :timeline
   :tracks [{:id :t1 :type :track
             :effects [{:id :e7 :effect-id :set-hue :enabled? true :params {:hue 0.0}
                        :automation {:hue [[0.0 0.2] [12.0 0.6]]}}]}]
   :master {:automation {:slider-1 [[0.0 1.0] [8.0 0.5]]}}
   :items [{:id :c1 :type :preset :preset-id :circle :track-id :t1 :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id :e1 :effect-id :scale :enabled? true :params {:x-scale 1.0} :automation {:x-scale env-pts}}]}]})

(deftest lane-targets-test
  (let [env (automation/envelope-lane :c1 :e1 :x-scale)
        track-lane (automation/track-envelope-lane :t1 :e7 :hue)
        master-lane (automation/master-envelope-lane :slider-1)]
    (is (= [:envelope :c1 :e1 :x-scale] env))
    (is (= [:track-envelope :t1 :e7 :hue] track-lane))
    (is (= [:master-envelope :slider-1] master-lane))
    (is (= {:op {:op :set-envelope :clip-id :c1 :effect-instance-id :e1 :param-key :x-scale}
            :origin 8.0 :points env-pts :lit [8.0 16.0]}
           (automation/lane-target lane-cue env)))
    (is (= {:op {:op :set-track-envelope :track-id :t1 :effect-instance-id :e7 :param-key :hue}
            :origin 0.0 :points [[0.0 0.2] [12.0 0.6]] :lit [0.0 Double/POSITIVE_INFINITY]}
           (automation/lane-target lane-cue track-lane)))
    (is (= {:op {:op :set-master-envelope :slot :slider-1}
            :origin 0.0 :points [[0.0 1.0] [8.0 0.5]] :lit [0.0 Double/POSITIVE_INFINITY]}
           (automation/lane-target lane-cue master-lane)))
    (is (nil? (automation/lane-target lane-cue (automation/envelope-lane :c1 :gone :x-scale))))
    (is (= [[0.0 4.0]] (mapv :span (automation/lane-targets lane-cue env 8.0 12.0))) "an envelope's span, own beats")
    (is (= [[6.0 14.0]] (mapv :span (automation/lane-targets lane-cue track-lane 6.0 14.0))) "a track envelope's span, show beats")
    (is (= [[2.0 6.0]] (mapv :span (automation/lane-targets lane-cue master-lane 2.0 6.0))) "a master envelope's span, show beats")
    (is (= [] (automation/lane-targets lane-cue :t1 9.0 11.0)) "no envelope lane there")))

(deftest an-edit-keeps-the-shape-after-its-span-test
  (doseq [shape [:step -0.9 0.9]
          [label edit] {"replace" {:edit :replace :span [8.0 16.0] :points [[8.0 0.4] [16.0 0.4]]}
                        "delete" {:edit :replace :span [8.0 16.0] :points []}
                        "move" {:edit :move-span :span [8.0 16.0] :by [0.0 0.1] :edges? true}}
          :let [old [[0.0 1.0 shape] [32.0 0.0]]
                new (automation/edit-points old edit [0.0 64.0])]
          beat (concat (range 0.0 8.0 0.5) (range 16.0 32.0 0.25))]
    (is (< (Math/abs (- (curves/value-at old beat) (curves/value-at new beat))) 0.006) (str label " " shape " at " beat))))

(deftest automation-shape-and-curve-edits-test
  (let [pts [[0.0 0.0] [4.0 1.0]]
        curved (automation/edit-points pts {:edit :curve :segment 0 :tension 0.6} [0.0 8.0])
        straight (automation/edit-points curved {:edit :curve :segment 0 :tension 0.0} [0.0 8.0])
        sine (automation/edit-points [] {:edit :insert-shape :shape :sine :span [0.0 4.0] :cycles 1} [0.0 8.0])
        cleared (automation/edit-points sine {:edit :clear} [0.0 8.0])]
    (is (= 0.6 (nth (first curved) 2)))
    (is (= 2 (count (first straight))))
    (is (= [[0.0 0.0] [1.0 0.5] [2.0 1.0] [3.0 0.5] [4.0 0.0]]
           (mapv (fn [[b v]] [b (/ (Math/round (* 1e6 (double v))) 1e6)]) (filter (fn [[b]] (== (double b) (Math/rint b))) sine)))
        "up from its low end and back")
    (is (= [] cleared))))

(deftest shape-edit-test
  (let [pts [[0.0 0.1] [2.0 0.5 0.3] [4.0 0.9] [6.0 0.2]]
        at (fn [o] (automation/edit-points pts (assoc o :edit :shape) [0.0 8.0]))]
    (is (= [[0.0 0.1] [2.0 0.5 :ease-in-out] [4.0 0.9] [6.0 0.2]] (at {:segment 1 :shape :ease-in-out})))
    (is (= [[0.0 0.1] [2.0 0.5 :step] [4.0 0.9 :step] [6.0 0.2]] (at {:span [1.5 6.0] :shape :step})) "those wholly inside")
    (is (= [[0.0 0.1] [2.0 0.5] [4.0 0.9] [6.0 0.2]] (at {:span [2.5 3.0] :shape :linear})) "none inside: the one it is in")
    (doseq [o [{:segment 3 :shape :step} {:segment -1 :shape :step} {:segment 1 :shape :wobble} {:span [7.0 8.0] :shape :step}]]
      (is (identical? pts (at o)) (pr-str o)))))

(deftest set-edit-test
  (let [at (fn [pts p] (automation/edit-points pts {:edit :set :point p} [0.0 8.0]))]
    (is (= [[2.0 0.9]] (at [] [2.0 0.9])))
    (is (= [[0.0 0.5 :step] [2.0 0.9 :step] [4.0 0.8]] (automation/edit-points [[0.0 0.5 :step] [4.0 0.8]] {:edit :add :point [2.0 0.9]} [0.0 8.0]))
        "added by hand, a step stays a step")
    (is (= [[0.0 0.5 :step] [2.0 0.9 :step] [4.0 0.8]] (at [[0.0 0.5 :step] [4.0 0.8]] [2.0 0.9])) "shaped as what it splits")
    (is (= [[0.0 0.5] [4.0 0.1] [4.0 0.3 0.5]] (at [[0.0 0.5] [4.0 0.1] [4.0 0.8 0.5]] [4.0 0.3])) "a jump: the later one, its shape kept")
    (is (= [[0.0 0.5] [6.0 0.3]] (at [[0.0 0.5]] [6.0 0.3])))
    (let [pts [[0.0 0.5]]] (is (identical? pts (at pts [0.0 0.5]))))))
