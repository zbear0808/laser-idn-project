(ns laser-show.animation.effects.intensity-test
  "The intensity effects' cases the registry property found
   (animation.registry-property-test)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.intensity]))

(defn- run-effect [effect-id params frame ctx]
  (let [{:keys [apply-transducer]} (effects/get-effect effect-id)]
    (into [] (apply-transducer (:time-ms ctx) (:bpm ctx) (effects/merge-with-defaults effect-id params)
                               {:point-count (count frame) :timing-ctx ctx})
          frame)))

(deftest a-tail-taken-to-zero-keeps-trace-fade-finite-test
  (let [fader {:type :midi :channel 1 :cc 7 :min 0.0 :max 0.5 :active? true}
        out (run-effect :trace-fade {:time-unit :seconds :tail-length fader}
                        [[0.0 0.0 1.0 0.5 0.25] [0.5 0.0 1.0 1.0 1.0]]
                        {:time-ms 0.0 :bpm 120.0 :accumulated-ms 0.0})]
    (is (= [[0.0 0.0 1.0 0.5 0.25] [0.5 0.0 0.0 0.0 0.0]] out)
        "the head at full brightness, as a tail of any length has it, and nothing else lit")))
