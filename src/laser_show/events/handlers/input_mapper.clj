(ns laser-show.events.handlers.input-mapper
  "High-performance generic input mapper.
   
   Listens to all global input events from the generic router and:
   1. Continuous events (MIDI CC, OSC floats) -> updates fast input store (`laser-show.input.store`);
      MIDI's All Notes Off and All Sound Off (CC 123, 120) also let go of
      every vibe role (:vibe/release-all) and end what MIDI keys hold
      (:trigger/retire {:source :midi}, handlers/triggers.clj): their
      note-offs may never come
   2. Discrete events (Note ON, Key pressed) -> performs O(1) lookup in `[:config :input :trigger-map]`
      and invokes the mapped action, unless it is a press marked
      :learn-only?: one the router offered to a learn attempt that binds a
      control (input.router, reactivity plan 24), or the keyboard's learn
      press. That one is the learn's, whenever the learn finishes.
   
   State updates bypass cljfx's event queue to ensure the lowest possible latency
   and avoid blocking the UI."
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
  "The input store keys an input event writes, for this mapper and a
   fader's learn (input.learn, handlers/input.clj): a MIDI control change's [:midi
   channel control]; an OSC one's [:osc path] and [:osc channel control];
   another source's [:input path] and [source channel control] (a gamepad
   axis is [:gamepad controller axis]); and the value an unmapped OSC
   address carries, [:osc path]. [] for anything else: a note or a button
   writes none."
  [{:keys [type source channel control path value] :as event}]
  (cond
    (input-events/control-change? event)
    (case source
      :midi [(store/store-key :midi channel control)]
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
    (let [val (double (or (:value event) 0.0))]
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
