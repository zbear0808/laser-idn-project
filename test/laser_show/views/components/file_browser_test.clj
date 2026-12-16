(ns laser-show.views.components.file-browser-test
  "The file browser's tree, as rows (plans/2026-12-13-cue-browser/00-plan.md P3)."
  (:require [clojure.test :refer [deftest is]]
            [laser-show.views.components.file-browser :as file-browser]))

(deftest tree-rows-test
  (let [roots [{:path "/c" :label "This Project · c" :id "browser-project"}]
        listings {"/c" {:entries [{:name "Loops" :kind :folder :path "/c/Loops"}
                                  {:name "Tunnel.edn" :kind :cue :path "/c/Tunnel.edn"}]}
                  "/c/Loops" {:entries []}}
        names #(mapv (juxt :name :depth) %)]
    (is (= [["This Project · c" 0]] (names (file-browser/tree-rows roots #{} listings))) "closed: the root alone")
    (is (= [["This Project · c" 0] ["Loops" 1] ["Tunnel.edn" 1]] (names (file-browser/tree-rows roots #{"/c"} listings))))
    (is (= [["This Project · c" 0] ["Loops" 1] ["Empty" 2] ["Tunnel.edn" 1]]
           (names (file-browser/tree-rows roots #{"/c" "/c/Loops"} listings))))
    (is (= [["This Project · c" 0] ["Reading…" 1]] (names (file-browser/tree-rows roots #{"/c"} {}))))
    (is (= [["This Project · c" 0] ["c isn't there." 1]] (names (file-browser/tree-rows roots #{"/c"} {"/c" {:error "c isn't there."}}))))
    (is (= [{:kind :note :path nil :name "No folder" :depth 0 :id "x" :root? true :expanded? false}]
           (file-browser/tree-rows [{:path nil :label "No folder" :id "x"}] #{} {})))))
