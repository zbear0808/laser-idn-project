(ns laser-show.events.settings-autosave-test
  "settings.edn follows this machine's settings: after an event that changes one, the pipeline asks for :settings/write;
   a show edit or a resize never does, and nothing is written with no file set or while another window has the rig.
   Events run through the real pipeline; only the write test writes a file."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.settings-autosave :as settings-autosave]
            [laser-show.state.core :as state]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.test-support.files :as test-files]
            [laser-show.test-support.grid :as tg]
            [laser-show.test-support.pipeline :as pipeline])
  (:import [java.io File]))

(def ^:private sa-path "/a/settings.edn")

(defn- sa-state
  []
  (-> (domains/build-initial-state)
      (assoc-in [:settings-file :path] sa-path)
      (tg/with-cue [0 0] {:items [{:type :preset :preset-id :circle}]})
      (history/mark-clean)))

(deftest machine-change-writes-test
  (let [effects (pipeline/event-effects (sa-state) {:event/type :input/osc-set-port :port 9123})
        s (:state effects)]
    (is (= sa-path (get-in effects [:settings/write :path])))
    (is (= 9123 (get-in effects [:settings/write :doc :osc :port])))
    (is (= #{:window :midi :osc :djlink :timecode :places :link :gamepad :keyboard :output} (set (keys (get-in effects [:settings/write :doc])))))
    (is (false? (get-in s [:project :dirty?])) "the show isn't unsaved")
    (is (empty? (get-in s [:history :undo-stack])) "nor is there an undo step")
    (testing "each Settings change"
      (doseq [event [{:event/type :input/midi-disable}
                     {:event/type :input/midi-set-channel-filter :channels [0 9]}
                     {:event/type :input/osc-load-default-mappings}
                     {:event/type :djlink/set-enabled :enabled? true}
                     {:event/type :djlink/set-latency :ms 40}
                     {:event/type :ui/set-panel-size :panel :zones/groups :size 300.0}
                     {:event/type :ui/toggle-panel :place :main :slot :right}]]
        (let [effects (pipeline/event-effects (sa-state) event)]
          (is (some? (:settings/write effects)) (str (:event/type event)))
          (is (false? (get-in effects [:state :project :dirty?])) (str (:event/type event))))))))

(deftest link-gamepad-and-keyboard-switches-are-saved-test
  (doseq [[event path live value] [[{:event/type :timing/link-set-auto-connect :fx/event false} [:link :auto-connect?] [:link :auto-connect?] false]
                                   [{:event/type :timing/link-set-sync-enabled :fx/event true} [:link :sync-enabled?] [:link :sync-enabled?] true]
                                   [{:event/type :timing/toggle-link-sync} [:link :sync-enabled?] [:link :sync-enabled?] true]
                                   [{:event/type :timing/link-set-beat-sync :fx/event false} [:link :beat-sync?] [:link :beat-sync?] false]
                                   [{:event/type :timing/link-set-latency :fx/event 40} [:link :latency-ms] [:link :latency-ms] 40]
                                   [{:event/type :input/gamepad-disable} [:gamepad :enabled?] [:input :gamepad :enabled?] false]
                                   [{:event/type :input/keyboard-disable} [:keyboard :enabled?] [:input :keyboard :enabled?] false]]]
    (testing (pr-str event)
      (let [effects (pipeline/event-effects (sa-state) event)]
        (is (= value (get-in effects (into [:settings/write :doc] path))) "saved")
        (is (= value (get-in effects (into [:state :backend] live))) "and live")
        (is (false? (get-in effects [:state :project :dirty?]))))))
  (testing "Follow MIDI Clock turns Link sync off, saved too"
    (let [synced (:state (pipeline/event-effects (sa-state) {:event/type :timing/link-set-sync-enabled :fx/event true}))
          effects (pipeline/event-effects synced {:event/type :timing/midi-clock-sync :setting :clock-follow? :enabled? true})]
      (is (false? (get-in effects [:settings/write :doc :link :sync-enabled?])))))
  (testing "a bad latency is the default"
    (doseq [bad [nil ##NaN "7"]]
      (is (= 0 (get-in (pipeline/event-effects (sa-state) {:event/type :timing/link-set-latency :fx/event bad})
                       [:state :backend :link :latency-ms]))
          (pr-str bad)))))

(deftest show-edit-writes-nothing-test
  (doseq [event [{:event/type :timing/set-bpm :bpm 128.0}
                 {:event/type :grid/clear-cell :col 0 :row 0}
                 {:event/type :ui/set-active-tab :tab-id :projectors}
                 {:event/type :ui/window-resized :dimension :width :fx/event 1300.0}]]
    (let [effects (pipeline/event-effects (sa-state) event)]
      (is (some? (:state effects)) (str (:event/type event)))
      (is (nil? (:settings/write effects)) (str (:event/type event))))))

(deftest no-path-or-a-read-only-rig-writes-nothing-test
  (doseq [[why path value] [["no settings file" [:settings-file :path] nil]
                            ["another window has the rig, and the settings with it" [:rig-file :read-only?] true]]]
    (let [effects (pipeline/event-effects (assoc-in (sa-state) path value) {:event/type :input/osc-set-port :port 9123})]
      (is (= 9123 (get-in effects [:state :config :osc :port])) why)
      (is (nil? (:settings/write effects)) why))))

(deftest write-failure-shows-a-notice-test
  (test-files/with-temp-dir "settings-autosave-test"
    (fn [^File dir]
      (let [blocker (io/file dir "blocker")
            path (str (io/file blocker "settings.edn"))]
        (spit blocker "a file, not a folder")
        (state/init-state! (assoc-in (sa-state) [:settings-file :path] path))
        (events/event-handler {:event/type :input/osc-set-port :port 9123})
        (let [s (state/get-raw-state)]
          (is (string? (get-in s [:settings-file :error])))
          (is (= :error (get-in s [:ui :notice :level])))
          (is (re-find #"settings to .*settings\.edn: " (get-in s [:ui :notice :text])) "names the path and the reason"))
        (testing "a write that works, the cause put right, takes the error and its problem away"
          (is (= [[:settings]] (mapv :id (get-in (state/get-raw-state) [:ui :problems :stored]))))
          (io/delete-file blocker)
          (events/event-handler {:event/type :input/osc-set-port :port 9124})
          (is (= 9124 (get-in (settings-file/read-file path) [:doc :osc :port])))
          (is (nil? (get-in (state/get-raw-state) [:settings-file :error])))
          (is (= [] (get-in (state/get-raw-state) [:ui :problems :stored]))))
        (testing "and the next, with nothing to clear, sends no event"
          (let [seen (atom [])
                handle settings-autosave/handle]
            (with-redefs [settings-autosave/handle (fn [event] (swap! seen conj (:event/type event)) (handle event))]
              (events/event-handler {:event/type :input/osc-set-port :port 9125}))
            (is (= 9125 (get-in (settings-file/read-file path) [:doc :osc :port])))
            (is (= [] @seen))))))))
