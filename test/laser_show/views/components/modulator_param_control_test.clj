(ns laser-show.views.components.modulator-param-control-test
  "What a numeric param's slider and static field show for a bad saved value."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.modulators]
            [laser-show.animation.registries :as registries]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.modulator-param-control :as mod-param]))

(deftest the-modulatable-list-hides-what-a-flag-hides-test
  (let [params-map (array-map :x-scale {:key :x-scale :type :float} :y-scale {:key :y-scale :type :float :hidden-when :uniform?})]
    (is (= [:x-scale] (mapv :param-key (:children (mod-param/modulatable-param-controls-list
                                                   {:params-map params-map :current-params {:uniform? true}}))))
        "Y Scale under Uniform")))

(defn- hr-views-slider-shows
  [param-def value]
  (let [desc (#'mod-param/modulator-param-slider
              {:param-def (merge {:key :p :label "P" :min 0.0 :max 10.0} param-def)
               :current-value value
               :on-change-event {:event/type :chain/update-param}})]
    [(get-in desc [:children 1 :value]) (get-in desc [:children 2 :text])]))

(deftest slider-reads-a-bad-saved-value-as-the-default-test
  (is (= [2.5 "2.50"] (hr-views-slider-shows {:type :float :default 1.0} 2.5)))
  (is (= [3.0 "3"] (hr-views-slider-shows {:type :int :default 1} 3)))
  (testing "review 04 B1: NaN or an infinity shows the param's default, no throw"
    (is (= [1.0 "1.00"] (hr-views-slider-shows {:type :float :default 1.0} ##NaN)))
    (is (= [1.0 "1.00"] (hr-views-slider-shows {:type :float :default 1.0} ##Inf)))
    (is (= [4.0 "4"] (hr-views-slider-shows {:type :int :default 4} ##NaN)))
    (is (= [4.0 "4"] (hr-views-slider-shows {:type :int :default 4} ##-Inf)))
    (is (= [0.0 "0"] (hr-views-slider-shows {:type :int} ##Inf)) "no default: 0")))

(defn- hf-status-static-field-text
  [param-spec value]
  (let [desc (mod-param/modulator-param-control
              {:param-key :p
               :param-spec (merge {:min 0.0 :max 10.0 :default 1} param-spec)
               :current-value value
               :on-change-event {:event/type :chain/update-param}
               :modulator-event-base {:event/type :x}})]
    (get-in desc [:children 0 :children 2 :children 1 :text])))

(deftest an-int-field-past-the-long-range-doesnt-throw-test
  (testing "inside the long range, the whole part"
    (is (= [2.5 "2"] (hr-views-slider-shows {:type :int :default 1} 2.5)))
    (is (= [-2.5 "-2"] (hr-views-slider-shows {:type :int :default 1} -2.5)))
    (is (= "2" (hf-status-static-field-text {:type :int} 2.5)))
    (is (= "3000000000" (hf-status-static-field-text {:type :int} 3e9)) "past the int range, inside the long's"))
  (testing "past it, the value as a number, no throw"
    (is (= [1e19 "1.0E19"] (hr-views-slider-shows {:type :int :default 1} 1e19)))
    (is (= [-1e19 "-1.0E19"] (hr-views-slider-shows {:type :int :default 1} -1e19)))
    (is (= "1.0E19" (hf-status-static-field-text {:type :int} 1e19))))
  (testing "a saved static value that isn't finite shows the param's default"
    (doseq [bad [##Inf ##-Inf ##NaN]]
      (is (= "1" (hf-status-static-field-text {:type :int} bad)) (str ":int " bad))
      (is (= "1.00" (hf-status-static-field-text {:type :float} bad)) (str ":float " bad))))
  (is (= "2.50" (hf-status-static-field-text {:type :float} 2.5)) "a :float field: two decimals"))

(deftest modulator-choices-hide-the-internal-types-test
  (let [descriptors (:modulators (registries/descriptors))
        ids (fn [domain] (set (map :id (mod-param/modulator-choices descriptors domain))))]
    (testing "internal modulators are hidden from the dropdown"
      (is (contains? descriptors :unified-keyframe-param) "registered, for keyframe evaluation")
      (is (not (contains? (ids :cue-chains) :unified-keyframe-param)))
      (is (not-any? #(= :internal (:category %)) (mod-param/modulator-choices descriptors :cue-chains))))
    (testing "user-facing modulators, MIDI, OSC and the fader too, are offered"
      (is (every? (ids :cue-chains) [:sine :triangle :sawtooth :ease-in :ease-out :ease-in-out :square :random :decay
                                     :pos-x :pos-y :radial :point-index :angle :midi :osc :macro])))
    (testing "calibration offers none of the ones that follow a press"
      (is (not-any? (ids :projector-effects) [:envelope :step :energy]))
      (is (every? (ids :cue-chains) [:envelope :step :energy])))))

(deftest calibration-has-no-restart-on-test
  (let [shows? (fn [domain id]
                 (some? (desc/by-id (desc/render (desc/context (desc/starter-state))
                                                 {:fx/type mod-param/modulator-param-control
                                                  :param-key :amount
                                                  :param-spec {:type :float :min 0.0 :max 3.0 :default 1.0}
                                                  :current-value {:type :sine :active? true :min 0.0 :max 1.0 :period 1.0}
                                                  :on-change-event {:event/type :chain/update-param :domain domain}
                                                  :modulator-event-base {:domain domain}})
                                    id)))]
    (is (= [true false] (map #(shows? :projector-effects %) ["modulator-amount-period" "modulator-amount-restart-on"]))
        "calibration never sees a press")
    (is (shows? :effect-chains "modulator-amount-restart-on"))))
