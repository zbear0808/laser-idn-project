(ns laser-show.input.learn-test
  "The learn listener's capture rule as data: which input an attempt takes
   (takes?), and a fader's learn's first values and movement (fader-step)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.input.events :as input-events]
            [laser-show.input.learn :as learn]))

(defn- cc [control v] (input-events/control-change :midi 0 control v))

(defn- osc-press [v & {:as marks}] (merge (input-events/trigger :osc "/a" :pressed) {:path "/a" :value v} marks))

(deftest takes-is-a-role-or-pad-learns-rule-test
  (let [press {:capture :press}
        observe {:capture :observe :source :midi}]
    (doseq [[label attempt event expected]
            [["a note on, for a press" press (input-events/note-on :midi 0 36 1.0) true]
             ["a button, for a press" press (input-events/trigger :gamepad [0 :a] :pressed) true]
             ["a CC never captures a role's or a pad's learn" press (cc 1 0.9) false]
             ["a note off isn't a press" press (input-events/note-off :midi 0 36) false]
             ["a button let go isn't a press" press (input-events/trigger :osc "/hit" :released) false]
             ["an OSC address at full, for a press" press (osc-press 1.0) true]
             ["an OSC address known as a fader (input.osc's mark) is never a press" press (osc-press 0.37 :fader? true) false]
             ["nor at full" press (osc-press 1.0 :fader? true) false]
             ["a note mapped from an OSC fader: the same" press (assoc (input-events/note-on :osc 0 3 1.0) :fader? true) false]
             ["and from a button" press (input-events/note-on :osc 0 3 1.0) true]
             ["a soft MIDI note is a press" press (input-events/note-on :midi 0 36 0.37) true]
             ["observe takes an OSC fader" (assoc observe :source :osc) (osc-press 0.37 :fader? true) true]
             ["observe takes anything from its source" observe (cc 1 0.9) true]
             ["but not from another" observe (input-events/control-change :osc 0 1 0.9) false]
             ["a fader's learn is fader-step's, never takes?'s" {:capture :continuous} (cc 1 0.9) false]]]
      (is (= expected (learn/takes? attempt event)) label))))

(defn- steps
  [events]
  (rest (reductions (fn [{:keys [seen]} e] (learn/fader-step seen e)) {:seen {}} events)))

(deftest fader-step-needs-movement-from-a-first-value-test
  (testing "the doc's example: CC 7 at 0.50, then 0.52, 0.47, 0.55: nothing; CC 1 at 0.10, then 0.31: caught"
    (let [results (steps [(cc 7 0.50) (cc 7 0.52) (cc 7 0.47) (cc 7 0.55) (cc 1 0.10) (cc 1 0.31)])]
      (is (= [nil nil nil nil nil [:midi 0 1]] (map :store-key results)))
      (is (= {[:midi 0 7] 0.50 [:midi 0 1] 0.10} (:seen (last results))) "each control's first value, kept")))
  (testing "about 10 of a CC's 127 steps: 10 aren't enough, 11 are, either way"
    (is (= [nil nil nil [:midi 0 9]] (map :store-key (steps (map #(cc 9 (/ % 127.0)) [64 74 54 75]))))))
  (testing "a value is clamped to 0..1 first"
    (is (= {[:midi 0 2] 1.0} (:seen (learn/fader-step {} (cc 2 1.5)))))
    (is (nil? (:store-key (learn/fader-step {[:midi 0 2] 1.0} (cc 2 7.0))))))
  (testing "an OSC fader on its address and its channel and control: the first key that moved"
    (let [osc #(assoc (input-events/control-change :osc 0 5 %) :path "/fader/1")]
      (is (= [nil [:osc "/fader/1"]] (map :store-key (steps [(osc 0.2) (osc 0.5)]))))))
  (testing "notes and buttons write no store key, so they never bind a fader"
    (doseq [e [(input-events/note-on :midi 0 36 1.0) (input-events/note-off :midi 0 36)
               (input-events/trigger :osc "/hit" :pressed) (input-events/trigger :gamepad [0 :a] :pressed)]]
      (is (= {:seen {[:midi 0 1] 0.1} :store-key nil} (learn/fader-step {[:midi 0 1] 0.1} e)) (str (:type e))))))
