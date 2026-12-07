(ns laser-show.events.handlers.files
  "Event handlers for project state management.
   
   Handles:
   - Save timestamps
   - The project's file path, after a save"
  (:require [laser-show.events.helpers :as h]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]))

(defn- handle-project-mark-clean
  [{:keys [state file-path then] :as event}]
  (let [now (h/current-time-ms event)]
    (cond-> {:state (if file-path
                      (persistent/mark-saved state file-path now)
                      (-> state
                          history/mark-clean
                          (assoc-in [:project :last-saved] now)))}
      file-path (h/remember-recent state file-path)
      then (assoc :dispatch then))))

(defn handle
  "Dispatch project events to their handlers.
   
   Accepts events with :event/type in the :project/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :project/mark-clean (handle-project-mark-clean event)
    
    {}))
