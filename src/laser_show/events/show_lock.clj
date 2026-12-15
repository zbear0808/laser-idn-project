(ns laser-show.events.show-lock
  "The show lock, Perform's session switch ([:ui :show-lock?]): while on,
   events that would move or remove what the show is built from (cells, vibes,
   projectors, groups, targets, patterns, undo, the file) are refused with a
   notice; what a performer plays never is. A safety zone edit goes through
   unless it makes a zone larger (Q-Z1-5 A). Inside it only timing/wrap-blackout."
  (:require [laser-show.animation.safety :as safety]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.helpers :as h]
            [laser-show.common.notice :as notice]
            [laser-show.events.safety-guard :as guard]
            [laser-show.routing.zone-patterns :as zone-patterns]))

(def blocked-events
  "The events the show lock refuses, each a routed event
   (show-lock-test/blocked-events-name-real-events-test)."
  #{:grid/move-cell :grid/clear-cell :grid/paste-cell :grid/cue-file-read
    :grid/drop-file :grid/ilda-dropped
    :effects/move-cell :effects/clear-cell :effects/paste-cell
    :edit/clear-cell :edit/paste
    :edit/undo :edit/redo
    :file/new-project :file/open :file/open-recent :file/open-example :file/example-loaded :file/open-result :file/project-loaded :file/save :file/save-as
    :vibe/add :vibe/duplicate :vibe/remove :vibe/move :vibe/rename :vibe/set-color :vibe/set-energy
    :vibe/toggle-cell :vibe/toggle-fx :vibe/set-option :vibe/make-from-rows :vibe/clear-control
    :vibe/add-reaction :vibe/add-master :vibe/add-morph
    :recording/clear-control
    :projectors/add-manual :projectors/submit-manual-form :projectors/update-settings
    :projectors/update-driver-config
    :projectors/toggle-zone-group :projectors/vp-toggle-zone-group
    :projectors/enable-all-by-ip :projectors/enable-device :projectors/request-remove :projectors/remove
    :zone-groups/request-remove :zone-groups/remove
    :rig/move-projector :rig/nudge-projector :rig/set-middle :rig/set-split-width
    :projectors/set-enabled :projectors/set-exclude-from-all :projectors/set-tag
    :rig/set-up-from-show :rig/import-new-lasers :rig/request-use-show-setup :rig/use-show-setup
    :rig/adopt-group :rig/repin :rig/request-forget :rig/forget-projector
    :grid/set-column-target :zone-groups/set-default-target
    :cue-chain/set-target :cue-chain/set-item-target :timeline/set-track-target :timeline/set-clip-target
    :timeline/set-cue-target
    :shows/set-sync :shows/request-delete :shows/delete
    :zone-patterns/set-cue-pattern :zone-patterns/new-cell
    :zone-patterns/add-cue-reroute :zone-patterns/remove-cue-reroute
    :pattern-pads/set-pad-bar :pattern-pads/clear-control
    :step-grid/toggle :step-grid/paint-start :step-grid/paint :step-grid/set-length
    :step-grid/add-row :step-grid/remove-row :step-grid/set-row :step-grid/move-row
    :step-grid/fill-row :step-grid/clear-row :step-grid/clear :step-grid/clear-step
    :step-grid/fill-step :step-grid/rotate :step-grid/start-from :step-grid/paste
    :step-grid/set-setting :target-steps/add :target-steps/remove
    :rekordbox-import/apply})

(def ^:private chain-edit-namespaces
  #{"chain" "modulator" "keyframe"})

(def ^:private instance-addressed
  #{:modulator/toggle :modulator/update-param :modulator/set-type :modulator/update-static-value
    :chain/update-color-param :keyframe/update-color-param})

(defn- pattern-edit?
  [{:keys [event/type domain entity-key effect-path state] :as event}]
  (boolean
   (and (keyword? type)
        (contains? chain-edit-namespaces (namespace type))
        (case domain
          :cue-zone-patterns true
          :effect-chains (let [path (if (contains? instance-addressed type)
                                      (chain-helpers/resolve-effect-instance-path state event)
                                      effect-path)]
                           (and (sequential? path)
                                (contains? zone-patterns/zone-stage-ids
                                           (:effect-id (get-in state (into [:chains :effect-chains entity-key :items] path))))))
          false))))

(def ^:private pattern-edit-refused "Zone pattern edit refused")

(defn- commit-edit-refused?
  [{:keys [event/type column]}]
  (and (= :shows/commit-edit type) (contains? #{:bpm :tc-start} column)))

(def ^:private show-timing-refused "Show tempo or TC start edit refused")

(def safety-edits
  "The safety zone edits (zones Z1): the lock refuses one only when it would
   make a zone larger, by the change it proposes (reviewed-widening) or, for an
   added blocked area, a dry run (widens-a-zone?)."
  #{:projectors/set-safety-coordinate :projectors/reset-safety :projectors/drag-safety
    :projectors/add-blocked-area :projectors/remove-blocked-area :projectors/copy-safety})

(def ^:private reviewed-edits
  #{:projectors/set-safety-coordinate :projectors/reset-safety :projectors/drag-safety
    :projectors/remove-blocked-area :projectors/copy-safety})

(def ^:private larger-zone-refused "Larger safety zone refused")

(defn refused-text
  "What the Perform tab says under the switch when the lock refused an event
   of type: \"Move Cell refused\"."
  [type]
  (str (history-handlers/format-event-description type) " refused"))

(defn notice-text
  "What the status bar says when the lock refuses an event of type, or with
   what the switch says (refused)."
  ([type] (notice-text type (refused-text type)))
  ([_type refused]
   (str "Show lock is on: " refused ". Unlock it on the Perform tab")))

(defn locked?
  "Is the show lock on?"
  [state]
  (true? (get-in state [:ui :show-lock?])))

(defn- widens-a-zone?
  [handler {:keys [state] :as event}]
  (let [after (:state (handler event))]
    (boolean (some (fn [id] (safety/widens? (get-in state [:projectors id :safety])
                                            (get-in after [:projectors id :safety])))
                   (keys (:projectors after))))))

(defn- reviewed-widening
  [{:keys [state review-id] :as event}]
  (if (some? review-id)
    (when-let [{:keys [intent closed stale?]} (guard/review-answer state event)]
      (when (and (not stale?) (guard/proposal-widens? state intent)) closed))
    (when (guard/proposal-widens? state event) state)))

(defn- answered
  [state event]
  (or (:closed (guard/review-answer state event)) state))

(defn- refuse
  [state type refused]
  (update (notice/show-notice state (notice-text type refused) :warning)
          :state assoc-in [:ui :show-lock-notice] {:text refused :event type}))

(defn wrap-show-lock
  "The innermost wrapper: while the lock is on, a blocked event's or a
   widening safety edit's result is the notice alone. A stale clipboard paste
   (h/stale-paste?) is nothing at all, lock or not."
  [handler]
  (fn [{:keys [state event/type] :as event}]
    (cond
      (not (locked? state)) (handler event)
      (h/stale-paste? state event) {}
      (contains? blocked-events type) (refuse (answered state event) type (refused-text type))
      (pattern-edit? event) (refuse state type pattern-edit-refused)
      (commit-edit-refused? event) (refuse state type show-timing-refused)
      (contains? reviewed-edits type) (if-let [from (reviewed-widening event)]
                                        (refuse from type larger-zone-refused)
                                        (handler event))
      (and (contains? safety-edits type) (widens-a-zone? handler event)) (refuse state type larger-zone-refused)
      :else (handler event))))
