(ns laser-show.events.recovery-handlers-test
  "The show's recovery copy as events: written while the show is dirty and its document changes, cleared
   when it turns clean, never for a read-only rig or while the start offers a
   copy. Every event runs through events/handle-event-pipeline; only the effects
   are looked at, so nothing here writes a file."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recovery-store :as recovery-store]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline]))

(def ^:private rig-path "/r/rig.edn")

(defn- rec-clean
  []
  (-> (domains/build-initial-state)
      (assoc-in [:rig-file :path] rig-path)
      (assoc-in [:project :current-file] "/s/a.zip")
      (tg/with-cue [2 0] {:items [] :name "Third"})
      (history/mark-clean)))

(def ^:private rec-edit {:event/type :cue-chain/set-name :cue-key (tg/ck 2 0) :name "Edited"})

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
    (is (= "Again" (tg/file-cue-in (:files (:recovery/write effects)) [2 0] :name)))))

(deftest a-dirty-show-with-nothing-more-unsaved-writes-nothing-test
  (let [dirty (-> (rec-clean)
                  (tg/with-fx [0 0] {:active? false :items [{:effect-id :rotation :id (random-uuid) :enabled? true :params {}}]})
                  history/mark-clean
                  (pipeline/run-event rec-edit))
        live [{:event/type :ui/set-active-tab :tab-id :projectors}
              {:event/type :timing/set-bpm :bpm 131.0}
              {:event/type :grid/trigger-cell :col 2 :row 0}
              {:event/type :effects/toggle-cell :col 0 :row 0}
              {:event/type :input/osc-set-port :port 9123}]]
    (doseq [event live]
      (let [effects (pipeline/event-effects dirty event)]
        (is (not= dirty (:state effects)) (str (:event/type event) " does something"))
        (is (= {} (rec-keys effects)) (str (:event/type event)))))
    (testing "an edit after a run of them is written, with the document as it is now"
      (let [played (reduce pipeline/run-event dirty (take 60 (cycle live)))
            files (get-in (pipeline/event-effects played (assoc rec-edit :name "Again")) [:recovery/write :files])]
        (is (= "Again" (tg/file-cue-in files [2 0] :name)))))))

(deftest a-clean-show-that-stays-clean-writes-nothing-test
  (is (= {} (rec-keys (pipeline/event-effects (rec-clean) {:event/type :ui/set-active-tab :tab-id :projectors})))))

(deftest an-untitled-show-has-no-source-test
  (let [untitled (-> (rec-clean) (assoc-in [:project :current-file] nil) history/mark-clean)]
    (is (= {:source nil} (select-keys (:recovery/write (pipeline/event-effects untitled rec-edit)) [:source])))))

(deftest save-clears-the-recovery-test
  (let [effects (pipeline/event-effects (rec-dirty) {:event/type :project/mark-clean :file-path "/s/a.zip"})]
    (is (false? (get-in effects [:state :project :dirty?])))
    (is (= {:recovery/clear {:rig-path rig-path}} (rec-keys effects)))))

