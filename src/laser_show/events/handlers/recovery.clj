(ns laser-show.events.handlers.recovery
  "The show's recovery copy as events: wrap-recovery adds :recovery/write
   while the show is dirty and its document changes, and :recovery/clear when
   it turns clean (Save, New, Open, Undo to the saved show), in a window that
   may write its rig file and isn't offering a copy. Outside wrap-dirty, beside
   rig autosave, so it sees the event's final state. handle answers the start
   offer (:recovery/restore, :recovery/decline) and the restore's result.
   plans/2026-12-13-show-recovery/01-contract.md § 3, § 4."
  (:require [laser-show.events.handlers.rig-autosave :as rig-autosave]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]))

(defn- offer-open?
  [state]
  (true? (get-in state [:ui :dialogs :recovery-offer :open?])))

(defn- dirty?
  [state]
  (true? (get-in state [:project :dirty?])))

(defn recovery-effects
  "What wrap-recovery adds for an event from old to new: {:recovery/write
   {:rig-path :files :source}}, {:recovery/clear {:rig-path}} or nil."
  [old new]
  (when (and (rig-autosave/writable? new) (not (offer-open? new)))
    (let [rig-path (get-in new [:rig-file :path])]
      (cond
        (and (dirty? new) (or (not (dirty? old)) (not (history/document-roots-identical? old new))))
        {:recovery/write {:rig-path rig-path
                          :files (persistent/project-files new)
                          :source (get-in new [:project :current-file])}}

        (and (dirty? old) (not (dirty? new)))
        {:recovery/clear {:rig-path rig-path}}))))

(defn wrap-recovery
  "Middleware that adds recovery-effects to the event's effects."
  [handler]
  (fn [{:keys [state] :as event}]
    (let [effects (handler event)
          new-state (:state effects)]
      (if-let [extra (when (and state new-state) (recovery-effects state new-state))]
        (merge effects extra)
        effects))))
