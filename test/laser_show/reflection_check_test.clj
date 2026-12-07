(ns laser-show.reflection-check-test
  "laser-show.reflection-check's verdicts (report) on warnings made up here:
   the check itself loads every src/ namespace, which no unit test should."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.reflection-check :as check]))

(defn- warning
  "A reflection warning about file at line, as -main finds it: [line kind file]."
  [file line]
  (re-matches check/warning
              (str "Reflection warning, " file ":" line ":5 - call to method x can't be resolved (target class is unknown).")))

(defn- errors [found failed base]
  (vec (:errors (#'check/report found failed base))))

(def ^:private link "laser_show/input/link.clj")

(deftest report-test
  (testing "each file at its count: nothing"
    (is (= [] (errors [(warning link 1)] [] {link 1}))))
  (testing "over its count: the file, then its warnings"
    (is (= [(str link " has 2 warnings, its baseline 1: type-hint the new call, don't raise the baseline.")
            (first (warning link 1)) (first (warning link 2))]
           (errors [(warning link 1) (warning link 2)] [] {link 1}))))
  (testing "under its count: lower it"
    (is (= [(str "Lower the baseline: " link " now has 1 (test-resources/reflection-baseline.edn)")]
           (errors [(warning link 1)] [] {link 2}))))
  (testing "none left, or an entry of 0: delete the entry"
    (doseq [base [1 0]]
      (is (= [(str "Lower the baseline: " link " now has none: delete its entry (test-resources/reflection-baseline.edn)")]
             (errors [] [] {link base}))
          (str "baseline " base))))
  (testing "a namespace that didn't load is named once: its uncounted warnings aren't a count to lower"
    (is (= ["Didn't load laser-show.input.link: boom"]
           (errors [] [['laser-show.input.link (ex-info "boom" {})]] {link 1})))))
