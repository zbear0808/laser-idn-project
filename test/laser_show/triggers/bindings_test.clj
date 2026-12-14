(ns laser-show.triggers.bindings-test
  "A MIDI binding names its controller (plans/2026-12-13-machine-settings/01-contract.md §4):
   two controllers on one channel play their own bindings, and the other
   sources' keys are as before."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers.triggers :as triggers]
            [laser-show.input.events :as input-events]
            [laser-show.input.fixtures :as input-fixtures]
            [laser-show.input.midi :as midi]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.grid :as tg]
            [laser-show.triggers.bindings :as bindings]))

(def ^:private bt-apc "APC40 mkII")

(def ^:private bt-launchpad "Launchpad X")

(defn- bt-from
  [device msg]
  (let [sent (atom [])
        handler (midi/create-midi-handler device #(swap! sent conj %)
                                          (constantly {:enabled? true :connected-devices #{device}}))]
    (handler msg)
    (first @sent)))

(defn- bt-input
  [state input-event]
  (triggers/handle {:event/type :trigger/input :state state :input-event input-event}))

(deftest two-controllers-one-channel-test
  (let [apc-key {:source :midi :device bt-apc :channel 0 :note 36}
        launchpad-key {:source :midi :device bt-launchpad :channel 0 :note 36}
        state (assoc-in (domains/build-initial-state) [:config :input :trigger-map]
                        {apc-key {:type :trigger-cue :target (tg/ck 0 0) :behavior :momentary}
                         launchpad-key {:type :trigger-cue :target (tg/ck 1 0) :behavior :momentary}})
        apc-on (bt-from bt-apc (input-fixtures/note-on 0 36 127))
        launchpad-on (bt-from bt-launchpad (input-fixtures/note-on 0 36 127))
        apc-off (bt-from bt-apc (input-fixtures/note-off 0 36))]
    (is (= apc-key (bindings/lookup-key apc-on)))
    (is (= launchpad-key (bindings/lookup-key launchpad-on)))
    (let [{s1 :state d1 :dispatch} (bt-input state apc-on)
          {s2 :state d2 :dispatch} (bt-input s1 launchpad-on)
          {s3 :state d3 :dispatch} (bt-input s2 apc-off)]
      (is (= {:event/type :grid/activate-key :key (tg/ck 0 0)} (select-keys d1 [:event/type :key]))
          "the APC's pad plays its own cell")
      (is (= {:event/type :grid/activate-key :key (tg/ck 1 0)} (select-keys d2 [:event/type :key]))
          "the Launchpad's, on the same channel and note, plays its own")
      (is (= #{apc-key launchpad-key} (set (keys (get-in s2 [:trigger-runtime :activations])))))
      (is (= {:event/type :grid/release-key :key (tg/ck 0 0)} (select-keys d3 [:event/type :key]))
          "the APC's release ends the APC's hold")
      (is (= [launchpad-key] (keys (get-in s3 [:trigger-runtime :activations])))
          "and leaves the Launchpad's"))
    (testing "a key learned without a device matches no controller"
      (let [s (assoc-in (domains/build-initial-state) [:config :input :trigger-map]
                        {{:source :midi :channel 0 :note 36} {:type :trigger-cue :target (tg/ck 0 0)}})]
        (is (not (bindings/bound? s apc-on)))))))

(deftest keyboard-osc-gamepad-keys-unchanged-test
  (is (= {:source :keyboard :id :space} (bindings/lookup-key (input-events/trigger :keyboard :space :pressed))))
  (is (= {:source :osc :id "/play"} (bindings/lookup-key (input-events/trigger :osc "/play" :pressed))))
  (is (= {:source :gamepad :id [0 :a]} (bindings/lookup-key (input-events/trigger :gamepad [0 :a] :released)))))
