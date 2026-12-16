(ns laser-show.routing.zone-patterns-test
  "Reroute's model: a table after an editor's edit, where a cue's Reroute sits
   and where it can send pictures."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.zone-patterns :as zone-patterns]))

(deftest stage-index-finds-the-first-reroute-test
  (is (= 1 (zone-patterns/stage-index [{:effect-id :scale} {:effect-id :reroute} {:effect-id :reroute}])))
  (is (nil? (zone-patterns/stage-index [{:effect-id :scale}])))
  (is (nil? (zone-patterns/stage-index nil))))

(deftest reroute-reach-is-each-moving-to-test
  (is (= [:auto/odd :auto/even]
         (zone-patterns/reroute-reach {:table (array-map :auto/left :auto/odd :auto/right :auto/even :all :all)})))
  (is (= [] (zone-patterns/reroute-reach {:table "text"}))))

(deftest edit-table-reads-the-table-as-it-is-test
  (let [t {:auto/left :auto/odd :auto/right :auto/even}]
    (testing "a from moves its row, keeping its to"
      (is (= {:auto/center :auto/odd :auto/right :auto/even} (zone-patterns/edit-table t {:op :from :from :auto/left :put :auto/center}))))
    (testing "a from another row has leaves the table as it is"
      (is (= t (zone-patterns/edit-table t {:op :from :from :auto/left :put :auto/right}))))
    (testing "a to"
      (is (= {:auto/left :all :auto/right :auto/even} (zone-patterns/edit-table t {:op :to :from :auto/left :put :all})))
      (is (= t (zone-patterns/edit-table t {:op :to :from :auto/center :put :all})) "a row the table no longer has"))
    (testing "remove, and add the first free place onto itself"
      (is (= {:auto/right :auto/even} (zone-patterns/edit-table t {:op :remove :from :auto/left})))
      (is (= (assoc t :auto/center :auto/center) (zone-patterns/edit-table t {:op :add :refs [:auto/left :auto/center :all]})))
      (is (= t (zone-patterns/edit-table t {:op :add :refs [:auto/left]})) "none free"))
    (testing "a table that isn't a map is an empty one; an op it doesn't know changes nothing"
      (is (= {:all :all} (zone-patterns/edit-table "text" {:op :add :refs [:all]})))
      (is (= t (zone-patterns/edit-table t {:op :rename}))))))
