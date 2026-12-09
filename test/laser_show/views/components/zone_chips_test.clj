(ns laser-show.views.components.zone-chips-test
  (:require [clj-font-awesome.core :as fa]
            [clojure.test :refer [deftest is]]
            [laser-show.views.components.zone-chips :as zone-chips]))

(deftest member-mark-test
  (is (= ["■" "◧" "◨" "■" "□" "×" "–" "·"]
         (mapv zone-chips/member-mark [:whole :left-half :right-half :member :not-member :excluded :off :not-in])))
  (is (= "" (zone-chips/member-mark nil))))

(deftest built-in-groups-show-a-lock-test
  (is (every? zone-chips/locked? [{:kind :all} {:kind :auto} {:kind :laser}]))
  (is (not-any? zone-chips/locked? [{:kind :custom} {:id :inherit :name "Inherit"} nil]))
  (is (= (fa/unicode! :lock :solid) (:text (zone-chips/lock-graphic {:id :auto/left :kind :auto}))))
  (is (nil? (zone-chips/lock-graphic {:id :graphics :kind :custom})) "none for your groups"))
