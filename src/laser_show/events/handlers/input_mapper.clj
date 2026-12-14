(ns laser-show.events.handlers.input-mapper
  "The input mapper, off cljfx's queue for latency: a continuous event (MIDI
   CC, OSC float) goes to input.store (CC 120 and 123 also release every vibe
   role and MIDI's held triggers); a discrete one looks up [:config :input
   :trigger-map] and runs its action, unless it is a :learn-only? press."
  (:require [clojure.tools.logging :as log]
            [laser-show.input.router :as router]
            [laser-show.input.store :as store]
            [laser-show.input.events :as input-events]))

(defonce ^:private *dispatch-fn (atom nil))

(defn set-dispatch-fn!
  "Sets the application event dispatcher used for discrete trigger events."
  [dispatch-fn]
  (reset! *dispatch-fn dispatch-fn))

(defn store-keys
  "The input store keys an input event writes: a CC's [:midi device ch cc]
   (from an input, which a fader's learn takes first) and [:midi ch cc] (any
   input's, which the :midi modulator reads), an OSC value's [:osc path] and
   [:osc ch cc], another source's [:input path] and [source ch control]; []
   for a note or a button."
  [{:keys [type source device channel control path value] :as event}]
  (cond
    (input-events/control-change? event)
    (case source
      :midi (cond-> []
              device (conj (store/device-store-key :midi device channel control))
              :always (conj (store/store-key :midi channel control)))
      :osc (cond-> [] path (conj [:osc path]) (some? control) (conj (store/store-key :osc channel control)))
      (cond-> [] path (conj [:input path]) (some? control) (conj (store/store-key source channel control))))

    (and (#{:note-on :note-off :trigger :trigger-release} type) (= :osc source) path (number? value))
    [[:osc path]]

    :else []))

(defn- update-input-value!
  [source-key value]
  (store/set-continuous-value! source-key value))

(def ^:private all-notes-off-controls
  #{120 123}) ; MIDI 1.0 Channel Mode Messages: All Sound Off 120, All Notes Off 123

(defn- all-notes-off?
  [{:keys [source control] :as event}]
  (and (= :midi source) (contains? all-notes-off-controls control) (input-events/control-change? event)))

(defn- process-input-event!
  [event]
  (cond
    (input-events/control-change? event)
    (let [val (double (:value event))]
      (run! #(update-input-value! % val) (store-keys event))
      (when-let [dispatch (and (all-notes-off? event) @*dispatch-fn)]
        (dispatch {:event/type :vibe/release-all :input-time (:timestamp event)})
        (dispatch {:event/type :trigger/retire :source :midi})))

    (or (input-events/note-on? event)
        (input-events/note-off? event)
        (input-events/trigger? event)
        (input-events/trigger-release? event))
    (do
      (when (and (= :osc (:source event)) (:path event) (number? (:value event)))
        (update-input-value! [:osc (:path event)]
                             (Math/clamp (double (:value event)) 0.0 1.0)))
      (when-not (and (or (input-events/note-on? event) (input-events/trigger? event))
                     (:learn-only? event))
        (if-let [dispatch @*dispatch-fn]
          (dispatch {:event/type :trigger/input
                     :input-event event
                     :time (:timestamp event)})
          (log/warn "No application dispatch function configured for input trigger"
                    event))))))

(defn start-mapper!
  "Registers the global input mapper with the generic event router."
  []
  (router/register-global-handler! ::generalized-mapper process-input-event!)
  (log/info "Generalized input mapper initialized."))

(defn stop-mapper!
  "Unregisters the global input mapper."
  []
  (router/unregister-handler! ::generalized-mapper))
