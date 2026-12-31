(ns laser-show.ui-test.cue-load-test
  "A cue too heavy for a laser, from the show clock's estimate to the screen: ⚠ on its
   cell and the tooltip naming the laser; the clock ticked from the test, nothing streams."
  (:require [laser-show.test-support.grid :as tg]
            [clojure.test :refer [deftest is testing use-fixtures]]
            [laser-show.events.core :as events]
            [laser-show.state.core :as state]
            [laser-show.ui-test.fixtures :as fixtures]
            [laser-show.ui-test.testfx :as ui])
  (:import [javafx.scene Node]
           [javafx.scene.control Label]))

(use-fixtures :once fixtures/with-toolkit)
(use-fixtures :each fixtures/with-app)

(def ^:private ring-id #uuid "00000000-0000-0000-0000-0000000000a1")

(defn- laser! []
  (events/write-state! assoc :projectors {:a {:name "Laser A" :host "10.0.0.1" :enabled? true :zone-groups []
                                              :exclude-from-all? false :scan-rate 25000}}))

(def ^:private ring
  {:id ring-id :type :preset :preset-id :circle :enabled? true :effects [] :params {:num-points 2999}})

(defn- cell-tooltip
  [col row]
  (ui/on-fx-thread #(let [^Label label (some-> ^Node (ui/query (str "#grid-cell-" col "-" row)) .getParent)]
                      (some-> label .getTooltip .getText))))

(deftest heavy-cue-shows-a-warning-on-its-cell-test
  (laser!)
  (fixtures/play! [7 3] {:items [ring {:id (random-uuid) :type :preset :preset-id :square :enabled? true :effects []}]})
  (is (not (ui/visible? "#grid-cell-warning-7-3")))
  (fixtures/with-clock
    (fn [_]
      (ui/wait-for! #(ui/visible? "#grid-cell-warning-7-3"))
      (is (= "⚠" (ui/node-text "#grid-cell-warning-7-3")))
      (is (= "Too heavy for Laser A: about 8 fps (minimum 20)\nGroup: Blank (auto)" (cell-tooltip 7 3)))
      (testing "a light cue gets none"
        (fixtures/play! [6 3] {:items [(assoc ring :id (random-uuid) :params {:num-points 99})]})
        (ui/wait-for! #(some? (get-in (state/get-raw-state) [:backend :streaming :cue-warnings (tg/key-at (state/get-raw-state) [7 3])])))
        (Thread/sleep 400)
        (is (not (ui/visible? "#grid-cell-warning-6-3")))))))
