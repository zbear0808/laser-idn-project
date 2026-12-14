(ns laser-show.events.handlers.connection
  "Streaming events: :idn/start-multi-streaming and -stop (the operator's
   intent; queue a sync or a stop of the engines) and :output/status (what
   streams, from the output runtime, at most 4 times a second). The engines
   live in the output runtime; output_sync.clj syncs edits while streaming.")

(defn- handle-start-multi-streaming
  [{:keys [state] :as event}]
  {:state (assoc-in state [:backend :streaming :running?] true)
   :multi-engine/start {:projectors (:projectors state)}
   :output/release-dark-latch {:gen (:dark-latch/gen event)}})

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
