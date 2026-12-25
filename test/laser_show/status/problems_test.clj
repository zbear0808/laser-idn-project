(ns laser-show.status.problems-test
  "The problem rows: a laser's while it fails, warns or draws too slowly."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.status.problems :as problems]))

(def ^:private rig
  {:running? true
   :order [:b :a]
   :cards {:a {:name "Laser L" :host "10.0.0.5" :port 7255} :b {:name "Laser R" :host "10.0.0.6" :port 7255}}})

(deftest output-rows-test
  (let [rows #(problems/output-rows (assoc rig :statuses %))
        open {:event/type :ui/reveal-projector :projector-id :a}]
    (testing "a failure: the sentence, what to do, the raw text, its card and a way to turn it off"
      (is (= [{:id [:laser :a :error] :group :output :level :error
               :text "Laser L: 10.0.0.5 doesn't answer"
               :fix "Check its power and cable, and that it's on this computer's network."
               :raw "java.net.NoRouteToHostException: No route to host"
               :go open
               :actions [{:label "Open card" :event open}
                         {:label "Turn off" :event {:event/type :projectors/set-enabled :projector-id :a :enabled? false}}]}]
             (rows {:a {:state :error :error "java.net.NoRouteToHostException: No route to host"} :b {:state :streaming}}))))
    (is (= [["Laser L: Corner Pin skipped" :warning] ["Laser L draws 14 fps (its minimum is 20)" :warning]]
           (mapv (juxt :text :level)
                 (rows {:a {:state :streaming :warning "Corner Pin skipped" :low? true :load {:guard-fps 14 :min-fps 20}}}))))
    (is (= [[:laser :b :error] [:laser :a :error] [:laser :old :error]]
           (mapv :id (rows (zipmap [:a :old :b] (repeat {:state :error :error "gone"})))))
        "in rig order, then one the rig no longer has")
    (is (= [] (rows {:a {:state :streaming :fps 60.0} :b {:state :starting}})) "nothing wrong")
    (is (= [] (problems/output-rows (assoc rig :running? false :statuses {:a {:state :error :error "gone"}})))
        "Stream off: an old error is no problem now")))
