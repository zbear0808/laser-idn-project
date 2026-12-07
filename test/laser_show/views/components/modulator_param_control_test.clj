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
