(ns laser-show.timeline.automation-test
  "Parameter automation's points (plan 2026-12-04-param-automation §7.3,
   §7.5): what they are worth at a beat, their normal form, what an
   effect lets them drive, and an envelope's value at a show beat through
   every clip op that keeps the clip there.
   AUTOMATION_FUZZ_SEED=<seed> runs one seed of the normal-form property,
   AUTOMATION_FUZZ_SEEDS=<n> seeds 1 to n."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.points]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.animation.param-curves :as curves]
            [laser-show.test-support.walk :as walk]
            [laser-show.timeline.automation :as automation]
            [laser-show.timeline.model :as model]
            [laser-show.timeline.playback :as playback])
  (:import [java.util SplittableRandom]))

(def ^:private env-pts [[0.0 0.55] [4.0 0.7] [8.0 0.55]])

(defn- close? [a b] (< (Math/abs (- (double a) (double b))) 1e-9))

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
    (case (.nextInt rng 6)
      0 [b v :ease-in-out]
      1 [b v :bogus]
      2 (list b v)
      3 [b]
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

(deftest envelope-normal-form-property-test
  (doseq [seed (walk/seeds "AUTOMATION_FUZZ" [20261210 11 977])
          :let [rng (SplittableRandom. (long seed))]
          _ (range 200)
          :let [pts (vec (repeatedly (.nextInt rng 7) #(random-point rng)))
                failure (normal-form-failure pts)]]
    (is (nil? failure)
        (str "AUTOMATION_FUZZ_SEED=" seed " " (:why failure) ": " (pr-str pts)
             " shrunk: " (pr-str (:steps (walk/shrink pts normal-form-failure)))))))

(deftest automatable-params-test
  (is (= [{:key :x-scale :label "X Scale"} {:key :y-scale :label "Y Scale"}]
         (effects/automatable-params (effects/get-effect :scale)))
      "number params with both bounds; :uniform? (a flag) isn't one")
  (is (= #{:kpps :fps} (set (map :key (effects/automatable-params (effects/get-effect :decimate))))))
  (is (= [] (effects/automatable-params (effects/get-effect :zone-pattern))) "a zone-stage effect: none")
  (is (= [] (effects/automatable-params (effects/get-effect :reroute)))))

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
    (/ (double (ffirst (effects/apply-effect-chain [[0.1 0.0 1.0 1.0 1.0]] {:effects (:effects clip)} ctx))) 0.1)))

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
      (is (close? 1.25 (x-scale-at (op cue {:op :trim-start :clip-id c1 :to 10.0}) 10))))
    (testing "trim end to 12 and back keeps the hidden point"
      (let [back (-> cue (op {:op :trim-end :clip-id c1 :to 12.0}) (op {:op :trim-end :clip-id c1 :to 16.0}))]
        (is (= env-pts (get-in (first (clips back)) [:effects 0 :automation :x-scale])))
        (is (close? 0.875 (x-scale-at back 15)))))
    (testing "trim end to 20: the last value held, never snapping back inside the clip"
      (is (close? 0.5 (x-scale-at (op cue {:op :trim-end :clip-id c1 :to 20.0}) 19))))
    (testing "moved by 4"
      (is (close? 1.25 (x-scale-at (op cue {:op :move-clips :clip-ids #{c1} :delta 4.0}) 14))))
    (testing "a duplicate plays as its source at the same own beat, with fresh effect ids"
      (let [dup (op cue {:op :duplicate-clips :clip-ids #{c1}})
            copy (last (sort-by :timeline/start (clips dup)))]
        (is (= 16.0 (:timeline/start copy)))
        (is (not= e1 (get-in copy [:effects 0 :id])))
        (is (close? 1.25 (x-scale-at dup 18)))))
    (testing "recorded over onto a take, then comped and copied back to the main lane"
      (let [taken (model/add-take cue t1 {:id :k1 :span [0.0 32.0] :mode :replace :items [(first (clips cue))]})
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

(deftest governing-test
  (let [c (fn [id start] {:id id :timeline/start start :timeline/duration 4.0 :points [[0.0 0.5]]})
        items [(c :b 8.0) (c :a 0.0) (c :b2 8.0) {:id :empty :timeline/start 2.0 :timeline/duration 4.0 :points []}]]
    (doseq [[beat id] [[-1.0 :a] [0.0 :a] [5.0 :a] [8.0 :b2] [100.0 :b2]]]
      (is (= id (:id (automation/governing items beat))) (str "beat " beat)))
    (is (= :a (:id (automation/governing [(c :a 4.0) (c :a2 4.0)] 0.0))) "before both of one start: the first")
    (is (nil? (automation/governing [] 1.0)))))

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

(def ^:private e7 #uuid "00000000-0000-4000-8000-0000000a00e7")

(deftest param-value-at-a-show-beat-test
  (let [items [{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
                :effects [{:id e1 :effect-id :scale :params {} :automation {:x-scale env-pts}}]}
               {:id :a3 :type :automation :param {:effect e7 :key :hue} :points [[0.0 0.0] [32.0 1.0]]
                :track-id :t2 :timeline/start 0.0 :timeline/duration 32.0}
               {:id :a5 :type :automation :param {:effect e7 :key :hue} :points [[0.0 0.5]]
                :track-id :t2 :timeline/start 40.0 :timeline/duration 8.0}]]
    (testing "a clip envelope, read at the clip's own beat while the clip covers the beat"
      (doseq [[beat v] [[8 0.55] [10 0.625] [12 0.7] [15 0.5875]]]
        (is (close? v (automation/param-value-at items e1 :x-scale beat)) (str "beat " beat)))
      (is (nil? (automation/param-value-at items e1 :x-scale 7.9)) "before the clip: nothing plays")
      (is (nil? (automation/param-value-at items e1 :x-scale 16.0)) "after it")
      (is (nil? (automation/param-value-at items e1 :y-scale 10.0)) "a key with no envelope"))
    (testing "a track curve, by the hold rule"
      (doseq [[beat v] [[0 0.0] [8 0.25] [36 1.0] [44 0.5] [100 0.5]]]
        (is (close? v (automation/param-value-at items e7 :hue beat)) (str "beat " beat))))
    (is (nil? (automation/param-value-at items :nope :hue 8.0)) "an effect nothing automates")))

(def ^:private override-cue
  {:editor-type :timeline
   :tracks [{:id t1 :type :track :effects [{:id e7 :effect-id :set-hue :params {:hue 0.0}}]}
            {:id :t2 :type :track :curve-of {:effect e7 :key :hue}}]
   :items [{:id c1 :type :preset :preset-id :circle :track-id t1 :timeline/start 8.0 :timeline/duration 8.0
            :effects [{:id e1 :effect-id :scale :params {:x-scale 1.0 :y-scale 1.0}
                       :automation {:x-scale env-pts}}]}
           {:id :a3 :type :automation :param {:effect e7 :key :hue} :points [[0.0 0.0]] :track-id :t2
            :timeline/start 0.0 :timeline/duration 16.0}]})

(defn- off-of [cue] (automation/off-keys cue))

(deftest override-on-edit-test
  (testing "§7.1a: an automated key edited by hand is overridden"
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
      (is (identical? off (automation/without-stale-off off))))))

(deftest a-fader-curve-is-in-normal-form-test
  (let [item {:id :af :type :automation :slot :slider-1 :points [[0.0 "x"] [##NaN 0.2] [4.0 1.4] [2.0 0.5]]
              :track-id :tf :timeline/start 0.0 :timeline/duration 16.0}]
    (is (= [[2.0 0.5] [4.0 1.0]] (:points (automation/normal-item item))) "finite, sorted, clamped, as a param curve's")
    (let [ok (assoc item :points [[0.0 1.0] [8.0 0.5]])]
      (is (identical? ok (automation/normal-item ok))))))

(deftest a-group-clips-child-envelope-is-overridden-test
  (let [child {:id :child :type :preset :preset-id :square :enabled? true
               :effects [{:id :ce :effect-id :scale :params {:x-scale 1.0} :automation {:x-scale [[0.0 0.6]]}}]}
        cue {:editor-type :timeline :tracks [{:id t1 :type :track}]
             :items [{:id :g :type :group :track-id t1 :timeline/start 0.0 :timeline/duration 8.0 :effects [] :items [child]}]}
        edited (assoc-in cue [:items 0 :items 0 :effects 0 :params :x-scale] 2.0)]
    (is (= #{[:ce :x-scale]} (automation/automated-keys (:items cue))) "a child's envelope plays (C-4.2), so it counts")
    (is (= #{[:ce :x-scale]} (off-of (automation/override-edited cue edited :ce))))))
