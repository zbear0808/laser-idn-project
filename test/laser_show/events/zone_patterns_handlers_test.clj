(ns laser-show.events.zone-patterns-handlers-test
  "Reroute's events (zones plan Z5, 07 §6): a cue's Reroute from its chip, a
   new Reroute cell, and a cue's Reroute edited as a chain."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.test-support.starter :as starter]
            [laser-show.test-support.pipeline :as pipeline]))

(defn- fresh
  []
  (-> (domains/build-initial-state)
      (starter/apply-starter-cue-chains)
      (starter/apply-starter-effects)
      (assoc-in [:timing :bpm] 120.0)
      (assoc-in [:playback :playing?] true)
      (history/mark-clean)))

(defn- patterns [state col row] (get-in state [:chains :cue-chains [col row] :zone-patterns]))

(deftest add-cue-reroute-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
        [rr :as ps] (patterns s 0 0)]
    (is (= 1 (count ps)))
    (is (= :reroute (:effect-id rr)))
    (is (= {:table {}} (:params rr)) "an empty table: it moves nothing yet")
    (is (uuid? (:id rr)))
    (is (true? (:enabled? rr)))
    (is (= "Add Reroute" (history/undo-label (:history s))) "an undo step")
    (is (true? (get-in s [:project :dirty?])))
    (is (= {:open? true :cue-key [0 0]} (get-in s [:ui :dialogs :zone-pattern-editor])) "the effect window opens on it")
    (testing "a cue that has one: it opens, and none is added"
      (let [s2 (pipeline/run-event (assoc-in s [:ui :dialogs :zone-pattern-editor :open?] false) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})]
        (is (= ps (patterns s2 0 0)))
        (is (true? (get-in s2 [:ui :dialogs :zone-pattern-editor :open?])))))
    (testing "remove takes it away, and leaves the cue's other zone-stage items"
      (let [other {:id #uuid "6f1c0000-0000-0000-0000-0000000000aa" :effect-id :scale :enabled? true :params {}}
            with-other (update-in s [:chains :cue-chains [0 0] :zone-patterns] #(into [other] %))
            after (pipeline/run-event with-other {:event/type :zone-patterns/remove-cue-reroute :cue-key [0 0]})]
        (is (= [other] (patterns after 0 0)))
        (is (= "Remove Reroute" (history/undo-label (:history after))))
        (is (nil? (patterns (pipeline/run-event s {:event/type :zone-patterns/remove-cue-reroute :cue-key [0 0]}) 0 0)) "the last one: the key goes")))
    (testing "on a show"
      (let [u #uuid "6f1c0000-0000-0000-0000-000000000003"
            s0 (assoc-in (fresh) [:chains :shows u] {:editor-type :timeline :items [] :name "Intro"})]
        (is (= [:reroute] (mapv :effect-id (get-in (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute :cue-key [:show u]}) [:chains :shows u :zone-patterns]))))))
    (testing "no cue there, or none named: nothing"
      (let [s0 (fresh)]
        (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute :cue-key [7 3]}))))
        (is (= (:chains s0) (:chains (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute}))))
        (is (not (get-in (pipeline/run-event s0 {:event/type :zone-patterns/add-cue-reroute :cue-key [7 3]}) [:ui :dialogs :zone-pattern-editor :open?])))))))


(deftest new-reroute-cell-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/new-cell :col 2 :row 1})
        cell (get-in s [:chains :effect-chains [2 1]])
        [fx] (:items cell)]
    (is (= :reroute (:effect-id fx)))
    (is (= {:table {}} (:params fx)))
    (is (false? (:active? cell)))
    (is (some? (:id fx)))
    (is (= "New Reroute" (history/undo-label (:history s))))
    (is (true? (get-in s [:ui :dialogs :effect-chain-editor :open?])) "its editor opens")
    (is (= [2 1] ((juxt :col :row) (get-in s [:ui :dialogs :effect-chain-editor]))))
    (testing "a cell that has effects is left as it is (the Master at [0 3])"
      (let [s0 (fresh)]
        (is (= (get-in s0 [:chains :effect-chains [0 3]])
               (get-in (pipeline/run-event s0 {:event/type :zone-patterns/new-cell :col 0 :row 3}) [:chains :effect-chains [0 3]])))))))


(deftest cue-reroute-domain-edits-params-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
        edited (pipeline/run-event s {:event/type :chain/update-param :domain :cue-zone-patterns :entity-key [0 0]
                                      :effect-path [0] :param-key :table :value {:auto/left :auto/right}})]
    (is (= {:auto/left :auto/right} (get-in (patterns edited 0 0) [0 :params :table])) "its params edit with no new event")
    (is (seq (get-in edited [:history :undo-stack])) "an undo step")
    (testing "the cue's items are untouched"
      (is (= (get-in s [:chains :cue-chains [0 0] :items]) (get-in edited [:chains :cue-chains [0 0] :items]))))))

(deftest edit-ref-table-reads-the-current-table-test
  (let [s (pipeline/run-event (fresh) {:event/type :zone-patterns/add-cue-reroute :cue-key [0 0]})
        edit (fn [state e] (pipeline/run-event state {:event/type :chain/edit-ref-table :domain :cue-zone-patterns :entity-key [0 0]
                                       :effect-path [0] :param-key :table :edit e}))
        table #(get-in (patterns % 0 0) [0 :params :table])
        added (-> s
                  (edit {:op :add :refs [:auto/left :auto/right]})
                  (edit {:op :add :refs [:auto/left :auto/right]}))]
    (is (= {:auto/left :auto/left :auto/right :auto/right} (table added)) "two edits sent from one render both land")
    (is (= {:auto/left :auto/odd :auto/right :auto/right} (table (edit added {:op :to :from :auto/left :put :auto/odd}))))
    (is (= "Edit Reroute" (history/undo-label (:history added))))))

