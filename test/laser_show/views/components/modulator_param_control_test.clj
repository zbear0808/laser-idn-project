(ns laser-show.views.components.modulator-param-control-test
  "What a choice param shows while static (zones plan Z5, 07 S-8)."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.modulator-param-control :as mod-param]))

(def ^:private spec {:choices [:a :b :c] :default :b})

(deftest choice-value-test
  (is (= :c (#'mod-param/choice-value spec :c)))
  (is (= :a (#'mod-param/choice-value spec 0.0)))
  (is (= :c (#'mod-param/choice-value spec 1.9999999999)) "⌊v + 1e-9⌋")
  (is (= :c (#'mod-param/choice-value spec 7)) "clamped to the last")
  (testing "review 04 A2: a saved static value that isn't finite, or past the long range, no throw"
    (is (= :c (#'mod-param/choice-value spec 1e19)) "clamped, as 7 is")
    (is (= :a (#'mod-param/choice-value spec -1e19)))
    (is (= :b (#'mod-param/choice-value spec ##Inf)) "not a number a modulator gives: the default")
    (is (= :b (#'mod-param/choice-value spec ##NaN)))))

(defn- hr-views-slider-shows
  "[slider value, field text] of a modulator param's slider for value."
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
