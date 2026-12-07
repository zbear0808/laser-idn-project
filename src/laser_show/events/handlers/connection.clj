(ns laser-show.events.handlers.connection
  "Event handlers for multi-projector streaming (one engine per projector).

   - :idn/start-multi-streaming - streaming on (the operator's intent); queues a
     sync of the engines with the current projectors
   - :idn/stop-multi-streaming - streaming off; queues a stop
   - :output/status - what is actually streaming, published by the output
     runtime (backend/output_runtime.clj) at most 4 times a second

   The engines themselves live in the output runtime, never in app state.
   While streaming is on, projector edits that change an engine are synced by
   the output-sync middleware (handlers/output_sync.clj).")

(defn- handle-start-multi-streaming
  [{:keys [state]}]
  {:state (assoc-in state [:backend :streaming :running?] true)
   :multi-engine/start {:projectors (:projectors state)}})

(defn- handle-stop-multi-streaming
  [{:keys [state]}]
  {:state (assoc-in state [:backend :streaming :running?] false)
   :multi-engine/stop true})

(defn- handle-output-status
  [{:keys [status]}]
  {:output/write-status status})

(defn handle
  "Dispatch streaming events (:idn/* and :output/*) to their handlers."
  [{:keys [event/type] :as event}]
  (case type
    :idn/start-multi-streaming (handle-start-multi-streaming event)
    :idn/stop-multi-streaming (handle-stop-multi-streaming event)
    :output/status (handle-output-status event)
    
    {}))
