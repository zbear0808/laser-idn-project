(ns laser-show.events.show-lock
  "The show lock (plans/2026-11-18-vibe-mode/07@f4139d43 §7): the Perform tab's
   switch ([:ui :show-lock?], for the session, never saved,
   :vibe/set-show-lock). While it is on, the events that would move or
   remove what the show is built from are refused: cells, vibes, projectors
   and zone groups, undo and redo, and the project file, whose reads and
   writes also block the event agent (probes v10, v12). A refused event
   changes nothing but the notice that says so ([:ui :show-lock-notice],
   shown under the switch, and the status bar's). What a performer plays is
   never refused: the vibe keys, BLACKOUT, the grid's clicks, the transport,
   the tempo, streaming, learning a key, switching the zone map (a pad, its
   key, Use now), and Exit, which still asks about unsaved changes. Where
   content goes is structure (zones plan Z4): the targets, the zones' labels
   and the maps are refused too, and so are the zone patterns' and Map
   cycles' edits (Z5, pattern-edit?) and a step grid's (Z6: opening its
   window, its cursor and Copy go through, and so does a drag's release);
   the pattern pads, STEP and CYCLE are
   a performer's. A safety zone edit goes through while it
   makes no zone larger, so the lock never stands between you and a safer
   show, and is refused when it would let light somewhere new (zones plan
   Q-Z1-5 A).

   wrap-show-lock is the pipeline's innermost wrapper (events/core.clj), so
   the undo history, the unsaved flag and the output sync see a change to
   [:ui] only. An event the lock refuses that another event dispatches is
   refused too: each goes through the pipeline."
  (:require [laser-show.animation.safety :as safety]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.helpers :as h]
            [laser-show.events.safety-guard :as guard]
            [laser-show.routing.zone-patterns :as zone-patterns]))

(def blocked-events
  "The events the show lock refuses, each a routed event
   (show-lock-test/blocked-events-name-real-events-test)."
  #{:grid/move-cell :grid/clear-cell :grid/paste-cell
    :effects/move-cell :effects/clear-cell :effects/paste-cell
    :edit/clear-cell :edit/paste
    :edit/undo :edit/redo :history/undo :history/redo
    :file/new-project :file/open :file/open-result :file/project-loaded :file/save :file/save-as
    :vibe/add :vibe/duplicate :vibe/remove :vibe/move :vibe/rename :vibe/set-color :vibe/set-energy
    :vibe/toggle-cell :vibe/toggle-fx :vibe/set-option :vibe/make-from-rows :vibe/clear-control
    :vibe/add-reaction :vibe/add-master :vibe/add-morph
    :recording/clear-control
    :projectors/add-manual :projectors/submit-manual-form :projectors/update-settings
    :projectors/update-driver-config :projectors/toggle-enabled
    :projectors/toggle-zone-group :projectors/vp-toggle-zone-group :projectors/set-service-enabled
    :projectors/enable-all-by-ip :projectors/enable-device :projectors/request-remove :projectors/remove
    :zone-groups/request-remove :zone-groups/remove
    :rig/move-projector :rig/nudge-projector :rig/set-middle :rig/set-split-width
    :projectors/set-enabled :projectors/set-exclude-from-all :projectors/set-tag
    :rig/set-up-from-show :rig/import-new-lasers :rig/request-use-show-setup :rig/use-show-setup
    :rig/adopt-group :rig/repin :rig/request-forget :rig/forget-projector
    :grid/set-column-target :zones/set-default-target
    :zone-map/set-pad-bar :zone-map/clear-control
    :zones/set-label :zone-maps/create :zone-maps/duplicate :zone-maps/rename :zone-maps/set-lane
    :zone-maps/add-lane :zone-maps/remove-lane :zone-maps/set-override :zone-maps/set-past-lanes
    :zone-maps/request-delete :zone-maps/delete
    :cue-chain/set-target :cue-chain/set-item-target :timeline/set-track-target :timeline/set-clip-target
    :timeline/set-cue-target
    :shows/set-timecode :shows/set-sync
    :shows/set-bpm :shows/set-tc-start :shows/request-delete :shows/delete
    :zone-patterns/set-cue-pattern :zone-patterns/new-cell
    :pattern-pads/set-pad-bar :pattern-pads/clear-control
    :step-grid/toggle :step-grid/paint-start :step-grid/paint :step-grid/set-length
    :step-grid/add-row :step-grid/remove-row :step-grid/set-row :step-grid/move-row
    :step-grid/fill-row :step-grid/clear-row :step-grid/clear :step-grid/clear-step
    :step-grid/fill-step :step-grid/rotate :step-grid/start-from :step-grid/paste
    :rekordbox-import/apply})

(def ^:private chain-edit-namespaces
  #{"chain" "modulator" "keyframe"})

(def ^:private instance-addressed
  #{:modulator/toggle :modulator/update-param :modulator/set-type :modulator/update-static-value
    :chain/update-color-param :keyframe/update-color-param})

(defn pattern-edit?
  "Is event an edit of a zone pattern or a Map cycle (zones plan Z5): a
   chain, modulator or keyframe event on a cue's patterns (the domain
   :cue-zone-patterns, the pattern window's), or on a zone pattern or Map
   cycle in an effects cell (the item at :effect-path, or for an edit that
   names its effect by its instance, instance-addressed, the effect with
   that id, wherever it is now)? Where the pictures go is structure, as a
   target is (Z4-Q4 A); a point effect's edit in a cell goes through, as
   before."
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

(defn commit-edit-refused?
  "Is event the Shows table's commit of a BPM or TC start edit? Those move
   what lights when, as :shows/set-bpm and :shows/set-tc-start do; its
   metadata edits go through."
  [{:keys [event/type column]}]
  (and (= :shows/commit-edit type) (contains? #{:bpm :tc-start} column)))

(def ^:private show-timing-refused "Show tempo or TC start edit refused")

(def safety-edits
  "The safety zone edits (zones plan Z1). The lock refuses one only when it
   would make a zone larger: a coordinate edit, Reset, a drag, a blocked
   area's removal or a Copy by the change it proposes (reviewed-widening),
   adding a blocked area by a dry run (widens-a-zone?)."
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
  (update (h/show-notice state (notice-text type refused) :warning)
          :state assoc-in [:ui :show-lock-notice] {:text refused :event type}))

(defn wrap-show-lock
  "The pipeline's innermost wrapper around handler: while the lock is on, a
   blocked event's result is the notice and nothing else, and so is a safety
   zone edit that would make a zone larger. A paste back from the OS
   clipboard for a show New or Open has replaced (h/stale-paste?) is
   nothing at all, as it is with the lock off: no refusal, no notice."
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
