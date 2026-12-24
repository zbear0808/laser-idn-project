(ns laser-show.state.controller-setup-test
  "This computer's settings: MIDI,
   OSC, the CDJ network, timecode and the window live in settings.edn, never
   in a show. Open and New never change them nor sync a device; a Settings
   change writes the file and leaves the show saved; the start reads it back,
   and Exit writes the window's size."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.events.handlers.djlink :as djlink-handlers]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.input.osc :as osc]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.state.settings-file :as settings-file]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(defn- in-use
  []
  (-> (domains/build-initial-state)
      (update-in [:backend :input :midi] assoc
                 :enabled? true :channel-filter #{0} :connected-devices #{"APC40"}
                 :available-devices ["APC40"])
      (update-in [:backend :input :osc] assoc
                 :enabled? true :server-running? true :listening-port 9000 :port 9000
                 :address-mappings osc/default-mappings)
      (assoc-in [:config :midi] {:enabled? true :devices #{"APC40"} :channel-filter #{0}})
      (assoc-in [:config :osc] {:enabled? true :port 9000 :address-mappings osc/default-mappings})
      (update-in [:config :window] assoc :width 1440.0 :height 900.0)
      (history/mark-clean)))

(def ^:private setup-keys
  {:midi [:enabled? :channel-filter :connected-devices]
   :osc [:enabled? :server-running? :listening-port :port :address-mappings]})

(defn- setup
  [state]
  {:midi (select-keys (get-in state [:backend :input :midi]) (:midi setup-keys))
   :osc (select-keys (get-in state [:backend :input :osc]) (:osc setup-keys))})

(def ^:private theirs
  {:osc {:enabled? true :port 9001 :address-mappings {}}
   :djlink {:enabled? true :latency-ms 80}
   :midi {:enabled? false :devices #{"X"} :channel-filter #{3}}
   :timecode {:source :ltc :offset-ms 0 :freewheel-ms 500 :ltc {:device "Their Card" :channel 1} :mtc-input nil}
   :window {:width 640.0 :height 480.0}
   :grid {:cols 4 :rows 2}
   :idn {:host "10.0.0.66" :port 7255}})

(defn- todays-show
  []
  (update-in (persistent/project-files (domains/build-initial-state)) ["project-metadata.edn" :config] merge theirs))

(defn- pipe
  [state event]
  (events/handle-event-pipeline (merge {:time 0} event {:state state})))

(defn- machine [state] (select-keys (:config state) domains/machine-config-keys))

(defn- syncs
  [effects]
  (filter #{:input/sync :djlink/sync :timecode/sync}
          (map :event/type (cons (:dispatch effects) (:dispatch-n effects)))))

(deftest open-never-changes-the-machine-settings-test
  (test-files/with-temp-dir "controller-setup-test"
    (fn [^File dir]
      (let [show (str (io/file dir "theirs.zip"))
            _ (is (:saved? (persistent/write-project! show (todays-show))) "a show saved by today's build, setup and all")
            contents (:files (persistent/open-project show))
            before (in-use)
            effects (pipe before {:event/type :file/project-loaded :file-path show :contents contents})
            opened (:state effects)]
        (is (= show (get-in opened [:project :current-file])))
        (is (= (machine before) (machine opened)) "MIDI, OSC, CDJ, timecode and window as before the Open")
        (is (not-any? #(contains? (:config opened) %) [:grid :idn]) "the dead keys are dropped")
        (is (empty? (syncs effects)))
        (is (not-any? #(contains? effects %) [:input/osc-start :input/midi-connect :djlink/start :input/ltc-open]))
        (is (false? (get-in opened [:project :dirty?])))
        (testing "and the next Save drops their keys"
          (is (= (set domains/show-config-keys)
                 (set (keys (get-in (persistent/project-files opened) ["project-metadata.edn" :config]))))))))))

(deftest new-never-changes-the-machine-settings-test
  (let [before (in-use)]
    (doseq [[what effects] [["New" (menu/new-project before @persistent/default-show)]
                            ["an empty show" (menu/new-project before nil)]
                            ["New through the pipeline" (pipe before {:event/type :file/new-project})]]]
      (testing what
        (is (= (machine before) (machine (:state effects))))
        (is (empty? (syncs effects)))
        (is (false? (get-in effects [:state :project :dirty?])))))))

(deftest settings-changes-write-the-settings-file-test
  (let [s0 (assoc-in (history/mark-clean (domains/build-initial-state)) [:settings-file :path] "/a/settings.edn")
        start (pipe s0 {:event/type :input/osc-start-server})
        started (pipe (:state start) {:event/type :input/osc-started :server-running? true :port 9000
                                      :request-id (get-in start [:input/osc-start :request-id]) :save? true})]
    (is (= {:path "/a/settings.edn" :doc (persistent/settings-document (:state started))} (:settings/write started)))
    (is (true? (get-in started [:settings/write :doc :osc :enabled?])))
    (is (false? (get-in started [:state :project :dirty?])) "the show stays saved")))

(defn- handle
  [state event]
  (input-handlers/handle (assoc event :state state)))

(defn- answer
  [effects effect-key type & {:as status}]
  (merge {:event/type type :request-id (get-in effects [effect-key :request-id])}
         (select-keys (get effects effect-key) [:save?])
         status))

(deftest settings-changes-are-kept-live-and-saved-test
  (let [s0 (domains/build-initial-state)
        saved #(get-in %1 [:config %2])
        after (fn [state & events] (reduce #(:state (handle %1 %2)) state events))]
    (testing "the switch, the channel filter, the port and the mappings: live and saved at once"
      (let [s (after s0
                     {:event/type :input/midi-disable}
                     {:event/type :input/midi-set-channel-filter :channels [0 9]}
                     {:event/type :input/osc-set-port :port 9123}
                     {:event/type :input/osc-load-default-mappings}
                     {:event/type :input/osc-remove-address-mapping :address "/play"})]
        (is (= {:enabled? false :channel-filter #{0 9}} (select-keys (saved s :midi) [:enabled? :channel-filter])))
        (is (= {:enabled? false :channel-filter #{0 9}}
               (select-keys (get-in s [:backend :input :midi]) [:enabled? :channel-filter])))
        (is (= 9123 (:port (saved s :osc)) (get-in s [:backend :input :osc :port])))
        (is (= (dissoc osc/default-mappings "/play")
               (:address-mappings (saved s :osc))
               (get-in s [:backend :input :osc :address-mappings])))))
    (testing "the inputs connected after the operator's Connect, Auto-Connect or Disconnect"
      (let [c (handle s0 {:event/type :input/midi-connect-device :device-name "pa"})
            connected (:state (handle (:state c) (answer c :input/midi-connect :input/midi-connected :connected-devices #{"Pad"})))
            d (handle connected {:event/type :input/midi-disconnect-all})
            s (:state (handle (:state d) (answer d :input/midi-disconnect :input/midi-disconnected :connected-devices #{})))
            a (handle s {:event/type :input/midi-auto-connect})
            missing (:state (handle (:state a) (answer a :input/midi-connect :input/midi-connected
                                                       :connected-devices #{} :error "No MIDI input to connect to")))]
        (is (= #{"Pad"} (:devices (saved connected :midi))) "the input's own name, not what was typed")
        (is (= #{} (:devices (saved s :midi))))
        (is (= #{} (:devices (saved missing :midi))) "nothing connected: nothing saved")))
    (testing "an input waiting to come back stays saved, until it is disconnected"
      (let [waiting (update-in s0 [:backend :input :midi] assoc :connected-devices #{"Pad"} :pulled-devices #{"APC40"})
            c (handle waiting {:event/type :input/midi-connect-device :device-name "Keys"})
            keys-too (:state (handle (:state c) (answer c :input/midi-connect :input/midi-connected
                                                        :connected-devices #{"Pad" "Keys"} :pulled-devices #{"APC40"})))
            d (handle keys-too {:event/type :input/midi-disconnect-device :device-name "APC40"})
            s (:state (handle (:state d) (answer d :input/midi-disconnect :input/midi-disconnected
                                                 :connected-devices #{"Pad" "Keys"} :pulled-devices #{})))]
        (is (= #{"Pad" "Keys" "APC40"} (:devices (saved keys-too :midi))))
        (is (= #{"Pad" "Keys"} (:devices (saved s :midi))))
        (is (= #{} (get-in s [:backend :input :midi :pulled-devices])))))
    (testing "a saved input that was absent at the start stays saved, whatever else connects or goes"
      (let [start (-> s0
                      (assoc-in [:config :midi :devices] #{"Pad" "Keys"})
                      (assoc-in [:backend :input :midi :connected-devices] #{"Keys"}))
            c (handle start {:event/type :input/midi-connect-device :device-name "APC40"})
            more (:state (handle (:state c) (answer c :input/midi-connect :input/midi-connected :connected-devices #{"Keys" "APC40"})))
            d (handle more {:event/type :input/midi-disconnect-device :device-name "Keys"})
            fewer (:state (handle (:state d) (answer d :input/midi-disconnect :input/midi-disconnected :connected-devices #{"APC40"})))
            all (handle fewer {:event/type :input/midi-disconnect-all})
            none (:state (handle (:state all) (answer all :input/midi-disconnect :input/midi-disconnected :connected-devices #{})))]
        (is (= #{"Pad" "Keys" "APC40"} (:devices (saved more :midi))))
        (is (= #{"Pad" "APC40"} (:devices (saved fewer :midi))))
        (is (= #{} (:devices (saved none :midi))) "Disconnect All forgets it too")))
    (testing "a saved list that isn't one is replaced by what connected"
      (let [c (handle (assoc-in s0 [:config :midi :devices] 5) {:event/type :input/midi-connect-device :device-name "Pad"})
            s (:state (handle (:state c) (answer c :input/midi-connect :input/midi-connected :connected-devices #{"Pad"})))]
        (is (= #{"Pad"} (:devices (saved s :midi))))))
    (testing "Start Server saves on when it listens, off when it couldn't; Stop Server saves off"
      (let [start (handle s0 {:event/type :input/osc-start-server})
            on (:state (handle (:state start) (answer start :input/osc-start :input/osc-started :server-running? true :port 9000)))
            busy (:state (handle (:state start) (answer start :input/osc-start :input/osc-started :server-running? false :port 9000)))
            off (:state (handle on {:event/type :input/osc-stop-server}))]
        (is (true? (:enabled? (saved on :osc))))
        (is (false? (:enabled? (saved busy :osc))))
        (is (false? (:enabled? (saved off :osc))))))))

(deftest a-result-after-new-or-open-still-saves-the-machine-setting-test
  (let [s0 (persistent/begin-document (domains/build-initial-state))
        later (fn [effects effect-key type & status]
                (let [moved (persistent/begin-document (:state effects))]
                  (:state (handle moved (apply answer effects effect-key type status)))))]
    (testing "Connect"
      (let [c (handle s0 {:event/type :input/midi-connect-device :device-name "Pad"})
            after (later c :input/midi-connect :input/midi-connected :connected-devices #{"Pad"})]
        (is (= #{"Pad"} (get-in after [:backend :input :midi :connected-devices])))
        (is (= #{"Pad"} (get-in after [:config :midi :devices])) "the computer's setting, whatever show is open")))
    (testing "Start Server"
      (let [start (handle s0 {:event/type :input/osc-start-server})
            after (later start :input/osc-start :input/osc-started :server-running? true :port 9000)]
        (is (true? (get-in after [:config :osc :enabled?])))))))

(defn- with-saved
  [state midi osc]
  (-> state
      (update-in [:config :midi] merge midi)
      (update-in [:config :osc] merge osc)))

(deftest sync-applies-the-saved-setup-test
  (let [s (with-saved (domains/build-initial-state)
            {:enabled? false :channel-filter #{1} :devices #{"Pad" "APC40"}}
            {:enabled? true :port 9123 :address-mappings {"/fader1" {:type :control-change :control 1}}})
        {:keys [state] :as effects} (handle s {:event/type :input/sync})]
    (is (= {:enabled? false :channel-filter #{1}}
           (select-keys (get-in state [:backend :input :midi]) [:enabled? :channel-filter])))
    (is (= {:port 9123 :address-mappings {"/fader1" {:type :control-change :control 1}}}
           (select-keys (get-in state [:backend :input :osc]) [:port :address-mappings])))
    (is (= {:request-id (get-in state [:backend :input :midi :requests :connections])
            :device-names ["APC40" "Pad"]}
           (:input/midi-connect effects))
        "the saved inputs not connected yet")
    (is (= {:request-id (get-in state [:backend :input :osc :requests :server]) :port 9123}
           (:input/osc-start effects)))
    (is (= {:event/type :trigger/retire :source :midi} (:dispatch effects)) "MIDI went off")
    (testing "its results save nothing: an input missing at start-up stays saved"
      (let [after (:state (handle state (answer effects :input/midi-connect :input/midi-connected
                                                :connected-devices #{"Pad"} :error "MIDI input APC40 not found")))]
        (is (= #{"Pad"} (get-in after [:backend :input :midi :connected-devices])))
        (is (= #{"Pad" "APC40"} (get-in after [:config :midi :devices])))
        (is (= "MIDI input APC40 not found" (get-in after [:ui :notice :text])))))))

(deftest sync-never-tears-down-what-runs-test
  (testing "saved settings with no inputs and OSC off, while a controller and the server run"
    (let [{:keys [state] :as effects} (handle (with-saved (in-use) {:devices #{}} {:enabled? false}) {:event/type :input/sync})]
      (is (= #{"APC40"} (get-in state [:backend :input :midi :connected-devices])) "the input stays connected")
      (is (= {:enabled? true :server-running? true :listening-port 9000}
             (select-keys (get-in state [:backend :input :osc]) [:enabled? :server-running? :listening-port]))
          "the server keeps listening")
      (is (empty? (dissoc effects :state)) "nothing is disconnected, stopped or retired")))
  (testing "saved settings naming another input: that one connects, and the one in use stays"
    (let [{:keys [state] :as effects} (handle (with-saved (in-use) {:devices #{"Pad"}} {}) {:event/type :input/sync})]
      (is (= {:request-id (get-in state [:backend :input :midi :requests :connections]) :device-names ["Pad"]}
             (:input/midi-connect effects)))
      (is (nil? (:input/midi-disconnect effects)))
      (is (nil? (:dispatch effects))))))

(deftest sync-leaves-out-a-saved-value-settings-couldnt-make-test
  (doseq [[midi osc] [[{:enabled? "yes" :devices 5 :channel-filter #{99}} {:enabled? 1 :port ##NaN :address-mappings []}]
                      [{:enabled? nil :devices ["Pad" 7] :channel-filter "1"} {:enabled? "true" :port 70000 :address-mappings "x"}]
                      [{:channel-filter [##Inf]} {:port "9000"}]]]
    (let [before (in-use)
          {:keys [state] :as effects} (handle (with-saved before midi osc) {:event/type :input/sync})]
      (is (= (setup before) (setup state)) (pr-str midi osc))
      (is (empty? (dissoc effects :state)) (pr-str midi osc))))
  (testing "a mapping that isn't one is dropped, the others kept"
    (let [{:keys [state]} (handle (with-saved (domains/build-initial-state) {}
                                    {:address-mappings {"/fader1" {:type :control-change :control 1}
                                                        "/bad" {:type :explode} 7 {:type :note :note 1} "/x" 5
                                                        "/nan" {:type :control-change :control ##NaN}
                                                        "/y" {:type :control-change :control 1 :second-control 200}
                                                        "/n" {:type :note :note "1"} "/t" {:type :trigger}
                                                        "/odd" '(1 2 3) "/even" '(:type :note :note 1)}})
                                  {:event/type :input/sync})]
      (is (= {"/fader1" {:type :control-change :control 1}} (get-in state [:backend :input :osc :address-mappings]))))))

(deftest settings-come-back-at-the-next-start-test
  (test-files/with-temp-dir "controller-setup-test"
    (fn [^File dir]
      (let [settings (str (io/file dir "settings.edn"))
            recent (str (io/file dir "recent.edn"))
            show (str (io/file dir "gig.zip"))
            initial (domains/build-initial-state)]
        (settings-file/write! settings {:djlink {:enabled? true}})
        (is (persistent/write-project! show (todays-show)))
        (recent-file/write! recent [show])
        (let [{loaded :state notice :notice} (app/load-settings (persistent/default-show-state initial) settings)
              {:keys [state reopened?]} (app/startup-show loaded recent)]
          (is (nil? notice))
          (is (true? reopened?) "the last show reopened")
          (is (= settings (get-in state [:settings-file :path])))
          (is (= {:enabled? true :latency-ms 0} (get-in state [:config :djlink])) "merged over its default")
          (doseq [k [:midi :osc :timecode :window]]
            (is (= (get-in initial [:config k]) (get-in state [:config k])) (str k " at its default, not the show's")))
          (is (false? (get-in state [:project :dirty?])))
          (is (contains? (djlink-handlers/handle {:event/type :djlink/sync :state state}) :djlink/start)
              "and :djlink/sync joins the network"))
        (testing "an unreadable file: the defaults, and a notice"
          (spit settings "[1 2]")
          (let [{:keys [state notice]} (app/load-settings initial settings)]
            (is (= settings-file/unreadable-text notice))
            (is (= (machine initial) (machine state)))))))))

(deftest exit-writes-the-window-size-test
  (let [resized #(hash-map :event/type :ui/window-resized :dimension %1 :fx/event %2)
        s (-> (domains/build-initial-state)
              (assoc-in [:settings-file :path] "/a/settings.edn")
              (history/mark-clean))
        s (-> s (pipe (resized :width 1300.0)) :state (pipe (resized :height 850.0)) :state)
        exit (pipe s {:event/type :file/exit})]
    (is (= {:width 1300.0 :height 850.0} (get-in s [:ui :window-size])))
    (is (= {:width domains/default-window-width :height domains/default-window-height}
           (select-keys (get-in s [:config :window]) [:width :height]))
        "the stage keeps the size it was given: nothing sets it back while it is dragged")
    (is (false? (get-in s [:project :dirty?])) "a resize isn't an unsaved change")
    (is (= {:path "/a/settings.edn"
            :doc (update (persistent/machine-settings s) :window assoc :width 1300.0 :height 850.0)}
           (:settings/write exit))
        "the size the window has now")
    (is (= [:settings/write :system/exit] (filterv #{:settings/write :system/exit} (keys exit)))
        "written before the app goes")
    (is (= {:system/exit true} (pipe (assoc-in s [:settings-file :path] nil) {:event/type :file/exit}))
        "no settings file: nothing written")
    (is (not (contains? (get-in (persistent/project-files s) ["project-metadata.edn" :config]) :window))
        "Save writes no window")))

(deftest the-start-opens-the-window-at-the-saved-size-test
  (test-files/with-temp-dir "controller-setup-test"
    (fn [^File dir]
      (let [settings (str (io/file dir "settings.edn"))
            base (domains/build-initial-state)
            size #(select-keys (get-in % [:config :window]) [:width :height])
            started (fn [window]
                      (settings-file/write! settings {:window window})
                      (size (:state (app/load-settings base settings))))]
        (is (= {:width 1440.0 :height 900.0} (started {:width 1440.0 :height 900})))
        (is (= {:width 1440.0 :height domains/default-window-height} (started {:width 1440.0 :height ##NaN})))
        (is (= {:width 400.0 :height 300.0} (started {:width 1 :height 20.5}))
            "a size too small to use opens at the smallest")
        (doseq [bad [{:width -5 :height 0} {:width "1200" :height ##Inf} nil 7]]
          (is (= (size base) (started bad)) (pr-str bad)))
        (testing "a show's window is never used"
          (let [opened (persistent/apply-loaded-project (:state (app/load-settings base settings)) (todays-show) "/x.zip")]
            (is (= (size base) (size opened)))))))))
