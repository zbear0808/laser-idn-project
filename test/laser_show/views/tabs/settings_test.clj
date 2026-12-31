(ns laser-show.views.tabs.settings-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.test-support.desc :as desc]))

(deftest a-second-window-says-its-settings-arent-saved-test
  (let [note #(desc/by-id (desc/main-window (assoc-in (desc/starter-state) [:rig-file :read-only?] %) :settings) "settings-not-saved")]
    (is (= "Another Laser Show window is using this computer's settings. Changes you make here work in this window, but aren't saved."
           (:text (note true))))
    (is (nil? (note false)))))

(deftest buttons-send-their-own-events-test
  (let [sends (fn [state id] (:on-action (desc/by-id (desc/main-window state :settings) id)))
        state (-> (desc/starter-state)
                  (assoc-in [:backend :input :osc :server-running?] true)
                  (assoc-in [:config :osc :enabled?] true))
        waiting (assoc-in state [:ui :input-learn :active]
                          {:learn-id #uuid "00000000-0000-0000-0000-0000000024c3" :owner :settings :capture :observe :source :osc})]
    (is (= {:event/type :input/osc-start-learn} (sends state "osc-identify-button")))
    (is (= {:event/type :input/osc-cancel-learn :learn-id #uuid "00000000-0000-0000-0000-0000000024c3"}
           (sends waiting "osc-identify-button")))
    (is (= {:event/type :input/midi-start-learn} (sends waiting "midi-identify-button")) "MIDI's stays its own")
    (is (= [false true] (mapv #(:disable (desc/by-id (desc/main-window % :settings) "osc-identify-button")) [state (desc/starter-state)]))
        "Identify is off while OSC doesn't listen")
    (is (= {:event/type :addons/open-folder} (sends state "addons-open-folder-button")))))
