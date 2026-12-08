(ns laser-show.views.components.tabbed-bank-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.tabbed-bank :as tabbed-bank]))

(def ^:private item-button @#'tabbed-bank/item-button)

(def ^:private show-id #uuid "6f1c0000-0000-4000-8000-000000000001")

(def ^:private square {:id :square :name "Square" :category :geometric})

(def ^:private props
  {:item square :item-name-key :name :item-id-key :id
   :event-template {:event/type :timeline/add-preset-to-track :show-id show-id :track-id :t1}
   :style-class "bank-item-btn"})

(deftest bank-click-event-unchanged-test
  (testing "without :drag-kind the button is exactly what it was: click only"
    (is (= {:fx/type :button
            :text "Square"
            :style-class "bank-item-btn"
            :on-action {:event/type :timeline/add-preset-to-track :show-id show-id :track-id :t1
                        :item-id :square}}
           (item-button props)
           (item-button (assoc props :drag-kind nil)))))
  (testing "the click carries the item's id, not its definition: the handler reads that (reactivity plan 17)"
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
  (testing "an item's own :event replaces the template, and it isn't dragged"
    (let [ev {:event/type :ilda/import :then {:event/type :x}}
          b (item-button (assoc props :item {:id :ilda-import :name "Import" :event ev :button-id "ilda-import"}
                                :drag-kind :preset))]
      (is (= ev (:on-action b)))
      (is (= "ilda-import" (:id b)))
      (is (nil? (:on-drag-detected b))))))
