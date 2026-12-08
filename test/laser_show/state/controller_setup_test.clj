(ns laser-show.state.controller-setup-test
  "The controller setup kept with the show (F-2, decision 19): MIDI's and
   OSC's settings in [:config :midi] and [:config :osc], the window's size
   in [:config :window]. A show saved before F-2 (controller_setup/
   pre-f2-show.edn) opens with its bindings and changes nothing in the setup
   in use; a show's setup and window size come back as saved at the next
   start."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [laser-show.app :as app]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.input.osc :as osc]
            [laser-show.state.domains :as domains]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recent-file :as recent-file]
            [laser-show.test-support.files :as test-files])
  (:import [java.io File]))

(def ^:private pre-f2-show
  (edn/read-string (slurp "test/laser_show/state/controller_setup/pre-f2-show.edn")))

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

(deftest an-old-show-keeps-the-controller-setup-in-use-test
  (let [before (in-use)
        opened (persistent/apply-loaded-project before pre-f2-show "/shows/old.zip")
        [after requests] (synced opened)]
    (is (= (setup before) (setup after))
        "MIDI stays on, filtered and connected; OSC keeps listening on 9000 with its mappings")
    (is (empty? requests) "nothing is connected, disconnected, started or stopped")))

(deftest an-old-show-opens-with-its-bindings-and-clean-test
  (let [opened (persistent/apply-loaded-project (in-use) pre-f2-show "/shows/old.zip")]
    (is (= (get-in pre-f2-show ["project-metadata.edn" :config :input :trigger-map])
           (get-in opened [:config :input :trigger-map])))
    (is (false? (get-in opened [:project :dirty?])))
    (is (empty? (get-in opened [:history :undo-stack])))))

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
        (is (persistent/write-project! show (persistent/project-files saved)))
        (recent-file/write! recent [show])
        (let [{:keys [state reopened?]} (app/startup-show (persistent/default-show-state (domains/build-initial-state)) recent)]
          (is (true? reopened?))
          (doseq [[k v] saved-setup]
            (testing k
              (is (= v (select-keys (get-in state [:config k]) (keys v))))))
          (is (false? (get-in state [:project :dirty?]))))))))
