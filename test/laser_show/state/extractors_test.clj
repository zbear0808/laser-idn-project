(ns laser-show.state.extractors-test
  (:require [clojure.test :refer [deftest is]]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]))

(deftest bpm-is-a-finite-positive-tempo-or-the-default-test
  (is (= 128.0 (ex/bpm {:timing {:bpm 128.0}})))
  (is (= 90.0 (ex/bpm {:timing {:bpm 90}})) "a long, as a double")
  (doseq [bad [nil ##NaN ##Inf ##-Inf "128" 0.0 -40.0]]
    (is (= domains/default-bpm (ex/bpm {:timing {:bpm bad}})) (pr-str bad)))
  (is (= domains/default-bpm (ex/bpm {})) "no timing at all"))
