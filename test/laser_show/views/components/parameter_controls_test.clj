(ns laser-show.views.components.parameter-controls-test
  (:require [clojure.test :refer [deftest is testing]]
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

(deftest an-int-slider-past-the-int-range-doesnt-throw-test
  (is (= [3e9 "3000000000"] (pc-views-slider-shows {:type :int :default 1} 3e9)))
  (is (= [1e19 "1.0E19"] (pc-views-slider-shows {:type :int :default 1} 1e19))))

(defn- pc-views-place-list
  [zones pair?]
  (desc/render (desc/context (desc/starter-state))
               {:fx/type param-controls/param-ref-list
                :param-key :zones
                :param-spec {:key :zones :label "Places" :type :ref-list :default [:auto/left :auto/right]}
                :current-value zones
                :on-change-event {:event/type :chain/update-param :domain :cue-zone-patterns :entity-key [0 0] :effect-path [0]}
                :label-width 80
                :pair? pair?}))

(defn- pc-views-pick
  [tree id text]
  (:on-action (some #(when (= text (:text %)) %) (:items (desc/by-id tree id)))))

(deftest place-list-sends-ops-not-lists-test
  (let [edit (fn [e] {:event/type :chain/edit-ref-list :domain :cue-zone-patterns :entity-key [0 0] :effect-path [0]
                      :param-key :zones :edit e})
        lane (pc-views-place-list [:auto/left :auto/right] false)]
    (is (= (edit {:op :remove :ref :auto/right}) (:on-action (desc/by-id lane "zone-pattern-place-remove-1"))))
    (is (= (edit {:op :toggle :ref :auto/center}) (pc-views-pick lane "zone-pattern-lane-add" "   Center")))
    (is (= (edit {:op :toggle :ref :auto/left}) (pc-views-pick lane "zone-pattern-lane-add" "✓ Left")))
    (testing "the Swap pair's pickers"
      (let [pair (pc-views-place-list [:auto/left :auto/right] true)]
        (is (= (edit {:op :set-pair :index 1 :ref :auto/center}) (pc-views-pick pair "zone-pattern-pair-1" "   Center")))))))
