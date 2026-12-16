(ns laser-show.views.whole-map-reads-test
  "The Perform tab's meters and STEPS row and a Target chip run only for what
   they show when a show edits cells, params or names; the selectors under them read a
   grid cell by cell."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.state.core :as state]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.subs.routing :as routing-subs]
            [laser-show.subs.vibes :as vibe-subs]
            [laser-show.views.components.step-pad :as step-pad]
            [laser-show.views.components.slider-meters :as slider-meters]
            [laser-show.views.components.target-control :as target-control]
            [laser-show.views.harness :as harness]))

(def ^:private watched
  {#'routing-subs/steps-in-use? :steps-in-use?
   #'routing-subs/step-pad :step-pad
   #'vibe-subs/vibe-meter :vibe-meter})

(def ^:private show
  (-> (vibe-starter/state)
      (starter/apply-starter-effects)
      (assoc-in [:chains :cue-chains [2 0] :target] :auto/left)
      (assoc-in [:chains :effect-chains [1 0]] {:name "Size" :active? true
                                                :items [{:id :sc :effect-id :scale :enabled? true :params {:x-scale 1.0}}]})
      (assoc-in [:chains :cue-chains [3 0] :target-steps] {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]
                                                           :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})))

(deftest live-views-and-their-selectors-for-unrelated-edits-test
  (let [runs (atom {})
        counted (into {} (map (fn [[v k]] (let [f @v] [v (fn [& args] (swap! runs update k (fnil inc 0)) (apply f args))])))
                      watched)
        root {:fx/type :v-box
              :children [{:fx/type slider-meters/meter-row}
                         {:fx/type step-pad/step-row}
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
                                       (fn [s] (assoc-in s [:config :input :trigger-map {:source :midi :channel 0 :note 50}] {:type :zone-step}))]
                                      (fn [step]
                                        (let [selectors @runs]
                                          (reset! runs {})
                                          {:views (count (:ran step)) :selectors selectors}))))
        [_ switched dragged cue-dragged renamed learned] steps]
    (is (every? zero? (map :views [switched dragged cue-dragged renamed]))
        "no view runs for them: what they show didn't change")
    (is (pos? (:views learned)) "the STEP pad shows its new key")
    (is (= [{:vibe-meter 2} {:vibe-meter 2} {} {}] (map :selectors [switched dragged cue-dragged renamed]))
        "nor does a selector under them that read a whole grid, but the meters for the effects grid, whose switches they read")
    (is (= {:step-pad 1} (:selectors learned))
        "the STEP pad reads its keys again; nothing reads the grid")))
