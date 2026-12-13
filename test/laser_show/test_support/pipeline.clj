(ns laser-show.test-support.pipeline
  "An event as the event agent runs it: run-event runs handle-event-pipeline,
   follows :dispatch and :dispatch-n inline and refuses an unregistered effect;
   no other effect runs. undo-depth and undo-labels read the undo stack."
  (:require [laser-show.events.core :as events]))

(def ^:private defaults {:time 1000})

(defn- check-effects!
  [event effects]
  (when-let [k (first (remove #(contains? events/effects %) (keys effects)))]
    (throw (ex-info (str (:event/type event) " returned " k ", an effect events/effects doesn't register")
                    {:event/type (:event/type event) :effect k})))
  effects)

(defn event-effects
  "The effects handle-event-pipeline returns for event on state, at :time
   (1000) unless event has one: one turn, nothing followed. Throws ex-info
   naming an effect events/effects doesn't register."
  ([state event] (event-effects state event {}))
  ([state event opts]
   (let [{:keys [time]} (merge defaults opts)]
     (check-effects! event (events/handle-event-pipeline (merge {:time time} event {:state state}))))))

(defn run-event
  "The state event leaves, as the agent runs it: :state, then :dispatch, then
   each :dispatch-n, at event's :time (else opts :time, 1000) for all. A nil
   follow-up throws; opts :clock answers :show-clock/read."
  ([state event] (run-event state event {}))
  ([state event opts]
   (let [{:keys [clock] :as opts} (merge defaults opts)
         at (merge opts (select-keys event [:time]))
         effects (event-effects state event at)
         s (if (contains? effects :state) (:state effects) state)
         {:keys [on-read] :as read} (:show-clock/read effects)
         answered (when (and clock on-read)
                    (when-let [c (clock read)]
                      (assoc on-read :clock c)))
         follow-ups (concat (some-> (:dispatch effects) vector)
                            (:dispatch-n effects)
                            (some-> answered vector))]
     (when (some nil? follow-ups)
       (throw (ex-info (str (:event/type event) " dispatched nil, which the app fails on")
                       {:event/type (:event/type event)})))
     (reduce #(run-event %1 (dissoc %2 :time) at) s follow-ups))))

(defn undo-depth
  "How many steps state's undo stack holds."
  [state]
  (count (get-in state [:history :undo-stack])))

(defn undo-labels
  "The descriptions on state's undo stack, oldest first."
  [state]
  (mapv :description (get-in state [:history :undo-stack])))
