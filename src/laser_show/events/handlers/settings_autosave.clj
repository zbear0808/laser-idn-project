(ns laser-show.events.handlers.settings-autosave
  "Middleware: when an event changed this machine's settings
   (persistent/machine-settings) and a settings file is set, adds
   :settings/write {:path :doc} for settings.edn; a show edit never writes,
   and neither does a resize (the window's size is written at Exit). And
   :settings/write-failed, the notice when a write fails."
  (:require [laser-show.common.timing :as timing]
            [laser-show.events.helpers :as h]
            [laser-show.status.problems :as problems]
            [laser-show.state.persistent :as persistent]))

(defn write-request
  "state's :settings/write, or nil when no settings file is set."
  [state]
  (when-let [path (get-in state [:settings-file :path])]
    {:path path :doc (persistent/settings-document state)}))

(defn- settings-changed?
  [old new]
  (and (not (identical? (:config old) (:config new)))
       (not= (persistent/machine-settings old) (persistent/machine-settings new))))

(defn wrap-settings-autosave
  "Middleware that adds :settings/write when the event changed this
   machine's settings and a settings file is set."
  [handler]
  (fn [{:keys [state] :as event}]
    (let [effects (handler event)
          new-state (:state effects)]
      (if-let [request (and new-state (settings-changed? state new-state) (write-request new-state))]
        (assoc effects :settings/write request)
        effects))))

(defn- handle-write-failed
  [{:keys [state path error] :as event}]
  (-> (assoc-in state [:settings-file :error] error)
      (h/report-problem (problems/settings-unsaved (str "Couldn't save this computer's settings to " path ": " error))
                        (timing/current-time-ms event))))

(defn handle
  "Settings file events: :settings/write-failed."
  [{:keys [event/type] :as event}]
  (case type
    :settings/write-failed (handle-write-failed event)
    {}))
