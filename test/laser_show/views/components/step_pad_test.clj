(ns laser-show.views.components.step-pad-test
  "Perform's STEP pad: its tooltip, and its menu's learn items for the Zone
   step key. Mounted with views.harness."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.views.components.step-pad :as step-pad]
            [laser-show.views.harness :as harness]))

(deftest tooltip-says-what-it-steps-test
  (is (= "Steps the cues that step on the Zone step key" (step-pad/tooltip [])))
  (is (= "Steps the cues that step on the Zone step key · MIDI Ch 2 Note 40"
         (step-pad/tooltip [{:source :midi :channel 1 :note 40}]))))

(deftest step-pad-menu-learns-the-zone-step-key-test
  (let [state (assoc-in (domains/build-initial-state) [:config :input :trigger-map {:source :midi :channel 0 :note 36}] {:type :zone-step})]
    (is (= [["step-pad-learn" "Learn Control…" false]
            ["step-pad-cancel-learn" "Cancel Learning" true]
            ["step-pad-clear" "Clear Control (MIDI Ch 1 Note 36)" false]]
           (take-last 3 (harness/context-menu-items state {:fx/type step-pad/step-pad}))))))
