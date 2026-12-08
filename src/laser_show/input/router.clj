(ns laser-show.input.router
  "Event router: every input event goes to each registered handler.

   It also has one slot for the learn attempt listening now (:learn-listener,
   reactivity plan 24): laser-show.input.learn fills and empties it,
   replace-learn-listener!, only for the attempt that has it. An input is
   offered to that listener first, from the same snapshot as the handlers
   it goes to next; while the attempt binds a control (anything but
   Settings' identify), a press reaches those handlers marked :learn-only?,
   so the input mapper doesn't play the key's old binding."
  (:require [clojure.tools.logging :as log]
            [laser-show.input.events :as input-events]))

(defonce !router-state
  (atom {:global-handlers {}
         :learn-listener nil}))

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
  "Put next-listener ({:learn-id :binding? :offer}, or nil for none) in the
   learn slot, only if the attempt in it now is expected-id's (nil: the
   slot is empty). {:displaced listener} (the one taken out, or nil) when
   it did; nil, changing nothing, when another attempt has the slot. The
   other handlers stay as they are."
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
            (log/error "Error in the learn listener:" (.getMessage e))))
        (cond-> event
          (and binding? (or (input-events/note-on? event) (input-events/trigger? event)))
          (assoc :learn-only? true)))
    event))

(defn dispatch!
  "Dispatches an event to every global handler, after the learn listener
   (offered). Every one of them is the one registered when it was called.
   Returns the event (useful for chaining)."
  [event]
  (let [state @!router-state]
    (when event
      (let [routed (offered state event)]
        (doseq [[_id handler-fn] (:global-handlers state)]
          (try
            (handler-fn routed)
            (catch Exception e
              (log/error "Error in global handler:" (.getMessage e))))))))
  event)
