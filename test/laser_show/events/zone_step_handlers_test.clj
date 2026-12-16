(ns laser-show.events.zone-step-handlers-test
  "The Zone step key's events (07 §7.3): a press pulses :zone-step, never in
   blackout; the STEP pad's press is one; its control is forgotten."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers.zone-step :as zone-step]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.pipeline :as pipeline])
  (:import [javafx.scene.input MouseButton MouseEvent]))

(defn- fresh
  []
  (-> (domains/build-initial-state)
      (assoc-in [:playback :playing?] true)
      (history/mark-clean)))

(deftest press-pulses-and-blackout-ignores-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-step/press :src :pad})]
    (is (= {:id 1} (get-in s [:playback :pulses :zone-step])) "a press of the Zone step key, as a cue start pulses :cue")
    (is (= {:id 2} (get-in (pipeline/run-event s {:event/type :zone-step/press :src :input :input-time 5}) [:playback :pulses :zone-step])))
    (is (empty? (get-in s [:history :undo-stack])) "a press, no edit")
    (is (false? (get-in s [:project :dirty?]))))
  (testing "during blackout no press pulses (vibe Phase 4's invariant 9)"
    (let [dark (-> (fresh) (assoc-in [:vibe-runtime :blackout?] true) (assoc-in [:playback :playing?] false))]
      (is (= (:playback dark) (:playback (pipeline/run-event dark {:event/type :zone-step/press})))))))

(deftest pad-press-is-a-press-test
  (let [mouse (fn [type button] (MouseEvent. type 1.0 1.0 1.0 1.0 button 1 false false false false
                                             true false false false false true nil))]
    (is (= {:event/type :zone-step/press :src :pad}
           (:dispatch (zone-step/handle {:event/type :zone-step/pointer :fx/event (mouse MouseEvent/MOUSE_PRESSED MouseButton/PRIMARY) :state (fresh)})))
        "at once, no beat to wait for")
    (is (nil? (:dispatch (zone-step/handle {:event/type :zone-step/pointer :fx/event (mouse MouseEvent/MOUSE_RELEASED MouseButton/PRIMARY) :state (fresh)})))
        "a release presses nothing")
    (is (nil? (:dispatch (zone-step/handle {:event/type :zone-step/pointer :fx/event (mouse MouseEvent/MOUSE_PRESSED MouseButton/SECONDARY) :state (fresh)})))
        "the secondary button is the menu")))

(deftest clear-control-forgets-the-zone-step-keys-test
  (let [k1 {:source :midi :channel 0 :note 40}
        k2 {:source :midi :channel 0 :note 41}
        s (-> (fresh)
              (assoc-in [:config :input :trigger-map k1] {:type :vibe :role :hit})
              (assoc-in [:config :input :trigger-map k2] {:type :zone-step})
              (history/mark-clean))
        cleared (pipeline/run-event s {:event/type :zone-step/clear-control})]
    (is (= {k1 {:type :vibe :role :hit}} (get-in cleared [:config :input :trigger-map])) "STEP's key goes, HIT's stays")
    (is (= "Clear Control" (history/undo-label (:history cleared))))))
