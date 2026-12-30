(ns laser-show.views.title-bar-help-test
  "Help as users and dev mode see it: the debug items only in dev mode."
  (:require [cljfx.api :as fx]
            [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.isolation :as isolation]
            [laser-show.views.components.title-bar :as title-bar]))

(defn- diag-help-texts
  [dev]
  (isolation/with-system-properties {"laser-show.dev" dev}
    #(into [] (keep :text) (#'title-bar/help-menu-items (fx/create-context (domains/build-initial-state))))))

(deftest open-log-folder-item-sends-its-event-test
  (let [items (#'title-bar/help-menu-items (fx/create-context (domains/build-initial-state)))]
    (is (= {:event/type :help/open-log-folder} (some #(when (= "help-open-log-folder" (:id %)) (:on-action %)) items)))))

(deftest help-items-follow-dev-mode-test
  (is (= ["Documentation" "Open Log Folder" "Laser safety…" "About"] (diag-help-texts nil)) "a user's Help")
  (is (= ["Documentation" "Open Log Folder" "Laser safety…" "About"
          "IDN Stream Logging" "Zone Routing Debug" "Reload Styles" "Reload App Code" "Save State Debug..."]
         (diag-help-texts "true"))
      "dev mode adds the debug items"))
