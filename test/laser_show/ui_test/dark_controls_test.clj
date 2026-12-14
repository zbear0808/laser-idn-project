(ns laser-show.ui-test.dark-controls-test
  "Stop and BLACKOUT through the controls a performer uses
   (plans/2026-12-03-dark-means-dark): what a start lights after Stop, and
   that nothing lights during BLACKOUT."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.events.helpers :as h]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(defn- dark-controls-playing? [] (true? (get-in (state/get-raw-state) [:playback :playing?])))
(defn- dark-controls-cues [] (set (keys (get-in (state/get-raw-state) [:playback :active-cues]))))
(defn- dark-controls-dark? [] (true? (get-in (state/get-raw-state) [:vibe-runtime :blackout?])))

(deftest start-after-stop-plays-alone-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/click! robot "#grid-cell-1-0")
    (ui/wait-for! #(= #{[0 0] [1 0]} (dark-controls-cues)))
    (ui/click! robot "#stop-btn")
    (ui/wait-for! #(not (dark-controls-playing?)))
    (ui/wait-for! #(ui/has-style-class? "#grid-cell-0-0" "grid-cell-held"))
    (testing "a cell started after Stop plays alone: the held cues are let go (R3)"
      (ui/click! robot "#grid-cell-2-0")
      (ui/wait-for! #(and (dark-controls-playing?) (= #{[2 0]} (dark-controls-cues))))
      (ui/wait-for! #(ui/has-style-class? "#grid-cell-2-0" "grid-cell-active"))
      (ui/wait-for! #(not-any? (fn [cell] (or (ui/has-style-class? cell "grid-cell-held")
                                              (ui/has-style-class? cell "grid-cell-active")))
                               ["#grid-cell-0-0" "#grid-cell-1-0"]))
      (ui/wait-for! #(not (ui/visible? "#output-held-chip"))))))

(deftest grid-click-during-blackout-waits-held-test
  (let [robot (ui/robot)]
    (ui/click! robot "#grid-cell-0-0")
    (ui/wait-for! dark-controls-playing?)
    (events/dispatch! {:event/type :vibe/press :role :blackout :src :pad})
    (ui/wait-for! dark-controls-dark?)
    (testing "a click during BLACKOUT joins the held cues, and nothing lights (R8)"
      (ui/click! robot "#grid-cell-1-0")
      (ui/wait-for! #(= #{[0 0] [1 0]} (dark-controls-cues)))
      (is (not (dark-controls-playing?)))
      (ui/wait-for! #(every? (fn [cell] (ui/has-style-class? cell "grid-cell-held")) ["#grid-cell-0-0" "#grid-cell-1-0"])))
    (testing "Play is refused, with the notice (R9)"
      (ui/click! robot "#play-btn")
      (ui/wait-for! #(= h/blackout-hint (get-in (state/get-raw-state) [:ui :notice :text])))
      (is (not (dark-controls-playing?)))
      (is (dark-controls-dark?)))))
