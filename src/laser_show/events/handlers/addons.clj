(ns laser-show.events.handlers.addons
  "Add-on and output driver events (plans/2026-11-19-output-drivers/00@639000ae §6).
   Pure. Everything they write is under [:backend :output]: never saved and
   never undone ([:backend] isn't a document root).

   - :addons/loaded: what startup loaded, the drivers and add-ons as data
   - :addons/pick-install → the file chooser → :addons/install-picked →
     the :addons/install effect → :addons/installed or
     :addons/install-failed: Settings → Add-ons → Install add-on…
   - :addons/open-folder → the :system/open-folder effect, and
     :addons/open-folder-failed when the OS can't open it"
  (:require [clojure.string :as str]
            [laser-show.events.helpers :as h])
  (:import [java.io File]))

(defn- handle-loaded
  [{:keys [addons drivers dir state]}]
  {:state (update-in state [:backend :output] assoc
                     :addons (vec addons)
                     :drivers (or drivers {})
                     :dir dir
                     :pending-installs [])})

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

(defn- addon-title
  [{:keys [id name version]}]
  (str/join " " (remove str/blank? [(or name (some-> id str)) version])))

(defn- handle-installed
  [{:keys [file replaced? descriptor state]}]
  (let [entry (assoc (select-keys descriptor [:id :name :version]) :file file :replaced? (boolean replaced?))
        text (str (if replaced? "Replaced " "Installed ") (addon-title descriptor)
                  ". Restart Laser Show to load it.")]
    (h/show-notice (update-in state [:backend :output :pending-installs]
                              (fn [pending] (conj (filterv #(not= file (:file %)) pending) entry)))
                   text :info)))

(defn- handle-install-failed
  [{:keys [file-path error state]}]
  (h/show-notice state (str "Could not install " (.getName (File. (str file-path))) ": " error) :error))

(defn- handle-open-folder
  [{:keys [state]}]
  {:system/open-folder {:path (get-in state [:backend :output :dir])
                        :on-failed {:event/type :addons/open-folder-failed}}})

(defn- handle-open-folder-failed
  [{:keys [path state]}]
  (h/show-notice state (str "Couldn't open the add-ons folder. It is at " path) :info))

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
