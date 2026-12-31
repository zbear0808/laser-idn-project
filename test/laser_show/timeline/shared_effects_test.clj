(ns laser-show.timeline.shared-effects-test
  "Which effects several clips share, and which of those one edit can change on all."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.animation.effects.shape]
            [laser-show.timeline.shared-effects :as shared-effects]))

(defn- fx [id effect-id & [more]]
  (merge {:id id :effect-id effect-id :enabled? true :params {:x-scale 1.0}} more))

(defn- clip [id effects & [more]]
  (merge {:id id :type :preset :effects effects} more))

(defn- shared [& clips]
  (shared-effects/shared-effects {:items (vec clips)} (set (map :id clips))))

(deftest shared-effects-test
  (testing "each with the clips it is on, and where the first clip has it"
    (is (= [{:effect (fx :a2 :scale) :owner-id :a :item-path [0] :effect-path [1] :why nil :switch-mixed? false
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
  (testing "edited together unless one plays differently or is drawn on, and why not is said"
    (let [sine {:type :sine :active? true :min 0.0 :max 4.0}
          pick " Select one clip to edit it."]
      (doseq [[what on-a on-b why mixed?]
              [["equal" {} {} nil false]
               ["the same modulator" {:params {:x-scale sine}} {:params {:x-scale sine}} nil false]
               ["keyframes switched on and off again" {} {:keyframe-modulator {:enabled? false :period 4.0}} nil false]
               ["a modulator switched off at the value the other has" {:params {:x-scale 1.0}} {:params {:x-scale (assoc sine :active? false :value 1.0)}} nil false]
               ["and one with no value of its own, at its middle" {:params {:x-scale 2}} {:params {:x-scale (assoc sine :active? false)}} nil false]
               ["a setting one holds no value for, at its default" {} {:params {:y-scale 1.0}} nil false]
               ["Advanced's clamp off and on again" {} {:clamp-after? true} nil false]
               ["another value" {:params {:x-scale 1.0}} {:params {:x-scale 2.0}} (str "X Scale is set differently." pick) false]
               ["a modulator on one" {:params {:x-scale 1.0 :y-scale 1.0}} {:params {:x-scale sine :y-scale 2.0}}
                (str "X Scale, Y Scale are set differently." pick) false]
               ["the clamp" {} {:clamp-after? false} (str "Clamp after this transform is set differently." pick) false]
               ["one off" {} {:enabled? false} "It is off in 1 of 2 clips. Click its switch to make them alike." true]
               ["a curve each" {:automation {:x-scale [[0.0 0.5]]}} {:automation {:x-scale [[0.0 0.5]]}} (str "Curves move it in all 2 clips." pick) false]
               ["a drawn modulation on one" {} {:modulation {:x-scale [[0.0 0.5]]}} (str "Curves move it in 1 of 2 clips." pick) false]
               ["keyframes on in one, and off itself" {} {:enabled? false :keyframe-modulator {:enabled? true}}
                (str "Keyframes are on in 1 of 2 clips. It is off in 1 of 2 clips." pick) true]]]
        (is (= [[why mixed?]]
               (map (juxt :why :switch-mixed?) (shared (clip :a [(fx :a1 :scale on-a)]) (clip :b [(fx :b1 :scale on-b)]))))
            what)))))
