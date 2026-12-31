(ns laser-show.events.show-lock
  "The show lock, Perform's session switch ([:ui :show-lock?]): while on, events that would move or remove what the show is
   built from (cells, controls, vibes, the rig, targets, a show's timing, undo, the file) or show the test pattern are refused
   with a notice; what a performer plays, learning an unused control and hiding the pattern never are. A learn that would take
   another's control is refused; a safety zone edit is only when it makes a zone larger, and an edit of an effects cell's items
   only when it changes a Reroute there. Inside it only timing/wrap-dark."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.animation.safety :as safety]
            [laser-show.events.handlers.chain.helpers :as chain-helpers]
            [laser-show.events.handlers.history :as history-handlers]
            [laser-show.events.handlers.input :as input-handlers]
            [laser-show.common.notice :as notice]
            [laser-show.events.safety-guard :as guard]
            [laser-show.routing.reroute :as reroute]))

(def blocked-events
  "The events the show lock refuses, each a routed event
   (routing-contract-test/named-events-are-routed-branches-test)."
  #{:grid/move-cell :grid/clear-cell :grid/paste-cell :grid/cue-file-read
    :grid/drop-file :grid/ilda-dropped :grid/set-cue-group
    :effects/move-cell :effects/clear-cell :effects/paste-cell :effects/drop-file :effects/file-read
    :edit/clear-cell :edit/paste
    :edit/undo :edit/redo
    :file/new-project :file/open :file/open-recent :file/open-example :file/example-loaded :file/open-result :file/project-loaded :file/save :file/save-as
    :vibe/add :vibe/duplicate :vibe/remove :vibe/move :vibe/rename :vibe/set-color
    :vibe/toggle-cell :vibe/toggle-fx :vibe/set-option :vibe/set-length :vibe/make-from-groups :vibe/make-editable
    :vibe/clear-control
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
    :grid/set-column-target :grid/set-one-at-a-time :zone-groups/set-default-target
    :cue-chain/set-target :cue-chain/set-item-target :cue-chain/set-speed
    :timeline/set-track-target :timeline/set-clip-target
    :timeline/set-cue-target
    :shows/set-sync :shows/request-delete :shows/delete
    :reroute/new-cell :reroute/add-to-cue :reroute/remove-from-cue
    :zone-step/clear-control
    :step-grid/toggle :step-grid/paint-start :step-grid/paint :step-grid/set-length
    :step-grid/add-row :step-grid/remove-row :step-grid/set-row :step-grid/move-row
    :step-grid/fill-row :step-grid/clear-row :step-grid/clear :step-grid/clear-step
    :step-grid/fill-step :step-grid/rotate :step-grid/start-from :step-grid/paste
    :step-grid/set-setting :target-steps/add :target-steps/remove
    :input/remove-trigger :input/clear-cell-triggers
    :rekordbox-import/apply
    :lead-test/use :lead-test/use-default})

(def ^:private chain-edit-namespaces
  #{"chain" "modulator" "keyframe"})

(def ^:private instance-addressed
  #{:modulator/toggle :modulator/update-param :modulator/set-type :modulator/update-static-value
    :chain/update-color-param :keyframe/update-color-param})

(defn- reroute-edit?
  [{:keys [event/type domain entity-key effect-path state] :as event}]
  (boolean
   (and (keyword? type)
        (contains? chain-edit-namespaces (namespace type))
        (case domain
          :cue-reroutes true
          :effect-chains (let [path (if (contains? instance-addressed type)
                                      (chain-helpers/resolve-effect-instance-path state event)
                                      effect-path)]
                           (and (sequential? path)
                                (contains? reroute/zone-stage-ids
                                           (:effect-id (get-in state (into [:chains :effect-chains entity-key :items] path))))))
          false))))

