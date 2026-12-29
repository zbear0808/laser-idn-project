(ns laser-show.events.handlers.lead-test
  "The buffer test of Settings → Buffer: start and cancel it, its progress and
   result ([:backend :lead-test], the current run's alone), and what sets this
   computer's lead ([:config :output]): the last result, or back to the default."
  (:require [laser-show.common.timing :as timing]
            [laser-show.status.lead-test :as lead-test]))

(defn- current?
  [{:keys [state run-id]}]
  (let [{:keys [phase] current :run-id} (get-in state [:backend :lead-test])]
    (and (= :running phase) (= current run-id))))

(defn- handle-start
  [{:keys [state]}]
  (when-not (or (= :running (get-in state [:backend :lead-test :phase]))
                (lead-test/why-not state))
    (let [run-id (random-uuid)]
      {:state (assoc-in state [:backend :lead-test] {:phase :running :run-id run-id})
       :lead-test/run {:run-id run-id}})))

(defn- handle-cancel
  [{:keys [state]}]
  (when (= :running (get-in state [:backend :lead-test :phase]))
    {:lead-test/cancel true}))

(defn- handle-progress
  [{:keys [state done-secs total-secs] :as event}]
  (when (current? event)
    {:state (update-in state [:backend :lead-test] assoc :done-secs done-secs :total-secs total-secs)}))

(defn- handle-done
  [{:keys [state result] :as event}]
  (when (current? event)
    {:state (assoc-in state [:backend :lead-test] {:phase :done :result result})}))

(defn- with-lead
  [state lead-ms lead-test]
  (-> state
      (assoc-in [:config :output] {:lead-ms lead-ms :lead-test lead-test})
      (assoc-in [:backend :lead-test] {:phase :idle})))

(defn- handle-use
  [{:keys [state] :as event}]
  (let [{:keys [outcome lead-ms worst-ms lasers]} (get-in state [:backend :lead-test :result])]
    (when (= :measured outcome)
      {:state (with-lead state lead-ms {:at-ms (timing/current-time-ms event) :worst-ms worst-ms :lasers lasers})})))

(defn- handle-use-default
  [{:keys [state]}]
  (when-not (= :running (get-in state [:backend :lead-test :phase]))
    {:state (with-lead state nil nil)}))

(defn handle
  "Dispatch :lead-test/* events. One that doesn't apply now changes nothing."
  [{:keys [event/type] :as event}]
  (or (case type
        :lead-test/start (handle-start event)
        :lead-test/cancel (handle-cancel event)
        :lead-test/progress (handle-progress event)
        :lead-test/done (handle-done event)
        :lead-test/use (handle-use event)
        :lead-test/use-default (handle-use-default event)
        nil)
      {}))
