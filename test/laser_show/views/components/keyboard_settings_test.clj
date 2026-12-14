(ns laser-show.views.components.keyboard-settings-test
  "The keyboard card's switch sends the state it was toggled to, not the
   opposite of the state it was drawn with."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.keyboard-settings :as keyboard-settings]))

(defn- switch
  [enabled?]
  (some #(when (= "keyboard-enabled" (get-in % [:desc :id])) %)
        (desc/descs (keyboard-settings/keyboard-settings-section
                     {:fx/context (desc/context (assoc-in (domains/build-initial-state) [:backend :input :keyboard :enabled?] enabled?))}))))

(deftest enabled-box-sends-the-state-it-was-toggled-to-test
  (let [change (:on-change (switch true))]
    (is (some? change) "an applied-control, bound to the toggle it was given")
    (when change
      (is (= {:event/type :input/keyboard-disable} (change false)))
      (is (= {:event/type :input/keyboard-enable} (change true))
          "a second click before a render turns the keys on again, never off twice"))))
