(ns laser-show.state.controller-setup-test
  "The controller setup kept with the show (F-2, decision 19): MIDI's and
   OSC's settings in [:config :midi] and [:config :osc], the window's size
   in [:config :window]. A show with a MIDI or OSC part of its own opens
   with it, and one without keeps that part of the setup in use; a show's
   setup and window size come back as saved at the next start."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.app :as app]
            [laser-show.events.core :as events]
            [laser-show.events.helpers :as h]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.input.osc :as osc]
            [laser-show.state.domains :as domains]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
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
      (assoc-in [:config :osc] {:enabled? true :port 9000 :address-mappings osc/default-mappings})))

(def ^:private setup-keys
  {:midi [:enabled? :channel-filter :connected-devices]
   :osc [:enabled? :server-running? :listening-port :port :address-mappings]})

(defn- setup
  [state]
  {:midi (select-keys (get-in state [:backend :input :midi]) (:midi setup-keys))
   :osc (select-keys (get-in state [:backend :input :osc]) (:osc setup-keys))})

(defn- synced
  [state]
  (let [effects (input-handlers/handle {:event/type :input/sync :state state})]
    [(or (:state effects) state) (dissoc effects :state)]))

(defn- show-with-setup
  [setup]
  (update-in (persistent/project-files (domains/build-initial-state)) ["project-metadata.edn" :config]
             #(merge (dissoc % :midi :osc) setup)))

(deftest a-show-with-a-setup-part-at-all-has-its-own-test
  (let [before (in-use)
        initial (domains/build-initial-state)]
    (testing "an empty MIDI part replaces MIDI's setup in use; no OSC part keeps OSC's"
      (let [opened (persistent/apply-loaded-project before (show-with-setup {:midi {}}) "/shows/midi.zip")]
        (is (= (get-in initial [:config :midi]) (get-in opened [:config :midi])))
        (is (= (get-in before [:config :osc]) (get-in opened [:config :osc])))))
    (testing "an OSC part that names no mappings replaces OSC's"
      (let [opened (persistent/apply-loaded-project before (show-with-setup {:osc {:enabled? false :port 8000}}) "/shows/osc.zip")]
        (is (= {:enabled? false :port 8000 :address-mappings {}} (get-in opened [:config :osc])))
        (is (= (get-in before [:config :midi]) (get-in opened [:config :midi])))))
    (testing "neither part: the setup in use, and nothing to sync"
      (let [opened (persistent/apply-loaded-project before (show-with-setup {}) "/shows/none.zip")]
        (doseq [k [:midi :osc]]
          (is (= (get-in before [:config k]) (get-in opened [:config k])) (str k)))
        (is (empty? (second (synced opened))))))
    (testing "File ▸ New: the setup in use"
      (let [fresh (persistent/default-show-state before)]
        (doseq [k [:midi :osc]]
          (is (= (get-in before [:config k]) (get-in fresh [:config k])) (str k)))))))

(def ^:private saved-setup
  {:midi {:enabled? false :devices #{"APC40" "Launchpad"} :channel-filter #{0 9}}
   :osc {:enabled? true :port 9123 :address-mappings (select-keys osc/default-mappings ["/fader1" "/grid/1/1"])}
   :window {:width 1440.0 :height 900.0}})

(deftest the-setup-and-window-come-back-at-the-next-start-test
  (test-files/with-temp-dir "controller-setup-test"
    (fn [^File dir]
      (let [recent (str (io/file dir "recent.edn"))
            show (str (io/file dir "gig.zip"))
            saved (reduce-kv #(update-in %1 [:config %2] merge %3) (domains/build-initial-state) saved-setup)]
        (is (:saved? (persistent/write-project! show (persistent/project-files saved))))
        (recent-file/write! recent [show])
        (let [{:keys [state reopened?]} (app/startup-show (persistent/default-show-state (domains/build-initial-state)) recent)]
          (is (true? reopened?))
          (doseq [[k v] saved-setup]
            (testing k
              (is (= v (select-keys (get-in state [:config k]) (keys v))))))
          (is (false? (get-in state [:project :dirty?]))))))))

(defn- handle
  [state event]
  (input-handlers/handle (assoc event :state state)))

(defn- answer
  [effects effect-key type & {:as status}]
  (merge {:event/type type :request-id (get-in effects [effect-key :request-id])}
         (select-keys (get effects effect-key) [:save?])
         status))

(deftest settings-changes-are-saved-with-the-show-test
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
            s (:state (handle (:state c) (answer c :input/midi-connect :input/midi-connected :connected-devices #{"Pad"})))
            d (handle s {:event/type :input/midi-disconnect-all})
            s (:state (handle (:state d) (answer d :input/midi-disconnect :input/midi-disconnected :connected-devices #{})))
            a (handle s {:event/type :input/midi-auto-connect})
            missing (:state (handle (:state a) (answer a :input/midi-connect :input/midi-connected
                                                       :connected-devices #{} :error "No MIDI input to connect to")))]
        (is (= #{"Pad"} (:devices (saved (:state (handle (:state c) (answer c :input/midi-connect :input/midi-connected
                                                                             :connected-devices #{"Pad"})))
                                         :midi)))
            "the input's own name, not what was typed")
        (is (= #{} (:devices (saved s :midi))))
        (is (= #{} (:devices (saved missing :midi))) "nothing connected: nothing saved")))
    (testing "Start Server saves on when it listens, off when it couldn't; Stop Server saves off"
      (let [start (handle s0 {:event/type :input/osc-start-server})
            on (:state (handle (:state start) (answer start :input/osc-start :input/osc-started :server-running? true :port 9000)))
            busy (:state (handle (:state start) (answer start :input/osc-start :input/osc-started :server-running? false :port 9000)))
            off (:state (handle on {:event/type :input/osc-stop-server}))]
        (is (true? (:enabled? (saved on :osc))))
        (is (false? (:enabled? (saved busy :osc))))
        (is (false? (:enabled? (saved off :osc))))))))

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
  (testing "a show that saved no inputs and OSC off, opened while a controller and the server run"
    (let [before (in-use)
          theirs (with-saved (domains/build-initial-state) {:devices #{}} {:enabled? false})
          opened (persistent/apply-loaded-project before (persistent/project-files theirs) "/shows/laptop.zip")
          [after requests] (synced opened)]
      (is (= #{} (get-in opened [:config :midi :devices])) "it has a setup of its own")
      (is (= #{"APC40"} (get-in after [:backend :input :midi :connected-devices])) "the input stays connected")
      (is (= {:enabled? true :server-running? true :listening-port 9000}
             (select-keys (get-in after [:backend :input :osc]) [:enabled? :server-running? :listening-port]))
          "the server keeps listening")
      (is (empty? requests) "nothing is disconnected, stopped or retired")))
  (testing "a show naming another input: that one connects, and the one in use stays"
    (let [{:keys [state] :as effects} (handle (with-saved (in-use) {:devices #{"Pad"}} {}) {:event/type :input/sync})]
      (is (= {:request-id (get-in state [:backend :input :midi :requests :connections]) :device-names ["Pad"]}
             (:input/midi-connect effects)))
      (is (nil? (:input/midi-disconnect effects)))
      (is (nil? (:dispatch effects))))))

(deftest open-never-turns-midi-off-test
  (let [s (with-saved (in-use) {:enabled? false} {})
        effects (input-handlers/handle {:event/type :input/sync :opened? true :state s})]
    (is (true? (get-in (:state effects) [:backend :input :midi :enabled?]))
        "a show saved with MIDI off, opened mid-set, leaves the controller in use playing")
    (is (nil? (:dispatch effects)) "nothing is retired"))
  (testing "at start-up, the saved switch applies"
    (let [effects (input-handlers/handle {:event/type :input/sync :state (with-saved (in-use) {:enabled? false} {})})]
      (is (false? (get-in (:state effects) [:backend :input :midi :enabled?]))))))

(deftest a-result-after-new-or-open-saves-nothing-into-the-new-show-test
  (let [s0 (persistent/begin-document (domains/build-initial-state))
        later (fn [effects effect-key type & status]
                (let [moved (persistent/begin-document (:state effects))]
                  (:state (handle moved (apply answer effects effect-key type status)))))]
    (testing "Connect"
      (let [c (handle s0 {:event/type :input/midi-connect-device :device-name "Pad"})
            after (later c :input/midi-connect :input/midi-connected :connected-devices #{"Pad"})]
        (is (= (h/document-id s0) (get-in c [:input/midi-connect :document-id])) "stamped for the show it was asked in")
        (is (= #{"Pad"} (get-in after [:backend :input :midi :connected-devices])) "the status still follows")
        (is (= #{} (get-in after [:config :midi :devices])) "the new show saves nothing")))
    (testing "Disconnect"
      (let [d (handle (assoc-in s0 [:config :midi :devices] #{"Pad"}) {:event/type :input/midi-disconnect-all})
            after (later d :input/midi-disconnect :input/midi-disconnected :connected-devices #{})]
        (is (= #{"Pad"} (get-in after [:config :midi :devices])))))
    (testing "Start Server"
      (let [start (handle s0 {:event/type :input/osc-start-server})
            after (later start :input/osc-start :input/osc-started :server-running? true :port 9000)]
        (is (true? (get-in after [:backend :input :osc :server-running?])))
        (is (false? (get-in after [:config :osc :enabled?])))))))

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

(deftest a-show-with-its-own-setup-opens-with-it-test
  (let [theirs (reduce-kv #(update-in %1 [:config %2] merge %3) (domains/build-initial-state) (dissoc saved-setup :window))
        opened (persistent/apply-loaded-project (in-use) (persistent/project-files theirs) "/shows/theirs.zip")
        [after requests] (synced opened)]
    (doseq [k [:midi :osc]]
      (is (= (get-in theirs [:config k]) (get-in opened [:config k])) (str k)))
    (is (false? (get-in opened [:project :dirty?])))
    (is (= {:enabled? false :channel-filter #{0 9}}
           (select-keys (get-in after [:backend :input :midi]) [:enabled? :channel-filter])))
    (is (= ["Launchpad"] (get-in requests [:input/midi-connect :device-names])) "APC40 is connected already")
    (is (= 9123 (get-in requests [:input/osc-start :port])) "it moves to the show's port")))

(deftest new-and-open-keep-the-setup-and-window-in-use-test
  (let [before (-> (in-use) (update-in [:config :window] assoc :width 1440.0 :height 900.0))
        other (-> (domains/build-initial-state) (update-in [:config :window] assoc :width 1000.0 :height 700.0))]
    (doseq [[what state] [["New" (persistent/default-show-state before)]
                          ["an empty show" (persistent/default-show-state before nil)]
                          ["Open" (persistent/apply-loaded-project before (persistent/project-files other) "/shows/other.zip")]]]
      (testing what
        (is (= {:width 1440.0 :height 900.0} (select-keys (get-in state [:config :window]) [:width :height]))
            "the window doesn't jump")
        (is (false? (get-in state [:project :dirty?])))))
    (testing "New: no setup of its own, so the one in use"
      (let [fresh (persistent/default-show-state before)]
        (doseq [k [:midi :osc]]
          (is (= (get-in before [:config k]) (get-in fresh [:config k])) (str k)))
        (is (empty? (second (synced fresh))))))))

(deftest a-show-whose-window-isnt-a-map-still-opens-test
  (doseq [bad ["abc" 5 [1200 800]]]
    (let [before (update-in (in-use) [:config :window] assoc :width 1440.0 :height 900.0)
          opened (persistent/apply-loaded-project before (assoc-in (show-with-setup {}) ["project-metadata.edn" :config :window] bad)
                                                  "/shows/odd.zip")]
      (is (= {:width 1440.0 :height 900.0} (get-in opened [:config :window])) (pr-str bad))
      (is (false? (get-in opened [:project :dirty?])) (pr-str bad)))))

(deftest the-start-opens-the-window-at-a-saved-size-that-is-one-test
  (let [base (domains/build-initial-state)
        files (fn [window] {"project-metadata.edn" {:config {:window window}}})
        size #(select-keys (get-in % [:config :window]) [:width :height])]
    (is (= {:width 1440.0 :height 900.0} (size (persistent/with-saved-window-size base (files {:width 1440.0 :height 900})))))
    (is (= {:width 1440.0 :height domains/default-window-height}
           (size (persistent/with-saved-window-size base (files {:width 1440.0 :height ##NaN})))))
    (is (= {:width 400.0 :height 300.0} (size (persistent/with-saved-window-size base (files {:width 1 :height 20.5}))))
        "a size too small to use opens at the smallest")
    (doseq [bad [{:width -5 :height 0} {:width "1200" :height ##Inf} nil 7]]
      (is (= (size base) (size (persistent/with-saved-window-size base (files bad)))) (pr-str bad)))))

(deftest save-writes-the-window-size-now-test
  (let [clean (history/mark-clean (domains/build-initial-state))
        pipe (fn [state event] (:state (events/handle-event-pipeline (merge {:time 0} event {:state state}))))
        resized #(hash-map :event/type :ui/window-resized :dimension %1 :fx/event %2)
        s (-> clean (pipe (resized :width 1300.0)) (pipe (resized :height 850.0)))
        saved #(select-keys (get-in (persistent/project-files %) ["project-metadata.edn" :config :window]) [:width :height])]
    (is (= {:width 1300.0 :height 850.0} (get-in s [:ui :window-size])))
    (is (= {:width 1300.0 :height 850.0} (saved s)))
    (is (= {:width domains/default-window-width :height domains/default-window-height}
           (select-keys (get-in s [:config :window]) [:width :height]))
        "the stage keeps the size it was given: nothing sets it back while it is dragged")
    (is (false? (get-in s [:project :dirty?])) "a resize isn't an unsaved change")
    (is (= (saved s) (saved (persistent/default-show-state s))) "New keeps it")
    (is (= {:width domains/default-window-width :height domains/default-window-height}
           (select-keys (get-in (persistent/default-show-files s) ["project-metadata.edn" :config :window]) [:width :height]))
        "the default show doesn't ship it")
    (testing "in full screen, or a size that isn't one: nothing"
      (is (nil? (pipe (assoc-in clean [:ui :fullscreen?] true) (resized :width 2560.0))))
      (doseq [bad [##NaN ##Inf -1.0 0.0 "1300" nil]]
        (is (nil? (pipe clean (resized :height bad))) (pr-str bad)))
      (is (nil? (pipe clean (resized :depth 3.0)))))))
