(ns laser-show.events.handlers.chain.core
  "Core module for hierarchical chain operations.
   
   Contains:
   - Main dispatch router (handle)
   
   Imports from:
   - helpers: State access, path manipulation, collection operations, config
   - params: Parameter operations, UI mode"
  (:require
   [clojure.tools.logging :as log]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.events.handlers.chain.helpers :as chain-helpers]
   [laser-show.events.handlers.chain.params :as params]
   [laser-show.timeline.automation :as automation]
   [laser-show.timeline.param-recording :as param-recording]
   [laser-show.timeline.shows :as shows]))

(defn with-automation-override
  "result, a handler's effects for event, with each parameter of the
   event's effect (:effect-instance-id) that the edit changed and its show
   automates overridden (timeline.automation/override-edited, C-4.3 of
   docs/RECORDED_SHOWS.md: its :params value plays, its curve is kept), in
   the same state, so in the same undo step. Only an edit in a show
   overrides (chain-paths/show-of-edit): never a grid cell's, a timeline
   cue's on the grid included. An edit a recording records
   (timeline.param-recording/records?: Automation Arm on, C-4.6) overrides
   nothing: it marks each key it changed as a hand move in the session
   (param-recording/mark-hand-moves), which the clock's touches follow,
   and its step is the session's (:history/recording), which the pass's
   write folds into its own."
  [{:keys [domain entity-key effect-instance-id state] :as event} result]
  (let [after (:state result)
        show-id (chain-paths/show-of-edit domain entity-key)
        path (some-> show-id shows/show-path)]
    (cond
      (not (and path (some? effect-instance-id) (some? after) (not (identical? state after))
                (some? (get-in after path))))
      result

      (param-recording/records? state show-id effect-instance-id)
      (let [ks (automation/edited-keys (get-in state path) (get-in after path) effect-instance-id)]
        (if (seq ks)
          (-> result
              (update :state param-recording/mark-hand-moves effect-instance-id ks (:history/gesture-id event))
              (assoc :history/recording {:session (get-in state [:recording :session :id])
                                         :moves (into #{} (map (fn [k] [effect-instance-id k])) ks)}))
          result))

      :else
      (update-in result (into [:state] path) #(automation/override-edited (get-in state path) % effect-instance-id)))))

(defn- handle-chain-event
  [{:keys [event/type domain entity-key state] :as event}] 
  (log/trace "chain/handle ENTER - type:" type "domain:" domain "entity-key:" entity-key)
  (let [config (chain-paths/chain-config domain entity-key)]
    (case type
      :chain/set-items
      (do
        (log/trace "chain/set-items - items count:" (count (:items event))
                   "items-path:" (:items-path config))
        {:state (-> state
                    (assoc-in (:items-path config) (:items event)))})
      
      :chain/set-ui-mode
      {:state (params/handle-set-ui-mode state config (params/ui-mode-key event) (:mode event))}
      
      :chain/add-curve-point
      {:state (params/handle-add-curve-point state config event)}
      
      :chain/update-curve-point
      {:state (params/handle-update-curve-point state config event)}
      
      :chain/remove-curve-point
      {:state (params/handle-remove-curve-point state config event)}
      
      :chain/set-active-curve-channel
      {:state (params/handle-set-active-curve-channel state config event)}
      
      :chain/update-spatial-params
      {:state (params/handle-update-spatial-params state config event)}
      
      :chain/update-scale-params
      {:state (params/handle-update-scale-params state config event)}
      
      :chain/reset-params
      {:state (params/handle-reset-params state config event)}
      
      :chain/update-param
      {:state (params/handle-update-param state config event)}

      :chain/set-clamp-after
      {:state (params/set-clamp-after state config event)
       :history/description "Change Transform Clamping"}
      
      :chain/edit-ref-table
      {:state (params/handle-edit-ref-table state config event)}

      :chain/update-param-from-text
      {:state (params/handle-update-param-from-text state config event)}
      
      :chain/update-color-param
      {:state (params/handle-update-color-param state config event)}
      
      (do
        (log/warn "Unknown chain event type:" type)
        {}))))

(defn handle
  "Handle generic chain events that work across all chain types.
   
   These events use :domain and :entity-key to create a config and
   delegate to chain-handlers functions, while their owner is there
   (chain-helpers/for-owner); in a show, an automated parameter they
   change is overridden (with-automation-override).
   
   This is the main entry point for :chain/* events from the dispatcher."
  [event]
  (with-automation-override event (chain-helpers/for-owner handle-chain-event event)))
