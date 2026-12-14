(ns laser-show.subs.routing-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.chains :as chains]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.output.driver]
   [laser-show.routing.rig :as rig]
   [laser-show.routing.targets :as targets]
   [laser-show.routing.zone-patterns :as zone-patterns]
   [laser-show.state.domains :as domains]
   [laser-show.subs :as subs]
   [laser-show.subs.routing :as routing-subs]
   [laser-show.test-support.starter :as starter]
   [laser-show.test-support.subs :refer [base-state context waiting-to-learn dialog-u1 counted-calls edit-steps runs-per-edit]]
   [laser-show.timeline.shows :as shows]))

(deftest grid-content-selectors-read-only-the-cells-that-change-test
  (let [runs (atom {})
        walks (atom 0)
        counted (fn [k v] (let [f @v] (fn [& args] (swap! runs update k (fnil inc 0)) (apply f args))))
        stored-effect-content chains/stored-effect-content]
    (with-redefs-fn {#'subs/effects-grid-empty? (counted :empty? #'subs/effects-grid-empty?)
                     #'routing-subs/zone-patterns-in-use? (counted :patterns? #'routing-subs/zone-patterns-in-use?)
                     #'chains/stored-effect-content (fn [items] (swap! walks inc) (stored-effect-content items))}
      #(let [s (-> (starter/apply-starter-effects (domains/build-initial-state))
                   (assoc-in [:chains :effect-chains [1 0]] {:active? true :items [{:id :sc :effect-id :scale :enabled? true
                                                                                    :params {:x-scale 1.0}}]})
                   (assoc-in [:chains :cue-chains [0 0]] {:name "Intro" :items [{:id :c :type :preset :preset-id :circle}]}))
             shown (fn [ctx] [(fx/sub-ctx ctx subs/effects-grid-empty?)
                              (fx/sub-ctx ctx routing-subs/zone-patterns-in-use?)])
             step (fn [ctx f]
                    (reset! runs {})
                    (reset! walks 0)
                    (let [ctx' (fx/swap-context ctx f)]
                      [ctx' {:shown (shown ctx') :runs @runs :walks @walks}]))
             ctx0 (context s)
             _ (is (= [false false] (shown ctx0)) "an effect stored, no pattern")
             [ctx1 switched] (step ctx0 (fn [s] (assoc-in s [:chains :effect-chains [1 0] :active?] false)))
             [ctx2 tuned] (step ctx1 (fn [s] (assoc-in s [:chains :effect-chains [1 0] :items 0 :params :x-scale] 1.5)))
             [ctx3 renamed] (step ctx2 (fn [s] (assoc-in s [:chains :cue-chains [0 0] :name] "Verse")))
             [ctx4 patterned] (step ctx3 (fn [s] (assoc-in s [:chains :cue-chains [0 0] :zone-patterns]
                                                           [(assoc (zone-patterns/preset-instance :alternate :cue) :id :zp)])))
             [_ emptied] (step ctx4 (fn [s] (update-in s [:chains :effect-chains] dissoc [1 0])))]
         (testing "a cell switched off: no selector runs, no cell is walked"
           (is (= {:shown [false false] :runs {} :walks 0} switched)))
         (testing "an effect's parameter: that cell walked again, no selector runs"
           (is (= {:shown [false false] :runs {} :walks 1} tuned)))
         (testing "a cue renamed: nothing"
           (is (= {:shown [false false] :runs {} :walks 0} renamed)))
         (testing "what the grids store still counts, on or off (plan 11)"
           (is (= [false true] (:shown patterned)) "a cue's pattern: the pattern pads show")
           (is (= [true true] (:shown emptied)) "the Master alone left among the effects; the pads show for the cue's pattern"))))))

