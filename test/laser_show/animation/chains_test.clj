(ns laser-show.animation.chains-test
  "Tests for chain management functions including deep copy and safe operations."
  (:require [clojure.set]
            [clojure.test :refer [deftest testing is]]
            [laser-show.animation.chains :as chains]))


;; Test Data Fixtures


(def sample-item-1
  {:id #uuid "00000000-0000-0000-0000-000000000001"
   :effect-id :scale
   :enabled? true
   :params {:x 1.0 :y 1.0}})

(def sample-item-2
  {:id #uuid "00000000-0000-0000-0000-000000000002"
   :effect-id :translate
   :enabled? true
   :params {:x 0.5 :y -0.5}})

(def sample-item-3
  {:id #uuid "00000000-0000-0000-0000-000000000003"
   :effect-id :rotate
   :enabled? false
   :params {:angle 45}})

(def sample-item-4
  {:id #uuid "00000000-0000-0000-0000-000000000004"
   :effect-id :scale
   :enabled? true
   :params {:x 2.0 :y 2.0}})

(def sample-item-5
  {:id #uuid "00000000-0000-0000-0000-000000000005"
   :effect-id :translate
   :enabled? true
   :params {:x 0.0 :y 0.0}})

(def sample-group
  {:id #uuid "00000000-0000-0000-0000-000000000010"
   :type :group
   :name "Test Group"
   :enabled? true
   :collapsed? false
   :items [sample-item-4 sample-item-5]})

(def nested-group
  {:id #uuid "00000000-0000-0000-0000-000000000020"
   :type :group
   :name "Outer Group"
   :enabled? true
   :items [{:id #uuid "00000000-0000-0000-0000-000000000011"
            :type :group
            :name "Inner Group"
            :enabled? true
            :items [sample-item-3]}
           sample-item-1]})

(def sample-chain
  [sample-item-1 sample-group sample-item-3])


;; Deep Copy Tests


(deftest deep-copy-item-test
  (testing "generates new UUID for leaf item"
    (let [original sample-item-1
          copied (chains/deep-copy-item original)]
      (is (uuid? (:id copied)))
      (is (not= (:id original) (:id copied)))
      (is (= (:effect-id original) (:effect-id copied)))
      (is (= (:params original) (:params copied)))))

  (testing "generates new UUIDs for group and all children"
    (let [original sample-group
          copied (chains/deep-copy-item original)]
      ;; Group itself has new ID
      (is (not= (:id original) (:id copied)))
      ;; All children have new IDs
      (is (not= (get-in original [:items 0 :id])
                (get-in copied [:items 0 :id])))
      (is (not= (get-in original [:items 1 :id])
                (get-in copied [:items 1 :id])))
      ;; Content preserved
      (is (= (:name original) (:name copied)))
      (is (= (count (:items original)) (count (:items copied))))))

  (testing "generates new UUIDs for deeply nested groups"
    (let [original nested-group
          copied (chains/deep-copy-item original)]
      ;; Outer group has new ID
      (is (not= (:id original) (:id copied)))
      ;; Inner group has new ID
      (is (not= (get-in original [:items 0 :id])
                (get-in copied [:items 0 :id])))
      ;; Item inside inner group has new ID
      (is (not= (get-in original [:items 0 :items 0 :id])
                (get-in copied [:items 0 :items 0 :id]))))))

(deftest deep-copy-items-test
  (testing "copies multiple items with new UUIDs"
    (let [originals [sample-item-1 sample-item-2 sample-item-3]
          copied (chains/deep-copy-items originals)]
      (is (= 3 (count copied)))
      ;; All have new IDs
      (doseq [[orig copy] (map vector originals copied)]
        (is (not= (:id orig) (:id copy)))
        (is (= (:effect-id orig) (:effect-id copy))))))

  (testing "handles empty vector"
    (is (= [] (chains/deep-copy-items [])))))




(deftest find-path-by-id-test
  (testing "finds top-level item"
    (let [chain sample-chain
          path (chains/find-path-by-id chain (:id sample-item-1))]
      (is (= [0] path))))

  (testing "finds nested item"
    (let [chain sample-chain
          ;; Item inside the group at index 1
          nested-id (get-in chain [1 :items 0 :id])
          path (chains/find-path-by-id chain nested-id)]
      (is (= [1 :items 0] path))))

  (testing "returns nil for non-existent ID"
    (let [chain sample-chain
          path (chains/find-path-by-id chain (random-uuid))]
      (is (nil? path)))))


