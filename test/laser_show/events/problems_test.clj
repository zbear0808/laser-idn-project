(ns laser-show.events.problems-test
  "Every failure the handlers tell of is kept as a problem as well as shown as a notice,
   and goes when it is put right or dismissed."
  (:require [clojure.test :refer [deftest is testing]]
            [laser-show.events.handlers :as handlers]
            [laser-show.events.helpers :as h]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.status.problems :as problems]))

(defn- run
  [state event]
  (:state (handlers/handle-event (assoc event :state state :time 5000)) state))

(defn- kept [state]
  (get-in state [:ui :problems :stored]))

(def ^:private s0
  (-> (domains/build-initial-state)
      (assoc-in [:projector-ui :scan-id] 7)
      (assoc-in [:projector-ui :scanning?] true)
      (assoc-in [:backend :link :connecting] :manual)
      (assoc-in [:backend :input :osc :requests :server] 1)
      (assoc-in [:backend :input :midi :requests :connections] 2)))

(def ^:private failures
  [["Open" {:event/type :file/project-load-failed :file-path "/x/friday.zip" :reason "it isn't there"}
    [:open "/x/friday.zip"] "Could not open friday.zip: it isn't there" :error]
   ["Save" {:event/type :file/save-failed :file-path "/x/friday.zip" :reason "No space left on device"}
    [:save "/x/friday.zip"] "Could not save friday.zip: No space left on device" :error]
   ["the start" {:event/type :rig/startup-notice :text "Your rig file couldn't be read." :level :warning}
    [:startup] "Your rig file couldn't be read." :warning]
   ["the settings file" {:event/type :settings/write-failed :path "/x/settings.edn" :error "Read-only file system"}
    [:settings] "Couldn't save this computer's settings to /x/settings.edn: Read-only file system" :error]
   ["a scan" {:event/type :projectors/scan-failed :scan-id 7 :error "Network is unreachable"}
    [:scan :failed] "Could not scan the network: Network is unreachable" :error]
   ["a scan's warnings" {:event/type :projectors/scan-complete :scan-id 7 :devices [] :warnings ["FB3 timed out"]}
    [:scan :warnings] "FB3 timed out" :warning]
   ["OSC" {:event/type :input/osc-started :request-id 1 :server-running? false :port 9000 :error "Could not listen for OSC on port 9000"}
    [:osc] "Could not listen for OSC on port 9000" :error]
   ["MIDI" {:event/type :input/midi-connected :request-id 2 :connected-devices [] :error "Could not connect to MIDI input Pad"}
    [:midi] "Could not connect to MIDI input Pad" :error]
   ["Carabiner" {:event/type :timing/carabiner-connected :connected? false}
    [:carabiner] "Could not connect to Carabiner" :warning]
   ["an add-on's install" {:event/type :addons/install-failed :file-path "/x/nova.jar" :error "Unknown platform :beos"}
    [:install "/x/nova.jar"] "Could not install nova.jar: Unknown platform :beos" :error]])

(deftest a-failure-is-kept-and-shown-test
  (doseq [[why event id text level] failures]
    (testing why
      (let [s (run s0 event)]
        (is (= [[id text level 5000 1]] (mapv (juxt :id :text :level :at-ms :count) (kept s))))
        (is (= {:text text :level level} (select-keys (get-in s [:ui :notice]) [:text :level])) "and flashes at the bottom")))))

(deftest an-add-on-refused-at-start-is-kept-test
  (let [s (run s0 {:event/type :addons/loaded :drivers {} :dir "/x"
                   :addons [{:source "/x/a.jar" :state :loaded} {:source "/x/nova.jar" :state :failed :error "No descriptor"}
                            {:source "/x/old.jar" :state :skipped :error "Replaced"}]})]
    (is (= [[[:addon "/x/nova.jar"] "Add-on nova.jar didn't load: No descriptor" :warning]] (mapv (juxt :id :text :level) (kept s))))))

(deftest a-success-takes-its-problem-away-test
  (let [failed (fn [i] (run s0 (second (nth failures i))))
        after (fn [i event] (mapv :id (kept (run (failed i) event))))]
    (is (= [] (after 1 {:event/type :project/mark-clean :file-path "/x/friday.zip"})) "saved")
    (is (= [[:save "/x/friday.zip"]] (after 1 {:event/type :project/mark-clean :file-path "/x/other.zip"})) "another file saved")
    (is (= [] (after 0 {:event/type :file/project-loaded :file-path "/x/friday.zip"
                        :contents (persistent/project-files (domains/build-initial-state))})) "opened")
    (doseq [i [4 5]]
      (let [again (-> (failed i) (assoc-in [:projector-ui :scan-id] 8) (assoc-in [:projector-ui :scanning?] true))]
        (is (= [] (kept (run again {:event/type :projectors/scan-complete :scan-id 8 :devices []}))) "a scan with nothing to say")))
    (let [again (assoc-in (failed 6) [:backend :input :osc :requests :server] 3)]
      (is (= [] (kept (run again {:event/type :input/osc-started :request-id 3 :server-running? true :port 9001})))))
    (is (= [] (after 6 {:event/type :input/devices-checked :osc {:server-running? true :port 9000}})) "a check that got the port")
    (let [stopping (assoc-in (failed 6) [:backend :input :osc :requests :server] 3)]
      (is (= [] (kept (run stopping {:event/type :input/osc-stopped :request-id 3}))) "stopped"))
    (let [again (assoc-in (failed 7) [:backend :input :midi :requests :connections] 3)]
      (is (= [] (kept (run again {:event/type :input/midi-connected :request-id 3 :connected-devices ["Pad"]})))))
    (is (= [] (after 8 {:event/type :timing/carabiner-connected :connected? true})))))

(deftest report-and-dismiss-test
  (let [{s :state later :dispatch-later} (h/report-problem s0 (problems/osc-failed "one") 1000)
        s (:state (h/report-problem s (problems/midi-failed "two") 2000))]
    (is (= :ui/clear-notice (get-in later [:event :event/type])) "the notice goes by its timer; the row stays")
    (is (= [[:midi] [:osc]] (mapv :id (kept s))))
    (is (= [[:osc]] (mapv :id (kept (run s {:event/type :problems/dismiss :id [:midi]})))))
    (is (= [] (kept (run s {:event/type :problems/clear-all}))))))

(deftest new-and-open-keep-the-problems-test
  (let [s (run s0 (second (first failures)))]
    (is (= (kept s) (kept (persistent/default-show-state s nil))) "they are about this machine")
    (is (not (contains? (persistent/project-files s) :ui)))
    (is (= (persistent/project-files s0) (persistent/project-files s)) "and nothing of them is saved")))
