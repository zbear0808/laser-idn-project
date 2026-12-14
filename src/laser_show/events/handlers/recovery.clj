(ns laser-show.events.handlers.recovery
  "The show's recovery copy as events: wrap-recovery adds :recovery/write
   while the show is dirty and its document changes, and :recovery/clear when
   it turns clean (Save, New, Open, Undo to the saved show), in a window that
   may write its rig file and isn't offering a copy. Outside wrap-dirty, beside
   rig autosave, so it sees the event's final state. handle answers the start
   offer (:recovery/restore, :recovery/decline) and the restore's result.
   plans/2026-12-13-show-recovery/01-contract.md § 3, § 4."
  (:require [clojure.tools.logging :as log]
            [laser-show.common.util :as u]
            [laser-show.events.handlers.menu :as menu]
            [laser-show.events.handlers.rig-autosave :as rig-autosave]
            [laser-show.events.helpers :as h]
            [laser-show.state.history :as history]
            [laser-show.state.persistent :as persistent]
            [laser-show.state.recovery-store :as recovery-store])
  (:import [java.time Instant ZoneId]
           [java.time.format DateTimeFormatter]
           [java.util Locale]))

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

(def ^:private offer-path [:ui :dialogs :recovery-offer])

(defn- close-offer
  [state]
  (assoc-in state (conj offer-path :open?) false))

(defn- with-set-aside
  [effects state now]
  (if-let [rig-path (get-in state [:rig-file :path])]
    (assoc effects :recovery/set-aside {:rig-path rig-path :now now})
    effects))

(defn- handle-restore
  [{:keys [state]}]
  (let [{:keys [open? zip source written-at]} (get-in state offer-path)]
    (if open?
      {:project/load {:file-path zip
                      :on-loaded {:event/type :recovery/loaded :source source :written-at written-at}
                      :on-failed {:event/type :recovery/load-failed}}}
      {})))

(defn- clock-text
  [ms]
  (.format (DateTimeFormatter/ofPattern "HH:mm" Locale/ENGLISH)
           (.atZone (Instant/ofEpochMilli (long ms)) (ZoneId/systemDefault))))

(defn- handle-loaded
  [{:keys [state contents source written-at]}]
  (let [{:keys [opened reason]} (try
                                  {:opened (menu/prepare-open state contents source)}
                                  (catch Exception e
                                    (log/error "The recovery copy can't be opened -" (ex-message e))
                                    {:reason (u/error-text e)}))]
    (if opened
      (let [restored (assoc-in opened [:project :saved-document] (get-in state [:project :saved-document]))
            effects (h/show-notice restored
                                   (str "Restored your unsaved work"
                                        (when (number? written-at) (str " from " (clock-text written-at)))
                                        ". Save to keep it.")
                                   :info)]
        (log/info "Restored the recovery copy of" (or source "an untitled show"))
        (cond-> effects source (h/remember-recent state source)))
      {:dispatch {:event/type :recovery/load-failed :reason reason}})))

(defn- handle-load-failed
  [{:keys [state reason] :as event}]
  (let [now (h/current-time-ms event)]
    (with-set-aside (h/show-notice (close-offer state)
                                   (str "The recovered copy couldn't be opened"
                                        (when (string? reason) (str ": " reason))
                                        ". It was kept in the recovery folder as "
                                        (recovery-store/declined-name now) ".")
                                   :error)
                    state now)))

(defn- handle-decline
  [{:keys [state] :as event}]
  (if (get-in state (conj offer-path :open?))
    (with-set-aside {:state (close-offer state)} state (h/current-time-ms event))
    {}))

(defn handle
  "The start offer's events: :recovery/restore opens the copy (:project/load),
   :recovery/loaded puts it in as Open does, on its source's path and unsaved,
   :recovery/decline and :recovery/load-failed set the copy aside."
  [{:keys [event/type] :as event}]
  (case type
    :recovery/restore (handle-restore event)
    :recovery/loaded (handle-loaded event)
    :recovery/load-failed (handle-load-failed event)
    :recovery/decline (handle-decline event)
    {}))
