(ns ^:os-specific laser-show.ui-test.window-size-test
  "The main window's size is this computer's (settings.edn): the stage opens
   at [:config :window]'s size, and Exit writes the size it has now."
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.state.persistent :as persistent]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.stage Stage]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- opened-size []
  (select-keys (get-in (state/get-raw-state) [:config :window]) [:width :height]))

(defn- saved-size []
  (select-keys (:window (persistent/settings-document (state/get-raw-state))) [:width :height]))

(defn- stage-size []
  (ui/on-fx-thread #(let [^Stage s (ui/main-window)] {:width (.getWidth s) :height (.getHeight s)})))

(deftest exit-writes-the-size-the-window-has-now-test
  (let [opened (opened-size)]
    (is (= (update-vals opened double) (stage-size)) "it opens at the size state gives it")
    (ui/set-size! (ui/main-window) 900 700)
    (ui/set-size! (ui/main-window) 920 720)
    (ui/wait-for! #(= {:width 920.0 :height 720.0} (saved-size)))
    (is (= {:width 920.0 :height 720.0} (saved-size)) "the last size, what Exit writes to settings.edn")
    (is (nil? (get-in (persistent/project-files (state/get-raw-state)) ["project-metadata.edn" :config :window]))
        "and no show carries it")
    (is (= opened (opened-size)) "nothing sets the stage back")
    (is (false? (get-in (state/get-raw-state) [:project :dirty?])) "a resize isn't an unsaved change")
    (events/flush!)
    (ui/sync-fx!)
    (is (= {:width 920.0 :height 720.0} (stage-size)) "the stage stays where the user left it")))
