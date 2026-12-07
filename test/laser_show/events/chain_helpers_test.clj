(ns laser-show.events.chain-helpers-test
  "Where an edit's effect and an owner's effects are, for a grid cell's key
   and a show's (plans/2026-11-25-timeline-shows/05@f4086ea1 §7)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]))

(def u #uuid "6f1c0000-0000-0000-0000-000000000001")

(deftest show-key-edits-resolve-in-the-show-test
  (let [fx-id #uuid "00000000-0000-0000-0000-0000000000f1"
        clip #uuid "00000000-0000-0000-0000-0000000000c1"
        state {:chains {:shows {u {:items [{:id clip :effects [{:id fx-id :effect-id :scale}]}]
                                   :zone-patterns [{:id fx-id :effect-id :zone-pattern}]}}
                        :cue-chains {}}}]
    (is (= [0 :effects 0] (chain-helpers/resolve-effect-instance-path
                           state {:domain :timeline-items :entity-key [:show u] :owner-id clip :effect-instance-id fx-id})))
    (is (= [0] (chain-helpers/resolve-effect-instance-path
                state {:domain :cue-zone-patterns :entity-key [:show u] :effect-instance-id fx-id})))
    (is (= [:chains :shows u :items 0 :effects]
           (chain-helpers/owner-effects-path state {:domain :timeline-items :entity-key [:show u] :owner-id clip})))))
