(ns laser-show.views.components.enabled-box-test
  "The Enabled box of each input's card in Settings."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.gamepad-settings :as gamepad-settings]
            [laser-show.views.components.keyboard-settings :as keyboard-settings]
            [laser-show.views.components.midi-settings :as midi-settings]))

(deftest enabled-box-sends-the-state-it-was-toggled-to-test
  (doseq [[input section enable disable] [[:keyboard keyboard-settings/keyboard-settings-section :input/keyboard-enable :input/keyboard-disable]
                                          [:gamepad gamepad-settings/gamepad-settings-section :input/gamepad-enable :input/gamepad-disable]
                                          [:midi midi-settings/midi-settings-section :input/midi-enable :input/midi-disable]]
          drawn-on? [true false]
          :let [card (section {:fx/context (desc/context (assoc-in (domains/build-initial-state) [:backend :input input :enabled?] drawn-on?))})
                box (some #(when (= (str (name input) "-enabled") (get-in % [:desc :id])) %) (desc/descs card))]]
    (is (= [{:event/type enable} {:event/type disable}] (mapv (or (:on-change box) (constantly nil)) [true false]))
        (str input ", drawn " (if drawn-on? "on" "off") ": a second click before a render never sends the first one's again"))))
