(ns laser-show.ui-test.cue-load-test
  "A cue too heavy for a laser (plans/2026-11-19-zones/05@e842569c §7, §9), from the
   show clock's estimate to the screen: ⚠ on its cell while it plays, its
   tooltip naming the laser, and, with a laser's Decimate, the advice in
   the tooltip and the editor's line. Nothing streams: the warnings are the
   show clock's estimate from each laser's scan rate, the clock ticked from
   the test (fixtures/with-clock). What the cell and both editors show for
   a warning is laser-show.views.cue-load-desc-test's."
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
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

(defn- play!
  [[col row :as cell] cue]
  (events/write-state! assoc-in [:chains :cue-chains cell] cue)
  (events/dispatch! {:event/type :grid/trigger-cell :col col :row row})
  (ui/wait-for! #(some? (get-in (state/get-raw-state) [:playback :active-cues cell]))))

(defn- cell-tooltip
  [col row]
  (ui/on-fx-thread #(let [^Label label (some-> ^Node (ui/query (str "#grid-cell-" col "-" row)) .getParent)]
                      (some-> label .getTooltip .getText))))

(deftest heavy-cue-shows-a-warning-on-its-cell-test
  (laser!)
  (play! [7 3] {:destination-zone {:zone-group-id :all}
                :items [ring {:id (random-uuid) :type :preset :preset-id :square :enabled? true :effects []}]})
  (is (not (ui/visible? "#grid-cell-warning-7-3")))
  (fixtures/with-clock
    (fn [_]
      (ui/wait-for! #(ui/visible? "#grid-cell-warning-7-3"))
      (is (= "⚠" (ui/node-text "#grid-cell-warning-7-3")))
      (is (= "Too heavy for Laser A: about 8 fps (minimum 20)" (cell-tooltip 7 3)))
      (testing "a light cue gets none"
        (play! [6 3] {:destination-zone {:zone-group-id :all} :items [(assoc ring :id (random-uuid) :params {:num-points 99})]})
        (ui/wait-for! #(some? (get-in (state/get-raw-state) [:backend :streaming :cue-warnings [7 3]])))
        (Thread/sleep 400)
        (is (not (ui/visible? "#grid-cell-warning-6-3")))))))

(deftest decimate-that-keeps-the-count-is-named-test
  (testing "Q-D-4 B: Decimate at its 25 kpps in a 12 kpps laser's calibration chain keeps the cue at 833 points, 14 fps"
    (laser!)
    (events/write-state! #(-> %
                              (assoc-in [:projectors :a :scan-rate] 12000)
                              (assoc-in [:chains :projector-effects :a :items]
                                        [{:id (random-uuid) :effect-id :decimate :enabled? true :params {:kpps 25 :fps 30}}])))
    (play! [7 3] {:destination-zone {:zone-group-id :all} :items [ring]})
    (fixtures/with-clock
      (fn [_]
        (let [advice "Laser A's Decimate keeps ~830 points: set its scan rate to Laser A's 12 kpps, or lower Laser A's minimum."]
          (ui/wait-for! #(ui/visible? "#grid-cell-warning-7-3"))
          (is (= (str "Too heavy for Laser A: about 14 fps (minimum 20)\n" advice) (cell-tooltip 7 3)) "the cell's tooltip")
          (events/dispatch! {:event/type :cue-chain/open-editor :col 7 :row 3})
          (ui/wait-for! #(ui/visible? "#cue-load-warning"))
          (is (= (str "⚠ ~830 points: about 14 fps on Laser A (12 kpps). " advice) (ui/node-text "#cue-load-warning"))
              "the editor's line"))))))
