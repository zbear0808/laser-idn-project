(ns laser-show.ui-test.status-bar-test
  "The status bar: what plays, by cell and name."
  (:require [clojure.test :refer [deftest testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(deftest status-bar-names-what-plays-test
  (let [robot (ui/robot)]
    (ui/assert-visible! "#status-bar")
    (ui/assert-no-node! "#status-playing")
    (ui/click! robot "#grid-cell-1-0")
    (ui/assert-text! "#status-playing" "A2 Square")
    (ui/click! robot "#grid-cell-0-0")
    (ui/assert-text! "#status-playing" "A1 Circle · A2 Square")
    (testing "nothing plays while Stop holds the cues"
      (events/dispatch! {:event/type :transport/stop})
      (ui/wait-for! #(nil? (ui/query "#status-playing"))))
    (testing "Play brings them back"
      (events/dispatch! {:event/type :transport/play})
      (ui/assert-text! "#status-playing" "A1 Circle · A2 Square"))))