(deftest save-clears-the-recovery-before-what-waited-for-it-test
  (let [exit {:event/type :file/exit :force? true}
        ks (mapv key (events/ordered-pipeline {:event/type :project/mark-clean :file-path "/s/a.zip" :then exit
                                               :state (assoc-in (rec-dirty) [:recent :path] "/r/recent.edn") :time 1000}))]
    (is (= :dispatch (peek ks)) "Exit ends the app, so it comes after the rest")
    (is (= #{:state :recent/remember :recovery/clear} (set (pop ks))))))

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

(defn- rec-offering
  [source]
  (-> (rec-clean)
      (assoc-in [:recent :path] "/r/recent.edn")
      (assoc-in [:ui :dialogs :recovery-offer] {:open? true :zip "/r/recovery/show.zip" :source source :written-at 1000})))

(def ^:private rec-contents
  (persistent/project-files (tg/assoc-cue-in (domains/build-initial-state) [3 3] [:name] "Recovered")))

(deftest restore-opens-dirty-on-the-source-path-test
  (let [offering (rec-offering "/s/a.zip")
        load (:project/load (pipeline/event-effects offering {:event/type :recovery/restore}))]
    (is (= {:file-path "/r/recovery/show.zip"
            :on-loaded {:event/type :recovery/loaded :source "/s/a.zip" :written-at 1000}
            :on-failed {:event/type :recovery/load-failed}}
           load))
    (let [effects (pipeline/event-effects offering (assoc (:on-loaded load) :file-path (:file-path load) :contents rec-contents))
          s (:state effects)]
      (is (= "Recovered" (get-in s (tg/cue-path s [3 3] :name))))
      (is (= "/s/a.zip" (get-in s [:project :current-file])) "Save writes the source")
      (is (true? (get-in s [:project :dirty?])) "unsaved")
      (is (false? (get-in s [:ui :dialogs :recovery-offer :open?])))
      (is (re-find #"^Restored your unsaved work from \d\d:\d\d\. Save to keep it\.$" (get-in s [:ui :notice :text])))
      (is (= {:path "/r/recent.edn" :file-path "/s/a.zip"} (:recent/remember effects)) "recents name the source")
      (is (= "/s/a.zip" (get-in effects [:recovery/write :source])) "and the copy is written again, as the show now is"))))

(deftest restore-of-an-untitled-show-has-no-file-test
  (let [effects (pipeline/event-effects (rec-offering nil) {:event/type :recovery/loaded :source nil :written-at 1000
                                                            :file-path "/r/recovery/show.zip" :contents rec-contents})]
    (is (nil? (get-in effects [:state :project :current-file])) "Save asks where")
    (is (true? (get-in effects [:state :project :dirty?])))
    (is (nil? (:recent/remember effects)) "never the recovery zip")))

(deftest restore-after-the-offer-closed-does-nothing-test
  (is (= {} (pipeline/event-effects (rec-clean) {:event/type :recovery/restore}))))

(deftest decline-sets-the-copy-aside-test
  (let [effects (pipeline/event-effects (rec-offering "/s/a.zip") {:event/type :recovery/decline :time 5000})]
    (is (false? (get-in effects [:state :ui :dialogs :recovery-offer :open?])))
    (is (= {:rig-path rig-path :now 5000} (:recovery/set-aside effects)))
    (is (false? (get-in effects [:state :project :dirty?])) "the show as it was")
    (is (nil? (:recovery/write effects))))
  (is (= {} (pipeline/event-effects (rec-clean) {:event/type :recovery/decline})) "a second close: nothing"))

(deftest a-copy-that-wont-open-is-set-aside-with-a-notice-test
  (testing "the zip doesn't read"
    (let [effects (pipeline/event-effects (rec-offering "/s/a.zip")
                                          {:event/type :recovery/load-failed :file-path "/r/recovery/show.zip"
                                           :reason "it isn't a show file (not a zip)" :time 5000})]
      (is (false? (get-in effects [:state :ui :dialogs :recovery-offer :open?])))
      (is (= :error (get-in effects [:state :ui :notice :level])))
      (is (= (str "The recovered copy couldn't be opened: it isn't a show file (not a zip). It was kept in the recovery folder as "
                  (recovery-store/declined-name 5000) ".")
             (get-in effects [:state :ui :notice :text])))
      (is (= {:rig-path rig-path :now 5000} (:recovery/set-aside effects)))))
  (testing "it reads, but isn't a show"
    (let [s (pipeline/run-event (rec-offering "/s/a.zip")
                                {:event/type :recovery/loaded :source "/s/a.zip" :written-at 1000
                                 :file-path "/r/recovery/show.zip" :contents {"content.edn" {:chains 7}}})]
      (is (false? (get-in s [:ui :dialogs :recovery-offer :open?])))
      (is (re-find #"^The recovered copy couldn't be opened" (get-in s [:ui :notice :text])))
      (is (nil? (get-in s (tg/cue-path s [3 3]))) "the show as it was"))))
