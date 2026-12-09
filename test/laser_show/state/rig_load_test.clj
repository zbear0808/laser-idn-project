(ns laser-show.state.rig-load-test
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.rig-load :as rig-load]))

(def ^:private rig-doc
  {:rig-file/version 1
   :projectors {:projector-10-0-0-5-1 {:name "Laser L" :host "10.0.0.5" :service-id 1 :enabled? true
                                       :zone-groups [:group-beams]}}
   :virtual-projectors {}
   :rig {:order [:projector-10-0-0-5-1] :middle :split :split-width 0.75}
   :chains {:projector-effects {}}
   :zone-groups {:group-beams {:id :group-beams :name "Beams" :color "#123456"}}})

(def ^:private show (history/mark-clean (domains/build-initial-state)))

(def ^:private path "/rigs/rig.edn")

(defn- loaded
  [locked? found modified]
  (rig-load/loaded-rig show {:path path :locked? locked? :found found :modified modified}))

(defn- rig-file [result]
  (select-keys (get-in result [:state :rig-file]) [:path :status :read-only? :written-at]))

(deftest loaded-rig-decides-status-and-read-only-test
  (doseq [[label locked? read expected]
          [["this window holds the lock" true {:status :ok :doc rig-doc}
            {:path path :status :ok :read-only? false :written-at 5000}]
           ["another window holds it" false {:status :ok :doc rig-doc}
            {:path path :status :locked :read-only? true :written-at 5000}]
           ["a newer build's file, locked here" true {:status :newer :doc rig-doc}
            {:path path :status :newer :read-only? true :written-at 5000}]
           ["no file" true {:status :missing}
            {:path path :status :missing :read-only? false :written-at nil}]
           ["unreadable, no backup: no doc, so no written-at" true {:status :reset :notice "Kept aside"}
            {:path path :status :reset :read-only? false :written-at nil}]]]
    (testing label
      (is (= expected (rig-file (loaded locked? read 5000)))))))

(deftest loaded-rig-recovers-only-in-the-window-that-writes-test
  (let [read {:status :recovered :doc rig-doc :notice "Read the backup"}]
    (is (= {:notice "Read the backup" :recovered? true}
           (select-keys (loaded true read 5000) [:notice :recovered?]))
        "locked: the backup's rig is written again")
    (is (= {:notice "Read the backup" :recovered? false}
           (select-keys (loaded false read 5000) [:notice :recovered?]))
        "read only: another window writes it")
    (is (false? (:recovered? (loaded true {:status :ok :doc rig-doc} 5000))))
    (is (nil? (:notice (loaded true {:status :ok :doc rig-doc} 5000))))))

(deftest loaded-rig-brings-the-rig-and-its-groups-in-clean-test
  (let [{:keys [state]} (loaded true {:status :ok :doc rig-doc} 5000)]
    (is (= "Laser L" (get-in state [:projectors :projector-10-0-0-5-1 :name])) "the file's rig")
    (is (= "Beams" (get-in state [:zone-groups :group-beams :name])) "its group joins the show's")
    (is (every? #(contains? (:zone-groups state) %) (keys (:zone-groups show))) "beside the show's own")
    (is (= "Beams" (get-in state [:project :saved-document :zone-groups :group-beams :name]))
        "and its saved baseline, so the show isn't dirty")
    (is (false? (history/derive-dirty state state)))
    (is (false? (get-in state [:project :dirty?]))))
  (testing "no file: the show's rig as it was"
    (let [{:keys [state]} (loaded true {:status :missing} nil)]
      (is (= (:projectors show) (:projectors state)))
      (is (= (:zone-groups show) (:zone-groups state))))))
