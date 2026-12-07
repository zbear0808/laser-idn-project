(ns laser-show.animation.chain-paths-test
  "Where chain-config puts each domain's chain, for a grid cell's key and a
   show's (plans/2026-11-25-timeline-shows/05@f4086ea1 §7)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.chain-paths :as chain-paths]))

(def ^:private u #uuid "6f1c0000-0000-0000-0000-000000000001")

(deftest chain-config-show-keys-test
  (testing "05 §7's table"
    (is (= [:chains :shows u :items] (:items-path (chain-paths/chain-config :timeline-items [:show u]))))
    (is (= [:chains :shows u :tracks] (:items-path (chain-paths/chain-config :timeline-tracks [:show u]))))
    (is (= [:chains :shows u :zone-patterns] (:items-path (chain-paths/chain-config :cue-zone-patterns [:show u]))))
    (is (= [:chains :cue-chains [2 1] :zone-patterns] (:items-path (chain-paths/chain-config :cue-zone-patterns [2 1])))
        "a grid cell's key, as today")
    (is (= [:chains :effect-chains [0 0] :items] (:items-path (chain-paths/chain-config :effect-chains [0 0])))
        "another domain, as today"))
  (testing "the cue's own path, and the entity-key as given"
    (is (= [:chains :shows u] (:metadata-path (chain-paths/chain-config :timeline-items [:show u]))))
    (is (= [:chains :cue-chains [0 0] :items] (:items-path (chain-paths/chain-config :timeline-items [0 0]))))
    (is (= [:chains :cue-chains [0 0] :items] (:items-path (chain-paths/chain-config :cue-chains [0 0]))))
    (is (= [:show u] (:entity-key (chain-paths/chain-config :cue-zone-patterns [:show u])))))
  (testing "zone-pattern-items-path accepts a show's key for a cue's patterns"
    (is (= [:chains :shows u :zone-patterns] (chain-paths/zone-pattern-items-path :cue-zone-patterns [:show u])))
    (is (= [:chains :cue-chains [2 1] :zone-patterns] (chain-paths/zone-pattern-items-path :cue-zone-patterns [2 1])))
    (is (nil? (chain-paths/zone-pattern-items-path :effect-chains [:show u])) "an effects cell is never a show")
    (is (nil? (chain-paths/zone-pattern-items-path :cue-zone-patterns [:show "not-a-uuid"])))
    (is (nil? (chain-paths/zone-pattern-items-path :timeline-items [:show u])) "only the two pattern domains")))
