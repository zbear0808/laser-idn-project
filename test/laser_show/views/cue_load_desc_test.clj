(ns laser-show.views.cue-load-desc-test
  "What the grid cell and both editors show of a cue too heavy for a laser
   (plans/2026-11-19-zones/05@e842569c §7, §9), as descriptions (test-support.desc),
   given the warning the show clock writes ([:backend :streaming
   :cue-warnings]), made by its own cue-warnings over compose's from a
   3,000-point frame on Laser A, with the heaviest item when the frame
   counts each item's points as an open editor's does: ⚠ on the
   cell, the editors' line naming the laser and that item, and none of it
   once the cue stops and the clock drops the warning. The show clock's
   estimate reaching the cell, and Decimate's advice, are
   laser-show.ui-test.cue-load-test's."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.rig :as rig]
            [laser-show.services.show-clock :as show-clock]
            [laser-show.test-support.desc :as desc]
            [laser-show.timeline.shows :as shows]
            [laser-show.views.dialogs.cue-chain-editor :as cue-editor]
            [laser-show.views.dialogs.timeline-cue-editor :as timeline-dialog]))

(def ^:private ring-id #uuid "00000000-0000-0000-0000-0000000000a1")

(def ^:private ring
  {:id ring-id :type :preset :preset-id :circle :enabled? true :effects [] :params {:num-points 2999}})

(defn- clock-warning
  [state item?]
  (let [frames (cond-> {:all (vec (repeat 3000 [0.0 0.0 1.0 1.0 1.0]))}
                 item? (with-meta {:item-points [[ring-id {:all 3000}]]}))]
    (get (#'show-clock/cue-warnings {:cues [{:cell [0 0] :zone-frames frames}]
                                     :routing (rig/routing (rig/routing-inputs state nil))})
         [0 0])))

(def ^:private line
  "⚠ ~3,000 points: about 8 fps on Laser A (25 kpps). Most points: Circle (3,000). Simplify it, or lower Laser A's minimum.")

(defn- with-laser-a
  [state]
  (assoc state :projectors {:a {:name "Laser A" :host "10.0.0.1" :enabled? true :zone-groups []
                                :exclude-from-all? false :scan-rate 25000}}))

(defn- warned
  [state k warning]
  (assoc-in state [:backend :streaming :cue-warnings k] warning))

(defn- unwarned
  [state]
  (update-in state [:backend :streaming] dissoc :cue-warnings))

(defn- editor-line
  [state dialog]
  (let [label (desc/by-id (desc/render (desc/context state) {:fx/type dialog}) "cue-load-warning")]
    (when (:visible label) (:text label))))

(defn- playing-a-ring-at-h4
  []
  (-> (desc/starter-state)
      with-laser-a
      (assoc-in [:chains :cue-chains [7 3]] {:destination-zone {:zone-group-id :all} :items [ring]})
      (desc/run {:event/type :grid/trigger-cell :col 7 :row 3})))

(deftest warning-goes-when-the-cue-stops-test
  (let [s0 (playing-a-ring-at-h4)
        s (warned s0 [7 3] (clock-warning s0 false))]
    (is (= "⚠" (:text (desc/by-id (desc/main-window s :grid) "grid-cell-warning-7-3"))))
    (is (nil? (desc/by-id (desc/main-window (unwarned s) :grid) "grid-cell-warning-7-3"))
        "while it plays only (Q-Z3-3 A): the clock drops the warning when the cue stops")))

(deftest cue-editor-names-the-laser-and-the-heaviest-item-test
  (let [s0 (desc/run (playing-a-ring-at-h4) {:event/type :cue-chain/open-editor :col 7 :row 3})
        s (warned s0 [7 3] (clock-warning s0 true))]
    (is (= line (editor-line s cue-editor/cue-chain-editor-dialog))
        "open, its render counts each item's points: the circle's")
    (testing "gone when the cue stops"
      (is (nil? (editor-line (unwarned s) cue-editor/cue-chain-editor-dialog))))))

(deftest timeline-editor-shows-the-same-line-test
  (let [id #uuid "00000000-0000-0000-0000-0000000000b1"
        s0 (-> (desc/starter-state)
               with-laser-a
               (assoc-in (shows/show-path id)
                         {:editor-type :timeline
                          :destination-zone {:zone-group-id :all}
                          :tracks [{:id :t :type :track}]
                          :items [(assoc ring :track-id :t :timeline/start 0.0 :timeline/duration 64.0)]})
               (desc/run {:event/type :shows/open-editor :show-id id} {:event/type :shows/play :show-id id}))
        s (warned s0 (shows/play-key id) (clock-warning s0 true))]
    (is (= line (editor-line s timeline-dialog/timeline-cue-editor-dialog)))))
