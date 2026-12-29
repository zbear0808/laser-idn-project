(ns laser-show.events.handlers.chain.core
  "The :chain/* router (handle), over chain.helpers and chain.params."
  (:require
   [clojure.tools.logging :as log]
   [laser-show.animation.chain-paths :as chain-paths]
   [laser-show.events.handlers.chain.helpers :as chain-helpers]
   [laser-show.events.handlers.chain.params :as params]
   [laser-show.timeline.automation :as automation]
   [laser-show.timeline.editor-defaults :as editor-defaults]
   [laser-show.timeline.marker :as marker]
   [laser-show.timeline.param-recording :as param-recording]
   [laser-show.timeline.shows :as shows]))

(defn with-automation-override
  "result with each param of the event's effect that the edit changed and its
   show automates overridden (C-4.3), in the same step; only in a show. An edit
   a recording records instead marks its keys as hand moves (C-4.6)."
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

(def ^:private value-edits
  #{:chain/update-param :chain/update-param-from-text :chain/update-spatial-params
    :chain/update-color-param :chain/reset-params})

(defn- marker-edit
  [{:keys [event/type domain entity-key effect-instance-id state]}]
  (let [show-id (chain-paths/show-of-edit domain entity-key)
        cue (when (and show-id (contains? value-edits type)) (shows/show-at state show-id))]
    (when (and cue (some? effect-instance-id) (not (param-recording/records? state show-id effect-instance-id)))
      (let [{:keys [cursor-beat write-curves]} (editor-defaults/view (get-in state [:ui :timeline-editor show-id]))
            timing (get-in state [:playback :active-cues (shows/play-key show-id)])]
        (when-let [{:keys [effect]} (marker/place cue effect-instance-id cursor-beat)]
          {:path (shows/show-path show-id)
           :cue cue
           :beat cursor-beat
           :shown (marker/with-values cue effect-instance-id (marker/values-at cue effect-instance-id cursor-beat))
           :write? (and (contains? write-curves effect-instance-id)
                        (not (:enabled? (:keyframe-modulator effect)))
                        (or (nil? timing) (boolean (:paused? timing))))})))))

(defn- cell-gone?
  [state {:keys [domain metadata-path]}]
  (and (contains? #{:cue-chains :effect-chains} domain)
       (nil? (get-in state metadata-path))))

(defn- handle-chain-event
  [{:keys [event/type domain entity-key state] :as event}] 
  (log/trace "chain/handle ENTER - type:" type "domain:" domain "entity-key:" entity-key)
  (let [config (chain-paths/chain-config domain entity-key)]
    (case type
      :chain/set-items
      (do
        (log/trace "chain/set-items - items count:" (count (:items event))
                   "items-path:" (:items-path config))
        (if (cell-gone? state config)
          {}
          {:state (assoc-in state (:items-path config) (:items event))}))
      
      :chain/set-ui-mode
      {:state (params/handle-set-ui-mode state config (chain-paths/ui-key event) (:mode event))}
      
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
      
      :chain/reset-params
      {:state (params/handle-reset-params state config event)}

      :chain/update-mesh-node
      {:state (params/handle-update-mesh-node state config event)}

      :chain/set-mesh-size
      {:state (params/handle-set-mesh-size state config event)}
      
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
  "Handles a :chain/* event on its :domain and :entity-key's chain, while their owner is there (for-owner).
   :chain/set-items makes a laser's first chain, but none for a cue or effect cell that is gone. In a show,
   a value edit starts from what the curves are worth at the marker, as its editor shows; it sets points
   there while the effect is in :write-curves and the show isn't playing, else overrides what it moved."
  [{:keys [effect-instance-id state] :as event}]
  (if-let [{:keys [path cue shown beat write?]} (marker-edit event)]
    (let [shown-state (assoc-in state path shown)
          result (chain-helpers/for-owner handle-chain-event (assoc event :state shown-state))
          after (get-in result (into [:state] path))
          edited (when (some? after)
                   ((if write? marker/written marker/overridden) cue shown after effect-instance-id beat))]
      (cond
        (nil? after) result
        (= cue edited) (assoc result :state state)
        :else (assoc-in result (into [:state] path) edited)))
    (with-automation-override event (chain-helpers/for-owner handle-chain-event event))))