(deftest show-key-target-explain-has-no-column-test
  (let [s0 (-> base-state
               (assoc-in [:grid :column-targets 0] :auto/right)
               (assoc-in [:chains :shows dialog-u1] {:editor-type :timeline :items []}))
        cue-of #(:cue (fx/sub-ctx (context %) routing-subs/target-explain (shows/play-key dialog-u1)))]
    (is (= {:target :all :from :default} (cue-of s0)) "no show default: All, never column 0's")
    (is (= {:target :auto/left :from :show} (cue-of (assoc-in s0 [:config :default-target] :auto/left))))
    (is (= {:target :auto/center :from :cue} (cue-of (assoc-in s0 [:chains :shows dialog-u1 :target] :auto/center))))
    (is (not-any? #(= :column (:from %)) (map cue-of [s0 (assoc-in s0 [:config :default-target] :auto/left)])))))

(deftest cue-zone-pattern-is-the-first-zone-pattern-test
  (let [pattern (assoc (zone-patterns/preset-instance :chase :cue) :id :p)
        other {:id :o :effect-id :test-other-stage :enabled? true :params {}}
        at (fn [ps] (fx/sub-ctx (context {:chains {:cue-chains {[0 0] {:zone-patterns ps}}}}) routing-subs/cue-zone-pattern [0 0]))]
    (is (= pattern (at [other pattern])) "another stage effect first: the zone pattern after it")
    (is (= pattern (at [pattern other])))
    (is (nil? (at [other])) "none")
    (is (nil? (at nil)))))

(defn- fold-state
  []
  (-> (domains/build-initial-state)
      (assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :zone-groups [] :scan-rate 25000}})
      (update :zone-groups dissoc :graphics)
      (assoc-in [:chains :cue-chains [0 0]] {:items [{:type :preset :preset-id :circle}]
                                             :zone-patterns [(zone-patterns/preset-instance :alternate :cue)]})))

(deftest pattern-fold-keys-on-lane-and-display-routing-test
  (let [fold-text zone-patterns/fold-text
        expected (fn [s zones] (fold-text s {:zones zones} (targets/names (rig/target-groups s))))
        [folds counted] (counted-calls #'zone-patterns/fold-text)
        pattern [:chains :cue-chains [0 0] :zone-patterns 0 :params]
        others [[:lane/lasers] [:auto.laser/p1 :graphics]]
        shown (fn [ctx]
                (let [lane (get-in (fx/sub-ctx ctx routing-subs/cue-zone-pattern [0 0]) [:params :zones])]
                  {:lane lane
                   :texts (mapv #(fx/sub-ctx ctx routing-subs/pattern-fold %) (cons lane others))
                   :folds @folds}))
        all (inc (count others))
        steps (concat
               (for [i (range 1 65)]
                 [(str "a rate of " (* 0.125 i)) #(assoc-in % (conj pattern :rate) (* 0.125 i)) 0])
               [["a key learned for Zone step" #(assoc-in % [:config :input :trigger-map {:source :midi :channel 0 :note 50}] {:type :zone-step}) 0]
                ["the pattern's steps" #(assoc-in % (conj pattern :steps) [[:auto/left] [] [:auto/right]]) 0]
                ["the laser's scan rate" #(assoc-in % [:projectors :p1 :scan-rate] 30000) 0]
                ["the show clock's status and the grid's selection"
                 #(-> % (assoc-in [:backend :timecode :at-ms] 9) (assoc-in [:grid :selected-cell] [0 0])) 0]
                ["the lane reversed" #(assoc-in % (conj pattern :zones) [:auto/right :auto/left]) 1]
                ["the laser renamed" #(assoc-in % [:projectors :p1 :name] "Front") all]
                ["a second laser" #(assoc-in % [:projectors :p2] {:name "Laser 2" :host "10.0.0.2" :enabled? true :zone-groups []}) all]
                ["the rig's order" #(assoc-in % [:rig :order] [:p2 :p1]) all]
                ["a group defined" #(assoc-in % [:zone-groups :graphics] {:name "Graphics"}) all]
                ["a laser in it" #(assoc-in % [:projectors :p2 :zone-groups] [:graphics]) all]
                ["the group renamed" #(assoc-in % [:zone-groups :graphics :name] "Gfx") all]
                ["the group's colour" #(assoc-in % [:zone-groups :graphics :color] "#123456") 0]
                ["no laser on" #(-> % (assoc-in [:projectors :p1 :enabled?] false) (assoc-in [:projectors :p2 :enabled?] false)) all]])]
    (with-redefs [zone-patterns/fold-text counted]
      (testing "37 §1: 64 rates over the same lane, asked on one context: one fold"
        (let [ctx (context (fold-state))
              params (get-in (fold-state) pattern)
              texts (mapv #(fx/sub-ctx ctx routing-subs/pattern-fold (:zones (assoc params :rate (* 0.125 %)))) (range 1 65))]
          (is (= 1 @folds))
          (is (= #{"This rig (1 laser): Left is its left half, Right its right half."} (set texts)))))
      (reset! folds 0)
      (testing "successive states: one fold for each lane and each change to what the line reads, the full state's text"
        (let [walk (edit-steps (fold-state) shown (map second steps))
              [_ _ start] (first walk)
              text-after (fn [what] (some (fn [[[w] [_ _ {:keys [texts]}]]] (when (= w what) (first texts))) (map vector steps (rest walk))))]
          (is (= all (:folds start)) "one a lane")
          (is (= (mapv #(expected (fold-state) %) (cons [:auto/left :auto/right] others)) (:texts start)))
          (is (= "This rig (1 laser): Left is its left half, Right its right half." (first (:texts start))))
          (doseq [[[what _ cost] [_ _ before] [s _ after]] (map vector steps walk (rest walk))]
            (is (= cost (- (:folds after) (:folds before))) what)
            (is (= (mapv #(expected s %) (cons (:lane after) others)) (:texts after)) what))
          (is (= "This rig (1 laser): Right is its right half, Left its left half." (text-after "the lane reversed")))
          (is (= "No laser is on, so this pattern has nowhere to send anything." (text-after "no laser on"))))))))

(deftest target-groups-order-test
  (let [s (-> base-state
              (assoc :projectors {:r {:name "Laser R" :host "10.0.0.7"}
                                  :l {:name "Laser L" :host "10.0.0.5"}
                                  :off {:name "Spare" :host "10.0.0.9" :enabled? false}})
              (assoc :zone-groups {:graphics {:name "Graphics" :color "#9B59B6"}
                                   :group-balcony {:name "Balcony" :color "#123456"}
                                   :left {:name "Left (manual)" :color "#4A90D9"}}))
        groups (fx/sub-ctx (context s) routing-subs/target-groups)]
    (is (= [:all :auto/left :auto/right :auto/center :auto/odd :auto/even
            :auto.laser/l :auto.laser/r :auto.laser/off
            :group-balcony :graphics :left]
           (mapv :id groups))
        "All; the automatic groups; the lasers in rig order; your groups by name")
    (is (= [:all :auto :auto :auto :auto :auto :laser :laser :laser :custom :custom :custom] (mapv :kind groups)))
    (is (= ["All" "Left" "Right" "Center" "Odd" "Even" "Laser L" "Laser R" "Spare (off)" "Balcony" "Graphics" "Left (manual)"]
           (mapv :name groups))
        "a laser that is off says so")
    (is (= {:id :auto/left :name "Left" :color "#4A90D9" :kind :auto} (select-keys (second groups) [:id :name :color :kind])))
    (is (= "#4A6FA5" (:color (nth groups 6))))
    (is (= (nth groups 6) (get (fx/sub-ctx (context s) routing-subs/target-groups-by-id) :auto.laser/l)))
    (testing "a show that still stores All lists it once, as the built-in"
      (is (= 1 (count (filter #(= :all (:id %))
                              (fx/sub-ctx (context (assoc-in s [:zone-groups :all] {:name "All"})) routing-subs/target-groups)))))))
  (testing "the pickers' All is the built-in one, listed once"
    (is (= [:all] (mapv :id (take 1 (fx/sub-ctx (context base-state) routing-subs/target-groups)))))))

(deftest zone-groups-tab-counts-derived-refs-test
  (let [s (assoc base-state :projectors {:a {:name "A" :host "10.0.0.1"} :b {:name "B" :host "10.0.0.2"}
                                         :off {:name "Off" :host "10.0.0.3" :enabled? false :zone-groups [:graphics]}})]
    (testing "the tab's list counts the lasers each group reaches"
      (is (= {:all 2 :auto/left 1 :auto/center 2 :auto.laser/a 1 :auto.laser/off 0 :graphics 0 :crowd 0}
             (select-keys (into {} (map (juxt :id :count)) (fx/sub-ctx (context s) routing-subs/zone-groups-tab-list))
                          [:all :auto/left :auto/center :auto.laser/a :auto.laser/off :graphics :crowd]))
          "Graphics' one member is off"))
    (testing "the lasers of a group, in rig order, with their marks"
      (is (= [[:a 1 :whole] [:b 2 :not-in] [:off nil :off]]
             (mapv (juxt :id :position :mark) (:lasers (fx/sub-ctx (context s) routing-subs/group-members :auto/left)))))
      (is (= [:not-member :not-member :member]
             (mapv :mark (:lasers (fx/sub-ctx (context s) routing-subs/group-members :graphics))))))))

(def ^:private badge-state
  (-> (domains/build-initial-state)
      (assoc-in [:chains :cue-chains]
                {[0 0] {:items [{:type :preset :id :p1 :preset-id :circle :target :auto/odd}
                                {:type :preset :id :p2 :preset-id :wave :target :auto/even}]}
                 [1 0] {:items [{:type :preset :id :p3 :preset-id :circle :target :auto/left}
                                {:type :preset :id :p4 :preset-id :star :target :auto/right}]}
                 [2 0] {:items [{:type :preset :id :p5 :preset-id :circle}]}
                 [3 0] {:items [{:type :preset :id :p6 :preset-id :circle}
                                {:type :preset :id :p7 :preset-id :wave :target :auto/center :enabled? false}]}
                 [4 0] {:items [{:type :group :id :g :target [:auto/odd :auto/even]
                                 :items [{:type :preset :id :p8 :preset-id :circle}]}]}
                 [5 0] {:items [{:type :group :id :off :enabled? false :target :crowd
                                 :items [{:type :preset :id :p9 :preset-id :circle}]}
                                {:type :preset :id :p10 :preset-id :wave :target :auto/odd}
                                {:type :preset :id :p11 :preset-id :star :target :graphics}]}})
      (assoc-in [:grid :column-targets] {2 :auto/odd})))

(defn- badge-of [ctx col row]
  (some-> (fx/sub-ctx ctx routing-subs/cell-target-badge col row) (select-keys [:text :inherited? :from])))

(deftest cell-badge-sub-test
  (let [ctx (context badge-state)
        tip #(fx/sub-ctx ctx routing-subs/cell-target-tooltip %1 %2)]
    (testing "each target by short name; the tooltip names each"
      (is (= {:text "Even/Odd" :inherited? false} (badge-of ctx 0 0)))
      (is (= "Even · Odd" (tip 0 0)))
      (is (= {:text "L/R" :inherited? false} (badge-of ctx 1 0)))
      (is (= "Left · Right" (tip 1 0))))
    (testing "all of it inherited from its column: dim, and the tooltip says from where"
      (is (= {:text "Odd" :inherited? true :from "from column 3"} (badge-of ctx 2 0)))
      (is (= "Odd · from column 3" (tip 2 0))))
    (testing "All: no badge; a switched-off item doesn't count"
      (is (nil? (badge-of ctx 3 0)))
      (is (nil? (tip 3 0))))
    (testing "a union"
      (is (= {:text "Even+Odd" :inherited? false} (badge-of ctx 4 0)))
      (is (= "Even + Odd" (tip 4 0))))
    (testing "two targets; a switched-off group's content doesn't count"
      (is (= {:text "Odd/Graph…" :inherited? false} (badge-of ctx 5 0)))
      (is (= "Odd · Graphics" (tip 5 0))))
    (testing "an empty cell"
      (is (nil? (badge-of ctx 6 0)))
      (is (nil? (tip 6 0))))))

(deftest pattern-pad-sub-test
  (let [key40 {:source :midi :channel 0 :note 40}
        key41 {:source :midi :channel 0 :note 41}
        s (-> (domains/build-initial-state)
              (assoc :pattern-pads {:style :chase :pending {:id 3 :style :off :at-beat 33.0 :bar? false}})
              (assoc-in [:config :pattern-pads :random :bar?] true)
              (assoc-in [:config :input :trigger-map key40] {:type :pattern-pad :target :chase})
              (assoc-in [:config :input :trigger-map key41] {:type :zone-step})
              (waiting-to-learn {:type :pattern-pad :target :swap}))
        ctx (context s)
        pad #(fx/sub-ctx ctx routing-subs/pattern-pad %)]
    (is (= {:id :chase :name "Chase" :active? true :pending nil :bar? false :learning? false :bindings [key40]}
           (pad :chase)))
    (is (= {:id :off :name "Off" :active? false :pending :beat :bar? false :learning? false :bindings []}
           (pad :off))
        "a switch to Off waits for the beat")
    (is (= {:id :as-set :name "As set" :active? false :pending nil :bar? false :learning? false :bindings []}
           (pad :as-set)))
    (is (:bar? (pad :random)) "Switch on the bar")
    (is (:learning? (pad :swap)))
    (testing "As set is the one in use while the pads set no style"
      (is (:active? (fx/sub-ctx (context (assoc s :pattern-pads {:style nil :pending nil})) routing-subs/pattern-pad :as-set))))
    (testing "a switch back to As set waits on As set"
      (is (= :bar (:pending (fx/sub-ctx (context (assoc s :pattern-pads {:style :chase :pending {:id 4 :style nil :at-beat 36.0 :bar? true}}))
                                        routing-subs/pattern-pad :as-set)))))
    (testing "STEP: its keys, and learning one"
      (is (= {:bindings [key41] :learning? false} (fx/sub-ctx ctx routing-subs/step-pad)))
      (is (:learning? (fx/sub-ctx (context (waiting-to-learn s {:type :zone-step})) routing-subs/step-pad))))
    (testing "booleans and keys only: where the waiting switch lands isn't in it"
      (let [ctx' (fx/swap-context ctx assoc-in [:pattern-pads :pending :at-beat] 40.0)]
        (is (= (pad :off) (fx/sub-ctx ctx' routing-subs/pattern-pad :off)))))))

(deftest zone-patterns-in-use-test
  (let [s (domains/build-initial-state)
        in-use? #(fx/sub-ctx (context %) routing-subs/zone-patterns-in-use?)
        cue-pattern (assoc-in s [:chains :cue-chains [0 0]] {:items [] :zone-patterns [(zone-patterns/preset-instance :alternate :cue)]})]
    (is (false? (in-use? s)) "a new show has none")
    (is (true? (in-use? cue-pattern)) "a cue's")
    (is (true? (in-use? (assoc-in s [:chains :effect-chains [1 1]] {:active? false :items [(zone-patterns/preset-instance :chase :cell)]})))
        "a cell's, off too: it can be switched on")
    (is (false? (in-use? (assoc-in s [:chains :effect-chains [1 1]] {:active? true :items [{:effect-id :scale :params {}}]}))))
    (is (false? (in-use? (assoc-in s [:chains :cue-chains [0 0]] {:items [] :zone-patterns [{:effect-id :reroute :params {:table {}}}]})))
        "a cue's Reroute alone: the pads switch no Reroute")
    (testing "stored, though disabled: the pads show for what can be switched back on (plan 11 §7)"
      (let [nested (assoc-in s [:chains :effect-chains [1 1]]
                             {:active? true :items [{:type :group :items [{:type :group :enabled? false
                                                                           :items [(zone-patterns/preset-instance :chase :cell)
                                                                                   {:effect-id :scale}]}]}]})
            gone (update-in nested [:chains :effect-chains] dissoc [1 1])]
        (is (true? (in-use? nested)) "a pattern in a disabled group")
        (is (false? (in-use? gone)) "the last one gone: none")))))

(deftest effect-ref-inputs-ignore-switching-test
  (let [s (-> (domains/build-initial-state)
              (assoc-in [:chains :effect-chains [2 1]] {:active? false
                                                        :items [{:effect-id :zone-pattern :enabled? true
                                                                 :params {:zones [:auto/odd :auto.laser/gone]}}]})
              (assoc-in [:chains :effect-chains [3 1]] {:active? true :items [{:effect-id :scale :params {:x-scale 1.0}}]}))
        ctx (context s)
        inputs (fx/sub-ctx ctx routing-subs/effect-ref-inputs)
        ctx' (fx/swap-context ctx assoc-in [:chains :effect-chains [2 1] :active?] true)]
    (testing "switching the cell on or off isn't a structural edit"
      (is (= {[2 1] {:items (get-in s [:chains :effect-chains [2 1] :items])}
              [3 1] {:items (get-in s [:chains :effect-chains [3 1] :items])}}
             inputs))
      (is (= inputs (fx/sub-ctx ctx' routing-subs/effect-ref-inputs))))))

(defn- reference-ref-usage
  [s ref]
  {:cues (count (filter (fn [[[col _] cue]]
                          (and cue (contains? (targets/cue-refs cue (get-in s [:grid :column-targets col]) (get-in s [:config :default-target]))
                                              ref)))
                        (get-in s [:chains :cue-chains])))
   :shows 0})

(def ^:private named-everywhere
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (assoc-in [:chains :cue-chains [2 0] :target] :auto/left)
      (assoc-in [:chains :cue-chains [3 0] :target] [:auto/right :graphics])
      (assoc-in [:chains :cue-chains [4 0] :items 0 :target] :auto/center)
      (assoc-in [:chains :cue-chains [6 3]] {:editor-type :timeline
                                             :tracks [{:id :t1 :type :track :name "T" :target :auto/odd}]
                                             :items [{:type :preset :id :c1 :preset-id :circle :track-id :t1
                                                      :timeline/start 0.0 :timeline/duration 4.0}]})
      (assoc-in [:chains :effect-chains [2 1]] {:active? true :items [{:effect-id :scale :params {:x-scale 1.0}}]})
      (assoc-in [:grid :column-targets] {6 :auto/even 7 :graphics})
      (assoc-in [:config :default-target] :crowd)))

(deftest ref-usage-reads-each-cue-on-its-own-test
  (testing "the same usage as the whole-grid rule"
    (doseq [s [named-everywhere
               (update named-everywhere :grid dissoc :column-targets)
               (assoc-in named-everywhere [:config :default-target] nil)
               (update-in named-everywhere [:chains :cue-chains] dissoc [6 3])
               (assoc-in named-everywhere [:chains :cue-chains [0 1]] nil)
               (domains/build-initial-state)]]
      (let [ctx (context s)]
        (doseq [ref [:all :graphics :crowd :auto/left :auto/right :auto/odd :auto/even :auto/center]]
          (is (= (reference-ref-usage s ref) (fx/sub-ctx ctx routing-subs/ref-usage ref)) (str ref))))))
  (testing "an edit to one cue walks that cue alone, and runs the usage list only when what it draws to changes"
    (is (= [{:draw-walks 1} {:draw-walks 1} {} {} {:cue-ref-sets 1 :draw-walks 1}]
           (runs-per-edit {#'routing-subs/cue-ref-sets :cue-ref-sets #'targets/cue-refs :draw-walks}
                          named-everywhere
                          #(fx/sub-ctx % routing-subs/ref-usage :graphics)
                          [#(assoc-in % [:chains :cue-chains [7 0] :items 0 :params :length] 0.9)
                           #(assoc-in % [:chains :cue-chains [1 0] :name] "Box")
                           #(assoc-in % [:chains :effect-chains [2 1] :items 0 :params :x-scale] 1.2)
                           #(update-in % [:chains :effect-chains [2 1] :active?] not)
                           #(assoc-in % [:chains :cue-chains [1 0] :target] :beams)]))
        "a preset's parameter, a cue's name, an effect's parameter, a cell's switch; then a new target: it runs")))

(deftest shows-count-in-the-zone-subs-test
  (let [id #uuid "00000000-0000-0000-0000-0000000000aa"
        s (-> (domains/build-initial-state)
              (assoc-in [:chains :cue-chains] {})
              (assoc-in [:grid :column-targets] {0 :auto/right}))
        show {:editor-type :timeline
              :tracks [{:id "t1" :type :track :target :auto/odd}]
              :items [{:type :preset :id "c1" :preset-id :circle :track-id "t1"
                       :timeline/start 0.0 :timeline/duration 4.0}]}
        with-show (assoc-in s [:chains :shows id] show)
        ctx (context with-show)]
    (is (= {:cues 0 :shows 1} (fx/sub-ctx ctx routing-subs/ref-usage :auto/odd)) "the show draws there")
    (is (= {:cues 0 :shows 0} (fx/sub-ctx ctx routing-subs/ref-usage :auto/right)) "no column: column 1's default is not the show's")
    (is (false? (fx/sub-ctx ctx routing-subs/zone-patterns-in-use?)))
    (is (true? (fx/sub-ctx (context (assoc-in with-show [:chains :shows id :zone-patterns]
                                              [(zone-patterns/preset-instance :alternate :cue)]))
                           routing-subs/zone-patterns-in-use?))
        "a show's zone pattern shows the pattern pads")
    (is (false? (fx/sub-ctx (context (assoc-in s [:chains :shows] nil)) routing-subs/zone-patterns-in-use?)) "no shows: fine")))

(deftest ref-usage-counts-cues-test
  (let [cue (fn [t] {:items [{:type :preset :preset-id :circle :target t}]})
        cells (concat (for [c (range 3)] [[c 0] (cue :auto/left)])
                      (for [c (range 3 8)] [[c 0] (cue :auto/odd)]))
        s (assoc-in (domains/build-initial-state) [:chains :cue-chains] (into {} cells))
        usage #(fx/sub-ctx (context %1) routing-subs/ref-usage %2)]
    (is (= {:cues 3 :shows 0} (usage s :auto/left)))
    (is (= {:cues 0 :shows 0} (usage s :auto/even)))
    (testing "a cue that names it twice counts once"
      (is (= {:cues 4 :shows 0}
             (usage (assoc-in s [:chains :cue-chains [6 1]] {:items [{:type :preset :preset-id :circle :target :auto/left}
                                                                     {:type :preset :preset-id :wave :target [:auto/left :auto/odd]}]})
                    :auto/left))))
    (testing "a column's default counts"
      (is (= {:cues 1 :shows 0}
             (usage (-> s
                        (assoc-in [:chains :cue-chains [7 3]] {:items [{:type :preset :preset-id :circle}]})
                        (assoc-in [:grid :column-targets 7] :auto/right))
                    :auto/right))))))

(deftest step-grid-sub-test
  (let [g1 #uuid "00000000-0000-0000-0000-0000000013a1"
        target {:domain :cue-zone-patterns :entity-key [0 0] :effect-instance-id g1}
        grid (-> (zone-patterns/preset-instance :steps :cue)
                 (assoc :id g1)
                 (update :params merge {:zones [:auto/left :auto/right :auto/center :graphics]
                                        :steps [[:auto/left] [] [:auto/right :auto/center] [:graphics]]}))
        s (-> (domains/build-initial-state)
              (assoc :projectors {})
              (assoc-in [:chains :cue-chains [0 0]] {:items [] :zone-patterns [grid]})
              (assoc :zone-groups {:graphics {:name "Graphics"}})
              (assoc-in [:ui :dialogs :step-grid-editor] {:open? true :target target :cursor [1 2]}))
        ctx (context s)
        sg (fx/sub-ctx ctx routing-subs/step-grid target)]
    (testing "rows by name"
      (is (= [{:ref :auto/left :text "Left"} {:ref :auto/right :text "Right"} {:ref :auto/center :text "Center"}
              {:ref :graphics :text "Graphics"}]
             (:rows sg))))
    (testing "what + Row adds (zone maps removal Q5 A): Left and Right are rows and no laser is on, so nothing"
      (is (nil? (:next-row sg)))
      (is (= :auto.laser/p1 (:next-row (fx/sub-ctx (fx/swap-context ctx assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :zone-groups []}})
                                                   routing-subs/step-grid target))))
      (is (= :auto/right (:next-row (fx/sub-ctx (fx/swap-context ctx assoc-in [:chains :cue-chains [0 0] :zone-patterns 0 :params :zones] [:auto/left])
                                                routing-subs/step-grid target)))))
    (is (= g1 (:id sg)) "the pattern's id, for the playhead")
    (is (= 4 (:length sg)))
    (is (= [#{:auto/left} #{} #{:auto/right :auto/center} #{:graphics}] (:lit sg)) "the refs each step lights")
    (is (= [1 2] (:cursor sg)))
    (is (true? (:grid? sg)))
    (is (false? (:keyframes? sg)))
    (is (false? (:locked? sg)))
    (is (not (contains? sg :lane-note)) "no zones, so no lanes to share or miss")
    (testing "the keyframe guard"
      (let [kf (fx/swap-context ctx assoc-in [:chains :cue-chains [0 0] :zone-patterns 0 :keyframe-modulator] {:enabled? true :keyframes []})]
        (is (true? (:keyframes? (fx/sub-ctx kf routing-subs/step-grid target))))))
    (testing "the show lock"
      (is (true? (:locked? (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :show-lock?] true) routing-subs/step-grid target)))))
    (testing "a pattern that isn't a grid yet shows the grid it becomes"
      (let [chase (fx/swap-context ctx assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                                   [(assoc (zone-patterns/preset-instance :chase :cue) :id g1 :params
                                           (assoc (:params (zone-patterns/preset-instance :chase :cue)) :zones [:auto/left :auto/right :auto/center]))])
            sg (fx/sub-ctx chase routing-subs/step-grid target)]
        (is (= g1 (:id sg)) "the same pattern, its style switched")
        (is (false? (:grid? sg)))
        (is (= [#{:auto/left} #{:auto/right} #{:auto/center} #{:auto/left} #{:auto/right} #{:auto/center} #{:auto/left} #{:auto/right}]
               (:lit sg)))))
    (testing "another pattern in its place, with an id of its own, isn't the window's: nothing"
      (is (nil? (fx/sub-ctx (fx/swap-context ctx assoc-in [:chains :cue-chains [0 0] :zone-patterns 0 :id]
                                             #uuid "00000000-0000-0000-0000-0000000013a2")
                            routing-subs/step-grid target))))
    (testing "Every laser's note, once it became rows"
      (is (= "Every laser can't be a row, because the number of lasers changes. It became a row for each half: Left and Right."
             (:every-laser-note (fx/sub-ctx (fx/swap-context ctx assoc-in [:ui :dialogs :step-grid-editor :every-laser] [:auto/left :auto/right])
                                            routing-subs/step-grid target))))
      (is (= "Every laser can't be a row, because the number of lasers changes. It became a row for each laser: Laser 1 and Laser 2."
             (:every-laser-note (fx/sub-ctx (fx/swap-context ctx #(-> %
                                                                      (assoc :projectors {:p1 {:name "Laser 1" :host "10.0.0.1" :enabled? true :zone-groups []}
                                                                                          :p2 {:name "Laser 2" :host "10.0.0.2" :enabled? true :zone-groups []}})
                                                                      (assoc-in [:ui :dialogs :step-grid-editor :every-laser] [:auto.laser/p1 :auto.laser/p2])))
                                            routing-subs/step-grid target)))))
    (testing "no zone pattern there: nothing"
      (is (nil? (fx/sub-ctx ctx routing-subs/step-grid (assoc target :entity-key [5 0]))))
      (is (nil? (fx/sub-ctx ctx routing-subs/step-grid {:domain :cue-zone-patterns :entity-key [0 0] :effect-path [0]}))
          "a place is no target"))
    (testing "the window's pattern where it is now (reactivity plan 05, examples 2 and 5)"
      (let [p-id #uuid "00000000-0000-0000-0000-0000000013b1"
            q-id #uuid "00000000-0000-0000-0000-0000000013b2"
            p (-> (zone-patterns/preset-instance :steps :cell) (assoc :id p-id)
                  (update :params merge {:zones [:auto/left] :steps [[] [:auto/left]]}))
            q (-> (zone-patterns/preset-instance :steps :cell) (assoc :id q-id)
                  (update :params merge {:zones [:auto/right] :steps [[:auto/right] [:auto/right] []]}))
            t {:domain :effect-chains :entity-key [2 1] :effect-instance-id p-id}
            items #(fx/swap-context %1 assoc-in [:chains :effect-chains [2 1] :items] %2)
            c0 (context (-> (domains/build-initial-state)
                            (assoc-in [:chains :effect-chains [2 1]] {:active? true :items [p q]})
                            (assoc-in [:ui :dialogs :step-grid-editor] {:open? true :target t :cursor [0 1]})))
            c1 (items c0 [q {:type :group :id #uuid "00000000-0000-0000-0000-0000000013b3" :items [p]}])
            c2 (items c1 [q])
            c3 (fx/swap-context c2 assoc-in [:chains :effect-chains [3 1]] {:active? true :items [p]})
            c4 (items c3 [q p])]
        (doseq [[why c] [["at first" c0] ["in a group behind Q" c1] ["back in its cell, after Q" c4]]]
          (let [sg (fx/sub-ctx c routing-subs/step-grid t)]
            (is (= p-id (:id sg)) why)
            (is (= [#{} #{:auto/left}] (:lit sg)) why)
            (is (= [0 1] (:cursor sg)) why)))
        (is (nil? (fx/sub-ctx c2 routing-subs/step-grid t)) "gone from its cell: nothing, and not Q in its place")
        (is (nil? (fx/sub-ctx c3 routing-subs/step-grid t)) "in another cell: still nothing")))))

(deftest ref-usage-counts-shows-apart-test
  (let [id #uuid "00000000-0000-0000-0000-0000000000ab"
        s (-> (domains/build-initial-state)
              (assoc-in [:chains :cue-chains] {[0 0] {:items [{:type :preset :preset-id :circle :target :auto/odd}]}})
              (assoc-in [:chains :shows id] {:editor-type :timeline
                                             :tracks [{:id "t1" :type :track :target :auto/odd}]
                                             :items [{:type :preset :id "c1" :preset-id :circle :track-id "t1"
                                                      :timeline/start 0.0 :timeline/duration 4.0}]}))]
    (is (= {:cues 1 :shows 1} (fx/sub-ctx (context s) routing-subs/ref-usage :auto/odd)))
    (is (= {:cues 1 :shows 0} (fx/sub-ctx (context (assoc-in s [:chains :shows] {})) routing-subs/ref-usage :auto/odd))
        "no show: none")))
