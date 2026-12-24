(ns laser-show.views.components.tabbed-bank-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.tabbed-bank :as tabbed-bank]))

(def ^:private item-button @#'tabbed-bank/item-button)

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-000000000001")

(def ^:private square {:id :square :name "Square" :category :geometric})

(def ^:private props
  {:item square :item-name-key :name :item-id-key :id
   :event-template {:event/type :timeline/add-preset-to-track :show-id show-id :track-id :t1}
   :style-class ["button" "compact" "bank-item-btn"]})

(deftest bank-click-event-unchanged-test
  (testing "without :drag-kind the button is exactly what it was: click only"
    (is (= {:fx/type :button
            :text "Square"
            :style-class ["button" "compact" "bank-item-btn"]
            :on-action {:event/type :timeline/add-preset-to-track :show-id show-id :track-id :t1
                        :item-id :square}}
           (item-button props)
           (item-button (assoc props :drag-kind nil)))))
  (testing "the click carries the item's id, not its definition: the handler reads that"
    (is (not (contains? (:on-action (item-button props)) :item))))
  (testing "with :drag-kind the click event is the same and the button is a drag source"
    (let [b (item-button (assoc props :drag-kind :preset))]
      (is (= (:on-action (item-button props)) (:on-action b)))
      (is (fn? (:on-drag-detected b)))
      (is (fn? (:on-drag-done b))))))

(deftest bank-item-own-event-and-params-test
  (testing "an item's :params go with its click and its drag"
    (let [file {:sha "abc" :name "GHOST.ild" :frames 916}
          b (item-button (assoc props :item {:id :ilda :key "abc" :name "GHOST.ild" :category :ilda :params {:file file}}
                                :drag-kind :preset))]
      (is (= {:file file} (get-in b [:on-action :params])))
      (is (= :ilda (get-in b [:on-action :item-id])))
      (is (fn? (:on-drag-detected b)))))
  (testing "two items of one :id are told apart by :key"
    (let [flow (fn [bank] (get-in bank [:children 1 :content :children]))
          items [{:id :ilda :key "a" :name "a.ild"} {:id :ilda :key "b" :name "b.ild"}]
          bank (tabbed-bank/tabbed-bank {:tab-definitions [{:id :ilda :label "ILDA"}] :active-tab :ilda
                                         :items-by-category {:ilda items} :item-event-template {:event/type :x}})]
      (is (= [[:ilda "a"] [:ilda "b"]] (mapv :fx/key (flow bank)))))))

(deftest bank-tab-header-test
  (let [flow (fn [bank] (get-in bank [:children 1 :content :children]))
        header {:fx/type :button :id "ilda-import" :text "Import"}
        other {:fx/type :button :id "ilda-test-12k" :text "12K"}
        bank (fn [tab items] (tabbed-bank/tabbed-bank {:tab-definitions [{:id :ilda :label "ILDA"} {:id :beam :label "Beam"}]
                                                       :active-tab tab :items-by-category {:ilda items}
                                                       :headers {:ilda [header other]} :empty-text "None"}))]
    (is (= [header other] (flow (bank :ilda []))) "a tab with its header and no items shows the header, not the empty text")
    (is (= ["ilda-import" "ilda-test-12k" [:x nil]] (mapv #(if (:id %) (:id %) (:fx/key %)) (flow (bank :ilda [{:id :x :name "X"}]))))
        "the header comes first, in order")
    (is (= ["None"] (mapv :text (flow (bank :beam [])))) "another tab has none")))
