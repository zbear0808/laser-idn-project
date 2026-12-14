(ns laser-show.routing.rig-check-test
  "Check rig's rows (safe-by-default P4): one fixture per kind, the order,
   and every fix an event the app routes that takes its row away."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.routing.rig-check :as rig-check]
            [laser-show.state.domains :as domains]
            [laser-show.test-support.pipeline :as pipeline]))

(def ^:private sbd-zone {:limit [-0.5 -0.5 0.5 0.5] :blocked []})

(defn- sbd-check-state
  [projectors & {:keys [looked-at running? calibrating]}]
  (cond-> (-> (domains/build-initial-state)
              (assoc :projectors projectors)
              (assoc-in [:rig :order] (vec (keys projectors)))
              (assoc-in [:rig-ui :looked-at] (set looked-at))
              (assoc-in [:backend :streaming :running?] (boolean running?)))
    calibrating (assoc-in [:projector-ui :calibrating-projector-id] calibrating)))

(defn- sbd-laser [n & {:as more}]
  (merge {:name n :host "10.0.0.1" :enabled? true :zone-groups [] :tags #{} :exclude-from-all? false :safety sbd-zone}
         more))

(defn- kinds-of [state]
  (mapv (juxt :kind :level) (rig-check/problems state)))

(deftest problems-test
  (testing "nothing to fix: every zone set, the audience laser out of All and looked at"
    (is (= [] (rig-check/problems (sbd-check-state {:p1 (sbd-laser "Stage")
                                                    :p2 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd]
                                                                   :exclude-from-all? true)}
                                                   :looked-at [:p2])))))
  (testing "an audience laser in All"
    (let [[row] (rig-check/problems (sbd-check-state {:p5 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd])}
                                                     :looked-at [:p5]))]
      (is (= {:id [:rig :audience-in-all :p5] :kind :audience-in-all :level :warning :projector-id :p5
              :text "Truss 2 scans the audience and is in All: every cue on All, Left, Right, Odd and Even reaches it."
              :go {:event/type :ui/reveal-projector :projector-id :p5}
              :actions [{:label "Exclude from All"
                         :event {:event/type :projectors/set-exclude-from-all :projector-id :p5 :exclude? true}}]}
             row))))
  (testing "a zone that can't be read"
    (is (= [[:zone-unreadable :warning]] (kinds-of (sbd-check-state {:p1 (sbd-laser "Stage Left" :safety {:limit "x"})}))))
    (is (= "Stage Left's safety zone can't be read, so it stays dark."
           (:text (first (rig-check/problems (sbd-check-state {:p1 (sbd-laser "Stage Left" :safety {:limit "x"})})))))))
  (testing "a zone never set: a warning when on, info when off"
    (let [never (dissoc (sbd-laser "Stage Left") :safety)]
      (is (= [[:zone-never-set :warning]] (kinds-of (sbd-check-state {:p1 never}))))
      (is (= [[:zone-never-set :info]] (kinds-of (sbd-check-state {:p1 (assoc never :enabled? false)}))))
      (is (= ["Set its zone" "Keep the whole range"]
             (mapv :label (:actions (first (rig-check/problems (sbd-check-state {:p1 never})))))))))
  (testing "an audience laser with the whole range"
    (is (= [[:audience-whole-range :warning]]
           (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd]
                                                      :exclude-from-all? true :safety {:limit [-1.0 -1.0 1.0 1.0] :blocked []})}
                                      :looked-at [:p1])))))
  (testing "the test pattern, while it shows"
    (is (= [[:test-pattern :warning]] (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 1")} :running? true :calibrating :p1))))
    (is (= [] (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 1")} :running? false :calibrating :p1)))
        "with Stream off it draws nothing"))
  (testing "an audience laser nobody has looked at this session"
    (is (= [[:audience-not-looked-at :info]]
           (kinds-of (sbd-check-state {:p1 (sbd-laser "Truss 2" :tags #{:crowd-scanning} :zone-groups [:crowd]
                                                      :exclude-from-all? true)})))))
  (testing "a laser whose two switches disagree"
    (let [tag-only (sbd-laser "Truss 2" :tags #{:crowd-scanning} :exclude-from-all? true)
          group-only (sbd-laser "Truss 3" :zone-groups [:crowd] :exclude-from-all? true)
          rows (rig-check/problems (sbd-check-state {:a tag-only :b group-only} :looked-at [:a :b]))]
      (is (= [[:audience-split "Put it in"] [:audience-split "Set it"]] (mapv (juxt :kind (comp :label first :actions)) rows)))
      (is (= "Truss 3 is in Crowd Scanning but isn't set to Scans the audience." (:text (second rows))))))
  (testing "Graphics marked but not in the group"
    (is (= [[:graphics-split :info]] (kinds-of (sbd-check-state {:p1 (sbd-laser "Stage Left" :tags #{:graphics})}))))))

(deftest problems-are-ordered-test
  (let [rows (rig-check/problems (sbd-check-state {:a (sbd-laser "A" :tags #{:graphics})
                                                   :b (dissoc (sbd-laser "B") :safety)
                                                   :c (sbd-laser "C" :tags #{:crowd-scanning} :zone-groups [:crowd])}))]
    (is (= [[:b :zone-never-set] [:c :audience-in-all] [:a :graphics-split] [:c :audience-not-looked-at]]
           (mapv (juxt :projector-id :kind) rows))
        "warnings first, then rig order")
    (is (= rows (rig-check/problems (sbd-check-state {:a (sbd-laser "A" :tags #{:graphics})
                                                      :b (dissoc (sbd-laser "B") :safety)
                                                      :c (sbd-laser "C" :tags #{:crowd-scanning} :zone-groups [:crowd])})))
        "pure: the same state, the same rows")))

(deftest every-fix-is-a-routed-event-test
  (let [state (sbd-check-state {:a (sbd-laser "A" :tags #{:graphics})
                                :b (dissoc (sbd-laser "B") :safety)
                                :c (sbd-laser "C" :tags #{:crowd-scanning} :zone-groups [:crowd])
                                :d (sbd-laser "D" :tags #{:crowd-scanning} :exclude-from-all? true)
                                :e (sbd-laser "E" :zone-groups [:crowd] :exclude-from-all? true :safety {:limit "x"})
                                :f (sbd-laser "F")}
                               :running? true :calibrating :f)]
    (doseq [{:keys [id actions go]} (rig-check/problems state)
            {:keys [label event]} (cons {:label "go" :event go} actions)]
      (testing (pr-str id label)
        (let [after (pipeline/run-event state event)]
          (is (not= state after) "the app routes it, and it does something")
          (when (and (not= "go" label) (not (#{"Set its zone" "Go there"} label)))
            (is (not (some #{id} (map :id (rig-check/problems after)))) "and its row goes")))))))
