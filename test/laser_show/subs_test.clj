(ns laser-show.subs-test
  (:require
   [cljfx.api :as fx]
   [clojure.test :refer [deftest is testing]]
   [laser-show.animation.effects :as effects]
   [laser-show.animation.effects.calibration]
   [laser-show.animation.effects.color]
   [laser-show.animation.effects.intensity]
   [laser-show.animation.effects.points]
   [laser-show.animation.effects.shape]
   [laser-show.animation.effects.zone]
   [laser-show.events.handlers.timing :as timing]
   [laser-show.output.driver]
   [laser-show.routing.zone-patterns :as zone-patterns]
   [laser-show.state.domains :as domains]
   [laser-show.state.persistent :as persistent]
   [laser-show.subs :as subs]
   [laser-show.subs.vibes :as vibe-subs]
   [laser-show.test-support.rig-shows :as rig-shows]
   [laser-show.test-support.starter :as starter]
   [laser-show.test-support.subs :refer [cue-chain base-state context status-write comparison-context grid-cells counting vibe-state counted-calls edit-steps published]]
   [laser-show.timeline.shows :as shows]
   [laser-show.vibes.faders :as faders]))

(deftest cell-display-data-output-test
  (let [ctx (context base-state)]
    (is (= {:col 0 :row 0
            :name "Intro"
            :cue-chain cue-chain
            :preset-count 3
            :first-preset-id :circle
            :active? true
            :selected? true
            :timeline? false
            :has-content? true}
           (fx/sub-ctx ctx subs/cell-display-data 0 0)))
    (testing "empty cell"
      (is (= {:col 3 :row 2
              :name nil
              :cue-chain {:items []}
              :preset-count 0
              :first-preset-id nil
              :active? false
              :selected? false
              :timeline? false
              :has-content? false}
             (fx/sub-ctx ctx subs/cell-display-data 3 2))))
    (testing "what a cell holds: a timeline, or a preset at the top or in a group, enabled or not"
      (let [P {:type :preset :preset-id :circle}
            holds (fn [cue]
                    (-> (update-in base-state [:chains :cue-chains] #(if cue (assoc % [2 1] cue) (dissoc % [2 1])))
                        context
                        (fx/sub-ctx subs/cell-display-data 2 1)
                        (select-keys [:first-preset-id :preset-count :timeline? :has-content?])))
            nothing {:first-preset-id nil :preset-count 0 :timeline? false :has-content? false}
            a-timeline {:first-preset-id nil :preset-count 0 :timeline? true :has-content? true}]
        (is (= nothing (holds nil)) "no cue")
        (is (= nothing (holds {:items []})) "the same as no cue")
        (is (= nothing (holds {:name "Draft" :trigger-mode :retrigger})) "a name and a mode alone")
        (is (= nothing (holds {:name "Draft" :items [{:type :group :items []}]})) "an empty group")
        (is (= nothing (holds {:items [{:preset-id :circle} {:type :effect :effect-id :scale}]}))
            "an untyped item and an effect")
        (is (= {:first-preset-id :circle :preset-count 1 :timeline? false :has-content? true}
               (holds {:items [{:type :group :enabled? false :items [(assoc P :enabled? false)]}]}))
            "a disabled preset in a disabled group")
        (is (= a-timeline (holds {:editor-type :timeline :items []})) "a timeline, without clips")
        (is (= a-timeline (holds {:tracks [{:id :t :type :track}] :items []})) "tracks make it a timeline")
        (is (= a-timeline (holds {:items [{:track-id :t}]})) "so does a clip's track")
        (is (= nothing (holds {:editor-type :cue-chain :tracks [{:id :t :type :track}]}))
            "a cue chain by choice: tracks alone don't make it a timeline")))))

(deftest cell-display-data-ignores-unrelated-changes-test
  (let [ctx (context base-state)
        before (fx/sub-ctx ctx subs/cell-display-data 0 0)]
    (testing "the show clock's status while a show plays"
      (let [ctx' (status-write ctx)]
        (is (identical? before (fx/sub-ctx ctx' subs/cell-display-data 0 0)))))
    (testing "another cell starts playing"
      (let [ctx' (fx/swap-context ctx assoc-in [:playback :active-cues [1 0]] {:run (random-uuid)})]
        (is (identical? before (fx/sub-ctx ctx' subs/cell-display-data 0 0)))))
    (testing "edits to another cell's chain"
      (let [ctx' (fx/swap-context ctx assoc-in [:chains :cue-chains [1 0] :name] "Other")]
        (is (identical? before (fx/sub-ctx ctx' subs/cell-display-data 0 0)))))
    (testing "this cell stops playing"
      (let [ctx' (fx/swap-context ctx update-in [:playback :active-cues] dissoc [0 0])]
        (is (false? (:active? (fx/sub-ctx ctx' subs/cell-display-data 0 0))))))
    (testing "this cell's chain changes"
      (let [ctx' (fx/swap-context ctx assoc-in [:chains :cue-chains [0 0] :name] "Renamed")]
        (is (= "Renamed" (:name (fx/sub-ctx ctx' subs/cell-display-data 0 0))))))))

(deftest effect-cell-display-data-test
  (let [ctx (context base-state)
        before (fx/sub-ctx ctx subs/effect-cell-display-data 0 0)]
    (is (= {:col 0 :row 0
            :name "FX"
            :effect-count 2
            :first-effect-id :scale
            :effect-ids [:scale :rotate]
            :active? true
            :selected? false
            :has-effects? true
            :has-content? true
            :display-text "scale +1"}
           before))
    (testing "unaffected by cue-chain edits and the show clock's status"
      (let [ctx' (-> ctx
                     (fx/swap-context assoc-in [:chains :cue-chains [0 0] :name] "Renamed")
                     (status-write))]
        (is (identical? before (fx/sub-ctx ctx' subs/effect-cell-display-data 0 0)))))
    (testing "what a cell stores, on or off, and whether it holds anything (plan 11 §7)"
      (let [P (zone-patterns/preset-instance :chase :cell)
            cells {[1 0] {:name "Old" :items []}
                   [2 0] {:items [{:type :group :items []}]}
                   [3 0] {:active? true :items [{:effect-id :hue-shift :enabled? false}]}
                   [4 0] {:active? true :items [{:type :group :items [{:type :group :enabled? false
                                                                         :items [P {:effect-id :scale}]}]}]}
                   [0 3] (faders/master-cell)}
            ctx (context (update-in base-state [:chains :effect-chains] merge cells))
            stored (fn [col row]
                     (select-keys (fx/sub-ctx ctx subs/effect-cell-display-data col row)
                                  [:effect-count :first-effect-id :effect-ids :has-effects? :has-content? :display-text]))
            nothing {:effect-count 0 :first-effect-id nil :effect-ids [] :has-effects? false :has-content? false
                     :display-text nil}]
        (is (= nothing (stored 7 3)) "no cell")
        (is (= nothing (stored 1 0)) "a name, and no items")
        (is (= (assoc nothing :has-content? true) (stored 2 0)) "a group: occupied, no effect")
        (is (= {:effect-count 1 :first-effect-id :hue-shift :effect-ids [:hue-shift] :has-effects? true
                :has-content? true :display-text "hue-shift"}
               (stored 3 0))
            "a disabled effect")
        (is (= {:effect-count 2 :first-effect-id :zone-pattern :effect-ids [:zone-pattern :scale] :has-effects? true
                :has-content? true :display-text "zone-pattern +1"}
               (stored 4 0))
            "a pattern and a scale in a disabled group")
        (is (= {:effect-count 1 :first-effect-id :intensity :effect-ids [:intensity] :has-effects? true
                :has-content? true :display-text "intensity"}
               (stored 0 3))
            "the Master")
        (testing "the picker shows the same"
          (doseq [[col row] (conj (keys cells) [7 3])]
            (is (= (merge (select-keys (stored col row) [:effect-count :first-effect-id :effect-ids :has-content?])
                          {:name (get-in cells [[col row] :name])})
                   (fx/sub-ctx ctx vibe-subs/vibe-pick-fx-label col row))
                (str [col row]))))))))

(deftest effects-grid-empty-sub-test
  (testing "no effects cell, or none with an effect in it"
    (is (true? (fx/sub-ctx (context (domains/build-initial-state)) subs/effects-grid-empty?)))
    (is (true? (fx/sub-ctx (context (assoc-in base-state [:chains :effect-chains] {[2 1] {:active? true :items []}}))
                           subs/effects-grid-empty?)))
    (is (true? (fx/sub-ctx (context (assoc-in base-state [:chains :effect-chains]
                                              {[2 1] {:items [{:type :group :items []}]}}))
                           subs/effects-grid-empty?))
        "an empty group is no effect"))
  (testing "one effect, on or off, anywhere"
    (is (false? (fx/sub-ctx (context base-state) subs/effects-grid-empty?)))
    (is (false? (fx/sub-ctx (context (assoc-in base-state [:chains :effect-chains [0 0] :active?] false))
                            subs/effects-grid-empty?))))
  (testing "the Master alone doesn't count: a new project's grid is still a fresh one (05 §11)"
    (let [mastered (starter/apply-starter-effects (domains/build-initial-state))
          empty? #(fx/sub-ctx (context %) subs/effects-grid-empty?)]
      (is (true? (empty? mastered)))
      (is (true? (empty? (assoc-in mastered [:chains :effect-chains [0 3] :active?] false))) "switched off")
      (is (true? (empty? (assoc-in mastered [:chains :effect-chains [5 0]] (get-in mastered [:chains :effect-chains [0 3]]))))
          "moved, or copied: Masters only")
      (is (false? (empty? (assoc-in mastered [:chains :effect-chains [2 1]] {:items [{:effect-id :scale}]})))
          "with another cell that has an effect")
      (is (false? (empty? (update-in mastered [:chains :effect-chains [0 3] :items] conj {:effect-id :scale :enabled? true})))
          "with another effect in its own chain")
      (is (false? (empty? (assoc-in mastered [:chains :effect-chains [0 3] :items 0 :params :amount] 0.5)))
          "its Intensity on a fixed amount: an effect cell like any")
      (testing "a disabled effect is a stored one (plan 11 §7)"
        (is (false? (empty? (update-in mastered [:chains :effect-chains [0 3] :items] conj {:effect-id :scale :enabled? false})))
            "a disabled effect beside the Master")
        (is (false? (empty? (assoc-in mastered [:chains :effect-chains [0 3] :items 0 :enabled?] false)))
            "the Master's Intensity disabled")
        (is (false? (empty? (update-in mastered [:chains :effect-chains [0 3] :items] #(vector {:type :group :enabled? false :items %}))))
            "or in a disabled group")
        (is (false? (empty? (assoc-in mastered [:chains :effect-chains [3 0]]
                                      {:active? true :items [{:effect-id :hue-shift :enabled? false}]})))
            "a disabled effect alone")
        (is (false? (empty? (assoc-in mastered [:chains :effect-chains [4 0]]
                                      {:active? true :items [{:type :group :items [{:type :group :enabled? false
                                                                                    :items [(zone-patterns/preset-instance :chase :cell)
                                                                                            {:effect-id :scale}]}]}]})))
            "a pattern and a scale in a disabled group")
        (is (true? (empty? (assoc-in mastered [:chains :effect-chains [2 0]] {:items [{:type :group :items []}]})))
            "a group alone: no effect yet")))))

(def ^:private grid-state
  (-> base-state
      (assoc-in [:effects :selected-cell] [0 0])
      (assoc-in [:chains :effect-chains [2 0]] {:items [{:type :group :items [{:type :effect :effect-id :hue-shift}]}]})))

(defn- rebuilt
  [counts ctx]
  (reset! counts {})
  (let [displays (into {} (for [[kind sub] [[:cue subs/cell-display-data] [:fx subs/effect-cell-display-data]]
                                [col row] grid-cells]
                            [[kind [col row]] (fx/sub-ctx ctx sub col row)]))]
    (is (every? #{1} (vals @counts)) "no cell built twice")
    [displays (set (keys @counts))]))

(deftest grid-selection-rebuilds-only-old-and-new-cells-test
  (counting
   {#'subs/cell-display-data :cue #'subs/effect-cell-display-data :fx}
   (fn [counts]
     (let [ctx (comparison-context grid-state)
           [before warm] (rebuilt counts ctx)
           selected (fn [displays & cells] (mapv #(:selected? (displays %)) cells))
           kept? (fn [after changed]
                   (every? #(identical? (before %) (after %)) (remove changed (keys before))))
           A1 [:cue [0 0]] A2 [:cue [1 0]]]
       (is (= 64 (count warm)) "warm: each cell of both grids built once")
       (testing "the cue grid's selection moves from A1 to A2: those two cells, no other"
         (let [[after ran] (rebuilt counts (fx/swap-context ctx assoc-in [:grid :selected-cell] [1 0]))]
           (is (= #{A1 A2} ran))
           (is (= [true false] (selected before A1 A2)))
           (is (= [false true] (selected after A1 A2)))
           (is (= (map #(dissoc (before %) :selected?) [A1 A2]) (map #(dissoc (after %) :selected?) [A1 A2]))
               "only :selected? changes")
           (is (kept? after #{A1 A2}) "the other 30 cells and the effects grid: the same maps")))
       (testing "the effects grid's, on its own"
         (let [[after ran] (rebuilt counts (fx/swap-context ctx assoc-in [:effects :selected-cell] [1 0]))]
           (is (= #{[:fx [0 0]] [:fx [1 0]]} ran))
           (is (= [true false] (selected before [:fx [0 0]] [:fx [1 0]])))
           (is (= [false true] (selected after [:fx [0 0]] [:fx [1 0]])))
           (is (kept? after #{[:fx [0 0]] [:fx [1 0]]}) "the cue grid and the other 30: the same maps")))
       (testing "the same cell selected again: none"
         (let [[after ran] (rebuilt counts (fx/swap-context ctx assoc-in [:grid :selected-cell] [0 0]))]
           (is (= #{} ran))
           (is (kept? after #{}))))
       (testing "no cell selected, then one: a cell each time"
         (let [none (fx/swap-context ctx assoc-in [:grid :selected-cell] nil)
               [after-none ran] (rebuilt counts none)
               [after ran'] (rebuilt counts (fx/swap-context none assoc-in [:grid :selected-cell] [1 0]))]
           (is (= #{A1} ran))
           (is (= [false false] (selected after-none A1 A2)))
           (is (= #{A2} ran'))
           (is (= [false true] (selected after A1 A2)))))))))

(deftest dark-status-test
  (let [status #(fx/sub-ctx (context %) subs/dark-status)
        base (vibe-state)
        held (-> base
                 (assoc-in [:playback :active-cues] {[0 0] {:run :a} [1 0] {:run :b}})
                 (assoc-in [:playback :playing?] false))]
    (is (nil? (status base)) "stopped with nothing held")
    (is (nil? (status (assoc-in held [:playback :playing?] true))) "playing")
    (is (= {:state :stopped :held 2 :chip "STOPPED · 2 cues held" :line "STOPPED · 2 cues held"
            :tooltip "Space brings them back. A cue you start now plays on its own, and these are let go."}
           (status held)))
    (is (= {:state :blackout :held 2 :chip "BLACKOUT · 2 cues held"
            :line "BLACKOUT · 2 cues held · Space brings them back"
            :tooltip "Dark until something starts. Space brings back what was playing; a cue you start now plays on its own."}
           (status (assoc-in held [:vibe-runtime :blackout?] true))))
    (is (= [:blackout 0 "BLACKOUT" "BLACKOUT · start something to bring the light back"]
           ((juxt :state :held :chip :line) (status (assoc-in base [:vibe-runtime :blackout?] true))))
        "BLACKOUT with nothing held")
    (is (= {:state :estop :held 0 :chip "E-STOP" :line "E-STOP · hold E-STOP 1 s to clear it"
            :tooltip "Nothing lights until E-STOP is held for 1 s. Every cue stopped, and none comes back when it clears."}
           (status (assoc-in base [:vibe-runtime :estop?] true))))
    (is (= "STOPPED · 1 cue held" (:chip (status (update-in held [:playback :active-cues] dissoc [1 0])))))
    (testing "the E-STOP button's hold"
      (is (= {:on? false :held-at nil} (fx/sub-ctx (context base) subs/estop-control)))
      (is (= {:on? true :held-at 9500}
             (fx/sub-ctx (context (update base :vibe-runtime assoc :estop? true :held {:estop {:at 9500 :src :pad}}))
                         subs/estop-control))))
    (testing "BLACKOUT's light"
      (is (false? (fx/sub-ctx (context base) subs/blackout-on?)))
      (is (true? (fx/sub-ctx (context (assoc-in base [:vibe-runtime :blackout?] true)) subs/blackout-on?))))))

(def ^:private playing-state
  (-> base-state
      (assoc-in [:chains :cue-chains [0 1]] {:items [{:type :preset :preset-id :star}]})
      (assoc-in [:playback :active-cues] {[0 1] {:run #uuid "00000000-0000-0000-0000-000000000003"}
                                          [1 0] {:run #uuid "00000000-0000-0000-0000-000000000002"}
                                          [0 0] {:run #uuid "00000000-0000-0000-0000-000000000001"}})
      (assoc-in [:playback :playing?] true)))

(defn- after [state & event-types]
  (reduce (fn [s t] (:state (timing/handle {:event/type t :state s}))) state event-types))

(deftest output-held-sub-test
  (let [held? #(fx/sub-ctx (context %) subs/output-held?)
        held #(fx/sub-ctx (context %) subs/held-cue-count)]
    (testing "while cues play, nothing is held"
      (is (false? (held? playing-state)))
      (is (zero? (held playing-state))))
    (testing "Stop is the blackout: it leaves the cues in play, and holds them"
      (is (true? (held? (after playing-state :transport/stop))))
      (is (= 3 (held (after playing-state :transport/stop)))))
    (testing "Play resumes them"
      (is (false? (held? (after playing-state :transport/stop :transport/play))))
      (is (zero? (held (after playing-state :transport/stop :transport/play)))))
    (testing "with no cue left there is nothing to hold, playing or not"
      (let [none (assoc-in playing-state [:playback :active-cues] {})]
        (is (false? (held? none)))
        (is (false? (held? (after none :transport/stop))))
        (is (zero? (held (after none :transport/stop))))))
    (testing "plan 03 example 2: the end of a held cue after Stop leaves the other held, until Play"
      (let [two (update-in playing-state [:playback :active-cues] dissoc [0 1])
            stopped (after two :transport/stop)
            end {:event/type :show-clock/cue-ended :cell [0 0] :run #uuid "00000000-0000-0000-0000-000000000001"
                 :position-ids {:restart (get-in stopped [:playback :requests :restart :id]) :seek nil}}
            ended (:state (timing/handle (assoc end :state stopped)))
            playing (after ended :transport/play)]
        (is (= 2 (held stopped)))
        (is (= [true 1] [(held? ended) (held ended)]))
        (is (= [] (fx/sub-ctx (context ended) subs/playing-cues)) "nothing plays while it holds")
        (is (= {:state ended} (timing/handle (assoc end :state ended))) "a duplicate changes nothing")
        (is (= [false 0] [(held? playing) (held playing)]))
        (is (= [[1 0]] (map (juxt :col :row) (fx/sub-ctx (context playing) subs/playing-cues))))))))

(deftest playing-cues-sub-test
  (let [ctx (context playing-state)
        cues (fx/sub-ctx ctx subs/playing-cues)]
    (testing "row by row, as the grid reads (A1, A2, then B1), with what each cell is named from"
      (is (= [{:col 0 :row 0 :name "Intro" :first-preset-id :circle :preset-count 3 :timeline? false}
              {:col 1 :row 0 :name nil :first-preset-id :line :preset-count 1 :timeline? false}
              {:col 0 :row 1 :name nil :first-preset-id :star :preset-count 1 :timeline? false}]
             cues)))
    (testing "unchanged by what changes inside the cues' intents (a pause, a seek) and the show clock's status"
      (let [ctx' (-> ctx
                     (fx/swap-context assoc-in [:playback :active-cues [0 0] :paused?] true)
                     (status-write))]
        (is (identical? cues (fx/sub-ctx ctx' subs/playing-cues)))))
    (testing "a cue that stops leaves the list"
      (is (= [[0 0] [0 1]]
             (map (juxt :col :row)
                  (fx/sub-ctx (fx/swap-context ctx update-in [:playback :active-cues] dissoc [1 0])
                              subs/playing-cues)))))
    (testing "nothing plays while Stop holds them"
      (is (= [] (fx/sub-ctx (context (after playing-state :transport/stop)) subs/playing-cues))))))

(deftest playing-cues-skips-show-keys-test
  (let [u #uuid "00000000-0000-0000-0000-0000000005a1"
        with-show (-> playing-state
                      (assoc-in [:chains :shows u] {:editor-type :timeline :items []})
                      (assoc-in [:playback :active-cues (shows/play-key u)] {:run #uuid "00000000-0000-0000-0000-000000000004"}))]
    (testing "a show playing beside them: the grid's cues, in grid order, and no throw"
      (is (= [[0 0] [1 0] [0 1]] (map (juxt :col :row) (fx/sub-ctx (context with-show) subs/playing-cues)))))
    (testing "a show alone: no grid cue plays"
      (is (= [] (fx/sub-ctx (context (assoc-in with-show [:playback :active-cues]
                                               {(shows/play-key u) {:run #uuid "00000000-0000-0000-0000-000000000004"}}))
                            subs/playing-cues))))
    (testing "Stop holds the show too"
      (is (= 4 (fx/sub-ctx (context (after with-show :transport/stop)) subs/held-cue-count))))))

(deftest playing-cues-sorts-only-on-membership-change-test
  (let [[sorts counted] (counted-calls #'subs/cue-cells-in-grid-order)
        cue (fn [col row cue-name preset-id n timeline?]
              {:col col :row row :name cue-name :first-preset-id preset-id :preset-count n :timeline? timeline?})
        a1 (cue 0 0 "Intro" :circle 3 false)
        a2 (cue 1 0 nil :line 1 false)
        b1 (cue 0 1 nil :star 1 false)
        a3 (cue 2 0 nil :wave 1 false)
        opener (assoc a1 :name "Opener")
        steps (concat
               (for [i (range 20)]
                 [(str "the show clock's status, " i) #(assoc-in % [:backend :timecode :at-ms] i) nil 1])
               [["the grid's selection" #(assoc-in % [:grid :selected-cell] [1 0]) nil 1]
                ["A1 started again" #(assoc-in % [:playback :active-cues [0 0]] {:run #uuid "00000000-0000-0000-0000-000000000004"}) nil 1]
                ["A1 paused" #(assoc-in % [:playback :active-cues [0 0] :paused?] true) nil 1]
                ["A1 renamed" #(assoc-in % [:chains :cue-chains [0 0] :name] "Opener") [opener a2 b1] 1]
                ["a preset more in A2" #(update-in % [:chains :cue-chains [1 0] :items] conj {:type :preset :preset-id :square})
                 [opener (assoc a2 :preset-count 2) b1] 1]
                ["B1 a timeline" #(assoc-in % [:chains :cue-chains [0 1] :editor-type] :timeline)
                 [opener (assoc a2 :preset-count 2) (assoc b1 :timeline? true)] 1]
                ["A3 starts" #(-> %
                                  (assoc-in [:chains :cue-chains [2 0]] {:items [{:type :preset :preset-id :wave}]})
                                  (assoc-in [:playback :active-cues [2 0]] {:run #uuid "00000000-0000-0000-0000-000000000005"}))
                 [opener (assoc a2 :preset-count 2) a3 (assoc b1 :timeline? true)] 2]
                ["A2 stops" #(update-in % [:playback :active-cues] dissoc [1 0]) [opener a3 (assoc b1 :timeline? true)] 3]
                ["Stop holds them" #(after % :transport/stop) [] 3]
                ["Play" #(after % :transport/play) [opener a3 (assoc b1 :timeline? true)] 3]])
        shown (fn [ctx] {:cues (fx/sub-ctx ctx subs/playing-cues) :sorts @sorts})]
    (with-redefs [subs/cue-cells-in-grid-order counted]
      (let [walk (edit-steps playing-state shown (map second steps))
            [_ _ start] (first walk)]
        (is (= [a1 a2 b1] (:cues start)) "row by row: A1, A2, then B1")
        (is (= 1 (:sorts start)))
        (doseq [[[what _ cues sorts] [_ _ before] [_ _ after]] (map vector steps walk (rest walk))]
          (if cues
            (is (= cues (:cues after)) what)
            (is (identical? (:cues before) (:cues after)) what))
          (is (= sorts (:sorts after)) (str what ": sorted again only when the cells in play change")))))))

(deftest cue-warning-sub-test
  (let [ring #uuid "00000000-0000-0000-0000-0000000000a1"
        named #uuid "00000000-0000-0000-0000-0000000000a2"
        warning {:projector :p3 :points 1750 :fps 14 :min-fps 20 :scan-rate 25000 :item {:id ring :points 1200}}
        state (-> (domains/build-initial-state)
                  (assoc :projectors {:p3 {:name "Laser R"}})
                  (assoc-in [:chains :cue-chains [2 0]] {:items [{:id ring :type :preset :preset-id :circle}
                                                                 {:id named :type :preset :preset-id :wave :name "Swell"}]})
                  (assoc-in [:backend :streaming :cue-warnings] {[2 0] warning}))
        ctx (context state)]
    (is (= (assoc warning :laser "Laser R" :item-name "Circle") (fx/sub-ctx ctx subs/cue-warning 2 0))
        "with the laser's name, and its heaviest item's (a preset's)")
    (is (nil? (fx/sub-ctx ctx subs/cue-warning 3 0)) "a cue with none")
    (is (= "Swell" (:item-name (fx/sub-ctx (context (assoc-in state [:backend :streaming :cue-warnings [2 0] :item :id] named))
                                           subs/cue-warning 2 0)))
        "an item's own name first")
    (is (not (contains? (fx/sub-ctx (context (update-in state [:backend :streaming :cue-warnings [2 0]] dissoc :item))
                                    subs/cue-warning 2 0)
                        :item-name))
        "no item counts (its editor is closed): no item")))

(deftest key-cue-warning-on-a-show-test
  (let [u #uuid "6f1c0000-0000-0000-0000-000000000001"
        ring #uuid "00000000-0000-0000-0000-0000000000a1"
        warning {:projector :p3 :points 1750 :fps 14 :min-fps 20 :scan-rate 25000 :item {:id ring :points 1200}}
        state (-> (domains/build-initial-state)
                  (assoc :projectors {:p3 {:name "Laser R"}})
                  (assoc-in [:chains :shows u] {:editor-type :timeline :items [{:id ring :type :preset :preset-id :circle}]})
                  (assoc-in [:chains :cue-chains [2 0]] {:items [{:id ring :type :preset :preset-id :wave :name "Swell"}]})
                  (assoc-in [:backend :streaming :cue-warnings] {[:show u] warning}))
        ctx (context state)]
    (is (= (assoc warning :laser "Laser R" :item-name "Circle") (fx/sub-ctx ctx subs/key-cue-warning [:show u]))
        "keyed by the show's playback key, its item named from the show")
    (is (nil? (fx/sub-ctx ctx subs/key-cue-warning [:show #uuid "6f1c0000-0000-0000-0000-000000000002"])) "another show has none")
    (is (nil? (fx/sub-ctx ctx subs/cue-warning 2 0)) "the grid cell has none of the show's")
    (is (= "Swell" (:item-name (fx/sub-ctx (context (assoc-in state [:backend :streaming :cue-warnings] {[2 0] warning}))
                                           subs/key-cue-warning [2 0])))
        "a grid cell's key reads the cell, as cue-warning does")))

(deftest can-paste-test
  (let [targets [:cue-chain-items :item-effects :cue-chain :effects-cell :step-grid]
        with-clip #(context (assoc-in base-state [:ui :clipboard] %))
        lit (fn [ctx] (set (filter #(fx/sub-ctx ctx subs/can-paste? %) targets)))]
    (testing "nothing copied in this app yet: every Paste is on"
      (is (= (set targets) (lit (context (assoc-in base-state [:ui :clipboard] nil))))))
    (testing "a clip: only the targets that take it"
      (is (= #{:cue-chain-items}
             (lit (with-clip {:type :cue-chain-items :items [{:type :preset :preset-id :circle}] :copied-at 1}))))
      (is (= #{:item-effects}
             (lit (with-clip {:type :item-effects :effects [{:effect-id :scale}] :copied-at 1}))))
      (is (= #{:cue-chain :cue-chain-items}
             (lit (with-clip {:type :cue-chain :data {:items [{:type :preset :preset-id :circle}]} :copied-at 1})))
          "Step 4b: a cue list takes a copied cell's items")
      (is (= #{:effects-cell :item-effects}
             (lit (with-clip {:type :effects-cell :data {:items [{:effect-id :scale}]} :copied-at 1})))
          "Step 4b: an effect list takes a copied effects cell's effects")
      (is (= #{} (lit (with-clip {:type :cue-chain :data {:items []} :copied-at 1})))
          "Step 4b: an empty cell's clip, nowhere")
      (is (= #{:step-grid} (lit (with-clip {:type :step-grid :grid {:zones [:auto/left] :steps [[:auto/left]]} :copied-at 1})))))))

(deftest effect-bank-follows-published-effects-test
  (let [scale (effects/get-effect :scale)
        n (count (effects/list-effects))
        bank #(fx/sub-ctx %1 subs/effect-bank-categories %2)
        in-bank (fn [ctx scope id] (some #(when (= id (:id %)) %) (apply concat (vals (bank ctx scope)))))
        ctx (published (context base-state))
        offered (bank ctx :item)]
    (is (= {} (bank (context base-state) :item)) "nothing before the registries are published")
    (testing "what each bank offers"
      (is (= #{:shape :color :intensity} (set (keys offered))) "a cue's: no Zone tab, nothing for calibration alone")
      (is (= #{:zone-pattern :reroute} (set (map :id (:zone (bank ctx :global))))) "the effects grid's Zone tab")
      (is (some? (in-bank ctx :item :decimate)) "a shape effect that calibrates too")
      (is (nil? (in-bank ctx :item :axis-transform)) "a calibration effect")
      (is (= (dissoc scale :apply-transducer) (in-bank ctx :item :scale)) "an effect as data: its definition without its function"))
    (is (identical? offered (bank (published ctx) :item)) "published again, unchanged: the same")
    (try
      (effects/register-effect! (-> scale (assoc :name "Size") (assoc-in [:parameters 0 :default] 7.0)))
      (is (= n (count (effects/list-effects))) "as many effects as before")
      (let [ctx' (published ctx)]
        (is (= "Size" (:name (in-bank ctx' :item :scale))) "re-registered, and published: its new name")
        (is (= 7.0 (get-in (in-bank ctx' :item :scale) [:parameters 0 :default])) "and its new default")
        (is (= "Size" (:name (in-bank ctx' :global :scale))) "in the effects grid's bank too"))
      (finally
        (effects/register-effect! scale)))))

(deftest preview-grid-layout-without-key-is-domain-default-test
  (let [files (assoc-in (rig-shows/show-file "starter") ["project-metadata.edn" :config :preview] {:show-labels? false})
        opened (persistent/apply-loaded-project (rig-shows/rig-state) files "no-layout.zip")]
    (is (= (get-in (domains/build-initial-state) [:config :preview :grid-layout])
           (subs/preview-grid-layout (context opened)))
        "a saved preview without a layout opens with the domain's")
    (is (false? (get-in opened [:config :preview :show-labels?])) "what it saved stays")))

(deftest show-ilda-files-test
  (let [file (fn [sha n] {:sha sha :name n :frames 3})
        clip (fn [f] {:type :preset :preset-id :ilda :params {:file f}})
        s (-> (domains/build-initial-state)
              (assoc-in [:chains :cue-chains [0 0] :items] [(clip (file "b" "zeta.ild")) (clip (file "a" "alpha.ild"))])
              (assoc-in [:chains :shows #uuid "00000000-0000-4000-8000-0000000000f1" :items] [(clip (file "b" "zeta.ild")) (clip (file "c" "mid.ild"))]))]
    (is (= ["alpha.ild" "mid.ild" "zeta.ild"] (mapv :name (fx/sub-ctx (context s) subs/ilda-files-in-use))))
    (is (= [] (fx/sub-ctx (context (domains/build-initial-state)) subs/ilda-files-in-use)))))
