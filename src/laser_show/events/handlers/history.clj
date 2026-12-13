(ns laser-show.events.handlers.history
  "Event handlers for undo, redo, and transaction lifecycle management,
   plus the two pipeline middlewares:
   - wrap-history: pushes undo snapshots for undoable document edits
   - wrap-dirty: derives [:project :dirty?] from the saved baseline
   
   History meta keys (consumed here, never passed on to cljfx effects):
   - :history/skip?         (event or effects) never push an undo snapshot
   - :history/coalesce-key  (event or effects) merge bursts into one undo step
   - :history/description   (event or effects) undo label
   - :history/backfill      (effects) (fn [document] document) for content that
                            isn't a user edit; applied to all snapshots and the
                            saved baseline, so it's never undone or 'unsaved'
   - :history/recording     (effects) {:session id :moves #{[effect-id key]}}:
                            the edit is a hand move a recording session
                            records, its step (or its press's) tagged so the
                            pass's write folds it in, and an Undo of it drops
                            those moves from the pass
   - :history/recording-write (effects) the session's id on a pass's write:
                            one step with the session's tagged steps under it
                            (state.history/recording-step), an open press
                            kept open
   Events dispatched by triggers (:source-trigger set) are always skipped.

   Gestures (reactivity plan 16): a press owns the one open transaction by
   its :history/gesture-id, a fresh UUID its control makes. Its begin, its
   members (each undoable edit of the drag), its end and its abort carry
   it; it is routing data, never a cljfx effect. Only an undoable change
   from the open press extends it. Any other undoable edit interrupts it:
   the press's step is sealed against the document before that edit, which
   then gets its own step, and the press's later events do nothing. Undo,
   Redo, Close and the deadline (stale-transaction-ms after its last
   change, a :history/gesture-alarm wake-up) seal it too."
  (:require [clojure.tools.logging :as log]
            [clojure.string :as str]
            [laser-show.animation.cue-timing :as cue-timing]
            [laser-show.events.helpers :as h]
            [laser-show.events.safety-guard :as guard]
            [laser-show.routing.rig :as rig]
            [laser-show.state.history :as history]
            [laser-show.timeline.shows :as shows]
            [laser-show.vibes.refs :as refs]))

(defn- settle
  [state]
  (if (get-in state [:history :transaction])
    (assoc state :history (history/commit-transaction (:history state) state))
    state))

(defn- restore
  [state snapshot]
  (let [document (:document-state snapshot)]
    (-> state
        (history/restore-snapshot snapshot)
        (refs/restore-fx (history/effect-cell-sources state document)
                         (history/replaced-effect-cells state document)
                         (:effect-owners snapshot))
        (h/prune-projector-ui))))

(defn- handle-begin-transaction
  [{:keys [label source-id ui-context state time] id :history/gesture-id}]
  (let [current-history (:history state)
        updated-history (history/begin-transaction current-history state
                                                   {:label (or label "Edit")
                                                    :gesture-id id
                                                    :source-id source-id
                                                    :ui-context ui-context
                                                    :now time})]
    {:state (assoc state :history updated-history)}))

(defn- handle-commit-transaction
  [{:keys [state] id :history/gesture-id}]
  (let [current-history (:history state)
        updated-history (history/finish-transaction current-history state id)]
    {:state (assoc state :history updated-history)}))

(defn- handle-abort-transaction
  [{:keys [state] id :history/gesture-id}]
  (let [current-history (:history state)
        {:keys [history baseline]} (history/abort-transaction current-history id)]
    (if baseline
      {:state (-> state
                  (restore baseline)
                  (assoc :history history))}
      {:state (assoc state :history history)})))

(defn- handle-gesture-timeout
  [{:keys [state time] id :history/gesture-id}]
  (let [h (:history state)
        now (or time (System/currentTimeMillis))]
    (cond
      (or (nil? id) (not= id (history/gesture-id h))) {}
      (history/stale-transaction? h now) {:state (assoc state :history (history/commit-transaction h state))}
      :else {:history/gesture-alarm {:arm {:gesture-id id :delay-ms (- (history/transaction-deadline h) now)}}})))

(defn handle-keep-gesture-open
  "The open press's activity while its drag moves and none of its edits
   reach app state (a canvas's pulse pump, its live values): its deadline
   moves to stale-transaction-ms from now, with no undo step. Any other
   press's: {}."
  [{:keys [state time] id :history/gesture-id}]
  (let [h (:history state)]
    (if (and (some? id) (= id (history/gesture-id h)))
      {:state (assoc state :history (history/touch-transaction h id time))}
      {})))

(defn- ui-context [state]
  {:active-tab (get-in state [:ui :active-tab])
   :selected-cell (get-in state [:grid :selected-cell])})

(defn- prune-active-cues
  [state]
  (let [active (get-in state [:playback :active-cues])
        gone (when (map? active) (remove #(some? (shows/cue-at state %)) (keys active)))]
    (if (seq gone)
      (update state :playback #(reduce cue-timing/deactivate-cue % gone))
      state)))

(defn- apply-restore
  [state {:keys [history snapshot]} verb]
  (let [restored-state (-> state
                           (restore snapshot)
                           (assoc :history history)
                           prune-active-cues)]
    (log/info verb "performed:" (:description snapshot))
    {:state restored-state}))

(defn- ask-first-if-it-grows
  [state {:keys [review-id] :as event} result verb]
  (if (some? review-id)
    (if-let [{:keys [closed stale? zones]} (guard/review-answer state event)]
      (if (and (not stale?) (= zones (guard/growth state (:state result))))
        (update result :state assoc-in [:ui :dialogs :confirm] {:open? false})
        (h/show-notice closed guard/zone-changed-text :warning))
      {:state state})
    (let [grown (guard/growing state (:state result))]
      (cond
        (empty? grown) result
        (guard/asking? state) {:state state}
        :else {:state (guard/ask-review state {:message (str verb " gives "
                                                             (guard/names-text (map #(rig/projector-name state %) grown))
                                                             " a larger area while "
                                                             (if (= 1 (count grown)) "it is" "they are") " on.")
                                               :confirm-label verb
                                               :intent {:event/type (:event/type event)}
                                               :zones (guard/growth state (:state result))})}))))

(defn- nothing-to-restore
  [state event]
  (if-let [{:keys [closed]} (guard/review-answer state event)]
    (h/show-notice closed guard/zone-changed-text :warning)
    {:state state}))

(defn handle-undo
  "Undo the last action, the open press's step sealed first (so Undo while
   a stroke is held takes back that stroke). One that would give a live
   projector a larger safety zone asks first."
  [{:keys [state] :as event}]
  (let [state (settle state)
        current-history (:history state)]
    (if (history/can-undo? current-history)
      (ask-first-if-it-grows state event
                             (apply-restore state (history/pop-undo current-history state (ui-context state)) "Undo")
                             "Undo")
      (do
        (log/debug "Undo requested but stack is empty")
        (nothing-to-restore state event)))))

(defn handle-redo
  "Redo the last undone action, the open press's step sealed first. One
   that would give a live projector a larger safety zone asks first."
  [{:keys [state] :as event}]
  (let [state (settle state)
        current-history (:history state)]
    (if (history/can-redo? current-history)
      (ask-first-if-it-grows state event
                             (apply-restore state (history/pop-redo current-history state (ui-context state)) "Redo")
                             "Redo")
      (do
        (log/debug "Redo requested but stack is empty")
        (nothing-to-restore state event)))))

(def history-excluded-events
  "Events that should not trigger automatic discrete history snapshots."
  #{:edit/undo
    :edit/redo
    :history/begin-transaction
    :history/commit-transaction
    :history/abort-transaction
    :history/gesture-timeout
    :history/keep-gesture-open
    :file/new-project
    :file/open
    :file/open-result
    :file/project-loaded})

(def gesture-begin-events
  "The events that begin a press's gesture: their :history/gesture-id is the
   new press's, so they aren't held to the open one (wrap-history). A step
   grid's press begins its transaction in its own paint turn."
  #{:history/begin-transaction :step-grid/paint-start})

(def event-descriptions
  "Undo labels for events whose generated label would be unclear.
   Every key must be a real, routed event (checked by
   history-labels-name-real-events-test)."
  {:grid/clear-cell "Clear Cell"
   :grid/move-cell "Move Cell"
   :grid/paste-cell "Paste Cell"
   :grid/set-column-target "Change Column Target"
   :chain/set-items "Modify Chain"
   :chain/edit-ref-table "Edit Reroute"
   :modulator/toggle "Toggle Modulation"
   :cue-chain/add-preset "Add Preset"
   :cue-chain/add-effect-from-bank "Add Effect"
   :cue-chain/set-name "Rename Cue"
   :cue-chain/set-target "Change Cue Target"
   :cue-chain/set-item-target "Change Target"
   :cue-chain/update-preset-param "Edit Preset"
   :cue-chain/update-preset-param-from-text "Edit Preset"
   :cue-chain/update-preset-color "Change Preset Color"
   :cue-chain/set-trigger-mode "Change Trigger Mode"
   :input/clear-cell-triggers "Clear Control"
   :input/remove-trigger "Remove Control"
   :input/update-cell-trigger-action "Change Control Behavior"
   :timeline/add-track "Add Track"
   :timeline/add-folder "Add Folder"
   :timeline/update-tracks "Edit Tracks"
   :timeline/add-preset-to-track "Add Content to Track"
   :timeline/delete-selection "Delete Clip(s)"
   :timeline/nudge-selection "Nudge Clip(s)"
   :timeline/set-name "Rename Show"
   :shows/commit-edit "Edit Show Info"
   :shows/duplicate "Duplicate Show"
   :shows/request-delete "Delete Show"
   :shows/delete "Delete Show"
   :shows/create "New Show"
   :shows/new-from-cue "New Show from Cue"
   :rekordbox-import/apply "Import Set List"
   :projectors/add-manual "Add Projector"
   :projectors/submit-manual-form "Add Projector"
   :projectors/remove "Remove Projector"
   :projectors/set-safety-coordinate "Change Safety Zone"
   :projectors/drag-safety "Change Safety Zone"
   :projectors/reset-safety "Reset Safety Zone"
   :projectors/add-blocked-area "Add Blocked Area"
   :projectors/remove-blocked-area "Remove Blocked Area"
   :projectors/copy-safety "Copy Safety Zone"
   :projectors/set-enabled "Turn Projector On or Off"
   :projectors/enable-device "Turn Device On or Off"
   :projectors/set-exclude-from-all "Exclude From All"
   :projectors/set-tag "Change Tags"
   :projectors/set-fit "Change Fit Guard"
   :projectors/update-driver-config "Change Output Settings"
   :rig/move-projector "Move Projector"
   :rig/nudge-projector "Move Projector"
   :rig/set-middle "Change Middle Laser"
   :rig/set-split-width "Change Split Width"
   :rig/set-up-from-show "Set Up Rig From Show"
   :rig/import-new-lasers "Import Lasers"
   :rig/use-show-setup "Use Show's Setup"
   :rig/adopt-group "Use Rig's Group"
   :rig/repin "Re-pin References"
   :rig/add-groups-to-show "Add Rig's Groups"
   :rig/forget-projector "Forget Laser"
   :zone-groups/create-new "Add Zone Group"
   :zone-groups/save-edit "Edit Zone Group"
   :zone-groups/remove "Delete Zone Group"
   :zone-groups/set-default-target "Change Show Target"
   :zone-patterns/set-cue-pattern "Change Zone Pattern"
   :zone-patterns/new-cell "New Zone Pattern"
   :zone-patterns/add-cue-reroute "Add Reroute"
   :zone-patterns/remove-cue-reroute "Remove Reroute"
   :pattern-pads/set-pad-bar "Change Pad Timing"
   :pattern-pads/clear-control "Clear Control"
   :step-grid/open "Edit Step Grid"
   :step-grid/toggle "Edit Step Grid"
   :step-grid/paint-start "Edit Step Grid"
   :step-grid/paint "Edit Step Grid"
   :step-grid/set-length "Edit Step Grid"
   :step-grid/add-row "Edit Step Grid"
   :step-grid/remove-row "Edit Step Grid"
   :step-grid/set-row "Edit Step Grid"
   :step-grid/move-row "Edit Step Grid"
   :step-grid/fill-row "Edit Step Grid"
   :step-grid/clear-row "Edit Step Grid"
   :step-grid/clear "Edit Step Grid"
   :step-grid/clear-step "Edit Step Grid"
   :step-grid/fill-step "Edit Step Grid"
   :step-grid/rotate "Edit Step Grid"
   :step-grid/start-from "Edit Step Grid"
   :step-grid/paste "Edit Step Grid"
   :vibe/clear-control "Clear Control"
   :vibe/add-master "Add Master Intensity"
   :vibe/add-morph "Add Morph"
   :vibe/add "Add Vibe"
   :vibe/duplicate "Duplicate Vibe"
   :vibe/remove "Delete Vibe"
   :vibe/move "Reorder Vibes"
   :vibe/rename "Rename Vibe"
   :vibe/set-color "Change Vibe"
   :vibe/set-energy "Change Vibe"
   :vibe/toggle-cell "Edit Vibe Cues"
   :vibe/toggle-fx "Edit Vibe Effects"
   :vibe/set-option "Change Vibe Option"
   :vibe/make-from-rows "Make Vibes From Rows"
   :vibe/add-reaction "Add Tap Reaction"
   :effects/new-reaction "Add Tap Reaction"})

(defn format-event-description
  "Generate a human-readable description for an event type."
  [event-type]
  (or (get event-descriptions event-type)
      (-> (name event-type)
          (str/replace #"-" " ")
          (str/capitalize))))

(defn- seal-due
  [{:keys [state] :as event} now]
  (let [h (:history state)]
    (if (history/stale-transaction? h now)
      (do (log/info "Sealing a press's step after its deadline:" (get-in h [:transaction :label]))
          (assoc event :state (settle state)))
      event)))

(defn- apply-backfill
  [new-state backfill]
  (if backfill
    (update new-state :history history/backfill-history backfill)
    new-state))

(defn- step-snapshot
  [state type description now]
  (history/make-snapshot {:state state
                          :description (or description (format-event-description type))
                          :ui-context (ui-context state)
                          :timestamp now}))

(defn- push-step
  [history-state state type description coalesce-key now recording]
  (history/push-undo-snapshot history-state
                              (cond-> (step-snapshot state type description now)
                                recording (assoc :recording recording))
                              history/default-max-depth
                              {:coalesce-key coalesce-key :now now}))

(defn- publish
  [effects given state]
  (if (and (nil? (:state effects)) (not (identical? given state)))
    (assoc effects :state state)
    effects))

(defn- with-gesture-alarm
  [effects given now]
  (let [after (:history (or (:state effects) given))
        before-id (history/gesture-id (:history given))
        after-id (history/gesture-id after)]
    (if (= before-id after-id)
      effects
      (update effects :history/gesture-alarm merge
              (cond-> {}
                before-id (assoc :cancel-id before-id)
                after-id (assoc :arm {:gesture-id after-id
                                      :delay-ms (max 0 (- (history/transaction-deadline after) now))}))))))

(defn- record
  [event state effects now]
  (let [type (:event/type event)
        id (:history/gesture-id event)
        backfill (:history/backfill effects)
        skip? (or (:history/skip? event)
                  (:history/skip? effects)
                  (some? (:source-trigger event)))
        coalesce-key (or (:history/coalesce-key event) (:history/coalesce-key effects))
        description (or (:history/description effects) (:history/description event))
        recording (:history/recording effects)
        recording-write (:history/recording-write effects)
        effects (dissoc effects :history/skip? :history/coalesce-key :history/description
                        :history/recording :history/recording-write)
        new-state (:state effects)]
    (cond
      (nil? new-state)
      effects

      backfill
      (assoc effects :state (apply-backfill new-state backfill))

      (or (history-excluded-events type)
          (history/document-roots-identical? state new-state)
          (not (history/undoable-changed? (history/extract-document-state state)
                                          (history/extract-document-state new-state))))
      effects

      recording-write
      (assoc effects :state (assoc new-state :history (history/recording-step (:history new-state)
                                                                              (step-snapshot state type description now)
                                                                              state new-state description recording-write now)))

      (and (some? id) (= id (history/gesture-id (:history new-state))))
      (assoc effects :state (cond-> (update new-state :history history/touch-transaction id now)
                              recording (update-in [:history :transaction :recording]
                                                   (fn [tag] (update recording :moves into (:moves tag))))))

      (get-in state [:history :transaction])
      (let [sealed (history/commit-transaction (:history state) state)]
        (assoc effects :state (assoc new-state :history (if skip?
                                                          sealed
                                                          (push-step sealed state type description coalesce-key now recording)))))

      skip?
      effects

      :else
      (assoc effects :state (assoc new-state :history (push-step (:history new-state) state type description coalesce-key now recording))))))

(defn wrap-history
  "Middleware that wraps handle-event to intercept state modifications. The
   handler runs once; its result already holds the show lock's refusal and
   the timeline invariants. For an undoable change it pushes the
   pre-action snapshot on the undo stack, with gestures (see the ns doc):
   - first, an open press that is due is sealed against the document as it
     is (and published, whatever the handler returns);
   - an event tagged with a press (:history/gesture-id) that isn't the open
     one does nothing: its handler doesn't run. A begin
     (gesture-begin-events) brings its own new id;
   - the open press's own undoable change extends its transaction (no step);
     any other undoable change seals it first, then is a step of its own;
     a change that isn't undoable (a beat, the UI, the live state) touches
     neither;
   - the wake-ups follow the open press (:history/gesture-alarm).
   :history/backfill (effects) is applied to all snapshots here and passed on
   to wrap-dirty for the saved baseline."
  [handler]
  (fn [event]
    (let [now (or (:time event) (System/currentTimeMillis))
          given (:state event)
          {:keys [state event/type] :as event} (seal-due event now)
          id (:history/gesture-id event)
          open-id (history/gesture-id (:history state))
          effects (if (and (some? id) (not= id open-id) (not (contains? gesture-begin-events type)))
                    {}
                    (record event state (handler event) now))]
      (-> effects
          (publish given state)
          (with-gesture-alarm given now)))))

(defn- transaction-closed?
  [state new-state]
  (let [tx (get-in state [:history :transaction])
        new-tx (get-in new-state [:history :transaction])]
    (boolean (and tx (or (nil? new-tx) (not= (:gesture-id tx) (:gesture-id new-tx)))))))

(defn- full-dirty-recompute?
  [type state new-state]
  (or (= "history" (namespace type))
      (#{:edit/undo :edit/redo} type)
      (transaction-closed? state new-state)
      (not (identical? (:project state) (:project new-state)))))

(defn- next-dirty
  [type state new-state]
  (let [was-dirty? (boolean (get-in state [:project :dirty?]))]
    (cond
      (full-dirty-recompute? type state new-state)
      (history/derive-dirty state new-state)

      (history/document-roots-identical? state new-state)
      was-dirty?

      (and was-dirty? (get-in new-state [:history :transaction]))
      true

      (not (history/persisted-changed? (history/extract-document-state state)
                                       (history/extract-document-state new-state)))
      was-dirty?

      was-dirty?
      (history/derive-dirty state new-state)

      :else true)))

(defn wrap-dirty
  "Middleware that derives [:project :dirty?] after every event.
   Must wrap wrap-history (outermost), so undo/redo are covered too."
  [handler]
  (fn [{:keys [state event/type] :as event}]
    (let [effects (handler event)
          backfill (:history/backfill effects)
          effects (dissoc effects :history/backfill)
          new-state (:state effects)]
      (if (or (nil? new-state)
              (and (history/document-roots-identical? state new-state)
                   (identical? (:project state) (:project new-state))
                   (not (transaction-closed? state new-state))))
        effects
        (let [new-state (cond-> new-state backfill (history/backfill-baseline backfill))
              dirty? (cond
                       (not backfill) (next-dirty type state new-state)
                       (get-in new-state [:project :saved-document]) (history/derive-dirty state new-state)
                       :else (boolean (get-in state [:project :dirty?])))]
          (assoc effects :state
                 (if (= dirty? (boolean (get-in new-state [:project :dirty?])))
                   new-state
                   (assoc-in new-state [:project :dirty?] dirty?))))))))
(defn handle
  "Dispatch history events."
  [{:keys [event/type] :as event}]
  (case type
    :history/begin-transaction (handle-begin-transaction event)
    :history/commit-transaction (handle-commit-transaction event)
    :history/abort-transaction (handle-abort-transaction event)
    :history/gesture-timeout (handle-gesture-timeout event)
    :history/keep-gesture-open (handle-keep-gesture-open event)
    {}))
