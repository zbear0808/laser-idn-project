(ns laser-show.views.tabs.settings-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.desc :as desc]))

(deftest buttons-send-their-own-events-test
  (let [sends (fn [state id] (:on-action (desc/by-id (desc/main-window state :settings) id)))
        state (assoc-in (desc/starter-state) [:backend :input :osc :server-running?] true)
        waiting (assoc-in state [:ui :input-learn :active]
                          {:learn-id #uuid "00000000-0000-0000-0000-0000000024c3" :owner :settings :capture :observe :source :osc})]
    (is (= {:event/type :input/osc-start-learn} (sends state "osc-identify-button")))
    (is (= {:event/type :input/osc-cancel-learn :learn-id #uuid "00000000-0000-0000-0000-0000000024c3"}
           (sends waiting "osc-identify-button")))
    (is (= {:event/type :input/midi-start-learn} (sends waiting "midi-identify-button")) "MIDI's stays its own")
    (is (= {:event/type :addons/open-folder} (sends state "addons-open-folder-button")))))
