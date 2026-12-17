(ns laser-show.events.handlers.reroute
  "Reroute: :reroute/* adds and removes a cue's Reroute and makes a
   Reroute cell. A cue's Reroute is a chain edited on the :cue-reroutes
   domain."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.routing.reroute :as reroute]
            [laser-show.state.grid :as grid]
            [laser-show.timeline.shows :as shows]))

(defn- without-reroute
  [cue]
  (let [others (u/removev #(= :reroute (:effect-id %)) (:reroutes cue))]
    (if (seq others) (assoc cue :reroutes others) (dissoc cue :reroutes))))

(defn- reroute-window
  [cue-key]
  {:event/type :ui/open-dialog :dialog-id :reroute-editor :data {:cue-key cue-key}})

(defn- handle-add-cue-reroute
  [{:keys [cue-key state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))
        cue (when path (get-in state path))]
    (cond
      (nil? cue) {:state state}
      (reroute/stage-index (:reroutes cue)) {:dispatch (reroute-window cue-key)}
      :else {:state (update-in state (conj path :reroutes) (fnil conj [])
                               (chains/ensure-item-fields (reroute/instance)))
             :dispatch (reroute-window cue-key)})))

(defn- handle-remove-cue-reroute
  [{:keys [cue-key state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))]
    (if (and path (reroute/stage-index (get-in state (conj path :reroutes))))
      {:state (update-in state path without-reroute)}
      {:state state})))

(defn- handle-new-cell
  [{:keys [col row state]}]
  (if (and (grid/slot? [col row])
           (not (:has-content? (chains/stored-effect-content (:items (grid/chain-at state :effects [col row]))))))
    {:state (-> (first (grid/put state :effects [col row]
                                 {:active? false :items [(chains/ensure-item-fields (reroute/instance))]}))
                (assoc-in [:effects :selected-cell] [col row]))
     :dispatch {:event/type :effect-chain/open-editor :col col :row row}}
    {:state state}))

(defn handle
  "Dispatch :reroute/* events."
  [{:keys [event/type] :as event}]
  (case type
    :reroute/new-cell (handle-new-cell event)
    :reroute/add-to-cue (handle-add-cue-reroute event)
    :reroute/remove-from-cue (handle-remove-cue-reroute event)
    {}))
