(ns laser-show.views.step-grid-desc-test
  "What the step grid window says for a state, as descriptions
   (test-support.desc): each row's zone and where it goes under the map in
   use, the note on a zone that goes nowhere, the guard while the
   pattern's keyframes are on, and the fold beside the pattern window's.
   Clicking, dragging and typing a pattern is
   laser-show.ui-test.step-grid-test's."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.subs :as subs]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.dialogs.step-grid-editor :as step-grid-dialog]
            [laser-show.views.dialogs.zone-pattern-editor :as zone-pattern-dialog]))

(def ^:private cue-target
  {:domain :cue-zone-patterns :entity-key [0 0] :effect-instance-id #uuid "00000000-0000-0000-0000-00000000a6a1"})

(defn- pattern-path [& ks] (into [:chains :cue-chains [0 0] :zone-patterns 0] ks))

(defn- grid-on-a1
  [zones]
  (-> (desc/starter-state)
      (assoc-in [:chains :cue-chains [0 0] :name] "Beams")
      (assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                [(-> (zone-patterns/preset-instance :steps :cue)
                     (assoc :id (:effect-instance-id cue-target))
                     (assoc-in [:params :zones] zones))])
      (desc/run {:event/type :step-grid/open :target cue-target})))

(defn- step-grid-window
  [state]
  (desc/render (desc/context state) {:fx/type step-grid-dialog/step-grid-editor-dialog}))

(defn- pattern-window
  [state]
  (desc/render (desc/context state) {:fx/type zone-pattern-dialog/zone-pattern-editor-dialog}))

(defn- row-texts
  [tree n]
  (mapv #(:text (desc/by-id tree (str "step-row-" %))) (range n)))

(defn- disables-the-body?
  [tree]
  (boolean (some #(and (true? (:disable %)) (desc/by-id (dissoc % :disable) "step-grid-body")) (desc/descs tree))))

(defn- hints
  [trees]
  (into [] (comp (mapcat #(desc/with-class % "zone-pattern-hint")) (keep :text)) trees))

(deftest rows-say-where-they-go-test
  (let [s0 (grid-on-a1 [:zone/a :zone/b :zone/c])
        tree (step-grid-window s0)]
    (is (= ["A → Left" "B → Right" "C → nothing ⚠"] (row-texts tree 3)))
    (is (= "C goes nowhere under Left / Right." (:text (desc/by-id tree "step-grid-lane-note"))))
    (is (false? (disables-the-body? tree)))
    (testing "the map switches, and so do the rows"
      (is (= ["A → Odd" "B → Even"] (row-texts (step-grid-window (assoc-in s0 [:zone-map :active] :map/odd-even)) 2))))
    (testing "while the pattern's keyframes are on, the grid is greyed out and says why"
      (let [tree (step-grid-window (assoc-in s0 (pattern-path :keyframe-modulator) {:enabled? true :keyframes []}))]
        (is (= "This pattern's keyframes are on. Switch them off to edit its grid." (:text (desc/by-id tree "step-grid-guard"))))
        (is (true? (disables-the-body? tree)))))
    (testing "a pattern that isn't a grid yet, Every laser over three lasers: rows A, B and C, and the fold says where they
              go. Each window asks the fold for the lane it shows, the same one after each rate (reactivity plan 37)"
      (let [lanes (atom [])
            sub-ctx fx/sub-ctx
            s (-> s0
                  (assoc :projectors (into {} (for [k (range 1 4)]
                                                [(keyword (str "p" k)) {:name (str "Laser " k) :host (str "10.0.0." k)
                                                                        :enabled? true :zone-groups []}])))
                  (assoc-in [:zone-map :active] :map/left-right)
                  (assoc-in [:chains :cue-chains [0 0] :zone-patterns]
                            [(assoc (zone-patterns/preset-instance :chase :cue) :id (:effect-instance-id cue-target))])
                  (desc/run {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key [0 0]}}))
            windows (fn [s] [(step-grid-window s) (pattern-window s)])]
        (with-redefs [fx/sub-ctx (fn [context f & args]
                                   (when (= f subs/pattern-fold) (swap! lanes conj (first args)))
                                   (apply sub-ctx context f args))]
          (let [[grid pattern] (windows s)]
            (is (= "This rig (3 lasers, Left / Right): A is Laser 1 and the left half of Laser 2; B the right half of Laser 2 and Laser 3; C goes nowhere."
                   (:text (desc/by-id grid "step-grid-fold"))))
            (is (= ["A → Left" "B → Right" "C → nothing ⚠"] (row-texts grid 3)))
            (is (= "This rig (3 lasers): Laser 1, Laser 2 and Laser 3, left to right." (:text (desc/by-id pattern "zone-pattern-fold")))))
          (doseq [[rate words] [[0.5 "1 step every 2 beats"] [0.25 "1 step every 4 beats"] [2.0 "2 steps a beat"]]]
            (is (= [words words] (hints (windows (assoc-in s (pattern-path :params :rate) rate)))) (str "each window at rate " rate))))
        (is (<= 6 (count @lanes)) "each window, at each rate")
        (is (= #{[:zone/a :zone/b :zone/c] [:lane/lasers]} (set @lanes)) "the grid's rows, and the pattern's lane: never params")
        (is (every? vector? @lanes))))))
