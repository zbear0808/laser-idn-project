(ns laser-show.routing.zone-patterns-test
  "The zone patterns' model (zones plan Z5, 07 §4.2, §8.2, §8.6, §8.8): the
   presets, what a pattern says of itself, the Map cycle's pick, who wins
   between cycles, how far a pattern reaches, its warnings, and the pattern
   pads' live style and its timing."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.pulses :as pulses]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.routing.zone-remap :as zone-remap]))

(def ^:private abcd [:zone/a :zone/b :zone/c :zone/d])

(def ^:private names
  (targets/names [{:id :all :name "All" :kind :all}
                  {:id :auto/left :name "Left" :kind :auto} {:id :auto/right :name "Right" :kind :auto}
                  {:id :auto.laser/p1 :name "Laser 1" :kind :laser} {:id :auto.laser/p2 :name "Laser 2" :kind :laser}
                  {:id :graphics :name "Graphics" :kind :custom}]
                 {:zone/a "Beams"}))

(defn- lasers
  [n]
  (into {} (for [k (range 1 (inc n))]
             [(keyword (str "p" k)) {:name (str "Laser " k) :host (str "10.0.0." k) :enabled? true :zone-groups []}])))

(deftest presets-are-valid-test
  (let [params-by-key (into {} (map (juxt :key identity)) zone-patterns/pattern-parameters)]
    (is (= [:alternate :chase :ping-pong :random :shift :swap :steps] zone-patterns/styles) "the rules, then the step grid (zones plan Z6)")
    (is (= [:alternate :chase :ping-pong :random :shift :swap] zone-patterns/rule-styles))
    (doseq [style zone-patterns/styles
            where [:cue :cell]]
      (testing (str style " " where)
        (let [{:keys [effect-id enabled? params]} (zone-patterns/preset-instance style where)]
          (is (= :zone-pattern effect-id))
          (is (true? enabled?))
          (is (= (set (keys params-by-key)) (set (keys params))) "every parameter has a value")
          (is (= style (:style params)))
          (is (= (if (= :cue where) :cue :global) (:clock params)) "a cue's counts from its start (Z5-Q6 A), a cell's the show's beats")
          (doseq [[k v] params
                  :let [{:keys [type choices min max]} (params-by-key k)]]
            (case type
              :choice (is (some #{v} choices) (str k " is one of its choices"))
              (:float :int) (is (<= min v max) (str k " is in range"))
              :bool (is (boolean? v) (str k))
              :ref-list (is (and (vector? v) (every? keyword? v)) (str k))
              :ref (is (keyword? v) (str k))
              :step-list (is (and (vector? v) (every? #(and (vector? %) (every? keyword? %)) v)) (str k))
              (is false (str k " has no type")))))))
    (is (= [[:zone/a :zone/b] [:lane/lasers] [:lane/lasers] [:lane/lasers] [:zone/a :zone/b] [:zone/a :zone/b] [:zone/a :zone/b]]
           (mapv #(get-in (zone-patterns/preset-instance % :cue) [:params :zones]) zone-patterns/styles))
        "the default lanes: Shift over A and B, the zones every map has (zones revisions ZV2, Q-ZV4 A)")
    (testing "a new grid (Z6-Q1 A, Z6-Q2 A): 8 steps at 2 a beat over A and B, filled as Alternate, not following the pads"
      (let [params (:params (zone-patterns/preset-instance :steps :cell))]
        (is (= (vec (take 8 (cycle [[:zone/a] [:zone/b]]))) (:steps params)))
        (is (= 2.0 (:rate params)))
        (is (false? (:follow-pads? params))))
      (is (= [] (:default (params-by-key :steps))) "the other styles have no steps")
      (is (every? #(= [] (get-in (zone-patterns/preset-instance % :cue) [:params :steps])) zone-patterns/rule-styles)))
    (testing "every choice a modulator may drive says so, and has a label"
      (is (= #{:style :source :path} (set (keep #(when (:modulatable? %) (:key %)) zone-patterns/pattern-parameters))))
      (doseq [p zone-patterns/pattern-parameters :when (= :choice (:type p))]
        (is (every? #(string? (get (:labels p) %)) (:choices p)) (str (:key p) " names each choice"))))
    (testing "Step on: the beat or any pulse source"
      (is (= (into [:clock] pulses/sources) zone-patterns/step-sources))
      (is (= zone-patterns/step-sources (:choices (params-by-key :step-on))))
      (is (= (into [:own] pulses/sources) (:choices (params-by-key :restart-on))))
      (is (= "The beat" (get-in params-by-key [:step-on :labels :clock])))
      (is (= "HIT" (get-in params-by-key [:step-on :labels :hit])))
      (is (= "No" (get-in params-by-key [:restart-on :labels :own])) "a pattern's Restart on says No, not Its cue's start"))
    (testing "the Map cycle's"
      (is (= {:maps [:map/left-right :map/odd-even] :rate 0.25 :offset 0.0 :path :loop :step-on :clock}
             (:params (zone-patterns/cycle-instance))))
      (is (= :zone-map-cycle (:effect-id (zone-patterns/cycle-instance)))))))

(deftest the-tables-defaults-are-the-stages-test
  (testing "a pattern runs with the defaults a new one is given (resolve-effect-params fills a missing one from the table)"
    (is (= (set (keys zone-remap/pattern-defaults)) (set (map :key zone-patterns/pattern-parameters))))
    (doseq [{k :key d :default} zone-patterns/pattern-parameters]
      (is (= (get zone-remap/pattern-defaults k) d) (str k))))
  (testing "a Map cycle's, where the stage has one"
    (is (= zone-remap/cycle-default-rate (:default (first (filter #(= :rate (:key %)) zone-patterns/cycle-parameters)))))
    (doseq [{k :key d :default} zone-patterns/cycle-parameters
            :when (and (not= :rate k) (contains? zone-remap/pattern-defaults k))]
      (is (= (get zone-remap/pattern-defaults k) d) (str k)))))

(deftest describe-test
  (is (= "Alternate · Beams ⇄ B · 1 a beat" (zone-patterns/describe {:style :alternate :zones [:zone/a :zone/b] :rate 1.0} names))
      "zone A by its name, B by its letters (zones revisions ZV3)")
  (is (= "Alternate · Beams C ⇄ B D · 1 a beat" (zone-patterns/describe {:style :alternate :zones abcd :rate 1.0} names)))
  (is (= "Chase · every laser · 2 a beat" (zone-patterns/describe {:style :chase :zones [:lane/lasers] :rate 2.0} names)))
  (is (= "Shift · Beams → B → C → D · 1 every 2 beats" (zone-patterns/describe {:style :shift :zones abcd :rate 0.5} names)))
  (is (= "Swap · Beams ⇄ B · on each HIT" (zone-patterns/describe {:style :swap :zones [:zone/a :zone/b] :step-on :hit :rate 1.0} names)))
  (is (= "Random · every laser → Graphics · 2 on each Zone step" (zone-patterns/describe {:style :random :zones [:lane/lasers :graphics] :step-on :zone-step :rate 2.0} names)))
  (is (= "Ping-pong · Left → Right · 1 a beat, backwards" (zone-patterns/describe {:style :ping-pong :zones [:auto/left :auto/right] :rate -1.0} names)))
  (is (= "Chase · no zones · still" (zone-patterns/describe {:style :chase :zones [] :rate 0.0} names)))
  (is (= "Chase · Beams → Front (missing) · 1 a beat" (zone-patterns/describe {:style :chase :zones [:zone/a :front]} names)) "a group that's gone says so")
  (testing "a step grid (zones plan Z6): its length and its rows"
    (is (= "Steps · 8 · Beams B" (zone-patterns/describe (:params (zone-patterns/preset-instance :steps :cell)) names)))
    (is (= "Steps · 3 · Beams Graphics C" (zone-patterns/describe {:style :steps :zones [:zone/a :graphics :zone/c] :steps [[] [] []]} names)))
    (is (= "Steps · 0 · no zones" (zone-patterns/describe {:style :steps :zones []} names))))
  (testing "a Map cycle (07 §7.4)"
    (is (= "Map cycle: Left / Right, Odd / Even, a bar each"
           (zone-patterns/describe-cycle {:maps [:map/left-right :map/odd-even] :rate 0.25} {})))
    (is (= "Map cycle: Unison, Sweep, a beat each"
           (zone-patterns/describe-cycle {:maps [:map/unison :map/custom-1] :rate 1.0} {:zone-maps {:map/custom-1 {:name "Sweep" :lanes [:all]}}})))
    (is (= "Map cycle: Left / Right, Odd / Even, 2 bars each" (zone-patterns/describe-cycle {:maps [:map/left-right :map/odd-even] :rate 0.125} {})))
    (is (= "Map cycle: Left / Right, Odd / Even, one on each HIT"
           (zone-patterns/describe-cycle {:maps [:map/left-right :map/odd-even] :rate 1.0 :step-on :hit} {})))
    (is (= "Map cycle: no maps" (zone-patterns/describe-cycle {:maps [:map/gone]} {})))))

(def ^:private two-maps {:maps [:map/left-right :map/odd-even] :rate 0.25 :offset 0.0 :path :loop :step-on :clock})

(def ^:private known-maps [:map/left-right :map/odd-even :map/unison :map/custom-1])

(deftest cycle-pick-test
  (testing "a bar each, on the show's beats"
    (is (= [:map/left-right :map/left-right :map/odd-even :map/odd-even :map/left-right]
           (mapv #(zone-patterns/cycle-pick two-maps nil % known-maps) [0.0 3.99 4.0 7.99 8.0]))))
  (testing "an unknown map is dropped; none left, no pick"
    (is (= :map/odd-even (zone-patterns/cycle-pick (assoc two-maps :maps [:map/gone :map/odd-even]) nil 4.0 known-maps)))
    (is (nil? (zone-patterns/cycle-pick (assoc two-maps :maps [:map/gone]) nil 0.0 known-maps)))
    (is (nil? (zone-patterns/cycle-pick (assoc two-maps :maps []) nil 0.0 known-maps))))
  (testing "the offset and the path"
    (is (= :map/odd-even (zone-patterns/cycle-pick (assoc two-maps :offset 1.0) nil 0.0 known-maps)))
    (is (= [:map/left-right :map/odd-even :map/unison :map/odd-even :map/left-right]
           (mapv #(zone-patterns/cycle-pick {:maps [:map/left-right :map/odd-even :map/unison] :rate 1.0 :path :bounce} nil % known-maps)
                 [0.0 1.0 2.0 3.0 4.0]))))
  (testing "a step on each press of a source, from its count"
    (let [view (fn [n] {:hit {:count n :beats 0.5}})]
      (is (= [:map/left-right :map/odd-even :map/left-right]
             (mapv #(zone-patterns/cycle-pick (assoc two-maps :step-on :hit :rate 1.0) (when (pos? %) (view %)) 99.0 known-maps) [0 1 2])))))
  (testing "a bad rate or offset (a modulator not resolved) counts as the default"
    (is (= :map/left-right (zone-patterns/cycle-pick (assoc two-maps :rate {:type :sine} :offset nil) nil 2.0 known-maps))))
  (testing "a rate or offset that isn't a finite number counts as the default"
    (doseq [bad [##NaN ##Inf ##-Inf]
            beats [0.0 3.99 4.0 9.0]]
      (is (= (zone-patterns/cycle-pick two-maps nil beats known-maps)
             (zone-patterns/cycle-pick (assoc two-maps :rate bad :offset bad) nil beats known-maps))
          (str (pr-str bad) " at beat " beats)))))

(deftest describe-a-rate-that-isnt-a-finite-number-as-the-default-test
  (doseq [bad [##NaN ##Inf ##-Inf]]
    (is (= "Chase · every laser · 1 a beat" (zone-patterns/describe {:style :chase :zones [:lane/lasers] :rate bad} names))
        (pr-str bad))
    (is (= "Map cycle: Left / Right, Odd / Even, a bar each"
           (zone-patterns/describe-cycle {:maps [:map/left-right :map/odd-even] :rate bad} {}))
        (pr-str bad))))

(defn- fx-cell [active? & effects]
  {:active? active? :items (vec effects)})

(defn- cycle-fx [maps & {:as more}]
  (merge {:effect-id :zone-map-cycle :enabled? true :params (assoc two-maps :maps maps)} more))

(deftest last-cycle-in-reading-order-wins-test
  (let [state {:chains {:effect-chains {[2 0] (fx-cell true (cycle-fx [:map/unison]))
                                        [0 1] (fx-cell true (cycle-fx [:map/odd-even]))
                                        [1 1] (fx-cell false (cycle-fx [:map/custom-1]))
                                        [0 3] (fx-cell true {:effect-id :intensity :enabled? true :params {}})}}}]
    (is (= {:cell [0 1] :params (assoc two-maps :maps [:map/odd-even])}
           (select-keys (zone-patterns/active-cycle state) [:cell :params]))
        "row by row, left to right: [2 0] is read before [0 1], so [0 1] wins; an off cell doesn't count")
    (is (= :map/odd-even (get-in (zone-patterns/active-cycle state) [:effect :params :maps 0])) "with its effect, for its keyframes")
    (is (= [[2 0] [0 1]] (mapv :cell (zone-patterns/active-cycles state))) "every one that runs, in reading order")
    (testing "in one cell, the later in its chain"
      (is (= [:map/unison] (get-in (zone-patterns/active-cycle {:chains {:effect-chains {[0 0] (fx-cell true (cycle-fx [:map/odd-even]) (cycle-fx [:map/unison]))}}})
                                   [:params :maps]))))
    (testing "a disabled one, or one in a disabled group, doesn't run"
      (is (nil? (zone-patterns/active-cycle {:chains {:effect-chains {[0 0] (fx-cell true (cycle-fx [:map/unison] :enabled? false))}}})))
      (is (nil? (zone-patterns/active-cycle {:chains {:effect-chains {[0 0] (fx-cell true {:type :group :enabled? false :items [(cycle-fx [:map/unison])]})}}})))
      (is (= [:map/unison] (get-in (zone-patterns/active-cycle {:chains {:effect-chains {[0 0] (fx-cell true {:type :group :items [(cycle-fx [:map/unison])]})}}})
                                   [:params :maps]))
          "an enabled group's does"))
    (is (nil? (zone-patterns/active-cycle {})) "none")))

(deftest reach-is-the-whole-lane-test
  (let [state {:projectors (assoc (lasers 4) :p5 {:name "Crowd" :host "10.0.0.5" :enabled? true :zone-groups [] :tags #{:crowd-scanning}})
               :zone-groups {:graphics {:name "Graphics"}}}]
    (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3 :auto.laser/p4 :auto.laser/p5]
           (zone-patterns/reach state {:zones [:lane/lasers]}))
        "Every laser: each one in All, in rig order")
    (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3 :auto.laser/p4]
           (zone-patterns/reach (assoc-in state [:projectors :p5 :exclude-from-all?] true) {:zones [:lane/lasers]}))
        "one excluded from All isn't one of every laser (Q-Z2-1 B)")
    (is (= [:auto.laser/p1 :auto.laser/p2 :auto.laser/p3 :auto.laser/p4 :auto.laser/p5]
           (zone-patterns/reach (assoc-in state [:projectors :p2 :enabled?] false) {:zones [:lane/lasers]}))
        "one that is off still counts: it can be turned on mid-show")
    (is (= [:zone/a :zone/b] (zone-patterns/reach state {:style :swap :zones [:zone/a :zone/b] :from :crowd}))
        "the whole lane, whatever the style; :from doesn't count")
    (is (= [:auto/left :graphics] (zone-patterns/reach state {:zones [:auto/left :front :graphics :auto/left]})) "unknown and repeated refs go")
    (is (= [:auto/left :auto/right] (zone-patterns/reach {:projectors (lasers 1)} {:zones [:lane/lasers]})) "one laser: its halves")))

(deftest warnings-test
  (let [state {:projectors (lasers 2)
               :zone-groups {:graphics {:name "Graphics"}}
               :zone-map {:active :map/left-right}
               :config {:input {:trigger-map {}}}}
        texts (fn [s params] (mapv (juxt :level :text) (zone-patterns/warnings s params names)))]
    (is (= [] (texts state {:style :alternate :zones [:zone/a :zone/b]})) "nothing to say")
    (is (= [[:error "This pattern needs two zones (it has one: Beams)"]] (texts state {:style :alternate :zones [:zone/a]})))
    (is (= [[:error "This pattern needs two zones (it has none)"]] (texts state {:style :chase :zones []})))
    (is (= [[:warn "This pattern lists Front, which no longer exists"]] (texts state {:style :chase :zones [:zone/a :zone/b :front]})))
    (is (= [[:warn "This pattern: Graphics has no laser, so the picture vanishes on that step"]]
           (texts state {:style :chase :zones [:zone/a :graphics]}))
        "a group no laser is in")
    (is (= [] (texts (assoc state :projectors {}) {:style :alternate :zones [:zone/a :zone/b]}))
        "no laser on (a show being made, the lint): no row for each place, the rig says it")
    (is (= [[:info "This pattern doesn't move under Unison"]]
           (texts (assoc-in state [:zone-map :active] :map/unison) {:style :alternate :zones [:zone/a :zone/b]})))
    (is (= [] (texts (assoc-in state [:zone-map :active] :map/unison) {:style :chase :zones [:lane/lasers]}))
        "every laser doesn't use zones: the map doesn't matter")
    (is (= [[:info "This pattern steps on the Zone step key, which has no key yet"]]
           (texts state {:style :chase :zones [:zone/a :zone/b] :step-on :zone-step})))
    (is (= [] (texts (assoc-in state [:config :input :trigger-map {:source :midi :channel 0 :note 41}] {:type :zone-step})
                     {:style :chase :zones [:zone/a :zone/b] :step-on :zone-step}))
        "learned: nothing to say")
    (is (= ["B3 (Zone pattern) needs two zones (it has none)"]
           (mapv :text (zone-patterns/warnings state {:style :shift :zones []} names "B3 (Zone pattern)")))
        "the lint names its own subject")
    (testing "a step grid needs one row: one row is a rhythm in one zone (zones plan Z6)"
      (is (= [] (texts state {:style :steps :zones [:zone/a] :steps [[:zone/a] []]})))
      (is (= [[:error "This pattern needs a zone (it has none)"]] (texts state {:style :steps :zones [] :steps []}))))))

(deftest warnings-say-a-zone-goes-nowhere-test
  (let [state {:projectors (lasers 3)
               :zone-groups {:graphics {:name "Graphics"}}
               :zone-map {:active :map/left-right}
               :config {:input {:trigger-map {}}}}
        texts (fn [s params] (mapv (juxt :level :text) (zone-patterns/warnings s params names)))
        c-nowhere [:warn "This pattern: C goes nowhere under Left / Right, so the picture vanishes on that step"]]
    (testing "zones revisions ZV2 (§7.2): a place past the map's lanes goes nowhere, and the window says so"
      (is (= [c-nowhere] (texts state {:style :chase :zones [:zone/a :zone/b :zone/c]})))
      (is (= [c-nowhere [:warn "This pattern: D goes nowhere under Left / Right, so the picture vanishes on that step"]]
             (texts state {:style :shift :zones abcd}))
          "a Shift saved over A to D, as the preset was before")
      (is (= [c-nowhere] (texts (assoc state :projectors {}) {:style :chase :zones [:zone/a :zone/b :zone/c]}))
          "the map says it, with no laser on too")
      (is (= [] (texts (assoc-in state [:zone-map :active] :map/unison) {:style :chase :zones [:lane/lasers :zone/c]}))
          "Unison sends C to All")
      (is (= [[:warn "This pattern: Graphics has no laser, so the picture vanishes on that step"]]
             (texts state {:style :chase :zones [:zone/a :graphics]}))
          "a place with a lane and no laser says so as before"))
    (testing "zones revisions ZV3: a zone by its name"
      (is (= [[:warn "This pattern: Drops goes nowhere under Left / Right, so the picture vanishes on that step"]]
             (mapv (juxt :level :text) (zone-patterns/warnings state {:style :chase :zones [:zone/a :zone/b :zone/c]} (targets/names [] {:zone/c "Drops"}))))))
    (testing "the fold line says it"
      (is (= (str "This rig (3 lasers, Left / Right): Beams is Laser 1 and the left half of Laser 2; "
                  "B the right half of Laser 2 and Laser 3; C goes nowhere.")
             (zone-patterns/fold-text state {:zones [:zone/a :zone/b :zone/c]} names))
          "zone A by its name (zones revisions ZV3)")
      (is (= "This rig (3 lasers, Left / Right): C goes nowhere; Beams is Laser 1 and the left half of Laser 2."
             (zone-patterns/fold-text state {:zones [:zone/c :zone/a]} names))
          "the first place that reaches a laser says is")
      (is (= "This rig (1 laser, Left / Right): Beams is its left half, B its right half, C goes nowhere."
             (zone-patterns/fold-text (assoc state :projectors (lasers 1)) {:zones [:zone/a :zone/b :zone/c]} names))))))

(defn- pads-state [& {:as more}]
  (merge {:pattern-pads {:style nil :pending nil} :timing {:bpm 120.0} :playback {:playing? true}} more))

(defn- clock [beats & {:as more}] (merge {:beats beats :running? true :now-ms 0 :id :p1} more))

(deftest schedule-style-test
  (testing "within 50 ms of a beat: now"
    (is (= {:style :chase :pending nil} (:pattern-pads (zone-patterns/schedule-style (pads-state) :chase false (clock 16.04))))))
  (testing "otherwise the next beat"
    (is (= {:style nil :pending {:id :p1 :style :chase :at-beat 17.0 :bar? false}}
           (:pattern-pads (zone-patterns/schedule-style (pads-state) :chase false (clock 16.5))))))
  (testing "the next bar with Shift"
    (is (= {:id :p1 :style :off :at-beat 20.0 :bar? true}
           (get-in (zone-patterns/schedule-style (pads-state) :off true (clock 17.0)) [:pattern-pads :pending]))))
  (let [waiting (zone-patterns/schedule-style (pads-state) :chase false (clock 16.5))]
    (testing "a new press replaces the waiting one"
      (is (= :swap (get-in (zone-patterns/schedule-style waiting :swap false (clock 16.6)) [:pattern-pads :pending :style]))))
    (testing "pressing the active pad cancels it"
      (is (= {:style nil :pending nil} (:pattern-pads (zone-patterns/schedule-style waiting nil false (clock 16.6)))) "As set is nil"))
    (testing "one already due lands first"
      (is (= {:style :chase :pending nil} (:pattern-pads (zone-patterns/schedule-style waiting :chase false (clock 17.2)))))))
  (testing "no clock, the transport stopped: at once"
    (is (= :chase (get-in (zone-patterns/schedule-style (pads-state) :chase false (clock 16.5 :running? false)) [:pattern-pads :style])))
    (is (= :chase (get-in (zone-patterns/schedule-style (pads-state :playback {:playing? false}) :chase false (clock 16.5)) [:pattern-pads :style]))))
  (testing "a tempo of 0 or ##NaN reads as domains/default-bpm (ex/bpm): the next beat"
    (doseq [bad [0.0 ##NaN]]
      (is (= {:id :p1 :style :chase :at-beat 17.0 :bar? false}
             (get-in (zone-patterns/schedule-style (pads-state :timing {:bpm bad}) :chase false (clock 16.5)) [:pattern-pads :pending]))
          (pr-str bad))))
  (testing "a pad's id is its style; As set's is nil"
    (is (= [:as-set :off :alternate :chase :ping-pong :random :shift :swap] zone-patterns/pad-ids))
    (is (= [nil :off :chase] (mapv zone-patterns/pad-style [:as-set :off :chase])))
    (is (= [:as-set :off :chase] (mapv zone-patterns/style-pad [nil :off :chase])))))

(deftest live-style-is-pending-once-due-test
  (let [s (pads-state :pattern-pads {:style :chase :pending {:id :p1 :style :off :at-beat 33.0 :bar? false}})]
    (is (= :chase (zone-patterns/live-style s 32.9)) "not yet")
    (is (= :off (zone-patterns/live-style s 33.0)) "from its beat")
    (is (= :off (zone-patterns/live-style s (- 33.0 1e-12))) "a hair before counts")
    (is (= :off (zone-patterns/live-style s 40.0)) "until it is committed")
    (is (nil? (zone-patterns/live-style (pads-state) 3.0)) "As set")
    (is (nil? (zone-patterns/live-style {} 3.0)) "nothing set")
    (testing "a commit lands it"
      (is (= {:style :off :pending nil} (:pattern-pads (zone-patterns/commit-style s :off)))))))

(defn- press
  [n beats]
  {:count n :beats beats :ms (* 500.0 beats) :held? false :since-release beats :recent [beats]})

(deftest pattern-t-test
  (let [ctx {:beats {:cue 3.5 :global 18.25} :pulses nil}]
    (is (= 3.5 (zone-remap/pattern-t {:step-on :clock :clock :cue} ctx)) "the cue's beats from its start")
    (is (= 18.25 (zone-remap/pattern-t {:step-on :clock :clock :global} ctx)) "the show's beats")
    (is (= 18.25 (zone-remap/pattern-t {} ctx)) "the beat, on the show's beats, when it doesn't say"))
  (testing "a pulse source: its press count in the tick's view"
    (let [view {:hit (press 31 0.4) :accent (press 2 1.0) :flash (press 1 3.0) :zone-step (press 7 0.1)}
          ctx {:beats {:cue 3.5 :global 18.25} :pulses (assoc view :any (assoc (press 34 0.4) :count 34))}]
      (is (= 31.0 (zone-remap/pattern-t {:step-on :hit} ctx)))
      (is (= 7.0 (zone-remap/pattern-t {:step-on :zone-step} ctx)) "the Zone step key")
      (is (= 34.0 (zone-remap/pattern-t {:step-on :any} ctx)) ":any, the three summed (pulses/view)")
      (is (= 0.0 (zone-remap/pattern-t {:step-on :vibe} ctx)) "0 before its first press")
      (is (= 0.0 (zone-remap/pattern-t {:step-on :cue} {:beats {:cue 1.0}})) "no presses at all"))))

(deftest a-step-on-that-isnt-a-keyword-reads-as-the-beat-test
  (doseq [bad ["hit" 5 ##NaN {:type :sine}]]
    (is (= :clock (zone-remap/step-on {:step-on bad})) (pr-str bad))
    (is (= "Chase · every laser · 1 a beat" (zone-patterns/describe {:style :chase :zones [:lane/lasers] :step-on bad :rate 1.0} names))
        (pr-str bad))
    (is (= "Map cycle: Left / Right, Odd / Even, a bar each"
           (zone-patterns/describe-cycle {:maps [:map/left-right :map/odd-even] :rate 0.25 :step-on bad} {}))
        (pr-str bad))
    (is (= 18.25 (zone-remap/pattern-t {:step-on bad} {:beats {:cue 3.5 :global 18.25} :pulses {"hit" (press 4 0.5)}}))
        (pr-str bad)))
  (is (= :clock (zone-remap/step-on {})))
  (is (= :hit (zone-remap/step-on {:step-on :hit}))))

(deftest restart-on-rebases-test
  (let [beats {:cue 3.5 :global 18.25}]
    (is (= 0.75 (zone-remap/pattern-t {:step-on :clock :clock :global :restart-on :flash} {:beats beats :pulses {:flash (press 2 0.75)}}))
        "the beats since the newest FLASH (pulses/rebase)")
    (is (= 18.25 (zone-remap/pattern-t {:step-on :clock :clock :global :restart-on :flash} {:beats beats :pulses {:hit (press 1 0.5)}}))
        "its own clock before the first press, as a looping modulator")
    (is (= 3.5 (zone-remap/pattern-t {:step-on :clock :clock :cue :restart-on :own} {:beats beats :pulses {:flash (press 2 0.75)}}))
        ":own: no restart")
    (is (= 2.0 (zone-remap/pattern-t {:step-on :hit :restart-on :flash} {:beats beats :pulses {:hit (press 2 0.5) :flash (press 1 0.25)}}))
        "Restart on is for the beat; a press source counts its presses")
    (testing "the step lands at the first tick after the press: step 0 then"
      (is (= 0 (zone-remap/pattern-step {:step-on :clock :restart-on :flash :rate 1.0} {:beats beats :pulses {:flash (press 1 0.0)}}))))))
