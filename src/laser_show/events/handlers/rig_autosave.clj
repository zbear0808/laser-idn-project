(ns laser-show.events.handlers.rig-autosave
  "Middleware: when the rig changed (rig-file/rig-changed?), a rig file is set
   and isn't read only, adds :rig/write {:path :doc :seq} for the rig writer,
   so every way the rig changes is covered; a show edit never writes. The group
   copy follows each event apart from the I/O. Outside wrap-dirty, beside the
   output sync, so it sees the event's final state."
  (:require [laser-show.state.rig-file :as rig-file]))

(defn writable?
  "Is there a rig file this window may write?"
  [state]
  (boolean (and (get-in state [:rig-file :path])
                (not (get-in state [:rig-file :read-only?])))))

(defn write-request
  "{:state :rig/write}: state's rig document, state with the request counted
   ([:rig-file :requested]). opts :then, an event once written; :now? skips
   the half second's wait."
  ([state] (write-request state nil))
  ([state {:keys [then now?]}]
   (let [n (inc (get-in state [:rig-file :requested]))]
     {:state (assoc-in state [:rig-file :requested] n)
      :rig/write (cond-> {:path (get-in state [:rig-file :path]) :doc (rig-file/rig-document state) :seq n}
                   then (assoc :then then)
                   now? (assoc :now? true))})))

(defn- copy-made-of-changed?
  [old new]
  (boolean
   (or (some #(not (identical? (get-in old %) (get-in new %))) rig-file/rig-paths)
       (not (identical? (:zone-groups old) (:zone-groups new)))
       (not (identical? (get-in old [:rig-file :group-copy]) (get-in new [:rig-file :group-copy]))))))

(defn wrap-rig-autosave
  "Middleware that keeps the group copy of the event's state and adds
   :rig/write when the event changed the rig and the rig file may be
   written."
  [handler]
  (fn [{:keys [state] :as event}]
    (let [effects (handler event)
          new-state (:state effects)]
      (if (and new-state (copy-made-of-changed? state new-state))
        (let [final (rig-file/with-group-copy new-state)
              effects (cond-> effects (not (identical? final new-state)) (assoc :state final))]
          (if (and (writable? final) (rig-file/rig-changed? state final))
            (merge effects (write-request final))
            effects))
        effects))))
