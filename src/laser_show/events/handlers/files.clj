(ns laser-show.events.handlers.files
  "Event handlers for project state management.
   
   Handles:
   - Save timestamps
   - The project's file path, after a save"
  (:require [laser-show.events.helpers :as h]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]))


(defn- handle-project-mark-clean
  "Mark project as saved: the current document becomes the saved baseline.
   With :file-path, the file a save has just written and checked (the
   :project/save effect dispatches this only then), which becomes the
   project's file (persistent/mark-saved) and goes first in recent.edn
   (h/remember-recent). Then :then, when given: the event
   that waited for the save (the unsaved-changes dialog's New, Open or
   Exit)."
  [{:keys [state file-path then] :as event}]
  (let [now (h/current-time-ms event)]
    (cond-> {:state (if file-path
                      (persistent/mark-saved state file-path now)
                      (-> state
                          history/mark-clean
                          (assoc-in [:project :last-saved] now)))}
      ;; Before :dispatch, which runs inline: Exit's then would end the
      ;; app first, and a parked Open's own remember would come before
      ;; this one, putting the saved show first
      file-path (h/remember-recent state file-path)
      then (assoc :dispatch then))))


;; Public API


(defn handle
  "Dispatch project events to their handlers.
   
   Accepts events with :event/type in the :project/* namespace."
  [{:keys [event/type] :as event}]
  (case type
    :project/mark-clean (handle-project-mark-clean event)
    
    ;; Unknown event in this domain
    {}))
