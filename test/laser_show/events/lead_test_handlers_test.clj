(ns laser-show.events.lead-test-handlers-test
  "The buffer test's events through the pipeline: one run at a time, only the
   current run's reports count, and this computer's lead is written to
   settings.edn, never the show, and not while the show lock is on."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.output.driver :as driver]
            [laser-show.state.domains :as domains]
            [laser-show.state.extractors :as ex]
            [laser-show.state.history :as history]
            [laser-show.test-support.pipeline :as pipeline]))

(defn- rig
  [& ids]
  (-> (domains/build-initial-state)
      (assoc :projectors (zipmap [:a :b :c] (map (fn [id] {:driver id :enabled? true}) ids)))
      (assoc-in [:backend :output :drivers] (driver/descriptors))
      (assoc-in [:settings-file :path] "/a/settings.edn")
      (history/mark-clean)))

(defn- run [state & events]
  (reduce (fn [s event] (or (:state (pipeline/event-effects s event)) s)) state events))

(def ^:private start {:event/type :lead-test/start})
(def ^:private result {:outcome :measured :verdict :shorter :lead-ms 15 :worst-ms 9.4 :lasers 16 :current-ms 30})

(defn- lead-test [state] (get-in state [:backend :lead-test]))

(deftest one-run-at-a-time-test
  (let [effects (pipeline/event-effects (rig :lsps) start)
        running (:state effects)
        {:keys [run-id]} (lead-test running)]
    (is (some? run-id))
    (is (= {:run-id run-id} (:lead-test/run effects)))
    (testing "what doesn't apply starts nothing"
      (doseq [[why state] [["it runs" running]
                           ["streaming" (assoc-in (rig :lsps) [:backend :streaming :running?] true)]
                           ["no laser with a buffer" (rig :idn)]]]
        (is (nil? (:lead-test/run (pipeline/event-effects state start))) why)))
    (is (true? (:lead-test/cancel (pipeline/event-effects running {:event/type :lead-test/cancel}))))
    (is (nil? (:lead-test/cancel (pipeline/event-effects (rig :lsps) {:event/type :lead-test/cancel}))))
    (testing "an earlier run's reports change nothing"
      (is (= (lead-test running)
             (lead-test (run running
                             {:event/type :lead-test/progress :run-id (random-uuid) :done-secs 5 :total-secs 660}
                             {:event/type :lead-test/done :run-id (random-uuid) :result result})))))
    (let [halfway (run running {:event/type :lead-test/progress :run-id run-id :done-secs 330 :total-secs 660})]
      (is (= {:phase :running :run-id run-id :done-secs 330 :total-secs 660} (lead-test halfway)))
      (is (= {:phase :done :result result}
             (lead-test (run halfway {:event/type :lead-test/done :run-id run-id :result result})))))))

(deftest using-a-result-test
  (let [done (assoc-in (rig :lsps) [:backend :lead-test] {:phase :done :result result})
        effects (pipeline/event-effects done {:event/type :lead-test/use :time 1798545720000})
        used (:state effects)
        saved {:lead-ms 15 :lead-test {:at-ms 1798545720000 :worst-ms 9.4 :lasers 16}}]
    (is (= 30 (ex/computer-lead-ms done)) "a result alone changes nothing")
    (is (= 15 (ex/computer-lead-ms used)))
    (is (= saved (get-in effects [:settings/write :doc :output])))
    (is (= {:phase :idle} (lead-test used)))
    (is (false? (get-in used [:project :dirty?])))
    (is (empty? (get-in used [:history :undo-stack])))
    (let [back (run used {:event/type :lead-test/use-default})]
      (is (= {:lead-ms nil :lead-test nil} (get-in back [:config :output])))
      (is (= 30 (ex/computer-lead-ms back))))
    (testing "only a measured result can be used"
      (let [stopped (assoc-in (rig :lsps) [:backend :lead-test] {:phase :done :result {:outcome :stopped}})]
        (is (= 30 (ex/computer-lead-ms (run stopped {:event/type :lead-test/use}))))))
    (testing "the show lock refuses both"
      (doseq [[state type] [[done :lead-test/use] [used :lead-test/use-default]]
              :let [locked (assoc-in state [:ui :show-lock?] true)
                    after (run locked {:event/type type})]]
        (is (= (ex/computer-lead-ms state) (ex/computer-lead-ms after)))
        (is (= {:text "Change This Computer's Buffer refused" :event type} (get-in after [:ui :show-lock-notice])))))))