;; Group Operations Tests


(deftest create-group-test
  (testing "creates group with default options"
    (let [group (chains/create-group [sample-item-1])]
      (is (chains/group? group))
      (is (uuid? (:id group)))
      (is (= "New Group" (:name group)))
      (is (true? (:enabled? group)))
      (is (false? (:collapsed? group)))
      (is (= 1 (count (:items group))))))

  (testing "creates group with custom options"
    (let [group (chains/create-group [sample-item-1 sample-item-2]
                                     {:name "Custom" :collapsed? true})]
      (is (= "Custom" (:name group)))
      (is (true? (:collapsed? group)))
      (is (= 2 (count (:items group)))))))


;; Nesting Depth Tests


(deftest nesting-depth-test
  (testing "returns 0 for flat chain"
    (is (= 0 (chains/nesting-depth [sample-item-1 sample-item-2]))))

  (testing "returns 1 for single level of groups"
    (is (= 1 (chains/nesting-depth [sample-group]))))

  (testing "returns depth for nested groups"
    (is (= 2 (chains/nesting-depth [nested-group]))))

  (testing "returns 0 for empty chain"
    (is (= 0 (chains/nesting-depth [])))))

(deftest can-add-group-at-path?-test
  (testing "allows group at top level"
    (is (true? (chains/can-add-group-at-path? [] []))))

  (testing "allows group up to max depth"
    (is (true? (chains/can-add-group-at-path? [] [0 :items])))
    (is (true? (chains/can-add-group-at-path? [] [0 :items 0 :items]))))

  (testing "disallows group beyond max depth"
    (is (false? (chains/can-add-group-at-path? [] [0 :items 0 :items 0 :items 0 :items])))))


;; Collect Descendant IDs Tests


