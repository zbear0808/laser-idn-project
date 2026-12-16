(ns laser-show.events.handlers.zone-patterns
  "Reroute: :zone-patterns/* adds and removes a cue's Reroute and makes a
   Reroute cell. A cue's Reroute is a chain edited on the :cue-zone-patterns
   domain."
  (:require [laser-show.animation.chains :as chains]
            [laser-show.common.util :as u]
            [laser-show.routing.zone-patterns :as zone-patterns]
            [laser-show.timeline.shows :as shows]))

(defn- without-reroute
  [cue]
  (let [others (u/removev #(= :reroute (:effect-id %)) (:zone-patterns cue))]
    (if (seq others) (assoc cue :zone-patterns others) (dissoc cue :zone-patterns))))

(defn- reroute-window
  [cue-key]
  {:event/type :ui/open-dialog :dialog-id :zone-pattern-editor :data {:cue-key cue-key}})

(defn- handle-add-cue-reroute
  [{:keys [cue-key state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))
        cue (when path (get-in state path))]
    (cond
      (nil? cue) {:state state}
      (zone-patterns/stage-index (:zone-patterns cue)) {:dispatch (reroute-window cue-key)}
      :else {:state (update-in state (conj path :zone-patterns) (fnil conj [])
                               (chains/ensure-item-fields (zone-patterns/reroute-instance)))
             :dispatch (reroute-window cue-key)})))

(defn- handle-remove-cue-reroute
  [{:keys [cue-key state]}]
  (let [path (when (some? cue-key) (shows/cue-path cue-key))]
    (if (and path (zone-patterns/stage-index (get-in state (conj path :zone-patterns))))
      {:state (update-in state path without-reroute)}
      {:state state})))

(defn- handle-new-cell
  [{:keys [col row state]}]
  (if (and (some? col) (some? row)
           (not (:has-content? (chains/stored-effect-content (get-in state [:chains :effect-chains [col row] :items])))))
    {:state (-> state
                (assoc-in [:chains :effect-chains [col row]]
                          {:active? false :items [(chains/ensure-item-fields (zone-patterns/reroute-instance))]})
                (assoc-in [:effects :selected-cell] [col row]))
     :dispatch {:event/type :effect-chain/open-editor :col col :row row}}
    {:state state}))

(defn handle
  "Dispatch :zone-patterns/* events."
  [{:keys [event/type] :as event}]
  (case type
    :zone-patterns/new-cell (handle-new-cell event)
    :zone-patterns/add-cue-reroute (handle-add-cue-reroute event)
    :zone-patterns/remove-cue-reroute (handle-remove-cue-reroute event)
    {}))
