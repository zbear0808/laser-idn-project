(ns laser-show.input.router
  "Every input event goes to each registered handler, and first to the one
   learn slot's listener (input.learn fills it). While an attempt binds a
   control, a press reaches the handlers marked :learn-only?, so the old
   binding doesn't play. A handler that throws is logged at most every 5 s."
  (:require [clojure.tools.logging :as log]
            [laser-show.input.events :as input-events]))

(defonce !router-state
  (atom {:global-handlers {}
         :learn-listener nil}))

(def ^:private failure-log-ns
  (* 5 1000000000))

(defonce ^:private !logged-at (atom {}))

(defn- log-failure!
  [handler-id e]
  (let [now (System/nanoTime)
        due? #(let [at (get % handler-id)] (or (nil? at) (<= failure-log-ns (- now (long at)))))
        [before _] (swap-vals! !logged-at #(if (due? %) (assoc % handler-id now) %))]
    (when (due? before)
      (log/error e (str "Input handler " handler-id " failed")))))

(defn register-global-handler!
  "Registers a handler that receives every event.
   - handler-id: Unique keyword identifying this handler
   - handler-fn: Function called with (handler-fn event)"
  [handler-id handler-fn]
  (swap! !router-state assoc-in [:global-handlers handler-id] handler-fn)
  handler-id)

(defn unregister-handler!
  "Removes a handler by its ID."
  [handler-id]
  (swap! !router-state update :global-handlers dissoc handler-id))

(defn clear-handlers!
  "Removes all registered handlers. The learn slot is its attempt's
   (replace-learn-listener!)."
  []
  (swap! !router-state assoc :global-handlers {}))

(defn replace-learn-listener!
  "Put next-listener (or nil) in the learn slot only if expected-id's
   attempt has it: {:displaced listener}, or nil, changing nothing, when
   another attempt has the slot."
  [expected-id next-listener]
  (let [owns? #(= expected-id (:learn-id (:learn-listener %)))
        [old _] (swap-vals! !router-state #(if (owns? %) (assoc % :learn-listener next-listener) %))]
    (when (owns? old)
      {:displaced (:learn-listener old)})))

(defn learn-listener-id
  "The :learn-id of the learn attempt in the slot, or nil."
  []
  (:learn-id (:learn-listener @!router-state)))

(defn- offered
  [{:keys [learn-listener]} event]
  (if-let [{:keys [offer binding?]} learn-listener]
    (do (try
          (offer event)
          (catch Exception e
            (log-failure! ::learn-listener e)))
        (cond-> event
          (and binding? (or (input-events/note-on? event) (input-events/trigger? event)))
          (assoc :learn-only? true)))
    event))

(defn dispatch!
  "Dispatches an event to every global handler, after the learn listener
   (offered). Every one of them is the one registered when it was called.
   Returns the event (useful for chaining)."
  [event]
  (when event
    (let [state @!router-state
          routed (offered state event)]
      (doseq [[handler-id handler-fn] (:global-handlers state)]
        (try
          (handler-fn routed)
          (catch Exception e
            (log-failure! handler-id e))))))
  event)
