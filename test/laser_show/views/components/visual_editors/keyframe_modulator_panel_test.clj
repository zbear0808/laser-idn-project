(ns laser-show.views.components.visual-editors.keyframe-modulator-panel-test
  "The keyframe panel: its Value spinner, what its lane can show, the settings each driver shows and
   the event each control sends."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects :as effects]
            [laser-show.animation.effects.color]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.applied-value :as applied-value]
            [laser-show.views.components.visual-editors.keyframe-modulator-panel :as keyframe-panel]))

(deftest a-colours-channels-are-one-lane-test
  (let [shown (fn [id] (mapv (juxt :key :label) (keyframe-panel/lane-params (effects/get-effect id))))]
    (is (= [[:color "Color"]] (shown :set-color)))
    (is (= [:r-mult :g-mult :b-mult] (mapv first (shown :color-filter))) "multipliers, not a colour")))

(deftest numeric-range-test
  (is (= {:whole? false :min 0.0 :max 2.0 :step 0.1 :value 1.5}
         (#'keyframe-panel/numeric-range {:type :float :min 0.0 :max 2.0} 1.5)))
  (is (= {:whole? true :min -9999 :max 9999 :step 1 :value 3}
         (#'keyframe-panel/numeric-range {:type :int} 3)))
  (is (nil? (#'keyframe-panel/numeric-range {:type :float} ##NaN)) "a stored value that isn't finite: no spinner")
  (testing "review 04 B1: a bound that isn't finite is no bound"
    (is (= {:whole? false :min -9999.0 :max 9999.0 :step 0.1 :value 0.5}
           (#'keyframe-panel/numeric-range {:type :float :min ##NaN :max ##Inf} 0.5)))))

(defn- panel
  [settings]
  (desc/render (desc/context (desc/starter-state))
               {:fx/type keyframe-panel/keyframe-modulator-panel
                :effect-def (effects/get-effect :intensity)
                :selected-idx 0
                :effect-keys {:domain :effect-chains :entity-key :k :effect-path [0] :effect-instance-id :e1}
                :keyframe-modulator (merge {:enabled? true :driver :time :period 4.0 :time-unit :beats :loop-mode :loop
                                            :edge-behavior :clamp :normalize? true
                                            :keyframes [{:position 0.0 :params {:amount 0.2}} {:position 1.0 :params {:amount 0.9}}]}
                                           settings)}))

(defn- panel-control
  [settings id]
  (some #(when (= (str "keyframe-" id) (get-in % [:desc :id])) %)
        (desc/components (panel settings) applied-value/applied-control)))

(deftest each-driver-shows-its-own-settings-test
  (let [time-settings #{"period" "time-unit" "loop-mode" "restart-on" "edge"}
        spatial #{"edge" "repeats" "scroll" "moves"}]
    (doseq [[settings expected] [[{} (conj time-settings "driver")]
                                 [{:driver :point-index} (conj spatial "driver")]
                                 [{:driver :pos-x} (conj spatial "driver")]
                                 [{:driver :pos-y} (conj spatial "driver")]
                                 [{:driver :radial} (conj spatial "driver" "normalize")]
                                 [{:driver :pos-x :moves :forward} (conj spatial "driver" "period" "time-unit" "loop-mode")]
                                 [{:driver :pos-x :scroll -0.05} (conj spatial "driver" "time-unit")]
                                 [{:enabled? false} #{}]
                                 [{:enabled? false :driver :pos-x} #{}]]
            :let [tree (panel settings)]]
      (is (= expected (into #{} (filter #(desc/by-id tree (str "keyframe-" %)))
                            ["driver" "period" "time-unit" "loop-mode" "restart-on" "edge" "repeats" "scroll" "normalize" "moves"]))
          (pr-str settings)))))

(deftest each-setting-shows-its-value-and-sends-its-event-test
  (doseq [[settings id value edit expected]
          [[{} "driver" :time :radial {:event/type :keyframe/set-driver :fx/event :radial}]
           [{} "enabled" true false {:event/type :keyframe/toggle-enabled :enabled? false}]
           [{:driver :pos-x} "enabled" true false {:event/type :keyframe/toggle-enabled :enabled? false}]
           [{} "period" 4.0 4.25 {:event/type :keyframe/update-setting :setting-key :period :fx/event 4.25}]
           [{} "time-unit" :beats :seconds {:event/type :keyframe/update-setting :setting-key :time-unit :fx/event :seconds}]
           [{} "loop-mode" :loop :once {:event/type :keyframe/update-setting :setting-key :loop-mode :fx/event :once}]
           [{} "restart-on" :own :accent {:event/type :keyframe/update-setting :setting-key :restart-on :fx/event :accent}]
           [{:driver :pos-x} "edge" :clamp :wrap {:event/type :keyframe/set-edge-behavior :fx/event :wrap}]
           [{:driver :pos-x} "repeats" 1.0 1.25 {:event/type :keyframe/update-setting :setting-key :repeats :fx/event 1.25}]
           [{:driver :pos-x} "scroll" 0.0 -0.05 {:event/type :keyframe/update-setting :setting-key :scroll :fx/event -0.05}]
           [{:driver :pos-x} "moves" :still :forward {:event/type :keyframe/update-setting :setting-key :moves :fx/event :forward}]
           [{:driver :radial} "normalize" true false {:event/type :keyframe/set-normalize :fx/event false}]]
          :let [control (panel-control settings id)]]
    (testing id
      (is (= value (:value control)))
      (is (= (merge {:domain :effect-chains :entity-key :k :effect-path [0] :effect-instance-id :e1} expected)
             ((:on-change control) edit))))))
