(ns laser-show.animation.chain-paths-test
  "Where chain-config puts each domain's chain, for a cue's key and a
   show's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.chain-paths :as chain-paths]
            [laser-show.test-support.grid :as tg]))

(def ^:private u #uuid "6f1c0000-0000-0000-0000-000000000001")

(def ^:private c #uuid "6f1c0000-0000-0000-0000-0000000000c1")

(deftest play-key-of-edit-test
  (is (= [:cue c] (chain-paths/play-key-of-edit :cue-chains c)) "a cue by its id")
  (doseq [domain [:timeline-items :timeline-tracks :cue-reroutes]]
    (is (= [:show u] (chain-paths/play-key-of-edit domain [:show u])))
    (is (= [:cue c] (chain-paths/play-key-of-edit domain [:cue c]))))
  (is (nil? (chain-paths/play-key-of-edit :effect-chains (tg/fid 0 0))) "on every cue")
  (is (nil? (chain-paths/play-key-of-edit :projector-effects :p1)) "on every cue that laser draws"))

(deftest chain-config-show-keys-test
  (testing "a show's items, tracks and Reroutes live under its entry in :shows"
    (is (= [:chains :shows u :items] (:items-path (chain-paths/chain-config :timeline-items [:show u]))))
    (is (= [:chains :shows u :tracks] (:items-path (chain-paths/chain-config :timeline-tracks [:show u]))))
    (is (= [:chains :shows u :reroutes] (:items-path (chain-paths/chain-config :cue-reroutes [:show u]))))
    (is (= [:chains :cue-chains c :reroutes] (:items-path (chain-paths/chain-config :cue-reroutes [:cue c])))
        "a cue's key")
    (is (= [:chains :effect-chains (tg/fid 0 0) :items] (:items-path (chain-paths/chain-config :effect-chains (tg/fid 0 0))))
        "another domain, as today"))
  (testing "the cue's own path, and the entity-key as given"
    (is (= [:chains :shows u] (:metadata-path (chain-paths/chain-config :timeline-items [:show u]))))
    (is (= [:chains :cue-chains c :items] (:items-path (chain-paths/chain-config :timeline-items [:cue c]))))
    (is (= [:chains :cue-chains c :items] (:items-path (chain-paths/chain-config :cue-chains c))) "a cue by its id")
    (is (= [:show u] (:entity-key (chain-paths/chain-config :cue-reroutes [:show u]))))))
