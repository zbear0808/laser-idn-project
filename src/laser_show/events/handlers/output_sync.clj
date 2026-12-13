(ns laser-show.events.handlers.output-sync
  "Middleware: while streaming, when what the engines are built from
   (output-runtime/wanted) differs between the event's state and the new one,
   adds :multi-engine/refresh {:projectors …}, so every edit path (undo, New,
   Open included) is covered. Names and groups are read live."
  (:require [laser-show.backend.output-runtime :as output-runtime]))

(defn- sync-needed?
  [old-state new-state]
  (let [old-projectors (:projectors old-state)
        new-projectors (:projectors new-state)]
    (boolean
     (and (get-in new-state [:backend :streaming :running?])
          (not (identical? old-projectors new-projectors))
          (not= (output-runtime/wanted old-projectors)
                (output-runtime/wanted new-projectors))))))

(defn wrap-output-sync
  "Middleware that adds :multi-engine/refresh when sync-needed?. It sits
   outside wrap-history and wrap-dirty, so it sees each event's final state."
  [handler]
  (fn [{:keys [state] :as event}]
    (let [effects (handler event)
          new-state (:state effects)]
      (if (and new-state (sync-needed? state new-state))
        (assoc effects :multi-engine/refresh {:projectors (:projectors new-state)})
        effects))))
