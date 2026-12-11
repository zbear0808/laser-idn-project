(ns laser-show.views.components.commit-field-test
  "The commit field's rules as data: what a commit does with the typed text,
   when it puts the applied text back, and the number parsers its fields
   share."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.commit-field :as commit-field]))

(deftest commit-dispatches-the-event-or-puts-the-text-back-test
  (let [on-commit #(when (= "2" %) {:event/type :x/set :n 2})]
    (is (= {:dispatch {:event/type :x/set :n 2}} (commit-field/commit "1" "2" on-commit)))
    (is (= {:put-back "1"} (commit-field/commit "1" "abc" on-commit)) "refused text: the field shows its text again")
    (is (= {:put-back "1"} (commit-field/commit "1" "" on-commit)))
    (testing "text left as it was commits nothing, and on-commit isn't asked"
      (is (nil? (commit-field/commit "1" "1" (fn [_] (throw (ex-info "asked" {})))))))))

(deftest settled-text-puts-back-what-the-app-applied-test
  (is (= "1" (commit-field/settled-text "2" "2" "1")) "the event applied nothing: the field shows the applied text")
  (is (nil? (commit-field/settled-text "2" "2" "2")) "it applied what was typed")
  (is (nil? (commit-field/settled-text "2" "23" "1")) "typing since: the field is left alone"))

(deftest parse-whole-test
  (doseq [[typed n] [["12" 12] [" 12 " 12] ["-3" -3] ["0" 0]
                     ["abc" nil] ["" nil] ["  " nil] ["1.5" nil] ["1 2" nil] [nil nil]]]
    (is (= n (commit-field/parse-whole typed)) (pr-str typed))))

(deftest parse-port-test
  (doseq [[typed port] [["1" 1] ["9000" 9000] [" 9300 " 9300] ["65535" 65535]
                        ["0" nil] ["65536" nil] ["70000" nil] ["-1" nil]
                        ["abc" nil] ["" nil] ["  " nil] ["9100.5" nil] ["NaN" nil]]]
    (is (= port (commit-field/parse-port typed)) (pr-str typed))))
