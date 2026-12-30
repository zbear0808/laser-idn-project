(ns laser-show.timeline.shared-effects-test
  "Which effects several clips share, and which of those one edit can change on all."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.shared-effects :as shared-effects]))

(defn- fx [id effect-id & [more]]
  (merge {:id id :effect-id effect-id :enabled? true :params {:x 1.0}} more))

(defn- clip [id effects & [more]]
  (merge {:id id :type :preset :effects effects} more))

(defn- shared [& clips]
  (shared-effects/shared-effects {:items (vec clips)} (set (map :id clips))))

(deftest shared-effects-test
  (testing "each with the clips it is on, and where the first clip has it"
    (is (= [{:effect (fx :a2 :scale) :owner-id :a :item-path [0] :effect-path [1] :editable? true :switch-mixed? false
             :shared-with [{:owner-id :b :effect-instance-id :b1} {:owner-id :c :effect-instance-id :c1}]}]
           (shared (clip :a [(fx :a1 :hue) (fx :a2 :scale)]) (clip :b [(fx :b1 :scale)]) (clip :c [(fx :c1 :scale) (fx :c2 :rotation)])))))
  (testing "two of a kind pair in their order; a third on one clip is left out"
    (is (= [[:a1 [:b1]] [:a2 [:b3]]]
           (map (juxt (comp :id :effect) #(map :effect-instance-id (:shared-with %)))
                (shared (clip :a [(fx :a1 :scale) (fx :a2 :scale) (fx :a3 :scale)])
                        (clip :b [(fx :b1 :scale) (fx :b2 :rotation) (fx :b3 :scale)]))))))
  (testing "what can hold no effect isn't asked, and an effect group isn't shared"
    (is (= [:a1] (map (comp :id :effect)
                      (shared (clip :a [{:id :g :type :group :items [(fx :g1 :hue)]} (fx :a1 :scale)])
                              (clip :b [{:id :h :type :group :items [(fx :h1 :hue)]} (fx :b1 :scale)])
                              (clip :p nil {:type :press}) (clip :n nil {:type :note})))))
    (is (= [] (shared (clip :p nil {:type :press})) (shared (clip :a [(fx :a1 :scale)]) (clip :b [])))))
  (testing "edited together only when equal and moved by nothing drawn for one clip"
    (doseq [[why both-have only-b editable? mixed?]
            [["equal" {} {} true false]
             ["with a modulator, the same" {:params {:x {:type :sine :active? true}}} {} true false]
             ["another value" {} {:params {:x 2.0}} false false]
             ["one off" {} {:enabled? false} false true]
             ["a curve each" {:automation {:x [[0.0 0.5]]}} {} false false]
             ["a drawn modulation" {:modulation {:x [[0.0 0.5]]}} {} false false]
             ["keyframes on" {:keyframe-modulator {:enabled? true}} {} false false]
             ["keyframes off" {:keyframe-modulator {:enabled? false}} {} true false]]]
      (is (= [[editable? mixed?]]
             (map (juxt :editable? :switch-mixed?)
                  (shared (clip :a [(fx :a1 :scale both-have)]) (clip :b [(fx :b1 :scale (merge both-have only-b))]))))
          why))))
