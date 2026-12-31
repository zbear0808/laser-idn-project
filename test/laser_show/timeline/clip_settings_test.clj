(ns laser-show.timeline.clip-settings-test
  "What several clips share, as the timeline's panel draws it."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.timeline.clip-settings :as clip-settings]
            [laser-show.timeline.model :as model]))

(defn- show-with
  [& items]
  (model/normalize-timeline-cue
   {:editor-type :timeline :tracks [{:id :t1 :type :track} {:id :t2 :type :track}]
    :items (vec (map-indexed (fn [i item] (merge {:timeline/start (* 4.0 (double i)) :timeline/duration 4.0 :track-id :t1} item)) items))}))

(defn- preset [id preset-id & {:as more}] (merge {:id id :type :preset :preset-id preset-id :params {}} more))

(defn- shared [cue explain] (clip-settings/shared cue (into #{:gone} (map :id) (:items cue)) explain))

(deftest shared-test
  (let [red {:red 1.0 :green 0.0 :blue 0.0}
        blue {:red 0.0 :green 0.0 :blue 1.0}
        press {:id :p :type :press :role :hit :timeline/duration 0.5}
        note {:id :n :type :note :timeline/duration 1.0}
        fx {:id :f :type :fx :timeline/duration 4.0}]
    (testing "a red circle and a blue one aimed Left"
      (let [{:keys [params] :as s} (shared (show-with (preset :a :circle :params (assoc red :radius 0.5))
                                                      (preset :b :circle :params (assoc blue :radius 0.5) :target :auto/left)) nil)]
        (is (= {:count 2
                :length {:ids #{:a :b} :beats 4.0 :mixed? false}
                :target {:ids #{:a :b} :mixed? true}
                :color {:ids #{:a :b} :values red :mixed? true}}
               (dissoc s :params)))
        (is (= [#{:a :b} :circle 0.5 #{}] ((juxt :ids :preset-id (comp :radius :values) :mixed) params)))))
    (testing "a setting one clip leaves at its default is the same as that default typed, a bad one too"
      (doseq [[radius mixed] [[0.5 #{}] [##NaN #{}] [1/2 #{}] [0.25 #{:radius}]]]
        (is (= mixed (get-in (shared (show-with (preset :a :circle) (preset :b :circle :params {:radius radius})) nil) [:params :mixed]))
            (pr-str radius))))
    (testing "different presets share a colour and no settings; a group has neither"
      (let [s (shared (show-with (preset :a :circle :params red) (preset :b :square :params red)
                                 {:id :g :type :group :items [(preset :in :circle :params blue)]}) nil)]
        (is (= [3 {:ids #{:a :b} :values red :mixed? false} nil] ((juxt :count :color :params) s)))
        (is (= #{:a :b :g} (get-in s [:target :ids])))))
    (testing "a press has no length; it, a note and an FX item have no target, and don't part circles from their settings"
      (let [s (shared (show-with (preset :a :circle) press note fx (preset :b :circle)) nil)]
        (is (= [5 #{:a :n :f :b} true #{:a :b} #{:a :b}]
               [(:count s) (get-in s [:length :ids]) (get-in s [:length :mixed?]) (get-in s [:target :ids]) (get-in s [:params :ids])]))
        (is (= {:count 1} (shared (show-with press) nil)))))
    (testing "what clips draw stays out of their settings: a text's words, a file"
      (let [s (shared (show-with (preset :a :text :params {:text "ONE"}) (preset :b :text :params {:text "TWO"})) nil)]
        (is (= #{} (get-in s [:params :mixed])))
        (is (not-any? #{:text :red :green :blue} (map :key (get-in s [:params :parameters]))))))
    (testing "a target neither sets is mixed when their tracks send them apart"
      (let [cue (show-with (preset :a :circle) (preset :b :circle :track-id :t2))
            target #(:target (shared cue {:item-inherits {:a {:target :auto/left :from :track} :b {:target % :from :track}}}))]
        (is (= {:ids #{:a :b} :mixed? true} (target :auto/right)))
        (is (= {:ids #{:a :b} :mixed? false :own nil :inherited {:target :auto/left :from :track}} (target :auto/left)))))))