(deftest collect-descendant-ids-test
  (testing "returns nil for non-group item"
    (is (nil? (chains/collect-descendant-ids sample-item-1))))

  (testing "returns empty set for group with no children"
    (let [empty-group {:id #uuid "00000000-0000-0000-0000-000000000099"
                       :type :group
                       :name "Empty Group"
                       :items []}]
      (is (= #{} (chains/collect-descendant-ids empty-group)))))

  (testing "returns child IDs for group with leaf children"
    (let [result (chains/collect-descendant-ids sample-group)]
      ;; sample-group has sample-item-4 and sample-item-5
      (is (= 2 (count result)))
      (is (contains? result (:id sample-item-4)))
      (is (contains? result (:id sample-item-5)))
      ;; Does NOT include the group's own ID
      (is (not (contains? result (:id sample-group))))))

  (testing "returns all descendant IDs for nested groups"
    (let [result (chains/collect-descendant-ids nested-group)]
      ;; nested-group has: inner-group{sample-item-3}, sample-item-1
      ;; Should include: inner-group ID, sample-item-3 ID, sample-item-1 ID
      (is (= 3 (count result)))
      (is (contains? result #uuid "00000000-0000-0000-0000-000000000011")) ; inner group
      (is (contains? result (:id sample-item-3)))
      (is (contains? result (:id sample-item-1)))
      ;; Does NOT include the outer group's own ID
      (is (not (contains? result (:id nested-group))))))

  (testing "returns all descendant IDs for deeply nested empty groups"
    ;; group-a{group-b{group-c{}}} - 3 levels of empty nesting
    (let [group-c {:id #uuid "00000000-0000-0000-0000-0000000000c0"
                   :type :group
                   :name "Group C (empty)"
                   :items []}
          group-b {:id #uuid "00000000-0000-0000-0000-0000000000b0"
                   :type :group
                   :name "Group B"
                   :items [group-c]}
          group-a {:id #uuid "00000000-0000-0000-0000-0000000000a0"
                   :type :group
                   :name "Group A"
                   :items [group-b]}
          result (chains/collect-descendant-ids group-a)]
      ;; Should include group-b and group-c IDs
      (is (= 2 (count result)))
      (is (contains? result (:id group-b)))
      (is (contains? result (:id group-c)))
      ;; Does NOT include the root group's own ID
      (is (not (contains? result (:id group-a))))))

  (testing "returns all descendant IDs for groups containing only groups"
    ;; outer{middle-a{}, middle-b{inner{}}} - groups containing only groups
    (let [inner {:id #uuid "00000000-0000-0000-0000-000000000031"
                 :type :group
                 :name "Inner"
                 :items []}
          middle-a {:id #uuid "00000000-0000-0000-0000-000000000032"
                    :type :group
                    :name "Middle A"
                    :items []}
          middle-b {:id #uuid "00000000-0000-0000-0000-000000000033"
                    :type :group
                    :name "Middle B"
                    :items [inner]}
          outer {:id #uuid "00000000-0000-0000-0000-000000000034"
                 :type :group
                 :name "Outer"
                 :items [middle-a middle-b]}
          result (chains/collect-descendant-ids outer)]
      ;; Should include middle-a, middle-b, and inner IDs
      (is (= 3 (count result)))
      (is (contains? result (:id middle-a)))
      (is (contains? result (:id middle-b)))
      (is (contains? result (:id inner)))
      ;; Does NOT include the root group's own ID
      (is (not (contains? result (:id outer))))))

  (testing "returns all descendant IDs for mixed groups and items"
    ;; root{group-a{item-1, group-b{item-2}}, item-3}
    (let [item-1 {:id #uuid "00000000-0000-0000-0000-000000000041"
                  :effect-id :scale}
          item-2 {:id #uuid "00000000-0000-0000-0000-000000000042"
                  :effect-id :translate}
          item-3 {:id #uuid "00000000-0000-0000-0000-000000000043"
                  :effect-id :rotate}
          group-b {:id #uuid "00000000-0000-0000-0000-000000000044"
                   :type :group
                   :name "Group B"
                   :items [item-2]}
          group-a {:id #uuid "00000000-0000-0000-0000-000000000045"
                   :type :group
                   :name "Group A"
                   :items [item-1 group-b]}
          root {:id #uuid "00000000-0000-0000-0000-000000000046"
                :type :group
                :name "Root"
                :items [group-a item-3]}
          result (chains/collect-descendant-ids root)]
      ;; Should include all 5 descendants: group-a, item-1, group-b, item-2, item-3
      (is (= 5 (count result)))
      (is (contains? result (:id group-a)))
      (is (contains? result (:id item-1)))
      (is (contains? result (:id group-b)))
      (is (contains? result (:id item-2)))
      (is (contains? result (:id item-3)))
      ;; Does NOT include the root group's own ID
      (is (not (contains? result (:id root)))))))


;; fresh-ids (keyboard plan Phase 4, Step 4b)


(def ^:private t1 #uuid "00000000-0000-0000-0000-0000000000f1")
(def ^:private c1 #uuid "00000000-0000-0000-0000-0000000000c1")
(def ^:private e1 #uuid "00000000-0000-0000-0000-0000000000e1")

(def ^:private timeline-cell
  {:editor-type :timeline
   :tracks [{:id t1 :type :track :name "Track 1"}]
   :items [{:id c1 :track-id t1 :preset-id :circle :effects [{:id e1 :effect-id :scale}]}]
   :destination-zone {:zone-group-id :all}})

(defn- all-ids
  "Every :id in x, at any depth."
  [x]
  (->> (tree-seq coll? seq x)
       (keep #(when (map? %) (:id %)))
       set))

(deftest fresh-ids-renames-every-inner-id-test
  (let [copy (chains/fresh-ids timeline-cell)]
    (is (= 3 (count (all-ids copy))))
    (is (empty? (clojure.set/intersection (all-ids timeline-cell) (all-ids copy))) "T1, C1 and E1 are new")
    (is (every? uuid? (all-ids copy)))
    (is (= (-> timeline-cell (update :tracks (partial mapv #(dissoc % :id)))
               (update :items (partial mapv #(-> % (dissoc :id :track-id) (update :effects (partial mapv (fn [e] (dissoc e :id))))))))
           (-> copy (update :tracks (partial mapv #(dissoc % :id)))
               (update :items (partial mapv #(-> % (dissoc :id :track-id) (update :effects (partial mapv (fn [e] (dissoc e :id)))))))))
        "nothing else changes"))
  (testing "a group, its children and their effects"
    (let [g {:id #uuid "00000000-0000-0000-0000-0000000000a0" :type :group
             :items [{:id #uuid "00000000-0000-0000-0000-0000000000a1" :effects [{:id #uuid "00000000-0000-0000-0000-0000000000a2"}]}]}
          copy (chains/fresh-ids g)]
      (is (= 3 (count (all-ids copy))))
      (is (empty? (clojure.set/intersection (all-ids g) (all-ids copy)))))))

(deftest fresh-ids-keeps-inner-references-test
  (let [copy (chains/fresh-ids timeline-cell)]
    (is (= (get-in copy [:tracks 0 :id]) (get-in copy [:items 0 :track-id])) ":track-id follows its track")))

(deftest fresh-ids-leaves-outside-references-test
  (let [t #uuid "00000000-0000-0000-0000-0000000000f9"
        copy (chains/fresh-ids [{:id c1 :track-id t}])]
    (is (not= c1 (get-in copy [0 :id])))
    (is (= t (get-in copy [0 :track-id])) "a duplicated clip keeps its track, which isn't inside"))
  (is (= {:target :zone/a :items [{:preset-id :circle}]}
         (chains/fresh-ids {:target :zone/a :items [{:preset-id :circle}]}))
      "nothing to rename: the same value"))

(deftest deep-copy-item-regenerates-nested-effect-ids-test
  (let [item {:id c1 :type :preset :preset-id :circle :effects [{:id e1 :effect-id :scale}]}
        copy (chains/deep-copy-item item)
        in-group (chains/deep-copy-item {:id t1 :type :group :items [item]})]
    (is (not= c1 (:id copy)))
    (is (not= e1 (get-in copy [:effects 0 :id])) "p15: before Step 4b the effect kept its id")
    (is (not= e1 (get-in in-group [:items 0 :effects 0 :id])) "in a group too")
    (is (uuid? (:id (chains/deep-copy-item {:effect-id :scale}))) "an item without an id gets one")
    (is (uuid? (:id (chains/deep-copy-item {:id :a :preset-id :circle}))) "and one with a keyword id a uuid, as before")))


;; What an effects cell stores, on or off (plans/2026-11-23-cljfx-reactivity/11@385b6bac)

(def ^:private stored-pattern
  {:id #uuid "00000000-0000-0000-0000-000000000032"
   :effect-id :zone-pattern
   :enabled? true
   :params {:style :chase}})

(def ^:private disabled-tree
  "A zone pattern and a scale in a disabled group, inside a group (plan 11
   §7's fourth cell)."
  [{:id #uuid "00000000-0000-0000-0000-000000000030"
    :type :group
    :name "Outer"
    :items [{:id #uuid "00000000-0000-0000-0000-000000000031"
             :type :group
             :name "Off"
             :enabled? false
             :items [stored-pattern sample-item-1]}]}])

(deftest stored-effect-content-keeps-disabled-descendants-test
  (testing "a disabled group's effects are stored, in order and as they are; none of them plays"
    (let [{:keys [has-content? leaves]} (chains/stored-effect-content disabled-tree)]
      (is (true? has-content?))
      (is (= [stored-pattern sample-item-1] leaves))
      (is (= [#uuid "00000000-0000-0000-0000-000000000032" #uuid "00000000-0000-0000-0000-000000000001"]
             (mapv :id leaves)))
      (is (empty? (chains/flatten-chain disabled-tree)) "the playback walk skips the whole subtree")))
  (testing "disabled leaves, and a kind twice, in document order"
    (let [{:keys [leaves]} (chains/stored-effect-content sample-chain)]
      (is (= [sample-item-1 sample-item-4 sample-item-5 sample-item-3] leaves))
      (is (= [:scale :scale :translate :rotate] (mapv :effect-id leaves)))
      (is (= [true true true false] (mapv :enabled? leaves))))
    (is (= [sample-item-3 sample-item-1] (:leaves (chains/stored-effect-content [nested-group])))
        "a disabled leaf in a nested group"))
  (testing "groups only: occupied, with no effect"
    (is (= {:has-content? true :leaves []}
           (chains/stored-effect-content [{:type :group :items [{:type :group :enabled? false :items []}]}]))))
  (testing "nothing stored"
    (is (= {:has-content? false :leaves []} (chains/stored-effect-content [])))
    (is (= {:has-content? false :leaves []} (chains/stored-effect-content nil))))
  (testing "only groups' items are looked in: an effect-shaped map in a leaf's params is no effect"
    (let [leaf (assoc sample-item-2 :params {:x 0.5 :inner {:effect-id :scale :enabled? true}})]
      (is (= [leaf] (:leaves (chains/stored-effect-content [leaf])))))))
