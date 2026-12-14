(ns laser-show.events.recovery-handlers-test
  "The show's recovery copy as events (plans/2026-12-13-show-recovery/01-contract.md
   § 3, § 4): written while the show is dirty and its document changes, cleared
   when it turns clean, never for a read-only rig or while the start offers a
   copy. Every event runs through events/handle-event-pipeline; only the effects
   are looked at, so nothing here writes a file."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.test-support.pipeline :as pipeline]))

(def ^:private rig-path "/r/rig.edn")

(defn- rec-clean
  []
  (-> (domains/build-initial-state)
      (assoc-in [:rig-file :path] rig-path)
      (assoc-in [:project :current-file] "/s/a.zip")
      (history/mark-clean)))

(def ^:private rec-edit {:event/type :cue-chain/set-name :col 2 :row 0 :name "Edited"})

(defn- rec-dirty [] (pipeline/run-event (rec-clean) rec-edit))

(defn- rec-keys [effects] (select-keys effects [:recovery/write :recovery/clear]))

(deftest clean-to-dirty-writes-the-copy-test
  (let [effects (pipeline/event-effects (rec-clean) rec-edit)
        s (:state effects)]
    (is (true? (get-in s [:project :dirty?])))
    (is (= {:recovery/write {:rig-path rig-path :files (persistent/project-files s) :source "/s/a.zip"}}
           (rec-keys effects)))))

(deftest a-dirty-show-edited-again-writes-the-copy-test
  (let [effects (pipeline/event-effects (rec-dirty) (assoc rec-edit :name "Again"))]
    (is (= "Again" (get-in (:recovery/write effects) [:files "content.edn" :chains :cue-chains [2 0] :name])))))

(deftest a-dirty-show-whose-document-is-unchanged-writes-nothing-test
  (let [effects (pipeline/event-effects (rec-dirty) {:event/type :ui/set-active-tab :tab-id :projectors})]
    (is (some? (:state effects)))
    (is (= {} (rec-keys effects)))))

(deftest a-clean-show-that-stays-clean-writes-nothing-test
  (is (= {} (rec-keys (pipeline/event-effects (rec-clean) {:event/type :ui/set-active-tab :tab-id :projectors})))))

(deftest an-untitled-show-has-no-source-test
  (let [untitled (-> (rec-clean) (assoc-in [:project :current-file] nil) history/mark-clean)]
    (is (= {:source nil} (select-keys (:recovery/write (pipeline/event-effects untitled rec-edit)) [:source])))))

(deftest save-clears-the-recovery-test
  (let [effects (pipeline/event-effects (rec-dirty) {:event/type :project/mark-clean :file-path "/s/a.zip"})]
    (is (false? (get-in effects [:state :project :dirty?])))
    (is (= {:recovery/clear {:rig-path rig-path}} (rec-keys effects)))))

(deftest undo-to-the-saved-show-clears-the-recovery-test
  (is (= {:recovery/clear {:rig-path rig-path}}
         (rec-keys (pipeline/event-effects (rec-dirty) {:event/type :edit/undo})))))

(deftest open-and-new-clear-the-recovery-test
  (testing "New, the changes discarded"
    (is (= {:recovery/clear {:rig-path rig-path}}
           (rec-keys (pipeline/event-effects (rec-dirty) {:event/type :file/new-project :force? true})))))
  (testing "Open, the changes discarded"
    (let [contents (persistent/project-files (domains/build-initial-state))
          effects (pipeline/event-effects (rec-dirty) {:event/type :file/project-loaded :file-path "/s/b.zip"
                                                       :contents contents})]
      (is (= "/s/b.zip" (get-in effects [:state :project :current-file])))
      (is (= {:recovery/clear {:rig-path rig-path}} (rec-keys effects))))))

(deftest read-only-rig-writes-no-recovery-test
  (doseq [[label s] [["read only" (assoc-in (rec-clean) [:rig-file :read-only?] true)]
                     ["no rig file" (assoc-in (rec-clean) [:rig-file :path] nil)]]]
    (is (= {} (rec-keys (pipeline/event-effects s rec-edit))) label)
    (is (= {} (rec-keys (pipeline/event-effects (pipeline/run-event s rec-edit)
                                                {:event/type :project/mark-clean :file-path "/s/a.zip"})))
        (str label ": no clear either"))))

(deftest nothing-while-the-offer-is-open-test
  (let [offering #(assoc-in % [:ui :dialogs :recovery-offer] {:open? true :source "/s/a.zip" :written-at 1000})]
    (is (= {} (rec-keys (pipeline/event-effects (offering (rec-clean)) rec-edit))))
    (is (= {} (rec-keys (pipeline/event-effects (offering (rec-dirty)) {:event/type :project/mark-clean :file-path "/s/a.zip"}))))))