(defn- reroutes-in
  [state]
  (let [zone-stage #(filterv (comp reroute/zone-stage-ids :effect-id) %)]
    (into {}
          (keep (fn [[id {:keys [items]}]]
                  (when-let [stored (not-empty (zone-stage (:leaves (chains/stored-effect-content items))))]
                    [id {:stored stored :running (zone-stage (chains/flatten-chain items))}])))
          (get-in state [:chains :effect-chains]))))

(defn- changes-a-reroute?
  [handler {:keys [event/type domain state] :as event}]
  (when (or (= :effect-chain/add-effect-from-bank type)
            (and (= :chain/set-items type) (= :effect-chains domain)))
    (let [after (:state (handler event))]
      (and (some? after) (not= (reroutes-in after) (reroutes-in state))))))

(def ^:private reroute-edit-refused "Reroute edit refused")

(defn- show-timing-edit?
  [{:keys [event/type column op]}]
  (case type
    :shows/commit-edit (contains? #{:bpm :tc-start} column)
    :timeline/apply-op (contains? #{:set-tempo :set-tc-start} (:op op))
    false))

(def ^:private show-timing-refused "Show tempo or TC start edit refused")

(def safety-edits
  "The safety zone edits: the lock refuses one only when it would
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

(defn- locked?
  [state]
  (true? (get-in state [:ui :show-lock?])))

(defn- refuse
  [state type refused]
  (update (notice/show-notice state (notice-text type refused) :warning)
          :state assoc-in [:ui :show-lock-notice] {:text refused :event type}))

(defn- widens-a-zone?
  [handler {:keys [state] :as event}]
  (let [after (:state (handler event))]
    (boolean (some (fn [id] (safety/widens? (get-in state [:projectors id :safety])
                                            (get-in after [:projectors id :safety])))
                   (keys (:projectors after))))))

(defn- shows-test-pattern?
  [handler {:keys [event/type state] :as event}]
  (when (= :projectors/toggle-calibration type)
    (let [shown #(get-in % [:projector-ui :calibrating-projector-id])
          after (shown (:state (handler event)))]
      (and (some? after) (not= after (shown state))))))

(defn- changes-a-control?
  [handler {:keys [event/type state] :as event}]
  (when (= :input/update-cell-trigger-action type)
    (let [controls #(get-in % [:config :input :trigger-map])
          after (:state (handler event))]
      (and (some? after) (not= (controls after) (controls state))))))

(defn- control-owner
  [handler {:keys [state] :as event}]
  (some->> (:state (handler event)) (input-handlers/taken-from state)))

(defn- refuse-learn
  [{:keys [event/type] :as event} owner]
  (refuse (:state (input-handlers/cancel event)) type (str "Learn refused, that control belongs to " owner)))

(def ^:private test-pattern-refused "Show Test Pattern refused")

(defn- reviewed-widening
  [{:keys [state review-id] :as event}]
  (if (some? review-id)
    (when-let [{:keys [intent closed stale?]} (guard/review-answer state event)]
      (when (and (not stale?) (guard/proposal-widens? state intent)) closed))
    (when (guard/proposal-widens? state event) state)))

(defn- answered
  [state event]
  (or (:closed (guard/review-answer state event)) state))

(defn wrap-show-lock
  "The innermost wrapper: while the lock is on, a blocked event's or a
   widening safety edit's result is the notice alone."
  [handler]
  (fn [{:keys [state event/type] :as event}]
    (cond
      (not (locked? state)) (handler event)
      (contains? blocked-events type) (refuse (answered state event) type (refused-text type))
      (or (reroute-edit? event) (changes-a-reroute? handler event)) (refuse state type reroute-edit-refused)
      (show-timing-edit? event) (refuse state type show-timing-refused)
      (shows-test-pattern? handler event) (refuse state type test-pattern-refused)
      (changes-a-control? handler event) (refuse state type (refused-text type))
      (= :input/learn-captured type) (if-let [owner (control-owner handler event)]
                                       (refuse-learn event owner)
                                       (handler event))
      (contains? reviewed-edits type) (if-let [from (reviewed-widening event)]
                                        (refuse from type larger-zone-refused)
                                        (handler event))
      (and (contains? safety-edits type) (widens-a-zone? handler event)) (refuse state type larger-zone-refused)
      :else (handler event))))
