(ns laser-show.input.trigger-test
  "Unit tests for external trigger mapping, conversion, and learning."
  (:require [clojure.test :refer [deftest testing is]]
            [laser-show.input.learn-attempt :as learn-attempt]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.test-support.grid :as tg]))

(deftest input-handler-state-test
  (testing "Start and cancel learning state transformations"
    (let [initial-state {:config {:input {:trigger-map {}}}
                         :backend {:input {}}
                         :project {:document-id #uuid "00000000-0000-0000-0000-0000000024d1"}}
          target-action {:type :trigger-cue :target (tg/ck 1 2)}
          start {:event/type :input/start-learn
                 :state initial-state
                 :target-action target-action
                 :document-id #uuid "00000000-0000-0000-0000-0000000024d1"
                 :fresh-learn-id #uuid "00000000-0000-0000-0000-0000000024e1"}
          started-state (:state (input-handlers/handle start))]
      (is (= target-action (:target (learn-attempt/binding-attempt started-state))))
      (is (= {} (input-handlers/handle (dissoc start :document-id))) "a Start that names no show starts nothing")
      (is (= {} (input-handlers/handle (dissoc start :fresh-learn-id))) "nor one the pipeline gave no id")

      (let [canceled (input-handlers/handle {:event/type :input/cancel-learn
                                             :learn-id #uuid "00000000-0000-0000-0000-0000000024e1"
                                             :document-id #uuid "00000000-0000-0000-0000-0000000024d1"
                                             :state started-state})
            canceled-state (:state canceled)]
        (is (nil? (learn-attempt/active-learn canceled-state))))))

  (testing "Remove trigger removes entry from trigger-map"
    (let [key1 {:source :midi :channel 0 :note 60}
          key2 {:source :osc :id "/play"}
          initial-state {:config {:input {:trigger-map {key1 {:type :trigger-cue :target (tg/ck 0 0)}
                                                        key2 {:type :trigger-cue :target (tg/ck 0 1)}}}}}
          res (input-handlers/handle {:event/type :input/remove-trigger
                                      :state initial-state
                                      :trigger-key key1})
          res-map (get-in (:state res) [:config :input :trigger-map])]
      (is (nil? (get res-map key1)))
      (is (some? (get res-map key2)))))

  (testing "Clear cell triggers removes all triggers for target cell"
    (let [key1 {:source :midi :channel 0 :note 60}
          key2 {:source :osc :id "/cue1"}
          key3 {:source :midi :channel 0 :note 62}
          initial-state {:config {:input {:trigger-map {key1 {:type :trigger-cue :target (tg/ck 0 0)}
                                                        key2 {:type :trigger-cue :target (tg/ck 0 0)}
                                                        key3 {:type :trigger-cue :target (tg/ck 1 1)}}}}}
          res (input-handlers/handle {:event/type :input/clear-cell-triggers
                                      :state initial-state
                                      :target-action {:type :trigger-cue :target (tg/ck 0 0)}})
          res-map (get-in (:state res) [:config :input :trigger-map])]
      (is (nil? (get res-map key1)))
      (is (nil? (get res-map key2)))
      (is (= {:type :trigger-cue :target (tg/ck 1 1)} (get res-map key3))))))

(deftest trigger-behavior-update-test
  (let [key {:source :keyboard :id :space}
        doc #uuid "00000000-0000-0000-0000-0000000024d2"
        initial-state (tg/with-cue {:config {:input {:trigger-map
                                                     {key {:type :trigger-cue
                                                           :target (tg/ck 0 0)}}}}
                                    :project {:document-id doc}
                                    :ui {:dialogs {:trigger-editor {:open? true :col 0 :row 0 :cell-mode :cue}}}}
                                   [0 0] {:items []})
        update {:event/type :input/update-cell-trigger-action
                :state initial-state
                :target-action {:type :trigger-cue :target (tg/ck 0 0)}
                :document-id doc
                :fx/event :momentary}
        result (input-handlers/handle update)
        action (get-in (:state result) [:config :input :trigger-map key])]
    (is (= :momentary (:behavior action)))
    (is (= :momentary (get-in (:state result) [:ui :dialogs :trigger-editor :behavior])) "the editor's choice, in the same state")
    (is (not (contains? result :dispatch)) "no follow-up to merge into the dialog")
    (testing "only a choice the editor has, for the cell it is open on, in the show open now"
      (is (= {} (input-handlers/handle (assoc update :fx/event :retrigger))))
      (is (= {} (input-handlers/handle (assoc update :target-action {:type :trigger-cue :target (tg/ck 1 0)}))))
      (is (= {} (input-handlers/handle (assoc update :document-id #uuid "00000000-0000-0000-0000-0000000024d3"))))
      (is (= {} (input-handlers/handle (assoc-in update [:state :ui :dialogs :trigger-editor :open?] false)))))))
