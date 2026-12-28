(ns laser-show.views.components.visual-editors.timeline.device-chain-test
  "The device chain's cards: an owner's own effects, then the nested ones,
   each with the path and owner an edit finds it by."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.views.components.visual-editors.timeline.device-chain :as device-chain]))

(def ^:private fx (fn [id] {:id id :effect-id :scale}))

(def ^:private clip
  {:id :c :type :group
   :effects [(fx :own) {:id :g :type :group :items [(fx :a) {:id :h :type :group :name "Inner" :items [(fx :b)]}]}]
   :items [{:id :i :type :preset :preset-id :circle :effects [(fx :child)]}
           {:id :j :type :group :name "Sub" :items [{:id :k :type :preset :preset-id :circle :effects [(fx :deep)]}]}]})

(deftest device-cards-test
  (let [cards (device-chain/device-cards {:kind :clip :entity clip :path [0]})]
    (is (= [[:own nil] [:g nil] [:a ["Group"]] [:b ["Group" "Inner"]] [:child ["Circle"]] [:deep ["Sub" "Circle"]]]
           (map (juxt (comp :id :effect) :within) cards)))
    (testing "each path leads to its effect, and to the owner named"
      (doseq [{:keys [effect owner-id item-path effect-path]} cards]
        (is (= effect (get-in [clip] (-> item-path (conj :effects) (into effect-path)))) (str (:id effect)))
        (is (= owner-id (:id (get-in [clip] item-path))) (str (:id effect))))))
  (testing "a folder's cards are its own: its tracks have theirs"
    (is (= [:own] (map (comp :id :effect)
                       (device-chain/device-cards {:kind :track :path [0]
                                                   :entity {:id :f :type :group :effects [(fx :own)]
                                                            :items [{:id :t :type :track :effects [(fx :t1)]}]}}))))))
