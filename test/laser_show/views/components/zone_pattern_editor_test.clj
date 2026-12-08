(ns laser-show.views.components.zone-pattern-editor-test
  "What the pattern editor says (zones plan Z5, 07 §7.1, §7.2): the Pattern
   chip's text and tooltip, the rows each style shows, a cell's tooltip, and
   how a pattern folds onto this rig."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.targets :as targets]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.views.components.zone-pattern-editor :as zone-pattern-editor]))

(def ^:private names
  (targets/names [{:id :all :name "All" :kind :all} {:id :auto/left :name "Left" :kind :auto}
                  {:id :graphics :name "Graphics" :kind :custom}]
                 {}))

(defn- preset [style where & {:as more}]
  (update (zone-patterns/preset-instance style where) :params merge more))

(deftest chip-text-test
  (is (= "None" (zone-pattern-editor/chip-text nil names)) "07 §7.3: Pattern: None")
  (is (= "Alternate · A ⇄ B" (zone-pattern-editor/chip-text (preset :alternate :cue) names)))
  (is (= "Chase · every laser" (zone-pattern-editor/chip-text (preset :chase :cue) names)))
  (is (= "Shift · A → B" (zone-pattern-editor/chip-text (preset :shift :cue) names)) "its preset, over A and B (Q-ZV4 A)")
  (is (= "Shift · A → B → C → D" (zone-pattern-editor/chip-text (preset :shift :cue :zones [:zone/a :zone/b :zone/c :zone/d]) names)))
  (is (= "None" (zone-pattern-editor/chip-text (assoc (preset :swap :cue) :enabled? false) names)) "a disabled one is none")
  (testing "a step grid: its length and rows (zones plan Z6)"
    (is (= "Steps · 8 · A B" (zone-pattern-editor/chip-text (preset :steps :cue) names)))
    (is (= "Zone pattern: Steps. Moves the All picture on 8 steps over A B, 2 steps a beat, from the cue's start."
           (zone-pattern-editor/chip-tooltip (preset :steps :cue) names)))
    (is (= "Zone pattern: Steps on 8 steps over A B, 2 steps a beat (show beats)"
           (zone-pattern-editor/cell-tooltip (:params (preset :steps :cell)) names))))
  (testing "its tooltip says what it does, in the doc's words"
    (is (= "Zone pattern: Alternate. Moves the All picture A ⇄ B, 1 step a beat, from the cue's start."
           (zone-pattern-editor/chip-tooltip (preset :alternate :cue) names)))
    (is (= "Zone pattern: Chase. Takes turns with what's in the zones across every laser, 2 steps a beat, on the show's beats."
           (zone-pattern-editor/chip-tooltip (preset :chase :cue :source :zones :rate 2.0 :clock :global) names)))
    (is (= "Zone pattern: Swap. Trades what's in A ⇄ B, 1 step on each HIT."
           (zone-pattern-editor/chip-tooltip (preset :swap :cue :step-on :hit) names)))
    (is (= "Zone pattern: Shift. Moves what's in the zones along A → B → C → D, 1 step every 2 beats, from the cue's start, starting again at each FLASH."
           (zone-pattern-editor/chip-tooltip (preset :shift :cue :zones [:zone/a :zone/b :zone/c :zone/d] :rate 0.5 :restart-on :flash) names)))
    (is (= "No zone pattern: the cue's pictures stay in the zones they're drawn into. Pick a style to move them on the beat or on a press."
           (zone-pattern-editor/chip-tooltip nil names))))
  (testing "a cell's tooltip (07 §7.2)"
    (is (= "Zone pattern: Chase across every laser, 2 steps a beat (show beats)"
           (zone-pattern-editor/cell-tooltip (:params (preset :chase :cell :rate 2.0)) names)))
    (is (= "Zone pattern: Alternate A ⇄ B, 1 step a beat (each cue from its start)"
           (zone-pattern-editor/cell-tooltip (:params (preset :alternate :cue)) names)))
    (is (= "Zone pattern: Swap A ⇄ B, 1 step on each ACCENT" (zone-pattern-editor/cell-tooltip (:params (preset :swap :cell :step-on :accent)) names)))))

(deftest style-menu-says-the-preset-lanes-test
  (is (= ["A ⇄ B" "across every laser" "across every laser" "across every laser" "A → B" "A ⇄ B (what's in them)"]
         (mapv #(zone-pattern-editor/style-lanes % names) zone-patterns/rule-styles))
      "07 §7.1: each style by its preset")
  (testing "zones revisions ZV3: a zone by its name"
    (let [named (targets/names [{:id :all :name "All" :kind :all}] {:zone/a "Drops" :zone/b "Fans"})]
      (is (= ["Drops ⇄ Fans" "across every laser" "across every laser" "across every laser" "Drops → Fans"
              "Drops ⇄ Fans (what's in them)"]
             (mapv #(zone-pattern-editor/style-lanes % named) zone-patterns/rule-styles))))))

(deftest rows-per-style-test
  (let [base [:style :follow-pads? :zones]]
    (is (= (into base [:source :rate :step-on :clock :restart-on :offset]) (zone-pattern-editor/rows :alternate :clock))
        "Alternate: Moves; Count from and Restart on while Step on is the beat")
    (is (= (into base [:source :rate :step-on :clock :restart-on :offset :path :width]) (zone-pattern-editor/rows :chase :clock)) "Chase: Path and Width")
    (is (= (into base [:source :rate :step-on :clock :restart-on :offset :width]) (zone-pattern-editor/rows :ping-pong :clock)) "Ping-pong: Width")
    (is (= (into base [:source :rate :step-on :clock :restart-on :offset :width :seed]) (zone-pattern-editor/rows :random :clock)) "Random: Width and Seed")
    (is (= (into base [:rate :step-on :clock :restart-on :offset]) (zone-pattern-editor/rows :shift :clock)) "Shift moves what's in the zones: no Moves")
    (is (= (into base [:rate :step-on :offset]) (zone-pattern-editor/rows :swap :hit)) "on a press: no Count from, no Restart on")
    (is (= [:style :follow-pads? :steps :source :rate :step-on :clock :restart-on :offset] (zone-pattern-editor/rows :steps :clock))
        "a step grid (zones plan Z6): its small grid in place of Zones, whose rows are the grid's")
    (is (some #{:steps} (zone-pattern-editor/rows nil :clock)) "a style a modulator picks: the grid's row too")
    (is (= :pair (zone-pattern-editor/lane-mode :swap)) "Swap's zones are two pickers")
    (is (= :list (zone-pattern-editor/lane-mode :chase))))
  (testing "a Map cycle's"
    (is (= [:maps :rate :path :step-on :offset] (zone-pattern-editor/cycle-rows)))))

(defn- lasers [n]
  (into {} (for [k (range 1 (inc n))]
             [(keyword (str "p" k)) {:name (str "Laser " k) :host (str "10.0.0." k) :enabled? true :zone-groups []}])))

(deftest fold-text-test
  (let [state (fn [n & {:as more}] (merge {:projectors (lasers n) :zone-map {:active :map/left-right}} more))
        ab (:params (preset :alternate :cue))]
    (is (= "This rig (1 laser, Left / Right): A is its left half, B its right half." (zone-pattern-editor/fold-text (state 1) ab names)))
    (is (= "This rig (3 lasers, Left / Right): A is Laser 1 and the left half of Laser 2; B the right half of Laser 2 and Laser 3."
           (zone-pattern-editor/fold-text (state 3) ab names)))
    (is (= "This rig (2 lasers, Odd / Even): A is Laser 1; B Laser 2." (zone-pattern-editor/fold-text (state 2 :zone-map {:active :map/odd-even}) ab names)))
    (is (= "Under Unison every zone is All, so this pattern doesn't move." (zone-pattern-editor/fold-text (state 3 :zone-map {:active :map/unison}) ab names)))
    (is (= "This rig (3 lasers): Laser 1, Laser 2 and Laser 3, left to right." (zone-pattern-editor/fold-text (state 3) (:params (preset :chase :cue)) names)))
    (is (= "This rig (1 laser): its left half, then its right half." (zone-pattern-editor/fold-text (state 1) (:params (preset :chase :cue)) names)))
    (is (= "No laser is on, so this pattern has nowhere to send anything." (zone-pattern-editor/fold-text (state 0) ab names)))
    (is (= "This rig (2 lasers, Left / Right): A is Laser 1; Graphics nothing."
           (zone-pattern-editor/fold-text (state 2 :zone-groups {:graphics {:name "Graphics"}}) (assoc ab :zones [:zone/a :graphics]) names))
        "a place that reaches no laser says so")))

(deftest a-bad-saved-rate-is-drawn-as-not-whole-test
  (testing "review 04 A1: a :rate of ##Inf or past the long range reads as a number that isn't whole, no throw"
    (is (= "Infinity steps a beat" (zone-pattern-editor/rate-words {:rate ##Inf})))
    (is (= "10000000000000000000.0 steps a beat" (zone-pattern-editor/rate-words {:rate 1e19})))
    (is (= "NaN steps a beat" (zone-pattern-editor/rate-words {:rate ##NaN})))
    (is (= "2 steps a beat" (zone-pattern-editor/rate-words {:rate 2.0}))))
  (testing "the Map cycle's Every, at a rate so small its beats pass the long range"
    (is (= "25000000000000000000.0 bars" (#'zone-pattern-editor/every-text :clock 1e-20)))
    (is (= "2 bars" (#'zone-pattern-editor/every-text :clock 0.125)))))
