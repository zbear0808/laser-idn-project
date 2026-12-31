(ns laser-show.views.components.parameter-controls-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.presets :as presets]
            [laser-show.test-support.desc :as desc]
            [laser-show.views.components.parameter-controls :as param-controls]))

(defn- pc-views-slider-shows
  [param-spec value]
  (let [desc (param-controls/param-slider
              {:param-key :p
               :param-spec (merge {:min 0.0 :max 10.0} param-spec)
               :current-value value
               :on-change-event {:event/type :chain/update-param}
               :on-text-event {:event/type :chain/update-param-from-text}
               :label-width 80})]
    [(get-in desc [:children 1 :value]) (get-in desc [:children 2 :text])]))

(deftest a-param-hides-while-its-flag-is-on-test
  (let [params-map (param-controls/params-vector->map
                    [{:key :x-scale :type :float} {:key :y-scale :type :float :hidden-when :uniform?}
                     {:key :uniform? :type :boolean}])
        shown #(mapv first (param-controls/shown-params params-map %))]
    (is (= [:x-scale :y-scale :uniform?] (shown {:uniform? false})))
    (is (= [:x-scale :uniform?] (shown {:uniform? true})) "Y Scale under Uniform")
    (is (= [:x-scale :y-scale :uniform?] (shown {:uniform? "true"})) "only true hides it")
    (is (= [:x-scale :uniform?]
           (mapv :param-key (:children (param-controls/param-controls-list {:params-map params-map :current-params {:uniform? true}}))))
        "the parameter list shows what shown-params gives")))

(deftest a-flag-shows-checked-only-when-true-test
  (doseq [[v checked?] [[true true] [false false] [0.0 false] [nil false] ["true" false]]]
    (let [d (#'param-controls/param-checkbox {:param-key :uniform? :param-spec {:type :boolean :default false}
                                              :current-value v :on-change-event {:event/type :chain/update-param}})]
      (is (= checked? (get-in d [:children 0 :value])) (pr-str v)))))

(deftest slider-reads-a-bad-stored-value-as-the-default-test
  (is (= [2.5 "2.50"] (pc-views-slider-shows {:type :float :default 1.0} 2.5)))
  (is (= [3.0 "3"] (pc-views-slider-shows {:type :int :default 1} 3)))
  (testing "NaN or an infinity shows the param's default, as the modulator param does"
    (is (= [1.0 "1.00"] (pc-views-slider-shows {:type :float :default 1.0} ##NaN)))
    (is (= [1.0 "1.00"] (pc-views-slider-shows {:type :float :default 1.0} ##Inf)))
    (is (= [4.0 "4"] (pc-views-slider-shows {:type :int :default 4} ##-Inf)))
    (is (= [0.0 "0"] (pc-views-slider-shows {:type :int} ##NaN)) "no default: 0"))
  (testing "a modulator's static value, and a bad one"
    (is (= [2.0 "2.00"] (pc-views-slider-shows {:type :float :default 1.0}
                                               {:type :sine :active? false :min 0.0 :max 4.0})))
    (is (= [1.0 "1.00"] (pc-views-slider-shows {:type :float :default 1.0}
                                               {:type :sine :active? false :value ##NaN}))))
  (testing "not a number: the default"
    (is (= [1.0 "1.00"] (pc-views-slider-shows {:type :float :default 1.0} "x")))))

(deftest a-value-several-items-differ-in-shows-as-mixed-test
  (let [described (fn [f spec v] (desc/descs (f {:param-key :k :param-spec spec :current-value v :mixed? true
                                                 :on-change-event {:event/type :e} :on-text-event {:event/type :e}
                                                 :label-width 80})))
        shown (fn [id descs] (some #(when (= id (:id %)) %) descs))]
    (let [descs (described #'param-controls/param-slider {:type :float :min 0.0 :max 1.0 :default 0.2} 0.5)]
      (is (= "Mixed" (:text (shown "param-k-field" descs))))
      (is (some #(= 0.5 (:value %)) descs) "its slider is at the first one's"))
    (let [descs (described #'param-controls/param-choice {:type :choice :choices [:a :b] :default :a} :b)]
      (is (= "Mixed" (:prompt-text (shown "param-k-choice" descs))))
      (is (not-any? #(= :b (:value %)) descs)))
    (is (true? (:indeterminate (shown "param-k-check" (described #'param-controls/param-checkbox {:type :boolean} true)))))))

(deftest an-int-slider-past-the-int-range-doesnt-throw-test
  (is (= [3e9 "3000000000"] (pc-views-slider-shows {:type :int :default 1} 3e9)))
  (is (= [1e19 "1.0E19"] (pc-views-slider-shows {:type :int :default 1} 1e19))))

(defn- sections-shown
  [preset-id params]
  (let [rows (param-controls/preset-param-sections (presets/presets-by-id preset-id) params {})
        row (fn [d] (or (:param-key d) (:text d) :color))]
    (mapv #(if (= :titled-pane (:fx/type %))
             [(:text %) (:expanded %) (mapv row (:children (:content %)))]
             (row %))
          rows)))

(deftest preset-sections-test
  (testing "a preset without sections: its rows in order"
    (is (= [:color :radius :num-points] (sections-shown :circle {}))))
  (testing "Loops: the colour, then its sections, the second loop's rows once it is on"
    (is (= [:color
            ["Shape" true [:x-freq :y-freq :phase :phase-speed]]
            ["Second loop · off" true [:mix]]
            ["Finish" true [:decay :size :num-points]]]
           (sections-shown :abstract {})))
    (is (= ["Second loop · in use" true [:mix :x2-freq :y2-freq :phase-2 :phase-2-speed]]
           (nth (sections-shown :abstract {:mix 0.5}) 2))))
  (testing "Layered Waves: a layer's rows under what they move"
    (let [[_ layer-1 & others] (sections-shown :abstraction {})]
      (is (= ["Layer 1" true ["Side to side" :b1-x-amp :b1-x-wave :b1-x-per :b1-x-phase :b1-x-speed :b1-x-ofs
                              "Up and down" :b1-y-amp :b1-y-wave :b1-y-per :b1-y-phase :b1-y-speed :b1-y-ofs
                              "Pinch" :b1-blank :b1-m-amp :b1-m-ofs]]
             layer-1))
      (is (= [["Layer 2 · off" false] ["Layer 3 · off" false] ["3D · off" false] ["Copies · off" false] ["Finish" false]]
             (map #(subvec % 0 2) others))))
    (let [title (fn [i params] (first (nth (sections-shown :abstraction params) i)))]
      (is (= "Layer 2 · in use" (title 2 {:b2-x-amp 0.3})))
      (is (= "Layer 2 · off" (title 2 {:b2-x-mode :off :b2-y-mode :off})) "a direction turned off isn't in use")
      (is (= "Layer 2 · off" (title 2 {:b2-x-amp 0}) (title 2 {:b2-x-amp ##NaN}) (title 2 {:b2-x-mode "add"}))
          "a whole 0 or a bad value is what the frame draws: nothing")
      (is (= "3D · in use" (title 4 {:rot-x-speed 10.0})))
      (is (= "Copies · in use" (title 5 {:mirror-x? true}))))))
