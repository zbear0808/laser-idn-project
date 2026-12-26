(ns laser-show.events.handlers.addons
  "Add-on and output driver events, pure, all under [:backend :output]
   (never saved or undone): :addons/loaded, the install chain (:addons/pick-install
   → chooser → :addons/install effect → installed or failed) and
   :addons/open-folder."
  (:require [clojure.string :as str]
            [laser-show.common.notice :as notice]
            [laser-show.common.timing :as timing]
            [laser-show.events.helpers :as h]
            [laser-show.status.problems :as problems]
            [laser-show.output.driver :as driver])
  (:import [java.io File]))

(defn- file-name [path]
  (.getName (File. (str path))))

(defn- handle-loaded
  [{:keys [addons drivers exporters dir state] :as event}]
  {:state (reduce (fn [s {:keys [source error] :as addon}]
                    (h/keep-problem s
                                    (problems/addon-refused source (str "Add-on " (driver/addon-title addon (file-name source)) " didn't load: " error))
                                    (timing/current-time-ms event)))
                  (update-in state [:backend :output] assoc
                             :addons (vec addons)
                             :drivers drivers
                             :exporters exporters
                             :dir dir
                             :pending-installs [])
                  (filter #(= :failed (:state %)) addons))})

(defn- handle-pick-install
  [_]
  {:fx/show-file-chooser {:title "Install add-on"
                          :mode :open
                          :initial-directory (System/getProperty "user.home")
                          :extension-filters [{:description "Laser Show add-ons (*.jar)"
                                               :extensions ["*.jar"]}]
                          :on-result {:event/type :addons/install-picked}}})

(defn- handle-install-picked
  [{:keys [file-path state]}]
  (if (str/blank? file-path)
    {}
    {:addons/install {:file-path file-path
                      :dir (get-in state [:backend :output :dir])}}))

(defn- handle-installed
  [{:keys [file replaced? descriptor state]}]
  (let [entry (assoc (select-keys descriptor [:id :name :version]) :file file :replaced? (boolean replaced?))
        text (str (if replaced? "Replaced " "Installed ") (driver/addon-title descriptor nil)
                  ". Restart Laser Show to load it.")]
    (notice/show-notice (update-in state [:backend :output :pending-installs]
                              (fn [pending] (conj (filterv #(not= file (:file %)) pending) entry)))
                   text :info)))

(defn- handle-install-failed
  [{:keys [file-path error state] :as event}]
  (h/report-problem state
                    (problems/install-failed file-path (str "Could not install " (file-name file-path) ": " error))
                    (timing/current-time-ms event)))

(defn- handle-open-folder
  [{:keys [state]}]
  {:system/open-folder {:path (get-in state [:backend :output :dir])
                        :on-failed {:event/type :addons/open-folder-failed}}})

(defn- handle-open-folder-failed
  [{:keys [path state]}]
  (notice/show-notice state (str "Couldn't open the add-ons folder. It is at " path) :info))

(defn handle
  "Dispatch :addons/* events to their handlers."
  [{:keys [event/type] :as event}]
  (case type
    :addons/loaded (handle-loaded event)
    :addons/pick-install (handle-pick-install event)
    :addons/install-picked (handle-install-picked event)
    :addons/installed (handle-installed event)
    :addons/install-failed (handle-install-failed event)
    :addons/open-folder (handle-open-folder event)
    :addons/open-folder-failed (handle-open-folder-failed event)
    {}))
