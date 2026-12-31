(ns laser-show.events.handlers.settings-autosave
  "Middleware: an event that changed this machine's settings (persistent/machine-settings) adds
   :settings/write for settings.edn, in a window that may write it; a show edit never does, nor a
   resize (the window's size is written at Exit). :settings/write-failed is the notice when a write
   fails, :settings/written the first that works after one."
  (:require [laser-show.common.timing :as timing]
            [laser-show.events.helpers :as h]
            [laser-show.status.problems :as problems]
            [laser-show.state.persistent :as persistent]))

(defn write-request
  "state's :settings/write {:path :doc}, :after-failure? true when the last one failed;
   nil when no settings file is set, or another window has the rig ([:rig-file
   :read-only?]) and so the settings."
  [state]
  (let [{:keys [path error]} (:settings-file state)]
    (when (and path (not (get-in state [:rig-file :read-only?])))
      (cond-> {:path path :doc (persistent/settings-document state)}
        error (assoc :after-failure? true)))))

(defn- settings-changed?
  [old new]
  (and (not (identical? (:config old) (:config new)))
       (not= (persistent/machine-settings old) (persistent/machine-settings new))))

(defn wrap-settings-autosave
  "Middleware that adds :settings/write when the event changed this
   machine's settings and this window may write them."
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

(defn- handle-written
  [{:keys [state]}]
  {:state (-> (assoc-in state [:settings-file :error] nil)
              (h/resolve-problem [:settings]))})

(defn handle
  "Settings file events: :settings/write-failed, :settings/written."
  [{:keys [event/type] :as event}]
  (case type
    :settings/write-failed (handle-write-failed event)
    :settings/written (handle-written event)
    {}))
