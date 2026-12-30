(ns laser-show.views.whole-map-reads-test
  "A cue or effects cell does not redraw when a preset's or an effect's parameter
   changes; Reroute tables and cue names do redraw their cells."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.animation.effects.intensity]
            [laser-show.animation.effects.shape]
            [laser-show.animation.effects.zone]
            [laser-show.state.core :as state]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.vibe-starter :as vibe-starter]
            [laser-show.routing.reroute :as reroute]
            [laser-show.views.components.grid-cell :as grid-cell]
            [laser-show.views.harness :as harness]))

(def ^:private show
  (-> (vibe-starter/state)
      (starter/apply-starter-effects)
      (tg/assoc-cue-in [2 0] [:target] :auto/left)
      (tg/with-fx [1 0] {:name "Size" :active? true
                         :items [{:id :sc :effect-id :scale :enabled? true :params {:x-scale 1.0}}]})
      (tg/assoc-cue-in [3 0] [:target-steps] {:rows [:auto/left :auto/right] :steps [[:auto/left] [:auto/right]]
                                              :rate 1.0 :offset 0.0 :step-on :clock :clock :cue :restart-on :own})))

(deftest a-cells-parameter-edit-draws-no-cell-test
  (let [cells {:fx/type :h-box
               :children [{:fx/type grid-cell/grid-cell :col 7 :row 0 :size [80 60] :font-size 12}
                          {:fx/type grid-cell/effects-cell :col 1 :row 0 :size [80 60] :font-size 12}
                          {:fx/type grid-cell/effects-cell :col 1 :row 3 :size [80 60] :font-size 12}]}
        ran (harness/each-render (tg/with-fx show [1 3] {:items [(reroute/instance)
                                                                 {:id :sc :effect-id :scale :params {:x-scale 1.0}}]})
                                 state/cache-factory cells
                                 [(fn [s] (tg/assoc-cue-in s [7 0] [:items 0 :params :length] 0.9))
                                  (fn [s] (tg/assoc-fx-in s [1 0] [:items 0 :params :x-scale] 1.2))
                                  (fn [s] (tg/assoc-fx-in s [1 3] [:items 1 :params :x-scale] 1.2))
                                  (fn [s] (tg/assoc-fx-in s [1 3] [:items 0 :params :table] {:auto/left :auto/right}))
                                  (fn [s] (tg/assoc-cue-in s [7 0] [:name] "Lines end"))]
                                 (fn [step] (into {} (map (juxt (juxt :col :row) (constantly 1)))
                                                  (concat (harness/ran-of step grid-cell/grid-cell)
                                                          (harness/ran-of step grid-cell/effects-cell)))))]
    (is (= [{} {} {}] (subvec ran 1 4)) "a preset's or an effect's parameter: no cell shows it")
    (is (= [{[1 3] 1} {[7 0] 1}] (subvec ran 4)) "a Reroute's places are in its cell's tooltip, a cue's name in its cell")))
