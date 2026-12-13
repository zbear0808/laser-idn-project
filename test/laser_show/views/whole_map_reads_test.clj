(ns laser-show.views.whole-map-reads-test
  "What the Perform tab's meters and zone pattern row, and a Target chip,
   run for edits a show makes while they're on screen: a cell switched, an
   effect's or a preset's parameter dragged, a cue renamed (follow-up N9).
   Their views run for what they show only. The selectors under them that
   read a whole grid ran for each such edit (the zone patterns in use, the
   meters for a cue outside the vibe); they read it cell by cell now.
   Mounted with views.harness on the app's cache, the selectors' bodies
   counted around it."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.starter :as starter]
            [laser-show.subs :as subs]
            [laser-show.views.components.pattern-pads :as pattern-pads]
            [laser-show.views.components.slider-meters :as slider-meters]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.harness :as harness]))

(def ^:private watched
  {#'subs/zone-patterns-in-use? :zone-patterns-in-use?
   #'subs/pattern-pad :pattern-pad
   #'subs/vibe-meter :vibe-meter})

(def ^:private show
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-vibes)
      (starter/apply-starter-effects)
      (assoc-in [:chains :cue-chains [2 0] :target] :auto/left)
      (assoc-in [:chains :effect-chains [1 0]] {:name "Size" :active? true
                                                :items [{:id :sc :effect-id :scale :enabled? true :params {:x-scale 1.0}}]})
      (assoc-in [:chains :effect-chains [4 0]] {:active? true :items [(assoc (zone-patterns/preset-instance :swap :cell) :id :zp)]})))

(deftest live-views-and-their-selectors-for-unrelated-edits-test
  (let [runs (atom {})
        counted (into {} (map (fn [[v k]] (let [f @v] [v (fn [& args] (swap! runs update k (fnil inc 0)) (apply f args))])))
                      watched)
        root {:fx/type :v-box
              :children [{:fx/type slider-meters/meter-row}
                         {:fx/type pattern-pads/pattern-pad-row}
                         {:fx/type target-control/target-chip
                          :id "probe-chip"
                          :scope :item
                          :on-set {:event/type :cue-chain/set-item-target :col 2 :row 0 :item-id :probe}}]}
        steps (with-redefs-fn counted
                #(harness/each-render show state/cache-factory root
                                      [(fn [s] (update-in s [:chains :effect-chains [1 0] :active?] not))
                                       (fn [s] (assoc-in s [:chains :effect-chains [1 0] :items 0 :params :x-scale] 1.2))
                                       (fn [s] (assoc-in s [:chains :cue-chains [7 0] :items 0 :params :length] 0.9))
                                       (fn [s] (assoc-in s [:chains :cue-chains [7 0] :name] "Lines end"))
                                       (fn [s] (assoc-in s [:pattern-pads :style] :chase))]
                                      (fn [step]
                                        (let [selectors @runs]
                                          (reset! runs {})
                                          {:views (count (:ran step)) :selectors selectors}))))
        [_ switched dragged cue-dragged renamed pad] steps]
    (is (every? zero? (map :views [switched dragged cue-dragged renamed]))
        "no view runs for them: what they show didn't change")
    (is (pos? (:views pad)) "the zone pattern row shows the pads' new style")
    (is (= [{:vibe-meter 2} {:vibe-meter 2} {} {}] (map :selectors [switched dragged cue-dragged renamed]))
        "nor does a selector under them that read a whole grid, but the meters for the effects grid, whose switches they read")
    (is (= {:pattern-pad (count zone-patterns/pad-ids)} (:selectors pad))
        "each pad reads the pads' style again; nothing reads the grid")))
