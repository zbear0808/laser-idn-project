(ns laser-show.views.components.gamepad-settings-test
  "The gamepad card's switch sends the state it was toggled to, not the
   opposite of the state it was drawn with."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.gamepad-settings :as gamepad-settings]))

(defn- switch
  [enabled?]
  (some #(when (= "gamepad-enabled" (get-in % [:desc :id])) %)
        (desc/descs (gamepad-settings/gamepad-settings-section
                     {:fx/context (desc/context (assoc-in (domains/build-initial-state) [:backend :input :gamepad :enabled?] enabled?))}))))

(deftest enabled-box-sends-the-state-it-was-toggled-to-test
  (let [change (:on-change (switch true))]
    (is (some? change) "an applied-control, bound to the toggle it was given")
    (when change
      (is (= {:event/type :input/gamepad-disable} (change false)))
      (is (= {:event/type :input/gamepad-enable} (change true))
          "a second click before a render turns the gamepad on again, never off twice"))))
