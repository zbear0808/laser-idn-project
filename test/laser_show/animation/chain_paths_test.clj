(ns laser-show.animation.chain-paths-test
  "Where chain-config puts each domain's chain, for a cue's key and a
   show's (plans/2026-11-25-timeline-shows/05@f4086ea1 §7)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.test-support.grid :as tg]))

(def ^:private u #uuid "6f1c0000-0000-0000-0000-000000000001")

(def ^:private c #uuid "6f1c0000-0000-0000-0000-0000000000c1")

(deftest chain-config-show-keys-test
  (testing "05 §7's table"
    (is (= [:chains :shows u :items] (:items-path (chain-paths/chain-config :timeline-items [:show u]))))
    (is (= [:chains :shows u :tracks] (:items-path (chain-paths/chain-config :timeline-tracks [:show u]))))
    (is (= [:chains :shows u :zone-patterns] (:items-path (chain-paths/chain-config :cue-zone-patterns [:show u]))))
    (is (= [:chains :cue-chains c :zone-patterns] (:items-path (chain-paths/chain-config :cue-zone-patterns [:cue c])))
        "a cue's key")
    (is (= [:chains :effect-chains (tg/fid 0 0) :items] (:items-path (chain-paths/chain-config :effect-chains (tg/fid 0 0))))
        "another domain, as today"))
  (testing "the cue's own path, and the entity-key as given"
    (is (= [:chains :shows u] (:metadata-path (chain-paths/chain-config :timeline-items [:show u]))))
    (is (= [:chains :cue-chains c :items] (:items-path (chain-paths/chain-config :timeline-items [:cue c]))))
    (is (= [:chains :cue-chains c :items] (:items-path (chain-paths/chain-config :cue-chains c))) "a cue by its id")
    (is (= [:show u] (:entity-key (chain-paths/chain-config :cue-zone-patterns [:show u])))))
  (testing "zone-pattern-items-path accepts a show's key for a cue's patterns"
    (is (= [:chains :shows u :zone-patterns] (chain-paths/zone-pattern-items-path :cue-zone-patterns [:show u])))
    (is (= [:chains :cue-chains c :zone-patterns] (chain-paths/zone-pattern-items-path :cue-zone-patterns [:cue c])))
    (is (nil? (chain-paths/zone-pattern-items-path :cue-zone-patterns [2 1])) "a slot is no cue key")
    (is (nil? (chain-paths/zone-pattern-items-path :effect-chains [:show u])) "an effects cell is never a show")
    (is (nil? (chain-paths/zone-pattern-items-path :cue-zone-patterns [:show "not-a-uuid"])))
    (is (nil? (chain-paths/zone-pattern-items-path :timeline-items [:show u])) "only the two pattern domains")))
